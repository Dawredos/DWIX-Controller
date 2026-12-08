import { Firestore, sendFcm } from "./google.js";
import {
  CODE_REGEX,
  HttpError,
  ID_REGEX,
  PROTOCOL_VERSION,
  isObject,
  normalizeCode,
  sha256Hex,
  timingSafeEqual,
  validDeviceName,
} from "./util.js";

const PAIRING_TTL_MS = 5 * 60 * 1000;
const MAX_ATTEMPTS = 5;
const FORM_FACTORS = new Set(["PHONE", "TABLET", "ANDROID_TV", "GENERIC"]);
const KNOWN_CAPS = new Set(["STATUS", "NOTIFICATIONS", "LOCATION", "SCREEN_MIRROR", "CAMERA", "MICROPHONE"]);

const s = (v, max) => (typeof v === "string" && v.length > 0 ? v.slice(0, max) : null);

function readProfile(src) {
  const p = isObject(src) ? src : {};
  const sdkInt = Number.isInteger(p.sdkInt) && p.sdkInt > 0 && p.sdkInt < 100 ? p.sdkInt : null;
  const manufacturer = s(p.manufacturer, 64);
  const model = s(p.model, 64);
  const androidVersion = s(p.androidVersion, 16);
  const agentAppVersion = s(p.agentAppVersion, 32);
  if (!manufacturer || !model || !androidVersion || !agentAppVersion || sdkInt === null) {
    throw new HttpError(400, "BAD_REQUEST", "deviceProfile requires manufacturer, model, androidVersion, sdkInt, agentAppVersion");
  }
  const capabilities = Array.isArray(p.capabilities) ? [...new Set(p.capabilities.filter((c) => typeof c === "string" && KNOWN_CAPS.has(c)))] : [];
  const formFactor = FORM_FACTORS.has(p.formFactor) ? p.formFactor : "PHONE";
  return { manufacturer, model, androidVersion, sdkInt, agentAppVersion, capabilities, formFactor };
}

function readPublicKey(v) {
  if (typeof v !== "string" || v.length < 40 || v.length > 400 || !/^[A-Za-z0-9+/_-]+={0,2}$/.test(v)) {
    throw new HttpError(400, "BAD_REQUEST", "devicePublicKey must be a Base64 EC P-256 public key");
  }
  return v;
}

function toDeviceDto(d) {
  return {
    deviceId: d.deviceId,
    ownerUid: d.ownerUid,
    customName: d.customName,
    manufacturer: d.manufacturer,
    model: d.model,
    androidVersion: d.androidVersion,
    sdkInt: d.sdkInt,
    agentAppVersion: d.agentAppVersion,
    protocolVersion: d.protocolVersion || PROTOCOL_VERSION,
    fcmToken: d.fcmToken ?? undefined,
    capabilities: d.capabilities || [],
    authorizationState: d.authorizationState,
    devicePublicKey: d.devicePublicKey,
    pairedAt: d.pairedAt,
    lastSyncAt: d.lastSyncAt ?? undefined,
    revokedAt: d.revokedAt ?? undefined,
  };
}
export { toDeviceDto };

async function createDevice(fs, uid, session, customName, overrides = {}) {
  const deviceId = crypto.randomUUID();
  const fallback = `${session.manufacturer} ${session.model}`.trim().slice(0, 48);
  const name = validDeviceName(customName) ? customName.trim() : fallback || "Paired Agent";
  const now = Date.now();
  const doc = {
    deviceId,
    ownerUid: uid,
    customName: name,
    manufacturer: session.manufacturer,
    model: session.model,
    androidVersion: session.androidVersion,
    sdkInt: session.sdkInt,
    agentAppVersion: session.agentAppVersion,
    protocolVersion: PROTOCOL_VERSION,
    capabilities: session.capabilities || [],
    authorizationState: "AUTHORIZED",
    formFactor: session.formFactor || "PHONE",
    devicePublicKey: session.devicePublicKey,
    online: false,
    pairedAt: now,
    ...(session.fcmToken ? { fcmToken: session.fcmToken } : {}),
    ...overrides,
  };
  await fs.set(fs.path("users", uid, "devices", deviceId), doc);
  return doc;
}

async function notifyController(env, fs, uid, data) {
  try {
    const meta = await fs.get(fs.path("users", uid, "profile", "meta"));
    if (meta && meta.controllerFcmToken) await sendFcm(env, meta.controllerFcmToken, data);
  } catch (e) {
    console.warn("controller notify failed", e && e.message);
  }
}

// POST /v1/pairing/sessions  (Controller: Flow A, Agent: Flow B)
export async function createSession(env, hub, uid, body) {
  const fs = new Firestore(env);
  if (!isObject(body)) throw new HttpError(400, "BAD_REQUEST", "Invalid body");
  const { pairingId, pairingCodeHash } = body;
  if (typeof pairingId !== "string" || !ID_REGEX.test(pairingId)) throw new HttpError(400, "BAD_REQUEST", "Invalid pairingId");
  if (typeof pairingCodeHash !== "string" || !/^[0-9a-f]{64}$/.test(pairingCodeHash)) throw new HttpError(400, "BAD_REQUEST", "pairingCodeHash must be SHA-256 hex");
  const path = fs.path("users", uid, "pairingSessions", pairingId);
  if (await fs.get(path)) throw new HttpError(409, "ALREADY_EXISTS", "Pairing session already exists");

  const now = Date.now();
  const agentInitiated = body.devicePublicKey !== undefined || body.deviceProfile !== undefined;
  const session = {
    pairingId,
    ownerUid: uid,
    codeHash: pairingCodeHash,
    direction: agentInitiated ? "AGENT_INITIATED" : "CONTROLLER_INITIATED",
    state: agentInitiated ? "AWAITING_CONTROLLER" : "AWAITING_AGENT",
    failedAttempts: 0,
    createdAt: now, // jam server, bukan jam klien
    expiresAt: now + PAIRING_TTL_MS,
  };
  if (typeof body.targetCustomName === "string" && validDeviceName(body.targetCustomName)) session.targetCustomName = body.targetCustomName.trim();
  if (agentInitiated) {
    Object.assign(session, readProfile(body.deviceProfile), { devicePublicKey: readPublicKey(body.devicePublicKey) });
    if (typeof body.fcmToken === "string" && body.fcmToken.length <= 4096) session.fcmToken = body.fcmToken;
  }
  await fs.set(path, session);
  return { pairingId, state: session.state, expiresAt: session.expiresAt };
}

