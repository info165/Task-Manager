import assert from "node:assert/strict";
import { test } from "node:test";
import { loadConfig } from "../src/config";
import { FetchLike, forwardWebhook, parseForwardUrls } from "../src/whatsapp/forwarder";

test("parseForwardUrls keeps only https URLs", () => {
  assert.deepEqual(parseForwardUrls(" https://a.example/x , http://b.example/y,,javascript:alert(1), https://c.example/z"),
    ["https://a.example/x", "https://c.example/z"]);
  assert.deepEqual(parseForwardUrls(undefined), []);
});

test("config defaults: no forwarding, unknown-sender auto-reply stays on", () => {
  const c = loadConfig({} as NodeJS.ProcessEnv);
  assert.deepEqual(c.webhookForwardUrls, []);
  assert.equal(c.unlinkedSenderAutoReply, true);
  assert.equal(c.clarificationAutoReply, true);
  const d = loadConfig({ WEBHOOK_FORWARD_URLS: "https://r.example/hook", UNLINKED_SENDER_AUTOREPLY: "false", CLARIFICATION_AUTOREPLY: "false" } as NodeJS.ProcessEnv);
  assert.deepEqual(d.webhookForwardUrls, ["https://r.example/hook"]);
  assert.equal(d.unlinkedSenderAutoReply, false);
  assert.equal(d.clarificationAutoReply, false);
});

test("forwardWebhook re-posts the exact bytes with Meta's signature", async () => {
  const seen: Array<{ url: string; headers: Record<string, string>; body: Buffer }> = [];
  const fake: FetchLike = async (url, init) => { seen.push({ url, headers: init.headers, body: init.body }); return { status: 200 }; };
  const body = Buffer.from('{"entry":[{"id":"1"}]}');
  const out = await forwardWebhook(["https://r.example/hook"], body, "sha256=abc", fake);
  assert.deepEqual(out, [{ url: "https://r.example/hook", status: 200 }]);
  assert.equal(seen[0].headers["x-hub-signature-256"], "sha256=abc");
  assert.ok(seen[0].body.equals(body));
});

test("forwardWebhook never throws when the receiver fails, and skips unsigned events", async () => {
  const boom: FetchLike = async () => { throw new Error("down"); };
  const out = await forwardWebhook(["https://r.example/hook"], Buffer.from("{}"), "sha256=abc", boom);
  assert.deepEqual(out, [{ url: "https://r.example/hook", status: "error" }]);
  assert.deepEqual(await forwardWebhook(["https://r.example/hook"], Buffer.from("{}"), undefined, boom), []);
});
