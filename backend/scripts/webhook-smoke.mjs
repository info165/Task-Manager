#!/usr/bin/env node
// Webhook smoke test: simulates Meta calling your backend, with no real WhatsApp traffic.
//   BACKEND_URL=https://<cloud-run-url> META_APP_SECRET=... META_WEBHOOK_VERIFY_TOKEN=... \
//   FROM_PHONE=919876543210 TASK_CODE=TSK-1234 COMMAND=DONE node scripts/webhook-smoke.mjs
// Checks: (1) verify handshake, (2) bad signature is rejected, (3) signed inbound text is accepted,
// (4) duplicate wamid is skipped, (5) health endpoint shows the webhook state.
import crypto from "node:crypto";

const base = (process.env.BACKEND_URL || "http://127.0.0.1:8080").replace(/\/$/, "");
const secret = process.env.META_APP_SECRET || "";
const verifyToken = process.env.META_WEBHOOK_VERIFY_TOKEN || "";
const from = process.env.FROM_PHONE || "919999999999";
const text = `${process.env.COMMAND || "HELP"} ${process.env.TASK_CODE || ""}`.trim();
if (!secret || !verifyToken) {
  console.error("Set META_APP_SECRET and META_WEBHOOK_VERIFY_TOKEN.");
  process.exit(2);
}

let failed = 0;
const check = (name, ok, detail = "") => {
  console.log(`${ok ? "PASS" : "FAIL"}  ${name}${detail ? "  -> " + detail : ""}`);
  if (!ok) failed++;
};

const challenge = String(Date.now());
let r = await fetch(`${base}/webhooks/whatsapp?hub.mode=subscribe&hub.verify_token=${encodeURIComponent(verifyToken)}&hub.challenge=${challenge}`);
check("verify handshake returns challenge", r.status === 200 && (await r.text()) === challenge, `HTTP ${r.status}`);

const wamid = `wamid.SMOKE${crypto.randomBytes(8).toString("hex")}`;
const body = JSON.stringify({
  object: "whatsapp_business_account",
  entry: [{ id: "smoke", changes: [{ field: "messages", value: {
    messaging_product: "whatsapp",
    contacts: [{ wa_id: from, profile: { name: "Smoke Test" } }],
    messages: [{ from, id: wamid, timestamp: String(Math.floor(Date.now() / 1000)), type: "text", text: { body: text } }],
  } }] }],
});
const sign = (b) => "sha256=" + crypto.createHmac("sha256", secret).update(b).digest("hex");
const post = (b, sig) => fetch(`${base}/webhooks/whatsapp`, { method: "POST", headers: { "content-type": "application/json", "x-hub-signature-256": sig }, body: b });

r = await post(body, "sha256=" + "0".repeat(64));
check("bad signature rejected (401)", r.status === 401, `HTTP ${r.status}`);

r = await post(body, sign(body));
const j = await r.json().catch(() => ({}));
check("signed inbound message accepted (200)", r.status === 200, JSON.stringify(j));

r = await post(body, sign(body));
const j2 = await r.json().catch(() => ({}));
check("duplicate wamid skipped", r.status === 200 && j2.duplicatesSkipped === 1, JSON.stringify(j2));

r = await fetch(`${base}/api/whatsapp/health`);
console.log("health:", JSON.stringify(await r.json().catch(() => ({}))));
console.log(`mode: ${j.captureOnly ? "CAPTURE_ONLY (replies will NOT change task status)" : "AUTO_UPDATE_TASKS"}`);
process.exit(failed ? 1 : 0);
