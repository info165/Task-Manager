import assert from "node:assert/strict";
import crypto from "node:crypto";
import { AddressInfo } from "node:net";
import { after, before, beforeEach, test } from "node:test";
import { Timestamp } from "firebase-admin/firestore";
import { createApp } from "../src/app";
import { loadConfig } from "../src/config";
import { FirebaseServices, initFirebaseServices } from "../src/firebase";
import { MetaCloudWhatsAppProvider } from "../src/whatsapp/provider";
import { FunscholarWhatsAppService } from "../src/whatsapp/service";

const EMULATOR_HOST = process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085";
process.env.FIRESTORE_EMULATOR_HOST = EMULATOR_HOST;

const ACCESS_TOKEN = "EAAG_TEST_SUPER_SECRET_TOKEN_NEVER_EXPOSE";
const PHONE_NUMBER_ID = "123456789012345";
const WABA_ID = "987654321098765";
const APP_SECRET = "capture_test_app_secret";
const VERIFY_TOKEN = "capture_test_verify_token_12345";

function signBody(bodyStr: string): string {
  const sig = crypto
    .createHmac("sha256", APP_SECRET)
    .update(Buffer.from(bodyStr, "utf8"))
    .digest("hex");
  return `sha256=${sig}`;
}

let firebase: FirebaseServices;
let service: FunscholarWhatsAppService;
let baseUrl: string;
let server: ReturnType<ReturnType<typeof createApp>["listen"]>;

async function clearCollection(name: string) {
  const snap = await firebase.db.collection(name).get();
  for (const doc of snap.docs) {
    await doc.ref.delete();
  }
}

before(async () => {
  // Stub outbound Meta Graph API calls so LIVE checkHealth returns Graph 200 without external network
  const metaFetchStub = (async (input: RequestInfo | URL) => {
    const urlStr = typeof input === "string" ? input : input.toString();
    assert.ok(urlStr.startsWith("https://graph.facebook.com/"));
    return new Response(
      JSON.stringify({
        id: PHONE_NUMBER_ID,
        display_phone_number: "+91 98000 00000",
        verified_name: "Funscholar Test",
      }),
      { status: 200, headers: { "Content-Type": "application/json" } }
    );
  }) as typeof fetch;

  // Omit WHATSAPP_WEBHOOK_AUTO_UPDATE_TASKS -> verifies default CAPTURE_ONLY mode
  const config = loadConfig({
    GOOGLE_CLOUD_PROJECT: "demo-no-project",
    WHATSAPP_PROVIDER_MODE: "live",
    META_WHATSAPP_ACCESS_TOKEN: ACCESS_TOKEN,
    META_WHATSAPP_PHONE_NUMBER_ID: PHONE_NUMBER_ID,
    META_WHATSAPP_BUSINESS_ACCOUNT_ID: WABA_ID,
    META_APP_SECRET: APP_SECRET,
    META_WEBHOOK_VERIFY_TOKEN: VERIFY_TOKEN,
    SCHEDULER_SHARED_SECRET: "capture_sched_secret",
  });
  assert.equal(config.webhookAutoUpdateTasks, false);

  firebase = initFirebaseServices(config);
  const provider = new MetaCloudWhatsAppProvider(config, metaFetchStub);
  service = new FunscholarWhatsAppService(config, firebase, provider);
  const app = createApp({ config, firebase, provider, service });

  await new Promise<void>((resolve) => {
    server = app.listen(0, "127.0.0.1", () => resolve());
  });
  const addr = server.address() as AddressInfo;
  baseUrl = `http://127.0.0.1:${addr.port}`;
});

after(async () => {
  if (server) {
    await new Promise<void>((resolve) => server.close(() => resolve()));
  }
});

beforeEach(async () => {
  await Promise.all([
    clearCollection("users"),
    clearCollection("tasks"),
    clearCollection("taskAssignments"),
    clearCollection("whatsappMessages"),
    clearCollection("whatsappWebhookEvents"),
    clearCollection("inboundWhatsAppEvents"),
    clearCollection("systemSettings"),
  ]);
});

