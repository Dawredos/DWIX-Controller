// DWIX Relay: perantara WebSocket tanpa akun untuk DWIX Camera (Agent) dan DWIX Remote Controller.
//
//   POST /v1/pair/offer   Agent menitipkan {codeHash, secret, name} selama 5 menit
//   POST /v1/pair/claim   Controller menebus {codeHash} -> {roomId, secret, name} (sekali pakai)
//   GET  /v1/room/{id}    WebSocket. Header: Authorization: Bearer <secret>, X-Dwix-Role: agent|controller
//   GET  /v1/ice          Daftar ICE server untuk WebRTC
//
// roomId = base64url(SHA-256("dwix-room:" + secret))[0..22]. Relay memverifikasinya dari header,
// jadi tidak ada database akun, tidak ada key pair, dan secret tidak pernah disimpan di room.

const PAIR_TTL_MS = 5 * 60 * 1000;
const PROTOCOL_VERSION = "1.0.0";
const MAX_FRAME_BYTES = 900 * 1024; // batas pesan Durable Object adalah 1 MiB
const HEX64 = /^[0-9a-f]{64}$/;
const SECRET_RE = /^[A-Za-z0-9_-]{32,64}$/;

const enc = new TextEncoder();

function b64url(bytes) {
  let s = "";
  for (const b of new Uint8Array(bytes)) s += String.fromCharCode(b);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

export async function roomIdFor(secret) {
  const digest = await crypto.subtle.digest("SHA-256", enc.encode("dwix-room:" + secret));
  return b64url(digest).slice(0, 22);
}

function json(body, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json" } });
}

function bearer(request) {
  const h = request.headers.get("authorization") || "";
  return h.startsWith("Bearer ") ? h.slice(7).trim() : "";
}

const BUILD = "2026-12-12.2";

function bindingsOf(env) {
  return { ROOM: !!(env && env.ROOM), PAIR: !!(env && env.PAIR) };
}

export default {
  async fetch(request, env) {
    try {
      return await route(request, env);
    } catch (e) {
      // Jangan biarkan Worker melempar mentah (Cloudflare akan membalas 500 kosong tanpa petunjuk).
      const detail = String((e && e.message) || e).slice(0, 300);
      console.error("dwix-relay error:", detail);
      return json({ error: "internal", detail, build: BUILD, bindings: bindingsOf(env) }, 500);
    }
  },
};

async function route(request, env) {
    const url = new URL(request.url);
    const path = url.pathname;

    if (request.method === "GET" && path === "/v1/health") {
      return json({ service: "dwix-relay", protocol: PROTOCOL_VERSION, build: BUILD, bindings: bindingsOf(env) });
    }
    if (path.startsWith("/v1/pair/") || path.startsWith("/v1/room/")) {
      if (!env.ROOM || !env.PAIR) {
        return json({ error: "missing_durable_object_binding", hint: "Binding ROOM/PAIR tidak terpasang. Deploy dari folder relay/ dengan wrangler.toml ini.", bindings: bindingsOf(env) }, 500);
      }
    }

    if (request.method === "POST" && path === "/v1/pair/offer") {
      let body;
      try { body = await request.json(); } catch { return json({ error: "bad_json" }, 400); }
      const { codeHash, secret, name } = body || {};
      if (!HEX64.test(codeHash || "") || !SECRET_RE.test(secret || "")) return json({ error: "invalid" }, 400);
      const stub = env.PAIR.get(env.PAIR.idFromName(codeHash));
      return stub.fetch("https://pair/offer", {
        method: "POST",
        body: JSON.stringify({ secret, name: String(name || "Camera").slice(0, 40) }),
      });
    }

    if (request.method === "POST" && path === "/v1/pair/claim") {
      let body;
      try { body = await request.json(); } catch { return json({ error: "bad_json" }, 400); }
      const { codeHash } = body || {};
      if (!HEX64.test(codeHash || "")) return json({ error: "invalid" }, 400);
      const stub = env.PAIR.get(env.PAIR.idFromName(codeHash));
      const res = await stub.fetch("https://pair/claim", { method: "POST" });
      if (!res.ok) return json({ error: "not_found" }, 404);
      const offer = await res.json();
      const roomId = await roomIdFor(offer.secret);
      // Beri tahu Agent yang sedang menunggu bahwa kodenya sudah ditebus.
      const room = env.ROOM.get(env.ROOM.idFromName(roomId));
      await room.fetch("https://room/notify", { method: "POST", body: JSON.stringify({ eventType: "PAIR_CLAIMED", payload: {} }) });
      return json({ roomId, secret: offer.secret, name: offer.name });
    }

    if (request.method === "GET" && path === "/v1/ice") {
      const iceServers = [
        { urls: ["stun:stun.cloudflare.com:3478", "stun:stun.l.google.com:19302"] },
      ];
      if (env.TURN_URL) {
        const turn = { urls: [env.TURN_URL.match(/^(turns?|stun):/) ? env.TURN_URL : "turn:" + env.TURN_URL] };
        if (env.TURN_USERNAME) turn.username = env.TURN_USERNAME;
        if (env.TURN_CREDENTIAL) turn.credential = env.TURN_CREDENTIAL;
        iceServers.push(turn);
      }
      return json({ iceServers, ttlSeconds: 3600 });
    }

    const m = path.match(/^\/v1\/room\/([A-Za-z0-9_-]{22})$/);
    if (m && request.method === "GET") {
      if (request.headers.get("upgrade") !== "websocket") return new Response("expected websocket", { status: 426 });
      const secret = bearer(request);
      const role = request.headers.get("x-dwix-role");
      if (!SECRET_RE.test(secret) || (role !== "agent" && role !== "controller")) {
        return new Response("unauthorized", { status: 401 });
      }
      if ((await roomIdFor(secret)) !== m[1]) return new Response("unauthorized", { status: 401 });
      const stub = env.ROOM.get(env.ROOM.idFromName(m[1]));
      const device = encodeURIComponent((request.headers.get("x-dwix-device-id") || "default").slice(0, 64));
      return stub.fetch(new Request("https://room/ws?role=" + role + "&device=" + device, request));
    }

    if (path === "/" || path === "/v1") return json({ service: "dwix-relay", protocol: PROTOCOL_VERSION, build: BUILD });
    return new Response("not found", { status: 404 });
}

// ------------------------------------------------------------------ Room

function frame(eventType, payload) {
  return JSON.stringify({
    protocolVersion: PROTOCOL_VERSION,
    eventType,
    messageId: crypto.randomUUID(),
    timestamp: Date.now(),
    payloadJson: JSON.stringify(payload),
  });
}

// Socket yang sudah mati (HP restart/jaringan putus) bisa masih terdaftar di getWebSockets().
// send() ke socket itu melempar TypeError dan menjatuhkan seluruh request, jadi SEMUA kirim lewat sini.
function safeSend(ws, data) {
  try {
    ws.send(data);
    return true;
  } catch {
    try { ws.close(1011, "stale"); } catch {}
    return false;
  }
}

export class Room {
  constructor(state) {
    this.state = state;
  }

  sockets(role) {
    return this.state.getWebSockets(role);
  }

  async fetch(request) {
    const url = new URL(request.url);

    if (url.pathname === "/notify") {
      const { eventType, payload } = await request.json();
      for (const ws of this.sockets("agent")) safeSend(ws, frame(eventType, payload));
      return new Response(null, { status: 204 });
    }

    const role = url.searchParams.get("role");
    const pair = new WebSocketPair();
    const [client, server] = Object.values(pair);

    const device = url.searchParams.get("device") || "default";
    if (role === "agent") {
      // Banyak kamera boleh berbagi ruang; hanya koneksi lama dari perangkat yang sama yang diganti.
      for (const old of this.state.getWebSockets("dev:" + device)) {
        try { old.close(4000, "replaced"); } catch {}
      }
    }
    this.state.acceptWebSocket(server, role === "agent" ? [role, "dev:" + device] : [role]);

    // Beri tahu pendatang baru siapa saja yang sudah ada, dan beri tahu lawan bicaranya.
    const other = role === "agent" ? "controller" : "agent";
    const otherCount = this.sockets(other).length;
    safeSend(server, frame("PEER_PRESENCE", { role: other, online: otherCount > 0, count: otherCount }));
    const mine = this.sockets(role).length;
    const joined = { role, online: true, count: mine };
    if (role === "agent") joined.deviceId = device;
    for (const ws of this.sockets(other)) safeSend(ws, frame("PEER_PRESENCE", joined));

    return new Response(null, { status: 101, webSocket: client });
  }

  webSocketMessage(ws, message) {
    if (typeof message !== "string" || message.length > MAX_FRAME_BYTES) return;
    const role = this.state.getTags(ws)[0];
    let parsed;
    try { parsed = JSON.parse(message); } catch { return; }
    if (!parsed || typeof parsed.eventType !== "string") return;
    // Frame dari satu sisi diteruskan apa adanya ke sisi lawannya.
    const other = role === "agent" ? "controller" : "agent";
    for (const target of this.sockets(other)) {
      safeSend(target, message);
    }
  }

  webSocketClose(ws, code, reason) {
    this.handleGone(ws, code, reason);
  }

  webSocketError(ws) {
    this.handleGone(ws, 1006, "error");
  }

  handleGone(ws, code, reason) {
    const role = this.state.getTags(ws)[0];
    try { ws.close(code && code !== 1005 && code !== 1006 ? code : 1000, reason || "closed"); } catch {}
    if (code === 4000) return; // digantikan Agent baru: jangan umumkan offline
    const other = role === "agent" ? "controller" : "agent";
    const remaining = this.sockets(role).filter((s) => s !== ws).length;
    const left = { role, online: remaining > 0, count: remaining };
    if (role === "agent") {
      // deviceId perangkat yang keluar, supaya Controller bisa menandai hanya kamera itu yang offline.
      const tag = this.state.getTags(ws).find((t) => t.startsWith("dev:"));
      if (tag) { left.deviceId = tag.slice(4); left.online = false; }
    }
    for (const target of this.sockets(other)) {
      safeSend(target, frame("PEER_PRESENCE", left));
    }
  }
}

// -------------------------------------------------------------- PairCode

export class PairCode {
  constructor(state) {
    this.state = state;
  }

  async fetch(request) {
    const path = new URL(request.url).pathname;
    if (path === "/offer") {
      const { secret, name } = await request.json();
      await this.state.storage.put("offer", { secret, name });
      await this.state.storage.setAlarm(Date.now() + PAIR_TTL_MS);
      return new Response(null, { status: 204 });
    }
    if (path === "/claim") {
      const offer = await this.state.storage.get("offer");
      if (!offer) return new Response("gone", { status: 404 });
      await this.state.storage.deleteAll(); // sekali pakai
      await this.state.storage.deleteAlarm();
      return new Response(JSON.stringify(offer), { headers: { "content-type": "application/json" } });
    }
    return new Response("not found", { status: 404 });
  }

  async alarm() {
    await this.state.storage.deleteAll();
  }
}
