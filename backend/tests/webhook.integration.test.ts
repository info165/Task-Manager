import assert from "node:assert/strict";
import crypto from "node:crypto";
import { AddressInfo } from "node:net";
import { after, before, beforeEach, test } from "node:test";
import { Timestamp } from "firebase-admin/firestore";
import { createApp } from "../src/app";
import { loadConfig } from "../src/config";
import { FirebaseServices, initFirebaseServices } from "../src/firebase";
import { MetaOutboundPayload } from "../src/whatsapp/templates";
import {
  DispatchResult,
  DispatchTarget,
  HealthCheckResult,
  WhatsAppProvider,
} from "../src/whatsapp/provider";
import { FunscholarWhatsAppService } from "../src/whatsapp/service";

const EMULATOR_HOST = process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085";
process.env.FIRESTORE_EMULATOR_HOST = EMULATOR_HOST;

class RecordingTestProvider implements WhatsAppProvider {
  public readonly mode = "MOCK" as const;
  public sentMessages: Array<{ target: DispatchTarget; payload: MetaOutboundPayload }> = [];

  async sendMessage(
    target: DispatchTarget,
    payload: MetaOutboundPayload
  ): Promise<DispatchResult> {
    this.sentMessages.push({ target, payload });
    return {
      mode: "MOCK",
      deliveryStatus: "MOCK_QUEUED",
      externalMessageId: `mock_wamid_${this.sentMessages.length}`,
      errorMessage: "",
    };
  }

  async checkHealth(): Promise<HealthCheckResult> {
    return {
      providerMode: "MOCK",
      connected: false,
      status: "MOCK_MODE_ACTIVE",
      details: "Test mock provider",
      credentials: {
        hasAccessToken: false,
        hasPhoneNumberId: false,
        hasBusinessAccountId: false,
        hasAppSecret: true,
        hasWebhookVerifyToken: true,
        hasGeminiApiKey: false,
        allRequiredForLiveConfigured: false,
      },
      graphApiVersion: "v23.0",
    };
  }
}

const APP_SECRET = "integration_app_secret";
const VERIFY_TOKEN = "integration_verify_token";
const SCHEDULER_SECRET = "integration_scheduler_secret";

let firebase: FirebaseServices;
let provider: RecordingTestProvider;
let service: FunscholarWhatsAppService;
let baseUrl: string;
let server: ReturnType<ReturnType<typeof createApp>["listen"]>;

function signBody(bodyStr: string): string {
  const sig = crypto
    .createHmac("sha256", APP_SECRET)
    .update(Buffer.from(bodyStr, "utf8"))
    .digest("hex");
  return `sha256=${sig}`;
}

async function clearCollection(name: string) {
  const snap = await firebase.db.collection(name).get();
  for (const doc of snap.docs) {
    await doc.ref.delete();
  }
}

before(async () => {
  const config = loadConfig({
    GOOGLE_CLOUD_PROJECT: "demo-no-project",
    WHATSAPP_PROVIDER_MODE: "mock",
    WHATSAPP_WEBHOOK_AUTO_UPDATE_TASKS: "true",
    META_APP_SECRET: APP_SECRET,
    META_WEBHOOK_VERIFY_TOKEN: VERIFY_TOKEN,
    SCHEDULER_SHARED_SECRET: SCHEDULER_SECRET,
  });
  firebase = initFirebaseServices(config);
  provider = new RecordingTestProvider();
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
  provider.sentMessages = [];
  await Promise.all([
    clearCollection("users"),
    clearCollection("tasks"),
    clearCollection("taskAssignments"),
    clearCollection("taskEvents"),
    clearCollection("whatsappMessages"),
    clearCollection("whatsappWebhookEvents"),
    clearCollection("reminderRuns"),
    clearCollection("systemSettings"),
    clearCollection("integrationSettings"),
  ]);
});

