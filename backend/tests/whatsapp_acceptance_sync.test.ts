import assert from "node:assert/strict";
import crypto from "node:crypto";
import { AddressInfo } from "node:net";
import { after, before, beforeEach, test } from "node:test";
import { Timestamp } from "firebase-admin/firestore";
import { createGeminiTaskService } from "../src/ai/geminiService";
import { createApp } from "../src/app";
import { loadConfig } from "../src/config";
import { FirebaseServices, initFirebaseServices } from "../src/firebase";
import { orgSubCollection } from "../src/tenant/tenantCollections";
import {
  DispatchResult,
  DispatchTarget,
  HealthCheckResult,
  WhatsAppProvider,
} from "../src/whatsapp/provider";
import { FunscholarWhatsAppService } from "../src/whatsapp/service";
import { MetaOutboundPayload } from "../src/whatsapp/templates";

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
      externalMessageId: `mock_sync_wamid_${this.sentMessages.length}`,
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

const APP_SECRET = "sync_test_secret";
const VERIFY_TOKEN = "sync_verify_token";
const ORG_ID = "org_sync_test";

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

async function postWebhook(payload: unknown): Promise<{
  status: number;
  body: {
    ok?: boolean;
    processedMessages?: number;
    processedStatuses?: number;
    duplicatesSkipped?: number;
  };
}> {
  const bodyStr = JSON.stringify(payload);
  const res = await fetch(`${baseUrl}/webhooks/whatsapp`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "X-Hub-Signature-256": signBody(bodyStr),
    },
    body: bodyStr,
  });
  return {
    status: res.status,
    body: (await res.json()) as {
      ok?: boolean;
      processedMessages?: number;
      processedStatuses?: number;
      duplicatesSkipped?: number;
    },
  };
}

async function clearDocTree(colName: string) {
  const snap = await firebase.db.collection(colName).get();
  for (const doc of snap.docs) {
    if (colName === "organizations") {
      const subs = [
        "members",
        "employees",
        "departments",
        "teams",
        "tasks",
        "taskAssignments",
        "taskEvents",
        "routingRules",
        "voiceTaskDrafts",
        "whatsappConnections",
        "settings",
      ];
      for (const s of subs) {
        const subSnap = await doc.ref.collection(s).get();
        for (const sd of subSnap.docs) {
          await sd.ref.delete();
        }
      }
    }
    await doc.ref.delete();
  }
}

async function seedOrgUser(params: {
  uid: string;
  name: string;
  phone: string;
  role?: "ADMIN" | "MANAGER" | "EMPLOYEE";
  activeOrgId?: string;
}) {
  const role = params.role || "EMPLOYEE";
  await firebase.db.collection("users").doc(params.uid).set({
    userId: params.uid,
    name: params.name,
    email: `${params.uid}@funscholar.com`,
    whatsappNumber: params.phone,
    activeOrganizationId: params.activeOrgId ?? ORG_ID,
    organizationIds: [ORG_ID],
    department: "Operations",
    role,
    managerUids: role === "EMPLOYEE" ? ["mgr_sync"] : [],
    active: true,
    notificationsEnabled: true,
    createdBy: "admin_sync",
  });
  await orgSubCollection(firebase.db, ORG_ID, "employees").doc(params.uid).set({
    userId: params.uid,
    organizationId: ORG_ID,
    fullName: params.name,
    email: `${params.uid}@funscholar.com`,
    whatsappNumber: params.phone,
    department: "Operations",
    role,
    managerUids: role === "EMPLOYEE" ? ["mgr_sync"] : [],
    active: true,
    createdBy: "admin_sync",
  });
}

