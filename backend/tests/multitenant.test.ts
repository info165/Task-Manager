import assert from "node:assert/strict";
import { AddressInfo } from "node:net";
import { after, before, beforeEach, test } from "node:test";
import { Timestamp } from "firebase-admin/firestore";
import { createApp } from "../src/app";
import { loadConfig } from "../src/config";
import { FirebaseServices, initFirebaseServices } from "../src/firebase";
import { orgSubCollection } from "../src/tenant/tenantCollections";
import { DEFAULT_ORGANIZATION_ID } from "../src/types";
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

class StubProvider implements WhatsAppProvider {
  public readonly mode = "MOCK" as const;
  public sent: Array<{ target: DispatchTarget; payload: MetaOutboundPayload }> = [];

  async sendMessage(target: DispatchTarget, payload: MetaOutboundPayload): Promise<DispatchResult> {
    this.sent.push({ target, payload });
    return {
      mode: "MOCK",
      deliveryStatus: "MOCK_QUEUED",
      externalMessageId: `mock_mt_${this.sent.length}`,
      errorMessage: "",
    };
  }

  async checkHealth(): Promise<HealthCheckResult> {
    return {
      providerMode: "MOCK",
      connected: false,
      status: "MOCK_MODE_ACTIVE",
      details: "Stub provider",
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
let provider: StubProvider;
let service: FunscholarWhatsAppService;
let baseUrl: string;
let server: ReturnType<ReturnType<typeof createApp>["listen"]>;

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

before(async () => {
  const config = loadConfig({
    GOOGLE_CLOUD_PROJECT: "task-manager-516610",
    FIRESTORE_DATABASE_ID: "ai-studio-android-funschol-f6c3f9ae-ba0b-45c2-8f33-04696daabb9f",
    WHATSAPP_PROVIDER_MODE: "mock",
    META_APP_SECRET: "mt_app_secret",
    META_WEBHOOK_VERIFY_TOKEN: "mt_verify_token",
    BOOTSTRAPPED_ADMIN_EMAIL: "info@funscholar.com",
  });
  firebase = initFirebaseServices(config);
  provider = new StubProvider();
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
  provider.sent = [];
  await Promise.all([
    clearDocTree("organizations"),
    clearDocTree("organizationMemberships"),
    clearDocTree("invitations"),
    clearDocTree("auditLogs"),
    clearDocTree("subscriptions"),
    clearDocTree("users"),
    clearDocTree("employees"),
    clearDocTree("departments"),
    clearDocTree("teams"),
    clearDocTree("tasks"),
    clearDocTree("taskAssignments"),
    clearDocTree("taskEvents"),
    clearDocTree("routingRules"),
    clearDocTree("systemSettings"),
    clearDocTree("integrationSettings"),
    clearDocTree("whatsappMessages"),
  ]);
});

test("Multi-tenant SaaS lifecycle: org creation, invitations, Funscholar bootstrap migration, and strict cross-tenant isolation", async () => {
  const authMock = firebase.auth as unknown as {
    verifyIdToken: (tok: string) => Promise<{ uid: string; email?: string; email_verified?: boolean; name?: string }>;
  };
  const originalVerify = authMock.verifyIdToken.bind(firebase.auth);
  authMock.verifyIdToken = async (tok: string) => {
    if (tok === "tok_funscholar_admin") {
      return {
        uid: "uid_funscholar_admin",
        email: "info@funscholar.com",
        email_verified: true,
        name: "Funscholar Owner",
      };
    }
    if (tok === "tok_tenant_b_owner") {
      return {
        uid: "uid_b_owner",
        email: "founder@acme.io",
        email_verified: true,
        name: "Acme Founder",
      };
    }
    if (tok === "tok_tenant_b_emp") {
      return {
        uid: "uid_b_emp",
        email: "dev@acme.io",
        email_verified: true,
        name: "Acme Dev",
      };
    }
    throw new Error("Invalid token");
  };

  try {
    // 1. Seed legacy root data before bootstrapping Funscholar
    const now = Timestamp.now();
    await firebase.db.collection("users").doc("uid_legacy_emp").set({
      userId: "uid_legacy_emp",
      name: "Legacy Ops Employee",
      email: "legacy@funscholar.com",
      mobileNumber: "+919800000111",
      whatsappNumber: "+919800000111",
      department: "Operations",
      role: "EMPLOYEE",
      reportingManagerId: "uid_funscholar_admin",
      reportingManagerName: "Funscholar Owner",
      managerUids: ["uid_funscholar_admin"],
      teamIds: [],
      active: true,
      notificationsEnabled: true,
      createdBy: "uid_funscholar_admin",
      createdAt: now,
      updatedAt: now,
    });
    await firebase.db.collection("tasks").doc("FS-2026-00099").set({
      taskCode: "FS-2026-00099",
      title: "Legacy Funscholar Task",
      description: "Must be preserved in org_funscholar",
      additionalInstructions: "",
      createdBy: "uid_funscholar_admin",
      createdByName: "Funscholar Owner",
      assignedEmployeeIds: ["uid_legacy_emp"],
      assignedEmployeeNames: ["Legacy Ops Employee"],
      teamId: "",
      teamName: "",
      department: "Operations",
      priority: "MEDIUM",
      status: "ASSIGNED",
      deadlineAt: Timestamp.fromMillis(Date.now() + 86400_000),
      completionRemarks: "",
      attachmentLinks: [],
      evidenceLinks: [],
      managerUids: ["uid_funscholar_admin"],
      viewerUids: ["uid_funscholar_admin", "uid_legacy_emp"],
      createdAt: now,
      updatedAt: now,
    });

    // 2. Arbitrary user CANNOT bootstrap org_funscholar
    const nonAdminBoot = await fetch(`${baseUrl}/api/organizations/bootstrap-funscholar`, {
      method: "POST",
      headers: { Authorization: "Bearer tok_tenant_b_owner" },
    });
    assert.equal(nonAdminBoot.status, 403);

    // 3. Verified info@funscholar.com CAN bootstrap org_funscholar and migrate legacy records non-destructively
    const adminBoot = await fetch(`${baseUrl}/api/organizations/bootstrap-funscholar`, {
      method: "POST",
      headers: { Authorization: "Bearer tok_funscholar_admin" },
    });
    assert.equal(adminBoot.status, 200);
    const bootJson = (await adminBoot.json()) as {
      ok: boolean;
      organization: { organizationId: string };
      migratedCounts: Record<string, number>;
    };
    assert.equal(bootJson.organization.organizationId, DEFAULT_ORGANIZATION_ID);
    assert.equal(bootJson.migratedCounts.tasks, 1);

    const migratedTaskSnap = await orgSubCollection(
      firebase.db,
      DEFAULT_ORGANIZATION_ID,
      "tasks"
    )
      .doc("FS-2026-00099")
      .get();
    assert.equal(migratedTaskSnap.exists, true);
    const legacyTaskStillExists = await firebase.db.collection("tasks").doc("FS-2026-00099").get();
    assert.equal(legacyTaskStillExists.exists, true);

    // 4. Tenant B founder creates independent organization
    const createOrgRes = await fetch(`${baseUrl}/api/organizations`, {
      method: "POST",
      headers: {
        Authorization: "Bearer tok_tenant_b_owner",
        "Content-Type": "application/json",
      },
      body: JSON.stringify({
        organizationName: "Acme Robotics Ltd",
        ownerName: "Acme Founder",
      }),
    });
    assert.equal(createOrgRes.status, 201);
    const createOrgJson = (await createOrgRes.json()) as {
      ok: boolean;
      organization: { organizationId: string; name: string };
      membership: { role: string };
    };
    const orgBId = createOrgJson.organization.organizationId;
    assert.ok(orgBId.startsWith("org_acme_robotics_ltd_"));
    assert.equal(createOrgJson.membership.role, "ORGANIZATION_OWNER");

    // 5. Tenant B owner invites dev@acme.io, dev accepts invitation
    const inviteRes = await fetch(`${baseUrl}/api/organizations/${orgBId}/invitations`, {
      method: "POST",
      headers: {
        Authorization: "Bearer tok_tenant_b_owner",
        "Content-Type": "application/json",
        "X-Organization-Id": orgBId,
      },
      body: JSON.stringify({
        email: "dev@acme.io",
        name: "Acme Dev",
        whatsappNumber: "+919800000222",
        role: "EMPLOYEE",
        department: "Engineering",
      }),
    });
    assert.equal(inviteRes.status, 201);
    const inviteJson = (await inviteRes.json()) as { invitationId: string };

    const acceptRes = await fetch(`${baseUrl}/api/invitations/${inviteJson.invitationId}/accept`, {
      method: "POST",
      headers: { Authorization: "Bearer tok_tenant_b_emp" },
    });
    assert.equal(acceptRes.status, 200);
    const devMemSnap = await firebase.db
      .collection("organizationMemberships")
      .doc(`${orgBId}_uid_b_emp`)
      .get();
    assert.equal(devMemSnap.exists, true);
    assert.equal(devMemSnap.data()?.role, "EMPLOYEE");

    // 6. Cross-tenant access to org_funscholar by Tenant B owner MUST be denied (403)
    const crossTenantNotify = await fetch(
      `${baseUrl}/api/tasks/FS-2026-00099/notify`,
      {
        method: "POST",
        headers: {
          Authorization: "Bearer tok_tenant_b_owner",
          "Content-Type": "application/json",
          "X-Organization-Id": DEFAULT_ORGANIZATION_ID,
        },
        body: "{}",
      }
    );
    assert.equal(crossTenantNotify.status, 403);

    // 7. Even without X-Organization-Id, Tenant B owner scoped to Org B cannot see Funscholar task -> 404
    const crossTenantImplicit = await fetch(
      `${baseUrl}/api/tasks/FS-2026-00099/notify`,
      {
        method: "POST",
        headers: {
          Authorization: "Bearer tok_tenant_b_owner",
          "Content-Type": "application/json",
        },
        body: "{}",
      }
    );
    assert.equal(crossTenantImplicit.status, 404);

    // 8. Diagnostics endpoint reports verified project & named database ID
    const diagRes = await fetch(`${baseUrl}/api/diagnostics/firestore`, {
      headers: { Authorization: "Bearer tok_funscholar_admin" },
    });
    assert.equal(diagRes.status, 200);
    const diag = (await diagRes.json()) as {
      projectId: string;
      firestoreDatabaseId: string;
      connected: boolean;
      activeOrganizationId: string;
      tenantRole: string;
    };
    assert.equal(diag.projectId, "task-manager-516610");
    assert.equal(
      diag.firestoreDatabaseId,
      "ai-studio-android-funschol-f6c3f9ae-ba0b-45c2-8f33-04696daabb9f"
    );
    assert.equal(diag.connected, true);
    assert.equal(diag.activeOrganizationId, DEFAULT_ORGANIZATION_ID);
    assert.equal(diag.tenantRole, "ORGANIZATION_OWNER");
  } finally {
    authMock.verifyIdToken = originalVerify;
  }
});
