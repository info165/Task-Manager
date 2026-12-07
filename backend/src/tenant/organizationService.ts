import crypto from "node:crypto";
import { FieldValue, Firestore, Timestamp } from "firebase-admin/firestore";
import { AppConfig } from "../config";
import { FirebaseServices } from "../firebase";
import {
  DEFAULT_ORGANIZATION_ID,
  DEFAULT_ORGANIZATION_NAME,
  OrganizationDoc,
  OrganizationMembershipDoc,
  TenantRole,
  UserDoc,
  normalizeTenantRole,
  tenantRoleToLegacyRole,
} from "../types";

export const DEFAULT_DEPARTMENTS = [
  "Operations",
  "Content",
  "Sales",
  "Engineering",
  "Finance",
  "HR",
  "Design",
  "Support",
];

function slugifyOrgName(name: string): string {
  const base = name
    .trim()
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, "_")
    .replace(/^_+|_+$/g, "")
    .slice(0, 28);
  return base || "org";
}

function slugifyId(raw: string): string {
  return raw
    .trim()
    .toLowerCase()
    .replace(/[^a-z0-9_-]+/g, "_")
    .replace(/^_+|_+$/g, "")
    .slice(0, 80);
}

export async function writeAuditLog(
  db: Firestore,
  params: {
    organizationId: string;
    actorId: string;
    actorEmail: string;
    actorRole: string;
    action: string;
    targetPath: string;
    summary: string;
    metadata?: Record<string, unknown>;
  }
): Promise<void> {
  const id = `aud_${crypto.randomUUID().replace(/-/g, "").slice(0, 14)}`;
  await db
    .collection("auditLogs")
    .doc(id)
    .set({
      auditLogId: id,
      organizationId: params.organizationId,
      actorId: params.actorId.slice(0, 128),
      actorEmail: params.actorEmail.slice(0, 150),
      actorRole: params.actorRole.slice(0, 60),
      action: params.action.slice(0, 80),
      targetPath: params.targetPath.slice(0, 240),
      summary: params.summary.slice(0, 500),
      metadata: params.metadata || {},
      createdAt: FieldValue.serverTimestamp(),
    });
}

async function seedOrgDefaultsIfMissing(params: {
  db: Firestore;
  organizationId: string;
  organizationName: string;
  ownerUid: string;
}): Promise<void> {
  const { db, organizationId, ownerUid } = params;
  const orgRef = db.collection("organizations").doc(organizationId);
  const batch = db.batch();

  const [subSnap, counterSnap, intSnap, waSnap, deptSettingSnap] = await Promise.all([
    db.collection("subscriptions").doc(organizationId).get(),
    orgRef.collection("settings").doc("taskCounter").get(),
    orgRef.collection("settings").doc("integration").get(),
    orgRef.collection("whatsappConnections").doc("default").get(),
    orgRef.collection("settings").doc("departments").get(),
  ]);

  if (!subSnap.exists) {
    batch.set(db.collection("subscriptions").doc(organizationId), {
      subscriptionId: organizationId,
      organizationId,
      planTier: "PRO",
      status: "ACTIVE",
      maxEmployees: 250,
      whatsappEnabled: true,
      voiceAiEnabled: true,
      updatedAt: FieldValue.serverTimestamp(),
    });
  }

  if (!counterSnap.exists) {
    batch.set(orgRef.collection("settings").doc("taskCounter"), {
      settingType: "TASK_COUNTER",
      organizationId,
      year: new Date().getUTCFullYear(),
      lastSequence: 0,
      updatedBy: ownerUid,
      updatedAt: FieldValue.serverTimestamp(),
    });
  }

  if (!intSnap.exists) {
    batch.set(orgRef.collection("settings").doc("integration"), {
      settingType: "INTEGRATION_HEALTH",
      organizationId,
      autoAssignMode: false,
      requireManagerVerificationForCompletion: true,
      autoSendOnTaskAssign: true,
      firebaseStatus: "CONNECTED",
      updatedBy: ownerUid,
      updatedAt: FieldValue.serverTimestamp(),
    });
  }

  if (!waSnap.exists) {
    batch.set(orgRef.collection("whatsappConnections").doc("default"), {
      connectionId: "default",
      organizationId,
      mode: "MOCK_MODE",
      connectionStatus: "NOT_CONFIGURED",
      webhookStatus: "AWAITING_VERIFICATION",
      webhookVerified: false,
      graphApiVersion: "v23.0",
      updatedBy: ownerUid,
      updatedAt: FieldValue.serverTimestamp(),
    });
  }

  if (!deptSettingSnap.exists) {
    batch.set(orgRef.collection("settings").doc("departments"), {
      settingType: "DEPARTMENTS",
      organizationId,
      departments: DEFAULT_DEPARTMENTS,
      updatedBy: ownerUid,
      updatedAt: FieldValue.serverTimestamp(),
    });
  }

  for (const deptName of DEFAULT_DEPARTMENTS) {
    const deptId = slugifyId(deptName);
    const deptRef = orgRef.collection("departments").doc(deptId);
    const existingDept = await deptRef.get();
    if (!existingDept.exists) {
      batch.set(deptRef, {
        departmentId: deptId,
        organizationId,
        name: deptName,
        description: `${deptName} department`,
        headUserId: "",
        active: true,
        createdBy: ownerUid,
        createdAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      });
    }
  }

  await batch.commit();
}