async function seedOrgTaskAndAssignments(params: {
  taskCode: string;
  title: string;
  assignees: Array<{ uid: string; name: string; phone: string; lastOutgoingMessageId?: string }>;
}) {
  const deadline = Timestamp.fromMillis(Date.now() + 24 * 60 * 60 * 1000);
  const viewerUids = ["admin_sync", "mgr_sync", ...params.assignees.map((a) => a.uid)];

  await orgSubCollection(firebase.db, ORG_ID, "tasks").doc(params.taskCode).set({
    organizationId: ORG_ID,
    taskCode: params.taskCode,
    title: params.title,
    description: "Inspect equipment and confirm checklist.",
    department: "Operations",
    priority: "HIGH",
    status: "ASSIGNED",
    createdBy: "mgr_sync",
    createdByName: "Manager",
    reportingManagerId: "mgr_sync",
    assignedEmployeeIds: params.assignees.map((a) => a.uid),
    assignedEmployeeNames: params.assignees.map((a) => a.name),
    deadlineAt: deadline,
    managerUids: ["mgr_sync"],
    viewerUids,
    createdAt: Timestamp.now(),
    updatedAt: Timestamp.now(),
  });

  for (const a of params.assignees) {
    const assignId = `${params.taskCode}_${a.uid}`;
    await orgSubCollection(firebase.db, ORG_ID, "taskAssignments").doc(assignId).set({
      organizationId: ORG_ID,
      taskId: params.taskCode,
      taskCode: params.taskCode,
      taskTitle: params.title,
      department: "Operations",
      priority: "HIGH",
      employeeId: a.uid,
      employeeName: a.name,
      employeeWhatsapp: a.phone,
      managerId: "mgr_sync",
      createdBy: "mgr_sync",
      status: "ASSIGNED",
      lastOutgoingMessageId: a.lastOutgoingMessageId || "",
      viewerUids: ["admin_sync", "mgr_sync", a.uid],
      deadlineAt: deadline,
      createdAt: Timestamp.now(),
      updatedAt: Timestamp.now(),
    });
  }
}

before(async () => {
  const config = loadConfig({
    GOOGLE_CLOUD_PROJECT: "task-manager-516610",
    FIRESTORE_DATABASE_ID: "ai-studio-android-funschol-f6c3f9ae-ba0b-45c2-8f33-04696daabb9f",
    WHATSAPP_PROVIDER_MODE: "mock",
    WHATSAPP_WEBHOOK_AUTO_UPDATE_TASKS: "true",
    AI_PROVIDER_MODE: "mock",
    META_APP_SECRET: APP_SECRET,
    META_WEBHOOK_VERIFY_TOKEN: VERIFY_TOKEN,
  });
  firebase = initFirebaseServices(config);
  provider = new RecordingTestProvider();
  const geminiService = createGeminiTaskService(config);
  service = new FunscholarWhatsAppService(config, firebase, provider, {
    geminiService,
  });
  const app = createApp({ config, firebase, provider, service, geminiService });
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
    clearDocTree("organizations"),
    clearDocTree("users"),
    clearDocTree("tasks"),
    clearDocTree("taskAssignments"),
    clearDocTree("taskEvents"),
    clearDocTree("whatsappMessages"),
    clearDocTree("whatsappWebhookEvents"),
    clearDocTree("whatsappInboundAudit"),
    clearDocTree("systemSettings"),
  ]);

  await firebase.db.collection("organizations").doc(ORG_ID).set({
    organizationId: ORG_ID,
    name: "Funscholar Rail Ops",
    status: "ACTIVE",
    createdBy: "admin_sync",
  });
  await seedOrgUser({ uid: "mgr_sync", name: "Manager", phone: "+919800000000", role: "MANAGER" });
});

