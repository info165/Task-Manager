const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "task-manager-516610";
const BOOT_ADMIN_UID = "admin_funscholar";
const BOOT_ADMIN_EMAIL = "info@funscholar.com";

const ORG_A_ID = "org_acme_alpha";
const ORG_B_ID = "org_beta_corp";

const FOUNDER_A_UID = "uid_founder_a";
const FOUNDER_A_EMAIL = "founder@acme.test";
const MGR_A_UID = "uid_mgr_a";
const MGR_A_EMAIL = "mgr@acme.test";
const EMP_A_UID = "uid_emp_a";
const EMP_A_EMAIL = "empa@acme.test";

const FOUNDER_B_UID = "uid_founder_b";
const FOUNDER_B_EMAIL = "founder@beta.test";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function nowPast(msAgo = 2000) {
  return new Date(Date.now() - msAgo);
}

function nowFuture(msAhead = 86400000) {
  return new Date(Date.now() + msAhead);
}

function bootAdminContext() {
  return testEnv.authenticatedContext(BOOT_ADMIN_UID, {
    email: BOOT_ADMIN_EMAIL,
    email_verified: true,
  });
}

function verifiedContext(uid, email) {
  return testEnv.authenticatedContext(uid, {
    email,
    email_verified: true,
  });
}

function baseUserPayload(uid, email, role = "EMPLOYEE", tenantRole = "EMPLOYEE", opts = {}) {
  const ts = nowPast(5000);
  return {
    userId: uid,
    name: opts.name || `User ${uid}`,
    email,
    mobileNumber: "+919876543210",
    whatsappNumber: "+919876543210",
    accountStatus: "ACTIVE",
    activeOrganizationId: opts.activeOrganizationId || "",
    organizationIds: opts.organizationIds || [],
    isPlatformSuperAdmin: false,
    department: opts.department || "Operations",
    role,
    tenantRole,
    reportingManagerId: opts.reportingManagerId || "",
    reportingManagerName: opts.reportingManagerName || "",
    managerUids: opts.managerUids || [],
    teamIds: [],
    active: true,
    notificationsEnabled: true,
    createdBy: opts.createdBy || uid,
    createdAt: ts,
    updatedAt: ts,
  };
}

async function createOrgViaBatch(db, uid, email, orgId, orgName) {
  const ts = nowPast(3000);
  const memId = `${orgId}_${uid}`;

  // Step 1: Atomic core org + owner membership + user activeOrganizationId link (3 docs)
  const coreBatch = db.batch();
  coreBatch.set(db.collection("organizations").doc(orgId), {
    organizationId: orgId,
    name: orgName,
    slug: orgId,
    planTier: "FREE",
    status: "ACTIVE",
    ownerUserId: uid,
    bootstrapped: false,
    defaultDepartments: ["Management", "Operations", "Engineering"],
    createdBy: uid,
    createdAt: ts,
    updatedAt: ts,
  });

  coreBatch.set(db.collection("organizationMemberships").doc(memId), {
    membershipId: memId,
    organizationId: orgId,
    organizationName: orgName,
    userId: uid,
    email: email.toLowerCase(),
    displayName: `Owner ${uid}`,
    role: "ORGANIZATION_OWNER",
    departmentId: "dept_management",
    department: "Management",
    reportingManagerId: "",
    reportingManagerName: "",
    managerUids: [],
    active: true,
    invitedBy: uid,
    joinedAt: ts,
    createdAt: ts,
    updatedAt: ts,
  });

  coreBatch.update(db.collection("users").doc(uid), {
    activeOrganizationId: orgId,
    organizationIds: [orgId],
    updatedAt: nowPast(1000),
  });

  await coreBatch.commit();

  // Step 2: Workspace subcollections & FREE subscription created as verified Organization Owner
  const workspaceBatch = db.batch();
  workspaceBatch.set(db.collection("organizations").doc(orgId).collection("members").doc(uid), {
    userId: uid,
    organizationId: orgId,
    email: email.toLowerCase(),
    displayName: `Owner ${uid}`,
    role: "ORGANIZATION_OWNER",
    departmentId: "dept_management",
    department: "Management",
    reportingManagerId: "",
    reportingManagerName: "",
    managerUids: [],
    active: true,
    createdBy: uid,
    createdAt: ts,
    updatedAt: ts,
  });

  workspaceBatch.set(db.collection("organizations").doc(orgId).collection("employees").doc(uid), {
    employeeId: uid,
    organizationId: orgId,
    userId: uid,
    fullName: `Owner ${uid}`,
    email: email.toLowerCase(),
    mobileNumber: "+919876543210",
    whatsappNumber: "+919876543210",
    departmentId: "dept_management",
    department: "Management",
    designation: "Organization Owner",
    skills: [],
    role: "ADMIN",
    tenantRole: "ORGANIZATION_OWNER",
    reportingManagerId: "",
    reportingManagerName: "",
    managerUids: [],
    teamIds: [],
    active: true,
    availabilityStatus: "AVAILABLE",
    currentOpenTaskCount: 0,
    preferredLanguage: "en-IN",
    whatsappNotificationConsent: true,
    createdBy: uid,
    createdAt: ts,
    updatedAt: ts,
  });

  workspaceBatch.set(db.collection("subscriptions").doc(orgId), {
    subscriptionId: orgId,
    organizationId: orgId,
    planTier: "FREE",
    status: "ACTIVE",
    maxEmployees: 50,
    whatsappEnabled: true,
    voiceAiEnabled: true,
    updatedAt: ts,
  });

  workspaceBatch.set(db.collection("organizations").doc(orgId).collection("departments").doc("dept_operations"), {
    departmentId: "dept_operations",
    organizationId: orgId,
    name: "Operations",
    active: true,
    createdBy: uid,
    createdAt: ts,
    updatedAt: ts,
  });

  workspaceBatch.set(db.collection("organizations").doc(orgId).collection("whatsappConnections").doc("default"), {
    connectionId: "default",
    organizationId: orgId,
    mode: "MOCK_MODE",
    connectionStatus: "MOCK_MODE_DISCONNECTED",
    autoSendOnTaskAssign: true,
    updatedBy: uid,
    updatedAt: ts,
  });

  workspaceBatch.set(db.collection("organizations").doc(orgId).collection("settings").doc("departments"), {
    settingType: "DEPARTMENTS",
    organizationId: orgId,
    departments: ["Management", "Operations", "Engineering"],
    updatedBy: uid,
    updatedAt: ts,
  });

  return workspaceBatch.commit();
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

test("Unauthenticated users cannot access top-level or organization-scoped collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(FOUNDER_A_UID).get());
  await assertFails(unauthDb.collection("organizations").doc(ORG_A_ID).get());
  await assertFails(unauthDb.collection("organizationMemberships").get());
  await assertFails(unauthDb.collection("invitations").get());
  await assertFails(
    unauthDb.collection("organizations").doc(ORG_A_ID).collection("tasks").get()
  );
  await assertFails(
    unauthDb.collection("organizations").doc(ORG_A_ID).collection("employees").get()
  );
  await assertFails(unauthDb.collection("tasks").get());
});