test("GET /api/whatsapp/health never reports CONNECTED before GET /webhooks/whatsapp succeeds and never exposes secrets", async () => {
  // 1. Before Meta webhook verification: even though Graph API is reachable, connectionStatus MUST NOT be CONNECTED
  const preHealthRes = await fetch(`${baseUrl}/api/whatsapp/health`);
  assert.equal(preHealthRes.status, 200);
  const preText = await preHealthRes.text();
  assert.ok(!preText.includes(ACCESS_TOKEN), "Health endpoint must never return access token");
  assert.ok(!preText.includes(APP_SECRET), "Health endpoint must never return app secret");
  assert.ok(!preText.includes(VERIFY_TOKEN), "Health endpoint must never return verify token");

  const preHealth = JSON.parse(preText) as {
    ok: boolean;
    backendStatus: string;
    firebaseStatus: string;
    webhookStatus: string;
    webhookVerified: boolean;
    webhookProcessingMode: string;
    connectionStatus: string;
    connected: boolean;
  };
  assert.equal(preHealth.ok, true);
  assert.equal(preHealth.backendStatus, "OK");
  assert.equal(preHealth.firebaseStatus, "CONNECTED");
  assert.equal(preHealth.webhookStatus, "AWAITING_VERIFICATION");
  assert.equal(preHealth.webhookVerified, false);
  assert.equal(preHealth.webhookProcessingMode, "CAPTURE_ONLY");
  assert.equal(preHealth.connected, false);
  assert.notEqual(preHealth.connectionStatus, "CONNECTED");

  // 2. Wrong verify_token or hub.mode returns 403 and keeps webhookVerified=false
  const badVerify = await fetch(
    `${baseUrl}/webhooks/whatsapp?hub.mode=subscribe&hub.verify_token=wrong_token&hub.challenge=verify_99`
  );
  assert.equal(badVerify.status, 403);

  const badMode = await fetch(
    `${baseUrl}/webhooks/whatsapp?hub.mode=unsubscribe&hub.verify_token=${VERIFY_TOKEN}&hub.challenge=verify_99`
  );
  assert.equal(badMode.status, 403);

  const stillPre = (await (await fetch(`${baseUrl}/api/whatsapp/health`)).json()) as {
    webhookVerified: boolean;
    webhookStatus: string;
  };
  assert.equal(stillPre.webhookVerified, false);
  assert.equal(stillPre.webhookStatus, "AWAITING_VERIFICATION");

  // 3. Valid Meta GET /webhooks/whatsapp handshake returns challenge plain text & transitions health to CONNECTED
  const goodVerify = await fetch(
    `${baseUrl}/webhooks/whatsapp?hub.mode=subscribe&hub.verify_token=${VERIFY_TOKEN}&hub.challenge=verify_99`
  );
  assert.equal(goodVerify.status, 200);
  assert.ok(goodVerify.headers.get("content-type")?.includes("text/plain"));
  assert.equal(await goodVerify.text(), "verify_99");

  const postHealth = (await (await fetch(`${baseUrl}/api/whatsapp/health`)).json()) as {
    webhookStatus: string;
    webhookVerified: boolean;
    connectionStatus: string;
    connected: boolean;
    lastWebhookVerifiedAt: string | null;
  };
  assert.equal(postHealth.webhookStatus, "CONNECTED");
  assert.equal(postHealth.webhookVerified, true);
  assert.equal(postHealth.connectionStatus, "CONNECTED");
  assert.equal(postHealth.connected, true);
  assert.ok(postHealth.lastWebhookVerifiedAt);
});

