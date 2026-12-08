import { HttpError, b64urlToBytes, bytesToB64url, pemToDer, utf8 } from "./util.js";

const SCOPES = "https://www.googleapis.com/auth/datastore https://www.googleapis.com/auth/firebase.messaging";
const JWKS_URL = "https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com";

// ---------- Service account access token ----------
let tokenCache = null; // { token, exp }
let tokenInflight = null;

function parseServiceAccount(env) {
  let sa;
  try {
    sa = typeof env.FIREBASE_SERVICE_ACCOUNT === "string" ? JSON.parse(env.FIREBASE_SERVICE_ACCOUNT) : env.FIREBASE_SERVICE_ACCOUNT;
  } catch {
    sa = null;
  }
  if (!sa || !sa.client_email || !sa.private_key) {
    throw new HttpError(500, "GATEWAY_MISCONFIGURED", "FIREBASE_SERVICE_ACCOUNT is missing or invalid");
  }
  return sa;
}

export async function getAccessToken(env) {
  const now = Math.floor(Date.now() / 1000);
  if (tokenCache && tokenCache.exp - 300 > now) return tokenCache.token;
  if (tokenInflight) return tokenInflight;
  tokenInflight = (async () => {
    try {
      const sa = parseServiceAccount(env);
      const tokenUri = sa.token_uri || "https://oauth2.googleapis.com/token";
      const header = bytesToB64url(utf8(JSON.stringify({ alg: "RS256", typ: "JWT" })));
      const claim = bytesToB64url(
        utf8(JSON.stringify({ iss: sa.client_email, scope: SCOPES, aud: tokenUri, iat: now, exp: now + 3600 })),
      );
      const input = `${header}.${claim}`;
      const key = await crypto.subtle.importKey(
        "pkcs8",
        pemToDer(sa.private_key),
        { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
        false,
        ["sign"],
      );
      const sig = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, utf8(input));
      const res = await fetch(tokenUri, {
        method: "POST",
        headers: { "content-type": "application/x-www-form-urlencoded" },
        body: new URLSearchParams({
          grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
          assertion: `${input}.${bytesToB64url(sig)}`,
        }),
      });
      if (!res.ok) {
        console.error("token exchange failed", res.status, await res.text());
        throw new HttpError(502, "UPSTREAM_AUTH", "Could not obtain Google access token");
      }
      const body = await res.json();
      tokenCache = { token: body.access_token, exp: now + (body.expires_in || 3600) };
      return tokenCache.token;
    } finally {
      tokenInflight = null;
    }
  })();
  return tokenInflight;
}

// ---------- Firebase ID token verification ----------
let jwksCache = { keys: new Map(), fetchedAt: 0 };

async function loadJwks(force) {
  const now = Date.now();
  if (!force && jwksCache.keys.size && now - jwksCache.fetchedAt < 3600_000) return;
  if (force && now - jwksCache.fetchedAt < 60_000 && jwksCache.keys.size) return; // jangan hammer
  const res = await fetch(JWKS_URL);
  if (!res.ok) throw new HttpError(502, "UPSTREAM_AUTH", "Could not load Firebase signing keys");
  const body = await res.json();
  const keys = new Map();
  for (const jwk of body.keys || []) {
    if (jwk.kid && jwk.kty === "RSA") keys.set(jwk.kid, jwk);
  }
  jwksCache = { keys, fetchedAt: now };
}

export async function verifyFirebaseIdToken(token, projectId) {
  const parts = String(token || "").split(".");
  if (parts.length !== 3) throw new HttpError(401, "UNAUTHENTICATED", "Malformed token");
  let header, payload;
  try {
    header = JSON.parse(new TextDecoder().decode(b64urlToBytes(parts[0])));
    payload = JSON.parse(new TextDecoder().decode(b64urlToBytes(parts[1])));
  } catch {
    throw new HttpError(401, "UNAUTHENTICATED", "Malformed token");
  }
  if (header.alg !== "RS256" || !header.kid) throw new HttpError(401, "UNAUTHENTICATED", "Unsupported token");
  await loadJwks(false);
  let jwk = jwksCache.keys.get(header.kid);
  if (!jwk) {
    await loadJwks(true);
    jwk = jwksCache.keys.get(header.kid);
  }
  if (!jwk) throw new HttpError(401, "UNAUTHENTICATED", "Unknown signing key");
  const key = await crypto.subtle.importKey(
    "jwk",
    { kty: jwk.kty, n: jwk.n, e: jwk.e, alg: "RS256", ext: true },
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["verify"],
  );
  const ok = await crypto.subtle.verify(
    "RSASSA-PKCS1-v1_5",
    key,
    b64urlToBytes(parts[2]),
    utf8(`${parts[0]}.${parts[1]}`),
  );
  if (!ok) throw new HttpError(401, "UNAUTHENTICATED", "Bad token signature");
  const now = Math.floor(Date.now() / 1000);
  if (payload.aud !== projectId) throw new HttpError(401, "UNAUTHENTICATED", "Wrong audience");
  if (payload.iss !== `https://securetoken.google.com/${projectId}`) throw new HttpError(401, "UNAUTHENTICATED", "Wrong issuer");
  if (typeof payload.exp !== "number" || payload.exp <= now) throw new HttpError(401, "TOKEN_EXPIRED", "Token expired");
  if (typeof payload.iat === "number" && payload.iat > now + 300) throw new HttpError(401, "UNAUTHENTICATED", "Token issued in the future");
  if (typeof payload.sub !== "string" || !payload.sub || payload.sub.length > 128) throw new HttpError(401, "UNAUTHENTICATED", "Bad subject");
  return { uid: payload.sub, exp: payload.exp, claims: payload };
}