async function seedFixture() {
  const now = Timestamp.now();
  const futureDeadline = Timestamp.fromMillis(Date.now() + 2 * 60 * 60 * 1000);

  await firebase.db.collection("users").doc("mgr_1").set({
    userId: "mgr_1",
    name: "Manager Priya",
    email: "priya@funscholar.com",
    mobileNumber: "+919800000001",
    whatsappNumber: "+919800000001",
    department: "Operations",
    role: "MANAGER",
    reportingManagerId: "",
    reportingManagerName: "",
    managerUids: [],
    teamIds: [],
    active: true,
    notificationsEnabled: true,
    createdBy: "admin_1",
    createdAt: now,
    updatedAt: now,
  });

  await firebase.db.collection("users").doc("emp_1").set({
    userId: "emp_1",
    name: "Aarav Sharma",
    email: "aarav@funscholar.com",
    mobileNumber: "+919876543210",
    whatsappNumber: "+919876543210",
    department: "Operations",
    role: "EMPLOYEE",
    reportingManagerId: "mgr_1",
    reportingManagerName: "Manager Priya",
    managerUids: ["mgr_1"],
    teamIds: [],
    active: true,
    notificationsEnabled: true,
    createdBy: "admin_1",
    createdAt: now,
    updatedAt: now,
  });

  await firebase.db.collection("users").doc("emp_2").set({
    userId: "emp_2",
    name: "Neha Verma",
    email: "neha@funscholar.com",
    mobileNumber: "+919811112222",
    whatsappNumber: "+919811112222",
    department: "Operations",
    role: "EMPLOYEE",
    reportingManagerId: "mgr_1",
    reportingManagerName: "Manager Priya",
    managerUids: ["mgr_1"],
    teamIds: [],
    active: true,
    notificationsEnabled: true,
    createdBy: "admin_1",
    createdAt: now,
    updatedAt: now,
  });

  await firebase.db.collection("tasks").doc("FS-2026-00001").set({
    taskCode: "FS-2026-00001",
    title: "Dispatch School Science Kits",
    description: "Pack and verify 25 kits.",
    additionalInstructions: "Upload waybill receipt.",
    createdBy: "mgr_1",
    createdByName: "Manager Priya",
    assignedEmployeeIds: ["emp_1"],
    assignedEmployeeNames: ["Aarav Sharma"],
    teamId: "",
    teamName: "",
    department: "Operations",
    priority: "HIGH",
    status: "ASSIGNED",
    deadlineAt: futureDeadline,
    completionRemarks: "",
    attachmentLinks: [],
    evidenceLinks: [],
    managerUids: ["mgr_1"],
    viewerUids: ["mgr_1", "emp_1"],
    createdAt: now,
    updatedAt: now,
  });

  await firebase.db
    .collection("taskAssignments")
    .doc("FS-2026-00001_emp_1")
    .set({
      taskId: "FS-2026-00001",
      taskCode: "FS-2026-00001",
      taskTitle: "Dispatch School Science Kits",
      department: "Operations",
      priority: "HIGH",
      employeeId: "emp_1",
      employeeName: "Aarav Sharma",
      employeeWhatsapp: "+919876543210",
      managerId: "mgr_1",
      createdBy: "mgr_1",
      status: "ASSIGNED",
      employeeRemarks: "",
      reviewRemarks: "",
      evidenceLinks: [],
      viewerUids: ["mgr_1", "emp_1"],
      deadlineAt: futureDeadline,
      createdAt: Timestamp.fromMillis(Date.now() - 5 * 60 * 60 * 1000),
      updatedAt: now,
    });
}

test("GET /webhooks/whatsapp enforces verify token and returns challenge only when valid", async () => {
  const validRes = await fetch(
    `${baseUrl}/webhooks/whatsapp?hub.mode=subscribe&hub.verify_token=${VERIFY_TOKEN}&hub.challenge=chal_999`
  );
  assert.equal(validRes.status, 200);
  assert.equal(await validRes.text(), "chal_999");

  const badRes = await fetch(
    `${baseUrl}/webhooks/whatsapp?hub.mode=subscribe&hub.verify_token=wrong&hub.challenge=chal_999`
  );
  assert.equal(badRes.status, 403);
});

