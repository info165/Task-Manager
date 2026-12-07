import crypto from "node:crypto";
import { Request, Response, Router } from "express";
import { FieldValue, Timestamp } from "firebase-admin/firestore";
import { z } from "zod";
import { FirebaseServices } from "../firebase";
import { requireRole, requireTenantMembership } from "../middleware/auth";
import {
  BulkEmployeeInputRow,
  HIERARCHY_TEMPLATES,
  applyHierarchyTemplateToOrg,
  bulkImportOrganizationEmployees,
  canActorManageEmployee,
  canActorViewTask,
  computeUnitAncestry,
  getAuthorizedUnitIdsForActor,
  hasInheritedUnitAccess,
  slugifySafeId,
} from "../tenant/hierarchyService";
import {
  createOrganizationInvitation,
  createTenantOrganization,
  writeAuditLog,
} from "../tenant/organizationService";
import { orgSubCollection } from "../tenant/tenantCollections";
import {
  OrgUnitDoc,
  OrganizationDoc,
  SubscriptionDoc,
  TaskDoc,
  TenantRole,
  WhatsAppConnectionDoc,
  isOrgAdminRole,
} from "../types";

const SAFE_ID_REGEX = /^[a-zA-Z0-9_-]{1,128}$/;

const createOrgUnitSchema = z.object({
  unitId: z.string().regex(SAFE_ID_REGEX).optional(),
  parentUnitId: z.string().max(128).default(""),
  unitType: z.enum([
    "HEADQUARTERS",
    "ZONE",
    "REGION",
    "DIVISION",
    "BRANCH",
    "DEPARTMENT",
    "STATION",
    "PLANT",
    "CAMPUS",
    "WORKSHOP",
    "DEPOT",
    "OPERATIONAL_UNIT",
    "TEAM",
    "SECTION",
    "CUSTOM",
  ]),
  unitName: z.string().min(1).max(120),
  unitCode: z.string().max(40).default(""),
  headUserId: z.string().max(128).default(""),
  hierarchyOrder: z.number().int().min(0).max(10000).default(0),
});

const updateOrgUnitSchema = z.object({
  unitName: z.string().min(1).max(120).optional(),
  unitCode: z.string().max(40).optional(),
  unitType: createOrgUnitSchema.shape.unitType.optional(),
  headUserId: z.string().max(128).optional(),
  hierarchyOrder: z.number().int().min(0).max(10000).optional(),
  active: z.boolean().optional(),
});

const hierarchyLevelsSchema = z.object({
  levels: z
    .array(
      z.object({
        levelId: z.string().min(1).max(80),
        unitType: createOrgUnitSchema.shape.unitType,
        label: z.string().min(1).max(80),
        order: z.number().int().min(0).max(100),
        active: z.boolean(),
      })
    )
    .max(20),
});

const applyTemplateSchema = z.object({
  templateId: z.string().min(1).max(80),
});

const onboardingUpdateSchema = z.object({
  orgType: z
    .enum([
      "CORPORATE",
      "RAILWAY_GOVERNMENT",
      "MANUFACTURING",
      "EDUCATION",
      "SERVICES",
      "CUSTOM",
    ])
    .optional(),
  logoUrl: z.string().max(500).optional(),
  name: z.string().min(2).max(100).optional(),
  onboardingProgress: z.object({
    currentStep: z.number().int().min(1).max(9),
    completedSteps: z.array(z.number().int().min(1).max(9)).max(9),
    skippedSteps: z.array(z.number().int().min(1).max(9)).max(9),
    isCompleted: z.boolean(),
  }),
});

const bulkImportSchema = z.object({
  csvText: z.string().max(500000).optional(),
  rows: z
    .array(
      z.object({
        name: z.string(),
        designation: z.string().default(""),
        department: z.string().default(""),
        whatsappNumber: z.string().default(""),
        unit: z.string().optional(),
        division: z.string().optional(),
        employeeCode: z.string().optional(),
        reportingManager: z.string().optional(),
        email: z.string().optional(),
        requestedRole: z.string().optional(),
      })
    )
    .max(500)
    .optional(),
  autoCreateMissingUnitsAndDepartments: z.boolean().default(true),
});

const platformCreateOrgSchema = z.object({
  organizationName: z.string().min(2).max(100),
  orgType: onboardingUpdateSchema.shape.orgType.default("CORPORATE"),
  hierarchyTemplate: z.string().max(80).default("CORPORATE_MULTI_BRANCH"),
  logoUrl: z.string().max(500).default(""),
  initialAdminEmail: z.string().email().max(150),
  initialAdminName: z.string().min(1).max(100),
  planTier: z.enum(["FREE", "PRO", "ENTERPRISE"]).default("ENTERPRISE"),
  maxEmployees: z.number().int().min(1).max(100000).default(500),
  whatsappEnabled: z.boolean().default(true),
  voiceAiEnabled: z.boolean().default(true),
});