test("CMD:ACCEPT button reply updates org-scoped assignment with acceptedAt/updatedAt and syncs single-assignee parent task", async () => {
  await seedOrgUser({
    uid: "emp_single",
    name: "Aarav",
    phone: "+919811111101",
    // Intentionally different activeOrganizationId to verify org resolution from task/context
    activeOrgId: "other_org",
  });
  await seedOrgTaskAndAssignments({
    taskCode: "FS-2026-00101",
    title: "Calibrate Track Sensor",
    assignees: [{ uid: "emp_single", name: "Aarav", phone: "+919811111101" }],
  });

  const res = await postWebhook({
    object: "whatsapp_business_account",
    entry: [
      {
        changes: [
          {
            value: {
              messages: [
                {
                  id: "wamid.cmd_accept_single",
                  from: "919811111101",
                  type: "interactive",
                  interactive: {
                    type: "button_reply",
                    button_reply: { id: "CMD:ACCEPT:FS-2026-00101", title: "ACCEPT" },
                  },
                },
              ],
            },
          },
        ],
      },
    ],
  });

  assert.equal(res.status, 200);
  assert.equal(res.body.processedMessages, 1);

  const assignSnap = await orgSubCollection(firebase.db, ORG_ID, "taskAssignments")
    .doc("FS-2026-00101_emp_single")
    .get();
  const assignData = assignSnap.data()!;
  assert.equal(assignData.status, "ACCEPTED");
  assert.ok(assignData.acceptedAt instanceof Timestamp, "acceptedAt timestamp must be saved");
  assert.ok(assignData.updatedAt instanceof Timestamp, "updatedAt timestamp must be saved");

  const parentSnap = await orgSubCollection(firebase.db, ORG_ID, "tasks")
    .doc("FS-2026-00101")
    .get();
  assert.equal(parentSnap.data()!.status, "ACCEPTED");
});

test("Multi-assignee task retains individual statuses when one employee accepts via WhatsApp", async () => {
  await seedOrgUser({ uid: "emp_m1", name: "Rohan", phone: "+919822222201" });
  await seedOrgUser({ uid: "emp_m2", name: "Meera", phone: "+919822222202" });
  await seedOrgUser({ uid: "emp_m3", name: "Kabir", phone: "+919822222203" });

  await seedOrgTaskAndAssignments({
    taskCode: "FS-2026-00102",
    title: "Multi-Team Safety Audit",
    assignees: [
      { uid: "emp_m1", name: "Rohan", phone: "+919822222201" },
      { uid: "emp_m2", name: "Meera", phone: "+919822222202" },
      { uid: "emp_m3", name: "Kabir", phone: "+919822222203" },
    ],
  });

  const res = await postWebhook({
    object: "whatsapp_business_account",
    entry: [
      {
        changes: [
          {
            value: {
              messages: [
                {
                  id: "wamid.multi_accept_1",
                  from: "919822222201",
                  type: "interactive",
                  interactive: {
                    type: "button_reply",
                    button_reply: { id: "CMD:ACCEPT:FS-2026-00102", title: "Accept" },
                  },
                },
              ],
            },
          },
        ],
      },
    ],
  });
  assert.equal(res.status, 200);
  assert.equal(res.body.processedMessages, 1);

  const [a1, a2, a3, parent] = await Promise.all([
    orgSubCollection(firebase.db, ORG_ID, "taskAssignments").doc("FS-2026-00102_emp_m1").get(),
    orgSubCollection(firebase.db, ORG_ID, "taskAssignments").doc("FS-2026-00102_emp_m2").get(),
    orgSubCollection(firebase.db, ORG_ID, "taskAssignments").doc("FS-2026-00102_emp_m3").get(),
    orgSubCollection(firebase.db, ORG_ID, "tasks").doc("FS-2026-00102").get(),
  ]);

  assert.equal(a1.data()!.status, "ACCEPTED");
  assert.ok(a1.data()!.acceptedAt instanceof Timestamp);
  assert.equal(a2.data()!.status, "ASSIGNED");
  assert.equal(a3.data()!.status, "ASSIGNED");
  assert.equal(parent.data()!.status, "ASSIGNED");
});