// POST /v1/pairing/claim  (Agent claims a controller-generated code)
export async function claim(env, hub, uid, body) {
  const fs = new Firestore(env);
  if (!isObject(body)) throw new HttpError(400, "BAD_REQUEST", "Invalid body");
  const { pairingId } = body;
  if (typeof pairingId !== "string" || !ID_REGEX.test(pairingId)) throw new HttpError(400, "BAD_REQUEST", "Invalid pairingId");
  const code = normalizeCode(body.pairingCode);
  if (!CODE_REGEX.test(code)) throw new HttpError(400, "BAD_REQUEST", "Invalid pairing code format");
  const profile = readProfile(body.deviceProfile);
  const devicePublicKey = readPublicKey(body.devicePublicKey);

  const rlKey = `claim:${uid}`;
  if (!(await hub.rpcFailureAllowed(rlKey, MAX_ATTEMPTS, PAIRING_TTL_MS))) throw new HttpError(429, "TOO_MANY_ATTEMPTS", "Too many failed attempts, try again later");

  const path = fs.path("users", uid, "pairingSessions", pairingId);
  const session = await fs.get(path);
  if (!session || session.state !== "AWAITING_AGENT") {
    await hub.rpcRecordFailure(rlKey, PAIRING_TTL_MS);
    throw new HttpError(404, "PAIRING_NOT_FOUND", "Pairing session not found or not awaiting an agent");
  }
  if (Date.now() > session.expiresAt) {
    await fs.set(path, { state: "EXPIRED" });
    throw new HttpError(410, "PAIRING_EXPIRED", "Pairing session expired");
  }
  if ((session.failedAttempts || 0) >= MAX_ATTEMPTS) {
    await fs.set(path, { state: "FAILED", failureReason: "TOO_MANY_ATTEMPTS" });
    throw new HttpError(429, "TOO_MANY_ATTEMPTS", "Too many failed attempts");
  }
  const hash = await sha256Hex(code);
  if (!timingSafeEqual(hash, session.codeHash)) {
    await fs.set(path, { failedAttempts: (session.failedAttempts || 0) + 1 });
    await hub.rpcRecordFailure(rlKey, PAIRING_TTL_MS);
    throw new HttpError(403, "PAIRING_CODE_MISMATCH", "Pairing code does not match");
  }
  const device = await createDevice(
    fs,
    uid,
    { ...profile, devicePublicKey, fcmToken: typeof body.fcmToken === "string" && body.fcmToken.length <= 4096 ? body.fcmToken : null, targetCustomName: session.targetCustomName },
    session.targetCustomName,
  );
  await fs.set(path, { state: "COMPLETED", deviceId: device.deviceId, completedAt: Date.now() });
  await notifyController(env, fs, uid, { type: "PAIRING_COMPLETED", pairingId, deviceId: device.deviceId });
  return toDeviceDto(device);
}

// POST /v1/pairing/confirm  (Controller enters the code shown on the agent)
export async function confirm(env, hub, uid, body) {
  const fs = new Firestore(env);
  if (!isObject(body)) throw new HttpError(400, "BAD_REQUEST", "Invalid body");
  const code = normalizeCode(body.pairingCode);
  if (!CODE_REGEX.test(code)) throw new HttpError(400, "BAD_REQUEST", "Invalid pairing code format");
  if (body.customName !== undefined && typeof body.customName !== "string") throw new HttpError(400, "BAD_REQUEST", "Invalid customName");

  const rlKey = `confirm:${uid}`;
  if (!(await hub.rpcFailureAllowed(rlKey, MAX_ATTEMPTS, PAIRING_TTL_MS))) throw new HttpError(429, "TOO_MANY_ATTEMPTS", "Too many failed attempts, try again later");

  const hash = await sha256Hex(code);
  const rows = await fs.queryEqual(fs.path("users", uid), "pairingSessions", { codeHash: hash, state: "AWAITING_CONTROLLER" }, 3);
  const now = Date.now();
  const session = rows.find((r) => r.expiresAt > now);
  if (!session) {
    await hub.rpcRecordFailure(rlKey, PAIRING_TTL_MS);
    throw new HttpError(404, "PAIRING_NOT_FOUND", "No active pairing session for that code");
  }
  const device = await createDevice(fs, uid, session, body.customName);
  const path = fs.path("users", uid, "pairingSessions", session.id);
  await fs.set(path, { state: "COMPLETED", deviceId: device.deviceId, completedAt: now });
  await sendFcm(env, session.fcmToken, { type: "PAIRING_COMPLETED", pairingId: session.pairingId, deviceId: device.deviceId });
  return toDeviceDto(device);
}
