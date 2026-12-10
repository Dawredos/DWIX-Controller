// Uji ujung-ke-ujung relay lokal: node test/e2e.mjs (butuh `wrangler dev --port 8787` berjalan)
import { createHash, randomBytes } from "node:crypto";
import WebSocket from "ws";

const BASE = process.env.RELAY ?? "http://127.0.0.1:8787";
const WS = BASE.replace("http", "ws");
let failed = 0;
const ok = (c, m) => { console.log((c ? "PASS " : "FAIL ") + m); if (!c) failed++; };

const secret = randomBytes(32).toString("base64url");
const roomId = createHash("sha256").update("dwix-room:" + secret).digest("base64url").slice(0, 22);
ok(createHash("sha256").update("dwix-room:test-secret").digest("base64url").slice(0, 22) === "0wZ0TE37NNKi6AX1QrCrDB", "golden roomId sama dengan tes Kotlin");
const code = "9K4M2P7Q";
const codeHash = createHash("sha256").update(code).digest("hex");

const post = (p, b) => fetch(BASE + p, { method: "POST", body: JSON.stringify(b) });
const open = (role, sec = secret, id = roomId, dev = "cam-1") => new Promise((res) => {
  const frames = [];
  const ws = new WebSocket(`${WS}/v1/room/${id}`, { headers: { Authorization: "Bearer " + sec, "X-Dwix-Role": role, "X-Dwix-Device-Id": dev } });
  ws.on("message", (d) => frames.push(JSON.parse(d.toString())));
  ws.on("open", () => res({ ws, frames }));
  ws.on("unexpected-response", (_, r) => res({ status: r.statusCode }));
  ws.on("error", () => {});
});
const wait = (ms) => new Promise((r) => setTimeout(r, ms));
const types = (c) => c.frames.map((f) => f.eventType);

const bad = await open("agent", randomBytes(32).toString("base64url"));
ok(bad.status === 401, "secret salah ditolak 401");

const agent = await open("agent");
await wait(150);
ok(JSON.parse(agent.frames[0].payloadJson).online === false, "agent: presence controller awalnya offline");

ok((await post("/v1/pair/offer", { codeHash, secret, name: "Pixel" })).status === 204, "offer 204");
ok((await post("/v1/pair/claim", { codeHash: "0".repeat(64) })).status === 404, "claim kode salah 404");
const claim = await post("/v1/pair/claim", { codeHash });
const cj = await claim.json();
ok(claim.status === 200 && cj.secret === secret && cj.roomId === roomId && cj.name === "Pixel", "claim mengembalikan secret+roomId+name");
ok((await post("/v1/pair/claim", { codeHash })).status === 404, "kode hanya sekali pakai");
await wait(150);
ok(types(agent).includes("PAIR_CLAIMED"), "agent menerima PAIR_CLAIMED");

const ctrl = await open("controller", cj.secret, cj.roomId);
await wait(150);
ok(agent.frames.some((f) => f.eventType === "PEER_PRESENCE" && JSON.parse(f.payloadJson).role === "controller" && JSON.parse(f.payloadJson).online), "agent tahu controller online");
ok(ctrl.frames.some((f) => f.eventType === "PEER_PRESENCE" && JSON.parse(f.payloadJson).online === true), "controller tahu agent online");

const f1 = JSON.stringify({ protocolVersion: "1.0.0", eventType: "COMMAND_DISPATCH", messageId: "m1", timestamp: 1, payloadJson: "{}" });
ctrl.ws.send(f1);
const f2 = JSON.stringify({ protocolVersion: "1.0.0", eventType: "DEVICE_STATUS_UPDATE", messageId: "m2", timestamp: 2, payloadJson: "{}" });
agent.ws.send(f2);
await wait(200);
ok(agent.frames.some((f) => f.messageId === "m1"), "controller -> agent diteruskan");
ok(ctrl.frames.some((f) => f.messageId === "m2"), "agent -> controller diteruskan");
ok(!ctrl.frames.some((f) => f.messageId === "m1"), "frame tidak dipantulkan ke pengirim");

const other = await open("agent", secret, roomId, "cam-2");
await wait(150);
ok(other.ws.readyState === WebSocket.OPEN && ctrl.ws.readyState === WebSocket.OPEN, "kamera kedua bergabung di ruang yang sama");
ctrl.ws.send(f1);
await wait(150);
ok(other.frames.some((f) => f.messageId === "m1") && agent.frames.filter((f) => f.messageId === "m1").length >= 1, "perintah controller sampai ke semua kamera");
other.ws.close();
const agent2 = await open("agent");
await wait(200);
ok(types(agent2).includes("PEER_PRESENCE"), "agent baru bergabung");
ok(agent.ws.readyState !== WebSocket.OPEN, "koneksi lama perangkat yang sama diganti (ditutup)");

agent2.ws.close();
await wait(200);
ok(ctrl.frames.some((f) => f.eventType === "PEER_PRESENCE" && JSON.parse(f.payloadJson).role === "agent" && JSON.parse(f.payloadJson).online === false && typeof JSON.parse(f.payloadJson).deviceId === "string"), "controller tahu kamera tertentu keluar (deviceId)");
const agent3 = await open("agent");
await wait(150);
ctrl.ws.close();
await wait(200);
ok(agent3.frames.some((f) => f.eventType === "PEER_PRESENCE" && JSON.parse(f.payloadJson).online === false), "agent tahu controller keluar");

const ice = await (await fetch(BASE + "/v1/ice")).json();
ok(Array.isArray(ice.iceServers) && ice.iceServers.length >= 1, "/v1/ice berisi STUN");

agent3.ws.close();
console.log(failed ? `\n${failed} GAGAL` : "\nSemua lulus");
process.exit(failed ? 1 : 0);
