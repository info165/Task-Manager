import crypto from "node:crypto";
import express, { Request, Response, Router } from "express";
import { FieldValue, Timestamp } from "firebase-admin/firestore";
import multer from "multer";
import { z } from "zod";
import {
  FfmpegAudioProcessor,
  MAX_ADMIN_AUDIO_BYTES,
  TranscodeRunner,
} from "../ai/audioProcessor";
import { GeminiTaskService } from "../ai/geminiService";
import {
  SUPPORTED_SPEECH_LANGUAGES,
  SpeechToTextService,
} from "../ai/speechService";
import { AppConfig } from "../config";
import { FirebaseServices, verifyFirestoreDiagnostics } from "../firebase";
import {
  createFirebaseAuthMiddleware,
  requireRole,
  requireTenantMembership,
} from "../middleware/auth";
import {
  evaluateRoutingCandidates,
  loadNormalizedDirectory,
} from "../routing/routingEngine";
import {
  bootstrapFunscholarOrganization,
  createOrganizationInvitation,
  createTenantOrganization,
  migrateLegacyRootToOrganization,
  writeAuditLog,
} from "../tenant/organizationService";
import {
  getOrgScopedAssignment,
  getOrgScopedTask,
  orgSubCollection,
} from "../tenant/tenantCollections";
import {
  DEFAULT_ORGANIZATION_ID,
  InvitationDoc,
  OrganizationDoc,
  OrganizationMembershipDoc,
  SpeechLanguageCode,
  TaskAssignmentDoc,
  TaskDoc,
  TenantRole,
  UserDoc,
  VoiceTaskExtraction,
  isOrgAdminRole,
  tenantRoleToLegacyRole,
} from "../types";
import { createEnterpriseRouter } from "./enterpriseRoutes";
import { normalizePhoneToE164 } from "../whatsapp/commandParser";
import { WhatsAppProvider } from "../whatsapp/provider";
import { FunscholarWhatsAppService } from "../whatsapp/service";

const SAFE_DOC_ID_REGEX = /^[a-zA-Z0-9_-]{1,128}$/;

function isValidDocIdParam(val: string): boolean {
  return SAFE_DOC_ID_REGEX.test(val);
}

const createOrgSchema = z.object({
  organizationName: z.string().min(2).max(100),
  ownerName: z.string().min(1).max(100).optional(),
  whatsappNumber: z.string().max(25).optional(),
});

const inviteMemberSchema = z.object({
  email: z.string().email().max(150),
  name: z.string().min(1).max(100),
  whatsappNumber: z.string().max(25).default(""),
  role: z
    .enum([
      "ORGANIZATION_OWNER",
      "ORGANIZATION_ADMIN",
      "ZONE_ADMIN",
      "DIVISION_ADMIN",
      "DEPARTMENT_HEAD",
      "UNIT_IN_CHARGE",
      "MANAGER",
      "EMPLOYEE",
    ])
    .default("EMPLOYEE"),
  department: z.string().min(1).max(80).default("Operations"),
  primaryUnitId: z.string().max(128).default(""),
  primaryUnitName: z.string().max(120).default(""),
});

const notifySchema = z.object({
  assignmentIds: z.array(z.string().regex(SAFE_DOC_ID_REGEX)).max(50).optional(),
});

const reviewSchema = z.object({
  decision: z.enum(["APPROVED", "REJECTED"]),
  reviewRemarks: z.string().max(2000).default(""),
});

const testMessageSchema = z.object({
  toPhoneE164: z.string().min(7).max(25),
  taskCode: z
    .string()
    .regex(/^FS-\d{4}-\d{5}$/)
    .optional(),
  templateName: z.enum(["hello_world", "task_assignment"]).optional(),
  languageCode: z.string().min(2).max(20).optional(),
});

const sendTaskSchema = z.object({
  taskId: z.string().regex(SAFE_DOC_ID_REGEX),
  assignmentIds: z.array(z.string().regex(SAFE_DOC_ID_REGEX)).max(50).optional(),
});

const routingRecommendSchema = z.object({
  extraction: z.object({
    taskTitle: z.string().max(150).default(""),
    taskDescription: z.string().max(4000).default(""),
    department: z.string().max(80).default(""),
    requiredDesignation: z.string().max(80).default(""),
    requiredSkills: z.array(z.string().max(60)).max(20).default([]),
    employeeNameMentioned: z.string().max(100).default(""),
    priority: z.enum(["LOW", "MEDIUM", "HIGH", "CRITICAL"]).default("MEDIUM"),
    deadlineIso: z.string().nullable().default(null),
    deadlineDisplay: z.string().nullable().default(null),
    location: z.string().max(150).default(""),
    completionEvidenceRequired: z.boolean().default(false),
    missingInformation: z.array(z.string().max(120)).max(10).default([]),
    clarificationRequired: z.boolean().default(false),
    clarificationQuestion: z.string().max(400).default(""),
  }),
});

const confirmVoiceTaskSchema = z.object({
  title: z.string().min(1).max(150),
  description: z.string().max(4000).default(""),
  additionalInstructions: z.string().max(2000).default(""),
  department: z.string().min(1).max(80),
  unitId: z.string().max(128).default(""),
  unitName: z.string().max(120).default(""),
  requiredDesignation: z.string().max(80).default(""),
  requiredSkills: z.array(z.string().max(60)).max(20).default([]),
  location: z.string().max(150).default(""),
  completionEvidenceRequired: z.boolean().default(false),
  priority: z.enum(["LOW", "MEDIUM", "HIGH", "CRITICAL"]).default("MEDIUM"),
  scheduledStartIso: z.string().nullable().optional(),
  deadlineIso: z.string().min(4),
  estimatedDurationMinutes: z.number().int().min(0).max(525600).default(0),
  assignedEmployeeIds: z.array(z.string().regex(SAFE_DOC_ID_REGEX)).min(1).max(50),
  teamId: z.string().max(128).default(""),
  teamName: z.string().max(80).default(""),
  transcript: z.string().max(4000).default(""),
  autoSendWhatsapp: z.boolean().default(true),
});

export interface ApiRouterDeps {
  speechService?: SpeechToTextService;
  geminiService?: GeminiTaskService;
  audioProcessor?: TranscodeRunner;
}

