export const PROTOCOL_VERSION = "1.0.0";

export class HttpError extends Error {
  constructor(status, code, message) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

export function json(data, status = 200, headers = {}) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store", ...headers },
  });
}

export function errorResponse(e) {
  if (e instanceof HttpError) {
    return json({ error: { code: e.code, message: e.message } }, e.status);
  }
  console.error("unhandled", e && e.stack ? e.stack : e);
  return json({ error: { code: "INTERNAL", message: "Internal error" } }, 500);
}

const enc = new TextEncoder();
export const utf8 = (s) => enc.encode(s);

export async function sha256Hex(s) {
  const d = await crypto.subtle.digest("SHA-256", utf8(s));
  return [...new Uint8Array(d)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

export function timingSafeEqual(a, b) {
  const x = utf8(String(a));
  const y = utf8(String(b));
  let diff = x.length ^ y.length;
  const n = Math.max(x.length, y.length);
  for (let i = 0; i < n; i++) diff |= (x[i] || 0) ^ (y[i] || 0);
  return diff === 0;
}

export function bytesToB64url(bytes) {
  let s = "";
  const arr = bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes);
  for (const b of arr) s += String.fromCharCode(b);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

export function b64urlToBytes(str) {
  const b64 = str.replace(/-/g, "+").replace(/_/g, "/");
  const pad = b64.length % 4 === 0 ? "" : "=".repeat(4 - (b64.length % 4));
  const bin = atob(b64 + pad);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

export function pemToDer(pem) {
  const body = pem.replace(/-----[A-Z ]+-----/g, "").replace(/\s+/g, "");
  const bin = atob(body);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out.buffer;
}

// Sama persis dengan InputValidator.normalizePairingCode di app Android.
export function normalizeCode(raw) {
  return String(raw ?? "").trim().toUpperCase().replace(/-/g, "").replace(/ /g, "");
}
export const CODE_REGEX = /^[0-9ABCDEFGHJKMNPQRSTVWXYZ]{8}$/;
export const ID_REGEX = /^[A-Za-z0-9_-]{8,64}$/;
export const SAFE_DOC_ID = /^[A-Za-z0-9_.:-]{1,200}$/;

export function validDeviceName(name) {
  if (typeof name !== "string") return false;
  const t = name.trim();
  // eslint-disable-next-line no-control-regex
  return t.length >= 1 && t.length <= 48 && !/[\u0000-\u001f\u007f]/.test(t);
}

export function isObject(v) {
  return v !== null && typeof v === "object" && !Array.isArray(v);
}

export function protocolMajorOk(v) {
  return typeof v === "string" && v.split(".")[0] === "1";
}
