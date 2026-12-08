import { Firestore, verifyFirebaseIdToken } from "./google.js";
import { claim, confirm, createSession, toDeviceDto } from "./pairing.js";
import { HttpError, ID_REGEX, errorResponse, isObject, json, protocolMajorOk, validDeviceName } from "./util.js";

export { Hub } from "./hub.js";

const MONITORING_MODES = new Set(["POWER_SAVING", "BALANCED", "REAL_TIME"]);

async function readBody(request) {
  const text = await request.text();
  if (text.length > 64 * 1024) throw new HttpError(413, "PAYLOAD_TOO_LARGE", "Body too large");
  try {
    return text ? JSON.parse(text) : {};
  } catch {
    throw new HttpError(400, "BAD_REQUEST", "Body must be valid JSON");
  }
}

function unwrap(r) {
  if (r && r.err) throw new HttpError(r.err.status, r.err.code, r.err.message);
  return r.ok;
}

async function authenticate(request, env) {
  const h = request.headers.get("authorization") || "";
  const m = /^Bearer\s+(.+)$/i.exec(h);
  if (!m) throw new HttpError(401, "UNAUTHENTICATED", "Missing bearer token");
  return verifyFirebaseIdToken(m[1].trim(), env.FIREBASE_PROJECT_ID);
}

async function iceServers(env) {
  const servers = [{ urls: ["stun:stun.l.google.com:19302", "stun:stun.cloudflare.com:3478"] }];
  const ttlSeconds = 3600;
  try {
    if (env.CF_TURN_KEY_ID && env.CF_TURN_API_TOKEN) {
      const res = await fetch(`https://rtc.live.cloudflare.com/v1/turn/keys/${env.CF_TURN_KEY_ID}/credentials/generate`, {
        method: "POST",
        headers: { authorization: `Bearer ${env.CF_TURN_API_TOKEN}`, "content-type": "application/json" },
        body: JSON.stringify({ ttl: ttlSeconds }),
      });
      if (res.ok) {
        const body = await res.json();
        const list = Array.isArray(body.iceServers) ? body.iceServers : [body.iceServers];
        for (const s of list) if (s && s.username) servers.push({ urls: [].concat(s.urls), username: s.username, credential: s.credential });
      }
    } else if (env.METERED_DOMAIN && env.METERED_API_KEY) {
      const res = await fetch(`https://${env.METERED_DOMAIN}/api/v1/turn/credentials?apiKey=${encodeURIComponent(env.METERED_API_KEY)}`);
      if (res.ok) {
        for (const s of await res.json()) if (s && s.username) servers.push({ urls: [].concat(s.urls), username: s.username, credential: s.credential });
      }
    } else if (env.TURN_URLS && env.TURN_USERNAME && env.TURN_CREDENTIAL) {
      servers.push({ urls: env.TURN_URLS.split(",").map((u) => u.trim()).filter(Boolean), username: env.TURN_USERNAME, credential: env.TURN_CREDENTIAL });
    }
  } catch (e) {
    console.warn("turn credential fetch failed", e && e.message); // tetap kembalikan STUN
  }
  return { iceServers: servers, ttlSeconds };
}