test("Plain-text ACCEPT resolves via WhatsApp message context.id, or clarifies without mutation when ambiguous", async () => {
  await seedOrgUser({ uid: "emp_ctx", name: "Neha", phone: "+919833333301" });
  await seedOrgTaskAndAssignments({
    taskCode: "FS-2026-00103",
    title: "Task One",
    assignees: [
      {
        uid: "emp_ctx",
        name: "Neha",
        phone: "+919833333301",
        lastOutgoingMessageId: "wamid.outbound_task_103",
      },
    ],
  });
  await seedOrgTaskAndAssignments({
    taskCode: "FS-2026-00104",
    title: "Task Two",
    assignees: [
      {
        uid: "emp_ctx",
        name: "Neha",
        phone: "+919833333301",
        lastOutgoingMessageId: "wamid.outbound_task_104",
      },
    ],
  });

  // 1. Ambiguous plain-text "ACCEPT" WITHOUT context.id when 2 tasks are ASSIGNED -> NO mutation
  const ambRes = await postWebhook({
    object: "whatsapp_business_account",
    entry: [
      {
        changes: [
          {
            value: {
              messages: [
                {
                  id: "wamid.ambiguous_accept",
                  from: "919833333301",
                  type: "text",
                  text: { body: "ACCEPT" },
                },
              ],
            },
          },
        ],
      },
    ],
  });
  assert.equal(ambRes.status, 200);
  assert.equal(
    (await orgSubCollection(firebase.db, ORG_ID, "taskAssignments").doc("FS-2026-00103_emp_ctx").get()).data()!
      .status,
    "ASSIGNED"
  );
  assert.equal(
    (await orgSubCollection(firebase.db, ORG_ID, "taskAssignments").doc("FS-2026-00104_emp_ctx").get()).data()!
      .status,
    "ASSIGNED"
  );

  // 2. Plain-text "ACCEPT" WITH context.id pointing to FS-2026-00103 -> accepts ONLY FS-2026-00103
  const ctxRes = await postWebhook({
    object: "whatsapp_business_account",
    entry: [
      {
        changes: [
          {
            value: {
              messages: [
                {
                  id: "wamid.context_accept_103",
                  from: "919833333301",
                  context: { id: "wamid.outbound_task_103" },
                  type: "text",
                  text: { body: "ACCEPT" },
                },
              ],
            },
          },
        ],
      },
    ],
  });
  assert.equal(ctxRes.status, 200);

  const a103 = (
    await orgSubCollection(firebase.db, ORG_ID, "taskAssignments").doc("FS-2026-00103_emp_ctx").get()
  ).data()!;
  const a104 = (
    await orgSubCollection(firebase.db, ORG_ID, "taskAssignments").doc("FS-2026-00104_emp_ctx").get()
  ).data()!;
  assert.equal(a103.status, "ACCEPTED");
  assert.ok(a103.acceptedAt instanceof Timestamp);
  assert.equal(a104.status, "ASSIGNED");

  // 3. Now only FS-2026-00104 remains ASSIGNED -> plain-text "ACCEPT" without context.id is unambiguous
  const singleOpenRes = await postWebhook({
    object: "whatsapp_business_account",
    entry: [
      {
        changes: [
          {
            value: {
              messages: [
                {
                  id: "wamid.unambiguous_accept_104",
                  from: "919833333301",
                  type: "text",
                  text: { body: "ACCEPT" },
                },
              ],
            },
          },
        ],
      },
    ],
  });
  assert.equal(singleOpenRes.status, 200);
  const a104After = (
    await orgSubCollection(firebase.db, ORG_ID, "taskAssignments").doc("FS-2026-00104_emp_ctx").get()
  ).data()!;
  assert.equal(a104After.status, "ACCEPTED");
});

