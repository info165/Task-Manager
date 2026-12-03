import assert from "node:assert/strict";
import crypto from "node:crypto";
import { test } from "node:test";
import { Timestamp } from "firebase-admin/firestore";
import { getCredentialStatus, loadConfig } from "../src/config";
import {
  normalizePhoneToE164,
  parseWhatsAppCommand,
} from "../src/whatsapp/commandParser";
import {
  MetaCloudWhatsAppProvider,
  verifyMetaWebhookSignature,
} from "../src/whatsapp/provider";
import { isWithinCustomerServiceWindow } from "../src/whatsapp/service";
import {
  buildCompletionAcknowledgementTemplate,
  buildTaskAssignmentTemplate,
  buildTaskReminderTemplate,
} from "../src/whatsapp/templates";

test("loadConfig defaults to MOCK mode when Meta credentials are missing", () => {
  const cfg = loadConfig({});
  assert.equal(cfg.effectiveProviderMode, "MOCK");
  const credStatus = getCredentialStatus(cfg);
  assert.equal(credStatus.allRequiredForLiveConfigured, false);
  assert.equal(credStatus.hasAccessToken, false);
});

test("loadConfig activates LIVE mode when all required Meta credentials exist", () => {
  const cfg = loadConfig({
    META_WHATSAPP_ACCESS_TOKEN: "tok",
    META_WHATSAPP_PHONE_NUMBER_ID: "123456",
    META_APP_SECRET: "sec",
    META_WEBHOOK_VERIFY_TOKEN: "ver",
  });
  assert.equal(cfg.effectiveProviderMode, "LIVE");
  assert.equal(getCredentialStatus(cfg).allRequiredForLiveConfigured, true);
});

test("loadConfig throws if WHATSAPP_PROVIDER_MODE=live without credentials", () => {
  assert.throws(() =>
    loadConfig({
      WHATSAPP_PROVIDER_MODE: "live",
    })
  );
});

test("parseWhatsAppCommand parses text commands, remarks, and quick-reply button payloads", () => {
  const accept = parseWhatsAppCommand("ACCEPT FS-2026-00001");
  assert.equal(accept.verb, "ACCEPT");
  assert.equal(accept.taskCode, "FS-2026-00001");

  const done = parseWhatsAppCommand("done fs-2026-00042 Audited all 5 labs");
  assert.equal(done.verb, "DONE");
  assert.equal(done.taskCode, "FS-2026-00042");
  assert.equal(done.remarks, "Audited all 5 labs");

  const btn = parseWhatsAppCommand("CMD:START:FS-2026-00007", "BUTTON");
  assert.equal(btn.verb, "START");
  assert.equal(btn.taskCode, "FS-2026-00007");
  assert.equal(btn.source, "BUTTON");

  const missingTask = parseWhatsAppCommand("DONE");
  assert.equal(missingTask.verb, "DONE");
  assert.equal(missingTask.taskCode, null);

  assert.equal(normalizePhoneToE164("919876543210"), "+919876543210");
  assert.equal(normalizePhoneToE164("invalid"), null);
});

test("verifyMetaWebhookSignature validates raw Buffer HMAC-SHA256 strictly", () => {
  const secret = "test_app_secret_123";
  const body = Buffer.from('{"object":"whatsapp_business_account"}', "utf8");
  const digest = crypto.createHmac("sha256", secret).update(body).digest("hex");
  const validHeader = `sha256=${digest}`;

  assert.equal(verifyMetaWebhookSignature(body, validHeader, secret), true);
  assert.equal(verifyMetaWebhookSignature(body, "sha256=deadbeef", secret), false);
  assert.equal(verifyMetaWebhookSignature(Buffer.from('{"tampered":true}'), validHeader, secret), false);
  assert.equal(verifyMetaWebhookSignature(body, undefined, secret), false);
});

test("isWithinCustomerServiceWindow enforces strict 24-hour boundary", () => {
  const now = 1_700_000_000_000;
  const twoHoursAgo = Timestamp.fromMillis(now - 2 * 60 * 60 * 1000);
  const twentyFiveHoursAgo = Timestamp.fromMillis(now - 25 * 60 * 60 * 1000);

  assert.equal(isWithinCustomerServiceWindow(twoHoursAgo, now), true);
  assert.equal(isWithinCustomerServiceWindow(twentyFiveHoursAgo, now), false);
  assert.equal(isWithinCustomerServiceWindow(null, now), false);
});

test("WhatsApp templates always embed Task ID and required fields", () => {
  const assigned = buildTaskAssignmentTemplate(
    {
      employeeName: "Aarav",
      taskCode: "FS-2026-00001",
      taskTitle: "Inspect Robotics Kits",
      taskDescription: "Verify 20 kits before shipment.",
      priority: "HIGH",
      deadlineFormatted: "10 Dec 2026, 05:00 PM IST",
      instructions: "Upload photo proof.",
    },
    "en_US"
  );
  assert.equal(assigned.payload.template.name, "task_assignment");
  assert.ok(assigned.previewBody.includes("FS-2026-00001"));
  assert.ok(assigned.previewBody.includes("ACCEPT FS-2026-00001"));

  const reminder = buildTaskReminderTemplate(
    "overdue_task",
    {
      employeeName: "Aarav",
      taskCode: "FS-2026-00001",
      taskTitle: "Inspect Robotics Kits",
      priority: "HIGH",
      deadlineFormatted: "10 Dec 2026, 05:00 PM IST",
    },
    "en_US"
  );
  assert.equal(reminder.payload.template.name, "overdue_task");
  assert.ok(reminder.previewBody.includes("FS-2026-00001"));

  const ack = buildCompletionAcknowledgementTemplate(
    {
      employeeName: "Aarav",
      taskCode: "FS-2026-00001",
      taskTitle: "Inspect Robotics Kits",
      submittedAtFormatted: "10 Dec 2026, 04:00 PM IST",
    },
    "en_US"
  );
  assert.equal(ack.payload.template.name, "completion_acknowledgement");
  assert.ok(ack.previewBody.includes("FS-2026-00001"));
});