async function route(request, env) {
  const url = new URL(request.url);
  const path = url.pathname.replace(/\/+$/, "") || "/";
  if (path === "/" || path === "/healthz") return json({ ok: true, service: "dwix-gateway", protocol: "1.0.0" });
  if (!path.startsWith("/v1/")) throw new HttpError(404, "NOT_FOUND", "Not found");
  if (!env.FIREBASE_PROJECT_ID || env.FIREBASE_PROJECT_ID.startsWith("GANTI") || !env.FIREBASE_SERVICE_ACCOUNT) {
    throw new HttpError(500, "GATEWAY_MISCONFIGURED", "Gateway is not configured (FIREBASE_PROJECT_ID / FIREBASE_SERVICE_ACCOUNT)");
  }
  const proto = request.headers.get("x-dwix-protocol");
  if (proto && !protocolMajorOk(proto)) throw new HttpError(400, "PROTOCOL_UNSUPPORTED", "Protocol major version 1 is required");

  const { uid } = await authenticate(request, env);
  const hub = env.HUB.get(env.HUB.idFromName(uid));
  const method = request.method;

  if (path === "/v1/ws") {
    if (request.headers.get("upgrade") !== "websocket") throw new HttpError(426, "UPGRADE_REQUIRED", "WebSocket upgrade required");
    const headers = new Headers(request.headers);
    headers.set("x-dwix-uid", uid);
    return hub.fetch(new Request(request, { headers }));
  }

  if (path === "/v1/webrtc/ice-servers" && method === "GET") return json(await iceServers(env));

  if (path === "/v1/pairing/sessions" && method === "POST") return json(await createSession(env, hub, uid, await readBody(request)), 201);
  if (path === "/v1/pairing/claim" && method === "POST") return json(await claim(env, hub, uid, await readBody(request)));
  if (path === "/v1/pairing/confirm" && method === "POST") return json(await confirm(env, hub, uid, await readBody(request)));

  const fs = new Firestore(env);

  if (path === "/v1/devices" && method === "GET") {
    const docs = await fs.list(fs.path("users", uid, "devices"));
    return json(docs.filter((d) => d.authorizationState !== "REVOKED" && d.ownerUid === uid).map(toDeviceDto));
  }

  let m = /^\/v1\/devices\/([^/]+)$/.exec(path);
  if (m) {
    const deviceId = decodeURIComponent(m[1]);
    if (!ID_REGEX.test(deviceId)) throw new HttpError(400, "BAD_REQUEST", "Invalid deviceId");
    if (method === "PATCH") {
      const body = await readBody(request);
      if (!isObject(body)) throw new HttpError(400, "BAD_REQUEST", "Invalid body");
      const patch = {};
      if (body.customName !== undefined) {
        if (!validDeviceName(body.customName)) throw new HttpError(400, "BAD_REQUEST", "customName must be 1-48 characters");
        patch.customName = body.customName.trim();
      }
      if (body.monitoringMode !== undefined) {
        if (!MONITORING_MODES.has(body.monitoringMode)) throw new HttpError(400, "BAD_REQUEST", "Invalid monitoringMode");
        patch.monitoringMode = body.monitoringMode;
      }
      if (!Object.keys(patch).length) throw new HttpError(400, "BAD_REQUEST", "Nothing to update");
      const path0 = fs.path("users", uid, "devices", deviceId);
      const doc = await fs.get(path0);
      if (!doc || doc.ownerUid !== uid) throw new HttpError(404, "DEVICE_NOT_FOUND", "Device not found");
      if (doc.authorizationState !== "AUTHORIZED") throw new HttpError(403, "DEVICE_NOT_AUTHORIZED", "Device is not authorized");
      await fs.set(path0, patch);
      await hub.rpcInvalidateDevice(uid, deviceId);
      return new Response(null, { status: 204 });
    }
    if (method === "DELETE") {
      unwrap(await hub.rpcRevokeDevice(uid, deviceId));
      return new Response(null, { status: 204 });
    }
  }

  m = /^\/v1\/devices\/([^/]+)\/commands$/.exec(path);
  if (m && method === "POST") {
    const deviceId = decodeURIComponent(m[1]);
    const body = await readBody(request);
    if (!isObject(body) || body.targetDeviceId !== deviceId) throw new HttpError(400, "BAD_REQUEST", "targetDeviceId must match the URL");
    return json(unwrap(await hub.rpcSubmitCommand(uid, body)), 202);
  }

  m = /^\/v1\/devices\/([^/]+)\/commands\/([^/]+)\/cancel$/.exec(path);
  if (m && method === "POST") {
    return json(unwrap(await hub.rpcCancelCommand(uid, decodeURIComponent(m[1]), decodeURIComponent(m[2]))));
  }

  throw new HttpError(404, "NOT_FOUND", "Not found");
}

export default {
  async fetch(request, env) {
    try {
      return await route(request, env);
    } catch (e) {
      return errorResponse(e);
    }
  },
};