export function createApiRouter(
  config: AppConfig,
  firebase: FirebaseServices,
  provider: WhatsAppProvider,
  service: FunscholarWhatsAppService,
  deps: ApiRouterDeps = {}
): Router {
  const router = Router();
  const requireAuth = createFirebaseAuthMiddleware(config, firebase);
  const requireTenant = requireTenantMembership();
  const audioProcessor = deps.audioProcessor || new FfmpegAudioProcessor();

  const upload = multer({
    storage: multer.memoryStorage(),
    limits: { fileSize: MAX_ADMIN_AUDIO_BYTES },
  });

  router.use(requireAuth);
  router.use(createEnterpriseRouter(firebase));

  /**
   * GET /api/diagnostics/firestore
   * Verified server-side Firestore database ID, project ID, connectivity, and user tenant context.
   */
  router.get("/diagnostics/firestore", async (req: Request, res: Response) => {
    const diag = await verifyFirestoreDiagnostics(firebase, config);
    const ctx = req.authContext!;
    res.json({
      ...diag,
      uid: ctx.uid,
      email: ctx.email,
      activeOrganizationId: ctx.organizationId,
      activeOrganizationName: ctx.organizationName,
      tenantRole: ctx.tenantRole,
      legacyRole: ctx.role,
      membershipVerified: Boolean(ctx.membership),
    });
  });

  /**
   * GET /api/organizations/me
   * Returns current user's memberships, organizations, and any pending invitations by verified email.
   */
  router.get("/organizations/me", async (req: Request, res: Response) => {
    try {
      const ctx = req.authContext!;
      const [memSnap, inviteSnap] = await Promise.all([
        firebase.db
          .collection("organizationMemberships")
          .where("userId", "==", ctx.uid)
          .get(),
        ctx.email
          ? firebase.db
              .collection("invitations")
              .where("email", "==", ctx.email.toLowerCase())
              .where("status", "==", "PENDING")
              .get()
          : Promise.resolve(null),
      ]);

      const memberships = memSnap.docs.map((d) => d.data() as OrganizationMembershipDoc);
      const orgIds = Array.from(new Set(memberships.map((m) => m.organizationId)));
      const orgSnaps = await Promise.all(
        orgIds.map((id) => firebase.db.collection("organizations").doc(id).get())
      );
      const organizations = orgSnaps
        .filter((s) => s.exists)
        .map((s) => s.data() as OrganizationDoc);
      const pendingInvitations = inviteSnap
        ? inviteSnap.docs.map((d) => d.data() as InvitationDoc)
        : [];

      res.json({
        uid: ctx.uid,
        email: ctx.email,
        activeOrganizationId: ctx.organizationId,
        tenantRole: ctx.tenantRole,
        memberships,
        organizations,
        pendingInvitations,
      });
    } catch (err) {
      res.status(500).json({
        error: err instanceof Error ? err.message : "Failed to load organizations.",
      });
    }
  });

  /**
   * POST /api/organizations
   * Self-service SaaS tenant creation: any authenticated user creates a brand new organization
   * and becomes its ORGANIZATION_OWNER (never touches other organizations).
   */
  router.post("/organizations", async (req: Request, res: Response) => {
    const parsed = createOrgSchema.safeParse(req.body || {});
    if (!parsed.success) {
      res.status(400).json({
        error: "Invalid organization payload.",
        details: parsed.error.issues,
      });
      return;
    }

    const ctx = req.authContext!;
    try {
      const result = await createTenantOrganization({
        db: firebase.db,
        creatorUid: ctx.uid,
        creatorEmail: ctx.email,
        creatorName: parsed.data.ownerName || ctx.profile.name || ctx.email,
        whatsappNumber: parsed.data.whatsappNumber || ctx.profile.whatsappNumber || "",
        organizationName: parsed.data.organizationName,
      });
      res.status(201).json({ ok: true, ...result });
    } catch (err) {
      res.status(500).json({
        error: err instanceof Error ? err.message : "Failed to create organization.",
      });
    }
  });

  /**
   * POST /api/organizations/bootstrap-funscholar
   * Strictly gated to verified bootstrapped admin email (`info@funscholar.com`) or Platform Super Admin.
   * Idempotently ensures `org_funscholar` exists and runs non-destructive legacy migration.
   */
  router.post(
    "/organizations/bootstrap-funscholar",
    async (req: Request, res: Response) => {
      const ctx = req.authContext!;
      const isBootstrapEmail =
        ctx.email.toLowerCase() === config.bootstrappedAdminEmail.toLowerCase();
      if (!isBootstrapEmail && !ctx.isPlatformSuperAdmin) {
        res.status(403).json({
          error:
            "Only the bootstrapped organization owner or platform super admin can bootstrap org_funscholar.",
        });
        return;
      }

      try {
        const result = await bootstrapFunscholarOrganization({
          firebase,
          config,
          actorUid: ctx.uid,
          actorEmail: ctx.email,
          actorName: ctx.profile.name,
        });
        res.json({ ok: true, ...result });
      } catch (err) {
        res.status(500).json({
          error: err instanceof Error ? err.message : "Bootstrap failed.",
        });
      }
    }
  );

  /**
   * POST /api/organizations/:orgId/switch
   * Switches activeOrganizationId on the user's central profile after verifying membership.
   */
  router.post("/organizations/:orgId/switch", async (req: Request, res: Response) => {
    const orgId = String(req.params.orgId);
    if (!isValidDocIdParam(orgId)) {
      res.status(400).json({ error: "Invalid organization ID." });
      return;
    }
    const ctx = req.authContext!;
    const memSnap = await firebase.db
      .collection("organizationMemberships")
      .doc(`${orgId}_${ctx.uid}`)
      .get();

    if (!memSnap.exists && !ctx.isPlatformSuperAdmin) {
      res.status(403).json({ error: "You are not a member of this organization." });
      return;
    }
    if (memSnap.exists && memSnap.data()?.active === false) {
      res.status(403).json({ error: "Your membership in this organization is inactive." });
      return;
    }

    await firebase.db.collection("users").doc(ctx.uid).set(
      {
        userId: ctx.uid,
        activeOrganizationId: orgId,
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );
    res.json({ ok: true, activeOrganizationId: orgId });
  });

  /**
   * POST /api/organizations/:orgId/migrate-legacy
   * Non-destructive migration of legacy root docs into organizations/org_funscholar.
   */
  router.post(
    "/organizations/:orgId/migrate-legacy",
    requireTenant,
    requireRole("ORGANIZATION_OWNER", "ORGANIZATION_ADMIN", "ADMIN"),
    async (req: Request, res: Response) => {
      const orgId = String(req.params.orgId);
      const ctx = req.authContext!;
      if (orgId !== DEFAULT_ORGANIZATION_ID || (ctx.organizationId !== orgId && !ctx.isPlatformSuperAdmin)) {
        res.status(403).json({ error: "Forbidden migration target." });
        return;
      }
      try {
        const result = await migrateLegacyRootToOrganization(firebase.db, orgId, ctx.uid);
        await writeAuditLog(firebase.db, {
          organizationId: orgId,
          actorId: ctx.uid,
          actorEmail: ctx.email,
          actorRole: ctx.tenantRole,
          action: "MIGRATE_LEGACY_ROOT",
          targetPath: `organizations/${orgId}`,
          summary: "Ran idempotent non-destructive legacy migration.",
          metadata: result.migratedCounts,
        });
        res.json({ ok: true, ...result });
      } catch (err) {
        res.status(500).json({
          error: err instanceof Error ? err.message : "Migration failed.",
        });
      }
    }
  );

  /**
   * POST /api/organizations/:orgId/invitations
   * Org Owner / Org Admin creates an invitation for an employee/manager.
   */
  router.post(
    "/organizations/:orgId/invitations",
    requireTenant,
    requireRole("ORGANIZATION_OWNER", "ORGANIZATION_ADMIN", "ADMIN"),
    async (req: Request, res: Response) => {
      const orgId = String(req.params.orgId);
      const ctx = req.authContext!;
      if (orgId !== ctx.organizationId && !ctx.isPlatformSuperAdmin) {
        res.status(403).json({ error: "Cross-organization invitation is forbidden." });
        return;
      }

      const parsed = inviteMemberSchema.safeParse(req.body || {});
      if (!parsed.success) {
        res.status(400).json({ error: "Invalid invitation payload.", details: parsed.error.issues });
        return;
      }

      if (
        parsed.data.role === "ORGANIZATION_OWNER" &&
        ctx.tenantRole !== "ORGANIZATION_OWNER" &&
        !ctx.isPlatformSuperAdmin
      ) {
        res.status(403).json({ error: "Only Organization Owner can invite another Owner." });
        return;
      }

      try {
        const orgSnap = await firebase.db.collection("organizations").doc(orgId).get();
        if (!orgSnap.exists) {
          res.status(404).json({ error: "Organization not found." });
          return;
        }
        const orgName = String(orgSnap.data()?.name || orgId);
        const out = await createOrganizationInvitation({
          db: firebase.db,
          organizationId: orgId,
          organizationName: orgName,
          actorUid: ctx.uid,
          actorEmail: ctx.email,
          actorName: ctx.profile.name || ctx.email,
          actorRole: ctx.tenantRole,
          inviteEmail: parsed.data.email,
          inviteName: parsed.data.name,
          whatsappNumber: parsed.data.whatsappNumber,
          role: parsed.data.role as TenantRole,
          department: parsed.data.department,
          primaryUnitId: parsed.data.primaryUnitId,
          primaryUnitName: parsed.data.primaryUnitName,
        });
        res.status(201).json({ ok: true, ...out });
      } catch (err) {
        res.status(500).json({
          error: err instanceof Error ? err.message : "Failed to create invitation.",
        });
      }
    }
  );

  /**
   * POST /api/invitations/:invitationId/accept
   * Atomically links the signed-in user to the invited organization when email matches.
   */
  router.post("/invitations/:invitationId/accept", async (req: Request, res: Response) => {
    const invitationId = String(req.params.invitationId);
    if (!isValidDocIdParam(invitationId)) {
      res.status(400).json({ error: "Invalid invitationId." });
      return;
    }
    const ctx = req.authContext!;
    const invRef = firebase.db.collection("invitations").doc(invitationId);

    try {
      const accepted = await firebase.db.runTransaction(async (tx) => {
        const invSnap = await tx.get(invRef);
        if (!invSnap.exists) {
          throw new Error("Invitation not found.");
        }
        const inv = invSnap.data() as InvitationDoc;
        if (inv.status !== "PENDING") {
          throw new Error(`Invitation is ${inv.status}.`);
        }
        if (inv.email.toLowerCase() !== ctx.email.toLowerCase()) {
          throw new Error("Invitation email does not match your signed-in account.");
        }

        const orgId = inv.organizationId;
        const memId = `${orgId}_${ctx.uid}`;
        const userRef = firebase.db.collection("users").doc(ctx.uid);
        const userSnap = await tx.get(userRef);
        const prevOrgs = Array.isArray(userSnap.data()?.organizationIds)
          ? (userSnap.data()!.organizationIds as string[])
          : [];

        tx.update(invRef, {
          status: "ACCEPTED",
          acceptedByUserId: ctx.uid,
          updatedAt: FieldValue.serverTimestamp(),
        });

        tx.set(firebase.db.collection("organizationMemberships").doc(memId), {
          membershipId: memId,
          organizationId: orgId,
          organizationName: inv.organizationName,
          userId: ctx.uid,
          email: ctx.email,
          displayName: inv.name || ctx.profile.name || ctx.email,
          role: inv.role,
          departmentId: inv.departmentId || "operations",
          department: inv.department || "Operations",
          primaryUnitId: inv.primaryUnitId || "",
          primaryUnitName: inv.primaryUnitName || "",
          authorizedUnitIds: inv.primaryUnitId ? [inv.primaryUnitId] : [],
          reportingManagerId: "",
          reportingManagerName: "",
          managerUids: [],
          active: true,
          invitedBy: inv.invitedBy,
          joinedAt: FieldValue.serverTimestamp(),
          createdAt: FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp(),
        });

        tx.set(orgSubCollection(firebase.db, orgId, "members").doc(ctx.uid), {
          userId: ctx.uid,
          organizationId: orgId,
          email: ctx.email,
          displayName: inv.name || ctx.profile.name || ctx.email,
          role: inv.role,
          departmentId: inv.departmentId || "operations",
          department: inv.department || "Operations",
          primaryUnitId: inv.primaryUnitId || "",
          primaryUnitName: inv.primaryUnitName || "",
          authorizedUnitIds: inv.primaryUnitId ? [inv.primaryUnitId] : [],
          reportingManagerId: "",
          reportingManagerName: "",
          managerUids: [],
          active: true,
          createdBy: inv.invitedBy,
          createdAt: FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp(),
        });

        tx.set(orgSubCollection(firebase.db, orgId, "employees").doc(ctx.uid), {
          employeeId: ctx.uid,
          organizationId: orgId,
          userId: ctx.uid,
          employeeCode: ctx.uid.slice(0, 12).toUpperCase(),
          fullName: inv.name || ctx.profile.name || ctx.email,
          email: ctx.email,
          mobileNumber: inv.whatsappNumber || ctx.profile.mobileNumber || "",
          whatsappNumber: inv.whatsappNumber || ctx.profile.whatsappNumber || "",
          departmentId: inv.departmentId || "operations",
          department: inv.department || "Operations",
          primaryUnitId: inv.primaryUnitId || "",
          primaryUnitName: inv.primaryUnitName || "",
          unitIds: inv.primaryUnitId ? [inv.primaryUnitId] : [],
          unitHierarchyIds: inv.primaryUnitId ? [inv.primaryUnitId] : [],
          designation: inv.role,
          skills: [],
          role: tenantRoleToLegacyRole(inv.role),
          reportingManagerId: "",
          reportingManagerName: "",
          managerUids: [],
          teamIds: [],
          active: true,
          availabilityStatus: "AVAILABLE",
          currentOpenTaskCount: 0,
          preferredLanguage: "en-IN",
          whatsappNotificationConsent: true,
          createdBy: inv.invitedBy,
          createdAt: FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp(),
        });

        tx.set(
          userRef,
          {
            userId: ctx.uid,
            name: (userSnap.data()?.name as string | undefined) || inv.name || ctx.email,
            email: ctx.email,
            mobileNumber:
              (userSnap.data()?.mobileNumber as string | undefined) || inv.whatsappNumber || "",
            whatsappNumber:
              (userSnap.data()?.whatsappNumber as string | undefined) || inv.whatsappNumber || "",
            accountStatus: "ACTIVE",
            activeOrganizationId: orgId,
            organizationIds: Array.from(new Set([...prevOrgs, orgId])).slice(0, 20),
            department: inv.department || "Operations",
            role: tenantRoleToLegacyRole(inv.role),
            tenantRole: inv.role,
            active: true,
            notificationsEnabled: true,
            createdBy: (userSnap.data()?.createdBy as string | undefined) || ctx.uid,
            createdAt: userSnap.data()?.createdAt || FieldValue.serverTimestamp(),
            updatedAt: FieldValue.serverTimestamp(),
          },
          { merge: true }
        );

        return inv;
      });

      await writeAuditLog(firebase.db, {
        organizationId: accepted.organizationId,
        actorId: ctx.uid,
        actorEmail: ctx.email,
        actorRole: accepted.role,
        action: "ACCEPT_INVITATION",
        targetPath: `invitations/${invitationId}`,
        summary: `${ctx.email} accepted invitation to ${accepted.organizationName} as ${accepted.role}.`,
      });

      res.json({ ok: true, organizationId: accepted.organizationId, role: accepted.role });
    } catch (err) {
      const msg = err instanceof Error ? err.message : "Failed to accept invitation.";
      const status = msg.includes("match") ? 403 : msg.includes("not found") ? 404 : 400;
      res.status(status).json({ error: msg });
    }
  });

  /**
   * GET /api/organizations/:orgId/audit-logs
   */
  router.get(
    "/organizations/:orgId/audit-logs",
    requireTenant,
    requireRole("ORGANIZATION_OWNER", "ORGANIZATION_ADMIN", "ADMIN"),
    async (req: Request, res: Response) => {
      const orgId = String(req.params.orgId);
      const ctx = req.authContext!;
      if (orgId !== ctx.organizationId && !ctx.isPlatformSuperAdmin) {
        res.status(403).json({ error: "Cross-organization audit log access is forbidden." });
        return;
      }
      const snap = await firebase.db
        .collection("auditLogs")
        .where("organizationId", "==", orgId)
        .limit(100)
        .get();
      res.json({ logs: snap.docs.map((d) => d.data()) });
    }
  );

  const handleHealthRequest = async (req: Request, res: Response) => {
    try {
      const ctx = req.authContext!;
      const orgId = ctx.organizationId || DEFAULT_ORGANIZATION_ID;
      const health = await service.getIntegrationHealthDashboard();

      const orgExists = (await firebase.db.collection("organizations").doc(orgId).get()).exists;
      const writes: Promise<unknown>[] = [];

      if (orgExists) {
        writes.push(
          orgSubCollection(firebase.db, orgId, "whatsappConnections")
            .doc("default")
            .set(
              {
                connectionId: "default",
                organizationId: orgId,
                mode: health.providerMode === "LIVE" ? "LIVE" : "MOCK_MODE",
                connectionStatus: health.whatsappConnectionStatus,
                webhookStatus: health.webhookStatus,
                webhookVerified: health.webhookVerified,
                lastHealthCheckAt: FieldValue.serverTimestamp(),
                healthCheckSummary: health.details.slice(0, 300),
                ...(health.businessPhoneDisplay
                  ? {
                      businessPhoneNumber:
                        normalizePhoneToE164(health.businessPhoneDisplay) || "",
                    }
                  : {}),
                updatedBy: ctx.uid,
                updatedAt: FieldValue.serverTimestamp(),
              },
              { merge: true }
            ),
          orgSubCollection(firebase.db, orgId, "settings")
            .doc("integration")
            .set(
              {
                settingType: "INTEGRATION_HEALTH",
                organizationId: orgId,
                firebaseStatus: health.firebaseStatus,
                whatsappMode: health.providerMode === "LIVE" ? "LIVE" : "MOCK_MODE",
                whatsappStatus: health.whatsappConnectionStatus,
                webhookStatus: health.webhookStatus,
                asrStatus: health.asrHealth?.status || "UNCONFIGURED",
                geminiStatus: health.geminiHealth?.status || "UNCONFIGURED",
                failedMessageCount: health.failedMessageCount,
                healthSummary: health.details.slice(0, 400),
                updatedBy: ctx.uid,
                updatedAt: FieldValue.serverTimestamp(),
              },
              { merge: true }
            )
        );
      }

      if (orgId === DEFAULT_ORGANIZATION_ID) {
        writes.push(
          firebase.db
            .collection("systemSettings")
            .doc("whatsappConfig")
            .set(
              {
                settingType: "WHATSAPP_CONFIG",
                mode: health.providerMode === "LIVE" ? "LIVE" : "MOCK_MODE",
                connectionStatus: health.whatsappConnectionStatus,
                lastHealthCheckAt: FieldValue.serverTimestamp(),
                healthCheckSummary: health.details.slice(0, 300),
                ...(health.businessPhoneDisplay
                  ? {
                      businessPhoneNumber:
                        normalizePhoneToE164(health.businessPhoneDisplay) || "",
                    }
                  : {}),
                updatedBy: ctx.uid,
                updatedAt: FieldValue.serverTimestamp(),
              },
              { merge: true }
            ),
          firebase.db
            .collection("integrationSettings")
            .doc("global")
            .set(
              {
                settingType: "INTEGRATION_HEALTH",
                firebaseStatus: health.firebaseStatus,
                whatsappMode: health.providerMode === "LIVE" ? "LIVE" : "MOCK_MODE",
                whatsappStatus: health.whatsappConnectionStatus,
                webhookStatus: health.webhookStatus,
                asrStatus: health.asrHealth?.status || "UNCONFIGURED",
                geminiStatus: health.geminiHealth?.status || "UNCONFIGURED",
                failedMessageCount: health.failedMessageCount,
                healthSummary: health.details.slice(0, 400),
                updatedBy: ctx.uid,
                updatedAt: FieldValue.serverTimestamp(),
              },
              { merge: true }
            )
        );
      }

      await Promise.all(writes);
      res.json({ ...health, organizationId: orgId });
    } catch (err) {
      res.status(500).json({
        error: err instanceof Error ? err.message : "Health check failed.",
      });
    }
  };

  router.get(
    "/integrations/whatsapp/health",
    requireTenant,
    requireRole("ADMIN", "MANAGER"),
    handleHealthRequest
  );
  router.get(
    "/integrations/health",
    requireTenant,
    requireRole("ADMIN", "MANAGER"),
    handleHealthRequest
  );

  router.post(
    "/integrations/whatsapp/test",
    requireTenant,
    requireRole("ADMIN"),
    async (req: Request, res: Response) => {
      const parsed = testMessageSchema.safeParse(req.body);
      if (!parsed.success) {
        res
          .status(400)
          .json({ error: "Invalid test message request.", details: parsed.error.issues });
        return;
      }

      const normalized = normalizePhoneToE164(parsed.data.toPhoneE164);
      if (!normalized) {
        res
          .status(400)
          .json({ error: "Phone number must be valid E.164 format (e.g. +919876543210)." });
        return;
      }

      try {
        const ctx = req.authContext!;
        const result = await service.sendTestMessage({
          organizationId: ctx.organizationId!,
          toPhoneE164: normalized,
          actorUid: ctx.uid,
          taskCode: parsed.data.taskCode,
          templateName: parsed.data.templateName || "hello_world",
          languageCode: parsed.data.languageCode,
        });
        res.json({
          ...result,
          messageId: result.externalMessageId,
        });
      } catch (err) {
        res.status(500).json({
          error: err instanceof Error ? err.message : "Test message failed.",
        });
      }
    }
  );

  router.post(
    "/whatsapp/test-send",
    requireTenant,
    requireRole("ADMIN"),
    async (req: Request, res: Response) => {
      const parsed = testMessageSchema.safeParse(req.body);
      if (!parsed.success) {
        res
          .status(400)
          .json({ error: "Invalid test message request.", details: parsed.error.issues });
        return;
      }

      const normalized = normalizePhoneToE164(parsed.data.toPhoneE164);
      if (!normalized) {
        res
          .status(400)
          .json({ error: "Phone number must be valid E.164 format (e.g. +919876543210)." });
        return;
      }

      if (provider.mode !== "LIVE") {
        res.status(503).json({
          ok: false,
          mode: provider.mode,
          deliveryStatus: "FAILED_CONFIG",
          messageId: "",
          externalMessageId: "",
          error:
            "WhatsApp Cloud API is not configured in LIVE mode. Set META_WHATSAPP_ACCESS_TOKEN, META_WHATSAPP_PHONE_NUMBER_ID, META_APP_SECRET, and META_WEBHOOK_VERIFY_TOKEN via Secret Manager.",
        });
        return;
      }

      try {
        const ctx = req.authContext!;
        const result = await service.sendTestMessage({
          organizationId: ctx.organizationId!,
          toPhoneE164: normalized,
          actorUid: ctx.uid,
          taskCode: parsed.data.taskCode,
          templateName: parsed.data.templateName || "hello_world",
          languageCode: parsed.data.languageCode || "en_US",
        });

        if (result.deliveryStatus !== "SENT" || !result.externalMessageId) {
          res.status(502).json({
            ok: false,
            mode: result.mode,
            deliveryStatus: result.deliveryStatus,
            messageId: result.externalMessageId,
            externalMessageId: result.externalMessageId,
            templateName: result.templateName,
            toPhoneE164: result.toPhoneE164,
            error:
              result.errorMessage ||
              "Meta Graph API failed to accept the WhatsApp test message.",
          });
          return;
        }

        res.status(200).json({
          ok: true,
          mode: result.mode,
          deliveryStatus: result.deliveryStatus,
          messageId: result.externalMessageId,
          externalMessageId: result.externalMessageId,
          templateName: result.templateName,
          toPhoneE164: result.toPhoneE164,
          errorMessage: "",
        });
      } catch (err) {
        res.status(500).json({
          ok: false,
          error: err instanceof Error ? err.message : "Test message failed.",
        });
      }
    }
  );

  router.post(
    "/whatsapp/send-task",
    requireTenant,
    requireRole("ADMIN", "MANAGER"),
    async (req: Request, res: Response) => {
      const parsed = sendTaskSchema.safeParse(req.body || {});
      if (!parsed.success) {
        res.status(400).json({
          error: "Invalid request payload. Expected taskId.",
          details: parsed.error.issues,
        });
        return;
      }

      if (provider.mode !== "LIVE") {
        res.status(503).json({
          ok: false,
          mode: provider.mode,
          error: "WhatsApp Cloud API is not configured in LIVE mode on Cloud Run.",
        });
        return;
      }

      const { taskId, assignmentIds } = parsed.data;
      const actor = req.authContext!;
      const orgId = actor.organizationId!;
      const { snap: taskSnap } = await getOrgScopedTask(firebase.db, orgId, taskId);
      if (!taskSnap.exists) {
        res.status(404).json({ error: "Task not found in your organization." });
        return;
      }
      const task = taskSnap.data() as TaskDoc;
      if (
        !isOrgAdminRole(actor.tenantRole) &&
        task.createdBy !== actor.uid &&
        !task.managerUids?.includes(actor.uid)
      ) {
        res.status(403).json({ error: "You do not manage this task." });
        return;
      }

      try {
        const results = await service.sendWhatsAppTaskAssignment({
          organizationId: orgId,
          taskId,
          actorUid: actor.uid,
          assignmentIds,
        });
        const messageIds = results
          .map((r) => r.externalMessageId)
          .filter((id) => Boolean(id));
        const allFailed =
          results.length > 0 &&
          results.every((r) => r.deliveryStatus.startsWith("FAILED"));

        if (allFailed) {
          res.status(502).json({
            ok: false,
            taskId,
            results,
            messageIds,
            error:
              results
                .map((r) => r.errorMessage)
                .filter(Boolean)
                .join("; ") || "Meta Graph API delivery failed.",
          });
          return;
        }

        res.status(200).json({
          ok: true,
          taskId,
          results,
          messageIds,
        });
      } catch (err) {
        res.status(500).json({
          ok: false,
          error: err instanceof Error ? err.message : "Failed to send task message.",
        });
      }
    }
  );

  router.post(
    "/voice-tasks/process",
    requireTenant,
    requireRole("ADMIN", "MANAGER"),
    upload.single("audio"),
    async (req: Request, res: Response) => {
      try {
        const actor = req.authContext!;
        const orgId = actor.organizationId!;
        const rawLang = String(
          req.body?.languageCode || actor.profile.preferredLanguage || "en-IN"
        ).trim() as SpeechLanguageCode;
        const languageCode: SpeechLanguageCode = SUPPORTED_SPEECH_LANGUAGES.has(rawLang)
          ? rawLang
          : "en-IN";

        const textOverride = String(req.body?.transcript || "").trim();
        let transcript = textOverride;
        let asrMode: "LIVE" | "MOCK" | "TEXT_INPUT" = "TEXT_INPUT";

        if (req.file && req.file.buffer && req.file.buffer.length > 0) {
          if (!deps.speechService) {
            res.status(503).json({
              error: "Speech-to-Text V2 service is not configured on this backend.",
              code: "ASR_NOT_CONFIGURED",
            });
            return;
          }
          const processed = await audioProcessor.toLinear16Wav(
            req.file.buffer,
            req.file.mimetype || "audio/mp4"
          );
          const asrOut = await deps.speechService.transcribeAudio({
            audioBytes: processed.wavBuffer,
            languageCode,
          });
          transcript = asrOut.transcript;
          asrMode = asrOut.mode;
        }

        if (!transcript) {
          res.status(400).json({
            error: "Either an audio recording or a non-empty transcript is required.",
          });
          return;
        }

        if (!deps.geminiService) {
          res.status(503).json({
            error: "Gemini server service is not configured on this backend.",
            code: "GEMINI_NOT_CONFIGURED",
          });
          return;
        }

        const [orgDeptSettingsSnap, orgDeptColSnap, directory] = await Promise.all([
          orgSubCollection(firebase.db, orgId, "settings").doc("departments").get(),
          orgSubCollection(firebase.db, orgId, "departments").where("active", "==", true).get(),
          loadNormalizedDirectory(firebase.db, orgId),
        ]);

        const deptNames = new Set<string>(
          (orgDeptSettingsSnap.data()?.departments as string[] | undefined) || []
        );
        for (const d of orgDeptColSnap.docs) {
          const name = String(d.data()?.name || "").trim();
          if (name) deptNames.add(name);
        }

        if (deptNames.size === 0 && orgId === DEFAULT_ORGANIZATION_ID) {
          const [legacySettings, legacyCol] = await Promise.all([
            firebase.db.collection("systemSettings").doc("departments").get(),
            firebase.db.collection("departments").where("active", "==", true).get(),
          ]);
          for (const n of (legacySettings.data()?.departments as string[] | undefined) || []) {
            deptNames.add(n);
          }
          for (const d of legacyCol.docs) {
            const name = String(d.data()?.name || "").trim();
            if (name) deptNames.add(name);
          }
        }

        const extraction: VoiceTaskExtraction =
          await deps.geminiService.extractVoiceTask({
            transcript,
            languageCode,
            departments: Array.from(deptNames),
          });

        const globalAutoAssign = Boolean(
          directory.integrationSettings?.autoAssignMode
        );
        const routing = evaluateRoutingCandidates({
          extraction,
          employees: directory.employees,
          rules: directory.rules,
          globalAutoAssignMode: globalAutoAssign,
        });

        const draftId = `draft_${crypto.randomUUID().replace(/-/g, "").slice(0, 12)}`;
        const orgExists = (await firebase.db.collection("organizations").doc(orgId).get()).exists;
        const draftRef = orgExists
          ? orgSubCollection(firebase.db, orgId, "voiceTaskDrafts").doc(draftId)
          : firebase.db.collection("voiceTaskDrafts").doc(draftId);

        await draftRef.set({
          draftId,
          organizationId: orgId,
          createdBy: actor.uid,
          languageCode,
          transcript: transcript.slice(0, 4000),
          asrMode,
          geminiMode: deps.geminiService.mode,
          extraction,
          routing,
          status: "DRAFT",
          createdAt: FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp(),
        });

        res.json({
          draftId,
          organizationId: orgId,
          languageCode,
          transcript,
          asrMode,
          geminiMode: deps.geminiService.mode,
          extraction,
          routing,
        });
      } catch (err) {
        const msg =
          err instanceof Error ? err.message : "Voice task processing failed.";
        const status =
          msg.includes("GEMINI_API_KEY") || msg.includes("Credentials") ? 503 : 500;
        res.status(status).json({ error: msg });
      }
    }
  );

  router.post(
    "/routing/recommend",
    requireTenant,
    requireRole("ADMIN", "MANAGER"),
    async (req: Request, res: Response) => {
      const parsed = routingRecommendSchema.safeParse(req.body);
      if (!parsed.success) {
        res
          .status(400)
          .json({ error: "Invalid extraction payload.", details: parsed.error.issues });
        return;
      }
      try {
        const orgId = req.authContext!.organizationId!;
        const directory = await loadNormalizedDirectory(firebase.db, orgId);
        const recommendation = evaluateRoutingCandidates({
          extraction: parsed.data.extraction,
          employees: directory.employees,
          rules: directory.rules,
          globalAutoAssignMode: Boolean(directory.integrationSettings?.autoAssignMode),
        });
        res.json(recommendation);
      } catch (err) {
        res.status(500).json({
          error:
            err instanceof Error ? err.message : "Failed to compute routing candidates.",
        });
      }
    }
  );

  router.post(
    "/voice-tasks/:draftId/confirm",
    requireTenant,
    requireRole("ADMIN", "MANAGER"),
    async (req: Request, res: Response) => {
      const draftId = String(req.params.draftId);
      if (!isValidDocIdParam(draftId)) {
        res.status(400).json({ error: "Invalid draftId." });
        return;
      }

      const parsed = confirmVoiceTaskSchema.safeParse(req.body);
      if (!parsed.success) {
        res
          .status(400)
          .json({ error: "Invalid task confirmation payload.", details: parsed.error.issues });
        return;
      }

      const data = parsed.data;
      const deadlineMs = Date.parse(data.deadlineIso);
      if (Number.isNaN(deadlineMs)) {
        res.status(400).json({ error: "Invalid deadlineIso date format." });
        return;
      }

      const actor = req.authContext!;
      const orgId = actor.organizationId!;
      const orgExists = (await firebase.db.collection("organizations").doc(orgId).get()).exists;

      let draftRef = orgSubCollection(firebase.db, orgId, "voiceTaskDrafts").doc(draftId);
      let draftSnap = await draftRef.get();
      if (!draftSnap.exists && orgId === DEFAULT_ORGANIZATION_ID) {
        const legacyRef = firebase.db.collection("voiceTaskDrafts").doc(draftId);
        const legacySnap = await legacyRef.get();
        if (legacySnap.exists) {
          draftRef = legacyRef;
          draftSnap = legacySnap;
        }
      }

      if (!draftSnap.exists) {
        res.status(404).json({ error: "Voice task draft not found in this organization." });
        return;
      }
      const draftData = draftSnap.data()!;
      if (!isOrgAdminRole(actor.tenantRole) && draftData.createdBy !== actor.uid) {
        res.status(403).json({ error: "You do not own this voice task draft." });
        return;
      }
      if (draftData.status === "CONFIRMED" && draftData.confirmedTaskId) {
        res.json({
          ok: true,
          taskId: draftData.confirmedTaskId,
          taskCode: draftData.confirmedTaskId,
          alreadyConfirmed: true,
          whatsappDispatchResults: [],
        });
        return;
      }

      const uniqueEmployeeIds = Array.from(new Set(data.assignedEmployeeIds));
      const assignees: Array<{ uid: string; doc: UserDoc }> = [];

      for (const uid of uniqueEmployeeIds) {
        const [orgEmpSnap, memSnap, userSnap] = await Promise.all([
          orgSubCollection(firebase.db, orgId, "employees").doc(uid).get(),
          firebase.db.collection("organizationMemberships").doc(`${orgId}_${uid}`).get(),
          firebase.db.collection("users").doc(uid).get(),
        ]);

        let assigneeDoc: UserDoc | null = null;
        if (orgEmpSnap.exists) {
          const empData = orgEmpSnap.data()!;
          assigneeDoc = {
            ...(userSnap.exists ? (userSnap.data() as UserDoc) : ({} as UserDoc)),
            userId: uid,
            name: String(empData.fullName || userSnap.data()?.name || ""),
            email: String(empData.email || userSnap.data()?.email || ""),
            mobileNumber: String(empData.mobileNumber || ""),
            whatsappNumber: String(empData.whatsappNumber || ""),
            department: String(empData.department || ""),
            reportingManagerId: String(empData.reportingManagerId || ""),
            reportingManagerName: String(empData.reportingManagerName || ""),
            managerUids: Array.isArray(empData.managerUids) ? empData.managerUids : [],
            teamIds: Array.isArray(empData.teamIds) ? empData.teamIds : [],
            active: empData.active !== false,
            notificationsEnabled: userSnap.data()?.notificationsEnabled !== false,
            role: (empData.role || "EMPLOYEE") as UserDoc["role"],
            createdBy: String(empData.createdBy || actor.uid),
          };
        } else if (orgId === DEFAULT_ORGANIZATION_ID && userSnap.exists) {
          assigneeDoc = userSnap.data() as UserDoc;
        } else if (memSnap.exists && userSnap.exists) {
          assigneeDoc = userSnap.data() as UserDoc;
        }

        if (!assigneeDoc) {
          res.status(400).json({ error: `Assignee ${uid} is not in this organization.` });
          return;
        }
        if (!assigneeDoc.active) {
          res.status(400).json({ error: `Assignee ${assigneeDoc.name} (${uid}) is inactive.` });
          return;
        }
        if (
          actor.role === "MANAGER" &&
          assigneeDoc.reportingManagerId !== actor.uid &&
          !assigneeDoc.managerUids?.includes(actor.uid) &&
          assigneeDoc.userId !== actor.uid
        ) {
          res.status(403).json({
            error: `Manager can only assign team members (${assigneeDoc.name} is outside your team).`,
          });
          return;
        }
        assignees.push({ uid, doc: assigneeDoc });
      }

      try {
        const year = new Date().getUTCFullYear();
        const counterRef = orgExists
          ? orgSubCollection(firebase.db, orgId, "settings").doc("taskCounter")
          : firebase.db.collection("systemSettings").doc("taskCounter");

        const taskCode = await firebase.db.runTransaction(async (tx) => {
          const counterSnap = await tx.get(counterRef);
          const curYear = (counterSnap.data()?.year as number | undefined) || year;
          const prevSeq = curYear === year ? (counterSnap.data()?.lastSequence as number | undefined) || 0 : 0;
          const nextSeq = prevSeq + 1;
          tx.set(
            counterRef,
            {
              settingType: "TASK_COUNTER",
              organizationId: orgId,
              year,
              lastSequence: nextSeq,
              updatedBy: actor.uid,
              updatedAt: FieldValue.serverTimestamp(),
            },
            { merge: true }
          );
          return `FS-${year}-${String(nextSeq).padStart(5, "0")}`;
        });

        const managerUids = new Set<string>([actor.uid]);
        const viewerUids = new Set<string>([actor.uid]);
        for (const a of assignees) {
          viewerUids.add(a.uid);
          if (a.doc.reportingManagerId) {
            managerUids.add(a.doc.reportingManagerId);
            viewerUids.add(a.doc.reportingManagerId);
          }
          for (const m of a.doc.managerUids || []) {
            managerUids.add(m);
            viewerUids.add(m);
          }
        }

        const deadlineTs = Timestamp.fromMillis(deadlineMs);
        const scheduledMs = data.scheduledStartIso ? Date.parse(data.scheduledStartIso) : NaN;
        const scheduledTs = !Number.isNaN(scheduledMs) ? Timestamp.fromMillis(scheduledMs) : null;
        let resolvedUnitPath = "";
        let resolvedUnitHierarchyIds: string[] = data.unitId ? [data.unitId] : [];
        if (data.unitId) {
          const uSnap = await orgSubCollection(firebase.db, orgId, "orgUnits").doc(data.unitId).get();
          if (uSnap.exists) {
            resolvedUnitPath = String(uSnap.data()?.unitPath || "");
            if (Array.isArray(uSnap.data()?.unitHierarchyIds)) {
              resolvedUnitHierarchyIds = uSnap.data()!.unitHierarchyIds as string[];
            }
          }
        }
        const batch = firebase.db.batch();
        const taskRef = orgExists
          ? orgSubCollection(firebase.db, orgId, "tasks").doc(taskCode)
          : firebase.db.collection("tasks").doc(taskCode);

        batch.set(taskRef, {
          organizationId: orgId,
          taskCode,
          title: data.title.trim().slice(0, 150),
          description: data.description.trim().slice(0, 4000),
          additionalInstructions: data.additionalInstructions.trim().slice(0, 2000),
          requiredDesignation: data.requiredDesignation.trim().slice(0, 80),
          requiredSkills: data.requiredSkills.slice(0, 20),
          location: data.location.trim().slice(0, 150),
          unitId: data.unitId || "",
          unitName: data.unitName || "",
          unitPath: resolvedUnitPath,
          unitHierarchyIds: resolvedUnitHierarchyIds,
          scheduledStartAt: scheduledTs,
          estimatedDurationMinutes: data.estimatedDurationMinutes || 0,
          completionEvidenceRequired: data.completionEvidenceRequired,
          createdViaVoice: true,
          voiceDraftId: draftId,
          transcript: (data.transcript || String(draftData.transcript || "")).slice(0, 4000),
          createdBy: actor.uid,
          createdByName: actor.profile.name || actor.email,
          assignedEmployeeIds: assignees.map((a) => a.uid),
          assignedEmployeeNames: assignees.map((a) => a.doc.name),
          teamId: data.teamId,
          teamName: data.teamName,
          department: data.department.trim().slice(0, 80),
          priority: data.priority,
          status: "ASSIGNED",
          deadlineAt: deadlineTs,
          completedAt: null,
          completionRemarks: "",
          attachmentLinks: [],
          evidenceLinks: [],
          managerUids: Array.from(managerUids).slice(0, 20),
          viewerUids: Array.from(viewerUids).slice(0, 80),
          createdAt: FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp(),
        });

        for (const a of assignees) {
          const assignId = `${taskCode}_${a.uid}`;
          const assignRef = orgExists
            ? orgSubCollection(firebase.db, orgId, "taskAssignments").doc(assignId)
            : firebase.db.collection("taskAssignments").doc(assignId);
          const empViewers = Array.from(
            new Set([actor.uid, a.uid, ...(a.doc.managerUids || [])])
          ).slice(0, 80);

          batch.set(assignRef, {
            organizationId: orgId,
            taskId: taskCode,
            taskCode,
            taskTitle: data.title.trim().slice(0, 150),
            department: data.department.trim().slice(0, 80),
            priority: data.priority,
            unitId: data.unitId || "",
            unitName: data.unitName || "",
            unitHierarchyIds: resolvedUnitHierarchyIds,
            scheduledStartAt: scheduledTs,
            estimatedDurationMinutes: data.estimatedDurationMinutes || 0,
            employeeId: a.uid,
            employeeName: a.doc.name,
            employeeWhatsapp: a.doc.whatsappNumber || "",
            managerId: a.doc.reportingManagerId || actor.uid,
            createdBy: actor.uid,
            status: "ASSIGNED",
            employeeRemarks: "",
            reviewRemarks: "",
            evidenceLinks: [],
            viewerUids: empViewers,
            deadlineAt: deadlineTs,
            acceptedAt: null,
            submittedAt: null,
            completedAt: null,
            lastReminderAt: null,
            reminderTypeLastSent: null,
            reminderCount: 0,
            createdAt: FieldValue.serverTimestamp(),
            updatedAt: FieldValue.serverTimestamp(),
          });
        }

        const evtId = `evt_${crypto.randomUUID().replace(/-/g, "").slice(0, 12)}`;
        const eventRef = orgExists
          ? orgSubCollection(firebase.db, orgId, "taskEvents").doc(evtId)
          : firebase.db.collection("taskEvents").doc(evtId);
        batch.set(eventRef, {
          organizationId: orgId,
          taskId: taskCode,
          taskCode,
          assignmentId: "",
          actorId: actor.uid,
          actorName: actor.profile.name || actor.email,
          actorRole: actor.role,
          eventType: "TASK_CREATED_VOICE",
          message: `Created via Voice/AI & assigned to ${assignees.map((a) => a.doc.name).join(", ")}.`,
          viewerUids: Array.from(viewerUids).slice(0, 80),
          createdAt: FieldValue.serverTimestamp(),
        });

        batch.update(draftRef, {
          status: "CONFIRMED",
          confirmedTaskId: taskCode,
          updatedAt: FieldValue.serverTimestamp(),
        });

        await batch.commit();

        const whatsappDispatchResults = data.autoSendWhatsapp
          ? await service.sendWhatsAppTaskAssignment({
              organizationId: orgId,
              taskId: taskCode,
              actorUid: actor.uid,
            })
          : [];

        res.json({
          ok: true,
          organizationId: orgId,
          taskId: taskCode,
          taskCode,
          whatsappDispatchResults,
        });
      } catch (err) {
        res.status(500).json({
          error:
            err instanceof Error ? err.message : "Failed to confirm and assign voice task.",
        });
      }
    }
  );

  router.post(
    "/voice-tasks/:draftId/cancel",
    requireTenant,
    requireRole("ADMIN", "MANAGER"),
    async (req: Request, res: Response) => {
      const draftId = String(req.params.draftId);
      if (!isValidDocIdParam(draftId)) {
        res.status(400).json({ error: "Invalid draftId." });
        return;
      }
      const actor = req.authContext!;
      const orgId = actor.organizationId!;
      let draftRef = orgSubCollection(firebase.db, orgId, "voiceTaskDrafts").doc(draftId);
      let snap = await draftRef.get();
      if (!snap.exists && orgId === DEFAULT_ORGANIZATION_ID) {
        const legacyRef = firebase.db.collection("voiceTaskDrafts").doc(draftId);
        const legacySnap = await legacyRef.get();
        if (legacySnap.exists) {
          draftRef = legacyRef;
          snap = legacySnap;
        }
      }
      if (!snap.exists) {
        res.status(404).json({ error: "Draft not found." });
        return;
      }
      if (!isOrgAdminRole(actor.tenantRole) && snap.data()?.createdBy !== actor.uid) {
        res.status(403).json({ error: "Forbidden." });
        return;
      }
      await draftRef.update({
        status: "CANCELLED",
        updatedAt: FieldValue.serverTimestamp(),
      });
      res.json({ ok: true, draftId, status: "CANCELLED" });
    }
  );

  router.post(
    "/tasks/:taskId/notify",
    requireTenant,
    requireRole("ADMIN", "MANAGER"),
    async (req: Request, res: Response) => {
      const parsed = notifySchema.safeParse(req.body || {});
      if (!parsed.success) {
        res.status(400).json({ error: "Invalid request payload." });
        return;
      }

      const taskId = String(req.params.taskId);
      if (!isValidDocIdParam(taskId)) {
        res.status(400).json({ error: "Invalid taskId parameter." });
        return;
      }
      const actor = req.authContext!;
      const orgId = actor.organizationId!;
      const { snap: taskSnap } = await getOrgScopedTask(firebase.db, orgId, taskId);
      if (!taskSnap.exists) {
        res.status(404).json({ error: "Task not found." });
        return;
      }
      const task = taskSnap.data() as TaskDoc;
      if (
        !isOrgAdminRole(actor.tenantRole) &&
        task.createdBy !== actor.uid &&
        !task.managerUids?.includes(actor.uid)
      ) {
        res.status(403).json({ error: "You do not manage this task." });
        return;
      }

      try {
        const results = await service.sendWhatsAppTaskAssignment({
          organizationId: orgId,
          taskId,
          actorUid: actor.uid,
          assignmentIds: parsed.data.assignmentIds,
        });
        res.json({ ok: true, taskId, results });
      } catch (err) {
        res.status(500).json({
          error: err instanceof Error ? err.message : "Failed to notify assignees.",
        });
      }
    }
  );

  router.post(
    "/tasks/:taskId/assignments/:assignmentId/remind",
    requireTenant,
    requireRole("ADMIN", "MANAGER"),
    async (req: Request, res: Response) => {
      const taskId = String(req.params.taskId);
      const assignmentId = String(req.params.assignmentId);
      if (!isValidDocIdParam(taskId) || !isValidDocIdParam(assignmentId)) {
        res.status(400).json({ error: "Invalid taskId or assignmentId parameter." });
        return;
      }
      const actor = req.authContext!;
      const orgId = actor.organizationId!;

      const { snap: assignSnap } = await getOrgScopedAssignment(
        firebase.db,
        orgId,
        assignmentId
      );
      if (!assignSnap.exists) {
        res.status(404).json({ error: "Assignment not found." });
        return;
      }
      const assignment = assignSnap.data() as TaskAssignmentDoc;
      if (assignment.taskId !== taskId) {
        res.status(400).json({ error: "Assignment does not match taskId." });
        return;
      }
      const managesAssignment =
        assignment.managerId === actor.uid ||
        assignment.createdBy === actor.uid ||
        (assignment.viewerUids?.includes(actor.uid) && assignment.employeeId !== actor.uid);
      if (!isOrgAdminRole(actor.tenantRole) && !managesAssignment) {
        res.status(403).json({ error: "You do not manage this assignment." });
        return;
      }

      try {
        const isOverdue = assignment.deadlineAt.toMillis() < Date.now();
        const out = await service.sendWhatsAppReminder({
          organizationId: orgId,
          assignmentId,
          actorUid: actor.uid,
          reminderType: isOverdue ? "OVERDUE" : "MANUAL",
          force: true,
        });
        res.json({ ok: out.sent, ...out });
      } catch (err) {
        res.status(500).json({
          error: err instanceof Error ? err.message : "Failed to send reminder.",
        });
      }
    }
  );

  router.post(
    "/tasks/:taskId/assignments/:assignmentId/review",
    requireTenant,
    requireRole("ADMIN", "MANAGER"),
    async (req: Request, res: Response) => {
      const parsed = reviewSchema.safeParse(req.body);
      if (!parsed.success) {
        res.status(400).json({ error: "Invalid review payload." });
        return;
      }

      const taskId = String(req.params.taskId);
      const assignmentId = String(req.params.assignmentId);
      if (!isValidDocIdParam(taskId) || !isValidDocIdParam(assignmentId)) {
        res.status(400).json({ error: "Invalid taskId or assignmentId parameter." });
        return;
      }
      const actor = req.authContext!;
      const orgId = actor.organizationId!;

      const { snap: assignSnap } = await getOrgScopedAssignment(
        firebase.db,
        orgId,
        assignmentId
      );
      if (!assignSnap.exists) {
        res.status(404).json({ error: "Assignment not found." });
        return;
      }
      const assignment = assignSnap.data() as TaskAssignmentDoc;
      if (assignment.taskId !== taskId) {
        res.status(400).json({ error: "Assignment does not match taskId." });
        return;
      }
      const canManageAssignment =
        assignment.employeeId !== actor.uid &&
        (assignment.managerId === actor.uid ||
          assignment.createdBy === actor.uid ||
          assignment.viewerUids?.includes(actor.uid));
      if (!isOrgAdminRole(actor.tenantRole) && !canManageAssignment) {
        res.status(403).json({
          error:
            assignment.employeeId === actor.uid
              ? "Managers cannot self-approve or self-review their own assignment."
              : "You do not manage this assignment.",
        });
        return;
      }

      try {
        const dispatch = await service.reviewAssignment({
          organizationId: orgId,
          taskId,
          assignmentId,
          actorUid: actor.uid,
          actorProfile: actor.profile,
          decision: parsed.data.decision,
          reviewRemarks: parsed.data.reviewRemarks,
        });
        res.json({ ok: true, decision: parsed.data.decision, dispatch });
      } catch (err) {
        res.status(500).json({
          error: err instanceof Error ? err.message : "Failed to review assignment.",
        });
      }
    }
  );

  // Multer error handler (e.g. file too large)
  router.use(
    (err: unknown, _req: Request, res: Response, next: express.NextFunction) => {
      if (err instanceof multer.MulterError) {
        res.status(400).json({ error: err.message });
        return;
      }
      next(err);
    }
  );

  return router;
}