test("MetaCloudWhatsAppProvider calls Graph API using server bearer token", async () => {
  const cfg = loadConfig({
    META_WHATSAPP_ACCESS_TOKEN: "secret_token_xyz",
    META_WHATSAPP_PHONE_NUMBER_ID: "99887766",
    META_APP_SECRET: "app_sec",
    META_WEBHOOK_VERIFY_TOKEN: "verify_sec",
    META_GRAPH_API_VERSION: "v23.0",
  });

  let capturedUrl = "";
  let capturedAuth = "";
  const mockFetch = (async (url: string | URL | Request, init?: RequestInit) => {
    capturedUrl = String(url);
    capturedAuth = (init?.headers as Record<string, string>)?.Authorization || "";
    return new Response(
      JSON.stringify({ messages: [{ id: "wamid.live123" }] }),
      { status: 200, headers: { "Content-Type": "application/json" } }
    );
  }) as typeof fetch;

  const provider = new MetaCloudWhatsAppProvider(cfg, mockFetch);
  const { payload } = buildTaskAssignmentTemplate(
    {
      employeeName: "Priya",
      taskCode: "FS-2026-00009",
      taskTitle: "Curriculum QA",
      taskDescription: "Check unit tests",
      priority: "MEDIUM",
      deadlineFormatted: "12 Dec 2026",
      instructions: "None",
    },
    "en_US"
  );

  const res = await provider.sendMessage({ phoneE164: "+919876543210" }, payload);
  assert.equal(capturedUrl, "https://graph.facebook.com/v23.0/99887766/messages");
  assert.equal(capturedAuth, "Bearer secret_token_xyz");
  assert.equal(res.deliveryStatus, "SENT");
  assert.equal(res.externalMessageId, "wamid.live123");
});

test("MetaCloudWhatsAppProvider degrades gracefully on HTTP 500, network errors, and missing phone", async () => {
  const cfg = loadConfig({
    META_WHATSAPP_ACCESS_TOKEN: "secret_token_xyz",
    META_WHATSAPP_PHONE_NUMBER_ID: "99887766",
    META_APP_SECRET: "app_sec",
    META_WEBHOOK_VERIFY_TOKEN: "verify_sec",
  });

  const { payload } = buildTaskReminderTemplate(
    "overdue_task",
    {
      employeeName: "Ravi",
      taskCode: "FS-2026-00012",
      taskTitle: "Upload Lab Photos",
      priority: "CRITICAL",
      deadlineFormatted: "10 Dec 2026",
    },
    "en_US"
  );

  // 1. Missing phone & BSUID returns FAILED_CONFIG without throwing
  const providerNoNet = new MetaCloudWhatsAppProvider(cfg);
  const missingTargetRes = await providerNoNet.sendMessage({}, payload);
  assert.equal(missingTargetRes.deliveryStatus, "FAILED_CONFIG");

  // 2. Meta API 500 error returns FAILED_API safely
  const providerHttp500 = new MetaCloudWhatsAppProvider(cfg, (async () =>
    new Response(JSON.stringify({ error: { message: "Meta Graph temporary outage" } }), {
      status: 500,
    })) as typeof fetch);
  const err500Res = await providerHttp500.sendMessage({ phoneE164: "+919876543210" }, payload);
  assert.equal(err500Res.deliveryStatus, "FAILED_API");
  assert.ok(err500Res.errorMessage.includes("Meta Graph temporary outage"));

  // 3. Network failure returns FAILED_API cleanly
  const providerNetworkFail = new MetaCloudWhatsAppProvider(cfg, (async () => {
    throw new Error("ECONNREFUSED");
  }) as typeof fetch);
  const netErrRes = await providerNetworkFail.sendMessage({ phoneE164: "+919876543210" }, payload);
  assert.equal(netErrRes.deliveryStatus, "FAILED_API");
  assert.ok(netErrRes.errorMessage.includes("ECONNREFUSED"));

  const healthErr = await providerNetworkFail.checkHealth();
  assert.equal(healthErr.connected, false);
  assert.equal(healthErr.status, "NETWORK_ERROR");
});

test("parseWhatsAppCommand handles BLOCKED, HELP, and ambiguous messages cleanly", () => {
  const blocked = parseWhatsAppCommand("BLOCKED FS-2026-00015 Waiting for printer toner");
  assert.equal(blocked.verb, "BLOCKED");
  assert.equal(blocked.taskCode, "FS-2026-00015");
  assert.equal(blocked.remarks, "Waiting for printer toner");

  const helpBare = parseWhatsAppCommand("help");
  assert.equal(helpBare.verb, "HELP");
  assert.equal(helpBare.taskCode, null);

  const unrecognized = parseWhatsAppCommand("hello when is lunch");
  assert.equal(unrecognized.verb, null);
  assert.equal(unrecognized.taskCode, null);
});