/**
 * Idempotently copies existing root-level single-tenant collections into
 * `organizations/{organizationId}/...` without deleting or corrupting original documents.
 */
export async function migrateLegacyRootToOrganization(
  db: Firestore,
  organizationId: string,
  actorUid: string
): Promise<{
  organizationId: string;
  migratedCounts: Record<string, number>;
}> {
  const orgRef = db.collection("organizations").doc(organizationId);
  const orgSnap = await orgRef.get();
  const orgName =
    (orgSnap.data()?.name as string | undefined) || DEFAULT_ORGANIZATION_NAME;

  const counts: Record<string, number> = {
    usersToMembers: 0,
    employees: 0,
    departments: 0,
    teams: 0,
    tasks: 0,
    taskAssignments: 0,
    taskEvents: 0,
    routingRules: 0,
    voiceTaskDrafts: 0,
    whatsappMessages: 0,
    settings: 0,
  };

  // 1. Users -> memberships + org members + employees (if missing)
  const rootUsers = await db.collection("users").get();
  for (const doc of rootUsers.docs) {
    const u = doc.data() as Partial<UserDoc>;
    const uid = u.userId || doc.id;
    const role = normalizeTenantRole(u.tenantRole || u.role, Boolean(u.isPlatformSuperAdmin));
    const effectiveOrgRole: TenantRole =
      role === "PLATFORM_SUPER_ADMIN" ? "ORGANIZATION_OWNER" : role;
    const membershipId = `${organizationId}_${uid}`;

    const memRef = db.collection("organizationMemberships").doc(membershipId);
    const orgMemberRef = orgRef.collection("members").doc(uid);
    const [memSnap, orgMemberSnap, empSnap] = await Promise.all([
      memRef.get(),
      orgMemberRef.get(),
      orgRef.collection("employees").doc(uid).get(),
    ]);

    if (!memSnap.exists) {
      await memRef.set({
        membershipId,
        organizationId,
        organizationName: orgName,
        userId: uid,
        email: u.email || "",
        displayName: u.name || u.email || uid,
        role: effectiveOrgRole,
        departmentId: slugifyId(u.department || "operations"),
        department: u.department || "Operations",
        reportingManagerId: u.reportingManagerId || "",
        reportingManagerName: u.reportingManagerName || "",
        managerUids: u.managerUids || [],
        active: u.active !== false,
        invitedBy: u.createdBy || actorUid,
        joinedAt: u.createdAt || FieldValue.serverTimestamp(),
        createdAt: u.createdAt || FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      });
      counts.usersToMembers += 1;
    }

    if (!orgMemberSnap.exists) {
      await orgMemberRef.set({
        userId: uid,
        organizationId,
        email: u.email || "",
        displayName: u.name || u.email || uid,
        role: effectiveOrgRole,
        departmentId: slugifyId(u.department || "operations"),
        department: u.department || "Operations",
        reportingManagerId: u.reportingManagerId || "",
        reportingManagerName: u.reportingManagerName || "",
        managerUids: u.managerUids || [],
        active: u.active !== false,
        createdBy: u.createdBy || actorUid,
        createdAt: u.createdAt || FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      });
    }

    if (!empSnap.exists) {
      await orgRef.collection("employees").doc(uid).set({
        employeeId: uid,
        organizationId,
        userId: uid,
        employeeCode: u.employeeCode || uid,
        fullName: u.name || u.email || uid,
        email: u.email || "",
        mobileNumber: u.mobileNumber || "",
        whatsappNumber: u.whatsappNumber || "",
        departmentId: slugifyId(u.department || "operations"),
        department: u.department || "Operations",
        designation: u.designation || "",
        skills: u.skills || [],
        role: tenantRoleToLegacyRole(effectiveOrgRole),
        reportingManagerId: u.reportingManagerId || "",
        reportingManagerName: u.reportingManagerName || "",
        managerUids: u.managerUids || [],
        teamIds: u.teamIds || [],
        active: u.active !== false,
        availabilityStatus: u.availabilityStatus || "AVAILABLE",
        currentOpenTaskCount: u.currentOpenTaskCount ?? 0,
        preferredLanguage: u.preferredLanguage || "en-IN",
        whatsappNotificationConsent: u.whatsappNotificationConsent !== false,
        createdBy: u.createdBy || actorUid,
        createdAt: u.createdAt || FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      });
      counts.employees += 1;
    }

    const existingOrgIds = Array.isArray(u.organizationIds) ? u.organizationIds : [];
    if (!u.activeOrganizationId || !existingOrgIds.includes(organizationId)) {
      await doc.ref.set(
        {
          accountStatus: u.accountStatus || "ACTIVE",
          activeOrganizationId: u.activeOrganizationId || organizationId,
          organizationIds: Array.from(new Set([...existingOrgIds, organizationId])).slice(0, 20),
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
    }
  }

  // 2. Copy simple tenant-scoped collections non-destructively (create only if absent in target org)
  const copyCollection = async (
    rootCol: string,
    targetSubCol: string,
    countKey: keyof typeof counts
  ) => {
    const snap = await db.collection(rootCol).get();
    for (const d of snap.docs) {
      const targetRef = orgRef.collection(targetSubCol).doc(d.id);
      const existing = await targetRef.get();
      if (!existing.exists) {
        await targetRef.set({
          ...d.data(),
          organizationId,
        });
        counts[countKey] += 1;
      }
    }
  };

  await copyCollection("employees", "employees", "employees");
  await copyCollection("departments", "departments", "departments");
  await copyCollection("teams", "teams", "teams");
  await copyCollection("tasks", "tasks", "tasks");
  await copyCollection("taskAssignments", "taskAssignments", "taskAssignments");
  await copyCollection("taskEvents", "taskEvents", "taskEvents");
  await copyCollection("routingRules", "routingRules", "routingRules");
  await copyCollection("voiceTaskDrafts", "voiceTaskDrafts", "voiceTaskDrafts");

  // 3. Migrate root systemSettings / integrationSettings
  const [waCfgSnap, deptCfgSnap, counterCfgSnap, intGlobalSnap] = await Promise.all([
    db.collection("systemSettings").doc("whatsappConfig").get(),
    db.collection("systemSettings").doc("departments").get(),
    db.collection("systemSettings").doc("taskCounter").get(),
    db.collection("integrationSettings").doc("global").get(),
  ]);

  if (waCfgSnap.exists) {
    const targetWa = orgRef.collection("whatsappConnections").doc("default");
    const targetSetting = orgRef.collection("settings").doc("whatsappConfig");
    const waData = waCfgSnap.data() || {};
    await Promise.all([
      targetWa.set(
        {
          connectionId: "default",
          organizationId,
          mode: waData.mode || "MOCK_MODE",
          connectionStatus: waData.connectionStatus || "NOT_CONFIGURED",
          webhookStatus: waData.webhookStatus || "AWAITING_VERIFICATION",
          webhookVerified: Boolean(waData.webhookVerified),
          businessPhoneNumber: waData.businessPhoneNumber || "",
          backendServiceUrl: waData.backendServiceUrl || "",
          lastWebhookVerifiedAt: waData.lastWebhookVerifiedAt || null,
          lastWebhookReceivedAt: waData.lastWebhookReceivedAt || null,
          lastTestMessageId: waData.lastTestMessageId || "",
          lastTestDeliveryStatus: waData.lastTestDeliveryStatus || "",
          lastTestRecipient: waData.lastTestRecipient || "",
          lastTestError: waData.lastTestError || "",
          updatedBy: actorUid,
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      ),
      targetSetting.set(
        {
          ...waData,
          organizationId,
        },
        { merge: true }
      ),
    ]);
    counts.settings += 1;
  }

  if (deptCfgSnap.exists) {
    const existing = await orgRef.collection("settings").doc("departments").get();
    if (!existing.exists) {
      await orgRef
        .collection("settings")
        .doc("departments")
        .set({ ...deptCfgSnap.data(), organizationId });
      counts.settings += 1;
    }
  }

  if (counterCfgSnap.exists) {
    const existing = await orgRef.collection("settings").doc("taskCounter").get();
    const rootSeq = Number(counterCfgSnap.data()?.lastSequence || 0);
    const orgSeq = Number(existing.data()?.lastSequence || 0);
    if (!existing.exists || rootSeq > orgSeq) {
      await orgRef
        .collection("settings")
        .doc("taskCounter")
        .set({ ...counterCfgSnap.data(), organizationId }, { merge: true });
      counts.settings += 1;
    }
  }

  if (intGlobalSnap.exists) {
    const existing = await orgRef.collection("settings").doc("integration").get();
    if (!existing.exists) {
      await orgRef
        .collection("settings")
        .doc("integration")
        .set({ ...intGlobalSnap.data(), organizationId });
      counts.settings += 1;
    }
  }

  // 4. Stamp organizationId onto legacy root whatsappMessages missing it
  const waMsgSnap = await db.collection("whatsappMessages").limit(500).get();
  for (const d of waMsgSnap.docs) {
    if (!d.data().organizationId) {
      await d.ref.update({ organizationId });
      counts.whatsappMessages += 1;
    }
  }

  return { organizationId, migratedCounts: counts };
}

/**
 * Bootstraps Funscholar Innovations Pvt Ltd (`org_funscholar`) safely and idempotently,
 * links the verified admin `info@funscholar.com`, and runs non-destructive legacy migration.
 */
export async function bootstrapFunscholarOrganization(params: {
  firebase: FirebaseServices;
  config: AppConfig;
  actorUid: string;
  actorEmail: string;
  actorName?: string;
}): Promise<{
  organization: OrganizationDoc;
  migratedCounts: Record<string, number>;
}> {
  const { firebase, actorUid, actorEmail, actorName } = params;
  const db = firebase.db;
  const orgId = DEFAULT_ORGANIZATION_ID;
  const orgRef = db.collection("organizations").doc(orgId);
  const existingOrg = await orgRef.get();

  if (!existingOrg.exists) {
    await orgRef.set({
      organizationId: orgId,
      name: DEFAULT_ORGANIZATION_NAME,
      slug: "funscholar",
      planTier: "PRO",
      status: "ACTIVE",
      ownerUserId: actorUid,
      bootstrapped: true,
      defaultDepartments: DEFAULT_DEPARTMENTS,
      createdBy: actorUid,
      createdAt: FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp(),
    });
  }

  await seedOrgDefaultsIfMissing({
    db,
    organizationId: orgId,
    organizationName: DEFAULT_ORGANIZATION_NAME,
    ownerUid: actorUid,
  });

  // Ensure owner user doc and membership exist
  const userRef = db.collection("users").doc(actorUid);
  const userSnap = await userRef.get();
  const prevOrgs = Array.isArray(userSnap.data()?.organizationIds)
    ? (userSnap.data()!.organizationIds as string[])
    : [];

  await userRef.set(
    {
      userId: actorUid,
      name:
        (userSnap.data()?.name as string | undefined) ||
        actorName ||
        "Funscholar Admin",
      email: actorEmail,
      mobileNumber: (userSnap.data()?.mobileNumber as string | undefined) || "",
      whatsappNumber: (userSnap.data()?.whatsappNumber as string | undefined) || "",
      accountStatus: "ACTIVE",
      activeOrganizationId:
        (userSnap.data()?.activeOrganizationId as string | undefined) || orgId,
      organizationIds: Array.from(new Set([...prevOrgs, orgId])).slice(0, 20),
      department: (userSnap.data()?.department as string | undefined) || "Management",
      role: "ADMIN",
      tenantRole: "ORGANIZATION_OWNER",
      reportingManagerId: "",
      reportingManagerName: "",
      managerUids: [],
      teamIds: (userSnap.data()?.teamIds as string[] | undefined) || [],
      active: true,
      notificationsEnabled: true,
      createdBy: (userSnap.data()?.createdBy as string | undefined) || actorUid,
      createdAt: userSnap.data()?.createdAt || FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp(),
    },
    { merge: true }
  );

  const memId = `${orgId}_${actorUid}`;
  await db.collection("organizationMemberships").doc(memId).set(
    {
      membershipId: memId,
      organizationId: orgId,
      organizationName: DEFAULT_ORGANIZATION_NAME,
      userId: actorUid,
      email: actorEmail,
      displayName: actorName || "Funscholar Admin",
      role: "ORGANIZATION_OWNER",
      departmentId: "management",
      department: "Management",
      reportingManagerId: "",
      reportingManagerName: "",
      managerUids: [],
      active: true,
      invitedBy: actorUid,
      joinedAt: FieldValue.serverTimestamp(),
      createdAt: FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp(),
    },
    { merge: true }
  );

  await orgRef.collection("members").doc(actorUid).set(
    {
      userId: actorUid,
      organizationId: orgId,
      email: actorEmail,
      displayName: actorName || "Funscholar Admin",
      role: "ORGANIZATION_OWNER",
      departmentId: "management",
      department: "Management",
      reportingManagerId: "",
      reportingManagerName: "",
      managerUids: [],
      active: true,
      createdBy: actorUid,
      createdAt: FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp(),
    },
    { merge: true }
  );

  const { migratedCounts } = await migrateLegacyRootToOrganization(
    db,
    orgId,
    actorUid
  );

  await writeAuditLog(db, {
    organizationId: orgId,
    actorId: actorUid,
    actorEmail,
    actorRole: "ORGANIZATION_OWNER",
    action: "BOOTSTRAP_ORGANIZATION",
    targetPath: `organizations/${orgId}`,
    summary: `Bootstrapped ${DEFAULT_ORGANIZATION_NAME} and migrated legacy data safely.`,
    metadata: migratedCounts,
  });

  const finalOrgSnap = await orgRef.get();
  return {
    organization: finalOrgSnap.data() as OrganizationDoc,
    migratedCounts,
  };
}

/**
 * Creates a brand-new independent SaaS tenant organization and sets the creator as ORGANIZATION_OWNER.
 */
export async function createTenantOrganization(params: {
  db: Firestore;
  creatorUid: string;
  creatorEmail: string;
  creatorName: string;
  whatsappNumber?: string;
  organizationName: string;
}): Promise<{
  organization: OrganizationDoc;
  membership: OrganizationMembershipDoc;
}> {
  const { db, creatorUid, creatorEmail, creatorName, organizationName } = params;
  const cleanName = organizationName.trim().slice(0, 100);
  const slug = slugifyOrgName(cleanName);
  const suffix = crypto.randomUUID().replace(/-/g, "").slice(0, 8);
  const organizationId = `org_${slug}_${suffix}`;

  const orgRef = db.collection("organizations").doc(organizationId);
  const userRef = db.collection("users").doc(creatorUid);
  const userSnap = await userRef.get();
  const prevOrgs = Array.isArray(userSnap.data()?.organizationIds)
    ? (userSnap.data()!.organizationIds as string[])
    : [];

  const orgDoc: OrganizationDoc = {
    organizationId,
    name: cleanName,
    slug,
    planTier: "FREE",
    status: "ACTIVE",
    ownerUserId: creatorUid,
    bootstrapped: false,
    defaultDepartments: DEFAULT_DEPARTMENTS,
    createdBy: creatorUid,
  };

  await orgRef.set({
    ...orgDoc,
    createdAt: FieldValue.serverTimestamp(),
    updatedAt: FieldValue.serverTimestamp(),
  });

  await seedOrgDefaultsIfMissing({
    db,
    organizationId,
    organizationName: cleanName,
    ownerUid: creatorUid,
  });

  const membershipId = `${organizationId}_${creatorUid}`;
  const membershipPayload: OrganizationMembershipDoc = {
    membershipId,
    organizationId,
    organizationName: cleanName,
    userId: creatorUid,
    email: creatorEmail,
    displayName: creatorName || creatorEmail,
    role: "ORGANIZATION_OWNER",
    departmentId: "operations",
    department: "Operations",
    reportingManagerId: "",
    reportingManagerName: "",
    managerUids: [],
    active: true,
    invitedBy: creatorUid,
  };

  const batch = db.batch();
  batch.set(db.collection("organizationMemberships").doc(membershipId), {
    ...membershipPayload,
    joinedAt: FieldValue.serverTimestamp(),
    createdAt: FieldValue.serverTimestamp(),
    updatedAt: FieldValue.serverTimestamp(),
  });
  batch.set(orgRef.collection("members").doc(creatorUid), {
    userId: creatorUid,
    organizationId,
    email: creatorEmail,
    displayName: creatorName || creatorEmail,
    role: "ORGANIZATION_OWNER",
    departmentId: "operations",
    department: "Operations",
    reportingManagerId: "",
    reportingManagerName: "",
    managerUids: [],
    active: true,
    createdBy: creatorUid,
    createdAt: FieldValue.serverTimestamp(),
    updatedAt: FieldValue.serverTimestamp(),
  });
  batch.set(orgRef.collection("employees").doc(creatorUid), {
    employeeId: creatorUid,
    organizationId,
    userId: creatorUid,
    employeeCode: creatorUid.slice(0, 12).toUpperCase(),
    fullName: creatorName || creatorEmail,
    email: creatorEmail,
    mobileNumber: params.whatsappNumber || "",
    whatsappNumber: params.whatsappNumber || "",
    departmentId: "operations",
    department: "Operations",
    designation: "Organization Owner",
    skills: [],
    role: "ADMIN",
    reportingManagerId: "",
    reportingManagerName: "",
    managerUids: [],
    teamIds: [],
    active: true,
    availabilityStatus: "AVAILABLE",
    currentOpenTaskCount: 0,
    preferredLanguage: "en-IN",
    whatsappNotificationConsent: true,
    createdBy: creatorUid,
    createdAt: FieldValue.serverTimestamp(),
    updatedAt: FieldValue.serverTimestamp(),
  });
  batch.set(
    userRef,
    {
      userId: creatorUid,
      name: (userSnap.data()?.name as string | undefined) || creatorName || creatorEmail,
      email: creatorEmail,
      mobileNumber: (userSnap.data()?.mobileNumber as string | undefined) || "",
      whatsappNumber:
        (userSnap.data()?.whatsappNumber as string | undefined) ||
        params.whatsappNumber ||
        "",
      accountStatus: "ACTIVE",
      activeOrganizationId: organizationId,
      organizationIds: Array.from(new Set([...prevOrgs, organizationId])).slice(0, 20),
      department: "Operations",
      role: "ADMIN",
      tenantRole: "ORGANIZATION_OWNER",
      reportingManagerId: "",
      reportingManagerName: "",
      managerUids: [],
      teamIds: [],
      active: true,
      notificationsEnabled: true,
      createdBy: (userSnap.data()?.createdBy as string | undefined) || creatorUid,
      createdAt: userSnap.data()?.createdAt || FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp(),
    },
    { merge: true }
  );
  await batch.commit();

  await writeAuditLog(db, {
    organizationId,
    actorId: creatorUid,
    actorEmail: creatorEmail,
    actorRole: "ORGANIZATION_OWNER",
    action: "CREATE_ORGANIZATION",
    targetPath: `organizations/${organizationId}`,
    summary: `Created tenant organization "${cleanName}".`,
  });

  return { organization: orgDoc, membership: membershipPayload };
}

export async function createOrganizationInvitation(params: {
  db: Firestore;
  organizationId: string;
  organizationName: string;
  actorUid: string;
  actorEmail: string;
  actorName: string;
  actorRole: TenantRole;
  inviteEmail: string;
  inviteName: string;
  whatsappNumber?: string;
  role: TenantRole;
  department: string;
  primaryUnitId?: string;
  primaryUnitName?: string;
}): Promise<{ invitationId: string }> {
  const { db, organizationId, organizationName } = params;
  const invitationId = `inv_${crypto.randomUUID().replace(/-/g, "").slice(0, 14)}`;
  const cleanEmail = params.inviteEmail.trim().toLowerCase();
  const expiresAt = Timestamp.fromMillis(Date.now() + 14 * 24 * 60 * 60 * 1000);

  await db.collection("invitations").doc(invitationId).set({
    invitationId,
    organizationId,
    organizationName,
    email: cleanEmail,
    name: params.inviteName.trim().slice(0, 100),
    whatsappNumber: (params.whatsappNumber || "").trim().slice(0, 25),
    role: params.role,
    departmentId: slugifyId(params.department || "operations"),
    department: params.department.trim().slice(0, 80) || "Operations",
    primaryUnitId: (params.primaryUnitId || "").trim().slice(0, 128),
    primaryUnitName: (params.primaryUnitName || "").trim().slice(0, 120),
    status: "PENDING",
    invitedBy: params.actorUid,
    invitedByName: params.actorName || params.actorEmail,
    createdAt: FieldValue.serverTimestamp(),
    updatedAt: FieldValue.serverTimestamp(),
    expiresAt,
  });

  await writeAuditLog(db, {
    organizationId,
    actorId: params.actorUid,
    actorEmail: params.actorEmail,
    actorRole: params.actorRole,
    action: "INVITE_MEMBER",
    targetPath: `invitations/${invitationId}`,
    summary: `Invited ${cleanEmail} as ${params.role} in ${organizationName}.`,
  });

  return { invitationId };
}