test("Self-service user creation, privilege escalation blocking, and atomic organization creation", async () => {
  const founderADb = verifiedContext(FOUNDER_A_UID, FOUNDER_A_EMAIL).firestore();
  const spoofBootDb = testEnv
    .authenticatedContext("spoof_boot", {
      email: BOOT_ADMIN_EMAIL,
      email_verified: false,
    })
    .firestore();

  // Unverified spoofed info@funscholar.com cannot self-create ADMIN
  await assertFails(
    spoofBootDb.collection("users").doc("spoof_boot").set(
      baseUserPayload("spoof_boot", BOOT_ADMIN_EMAIL, "ADMIN", "ORGANIZATION_OWNER")
    )
  );

  // Regular SaaS user cannot self-create with ADMIN role, isPlatformSuperAdmin, or pre-populated orgIds
  await assertFails(
    founderADb.collection("users").doc(FOUNDER_A_UID).set(
      baseUserPayload(FOUNDER_A_UID, FOUNDER_A_EMAIL, "ADMIN", "ORGANIZATION_OWNER")
    )
  );
  await assertFails(
    founderADb.collection("users").doc(FOUNDER_A_UID).set({
      ...baseUserPayload(FOUNDER_A_UID, FOUNDER_A_EMAIL),
      isPlatformSuperAdmin: true,
    })
  );
  await assertFails(
    founderADb.collection("users").doc(FOUNDER_A_UID).set(
      baseUserPayload(FOUNDER_A_UID, FOUNDER_A_EMAIL, "EMPLOYEE", "EMPLOYEE", {
        activeOrganizationId: ORG_A_ID,
        organizationIds: [ORG_A_ID],
      })
    )
  );

  // Valid SaaS user profile creation succeeds
  await assertSucceeds(
    founderADb.collection("users").doc(FOUNDER_A_UID).set(
      baseUserPayload(FOUNDER_A_UID, FOUNDER_A_EMAIL)
    )
  );

  // User cannot escalate own role or switch activeOrganizationId without membership
  await assertFails(
    founderADb.collection("users").doc(FOUNDER_A_UID).update({
      role: "ADMIN",
      updatedAt: nowPast(500),
    })
  );
  await assertFails(
    founderADb.collection("users").doc(FOUNDER_A_UID).update({
      activeOrganizationId: ORG_A_ID,
      updatedAt: nowPast(500),
    })
  );

  // Non-atomic org create without membership doc MUST fail
  await assertFails(
    founderADb.collection("organizations").doc(ORG_A_ID).set({
      organizationId: ORG_A_ID,
      name: "Acme Alpha",
      slug: ORG_A_ID,
      planTier: "FREE",
      status: "ACTIVE",
      ownerUserId: FOUNDER_A_UID,
      createdBy: FOUNDER_A_UID,
      createdAt: nowPast(2000),
      updatedAt: nowPast(2000),
    })
  );

  // Non-bootstrapped user CANNOT create org_funscholar even atomically
  await assertFails(
    createOrgViaBatch(founderADb, FOUNDER_A_UID, FOUNDER_A_EMAIL, "org_funscholar", "Hijacked")
  );

  // Atomic organization creation succeeds cleanly
  await assertSucceeds(
    createOrgViaBatch(founderADb, FOUNDER_A_UID, FOUNDER_A_EMAIL, ORG_A_ID, "Acme Alpha")
  );

  // Client cannot forge PRO subscription
  await assertFails(
    founderADb.collection("subscriptions").doc("org_fake_pro").set({
      subscriptionId: "org_fake_pro",
      organizationId: "org_fake_pro",
      planTier: "PRO",
      status: "ACTIVE",
      maxEmployees: 500,
      whatsappEnabled: true,
      voiceAiEnabled: true,
      updatedAt: nowPast(1000),
    })
  );
});