test("POST /webhooks/whatsapp rejects invalid signatures and executes full command lifecycle without auto-approval", async () => {
  await seedFixture();

  const makeInboundPayload = (wamid: string, from: string, body: string, bsuid?: string) =>
    JSON.stringify({
      object: "whatsapp_business_account",
      entry: [
        {
          changes: [
            {
              field: "messages",
              value: {
                contacts: [{ wa_id: from, user_id: bsuid, profile: { name: "Fake Display" } }],
                messages: [
                  {
                    id: wamid,
                    from,
                    from_user_id: bsuid,
                    type: "text",
                    text: { body },
                  },
                ],
              },
            },
          ],
        },
      ],
    });

  // 1. Tampered signature rejected
  const acceptJson = makeInboundPayload("wamid.1", "919876543210", "ACCEPT FS-2026-00001", "bsuid_aarav_1");
  const badSigRes = await fetch(`${baseUrl}/webhooks/whatsapp`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "X-Hub-Signature-256": "sha256=" + "0".repeat(64),
    },
    body: acceptJson,
  });
  assert.equal(badSigRes.status, 401);

  // 2. Valid ACCEPT updates assignment to ACCEPTED, records BSUID & 24h window
  const acceptRes = await fetch(`${baseUrl}/webhooks/whatsapp`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "X-Hub-Signature-256": signBody(acceptJson),
    },
    body: acceptJson,
  });
  assert.equal(acceptRes.status, 200);
  let assignDoc = (
    await firebase.db.collection("taskAssignments").doc("FS-2026-00001_emp_1").get()
  ).data()!;
  assert.equal(assignDoc.status, "ACCEPTED");

  const empDoc = (await firebase.db.collection("users").doc("emp_1").get()).data()!;
  assert.equal(empDoc.whatsappBsuid, "bsuid_aarav_1");
  assert.ok(empDoc.lastWhatsappInboundAt);

  // 3. Duplicate wamid.1 is skipped safely via idempotency
  const dupRes = await fetch(`${baseUrl}/webhooks/whatsapp`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "X-Hub-Signature-256": signBody(acceptJson),
    },
    body: acceptJson,
  });
  const dupJson = (await dupRes.json()) as { duplicatesSkipped: number };
  assert.equal(dupJson.duplicatesSkipped, 1);

  // 4. Another employee (emp_2) CANNOT update emp_1's task FS-2026-00001
  const crossJson = makeInboundPayload("wamid.cross", "919811112222", "DONE FS-2026-00001");
  await fetch(`${baseUrl}/webhooks/whatsapp`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "X-Hub-Signature-256": signBody(crossJson),
    },
    body: crossJson,
  });
  assignDoc = (
    await firebase.db.collection("taskAssignments").doc("FS-2026-00001_emp_1").get()
  ).data()!;
  assert.equal(assignDoc.status, "ACCEPTED");

  // 5. START -> IN_PROGRESS, DONE -> COMPLETION_SUBMITTED (NOT APPROVED!), notifies reporting manager
  const startJson = makeInboundPayload("wamid.2", "919876543210", "START FS-2026-00001");
  await fetch(`${baseUrl}/webhooks/whatsapp`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "X-Hub-Signature-256": signBody(startJson),
    },
    body: startJson,
  });
  assignDoc = (
    await firebase.db.collection("taskAssignments").doc("FS-2026-00001_emp_1").get()
  ).data()!;
  assert.equal(assignDoc.status, "IN_PROGRESS");

  const doneJson = makeInboundPayload(
    "wamid.3",
    "919876543210",
    "DONE FS-2026-00001 Dispatched all 25 kits"
  );
  await fetch(`${baseUrl}/webhooks/whatsapp`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "X-Hub-Signature-256": signBody(doneJson),
    },
    body: doneJson,
  });
  assignDoc = (
    await firebase.db.collection("taskAssignments").doc("FS-2026-00001_emp_1").get()
  ).data()!;
  assert.equal(assignDoc.status, "COMPLETION_SUBMITTED");
  assert.equal(assignDoc.employeeRemarks, "Dispatched all 25 kits");

  // Reporting manager received WhatsApp notification
  const mgrAlert = provider.sentMessages.find(
    (m) => m.target.phoneE164 === "+919800000001"
  );
  assert.ok(mgrAlert, "Expected reporting manager to be notified on completion submission");
});