const platformPatchOrgSchema = z.object({
  name: z.string().min(2).max(100).optional(),
  logoUrl: z.string().max(500).optional(),
  planTier: z.enum(["FREE", "PRO", "ENTERPRISE"]).optional(),
  status: z.enum(["ACTIVE", "SUSPENDED"]).optional(),
  maxEmployees: z.number().int().min(1).max(100000).optional(),
  whatsappEnabled: z.boolean().optional(),
  voiceAiEnabled: z.boolean().optional(),
});

const manualTaskCreateSchema = z.object({
  title: z.string().min(1).max(150),
  description: z.string().max(4000).default(""),
  additionalInstructions: z.string().max(2000).default(""),
  unitId: z.string().max(128).default(""),
  department: z.string().min(1).max(80),
  assignedEmployeeIds: z.array(z.string().regex(SAFE_ID_REGEX)).max(50).default([]),
  teamId: z.string().max(128).default(""),
  priority: z.enum(["LOW", "MEDIUM", "HIGH", "CRITICAL"]).default("MEDIUM"),
  scheduledStartIso: z.string().nullable().optional(),
  deadlineIso: z.string().min(4),
  estimatedDurationMinutes: z.number().int().min(0).max(525600).default(0),
  attachmentLinks: z.array(z.string().max(500)).max(20).default([]),
  completionEvidenceRequired: z.boolean().default(false),
});

export function parseCsvTextToEmployeeRows(csvText: string): BulkEmployeeInputRow[] {
  const lines = csvText
    .split(/\r?\n/)
    .map((l) => l.trim())
    .filter((l) => l.length > 0);
  if (lines.length < 2) return [];

  const splitCsvLine = (line: string): string[] => {
    const out: string[] = [];
    let current = "";
    let inQuotes = false;
    for (let i = 0; i < line.length; i++) {
      const ch = line[i];
      if (ch === '"') {
        if (inQuotes && line[i + 1] === '"') {
          current += '"';
          i++;
        } else {
          inQuotes = !inQuotes;
        }
      } else if (ch === "," && !inQuotes) {
        out.push(current.trim());
        current = "";
      } else {
        current += ch;
      }
    }
    out.push(current.trim());
    return out;
  };

  const headers = splitCsvLine(lines[0]).map((h) => h.toLowerCase().replace(/[^a-z0-9]/g, ""));
  const findIdx = (candidates: string[]) =>
    headers.findIndex((h) => candidates.some((c) => h === c || h.includes(c)));

  const idxName = findIdx(["name", "fullname", "employeename"]);
  const idxDesig = findIdx(["designation", "title", "position"]);
  const idxDept = findIdx(["department", "dept"]);
  const idxWa = findIdx(["whatsappnumber", "whatsapp", "phone", "mobile"]);
  const idxUnit = findIdx(["unit", "station", "branch", "workshop"]);
  const idxDiv = findIdx(["division", "region", "zone"]);
  const idxCode = findIdx(["employeecode", "code", "empcode"]);
  const idxMgr = findIdx(["reportingmanager", "manager"]);
  const idxEmail = findIdx(["email", "mail"]);
  const idxRole = findIdx(["role", "tenantrole"]);

  const rows: BulkEmployeeInputRow[] = [];
  for (let r = 1; r < lines.length; r++) {
    const cols = splitCsvLine(lines[r]);
    if (cols.every((c) => !c)) continue;
    rows.push({
      name: idxName >= 0 ? cols[idxName] || "" : cols[0] || "",
      designation: idxDesig >= 0 ? cols[idxDesig] || "" : cols[1] || "",
      department: idxDept >= 0 ? cols[idxDept] || "" : cols[2] || "",
      whatsappNumber: idxWa >= 0 ? cols[idxWa] || "" : cols[3] || "",
      unit: idxUnit >= 0 ? cols[idxUnit] || "" : undefined,
      division: idxDiv >= 0 ? cols[idxDiv] || "" : undefined,
      employeeCode: idxCode >= 0 ? cols[idxCode] || "" : undefined,
      reportingManager: idxMgr >= 0 ? cols[idxMgr] || "" : undefined,
      email: idxEmail >= 0 ? cols[idxEmail] || "" : undefined,
      requestedRole: idxRole >= 0 ? cols[idxRole] || "" : undefined,
    });
  }
  return rows;
}