test("Invitation creation, email verification check, and atomic acceptance workflow", async () => {
  const founderADb = verifiedContext(FOUNDER_A_UID, FOUNDER_A_EMAIL).firestore();
  const empADb = verifiedContext(EMP_A_UID, EMP_A_EMAIL).firestore();
  const founderBDb = verifiedContext(FOUNDER_B_UID, FOUNDER_B_EMAIL).firestore();
  const unverifiedEmpDb = testEnv
    .authenticatedContext("unverified_emp", {
      email: EMP_A_EMAIL,
      email_verified: false,
    })
    .firestore();

  await assertSucceeds(
    founderADb.collection("users").doc(FOUNDER_A_UID).set(
      baseUserPayload(FOUNDER_A_UID, FOUNDER_A_EMAIL)
    )
  );
  await assertSucceeds(
    createOrgViaBatch(founderADb, FOUNDER_A_UID, FOUNDER_A_EMAIL, ORG_A_ID, "Acme Alpha")
  );
  await assertSucceeds(
    empADb.collection("users").doc(EMP_A_UID).set(
      baseUserPayload(EMP_A_UID, EMP_A_EMAIL)
    )
  );

  const ts = nowPast(2000);
  const invId = "inv_empa_1";
  await assertSucceeds(
    founderADb.collection("invitations").doc(invId).set({
      invitationId: invId,
      organizationId: ORG_A_ID,
      organizationName: "Acme Alpha",
      email: EMP_A_EMAIL,
      name: "Emp Alpha",
      whatsappNumber: "+919876543211",
      role: "EMPLOYEE",
      departmentId: "dept_operations",
      department: "Operations",
      status: "PENDING",
      invitedBy: FOUNDER_A_UID,
      invitedByName: "Owner A",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Wrong user & unverified email CANNOT read or accept invitation
  await assertFails(founderBDb.collection("invitations").doc(invId).get());
  await assertFails(unverifiedEmpDb.collection("invitations").doc(invId).get());

  // Matching verified user CAN query and read their invitation
  await assertSucceeds(
    empADb
      .collection("invitations")
      .where("email", "==", EMP_A_EMAIL)
      .where("status", "==", "PENDING")
      .get()
  );

  // Atomic invite acceptance creates membership, member, employee, updates invite & user profile
  const acceptBatch = empADb.batch();
  const memId = `${ORG_A_ID}_${EMP_A_UID}`;
  const acceptTs = nowPast(500);
  acceptBatch.update(empADb.collection("invitations").doc(invId), {
    status: "ACCEPTED",
    acceptedByUserId: EMP_A_UID,
    updatedAt: acceptTs,
  });
  acceptBatch.set(empADb.collection("organizationMemberships").doc(memId), {
    membershipId: memId,
    organizationId: ORG_A_ID,
    organizationName: "Acme Alpha",
    userId: EMP_A_UID,
    email: EMP_A_EMAIL,
    displayName: "Emp Alpha",
    role: "EMPLOYEE",
    departmentId: "dept_operations",
    department: "Operations",
    reportingManagerId: "",
    reportingManagerName: "",
    managerUids: [],
    active: true,
    invitedBy: FOUNDER_A_UID,
    invitationId: invId,
    joinedAt: acceptTs,
    createdAt: acceptTs,
    updatedAt: acceptTs,
  });
  acceptBatch.set(
    empADb.collection("organizations").doc(ORG_A_ID).collection("members").doc(EMP_A_UID),
    {
      userId: EMP_A_UID,
      organizationId: ORG_A_ID,
      email: EMP_A_EMAIL,
      displayName: "Emp Alpha",
      role: "EMPLOYEE",
      departmentId: "dept_operations",
      department: "Operations",
      active: true,
      createdBy: EMP_A_UID,
      createdAt: acceptTs,
      updatedAt: acceptTs,
    }
  );
  acceptBatch.set(
    empADb.collection("organizations").doc(ORG_A_ID).collection("employees").doc(EMP_A_UID),
    {
      employeeId: EMP_A_UID,
      organizationId: ORG_A_ID,
      userId: EMP_A_UID,
      fullName: "Emp Alpha",
      email: EMP_A_EMAIL,
      mobileNumber: "",
      whatsappNumber: "+919876543211",
      departmentId: "dept_operations",
      department: "Operations",
      role: "EMPLOYEE",
      tenantRole: "EMPLOYEE",
      active: true,
      availabilityStatus: "AVAILABLE",
      currentOpenTaskCount: 0,
      preferredLanguage: "en-IN",
      whatsappNotificationConsent: true,
      createdBy: EMP_A_UID,
      createdAt: acceptTs,
      updatedAt: acceptTs,
    }
  );
  acceptBatch.update(empADb.collection("users").doc(EMP_A_UID), {
    activeOrganizationId: ORG_A_ID,
    organizationIds: [ORG_A_ID],
    updatedAt: acceptTs,
  });
  await assertSucceeds(acceptBatch.commit());
});

test("Multi-tenant strict isolation & org-scoped RBAC (Owner, Manager, Employee, Cross-Tenant)", async () => {
  const founderADb = verifiedContext(FOUNDER_A_UID, FOUNDER_A_EMAIL).firestore();
  const mgrADb = verifiedContext(MGR_A_UID, MGR_A_EMAIL).firestore();
  const empADb = verifiedContext(EMP_A_UID, EMP_A_EMAIL).firestore();
  const founderBDb = verifiedContext(FOUNDER_B_UID, FOUNDER_B_EMAIL).firestore();

  // Setup Org A & Org B
  await assertSucceeds(
    founderADb.collection("users").doc(FOUNDER_A_UID).set(
      baseUserPayload(FOUNDER_A_UID, FOUNDER_A_EMAIL)
    )
  );
  await assertSucceeds(
    createOrgViaBatch(founderADb, FOUNDER_A_UID, FOUNDER_A_EMAIL, ORG_A_ID, "Acme Alpha")
  );
  await assertSucceeds(
    founderBDb.collection("users").doc(FOUNDER_B_UID).set(
      baseUserPayload(FOUNDER_B_UID, FOUNDER_B_EMAIL)
    )
  );
  await assertSucceeds(
    createOrgViaBatch(founderBDb, FOUNDER_B_UID, FOUNDER_B_EMAIL, ORG_B_ID, "Beta Corp")
  );

  // Org A Owner provisions Manager A and Employee A inside Org A
  const ts = nowPast(2000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(MGR_A_UID).set(
      baseUserPayload(MGR_A_UID, MGR_A_EMAIL, "MANAGER", "MANAGER", {
        activeOrganizationId: ORG_A_ID,
        organizationIds: [ORG_A_ID],
      })
    );
    await db.collection("users").doc(EMP_A_UID).set(
      baseUserPayload(EMP_A_UID, EMP_A_EMAIL, "EMPLOYEE", "EMPLOYEE", {
        activeOrganizationId: ORG_A_ID,
        organizationIds: [ORG_A_ID],
        reportingManagerId: MGR_A_UID,
        managerUids: [MGR_A_UID],
      })
    );
    await db.collection("organizationMemberships").doc(`${ORG_A_ID}_${MGR_A_UID}`).set({
      membershipId: `${ORG_A_ID}_${MGR_A_UID}`,
      organizationId: ORG_A_ID,
      organizationName: "Acme Alpha",
      userId: MGR_A_UID,
      email: MGR_A_EMAIL,
      role: "MANAGER",
      department: "Operations",
      active: true,
      createdAt: ts,
      updatedAt: ts,
    });
    await db.collection("organizationMemberships").doc(`${ORG_A_ID}_${EMP_A_UID}`).set({
      membershipId: `${ORG_A_ID}_${EMP_A_UID}`,
      organizationId: ORG_A_ID,
      organizationName: "Acme Alpha",
      userId: EMP_A_UID,
      email: EMP_A_EMAIL,
      role: "EMPLOYEE",
      department: "Operations",
      active: true,
      createdAt: ts,
      updatedAt: ts,
    });
  });

  // Org A Owner creates routing rule & task & assignment & whatsappMessage & auditLog
  const orgARef = founderADb.collection("organizations").doc(ORG_A_ID);
  await assertSucceeds(
    orgARef.collection("routingRules").doc("rule_a_1").set({
      ruleId: "rule_a_1",
      organizationId: ORG_A_ID,
      name: "Ops Auto",
      department: "Operations",
      autoAssignEnabled: true,
      active: true,
      createdBy: FOUNDER_A_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  const mgrOrgARef = mgrADb.collection("organizations").doc(ORG_A_ID);
  await assertSucceeds(
    mgrOrgARef.collection("tasks").doc("FS-2026-00001").set({
      organizationId: ORG_A_ID,
      taskCode: "FS-2026-00001",
      title: "Inspect Batch 12",
      description: "Verify packaging.",
      additionalInstructions: "",
      createdBy: MGR_A_UID,
      createdByName: "Manager A",
      assignedEmployeeIds: [EMP_A_UID],
      assignedEmployeeNames: ["Emp A"],
      teamId: "",
      teamName: "",
      department: "Operations",
      priority: "HIGH",
      status: "ASSIGNED",
      deadlineAt: nowFuture(),
      completionRemarks: "",
      attachmentLinks: [],
      evidenceLinks: [],
      managerUids: [MGR_A_UID],
      viewerUids: [FOUNDER_A_UID, MGR_A_UID, EMP_A_UID],
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    mgrOrgARef.collection("taskAssignments").doc("FS-2026-00001_emp_a").set({
      organizationId: ORG_A_ID,
      taskId: "FS-2026-00001",
      taskCode: "FS-2026-00001",
      taskTitle: "Inspect Batch 12",
      department: "Operations",
      priority: "HIGH",
      employeeId: EMP_A_UID,
      employeeName: "Emp A",
      employeeWhatsapp: "+919876543210",
      managerId: MGR_A_UID,
      createdBy: MGR_A_UID,
      status: "ASSIGNED",
      employeeRemarks: "",
      reviewRemarks: "",
      evidenceLinks: [],
      viewerUids: [FOUNDER_A_UID, MGR_A_UID, EMP_A_UID],
      deadlineAt: nowFuture(),
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    mgrADb.collection("whatsappMessages").doc("wa_a_1").set({
      organizationId: ORG_A_ID,
      taskId: "FS-2026-00001",
      taskCode: "FS-2026-00001",
      recipientUserId: EMP_A_UID,
      recipientName: "Emp A",
      recipientPhoneE164: "+919876543210",
      direction: "OUTBOUND",
      templateName: "task_assignment",
      messageBody: "New task FS-2026-00001",
      deliveryStatus: "MOCK_QUEUED",
      mode: "MOCK_MODE",
      errorMessage: "",
      createdBy: MGR_A_UID,
      viewerUids: [FOUNDER_A_UID, MGR_A_UID, EMP_A_UID],
      createdAt: ts,
    })
  );

  // CROSS-TENANT ISOLATION: Tenant B Owner CANNOT read/list/write anything inside Org A or legacy root
  const bTryingOrgA = founderBDb.collection("organizations").doc(ORG_A_ID);
  await assertFails(bTryingOrgA.get());
  await assertFails(bTryingOrgA.collection("employees").get());
  await assertFails(bTryingOrgA.collection("departments").get());
  await assertFails(bTryingOrgA.collection("teams").get());
  await assertFails(bTryingOrgA.collection("tasks").get());
  await assertFails(bTryingOrgA.collection("taskAssignments").get());
  await assertFails(bTryingOrgA.collection("routingRules").get());
  await assertFails(bTryingOrgA.collection("whatsappConnections").doc("default").get());
  await assertFails(bTryingOrgA.collection("settings").doc("departments").get());
  await assertFails(founderBDb.collection("subscriptions").doc(ORG_A_ID).get());
  await assertFails(
    founderBDb
      .collection("whatsappMessages")
      .where("organizationId", "==", ORG_A_ID)
      .get()
  );
  const crossTenantMsgSnap = await assertSucceeds(
    founderBDb
      .collection("whatsappMessages")
      .where("organizationId", "==", ORG_A_ID)
      .where("viewerUids", "array-contains", FOUNDER_B_UID)
      .get()
  );
  if (!crossTenantMsgSnap.empty) {
    throw new Error("Cross-tenant whatsappMessages query leaked documents!");
  }
  await assertFails(founderBDb.collection("whatsappMessages").doc("wa_a_1").get());
  await assertFails(founderBDb.collection("tasks").get());

  // Tenant A scoped whatsappMessages query SUCCEEDS for Org A owner/manager
  await assertSucceeds(
    founderADb
      .collection("whatsappMessages")
      .where("organizationId", "==", ORG_A_ID)
      .where("viewerUids", "array-contains", FOUNDER_A_UID)
      .get()
  );

  // Within Org A: Employee boundaries
  const empOrgARef = empADb.collection("organizations").doc(ORG_A_ID);
  await assertFails(empOrgARef.collection("routingRules").get());
  await assertFails(empOrgARef.collection("whatsappConnections").doc("default").get());
  await assertFails(
    empOrgARef.collection("departments").doc("dept_hack").set({
      departmentId: "dept_hack",
      organizationId: ORG_A_ID,
      name: "Hack",
      active: true,
      createdBy: EMP_A_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  // Employee requires viewerUids filter on org tasks
  await assertFails(empOrgARef.collection("tasks").get());
  await assertSucceeds(
    empOrgARef.collection("tasks").where("viewerUids", "array-contains", EMP_A_UID).get()
  );

  // Employee updates own assignment -> COMPLETION_SUBMITTED, cannot self-approve
  await assertSucceeds(
    empOrgARef.collection("taskAssignments").doc("FS-2026-00001_emp_a").update({
      status: "COMPLETION_SUBMITTED",
      employeeRemarks: "Verified",
      submittedAt: nowPast(400),
      updatedAt: nowPast(400),
    })
  );
  await assertFails(
    empOrgARef.collection("taskAssignments").doc("FS-2026-00001_emp_a").update({
      status: "APPROVED",
      updatedAt: nowPast(300),
    })
  );

  // Manager approves Emp A's assignment; terminal APPROVED locks further Emp A edits
  await assertSucceeds(
    mgrOrgARef.collection("taskAssignments").doc("FS-2026-00001_emp_a").update({
      status: "APPROVED",
      reviewRemarks: "Approved",
      completedAt: nowPast(200),
      updatedAt: nowPast(200),
    })
  );
  await assertFails(
    empOrgARef.collection("taskAssignments").doc("FS-2026-00001_emp_a").update({
      status: "IN_PROGRESS",
      updatedAt: nowPast(100),
    })
  );

  // Manager self-approval blocked inside org
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx
      .firestore()
      .collection("organizations")
      .doc(ORG_A_ID)
      .collection("taskAssignments")
      .doc("mgr_self")
      .set({
        organizationId: ORG_A_ID,
        taskId: "FS-2026-00001",
        taskCode: "FS-2026-00001",
        taskTitle: "Self Check",
        department: "Operations",
        priority: "HIGH",
        employeeId: MGR_A_UID,
        employeeName: "Manager A",
        employeeWhatsapp: "+919876543210",
        managerId: FOUNDER_A_UID,
        createdBy: MGR_A_UID,
        status: "COMPLETION_SUBMITTED",
        employeeRemarks: "",
        reviewRemarks: "",
        evidenceLinks: [],
        viewerUids: [FOUNDER_A_UID, MGR_A_UID],
        deadlineAt: nowFuture(),
        createdAt: ts,
        updatedAt: ts,
      });
  });
  await assertFails(
    mgrOrgARef.collection("taskAssignments").doc("mgr_self").update({
      status: "APPROVED",
      updatedAt: nowPast(100),
    })
  );

  // Shadow @DocumentId 'id' leakage rejected in org teams
  await assertFails(
    orgARef.collection("teams").doc("team_a").set({
      id: "team_a",
      organizationId: ORG_A_ID,
      name: "Core",
      department: "Operations",
      leaderId: MGR_A_UID,
      leaderName: "Manager A",
      memberIds: [EMP_A_UID],
      memberNames: ["Emp A"],
      viewerUids: [FOUNDER_A_UID, MGR_A_UID, EMP_A_UID],
      active: true,
      createdBy: FOUNDER_A_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Immutable taskEvents & auditLogs
  await assertSucceeds(
    empOrgARef.collection("taskEvents").doc("evt_a_1").set({
      organizationId: ORG_A_ID,
      taskId: "FS-2026-00001",
      taskCode: "FS-2026-00001",
      assignmentId: "FS-2026-00001_emp_a",
      actorId: EMP_A_UID,
      actorName: "Emp A",
      actorRole: "EMPLOYEE",
      eventType: "COMMENT_ADDED",
      message: "Checked batch.",
      viewerUids: [FOUNDER_A_UID, MGR_A_UID, EMP_A_UID],
      createdAt: ts,
    })
  );
  await assertFails(
    founderADb
      .collection("organizations")
      .doc(ORG_A_ID)
      .collection("taskEvents")
      .doc("evt_a_1")
      .update({ message: "Tampered" })
  );

  await assertSucceeds(
    founderADb.collection("auditLogs").doc("audit_1").set({
      auditLogId: "audit_1",
      organizationId: ORG_A_ID,
      actorId: FOUNDER_A_UID,
      actorEmail: FOUNDER_A_EMAIL,
      actorRole: "ORGANIZATION_OWNER",
      action: "CREATE_TASK",
      targetPath: `organizations/${ORG_A_ID}/tasks/FS-2026-00001`,
      summary: "Created task",
      createdAt: ts,
    })
  );
  await assertFails(
    founderADb.collection("auditLogs").doc("audit_1").delete()
  );

  // Backend-only collections stay blocked from client writes
  await assertFails(founderADb.collection("whatsappWebhookEvents").doc("wh_1").get());
  await assertFails(founderADb.collection("reminderRuns").doc("rr_1").get());
  await assertFails(
    orgARef.collection("voiceTaskDrafts").doc("d_1").set({ draftId: "d_1", createdBy: FOUNDER_A_UID })
  );
});

test("Legacy org_funscholar compatibility preserved for info@funscholar.com and blocked for external tenants", async () => {
  const bootDb = bootAdminContext().firestore();
  const founderBDb = verifiedContext(FOUNDER_B_UID, FOUNDER_B_EMAIL).firestore();
  const ts = nowPast(2000);

  await assertSucceeds(
    bootDb.collection("users").doc(BOOT_ADMIN_UID).set(
      baseUserPayload(BOOT_ADMIN_UID, BOOT_ADMIN_EMAIL, "ADMIN", "ORGANIZATION_OWNER", {
        activeOrganizationId: "org_funscholar",
        organizationIds: ["org_funscholar"],
      })
    )
  );
  await assertSucceeds(
    bootDb.collection("departments").doc("operations").set({
      departmentId: "operations",
      name: "Operations",
      active: true,
      createdBy: BOOT_ADMIN_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    bootDb.collection("systemSettings").doc("whatsappConfig").set({
      settingType: "WHATSAPP_CONFIG",
      mode: "MOCK_MODE",
      connectionStatus: "MOCK_MODE_DISCONNECTED",
      businessPhoneNumber: "+919876543210",
      updatedBy: BOOT_ADMIN_UID,
      updatedAt: ts,
    })
  );

  // External Tenant B user cannot access legacy root collections
  await assertSucceeds(
    founderBDb.collection("users").doc(FOUNDER_B_UID).set(
      baseUserPayload(FOUNDER_B_UID, FOUNDER_B_EMAIL)
    )
  );
  await assertSucceeds(
    createOrgViaBatch(founderBDb, FOUNDER_B_UID, FOUNDER_B_EMAIL, ORG_B_ID, "Beta Corp")
  );
  await assertFails(founderBDb.collection("departments").doc("operations").get());
  await assertFails(founderBDb.collection("systemSettings").doc("whatsappConfig").get());
});

test("Enterprise orgUnits hierarchy, DRM downward inheritance, upward/sibling denial & cross-unit task rules", async () => {
  const founderADb = verifiedContext(FOUNDER_A_UID, FOUNDER_A_EMAIL).firestore();
  const drmHwhUid = "uid_drm_hwh";
  const drmHwhDb = verifiedContext(drmHwhUid, "drm.hwh@acme.test").firestore();
  const empADb = verifiedContext(EMP_A_UID, EMP_A_EMAIL).firestore();
  const ts = nowPast(2000);

  await assertSucceeds(
    founderADb.collection("users").doc(FOUNDER_A_UID).set(baseUserPayload(FOUNDER_A_UID, FOUNDER_A_EMAIL))
  );
  await assertSucceeds(
    createOrgViaBatch(founderADb, FOUNDER_A_UID, FOUNDER_A_EMAIL, ORG_A_ID, "Eastern Railway")
  );

  const orgRef = founderADb.collection("organizations").doc(ORG_A_ID);

  // Create Zone -> Howrah Div -> Howrah Station, plus sibling Sealdah Div
  await assertSucceeds(
    orgRef.collection("orgUnits").doc("unit_er").set({
      unitId: "unit_er",
      organizationId: ORG_A_ID,
      parentUnitId: "",
      parentUnitName: "",
      unitType: "ZONE",
      unitName: "Eastern Railway",
      unitCode: "ER",
      unitPath: "unit_er",
      unitHierarchyIds: ["unit_er"],
      hierarchyDepth: 0,
      hierarchyOrder: 0,
      active: true,
      createdBy: FOUNDER_A_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    orgRef.collection("orgUnits").doc("unit_div_hwh").set({
      unitId: "unit_div_hwh",
      organizationId: ORG_A_ID,
      parentUnitId: "unit_er",
      parentUnitName: "Eastern Railway",
      unitType: "DIVISION",
      unitName: "Howrah Division",
      unitCode: "HWH",
      unitPath: "unit_er/unit_div_hwh",
      unitHierarchyIds: ["unit_er", "unit_div_hwh"],
      hierarchyDepth: 1,
      hierarchyOrder: 1,
      active: true,
      createdBy: FOUNDER_A_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    orgRef.collection("orgUnits").doc("unit_div_slda").set({
      unitId: "unit_div_slda",
      organizationId: ORG_A_ID,
      parentUnitId: "unit_er",
      parentUnitName: "Eastern Railway",
      unitType: "DIVISION",
      unitName: "Sealdah Division",
      unitCode: "SLDA",
      unitPath: "unit_er/unit_div_slda",
      unitHierarchyIds: ["unit_er", "unit_div_slda"],
      hierarchyDepth: 1,
      hierarchyOrder: 2,
      active: true,
      createdBy: FOUNDER_A_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Seed DRM Howrah (DIVISION_ADMIN scoped strictly to unit_div_hwh) and Emp A
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("organizationMemberships").doc(`${ORG_A_ID}_${drmHwhUid}`).set({
      membershipId: `${ORG_A_ID}_${drmHwhUid}`,
      organizationId: ORG_A_ID,
      organizationName: "Eastern Railway",
      userId: drmHwhUid,
      email: "drm.hwh@acme.test",
      role: "DIVISION_ADMIN",
      department: "Operating",
      primaryUnitId: "unit_div_hwh",
      primaryUnitName: "Howrah Division",
      authorizedUnitIds: ["unit_div_hwh"],
      active: true,
      createdAt: ts,
      updatedAt: ts,
    });
    await db.collection("organizationMemberships").doc(`${ORG_A_ID}_${EMP_A_UID}`).set({
      membershipId: `${ORG_A_ID}_${EMP_A_UID}`,
      organizationId: ORG_A_ID,
      organizationName: "Eastern Railway",
      userId: EMP_A_UID,
      email: EMP_A_EMAIL,
      role: "EMPLOYEE",
      department: "Operating",
      primaryUnitId: "unit_stn_hwh",
      active: true,
      createdAt: ts,
      updatedAt: ts,
    });
  });

  // DRM Howrah CAN create child station under Howrah Division
  const drmOrgRef = drmHwhDb.collection("organizations").doc(ORG_A_ID);
  await assertSucceeds(
    drmOrgRef.collection("orgUnits").doc("unit_stn_hwh").set({
      unitId: "unit_stn_hwh",
      organizationId: ORG_A_ID,
      parentUnitId: "unit_div_hwh",
      parentUnitName: "Howrah Division",
      unitType: "STATION",
      unitName: "Howrah Junction",
      unitCode: "HWH-STN",
      unitPath: "unit_er/unit_div_hwh/unit_stn_hwh",
      unitHierarchyIds: ["unit_er", "unit_div_hwh", "unit_stn_hwh"],
      hierarchyDepth: 2,
      hierarchyOrder: 3,
      active: true,
      createdBy: drmHwhUid,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // DRM Howrah CANNOT create unit under Sealdah Division or update parent Zone unit_er
  await assertFails(
    drmOrgRef.collection("orgUnits").doc("unit_stn_sdah").set({
      unitId: "unit_stn_sdah",
      organizationId: ORG_A_ID,
      parentUnitId: "unit_div_slda",
      parentUnitName: "Sealdah Division",
      unitType: "STATION",
      unitName: "Sealdah Station",
      unitCode: "SDAH",
      unitPath: "unit_er/unit_div_slda/unit_stn_sdah",
      unitHierarchyIds: ["unit_er", "unit_div_slda", "unit_stn_sdah"],
      hierarchyDepth: 2,
      hierarchyOrder: 4,
      active: true,
      createdBy: drmHwhUid,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertFails(
    drmOrgRef.collection("orgUnits").doc("unit_er").update({
      unitName: "Tampered Zone",
      updatedAt: nowPast(100),
    })
  );

  // Employee CANNOT create orgUnits
  const empOrgRef = empADb.collection("organizations").doc(ORG_A_ID);
  await assertFails(
    empOrgRef.collection("orgUnits").doc("unit_rogue").set({
      unitId: "unit_rogue",
      organizationId: ORG_A_ID,
      parentUnitId: "unit_stn_hwh",
      unitType: "TEAM",
      unitName: "Rogue Team",
      unitPath: "unit_er/unit_div_hwh/unit_stn_hwh/unit_rogue",
      unitHierarchyIds: ["unit_er", "unit_div_hwh", "unit_stn_hwh", "unit_rogue"],
      hierarchyDepth: 3,
      hierarchyOrder: 5,
      active: true,
      createdBy: EMP_A_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Owner creates task in Howrah Station (DRM inherits read!) and task in Sealdah Div (DRM denied!)
  await assertSucceeds(
    orgRef.collection("tasks").doc("FS-2026-00011").set({
      organizationId: ORG_A_ID,
      taskCode: "FS-2026-00011",
      title: "Howrah Yard Signal",
      description: "Check points.",
      additionalInstructions: "",
      unitId: "unit_stn_hwh",
      unitName: "Howrah Junction",
      unitPath: "unit_er/unit_div_hwh/unit_stn_hwh",
      unitHierarchyIds: ["unit_er", "unit_div_hwh", "unit_stn_hwh"],
      createdBy: FOUNDER_A_UID,
      createdByName: "GM",
      assignedEmployeeIds: [EMP_A_UID],
      assignedEmployeeNames: ["Emp A"],
      teamId: "",
      teamName: "",
      department: "Operating",
      priority: "HIGH",
      status: "ASSIGNED",
      deadlineAt: nowFuture(),
      completionRemarks: "",
      attachmentLinks: [],
      evidenceLinks: [],
      managerUids: [FOUNDER_A_UID],
      viewerUids: [FOUNDER_A_UID, EMP_A_UID],
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    orgRef.collection("tasks").doc("FS-2026-00012").set({
      organizationId: ORG_A_ID,
      taskCode: "FS-2026-00012",
      title: "Sealdah Track Check",
      description: "Routine.",
      additionalInstructions: "",
      unitId: "unit_div_slda",
      unitName: "Sealdah Division",
      unitPath: "unit_er/unit_div_slda",
      unitHierarchyIds: ["unit_er", "unit_div_slda"],
      createdBy: FOUNDER_A_UID,
      createdByName: "GM",
      assignedEmployeeIds: [],
      assignedEmployeeNames: [],
      teamId: "",
      teamName: "",
      department: "Engineering",
      priority: "MEDIUM",
      status: "ASSIGNED",
      deadlineAt: nowFuture(),
      completionRemarks: "",
      attachmentLinks: [],
      evidenceLinks: [],
      managerUids: [FOUNDER_A_UID],
      viewerUids: [FOUNDER_A_UID],
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // DRM Howrah CAN get inherited Howrah station task even if not in viewerUids, CANNOT get Sealdah task
  await assertSucceeds(drmOrgRef.collection("tasks").doc("FS-2026-00011").get());
  await assertFails(drmOrgRef.collection("tasks").doc("FS-2026-00012").get());
});