test("POST /webhooks/whatsapp in capture-only mode saves all 5 event types in Firestore, deduplicates by wamid, and never mutates tasks", async () => {
  const now = Timestamp.now();
  const deadline = Timestamp.fromMillis(Date.now() + 24 * 60 * 60 * 1000);

  await firebase.db.collection("users").doc("emp_cap_1").set({
    userId: "emp_cap_1",
    name: "Aarav Capture",
    email: "aarav.cap@funscholar.com",
    mobileNumber: "+919876543210",
    whatsappNumber: "+919876543210",
    department: "Operations",
    role: "EMPLOYEE",
    reportingManagerId: "mgr_1",
    reportingManagerName: "Manager",
    managerUids: ["mgr_1"],
    teamIds: [],
    active: true,
    notificationsEnabled: true,
    createdBy: "admin_1",
    createdAt: now,
    updatedAt: now,
  });

  await firebase.db.collection("tasks").doc("FS-2026-00077").set({
    taskCode: "FS-2026-00077",
    title: "Verify Lab Inventory",
    description: "Capture mode task.",
    additionalInstructions: "",
    createdBy: "mgr_1",
    createdByName: "Manager",
    assignedEmployeeIds: ["emp_cap_1"],
    assignedEmployeeNames: ["Aarav Capture"],
    teamId: "",
    teamName: "",
    department: "Operations",
    priority: "HIGH",
    status: "ASSIGNED",
    deadlineAt: deadline,
    completionRemarks: "",
    attachmentLinks: [],
    evidenceLinks: [],
    managerUids: ["mgr_1"],
    viewerUids: ["mgr_1", "emp_cap_1"],
    createdAt: now,
    updatedAt: now,
  });

  await firebase.db
    .collection("taskAssignments")
    .doc("FS-2026-00077_emp_cap_1")
    .set({
      taskId: "FS-2026-00077",
      taskCode: "FS-2026-00077",
      taskTitle: "Verify Lab Inventory",
      department: "Operations",
      priority: "HIGH",
      employeeId: "emp_cap_1",
      employeeName: "Aarav Capture",
      employeeWhatsapp: "+919876543210",
      managerId: "mgr_1",
      createdBy: "mgr_1",
      status: "ASSIGNED",
      employeeRemarks: "",
      reviewRemarks: "",
      evidenceLinks: [],
      viewerUids: ["mgr_1", "emp_cap_1"],
      deadlineAt: deadline,
      createdAt: now,
      updatedAt: now,
    });

  // Outbound log to correlate delivery / read / failed status updates
  await firebase.db.collection("whatsappMessages").doc("out_msg_77").set({
    taskId: "FS-2026-00077",
    taskCode: "FS-2026-00077",
    assignmentId: "FS-2026-00077_emp_cap_1",
    recipientUserId: "emp_cap_1",
    recipientName: "Aarav Capture",
    recipientPhoneE164: "+919876543210",
    direction: "OUTBOUND",
    templateName: "task_assignment",
    messageBody: "Task assigned",
    deliveryStatus: "SENT",
    mode: "LIVE",
    externalMessageId: "wamid.out.77",
    createdBy: "mgr_1",
    viewerUids: ["mgr_1", "emp_cap_1"],
    createdAt: now,
  });

  const batchPayload = JSON.stringify({
    object: "whatsapp_business_account",
    entry: [
      {
        changes: [
          {
            field: "messages",
            value: {
              contacts: [{ wa_id: "919876543210", profile: { name: "Aarav Capture" } }],
              messages: [
                {
                  id: "wamid.in.text.1",
                  from: "919876543210",
                  timestamp: "1710000100",
                  type: "text",
                  text: { body: "DONE FS-2026-00077 Finished checking lab kits" },
                },
                {
                  id: "wamid.in.btn.1",
                  from: "919876543210",
                  timestamp: "1710000105",
                  type: "interactive",
                  interactive: {
                    type: "button_reply",
                    button_reply: { id: "CMD:ACCEPT:FS-2026-00077", title: "YES" },
                  },
                },
              ],
              statuses: [
                {
                  id: "wamid.out.77",
                  status: "delivered",
                  timestamp: "1710000110",
                  recipient_id: "919876543210",
                },
                {
                  id: "wamid.out.77",
                  status: "read",
                  timestamp: "1710000120",
                  recipient_id: "919876543210",
                },
                {
                  id: "wamid.out.failed.88",
                  status: "failed",
                  timestamp: "1710000130",
                  recipient_id: "919811112222",
                  errors: [
                    {
                      code: 131026,
                      title: "Message undeliverable",
                      message: "Recipient phone number not on WhatsApp",
                    },
                  ],
                },
              ],
            },
          },
        ],
      },
    ],
  });

  // Invalid signature must be rejected
  const badSig = await fetch(`${baseUrl}/webhooks/whatsapp`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "X-Hub-Signature-256": "sha256=" + "a".repeat(64),
    },
    body: batchPayload,
  });
  assert.equal(badSig.status, 401);

  // Valid signature accepts & saves all 5 events cleanly
  const okRes = await fetch(`${baseUrl}/webhooks/whatsapp`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "X-Hub-Signature-256": signBody(batchPayload),
    },
    body: batchPayload,
  });
  assert.equal(okRes.status, 200);
  const okJson = (await okRes.json()) as {
    ok: boolean;
    processedMessages: number;
    processedStatuses: number;
    duplicatesSkipped: number;
    captureOnly: boolean;
  };
  assert.equal(okJson.ok, true);
  assert.equal(okJson.captureOnly, true);
  assert.equal(okJson.processedMessages, 2);
  assert.equal(okJson.processedStatuses, 3);
  assert.equal(okJson.duplicatesSkipped, 0);

  // Task & Assignment MUST remain UNCHANGED (ASSIGNED) in capture-only mode!
  const taskSnap = await firebase.db.collection("tasks").doc("FS-2026-00077").get();
  const assignSnap = await firebase.db
    .collection("taskAssignments")
    .doc("FS-2026-00077_emp_cap_1")
    .get();
  assert.equal(taskSnap.data()?.status, "ASSIGNED");
  assert.equal(assignSnap.data()?.status, "ASSIGNED");

  // All 5 webhook events persisted with exact categories in whatsappWebhookEvents
  const textEvt = (
    await firebase.db.collection("whatsappWebhookEvents").doc("msg_wamid.in.text.1").get()
  ).data()!;
  assert.equal(textEvt.eventCategory, "INCOMING_TEXT_MESSAGE");
  assert.equal(textEvt.captureOnly, true);
  assert.equal(textEvt.textBody, "DONE FS-2026-00077 Finished checking lab kits");

  const btnEvt = (
    await firebase.db.collection("whatsappWebhookEvents").doc("msg_wamid.in.btn.1").get()
  ).data()!;
  assert.equal(btnEvt.eventCategory, "INTERACTIVE_BUTTON_RESPONSE");
  assert.equal(btnEvt.buttonId, "CMD:ACCEPT:FS-2026-00077");
  assert.equal(btnEvt.buttonTitle, "YES");

  const delivEvt = (
    await firebase.db.collection("whatsappWebhookEvents").doc("status_wamid.out.77_DELIVERED").get()
  ).data()!;
  assert.equal(delivEvt.eventCategory, "MESSAGE_DELIVERY_STATUS");

  const readEvt = (
    await firebase.db.collection("whatsappWebhookEvents").doc("status_wamid.out.77_READ").get()
  ).data()!;
  assert.equal(readEvt.eventCategory, "READ_RECEIPT");

  const failEvt = (
    await firebase.db
      .collection("whatsappWebhookEvents")
      .doc("status_wamid.out.failed.88_FAILED")
      .get()
  ).data()!;
  assert.equal(failEvt.eventCategory, "FAILED_MESSAGE_STATUS");
  assert.equal(failEvt.errorCode, 131026);

  // Outbound log reflects latest read receipt
  const updatedOutMsg = (
    await firebase.db.collection("whatsappMessages").doc("out_msg_77").get()
  ).data()!;
  assert.equal(updatedOutMsg.deliveryStatus, "READ");
  assert.ok(updatedOutMsg.readAt);

  // Duplicate delivery (even with updated status timestamp) is deduplicated cleanly
  const dupRes = await fetch(`${baseUrl}/webhooks/whatsapp`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "X-Hub-Signature-256": signBody(batchPayload),
    },
    body: batchPayload,
  });
  assert.equal(dupRes.status, 200);
  const dupJson = (await dupRes.json()) as {
    processedMessages: number;
    processedStatuses: number;
    duplicatesSkipped: number;
  };
  assert.equal(dupJson.processedMessages, 0);
  assert.equal(dupJson.processedStatuses, 0);
  assert.equal(dupJson.duplicatesSkipped, 5);
});