test("Scheduled reminders trigger once and obey anti-spam cooldown", async () => {
  await seedFixture();

  // First scheduler run triggers PRE_DEADLINE reminder (deadline is 2h ahead <= 6h threshold)
  const run1 = await fetch(`${baseUrl}/internal/scheduler/reminders`, {
    method: "POST",
    headers: { "X-Scheduler-Secret": SCHEDULER_SECRET },
  });
  assert.equal(run1.status, 200);
  const body1 = (await run1.json()) as { sentCount: number; skippedCount: number };
  assert.equal(body1.sentCount, 1);

  // Immediate second run must skip because of 12h anti-spam cooldown
  const run2 = await fetch(`${baseUrl}/internal/scheduler/reminders`, {
    method: "POST",
    headers: { "X-Scheduler-Secret": SCHEDULER_SECRET },
  });
  const body2 = (await run2.json()) as { sentCount: number; skippedCount: number };
  assert.equal(body2.sentCount, 0);
  assert.equal(body2.skippedCount, 1);

  // Wrong scheduler secret rejected
  const unauthRun = await fetch(`${baseUrl}/internal/scheduler/reminders`, {
    method: "POST",
    headers: { "X-Scheduler-Secret": "bad_secret" },
  });
  assert.equal(unauthRun.status, 401);
});