test("Duplicate webhook delivery is idempotent and safeguards prevent HELP, unknown, or non-DONE texts from mutating tasks", async () => {
  await seedOrgUser({ uid: "emp_safe", name: "Vikram", phone: "+919844444401" });
  await seedOrgTaskAndAssignments({
    taskCode: "FS-2026-00105",
    title: "Inspect Switchboard",
    assignees: [{ uid: "emp_safe", name: "Vikram", phone: "+919844444401" }],
  });

  // Duplicate webhook replay test
  const acceptPayload = {
    object: "whatsapp_business_account",
    entry: [
      {
        changes: [
          {
            value: {
              messages: [
                {
                  id: "wamid.dup_accept_105",
                  from: "919844444401",
                  type: "interactive",
                  interactive: {
                    type: "button_reply",
                    button_reply: { id: "CMD:ACCEPT:FS-2026-00105", title: "ACCEPT" },
                  },
                },
              ],
            },
          },
        ],
      },
    ],
  };

  const firstDelivery = await postWebhook(acceptPayload);
  assert.equal(firstDelivery.status, 200);
  assert.equal(firstDelivery.body.processedMessages, 1);
  assert.equal(firstDelivery.body.duplicatesSkipped, 0);
  const outboundCountAfterFirst = provider.sentMessages.length;

  const duplicateDelivery = await postWebhook(acceptPayload);
  assert.equal(duplicateDelivery.status, 200);
  assert.equal(duplicateDelivery.body.processedMessages, 0);
  assert.equal(duplicateDelivery.body.duplicatesSkipped, 1);
  assert.equal(provider.sentMessages.length, outboundCountAfterFirst, "Duplicate webhook must not resend reply");

  const eventsAfterDup = await orgSubCollection(firebase.db, ORG_ID, "taskEvents")
    .where("taskCode", "==", "FS-2026-00105")
    .get();
  assert.equal(eventsAfterDup.size, 1, "Duplicate webhook must not create duplicate task events");

  // Safeguards: HELP, unknown message, and negated/partial completions must NOT mutate status from ACCEPTED
  const nonMutatingMessages = [
    { id: "wamid.help_1", body: "HELP" },
    { id: "wamid.help_2", body: "Please help with instructions" },
    { id: "wamid.unknown_1", body: "Good morning team" },
    { id: "wamid.partial_1", body: "Not done yet" },
    { id: "wamid.partial_2", body: "Almost finished, 80% completed" },
  ];

  for (const m of nonMutatingMessages) {
    const r = await postWebhook({
      object: "whatsapp_business_account",
      entry: [
        {
          changes: [
            {
              value: {
                messages: [
                  {
                    id: m.id,
                    from: "919844444401",
                    type: "text",
                    text: { body: m.body },
                  },
                ],
              },
            },
          ],
        },
      ],
    });
    assert.equal(r.status, 200);
    const curAssign = (
      await orgSubCollection(firebase.db, ORG_ID, "taskAssignments").doc("FS-2026-00105_emp_safe").get()
    ).data()!;
    assert.equal(
      curAssign.status,
      "ACCEPTED",
      `Message "${m.body}" must never change assignment status`
    );
  }

  // Explicit DONE submits COMPLETION_SUBMITTED
  const doneRes = await postWebhook({
    object: "whatsapp_business_account",
    entry: [
      {
        changes: [
          {
            value: {
              messages: [
                {
                  id: "wamid.explicit_done_105",
                  from: "919844444401",
                  type: "text",
                  text: { body: "DONE FS-2026-00105 Switchboard verified" },
                },
              ],
            },
          },
        ],
      },
    ],
  });
  assert.equal(doneRes.status, 200);
  const doneAssign = (
    await orgSubCollection(firebase.db, ORG_ID, "taskAssignments").doc("FS-2026-00105_emp_safe").get()
  ).data()!;
  assert.equal(doneAssign.status, "COMPLETION_SUBMITTED");
  assert.equal(
    (await orgSubCollection(firebase.db, ORG_ID, "tasks").doc("FS-2026-00105").get()).data()!.status,
    "COMPLETION_SUBMITTED"
  );

  assert.ok(service);
});
