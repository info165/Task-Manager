const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ADMIN_UID = "admin_funscholar";
const ADMIN_EMAIL = "info@funscholar.com";
const MANAGER_UID = "manager_101";
const EMP_A_UID = "emp_201";
const EMP_B_UID = "emp_202";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function nowPast(msAgo = 1000) {
  return new Date(Date.now() - msAgo);
}

function nowFuture(msAhead = 86400000) {
  return new Date(Date.now() + msAhead);
}

function adminContext() {
  return testEnv.authenticatedContext(ADMIN_UID, {
    email: ADMIN_EMAIL,
    email_verified: true,
  });
}

function userPayload(uid, role, managerId = "", managerUids = []) {
  const ts = nowPast(5000);
  return {
    userId: uid,
    name: `User ${uid}`,
    email: `${uid}@funscholar.com`,
    mobileNumber: "+919876543210",
    whatsappNumber: "+919876543210",
    department: "Operations",
    role,
    reportingManagerId: managerId,
    reportingManagerName: managerId ? "Manager One" : "",
    managerUids,
    teamIds: [],
    active: true,
    notificationsEnabled: true,
    createdBy: ADMIN_UID,
    createdAt: ts,
    updatedAt: ts,
  };
}

async function seedUsers() {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(ADMIN_UID).set(userPayload(ADMIN_UID, "ADMIN"));
    await db.collection("users").doc(MANAGER_UID).set(userPayload(MANAGER_UID, "MANAGER"));
    await db.collection("users").doc(EMP_A_UID).set(
      userPayload(EMP_A_UID, "EMPLOYEE", MANAGER_UID, [MANAGER_UID])
    );
    await db.collection("users").doc(EMP_B_UID).set(
      userPayload(EMP_B_UID, "EMPLOYEE", MANAGER_UID, [MANAGER_UID])
    );
  });
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

test("Unauthenticated users cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("tasks").get());
  await assertFails(unauthDb.collection("users").doc(EMP_A_UID).get());
  await assertFails(
    unauthDb.collection("tasks").doc("FS-2026-00001").set({
      taskCode: "FS-2026-00001",
      title: "Hack",
    })
  );
});

test("Privilege escalation & email spoofing are blocked on users", async () => {
  // Spoofed admin email without email_verified=true cannot act as bootstrapped admin
  const spoofedDb = testEnv
    .authenticatedContext("spoof_uid", {
      email: ADMIN_EMAIL,
      email_verified: false,
    })
    .firestore();

  await assertFails(
    spoofedDb.collection("users").doc("spoof_uid").set({
      ...userPayload("spoof_uid", "ADMIN"),
      createdBy: "spoof_uid",
    })
  );

  // Regular employee self-registration can only create EMPLOYEE role
  const empDb = testEnv.authenticatedContext(EMP_A_UID).firestore();
  await assertFails(
    empDb.collection("users").doc(EMP_A_UID).set({
      ...userPayload(EMP_A_UID, "ADMIN"),
      createdBy: EMP_A_UID,
    })
  );

  await assertSucceeds(
    empDb.collection("users").doc(EMP_A_UID).set({
      ...userPayload(EMP_A_UID, "EMPLOYEE"),
      createdBy: EMP_A_UID,
    })
  );

  // Employee cannot escalate own role on update
  await assertFails(
    empDb.collection("users").doc(EMP_A_UID).update({
      role: "ADMIN",
      updatedAt: nowPast(500),
    })
  );

  // Employee CAN update own WhatsApp number
  await assertSucceeds(
    empDb.collection("users").doc(EMP_A_UID).update({
      whatsappNumber: "+919123456789",
      updatedAt: nowPast(500),
    })
  );
});