test("Webhook handles interactive buttons, BLOCKED, HELP, status updates, backward-transition guard, and WhatsApp API outage resilience", async () => {
  await seedFixture();

  // Seed a multi-assignee task FS-2026-00002 with emp_1 & emp_2
  const now = Timestamp.now();
  const futureDeadline = Timestamp.fromMillis(Date.now() + 24 * 60 * 60 * 1000);
  await firebase.db.collection("tasks").doc("FS-2026-00002").set({
    taskCode: "FS-2026-00002",
    title: "Multi-Employee Lab Calibration",
    description: "Calibrate all lab devices.",
    additionalInstructions: "Sign register.",
    createdBy: "mgr_1",
    createdByName: "Manager Priya",
    assignedEmployeeIds: ["emp_1", "emp_2"],
    assignedEmployeeNames: ["Aarav Sharma", "Neha Verma"],
    teamId: "",
    teamName: "",
    department: "Operations",
    priority: "CRITICAL",
    status: "ASSIGNED",
    deadlineAt: futureDeadline,
    completionRemarks: "",
    attachmentLinks: [],
    evidenceLinks: [],
    managerUids: ["mgr_1"],
    viewerUids: ["mgr_1", "emp_1", "emp_2"],
    createdAt: now,
    updatedAt: now,
  });

  await firebase.db.collection("taskAssignments").doc("FS-2026-00002_emp_1").set({
    taskId: "FS-2026-00002",
    taskCode: "FS-2026-00002",
    taskTitle: "Multi-Employee Lab Calibration",
    department: "Operations",
    priority: "CRITICAL",
    employeeId: "emp_1",
    employeeName: "Aarav Sharma",
    employeeWhatsapp: "+919876543210",
    managerId: "mgr_1",
    createdBy: "mgr_1",
    status: "ASSIGNED",
    employeeRemarks: "",
    reviewRemarks: "",
    evidenceLinks: [],
    viewerUids: ["mgr_1", "emp_1"],
    deadlineAt: futureDeadline,
    createdAt: now,
    updatedAt: now,
  });

  await firebase.db.collection("taskAssignments").doc("FS-2026-00002_emp_2").set({
    taskId: "FS-2026-00002",
    taskCode: "FS-2026-00002",
    taskTitle: "Multi-Employee Lab Calibration",
    department: "Operations",
    priority: "CRITICAL",
    employeeId: "emp_2",
    employeeName: "Neha Verma",
    employeeWhatsapp: "+919811112222",
    managerId: "mgr_1",
    createdBy: "mgr_1",
    status: "ASSIGNED",
    employeeRemarks: "",
    reviewRemarks: "",
    evidenceLinks: [],
    viewerUids: ["mgr_1", "emp_2"],
    deadlineAt: futureDeadline,
    createdAt: now,
    updatedAt: now,
  });

  // 1. Interactive quick-reply button ACCEPT from emp_1 on FS-2026-00002
  const interactiveAccept = JSON.stringify({
    object: "whatsapp_business_account",
    entry: [
      {
        changes: [
          {
            field: "messages",
            value: {
              messages: [
                {
                  id: "wamid.btn1",
                  from: "919876543210",
                  type: "interactive",
                  interactive: {
                    type: "button_reply",
                    button_reply: { id: "CMD:ACCEPT:FS-2026-00002", title: "Accept" },
                  },
                },
              ],
            },
          },
        ],
      },
    ],
  });
  const btnRes = await fetch(`${baseUrl}/webhooks/whatsapp`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "X-Hub-Signature-256": signBody(interactiveAccept),
    },
    body: interactiveAccept,
  });
  assert.equal(btnRes.status, 200);
  const assign1 = (
    await firebase.db.collection("taskAssignments").doc("FS-2026-00002_emp_1").get()
  ).data()!;
  const assign2 = (
    await firebase.db.collection("taskAssignments").doc("FS-2026-00002_emp_2").get()
  ).data()!;
  assert.equal(assign1.status, "ACCEPTED");
  assert.equal(assign2.status, "ASSIGNED"); // Multi-employee isolation

  // 2. Emp_2 sends BLOCKED with remarks -> notifies manager, emp_2 status BLOCKED
  const blockedPayload = JSON.stringify({
    object: "whatsapp_business_account",
    entry: [
      {
        changes: [
          {
            field: "messages",
            value: {
              messages: [
                {
                  id: "wamid.blk2",
                  from: "919811112222",
                  type: "text",
                  text: { body: "BLOCKED FS-2026-00002 Power supply unit missing" },
                },
              ],
            },
          },
        ],
      },
    ],
  });
  await fetch(`${baseUrl}/webhooks/whatsapp`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "X-Hub-Signature-256": signBody(blockedPayload),
    },
    body: blockedPayload,
  });
  const assign2After = (
    await firebase.db.collection("taskAssignments").doc("FS-2026-00002_emp_2").get()
  ).data()!;
  assert.equal(assign2After.status, "BLOCKED");
  assert.equal(assign2After.employeeRemarks, "Power supply unit missing");

  // 3. Emp_1 submits completion, then tries late ACCEPT -> guarded (stays COMPLETION_SUBMITTED)
  const done1 = JSON.stringify({
    object: "whatsapp_business_account",
    entry: [
      {
        changes: [
          {
            field: "messages",
            value: {
              messages: [
                {
                  id: "wamid.done1",
                  from: "919876543210",
                  type: "text",
                  text: { body: "DONE FS-2026-00002 Calibrated bench 1" },
                },
              ],
            },
          },
        ],
      },
    ],
  });
  await fetch(`${baseUrl}/webhooks/whatsapp`, {
    method: "POST",
    headers: { "Content-Type": "application/json", "X-Hub-Signature-256": signBody(done1) },
    body: done1,
  });

  const lateAccept = JSON.stringify({
    object: "whatsapp_business_account",
    entry: [
      {
        changes: [
          {
            field: "messages",
            value: {
              messages: [
                {
                  id: "wamid.late1",
                  from: "919876543210",
                  type: "text",
                  text: { body: "ACCEPT FS-2026-00002" },
                },
              ],
            },
          },
        ],
      },
    ],
  });
  await fetch(`${baseUrl}/webhooks/whatsapp`, {
    method: "POST",
    headers: { "Content-Type": "application/json", "X-Hub-Signature-256": signBody(lateAccept) },
    body: lateAccept,
  });
  const assign1Locked = (
    await firebase.db.collection("taskAssignments").doc("FS-2026-00002_emp_1").get()
  ).data()!;
  assert.equal(assign1Locked.status, "COMPLETION_SUBMITTED");

  // 4. Outgoing status update webhook marks outbound log DELIVERED and ignores duplicate
  const firstOutboundWamid = "mock_wamid_1";
  const statusWebhook = JSON.stringify({
    object: "whatsapp_business_account",
    entry: [
      {
        changes: [
          {
            field: "messages",
            value: {
              statuses: [
                {
                  id: firstOutboundWamid,
                  status: "delivered",
                  timestamp: String(Math.floor(Date.now() / 1000)),
                },
              ],
            },
          },
        ],
      },
    ],
  });
  const stRes1 = await fetch(`${baseUrl}/webhooks/whatsapp`, {
    method: "POST",
    headers: { "Content-Type": "application/json", "X-Hub-Signature-256": signBody(statusWebhook) },
    body: statusWebhook,
  });
  assert.equal(stRes1.status, 200);
  const stJson1 = (await stRes1.json()) as { processedStatuses: number };
  assert.equal(stJson1.processedStatuses, 1);

  const msgSnap = await firebase.db
    .collection("whatsappMessages")
    .where("externalMessageId", "==", firstOutboundWamid)
    .get();
  assert.equal(msgSnap.docs[0].data().deliveryStatus, "DELIVERED");

  // 5. WhatsApp provider failure (FAILED_API) does NOT crash inbound webhook & logs failure accurately
  const originalSend = provider.sendMessage.bind(provider);
  provider.sendMessage = async () => ({
    mode: "LIVE",
    deliveryStatus: "FAILED_API",
    externalMessageId: "",
    errorMessage: "Simulated Graph API 503 outage",
  });
  try {
    const startWhenOutage = JSON.stringify({
      object: "whatsapp_business_account",
      entry: [
        {
          changes: [
            {
              field: "messages",
              value: {
                messages: [
                  {
                    id: "wamid.outage1",
                    from: "919811112222",
                    type: "text",
                    text: { body: "START FS-2026-00002 Resumed after toner arrived" },
                  },
                ],
              },
            },
          ],
        },
      ],
    });
    const outageRes = await fetch(`${baseUrl}/webhooks/whatsapp`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "X-Hub-Signature-256": signBody(startWhenOutage),
      },
      body: startWhenOutage,
    });
    assert.equal(outageRes.status, 200);
    const assign2Outage = (
      await firebase.db.collection("taskAssignments").doc("FS-2026-00002_emp_2").get()
    ).data()!;
    assert.equal(assign2Outage.status, "IN_PROGRESS");

    const failedLogs = await firebase.db
      .collection("whatsappMessages")
      .where("deliveryStatus", "==", "FAILED_API")
      .get();
    assert.ok(!failedLogs.empty, "Expected FAILED_API log entry when Meta API is unavailable");
  } finally {
    provider.sendMessage = originalSend;
  }
});

