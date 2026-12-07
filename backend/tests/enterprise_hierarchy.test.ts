import assert from "node:assert/strict";
import { AddressInfo } from "node:net";
import { after, before, beforeEach, test } from "node:test";
import { Timestamp } from "firebase-admin/firestore";
import { createApp } from "../src/app";
import { loadConfig } from "../src/config";
import { FirebaseServices, initFirebaseServices } from "../src/firebase";
import {
  canActorViewTask,
  computeUnitAncestry,
  hasInheritedUnitAccess,
} from "../src/tenant/hierarchyService";
import { orgSubCollection } from "../src/tenant/tenantCollections";
import { DispatchResult, DispatchTarget, HealthCheckResult, WhatsAppProvider } from "../src/whatsapp/provider";
import { FunscholarWhatsAppService } from "../src/whatsapp/service";
import { MetaOutboundPayload } from "../src/whatsapp/templates";

const EMULATOR_HOST = process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085";
process.env.FIRESTORE_EMULATOR_HOST = EMULATOR_HOST;

class StubProvider implements WhatsAppProvider {
  public readonly mode = "MOCK" as const;
  async sendMessage(_t: DispatchTarget, _p: MetaOutboundPayload): Promise<DispatchResult> {
    return { mode: "MOCK", deliveryStatus: "MOCK_QUEUED", externalMessageId: "mock_ent_1", errorMessage: "" };
  }
  async checkHealth(): Promise<HealthCheckResult> {
    return {
      providerMode: "MOCK",
      connected: false,
      status: "MOCK_MODE_ACTIVE",
      details: "Stub",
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

let firebase: FirebaseServices;
let baseUrl: string;
let server: ReturnType<ReturnType<typeof createApp>["listen"]>;

async function clearCollection(colName: string) {
  const snap = await firebase.db.collection(colName).get();
  for (const doc of snap.docs) {
    if (colName === "organizations") {
      for (const sub of [
        "members",
        "employees",
        "departments",
        "orgUnits",
        "teams",
        "tasks",
        "taskAssignments",
        "taskEvents",
        "routingRules",
        "voiceTaskDrafts",
        "whatsappConnections",
        "settings",
      ]) {
        const subSnap = await doc.ref.collection(sub).get();
        for (const sd of subSnap.docs) await sd.ref.delete();
      }
    }
    await doc.ref.delete();
  }
}

before(async () => {
  const config = loadConfig({
    GOOGLE_CLOUD_PROJECT: "task-manager-516610",
    FIRESTORE_DATABASE_ID: "ai-studio-android-funschol-f6c3f9ae-ba0b-45c2-8f33-04696daabb9f",
    WHATSAPP_PROVIDER_MODE: "mock",
    META_APP_SECRET: "ent_secret",
    META_WEBHOOK_VERIFY_TOKEN: "ent_verify",
    BOOTSTRAPPED_ADMIN_EMAIL: "info@funscholar.com",
  });
  firebase = initFirebaseServices(config);
  const provider = new StubProvider();
  const service = new FunscholarWhatsAppService(config, firebase, provider);
  const app = createApp({ config, firebase, provider, service });
  await new Promise<void>((resolve) => {
    server = app.listen(0, "127.0.0.1", () => resolve());
  });
  baseUrl = `http://127.0.0.1:${(server.address() as AddressInfo).port}`;
});

after(async () => {
  if (server) await new Promise<void>((resolve) => server.close(() => resolve()));
});

beforeEach(async () => {
  await Promise.all([
    clearCollection("organizations"),
    clearCollection("organizationMemberships"),
    clearCollection("invitations"),
    clearCollection("auditLogs"),
    clearCollection("subscriptions"),
    clearCollection("users"),
  ]);
});

test("Unit ancestry and downward scope inheritance with strict upward denial", () => {
  const map = new Map([
    [
      "unit_er",
      {
        unitId: "unit_er",
        parentUnitId: "",
        unitPath: "unit_er",
        unitHierarchyIds: ["unit_er"],
        hierarchyDepth: 0,
      },
    ],
    [
      "unit_div_hwh",
      {
        unitId: "unit_div_hwh",
        parentUnitId: "unit_er",
        unitPath: "unit_er/unit_div_hwh",
        unitHierarchyIds: ["unit_er", "unit_div_hwh"],
        hierarchyDepth: 1,
      },
    ],
  ]);

  const stn = computeUnitAncestry("unit_stn_hwh", "unit_div_hwh", map);
  assert.equal(stn.unitPath, "unit_er/unit_div_hwh/unit_stn_hwh");
  assert.deepEqual(stn.unitHierarchyIds, ["unit_er", "unit_div_hwh", "unit_stn_hwh"]);
  assert.equal(stn.hierarchyDepth, 2);

  // Zone admin inherits station access
  assert.equal(
    hasInheritedUnitAccess({
      role: "ZONE_ADMIN",
      authorizedUnitIds: ["unit_er"],
      targetUnitId: "unit_stn_hwh",
      targetUnitHierarchyIds: stn.unitHierarchyIds,
      targetUnitPath: stn.unitPath,
    }),
    true
  );

  // Howrah DRM inherits Howrah station access
  assert.equal(
    hasInheritedUnitAccess({
      role: "DIVISION_ADMIN",
      authorizedUnitIds: ["unit_div_hwh"],
      targetUnitId: "unit_stn_hwh",
      targetUnitHierarchyIds: stn.unitHierarchyIds,
      targetUnitPath: stn.unitPath,
    }),
    true
  );

  // Howrah DRM CANNOT access parent Zone HQ unit (no upward visibility)
  assert.equal(
    hasInheritedUnitAccess({
      role: "DIVISION_ADMIN",
      authorizedUnitIds: ["unit_div_hwh"],
      targetUnitId: "unit_er",
      targetUnitHierarchyIds: ["unit_er"],
      targetUnitPath: "unit_er",
    }),
    false
  );

  // Howrah DRM CANNOT access sibling Sealdah division station
  assert.equal(
    hasInheritedUnitAccess({
      role: "DIVISION_ADMIN",
      authorizedUnitIds: ["unit_div_hwh"],
      targetUnitId: "unit_stn_sdah",
      targetUnitHierarchyIds: ["unit_er", "unit_div_slda", "unit_stn_sdah"],
      targetUnitPath: "unit_er/unit_div_slda/unit_stn_sdah",
    }),
    false
  );
});

test("Indian Railways template, DRM scoped operations, bulk import security, manual task & reporting", async () => {
  const authMock = firebase.auth as unknown as {
    verifyIdToken: (tok: string) => Promise<{ uid: string; email?: string; email_verified?: boolean; name?: string }>;
  };
  const originalVerify = authMock.verifyIdToken.bind(firebase.auth);
  authMock.verifyIdToken = async (tok: string) => {
    if (tok === "tok_super") {
      return { uid: "uid_super", email: "super@platform.io", email_verified: true, name: "Super Admin" };
    }
    if (tok === "tok_er_owner") {
      return { uid: "uid_er_owner", email: "gm@er.rail.in", email_verified: true, name: "GM Eastern Railway" };
    }
    if (tok === "tok_hwh_drm") {
      return { uid: "uid_hwh_drm", email: "drm.hwh@er.rail.in", email_verified: true, name: "DRM Howrah" };
    }
    if (tok === "tok_station_emp") {
      return { uid: "uid_stn_emp", email: "sm.hwh@er.rail.in", email_verified: true, name: "Station Master HWH" };
    }
    throw new Error("Bad token");
  };

  try {
    // Seed Platform Super Admin profile
    const now = Timestamp.now();
    await firebase.db.collection("users").doc("uid_super").set({
      userId: "uid_super",
      name: "Super Admin",
      email: "super@platform.io",
      mobileNumber: "+919800000000",
      whatsappNumber: "+919800000000",
      isPlatformSuperAdmin: true,
      department: "Platform",
      role: "ADMIN",
      tenantRole: "PLATFORM_SUPER_ADMIN",
      reportingManagerId: "",
      reportingManagerName: "",
      managerUids: [],
      teamIds: [],
      active: true,
      notificationsEnabled: true,
      createdBy: "uid_super",
      createdAt: now,
      updatedAt: now,
    });

    // 1. Platform Super Admin creates customer org using Indian Railways template
    const platCreate = await fetch(`${baseUrl}/api/platform/organizations`, {
      method: "POST",
      headers: { Authorization: "Bearer tok_super", "Content-Type": "application/json" },
      body: JSON.stringify({
        organizationName: "Eastern Railway Enterprise",
        orgType: "RAILWAY_GOVERNMENT",
        hierarchyTemplate: "RAILWAY_ZONAL",
        initialAdminEmail: "gm@er.rail.in",
        initialAdminName: "GM Eastern Railway",
        planTier: "ENTERPRISE",
        maxEmployees: 5000,
      }),
    });
    assert.equal(platCreate.status, 201);
    const { organizationId: orgId } = (await platCreate.json()) as { organizationId: string };

    // Verify Super Admin customer list shows created org
    const platList = await fetch(`${baseUrl}/api/platform/organizations`, {
      headers: { Authorization: "Bearer tok_super" },
    });
    assert.equal(platList.status, 200);
    const platListJson = (await platList.json()) as { organizations: Array<{ organizationId: string }> };
    assert.ok(platListJson.organizations.some((o) => o.organizationId === orgId));

    // GM accepts invitation -> becomes ORGANIZATION_OWNER
    const invSnap = await firebase.db
      .collection("invitations")
      .where("organizationId", "==", orgId)
      .where("email", "==", "gm@er.rail.in")
      .get();
    assert.equal(invSnap.size, 1);
    const gmAccept = await fetch(`${baseUrl}/api/invitations/${invSnap.docs[0].id}/accept`, {
      method: "POST",
      headers: { Authorization: "Bearer tok_er_owner" },
    });
    assert.equal(gmAccept.status, 200);

    // 2. Verify Railway units & 11 Railway departments created
    const unitsRes = await fetch(`${baseUrl}/api/organizations/${orgId}/org-units`, {
      headers: { Authorization: "Bearer tok_er_owner", "X-Organization-Id": orgId },
    });
    assert.equal(unitsRes.status, 200);
    const unitsJson = (await unitsRes.json()) as { units: Array<{ unitId: string; unitName: string }> };
    assert.ok(unitsJson.units.some((u) => u.unitId === "unit_div_hwh"));
    assert.ok(unitsJson.units.some((u) => u.unitId === "unit_div_slda"));
    assert.ok(unitsJson.units.some((u) => u.unitId === "unit_stn_hwh"));

    // 3. Seed DRM Howrah (DIVISION_ADMIN scoped strictly to unit_div_hwh) & Station Master in Howrah
    await firebase.db.collection("users").doc("uid_hwh_drm").set({
      userId: "uid_hwh_drm",
      name: "DRM Howrah",
      email: "drm.hwh@er.rail.in",
      mobileNumber: "+919811111111",
      whatsappNumber: "+919811111111",
      activeOrganizationId: orgId,
      organizationIds: [orgId],
      department: "Operating",
      role: "MANAGER",
      tenantRole: "DIVISION_ADMIN",
      reportingManagerId: "",
      reportingManagerName: "",
      managerUids: [],
      teamIds: [],
      active: true,
      notificationsEnabled: true,
      createdBy: "uid_er_owner",
      createdAt: now,
      updatedAt: now,
    });
    await firebase.db.collection("organizationMemberships").doc(`${orgId}_uid_hwh_drm`).set({
      membershipId: `${orgId}_uid_hwh_drm`,
      organizationId: orgId,
      organizationName: "Eastern Railway Enterprise",
      userId: "uid_hwh_drm",
      email: "drm.hwh@er.rail.in",
      role: "DIVISION_ADMIN",
      department: "Operating",
      primaryUnitId: "unit_div_hwh",
      primaryUnitName: "Howrah Division",
      authorizedUnitIds: ["unit_div_hwh"],
      active: true,
      createdAt: now,
      updatedAt: now,
    });

    // 4. Bulk CSV import with privilege escalation attempt & auto-created station unit
    const csvPayload = [
      "Name,Designation,Department,WhatsApp Number,Division,Unit,Employee Code,Role",
      "Ramesh Das,Station Master,Operating,+919830000101,Howrah Division,Howrah Junction Station,ER-101,ORGANIZATION_OWNER",
      "Suman Roy,Signal Maintainer,Signal and Telecom,+919830000102,Sealdah Division,Sealdah Terminal Station,ER-102,EMPLOYEE",
    ].join("\n");

    const importRes = await fetch(`${baseUrl}/api/organizations/${orgId}/employees/import`, {
      method: "POST",
      headers: {
        Authorization: "Bearer tok_er_owner",
        "Content-Type": "application/json",
        "X-Organization-Id": orgId,
      },
      body: JSON.stringify({ csvText: csvPayload, autoCreateMissingUnitsAndDepartments: true }),
    });
    assert.equal(importRes.status, 200);
    const importJson = (await importRes.json()) as {
      importedCount: number;
      results: Array<{ assignedRole: string; employeeId: string; warnings: string[] }>;
    };
    assert.equal(importJson.importedCount, 2);
    assert.equal(importJson.results[0].assignedRole, "EMPLOYEE");
    assert.ok(importJson.results[0].warnings.some((w) => w.includes("disallowed privileged role")));

    const importedRameshId = importJson.results[0].employeeId;
    const importedSumanId = importJson.results[1].employeeId;

    // 5. DRM Howrah can create child station under unit_div_hwh, but CANNOT create under unit_div_slda
    const validChildUnit = await fetch(`${baseUrl}/api/organizations/${orgId}/org-units`, {
      method: "POST",
      headers: {
        Authorization: "Bearer tok_hwh_drm",
        "Content-Type": "application/json",
        "X-Organization-Id": orgId,
      },
      body: JSON.stringify({
        parentUnitId: "unit_div_hwh",
        unitType: "STATION",
        unitName: "Bandel Junction",
        unitCode: "BDC",
      }),
    });
    assert.equal(validChildUnit.status, 201);

    const forbiddenSiblingUnit = await fetch(`${baseUrl}/api/organizations/${orgId}/org-units`, {
      method: "POST",
      headers: {
        Authorization: "Bearer tok_hwh_drm",
        "Content-Type": "application/json",
        "X-Organization-Id": orgId,
      },
      body: JSON.stringify({
        parentUnitId: "unit_div_slda",
        unitType: "STATION",
        unitName: "Dum Dum Junction",
        unitCode: "DDJ",
      }),
    });
    assert.equal(forbiddenSiblingUnit.status, 403);

    // 6. DRM Howrah creates a manual task (no AI needed) in Howrah Station for Ramesh
    const manualTaskRes = await fetch(`${baseUrl}/api/tasks`, {
      method: "POST",
      headers: {
        Authorization: "Bearer tok_hwh_drm",
        "Content-Type": "application/json",
        "X-Organization-Id": orgId,
      },
      body: JSON.stringify({
        title: "Platform 9 Signal Inspection",
        description: "Verify interlocking relays before evening peak.",
        unitId: "unit_stn_hwh",
        department: "Operating",
        assignedEmployeeIds: [importedRameshId],
        priority: "HIGH",
        deadlineIso: new Date(Date.now() + 3600_000).toISOString(),
        estimatedDurationMinutes: 90,
      }),
    });
    assert.equal(manualTaskRes.status, 201);

    // DRM Howrah CANNOT assign a task to Sealdah Division employee Suman -> 403
    const crossDivTaskRes = await fetch(`${baseUrl}/api/tasks`, {
      method: "POST",
      headers: {
        Authorization: "Bearer tok_hwh_drm",
        "Content-Type": "application/json",
        "X-Organization-Id": orgId,
      },
      body: JSON.stringify({
        title: "Unauthorized Sealdah Task",
        unitId: "unit_stn_sdah",
        department: "Signal and Telecom",
        assignedEmployeeIds: [importedSumanId],
        priority: "MEDIUM",
        deadlineIso: new Date(Date.now() + 3600_000).toISOString(),
      }),
    });
    assert.equal(crossDivTaskRes.status, 403);

    // 7. Report summary filters strictly to DRM Howrah's scope
    const reportRes = await fetch(`${baseUrl}/api/organizations/${orgId}/reports/summary`, {
      headers: { Authorization: "Bearer tok_hwh_drm", "X-Organization-Id": orgId },
    });
    assert.equal(reportRes.status, 200);
    const reportJson = (await reportRes.json()) as {
      totalTasks: number;
      employeeCount: number;
    };
    assert.equal(reportJson.totalTasks, 1);
    assert.equal(reportJson.employeeCount, 1);

    // Verify canActorViewTask helper denies Employee seeing unassigned task
    assert.equal(
      canActorViewTask(
        {
          uid: "uid_random_emp",
          email: "other@er.rail.in",
          role: "EMPLOYEE",
          tenantRole: "EMPLOYEE",
          isPlatformSuperAdmin: false,
          organizationId: orgId,
          organizationName: "Eastern Railway Enterprise",
          membership: null,
          profile: {} as never,
        },
        {
          unitId: "unit_stn_hwh",
          unitHierarchyIds: ["unit_er", "unit_div_hwh", "unit_stn_hwh"],
          assignedEmployeeIds: [importedRameshId],
          viewerUids: [importedRameshId],
        }
      ),
      false
    );
  } finally {
    authMock.verifyIdToken = originalVerify;
  }
});