export function createEnterpriseRouter(firebase: FirebaseServices): Router {
  const router = Router();
  const requireTenant = requireTenantMembership();

  router.get("/hierarchy/templates", (_req: Request, res: Response) => {
    res.json({
      templates: Object.values(HIERARCHY_TEMPLATES).map((t) => ({
        templateId: t.templateId,
        name: t.name,
        orgType: t.orgType,
        description: t.description,
        levels: t.levels,
        departments: t.departments,
        unitCount: t.units.length,
      })),
    });
  });

  router.get(
    "/organizations/:orgId/org-units",
    requireTenant,
    async (req: Request, res: Response) => {
      const orgId = String(req.params.orgId);
      const ctx = req.authContext!;
      if (orgId !== ctx.organizationId && !ctx.isPlatformSuperAdmin) {
        res.status(403).json({ error: "Cross-organization orgUnit read denied." });
        return;
      }
      const snap = await orgSubCollection(firebase.db, orgId, "orgUnits").get();
      const units = snap.docs
        .map((d) => d.data() as OrgUnitDoc)
        .sort((a, b) =>
          a.hierarchyDepth !== b.hierarchyDepth
            ? a.hierarchyDepth - b.hierarchyDepth
            : a.hierarchyOrder - b.hierarchyOrder
        );
      res.json({ units });
    }
  );

  router.post(
    "/organizations/:orgId/org-units",
    requireTenant,
    requireRole("ADMIN", "ZONE_ADMIN", "DIVISION_ADMIN", "UNIT_IN_CHARGE"),
    async (req: Request, res: Response) => {
      const orgId = String(req.params.orgId);
      const ctx = req.authContext!;
      if (orgId !== ctx.organizationId && !ctx.isPlatformSuperAdmin) {
        res.status(403).json({ error: "Cross-organization write denied." });
        return;
      }
      const parsed = createOrgUnitSchema.safeParse(req.body || {});
      if (!parsed.success) {
        res.status(400).json({ error: "Invalid org unit payload.", details: parsed.error.issues });
        return;
      }

      const data = parsed.data;
      const unitsCol = orgSubCollection(firebase.db, orgId, "orgUnits");
      const allSnap = await unitsCol.get();
      const unitMap = new Map<string, OrgUnitDoc>();
      for (const d of allSnap.docs) unitMap.set(d.id, d.data() as OrgUnitDoc);

      if (!isOrgAdminRole(ctx.tenantRole)) {
        if (!data.parentUnitId) {
          res.status(403).json({ error: "Only organization admins can create top-level units." });
          return;
        }
        const parent = unitMap.get(data.parentUnitId);
        if (
          !parent ||
          !hasInheritedUnitAccess({
            role: ctx.tenantRole,
            authorizedUnitIds: getAuthorizedUnitIdsForActor(ctx),
            targetUnitId: parent.unitId,
            targetUnitHierarchyIds: parent.unitHierarchyIds,
            targetUnitPath: parent.unitPath,
          })
        ) {
          res.status(403).json({ error: "Parent unit is outside your authorized branch scope." });
          return;
        }
      }

      const unitId = data.unitId || `${slugifySafeId(data.unitName, "unit")}_${crypto.randomUUID().slice(0, 4)}`;
      const parentUnit = data.parentUnitId ? unitMap.get(data.parentUnitId) : undefined;
      const ancestry = computeUnitAncestry(unitId, data.parentUnitId, unitMap);

      const doc: OrgUnitDoc = {
        unitId,
        organizationId: orgId,
        parentUnitId: data.parentUnitId,
        parentUnitName: parentUnit?.unitName || "",
        unitType: data.unitType,
        unitName: data.unitName.trim(),
        unitCode: data.unitCode.trim() || data.unitName.trim().slice(0, 6).toUpperCase(),
        unitPath: ancestry.unitPath,
        unitHierarchyIds: ancestry.unitHierarchyIds,
        hierarchyDepth: ancestry.hierarchyDepth,
        hierarchyOrder: data.hierarchyOrder,
        headUserId: data.headUserId,
        active: true,
        createdBy: ctx.uid,
      };

      await unitsCol.doc(unitId).set({
        ...doc,
        createdAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      });

      await writeAuditLog(firebase.db, {
        organizationId: orgId,
        actorId: ctx.uid,
        actorEmail: ctx.email,
        actorRole: ctx.tenantRole,
        action: "CREATE_ORG_UNIT",
        targetPath: `organizations/${orgId}/orgUnits/${unitId}`,
        summary: `Created org unit "${doc.unitName}" (${doc.unitType}).`,
      });

      res.status(201).json({ ok: true, unit: doc });
    }
  );

  router.patch(
    "/organizations/:orgId/org-units/:unitId",
    requireTenant,
    requireRole("ADMIN", "ZONE_ADMIN", "DIVISION_ADMIN", "UNIT_IN_CHARGE"),
    async (req: Request, res: Response) => {
      const orgId = String(req.params.orgId);
      const unitId = String(req.params.unitId);
      const ctx = req.authContext!;
      if (orgId !== ctx.organizationId && !ctx.isPlatformSuperAdmin) {
        res.status(403).json({ error: "Cross-organization write denied." });
        return;
      }
      if (!SAFE_ID_REGEX.test(unitId)) {
        res.status(400).json({ error: "Invalid unitId." });
        return;
      }
      const parsed = updateOrgUnitSchema.safeParse(req.body || {});
      if (!parsed.success) {
        res.status(400).json({ error: "Invalid update payload.", details: parsed.error.issues });
        return;
      }

      const unitRef = orgSubCollection(firebase.db, orgId, "orgUnits").doc(unitId);
      const snap = await unitRef.get();
      if (!snap.exists) {
        res.status(404).json({ error: "Organization unit not found." });
        return;
      }
      const existing = snap.data() as OrgUnitDoc;
      if (
        !isOrgAdminRole(ctx.tenantRole) &&
        !hasInheritedUnitAccess({
          role: ctx.tenantRole,
          authorizedUnitIds: getAuthorizedUnitIdsForActor(ctx),
          targetUnitId: existing.unitId,
          targetUnitHierarchyIds: existing.unitHierarchyIds,
          targetUnitPath: existing.unitPath,
        })
      ) {
        res.status(403).json({ error: "Unit is outside your authorized hierarchy scope." });
        return;
      }

      await unitRef.set(
        {
          ...parsed.data,
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
      res.json({ ok: true, unitId });
    }
  );

  router.put(
    "/organizations/:orgId/hierarchy-levels",
    requireTenant,
    requireRole("ORGANIZATION_OWNER", "ORGANIZATION_ADMIN", "ADMIN"),
    async (req: Request, res: Response) => {
      const orgId = String(req.params.orgId);
      const ctx = req.authContext!;
      if (orgId !== ctx.organizationId && !ctx.isPlatformSuperAdmin) {
        res.status(403).json({ error: "Forbidden." });
        return;
      }
      const parsed = hierarchyLevelsSchema.safeParse(req.body || {});
      if (!parsed.success) {
        res.status(400).json({ error: "Invalid hierarchy levels.", details: parsed.error.issues });
        return;
      }
      const levels = [...parsed.data.levels].sort((a, b) => a.order - b.order);
      await firebase.db.collection("organizations").doc(orgId).set(
        {
          hierarchyLevels: levels,
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
      res.json({ ok: true, levels });
    }
  );

  router.post(
    "/organizations/:orgId/hierarchy/apply-template",
    requireTenant,
    requireRole("ORGANIZATION_OWNER", "ORGANIZATION_ADMIN", "ADMIN"),
    async (req: Request, res: Response) => {
      const orgId = String(req.params.orgId);
      const ctx = req.authContext!;
      if (orgId !== ctx.organizationId && !ctx.isPlatformSuperAdmin) {
        res.status(403).json({ error: "Forbidden." });
        return;
      }
      const parsed = applyTemplateSchema.safeParse(req.body || {});
      if (!parsed.success) {
        res.status(400).json({ error: "Invalid templateId." });
        return;
      }
      const out = await applyHierarchyTemplateToOrg({
        db: firebase.db,
        organizationId: orgId,
        templateId: parsed.data.templateId,
        actorUid: ctx.uid,
        actorEmail: ctx.email,
        actorRole: ctx.tenantRole,
      });
      res.json({ ok: true, ...out });
    }
  );

  router.put(
    "/organizations/:orgId/onboarding",
    requireTenant,
    requireRole("ORGANIZATION_OWNER", "ORGANIZATION_ADMIN", "ADMIN"),
    async (req: Request, res: Response) => {
      const orgId = String(req.params.orgId);
      const ctx = req.authContext!;
      if (orgId !== ctx.organizationId && !ctx.isPlatformSuperAdmin) {
        res.status(403).json({ error: "Forbidden." });
        return;
      }
      const parsed = onboardingUpdateSchema.safeParse(req.body || {});
      if (!parsed.success) {
        res.status(400).json({ error: "Invalid onboarding payload.", details: parsed.error.issues });
        return;
      }
      const updatePayload: Record<string, unknown> = {
        onboardingProgress: {
          ...parsed.data.onboardingProgress,
          updatedAtIso: new Date().toISOString(),
        },
        updatedAt: FieldValue.serverTimestamp(),
      };
      if (parsed.data.orgType) updatePayload.orgType = parsed.data.orgType;
      if (parsed.data.logoUrl !== undefined) updatePayload.logoUrl = parsed.data.logoUrl;
      if (parsed.data.name) updatePayload.name = parsed.data.name;

      await firebase.db.collection("organizations").doc(orgId).set(updatePayload, { merge: true });
      res.json({ ok: true, onboardingProgress: updatePayload.onboardingProgress });
    }
  );

  router.post(
    "/organizations/:orgId/employees/import",
    requireTenant,
    requireRole("ORGANIZATION_OWNER", "ORGANIZATION_ADMIN", "ADMIN", "ZONE_ADMIN", "DIVISION_ADMIN"),
    async (req: Request, res: Response) => {
      const orgId = String(req.params.orgId);
      const ctx = req.authContext!;
      if (orgId !== ctx.organizationId && !ctx.isPlatformSuperAdmin) {
        res.status(403).json({ error: "Cross-organization import denied." });
        return;
      }
      const parsed = bulkImportSchema.safeParse(req.body || {});
      if (!parsed.success) {
        res.status(400).json({ error: "Invalid bulk import payload.", details: parsed.error.issues });
        return;
      }

      let rows: BulkEmployeeInputRow[] = parsed.data.rows || [];
      if (rows.length === 0 && parsed.data.csvText) {
        rows = parseCsvTextToEmployeeRows(parsed.data.csvText);
      }
      if (rows.length === 0) {
        res.status(400).json({ error: "No employee rows found to import." });
        return;
      }

      const summary = await bulkImportOrganizationEmployees({
        db: firebase.db,
        organizationId: orgId,
        actor: ctx,
        rows,
        autoCreateMissingUnitsAndDepartments: parsed.data.autoCreateMissingUnitsAndDepartments,
      });
      res.json({ ok: true, ...summary });
    }
  );

  /**
   * POST /api/tasks
   * 4-step Manual Task Creation endpoint that works 100% independently of Gemini/Speech AI.
   */
  router.post(
    "/tasks",
    requireTenant,
    requireRole("ADMIN", "ZONE_ADMIN", "DIVISION_ADMIN", "DEPARTMENT_HEAD", "UNIT_IN_CHARGE", "MANAGER"),
    async (req: Request, res: Response) => {
      const parsed = manualTaskCreateSchema.safeParse(req.body || {});
      if (!parsed.success) {
        res.status(400).json({ error: "Invalid task payload.", details: parsed.error.issues });
        return;
      }
      const data = parsed.data;
      const ctx = req.authContext!;
      const orgId = ctx.organizationId!;

      const deadlineMs = Date.parse(data.deadlineIso);
      if (Number.isNaN(deadlineMs)) {
        res.status(400).json({ error: "Invalid deadlineIso format." });
        return;
      }
      const scheduledMs = data.scheduledStartIso ? Date.parse(data.scheduledStartIso) : NaN;

      let unitDoc: OrgUnitDoc | null = null;
      if (data.unitId) {
        const unitSnap = await orgSubCollection(firebase.db, orgId, "orgUnits").doc(data.unitId).get();
        if (!unitSnap.exists) {
          res.status(404).json({ error: `Org unit ${data.unitId} not found.` });
          return;
        }
        unitDoc = unitSnap.data() as OrgUnitDoc;
        if (
          !isOrgAdminRole(ctx.tenantRole) &&
          !hasInheritedUnitAccess({
            role: ctx.tenantRole,
            authorizedUnitIds: getAuthorizedUnitIdsForActor(ctx),
            targetUnitId: unitDoc.unitId,
            targetUnitHierarchyIds: unitDoc.unitHierarchyIds,
            targetUnitPath: unitDoc.unitPath,
          })
        ) {
          res.status(403).json({ error: "Selected unit is outside your authorized hierarchy scope." });
          return;
        }
      }

      const assigneeIds = new Set<string>(data.assignedEmployeeIds);
      let teamName = "";
      if (data.teamId) {
        const teamSnap = await orgSubCollection(firebase.db, orgId, "teams").doc(data.teamId).get();
        if (teamSnap.exists) {
          teamName = String(teamSnap.data()?.name || "");
          for (const mId of (teamSnap.data()?.memberIds as string[]) || []) {
            assigneeIds.add(mId);
          }
        }
      }
      if (assigneeIds.size === 0) {
        res.status(400).json({ error: "Select at least one employee or a non-empty team." });
        return;
      }

      const assigneeNames: string[] = [];
      const assigneeDocs: Array<Record<string, unknown>> = [];
      const viewerUids = new Set<string>([ctx.uid]);
      const managerUids = new Set<string>([ctx.uid]);

      for (const empId of assigneeIds) {
        const empSnap = await orgSubCollection(firebase.db, orgId, "employees").doc(empId).get();
        if (!empSnap.exists) {
          res.status(404).json({ error: `Employee ${empId} not found in organization.` });
          return;
        }
        const empData = empSnap.data() as Record<string, unknown>;
        if (!canActorManageEmployee(ctx, empData)) {
          res.status(403).json({ error: `Employee ${String(empData.fullName || empId)} is outside your scope.` });
          return;
        }
        assigneeDocs.push(empData);
        assigneeNames.push(String(empData.fullName || empId));
        viewerUids.add(String(empData.userId || empId));
        if (empData.reportingManagerId) {
          viewerUids.add(String(empData.reportingManagerId));
          managerUids.add(String(empData.reportingManagerId));
        }
      }

      const year = new Date().getUTCFullYear();
      const counterRef = orgSubCollection(firebase.db, orgId, "settings").doc("taskCounter");
      const taskCode = await firebase.db.runTransaction(async (tx) => {
        const snap = await tx.get(counterRef);
        const curYear = (snap.data()?.year as number | undefined) || year;
        const prevSeq = curYear === year ? (snap.data()?.lastSequence as number | undefined) || 0 : 0;
        const nextSeq = prevSeq + 1;
        tx.set(
          counterRef,
          {
            settingType: "TASK_COUNTER",
            organizationId: orgId,
            year,
            lastSequence: nextSeq,
            updatedBy: ctx.uid,
            updatedAt: FieldValue.serverTimestamp(),
          },
          { merge: true }
        );
        return `FS-${year}-${String(nextSeq).padStart(5, "0")}`;
      });

      const batch = firebase.db.batch();
      const taskRef = orgSubCollection(firebase.db, orgId, "tasks").doc(taskCode);
      const taskPayload: Record<string, unknown> = {
        organizationId: orgId,
        taskCode,
        title: data.title.trim(),
        description: data.description.trim(),
        additionalInstructions: data.additionalInstructions.trim(),
        unitId: unitDoc?.unitId || "",
        unitName: unitDoc?.unitName || "",
        unitPath: unitDoc?.unitPath || "",
        unitHierarchyIds: unitDoc?.unitHierarchyIds || [],
        departmentId: slugifySafeId(data.department, "dept"),
        department: data.department.trim(),
        createdViaVoice: false,
        completionEvidenceRequired: data.completionEvidenceRequired,
        createdBy: ctx.uid,
        createdByName: ctx.profile.name || ctx.email,
        assignedEmployeeIds: Array.from(assigneeIds),
        assignedEmployeeNames: assigneeNames,
        teamId: data.teamId,
        teamName,
        priority: data.priority,
        status: "ASSIGNED",
        scheduledStartAt: !Number.isNaN(scheduledMs) ? Timestamp.fromMillis(scheduledMs) : null,
        deadlineAt: Timestamp.fromMillis(deadlineMs),
        estimatedDurationMinutes: data.estimatedDurationMinutes,
        completedAt: null,
        completionRemarks: "",
        attachmentLinks: data.attachmentLinks,
        evidenceLinks: [],
        managerUids: Array.from(managerUids).slice(0, 20),
        viewerUids: Array.from(viewerUids).slice(0, 80),
        createdAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      };
      batch.set(taskRef, taskPayload);

      for (const emp of assigneeDocs) {
        const empUid = String(emp.userId || emp.employeeId);
        const assignId = `${taskCode}_${empUid}`;
        batch.set(orgSubCollection(firebase.db, orgId, "taskAssignments").doc(assignId), {
          organizationId: orgId,
          taskId: taskCode,
          taskCode,
          taskTitle: data.title.trim(),
          department: data.department.trim(),
          priority: data.priority,
          unitId: unitDoc?.unitId || String(emp.primaryUnitId || ""),
          unitName: unitDoc?.unitName || String(emp.primaryUnitName || ""),
          unitHierarchyIds: unitDoc?.unitHierarchyIds || (emp.unitHierarchyIds as string[]) || [],
          scheduledStartAt: !Number.isNaN(scheduledMs) ? Timestamp.fromMillis(scheduledMs) : null,
          estimatedDurationMinutes: data.estimatedDurationMinutes,
          employeeId: empUid,
          employeeName: String(emp.fullName || empUid),
          employeeWhatsapp: String(emp.whatsappNumber || ""),
          managerId: String(emp.reportingManagerId || ctx.uid),
          createdBy: ctx.uid,
          status: "ASSIGNED",
          employeeRemarks: "",
          reviewRemarks: "",
          evidenceLinks: [],
          viewerUids: Array.from(viewerUids).slice(0, 80),
          deadlineAt: Timestamp.fromMillis(deadlineMs),
          createdAt: FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp(),
        });
      }

      await batch.commit();
      res.status(201).json({ ok: true, taskCode, taskId: taskCode });
    }
  );

  /**
   * GET /api/organizations/:orgId/reports/summary
   * Scope-filtered operational report with drill-down filtering by unitId & department.
   */
  router.get(
    "/organizations/:orgId/reports/summary",
    requireTenant,
    async (req: Request, res: Response) => {
      const orgId = String(req.params.orgId);
      const ctx = req.authContext!;
      if (orgId !== ctx.organizationId && !ctx.isPlatformSuperAdmin) {
        res.status(403).json({ error: "Cross-organization report denied." });
        return;
      }

      const unitIdFilter = String(req.query.unitId || "").trim();
      const deptFilter = String(req.query.department || "").trim().toLowerCase();

      const [tasksSnap, empsSnap, waSnap] = await Promise.all([
        orgSubCollection(firebase.db, orgId, "tasks").get(),
        orgSubCollection(firebase.db, orgId, "employees").get(),
        firebase.db
          .collection("whatsappMessages")
          .where("organizationId", "==", orgId)
          .limit(300)
          .get(),
      ]);

      const nowMs = Date.now();
      const visibleTasks = tasksSnap.docs
        .map((d) => d.data() as TaskDoc)
        .filter((t) => canActorViewTask(ctx, t))
        .filter((t) => {
          if (unitIdFilter) {
            const hierarchy = new Set([t.unitId || "", ...(t.unitHierarchyIds || [])]);
            if (!hierarchy.has(unitIdFilter)) return false;
          }
          if (deptFilter && t.department.trim().toLowerCase() !== deptFilter) return false;
          return true;
        });

      let assignedCount = 0;
      let acceptedCount = 0;
      let inProgressCount = 0;
      let blockedCount = 0;
      let completedCount = 0;
      let overdueCount = 0;
      let pendingApprovalCount = 0;
      let totalCompletionDurationMins = 0;
      let completedWithDurationCount = 0;

      const byDepartment: Record<string, { total: number; completed: number; overdue: number }> = {};
      const byUnit: Record<string, { unitName: string; total: number; completed: number; overdue: number }> = {};
      const byEmployee: Record<string, { name: string; total: number; completed: number; overdue: number }> = {};

      for (const t of visibleTasks) {
        const isTerminal =
          t.status === "COMPLETED" || t.status === "APPROVED" || t.status === "CANCELLED";
        const deadlineMs = t.deadlineAt?.toMillis?.() ?? 0;
        const isOverdue = !isTerminal && deadlineMs > 0 && deadlineMs < nowMs;

        if (t.status === "ASSIGNED") assignedCount++;
        if (t.status === "ACCEPTED") acceptedCount++;
        if (t.status === "IN_PROGRESS") inProgressCount++;
        if (t.status === "BLOCKED") blockedCount++;
        if (t.status === "COMPLETION_SUBMITTED") pendingApprovalCount++;
        if (t.status === "COMPLETED" || t.status === "APPROVED") {
          completedCount++;
          const createdMs = t.createdAt?.toMillis?.() ?? 0;
          const completedMs = t.completedAt?.toMillis?.() ?? 0;
          if (createdMs > 0 && completedMs > createdMs) {
            totalCompletionDurationMins += Math.round((completedMs - createdMs) / 60000);
            completedWithDurationCount++;
          }
        }
        if (isOverdue) overdueCount++;

        const dKey = t.department || "General";
        byDepartment[dKey] = byDepartment[dKey] || { total: 0, completed: 0, overdue: 0 };
        byDepartment[dKey].total++;
        if (t.status === "COMPLETED" || t.status === "APPROVED") byDepartment[dKey].completed++;
        if (isOverdue) byDepartment[dKey].overdue++;

        const uKey = t.unitId || "unassigned";
        byUnit[uKey] = byUnit[uKey] || {
          unitName: t.unitName || "Organisation Root",
          total: 0,
          completed: 0,
          overdue: 0,
        };
        byUnit[uKey].total++;
        if (t.status === "COMPLETED" || t.status === "APPROVED") byUnit[uKey].completed++;
        if (isOverdue) byUnit[uKey].overdue++;

        for (let i = 0; i < (t.assignedEmployeeIds || []).length; i++) {
          const eid = t.assignedEmployeeIds[i];
          const ename = t.assignedEmployeeNames?.[i] || eid;
          byEmployee[eid] = byEmployee[eid] || { name: ename, total: 0, completed: 0, overdue: 0 };
          byEmployee[eid].total++;
          if (t.status === "COMPLETED" || t.status === "APPROVED") byEmployee[eid].completed++;
          if (isOverdue) byEmployee[eid].overdue++;
        }
      }

      const whatsappDeliveryFailures = waSnap.docs.filter((d) =>
        String(d.data()?.deliveryStatus || "").startsWith("FAILED")
      ).length;

      res.json({
        organizationId: orgId,
        employeeCount: empsSnap.docs.filter((d) => canActorManageEmployee(ctx, d.data())).length,
        totalTasks: visibleTasks.length,
        assignedCount,
        acceptedCount,
        inProgressCount,
        blockedCount,
        completedCount,
        overdueCount,
        pendingApprovalCount,
        averageCompletionMinutes:
          completedWithDurationCount > 0
            ? Math.round(totalCompletionDurationMins / completedWithDurationCount)
            : 0,
        whatsappDeliveryFailures,
        byDepartment,
        byUnit,
        byEmployee,
      });
    }
  );

  // --- PLATFORM SUPER ADMIN CONSOLE: CUSTOMER ORGANISATIONS ---

  router.get("/platform/organizations", async (req: Request, res: Response) => {
    const ctx = req.authContext!;
    if (!ctx.isPlatformSuperAdmin) {
      res.status(403).json({ error: "Platform Super Admin privileges required." });
      return;
    }

    const [orgsSnap, subsSnap] = await Promise.all([
      firebase.db.collection("organizations").get(),
      firebase.db.collection("subscriptions").get(),
    ]);
    const subMap = new Map<string, SubscriptionDoc>();
    for (const s of subsSnap.docs) subMap.set(s.id, s.data() as SubscriptionDoc);

    const summaries = await Promise.all(
      orgsSnap.docs.map(async (doc) => {
        const org = doc.data() as OrganizationDoc;
        const [empSnap, waSnap] = await Promise.all([
          orgSubCollection(firebase.db, org.organizationId, "employees").get(),
          orgSubCollection(firebase.db, org.organizationId, "whatsappConnections").doc("default").get(),
        ]);
        const sub = subMap.get(org.organizationId);
        const wa = waSnap.exists ? (waSnap.data() as WhatsAppConnectionDoc) : null;
        return {
          ...org,
          employeeCount: empSnap.size,
          maxEmployees: sub?.maxEmployees ?? org.maxEmployees ?? 250,
          subscriptionStatus: sub?.status ?? "ACTIVE",
          whatsappEnabled: sub?.whatsappEnabled ?? org.whatsappEnabled ?? true,
          voiceAiEnabled: sub?.voiceAiEnabled ?? org.voiceAiEnabled ?? true,
          whatsappConnectionStatus: wa?.connectionStatus ?? "NOT_CONFIGURED",
        };
      })
    );
    res.json({ organizations: summaries });
  });

  router.post("/platform/organizations", async (req: Request, res: Response) => {
    const ctx = req.authContext!;
    if (!ctx.isPlatformSuperAdmin) {
      res.status(403).json({ error: "Platform Super Admin privileges required." });
      return;
    }
    const parsed = platformCreateOrgSchema.safeParse(req.body || {});
    if (!parsed.success) {
      res.status(400).json({ error: "Invalid customer organization payload.", details: parsed.error.issues });
      return;
    }

    const data = parsed.data;
    const { organization } = await createTenantOrganization({
      db: firebase.db,
      creatorUid: ctx.uid,
      creatorEmail: ctx.email,
      creatorName: ctx.profile.name || ctx.email,
      organizationName: data.organizationName,
    });

    await Promise.all([
      firebase.db.collection("organizations").doc(organization.organizationId).set(
        {
          orgType: data.orgType,
          logoUrl: data.logoUrl,
          hierarchyTemplate: data.hierarchyTemplate,
          planTier: data.planTier,
          maxEmployees: data.maxEmployees,
          whatsappEnabled: data.whatsappEnabled,
          voiceAiEnabled: data.voiceAiEnabled,
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      ),
      firebase.db.collection("subscriptions").doc(organization.organizationId).set(
        {
          subscriptionId: organization.organizationId,
          organizationId: organization.organizationId,
          planTier: data.planTier,
          status: "ACTIVE",
          maxEmployees: data.maxEmployees,
          whatsappEnabled: data.whatsappEnabled,
          voiceAiEnabled: data.voiceAiEnabled,
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      ),
      applyHierarchyTemplateToOrg({
        db: firebase.db,
        organizationId: organization.organizationId,
        templateId: data.hierarchyTemplate,
        actorUid: ctx.uid,
        actorEmail: ctx.email,
        actorRole: ctx.tenantRole,
      }),
      createOrganizationInvitation({
        db: firebase.db,
        organizationId: organization.organizationId,
        organizationName: organization.name,
        actorUid: ctx.uid,
        actorEmail: ctx.email,
        actorName: ctx.profile.name || ctx.email,
        actorRole: ctx.tenantRole as TenantRole,
        inviteEmail: data.initialAdminEmail,
        inviteName: data.initialAdminName,
        role: "ORGANIZATION_OWNER",
        department: "Management",
      }),
    ]);

    res.status(201).json({ ok: true, organizationId: organization.organizationId });
  });

  router.patch("/platform/organizations/:orgId", async (req: Request, res: Response) => {
    const ctx = req.authContext!;
    if (!ctx.isPlatformSuperAdmin) {
      res.status(403).json({ error: "Platform Super Admin privileges required." });
      return;
    }
    const orgId = String(req.params.orgId);
    const parsed = platformPatchOrgSchema.safeParse(req.body || {});
    if (!parsed.success) {
      res.status(400).json({ error: "Invalid update payload.", details: parsed.error.issues });
      return;
    }
    const data = parsed.data;
    await Promise.all([
      firebase.db.collection("organizations").doc(orgId).set(
        {
          ...(data.name ? { name: data.name } : {}),
          ...(data.logoUrl !== undefined ? { logoUrl: data.logoUrl } : {}),
          ...(data.planTier ? { planTier: data.planTier } : {}),
          ...(data.status ? { status: data.status } : {}),
          ...(data.maxEmployees ? { maxEmployees: data.maxEmployees } : {}),
          ...(data.whatsappEnabled !== undefined ? { whatsappEnabled: data.whatsappEnabled } : {}),
          ...(data.voiceAiEnabled !== undefined ? { voiceAiEnabled: data.voiceAiEnabled } : {}),
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      ),
      firebase.db.collection("subscriptions").doc(orgId).set(
        {
          subscriptionId: orgId,
          organizationId: orgId,
          ...(data.planTier ? { planTier: data.planTier } : {}),
          ...(data.maxEmployees ? { maxEmployees: data.maxEmployees } : {}),
          ...(data.whatsappEnabled !== undefined ? { whatsappEnabled: data.whatsappEnabled } : {}),
          ...(data.voiceAiEnabled !== undefined ? { voiceAiEnabled: data.voiceAiEnabled } : {}),
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      ),
    ]);
    res.json({ ok: true, organizationId: orgId });
  });

  return router;
}