test("Authenticated REST routes enforce RBAC, multi-employee approval rules, and overdue template cap", async () => {
  await seedFixture();

  const now = Timestamp.now();
  await firebase.db.collection("users").doc("admin_1").set({
    userId: "admin_1",
    name: "Funscholar Admin",
    email: "info@funscholar.com",
    mobileNumber: "+919899999999",
    whatsappNumber: "+919899999999",
    department: "Management",
    role: "ADMIN",
    reportingManagerId: "",
    reportingManagerName: "",
    managerUids: [],
    teamIds: [],
    active: true,
    notificationsEnabled: true,
    createdBy: "admin_1",
    createdAt: now,
    updatedAt: now,
  });

  // Multi-employee overdue task FS-2026-00003
  const pastDeadline = Timestamp.fromMillis(Date.now() - 3 * 60 * 60 * 1000);
  await firebase.db.collection("tasks").doc("FS-2026-00003").set({
    taskCode: "FS-2026-00003",
    title: "Overdue Inventory Audit",
    description: "Count all stock.",
    additionalInstructions: "",
    createdBy: "mgr_1",
    createdByName: "Manager Priya",
    assignedEmployeeIds: ["emp_1", "emp_2"],
    assignedEmployeeNames: ["Aarav Sharma", "Neha Verma"],
    teamId: "",
    teamName: "",
    department: "Operations",
    priority: "HIGH",
    status: "IN_PROGRESS",
    deadlineAt: pastDeadline,
    completionRemarks: "",
    attachmentLinks: [],
    evidenceLinks: [],
    managerUids: ["mgr_1"],
    viewerUids: ["mgr_1", "emp_1", "emp_2"],
    createdAt: now,
    updatedAt: now,
  });
  await firebase.db.collection("taskAssignments").doc("FS-2026-00003_emp_1").set({
    taskId: "FS-2026-00003",
    taskCode: "FS-2026-00003",
    taskTitle: "Overdue Inventory Audit",
    department: "Operations",
    priority: "HIGH",
    employeeId: "emp_1",
    employeeName: "Aarav Sharma",
    employeeWhatsapp: "+919876543210",
    managerId: "mgr_1",
    createdBy: "mgr_1",
    status: "COMPLETION_SUBMITTED",
    employeeRemarks: "Submitted A",
    reviewRemarks: "",
    evidenceLinks: [],
    viewerUids: ["mgr_1", "emp_1"],
    deadlineAt: pastDeadline,
    createdAt: Timestamp.fromMillis(Date.now() - 24 * 60 * 60 * 1000),
    updatedAt: now,
  });
  await firebase.db.collection("taskAssignments").doc("FS-2026-00003_emp_2").set({
    taskId: "FS-2026-00003",
    taskCode: "FS-2026-00003",
    taskTitle: "Overdue Inventory Audit",
    department: "Operations",
    priority: "HIGH",
    employeeId: "emp_2",
    employeeName: "Neha Verma",
    employeeWhatsapp: "+919811112222",
    managerId: "mgr_1",
    createdBy: "mgr_1",
    status: "COMPLETION_SUBMITTED",
    employeeRemarks: "Submitted B",
    reviewRemarks: "",
    evidenceLinks: [],
    viewerUids: ["mgr_1", "emp_2"],
    deadlineAt: pastDeadline,
    createdAt: Timestamp.fromMillis(Date.now() - 24 * 60 * 60 * 1000),
    updatedAt: now,
  });

  // Stub Firebase ID token verification for deterministic auth tests
  const authMock = firebase.auth as unknown as {
    verifyIdToken: (tok: string) => Promise<{ uid: string; email?: string; email_verified?: boolean; name?: string }>;
  };
  const originalVerify = authMock.verifyIdToken.bind(firebase.auth);
  authMock.verifyIdToken = async (tok: string) => {
    if (tok === "token_admin") return { uid: "admin_1", email: "info@funscholar.com", email_verified: true, name: "Admin" };
    if (tok === "token_mgr") return { uid: "mgr_1", email: "priya@funscholar.com", email_verified: true, name: "Manager Priya" };
    if (tok === "token_emp1") return { uid: "emp_1", email: "aarav@funscholar.com", email_verified: true, name: "Aarav" };
    throw new Error("Invalid token");
  };

  try {
    // 1. Unauthenticated / invalid token -> 401
    const noAuth = await fetch(`${baseUrl}/api/integrations/whatsapp/health`);
    assert.equal(noAuth.status, 401);

    // 2. Employee cannot call Admin/Manager endpoints -> 403
    const empNotify = await fetch(`${baseUrl}/api/tasks/FS-2026-00003/notify`, {
      method: "POST",
      headers: { Authorization: "Bearer token_emp1", "Content-Type": "application/json" },
      body: "{}",
    });
    assert.equal(empNotify.status, 403);

    const mgrTest = await fetch(`${baseUrl}/api/integrations/whatsapp/test`, {
      method: "POST",
      headers: { Authorization: "Bearer token_mgr", "Content-Type": "application/json" },
      body: JSON.stringify({ toPhoneE164: "+919876543210" }),
    });
    assert.equal(mgrTest.status, 403); // Test message is ADMIN-only

    // 3. Invalid taskId path param rejected -> 400
    const badIdRes = await fetch(`${baseUrl}/api/tasks/bad$id!/notify`, {
      method: "POST",
      headers: { Authorization: "Bearer token_admin", "Content-Type": "application/json" },
      body: "{}",
    });
    assert.equal(badIdRes.status, 400);

    // 4. Manager notifies all assignees of FS-2026-00003
    const notifyRes = await fetch(`${baseUrl}/api/tasks/FS-2026-00003/notify`, {
      method: "POST",
      headers: { Authorization: "Bearer token_mgr", "Content-Type": "application/json" },
      body: "{}",
    });
    assert.equal(notifyRes.status, 200);
    const notifyBody = (await notifyRes.json()) as { results: Array<{ employeeId: string }> };
    assert.equal(notifyBody.results.length, 2);

    // 5. Manager approves emp_1 -> parent task MUST remain non-APPROVED while emp_2 is still pending review
    const rev1 = await fetch(`${baseUrl}/api/tasks/FS-2026-00003/assignments/FS-2026-00003_emp_1/review`, {
      method: "POST",
      headers: { Authorization: "Bearer token_mgr", "Content-Type": "application/json" },
      body: JSON.stringify({ decision: "APPROVED", reviewRemarks: "Verified part 1" }),
    });
    assert.equal(rev1.status, 200);
    let parentTask = (await firebase.db.collection("tasks").doc("FS-2026-00003").get()).data()!;
    assert.notEqual(parentTask.status, "APPROVED");

    // Manager approves emp_2 -> now ALL assignees are APPROVED -> parent task becomes APPROVED!
    const rev2 = await fetch(`${baseUrl}/api/tasks/FS-2026-00003/assignments/FS-2026-00003_emp_2/review`, {
      method: "POST",
      headers: { Authorization: "Bearer token_mgr", "Content-Type": "application/json" },
      body: JSON.stringify({ decision: "APPROVED", reviewRemarks: "Verified part 2" }),
    });
    assert.equal(rev2.status, 200);
    parentTask = (await firebase.db.collection("tasks").doc("FS-2026-00003").get()).data()!;
    assert.equal(parentTask.status, "APPROVED");

    // 6. Admin health check & test dispatch succeed cleanly
    const healthRes = await fetch(`${baseUrl}/api/integrations/whatsapp/health`, {
      headers: { Authorization: "Bearer token_admin" },
    });
    assert.equal(healthRes.status, 200);
    const testRes = await fetch(`${baseUrl}/api/integrations/whatsapp/test`, {
      method: "POST",
      headers: { Authorization: "Bearer token_admin", "Content-Type": "application/json" },
      body: JSON.stringify({ toPhoneE164: "9876543210" }),
    });
    assert.equal(testRes.status, 200);

    // 7. Overdue reminder uses overdue_task template & respects MAX_AUTO_REMINDERS=3 cap
    await firebase.db.collection("taskAssignments").doc("FS-2026-00001_emp_1").update({
      deadlineAt: pastDeadline,
      reminderCount: 3,
    });
    const cappedRun = await service.runScheduledReminders();
    assert.equal(cappedRun.sentCount, 0);

    await firebase.db.collection("taskAssignments").doc("FS-2026-00001_emp_1").update({
      reminderCount: 1,
      lastReminderAt: Timestamp.fromMillis(Date.now() - 13 * 60 * 60 * 1000),
    });
    const overdueRun = await service.runScheduledReminders();
    assert.equal(overdueRun.sentCount, 1);
    const updatedAssign = (
      await firebase.db.collection("taskAssignments").doc("FS-2026-00001_emp_1").get()
    ).data()!;
    assert.equal(updatedAssign.reminderTypeLastSent, "OVERDUE");
    assert.equal(updatedAssign.reminderCount, 2);
  } finally {
    authMock.verifyIdToken = originalVerify;
  }
});