test("Admin & Manager role boundaries on tasks, multi-employee assignments, and approvals", async () => {
  await seedUsers();
  const adminDb = adminContext().firestore();
  const managerDb = testEnv.authenticatedContext(MANAGER_UID).firestore();
  const empADb = testEnv.authenticatedContext(EMP_A_UID).firestore();
  const empBDb = testEnv.authenticatedContext(EMP_B_UID).firestore();
  const ts = nowPast(3000);

  // Manager creates task FS-2026-00001 assigned to both Emp A and Emp B
  await assertSucceeds(
    managerDb.collection("tasks").doc("FS-2026-00001").set({
      taskCode: "FS-2026-00001",
      title: "Prepare Q4 Curriculum Audit",
      description: "Audit module alignment and submit checklist.",
      additionalInstructions: "Attach signed PDF.",
      createdBy: MANAGER_UID,
      createdByName: "Manager One",
      assignedEmployeeIds: [EMP_A_UID, EMP_B_UID],
      assignedEmployeeNames: ["Emp A", "Emp B"],
      teamId: "",
      teamName: "",
      department: "Operations",
      priority: "HIGH",
      status: "ASSIGNED",
      deadlineAt: nowFuture(),
      completionRemarks: "",
      attachmentLinks: [],
      evidenceLinks: [],
      managerUids: [MANAGER_UID],
      viewerUids: [MANAGER_UID, EMP_A_UID, EMP_B_UID],
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Separate assignments for Emp A and Emp B
  await assertSucceeds(
    managerDb.collection("taskAssignments").doc("assign_a").set({
      taskId: "FS-2026-00001",
      taskCode: "FS-2026-00001",
      taskTitle: "Prepare Q4 Curriculum Audit",
      department: "Operations",
      priority: "HIGH",
      employeeId: EMP_A_UID,
      employeeName: "Emp A",
      employeeWhatsapp: "+919876543210",
      managerId: MANAGER_UID,
      createdBy: MANAGER_UID,
      status: "ASSIGNED",
      employeeRemarks: "",
      reviewRemarks: "",
      evidenceLinks: [],
      viewerUids: [MANAGER_UID, EMP_A_UID],
      deadlineAt: nowFuture(),
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    managerDb.collection("taskAssignments").doc("assign_b").set({
      taskId: "FS-2026-00001",
      taskCode: "FS-2026-00001",
      taskTitle: "Prepare Q4 Curriculum Audit",
      department: "Operations",
      priority: "HIGH",
      employeeId: EMP_B_UID,
      employeeName: "Emp B",
      employeeWhatsapp: "+919876543210",
      managerId: MANAGER_UID,
      createdBy: MANAGER_UID,
      status: "ASSIGNED",
      employeeRemarks: "",
      reviewRemarks: "",
      evidenceLinks: [],
      viewerUids: [MANAGER_UID, EMP_B_UID],
      deadlineAt: nowFuture(),
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Emp A submits completion on their own assignment
  await assertSucceeds(
    empADb.collection("taskAssignments").doc("assign_a").update({
      status: "COMPLETION_SUBMITTED",
      employeeRemarks: "Done with section A",
      submittedAt: nowPast(500),
      updatedAt: nowPast(500),
    })
  );

  // Emp A CANNOT self-approve their assignment
  await assertFails(
    empADb.collection("taskAssignments").doc("assign_a").update({
      status: "APPROVED",
      updatedAt: nowPast(400),
    })
  );

  // Emp A CANNOT touch Emp B's assignment
  await assertFails(
    empADb.collection("taskAssignments").doc("assign_b").update({
      status: "COMPLETION_SUBMITTED",
      updatedAt: nowPast(400),
    })
  );

  // Emp A CANNOT modify priority or deadline
  await assertFails(
    empADb.collection("taskAssignments").doc("assign_a").update({
      priority: "LOW",
      updatedAt: nowPast(400),
    })
  );

  // Manager CAN approve Emp A's assignment
  await assertSucceeds(
    managerDb.collection("taskAssignments").doc("assign_a").update({
      status: "APPROVED",
      reviewRemarks: "Verified and approved.",
      completedAt: nowPast(300),
      updatedAt: nowPast(300),
    })
  );

  // Once APPROVED, Emp A cannot mutate terminal assignment
  await assertFails(
    empADb.collection("taskAssignments").doc("assign_a").update({
      status: "IN_PROGRESS",
      updatedAt: nowPast(200),
    })
  );

  // Manager assigned to their own taskAssignment CANNOT self-approve it
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("taskAssignments").doc("assign_mgr_self").set({
      taskId: "FS-2026-00001",
      taskCode: "FS-2026-00001",
      taskTitle: "Manager Self Task",
      department: "Operations",
      priority: "HIGH",
      employeeId: MANAGER_UID,
      employeeName: "Manager One",
      employeeWhatsapp: "+919876543210",
      managerId: ADMIN_UID,
      createdBy: MANAGER_UID,
      status: "COMPLETION_SUBMITTED",
      employeeRemarks: "",
      reviewRemarks: "",
      evidenceLinks: [],
      viewerUids: [ADMIN_UID, MANAGER_UID],
      deadlineAt: nowFuture(),
      createdAt: ts,
      updatedAt: ts,
    });
  });
  await assertFails(
    managerDb.collection("taskAssignments").doc("assign_mgr_self").update({
      status: "APPROVED",
      updatedAt: nowPast(100),
    })
  );

  // Filtered queries match rules; unfiltered list queries fail for non-admins
  await assertSucceeds(
    empADb.collection("taskAssignments").where("employeeId", "==", EMP_A_UID).get()
  );
  await assertFails(empADb.collection("taskAssignments").get());
  await assertSucceeds(adminDb.collection("taskAssignments").get());
});

test("Shadow fields, @DocumentId 'id' leakage, and immutable taskEvents are enforced", async () => {
  await seedUsers();
  const adminDb = adminContext().firestore();
  const empADb = testEnv.authenticatedContext(EMP_A_UID).firestore();
  const ts = nowPast(2000);

  // Reject ghost field / @DocumentId `id` field
  await assertFails(
    adminDb.collection("teams").doc("team_1").set({
      id: "team_1",
      name: "Curriculum",
      department: "Academics",
      leaderId: MANAGER_UID,
      leaderName: "Manager One",
      memberIds: [EMP_A_UID],
      memberNames: ["Emp A"],
      viewerUids: [ADMIN_UID, MANAGER_UID, EMP_A_UID],
      active: true,
      createdBy: ADMIN_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    adminDb.collection("teams").doc("team_1").set({
      name: "Curriculum",
      department: "Academics",
      leaderId: MANAGER_UID,
      leaderName: "Manager One",
      memberIds: [EMP_A_UID],
      memberNames: ["Emp A"],
      viewerUids: [ADMIN_UID, MANAGER_UID, EMP_A_UID],
      active: true,
      createdBy: ADMIN_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Task events are create-only & immutable
  await assertSucceeds(
    empADb.collection("taskEvents").doc("evt_1").set({
      taskId: "FS-2026-00001",
      taskCode: "FS-2026-00001",
      assignmentId: "assign_a",
      actorId: EMP_A_UID,
      actorName: "Emp A",
      actorRole: "EMPLOYEE",
      eventType: "ACCEPTED",
      message: "Accepted task",
      viewerUids: [MANAGER_UID, EMP_A_UID],
      createdAt: ts,
    })
  );
  await assertFails(
    empADb.collection("taskEvents").doc("evt_1").update({ message: "Tampered" })
  );
  await assertFails(adminDb.collection("taskEvents").doc("evt_1").delete());
});

test("WhatsApp logs and systemSettings permissions obey role hierarchy", async () => {
  await seedUsers();
  const adminDb = adminContext().firestore();
  const managerDb = testEnv.authenticatedContext(MANAGER_UID).firestore();
  const empADb = testEnv.authenticatedContext(EMP_A_UID).firestore();
  const ts = nowPast(1500);

  // Admin writes whatsappConfig
  await assertSucceeds(
    adminDb.collection("systemSettings").doc("whatsappConfig").set({
      settingType: "WHATSAPP_CONFIG",
      mode: "MOCK_MODE",
      connectionStatus: "MOCK_MODE_DISCONNECTED",
      businessPhoneNumber: "+919876543210",
      webhookEndpoint: "",
      templateTaskAssignedStatus: "PENDING_APPROVAL",
      templateReminderStatus: "PENDING_APPROVAL",
      templateCompletionStatus: "PENDING_APPROVAL",
      autoSendOnTaskAssign: false,
      updatedBy: ADMIN_UID,
      updatedAt: ts,
    })
  );

  // Employee cannot modify whatsappConfig
  await assertFails(
    empADb.collection("systemSettings").doc("whatsappConfig").update({
      mode: "LIVE",
      updatedBy: EMP_A_UID,
      updatedAt: nowPast(500),
    })
  );

  // Manager can increment taskCounter
  await assertSucceeds(
    managerDb.collection("systemSettings").doc("taskCounter").set({
      settingType: "TASK_COUNTER",
      year: 2026,
      lastSequence: 1,
      updatedBy: MANAGER_UID,
      updatedAt: ts,
    })
  );

  // Manager logs mock WhatsApp message
  await assertSucceeds(
    managerDb.collection("whatsappMessages").doc("msg_1").set({
      taskId: "FS-2026-00001",
      taskCode: "FS-2026-00001",
      recipientUserId: EMP_A_UID,
      recipientName: "Emp A",
      recipientPhoneE164: "+919876543210",
      direction: "OUTBOUND",
      templateName: "task_assigned",
      messageBody: "New task assigned: FS-2026-00001",
      deliveryStatus: "MOCK_QUEUED",
      mode: "MOCK_MODE",
      errorMessage: "Mock mode active: backend webhook not configured.",
      createdBy: MANAGER_UID,
      viewerUids: [MANAGER_UID, EMP_A_UID],
      createdAt: ts,
    })
  );

  // Employee cannot create outbound WhatsApp log
  await assertFails(
    empADb.collection("whatsappMessages").doc("msg_2").set({
      taskId: "FS-2026-00001",
      taskCode: "FS-2026-00001",
      recipientUserId: EMP_B_UID,
      recipientName: "Emp B",
      recipientPhoneE164: "+919876543210",
      direction: "OUTBOUND",
      templateName: "task_reminder",
      messageBody: "Reminder",
      deliveryStatus: "MOCK_QUEUED",
      mode: "MOCK_MODE",
      errorMessage: "",
      createdBy: EMP_A_UID,
      viewerUids: [EMP_A_UID, EMP_B_UID],
      createdAt: ts,
    })
  );

  // Employee cannot spoof whatsappBsuid or lastWhatsappInboundAt on their own profile
  await assertFails(
    empADb.collection("users").doc(EMP_A_UID).update({
      whatsappBsuid: "bsuid_spoofed",
      updatedAt: nowPast(400),
    })
  );

  // Client SDKs (even Admin) cannot read/write server-only idempotency or reminderRuns collections
  await assertFails(adminDb.collection("whatsappWebhookEvents").doc("wamid_1").get());
  await assertFails(
    adminDb.collection("whatsappWebhookEvents").doc("wamid_1").set({ wamid: "wamid_1" })
  );
  await assertFails(adminDb.collection("reminderRuns").doc("run_1").get());
});

test("Employees, departments, routingRules, integrationSettings, voiceTaskDrafts, and inboundWhatsAppEvents enforce RBAC", async () => {
  await seedUsers();
  const adminDb = adminContext().firestore();
  const managerDb = testEnv.authenticatedContext(MANAGER_UID).firestore();
  const empADb = testEnv.authenticatedContext(EMP_A_UID).firestore();
  const ts = nowPast(1500);

  // Admin creates employee directory record & department & routing rule
  await assertSucceeds(
    adminDb.collection("employees").doc(EMP_A_UID).set({
      employeeId: EMP_A_UID,
      userId: EMP_A_UID,
      fullName: "Aarav Sharma",
      email: "aarav@funscholar.com",
      mobileNumber: "+919876543210",
      whatsappNumber: "+919876543210",
      departmentId: "operations",
      department: "Operations",
      designation: "Warehouse Associate",
      skills: ["Inventory", "Dispatch"],
      reportingManagerId: MANAGER_UID,
      reportingManagerName: "Manager One",
      managerUids: [MANAGER_UID],
      active: true,
      availabilityStatus: "AVAILABLE",
      currentOpenTaskCount: 1,
      preferredLanguage: "hi-IN",
      whatsappNotificationConsent: true,
      createdBy: ADMIN_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Employee cannot modify own designation or active flag on employees collection
  await assertFails(
    empADb.collection("employees").doc(EMP_A_UID).update({
      designation: "Director",
      updatedAt: nowPast(300),
    })
  );

  // Employee CAN update own availabilityStatus & preferredLanguage
  await assertSucceeds(
    empADb.collection("employees").doc(EMP_A_UID).update({
      availabilityStatus: "BUSY",
      preferredLanguage: "bn-IN",
      updatedAt: nowPast(300),
    })
  );

  // Departments & routingRules & integrationSettings are Admin-write only
  await assertSucceeds(
    adminDb.collection("departments").doc("operations").set({
      departmentId: "operations",
      name: "Operations",
      active: true,
      createdBy: ADMIN_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertFails(
    managerDb.collection("departments").doc("hack").set({
      departmentId: "hack",
      name: "Hack",
      active: true,
      createdBy: MANAGER_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    adminDb.collection("routingRules").doc("rule_ops").set({
      ruleId: "rule_ops",
      name: "Operations Auto Router",
      department: "Operations",
      requiredDesignation: "Warehouse Associate",
      requiredSkills: ["Inventory"],
      preferredEmployeeIds: [EMP_A_UID],
      priority: 100,
      autoAssignEnabled: true,
      maxOpenTasksThreshold: 5,
      preferSameDepartment: true,
      preferAvailableOnly: true,
      active: true,
      createdBy: ADMIN_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertFails(
    empADb.collection("routingRules").doc("rule_ops").get()
  );
  await assertSucceeds(
    managerDb.collection("routingRules").doc("rule_ops").get()
  );

  await assertSucceeds(
    adminDb.collection("integrationSettings").doc("global").set({
      settingType: "GLOBAL_INTEGRATION",
      autoAssignMode: true,
      requireManagerVerificationForCompletion: false,
      autoSendOnTaskAssign: true,
      updatedBy: ADMIN_UID,
      updatedAt: ts,
    })
  );
  await assertFails(
    empADb.collection("integrationSettings").doc("global").update({
      autoAssignMode: false,
      updatedBy: EMP_A_UID,
      updatedAt: nowPast(200),
    })
  );

  // voiceTaskDrafts & inboundWhatsAppEvents are backend-write only; transcripts remain private
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("inboundWhatsAppEvents").doc("evt_wa_1").set({
      wamid: "wamid_123",
      employeeId: EMP_A_UID,
      transcription: "Kaam ho gaya",
      aiIntent: "COMPLETE_TASK",
    });
    await ctx.firestore().collection("voiceTaskDrafts").doc("draft_1").set({
      draftId: "draft_1",
      transcript: "Assign inventory count",
      createdBy: MANAGER_UID,
    });
  });

  await assertFails(empADb.collection("inboundWhatsAppEvents").doc("evt_wa_1").get());
  await assertSucceeds(adminDb.collection("inboundWhatsAppEvents").doc("evt_wa_1").get());
  await assertFails(
    adminDb.collection("inboundWhatsAppEvents").doc("evt_wa_2").set({ wamid: "spoof" })
  );
  await assertSucceeds(managerDb.collection("voiceTaskDrafts").doc("draft_1").get());
  await assertFails(empADb.collection("voiceTaskDrafts").doc("draft_1").get());
});