// ---------- Firestore REST ----------
export function toValue(v) {
  if (v === null) return { nullValue: null };
  switch (typeof v) {
    case "string":
      return { stringValue: v };
    case "boolean":
      return { booleanValue: v };
    case "number":
      return Number.isInteger(v) ? { integerValue: String(v) } : { doubleValue: v };
    case "object":
      if (Array.isArray(v)) return { arrayValue: { values: v.filter((x) => x !== undefined).map(toValue) } };
      return { mapValue: { fields: toFields(v) } };
    default:
      return { nullValue: null };
  }
}

export function toFields(obj) {
  const out = {};
  for (const [k, v] of Object.entries(obj)) {
    if (v === undefined) continue;
    out[k] = toValue(v);
  }
  return out;
}

export function fromValue(v) {
  if (!v) return null;
  if ("stringValue" in v) return v.stringValue;
  if ("integerValue" in v) return Number(v.integerValue);
  if ("doubleValue" in v) return v.doubleValue;
  if ("booleanValue" in v) return v.booleanValue;
  if ("nullValue" in v) return null;
  if ("timestampValue" in v) return Date.parse(v.timestampValue);
  if ("arrayValue" in v) return (v.arrayValue.values || []).map(fromValue);
  if ("mapValue" in v) return fromFields(v.mapValue.fields || {});
  return null;
}

export function fromFields(fields) {
  const out = {};
  for (const [k, v] of Object.entries(fields || {})) out[k] = fromValue(v);
  return out;
}

const seg = (s) => encodeURIComponent(s);

export class Firestore {
  constructor(env) {
    this.env = env;
    this.project = env.FIREBASE_PROJECT_ID;
  }

  root() {
    return `https://firestore.googleapis.com/v1/projects/${this.project}/databases/(default)/documents`;
  }

  async call(method, url, body, attempt = 0) {
    const token = await getAccessToken(this.env);
    const res = await fetch(url, {
      method,
      headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
      body: body ? JSON.stringify(body) : undefined,
    });
    if ((res.status === 429 || res.status >= 500) && attempt < 1) {
      await new Promise((r) => setTimeout(r, 200));
      return this.call(method, url, body, attempt + 1);
    }
    return res;
  }

  path(...segments) {
    return segments.map(seg).join("/");
  }

  async get(path) {
    const res = await this.call("GET", `${this.root()}/${path}`);
    if (res.status === 404) return null;
    if (!res.ok) throw await this.fail(res);
    const doc = await res.json();
    return { id: doc.name.split("/").pop(), ...fromFields(doc.fields) };
  }

  // Merge fields (PATCH + updateMask). Membuat dokumen jika belum ada.
  async set(path, data) {
    const fields = toFields(data);
    const mask = Object.keys(fields)
      .map((k) => `updateMask.fieldPaths=${encodeURIComponent(k)}`)
      .join("&");
    const res = await this.call("PATCH", `${this.root()}/${path}${mask ? `?${mask}` : ""}`, { fields });
    if (!res.ok) throw await this.fail(res);
  }

  async list(path) {
    const out = [];
    let pageToken = "";
    do {
      const res = await this.call("GET", `${this.root()}/${path}?pageSize=300${pageToken ? `&pageToken=${encodeURIComponent(pageToken)}` : ""}`);
      if (res.status === 404) return out;
      if (!res.ok) throw await this.fail(res);
      const body = await res.json();
      for (const doc of body.documents || []) out.push({ id: doc.name.split("/").pop(), ...fromFields(doc.fields) });
      pageToken = body.nextPageToken || "";
    } while (pageToken);
    return out;
  }

  // Query sederhana (semua filter EQUAL) pada sub-koleksi milik `parentPath`.
  async queryEqual(parentPath, collectionId, equals, limit = 5) {
    const filters = Object.entries(equals).map(([field, value]) => ({
      fieldFilter: { field: { fieldPath: field }, op: "EQUAL", value: toValue(value) },
    }));
    const res = await this.call("POST", `${this.root()}/${parentPath}:runQuery`, {
      structuredQuery: {
        from: [{ collectionId }],
        where: filters.length === 1 ? filters[0] : { compositeFilter: { op: "AND", filters } },
        limit,
      },
    });
    if (!res.ok) throw await this.fail(res);
    const rows = await res.json();
    return rows.filter((r) => r.document).map((r) => ({ id: r.document.name.split("/").pop(), ...fromFields(r.document.fields) }));
  }

  async fail(res) {
    const text = await res.text().catch(() => "");
    console.error("firestore error", res.status, text.slice(0, 500));
    return new HttpError(502, "UPSTREAM_FIRESTORE", `Firestore request failed (${res.status})`);
  }
}

// ---------- FCM (data-only) ----------
export async function sendFcm(env, token, data) {
  if (!token) return false;
  try {
    const access = await getAccessToken(env);
    const stringData = {};
    for (const [k, v] of Object.entries(data)) stringData[k] = String(v);
    const res = await fetch(`https://fcm.googleapis.com/v1/projects/${env.FIREBASE_PROJECT_ID}/messages:send`, {
      method: "POST",
      headers: { authorization: `Bearer ${access}`, "content-type": "application/json" },
      body: JSON.stringify({ message: { token, data: stringData, android: { priority: "HIGH" } } }),
    });
    if (!res.ok) {
      console.warn("fcm send failed", res.status, (await res.text()).slice(0, 300));
      return false;
    }
    return true;
  } catch (e) {
    console.warn("fcm send error", e && e.message);
    return false;
  }
}
