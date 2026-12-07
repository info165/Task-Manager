import crypto from "node:crypto";
import { FieldValue, Firestore } from "firebase-admin/firestore";
import { AuthContext } from "../middleware/auth";
import { orgSubCollection } from "./tenantCollections";
import { writeAuditLog } from "./organizationService";
import {
  DepartmentDoc,
  EmployeeDoc,
  HierarchyLevelConfig,
  OrgType,
  OrgUnitDoc,
  OrgUnitType,
  TaskDoc,
  TenantRole,
  isOrgAdminRole,
} from "../types";

export interface HierarchyTemplateDefinition {
  templateId: string;
  name: string;
  orgType: OrgType;
  description: string;
  levels: HierarchyLevelConfig[];
  departments: string[];
  units: Array<{
    key: string;
    parentKey: string;
    unitType: OrgUnitType;
    unitName: string;
    unitCode: string;
  }>;
}

export const HIERARCHY_TEMPLATES: Record<string, HierarchyTemplateDefinition> = {
  RAILWAY_ZONAL: {
    templateId: "RAILWAY_ZONAL",
    name: "Indian Railways — Zonal & Divisional Matrix",
    orgType: "RAILWAY_GOVERNMENT",
    description:
      "Zonal Railway -> Zonal HQ / Divisions (DRM) -> Stations, Yards, Workshops & Depots crossed with functional Railway departments.",
    levels: [
      { levelId: "lvl_zone", unitType: "ZONE", label: "Zonal Railway", order: 0, active: true },
      { levelId: "lvl_hq", unitType: "HEADQUARTERS", label: "Zonal Headquarters", order: 1, active: true },
      { levelId: "lvl_division", unitType: "DIVISION", label: "Division (DRM Office)", order: 2, active: true },
      { levelId: "lvl_branch", unitType: "BRANCH", label: "Branch / Sub-Division", order: 3, active: true },
      { levelId: "lvl_station", unitType: "STATION", label: "Station / Yard / Depot / Workshop", order: 4, active: true },
    ],
    departments: [
      "Operating",
      "Engineering",
      "Electrical",
      "Mechanical",
      "Commercial",
      "Signal and Telecom",
      "Accounts",
      "Personnel",
      "Stores",
      "Security / RPF",
      "Medical",
    ],
    units: [
      { key: "er", parentKey: "", unitType: "ZONE", unitName: "Eastern Railway", unitCode: "ER" },
      { key: "er_hq", parentKey: "er", unitType: "HEADQUARTERS", unitName: "Zonal Headquarters", unitCode: "ER-HQ" },
      { key: "div_hwh", parentKey: "er", unitType: "DIVISION", unitName: "Howrah Division", unitCode: "HWH" },
      { key: "div_slda", parentKey: "er", unitType: "DIVISION", unitName: "Sealdah Division", unitCode: "SLDA" },
      { key: "div_asn", parentKey: "er", unitType: "DIVISION", unitName: "Asansol Division", unitCode: "ASN" },
      { key: "div_mldt", parentKey: "er", unitType: "DIVISION", unitName: "Malda Division", unitCode: "MLDT" },
      { key: "drm_hwh", parentKey: "div_hwh", unitType: "BRANCH", unitName: "Howrah DRM Office", unitCode: "HWH-DRM" },
      { key: "stn_hwh", parentKey: "div_hwh", unitType: "STATION", unitName: "Howrah Junction Station", unitCode: "HWH-STN" },
      { key: "wk_llh", parentKey: "div_hwh", unitType: "WORKSHOP", unitName: "Liluah Workshop & Yard", unitCode: "LLH-WK" },
      { key: "drm_slda", parentKey: "div_slda", unitType: "BRANCH", unitName: "Sealdah DRM Office", unitCode: "SLDA-DRM" },
      { key: "stn_sdah", parentKey: "div_slda", unitType: "STATION", unitName: "Sealdah Terminal Station", unitCode: "SDAH-STN" },
      { key: "dep_kpa", parentKey: "div_slda", unitType: "DEPOT", unitName: "Kanchrapara Loco Depot", unitCode: "KPA-DEP" },
    ],
  },
  CORPORATE_MULTI_BRANCH: {
    templateId: "CORPORATE_MULTI_BRANCH",
    name: "Corporate Enterprise — HQ, Regions & Branches",
    orgType: "CORPORATE",
    description: "Headquarters -> Regional Offices -> Branches & Functional Teams.",
    levels: [
      { levelId: "lvl_hq", unitType: "HEADQUARTERS", label: "Headquarters", order: 0, active: true },
      { levelId: "lvl_region", unitType: "REGION", label: "Region", order: 1, active: true },
      { levelId: "lvl_branch", unitType: "BRANCH", label: "Branch Office", order: 2, active: true },
      { levelId: "lvl_team", unitType: "TEAM", label: "Operational Team", order: 3, active: true },
    ],
    departments: ["Operations", "Engineering", "Sales", "Finance", "HR", "Support", "Content", "Design"],
    units: [
      { key: "hq", parentKey: "", unitType: "HEADQUARTERS", unitName: "Corporate Headquarters", unitCode: "CORP-HQ" },
      { key: "reg_east", parentKey: "hq", unitType: "REGION", unitName: "East Region", unitCode: "REG-E" },
      { key: "reg_west", parentKey: "hq", unitType: "REGION", unitName: "West Region", unitCode: "REG-W" },
      { key: "br_kol", parentKey: "reg_east", unitType: "BRANCH", unitName: "Kolkata Branch", unitCode: "BR-KOL" },
    ],
  },
  MANUFACTURING_PLANTS: {
    templateId: "MANUFACTURING_PLANTS",
    name: "Manufacturing — Plants, Workshops & Lines",
    orgType: "MANUFACTURING",
    description: "Corporate HQ -> Manufacturing Plants -> Workshops & Production Sections.",
    levels: [
      { levelId: "lvl_hq", unitType: "HEADQUARTERS", label: "Headquarters", order: 0, active: true },
      { levelId: "lvl_plant", unitType: "PLANT", label: "Plant", order: 1, active: true },
      { levelId: "lvl_workshop", unitType: "WORKSHOP", label: "Workshop / Line", order: 2, active: true },
      { levelId: "lvl_section", unitType: "SECTION", label: "Section", order: 3, active: true },
    ],
    departments: ["Production", "Quality Assurance", "Maintenance", "Safety & EHS", "Stores & Supply Chain", "HR"],
    units: [
      { key: "hq", parentKey: "", unitType: "HEADQUARTERS", unitName: "Central Operations HQ", unitCode: "MFG-HQ" },
      { key: "plt_1", parentKey: "hq", unitType: "PLANT", unitName: "Primary Assembly Plant", unitCode: "PLT-01" },
      { key: "wk_1", parentKey: "plt_1", unitType: "WORKSHOP", unitName: "Fabrication Workshop", unitCode: "WK-FAB" },
    ],
  },
  EDUCATION_GROUP: {
    templateId: "EDUCATION_GROUP",
    name: "Education Group — Campuses & Departments",
    orgType: "EDUCATION",
    description: "Trust / Group HQ -> Campuses -> Academic & Operational Units.",
    levels: [
      { levelId: "lvl_hq", unitType: "HEADQUARTERS", label: "Group Headquarters", order: 0, active: true },
      { levelId: "lvl_campus", unitType: "CAMPUS", label: "Campus", order: 1, active: true },
      { levelId: "lvl_unit", unitType: "OPERATIONAL_UNIT", label: "Faculty / Administrative Unit", order: 2, active: true },
    ],
    departments: ["Academics", "Administration", "Admissions", "Examinations", "Accounts", "Transport"],
    units: [
      { key: "hq", parentKey: "", unitType: "HEADQUARTERS", unitName: "Academic Group HQ", unitCode: "EDU-HQ" },
      { key: "cmp_main", parentKey: "hq", unitType: "CAMPUS", unitName: "Main Campus", unitCode: "CMP-01" },
    ],
  },
  SERVICES_NETWORK: {
    templateId: "SERVICES_NETWORK",
    name: "Services & Field Operations",
    orgType: "SERVICES",
    description: "Central HQ -> City Hubs -> Field Service Depots.",
    levels: [
      { levelId: "lvl_hq", unitType: "HEADQUARTERS", label: "Central HQ", order: 0, active: true },
      { levelId: "lvl_region", unitType: "REGION", label: "City Cluster", order: 1, active: true },
      { levelId: "lvl_depot", unitType: "DEPOT", label: "Service Depot", order: 2, active: true },
    ],
    departments: ["Operations", "Field Service", "Customer Support", "Dispatch", "Billing"],
    units: [
      { key: "hq", parentKey: "", unitType: "HEADQUARTERS", unitName: "Service Operations HQ", unitCode: "SRV-HQ" },
      { key: "hub_1", parentKey: "hq", unitType: "REGION", unitName: "Metro Service Cluster", unitCode: "HUB-01" },
    ],
  },
};

export function slugifySafeId(raw: string, prefix = ""): string {
  const cleaned = raw
    .trim()
    .toLowerCase()
    .replace(/[^a-z0-9_-]+/g, "_")
    .replace(/^_+|_+$/g, "")
    .slice(0, 72);
  const full = prefix ? `${prefix}_${cleaned || "item"}` : cleaned || "item";
  return full.slice(0, 120);
}

/**
 * Resolves full hierarchy ancestry for a unit so both Firestore rules
 * (`primaryUnitId in target.unitHierarchyIds`) and path queries stay O(1).
 */
export function computeUnitAncestry(
  unitId: string,
  parentUnitId: string,
  unitMap: Map<string, Pick<OrgUnitDoc, "unitId" | "parentUnitId" | "unitPath" | "unitHierarchyIds" | "hierarchyDepth">>
): {
  unitPath: string;
  unitHierarchyIds: string[];
  hierarchyDepth: number;
} {
  if (!parentUnitId) {
    return {
      unitPath: unitId,
      unitHierarchyIds: [unitId],
      hierarchyDepth: 0,
    };
  }
  const parent = unitMap.get(parentUnitId);
  if (!parent) {
    return {
      unitPath: `${parentUnitId}/${unitId}`,
      unitHierarchyIds: [parentUnitId, unitId],
      hierarchyDepth: 1,
    };
  }
  const parentIds = Array.isArray(parent.unitHierarchyIds) && parent.unitHierarchyIds.length > 0
    ? parent.unitHierarchyIds
    : parent.unitPath.split("/").filter(Boolean);
  const nextIds = Array.from(new Set([...parentIds, unitId])).slice(0, 20);
  return {
    unitPath: `${parent.unitPath}/${unitId}`.slice(0, 500),
    unitHierarchyIds: nextIds,
    hierarchyDepth: Math.min(15, nextIds.length - 1),
  };
}

/**
 * Checks whether an actor's authorized unit list covers a target resource unit (downward inheritance).
 * Strictly enforces NO upward visibility (a Division Admin in `div_hwh` cannot manage `er` parent).
 */
export function hasInheritedUnitAccess(params: {
  role: TenantRole;
  authorizedUnitIds: string[];
  targetUnitId?: string | null;
  targetUnitHierarchyIds?: string[] | null;
  targetUnitPath?: string | null;
}): boolean {
  const { role, authorizedUnitIds, targetUnitId, targetUnitHierarchyIds, targetUnitPath } = params;
  if (isOrgAdminRole(role)) return true;
  if (authorizedUnitIds.length === 0) return false;

  const targetIds = new Set<string>(
    (targetUnitHierarchyIds || []).map((id) => id.trim()).filter(Boolean)
  );
  if (targetUnitId?.trim()) {
    targetIds.add(targetUnitId.trim());
  }
  if (targetUnitPath?.trim()) {
    for (const seg of targetUnitPath.split("/")) {
      if (seg.trim()) targetIds.add(seg.trim());
    }
  }
  if (targetIds.size === 0) return false;
  return authorizedUnitIds.some((authId) => targetIds.has(authId));
}

export function getAuthorizedUnitIdsForActor(ctx: AuthContext): string[] {
  const ids = new Set<string>();
  const mem = ctx.membership;
  if (mem?.primaryUnitId) ids.add(mem.primaryUnitId);
  for (const id of mem?.authorizedUnitIds || []) {
    if (id.trim()) ids.add(id.trim());
  }
  return Array.from(ids);
}

export function canActorManageEmployee(ctx: AuthContext, emp: Partial<EmployeeDoc>): boolean {
  if (isOrgAdminRole(ctx.tenantRole)) return true;
  if (emp.userId === ctx.uid) return true;

  const authUnits = getAuthorizedUnitIdsForActor(ctx);
  if (
    ctx.tenantRole === "ZONE_ADMIN" ||
    ctx.tenantRole === "DIVISION_ADMIN" ||
    ctx.tenantRole === "UNIT_IN_CHARGE"
  ) {
    return hasInheritedUnitAccess({
      role: ctx.tenantRole,
      authorizedUnitIds: authUnits,
      targetUnitId: emp.primaryUnitId,
      targetUnitHierarchyIds: emp.unitHierarchyIds,
      targetUnitPath: emp.unitPath,
    });
  }

  if (ctx.tenantRole === "DEPARTMENT_HEAD") {
    const actorDepts = new Set<string>([
      ctx.membership?.department || "",
      ...(ctx.membership?.departmentIds || []),
    ].map((d) => d.trim().toLowerCase()).filter(Boolean));
    const empDept = (emp.department || "").trim().toLowerCase();
    const deptMatches = empDept !== "" && actorDepts.has(empDept);
    if (!deptMatches) return false;
    if (authUnits.length > 0 && (emp.primaryUnitId || emp.unitHierarchyIds?.length)) {
      return hasInheritedUnitAccess({
        role: ctx.tenantRole,
        authorizedUnitIds: authUnits,
        targetUnitId: emp.primaryUnitId,
        targetUnitHierarchyIds: emp.unitHierarchyIds,
        targetUnitPath: emp.unitPath,
      });
    }
    return true;
  }

  if (ctx.tenantRole === "MANAGER") {
    return (
      emp.reportingManagerId === ctx.uid ||
      Boolean(emp.managerUids?.includes(ctx.uid)) ||
      (authUnits.length > 0 &&
        hasInheritedUnitAccess({
          role: ctx.tenantRole,
          authorizedUnitIds: authUnits,
          targetUnitId: emp.primaryUnitId,
          targetUnitHierarchyIds: emp.unitHierarchyIds,
          targetUnitPath: emp.unitPath,
        }))
    );
  }

  return false;
}

export function canActorViewTask(ctx: AuthContext, task: Partial<TaskDoc>): boolean {
  if (isOrgAdminRole(ctx.tenantRole)) return true;
  if (task.createdBy === ctx.uid) return true;
  if (task.assignedEmployeeIds?.includes(ctx.uid)) return true;
  if (task.managerUids?.includes(ctx.uid)) return true;
  if (task.viewerUids?.includes(ctx.uid)) return true;

  const authUnits = getAuthorizedUnitIdsForActor(ctx);
  if (
    ctx.tenantRole === "ZONE_ADMIN" ||
    ctx.tenantRole === "DIVISION_ADMIN" ||
    ctx.tenantRole === "UNIT_IN_CHARGE"
  ) {
    return hasInheritedUnitAccess({
      role: ctx.tenantRole,
      authorizedUnitIds: authUnits,
      targetUnitId: task.unitId,
      targetUnitHierarchyIds: task.unitHierarchyIds,
      targetUnitPath: task.unitPath,
    });
  }

  if (ctx.tenantRole === "DEPARTMENT_HEAD") {
    const actorDepts = new Set<string>([
      ctx.membership?.department || "",
      ...(ctx.membership?.departmentIds || []),
    ].map((d) => d.trim().toLowerCase()).filter(Boolean));
    const taskDept = (task.department || "").trim().toLowerCase();
    if (!taskDept || !actorDepts.has(taskDept)) return false;
    if (authUnits.length > 0 && (task.unitId || task.unitHierarchyIds?.length)) {
      return hasInheritedUnitAccess({
        role: ctx.tenantRole,
        authorizedUnitIds: authUnits,
        targetUnitId: task.unitId,
        targetUnitHierarchyIds: task.unitHierarchyIds,
        targetUnitPath: task.unitPath,
      });
    }
    return true;
  }

  return false;
}

export async function applyHierarchyTemplateToOrg(params: {
  db: Firestore;
  organizationId: string;
  templateId: string;
  actorUid: string;
  actorEmail: string;
  actorRole: string;
}): Promise<{
  template: HierarchyTemplateDefinition;
  createdUnits: number;
  createdDepartments: number;
}> {
  const { db, organizationId, templateId, actorUid, actorEmail, actorRole } = params;
  const template =
    HIERARCHY_TEMPLATES[templateId] || HIERARCHY_TEMPLATES.CORPORATE_MULTI_BRANCH;
  const orgRef = db.collection("organizations").doc(organizationId);
  const unitsCol = orgSubCollection(db, organizationId, "orgUnits");
  const deptsCol = orgSubCollection(db, organizationId, "departments");

  const [existingUnitsSnap, existingDeptsSnap] = await Promise.all([
    unitsCol.get(),
    deptsCol.get(),
  ]);

  const unitMap = new Map<string, OrgUnitDoc>();
  for (const d of existingUnitsSnap.docs) {
    unitMap.set(d.id, d.data() as OrgUnitDoc);
  }
  const existingDeptNames = new Set(
    existingDeptsSnap.docs.map((d) => String(d.data()?.name || "").trim().toLowerCase())
  );

  const keyToUnitId = new Map<string, string>();
  let createdUnits = 0;
  let createdDepartments = 0;

  for (let idx = 0; idx < template.units.length; idx++) {
    const def = template.units[idx];
    const unitId = slugifySafeId(def.key, "unit");
    keyToUnitId.set(def.key, unitId);

    const parentUnitId = def.parentKey ? keyToUnitId.get(def.parentKey) || slugifySafeId(def.parentKey, "unit") : "";
    const parentDoc = parentUnitId ? unitMap.get(parentUnitId) : undefined;
    const ancestry = computeUnitAncestry(unitId, parentUnitId, unitMap);

    if (!unitMap.has(unitId)) {
      const unitDoc: OrgUnitDoc = {
        unitId,
        organizationId,
        parentUnitId,
        parentUnitName: parentDoc?.unitName || "",
        unitType: def.unitType,
        unitName: def.unitName,
        unitCode: def.unitCode,
        unitPath: ancestry.unitPath,
        unitHierarchyIds: ancestry.unitHierarchyIds,
        hierarchyDepth: ancestry.hierarchyDepth,
        hierarchyOrder: idx,
        headUserId: "",
        active: true,
        createdBy: actorUid,
      };
      await unitsCol.doc(unitId).set({
        ...unitDoc,
        createdAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      });
      unitMap.set(unitId, unitDoc);
      createdUnits += 1;
    }
  }

  for (const deptName of template.departments) {
    const normalized = deptName.trim().toLowerCase();
    if (existingDeptNames.has(normalized)) continue;
    const deptId = slugifySafeId(deptName, "dept");
    const deptDoc: DepartmentDoc = {
      departmentId: deptId,
      organizationId,
      name: deptName,
      departmentCode: deptName.slice(0, 6).toUpperCase().replace(/[^A-Z0-9]/g, ""),
      description: `${deptName} department`,
      headUserId: "",
      active: true,
      createdBy: actorUid,
    };
    await deptsCol.doc(deptId).set({
      ...deptDoc,
      createdAt: FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp(),
    });
    existingDeptNames.add(normalized);
    createdDepartments += 1;
  }

  const allDeptNames = Array.from(
    new Set([
      ...existingDeptsSnap.docs.map((d) => String(d.data()?.name || "").trim()).filter(Boolean),
      ...template.departments,
    ])
  ).slice(0, 40);

  await Promise.all([
    orgRef.set(
      {
        orgType: template.orgType,
        hierarchyTemplate: template.templateId,
        hierarchyLevels: template.levels,
        defaultDepartments: allDeptNames,
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    ),
    orgSubCollection(db, organizationId, "settings").doc("departments").set(
      {
        settingType: "DEPARTMENTS",
        organizationId,
        departments: allDeptNames,
        updatedBy: actorUid,
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    ),
    writeAuditLog(db, {
      organizationId,
      actorId: actorUid,
      actorEmail,
      actorRole,
      action: "APPLY_HIERARCHY_TEMPLATE",
      targetPath: `organizations/${organizationId}`,
      summary: `Applied template ${template.templateId} (${createdUnits} units, ${createdDepartments} departments created).`,
      metadata: { templateId: template.templateId, createdUnits, createdDepartments },
    }),
  ]);

  return { template, createdUnits, createdDepartments };
}

export interface BulkEmployeeInputRow {
  name: string;
  designation: string;
  department: string;
  whatsappNumber: string;
  unit?: string;
  division?: string;
  employeeCode?: string;
  reportingManager?: string;
  email?: string;
  requestedRole?: string;
}

export interface BulkEmployeeImportRowResult {
  rowIndex: number;
  name: string;
  status: "IMPORTED" | "SKIPPED" | "ERROR";
  employeeId?: string;
  assignedRole: TenantRole;
  warnings: string[];
  error?: string;
}

const PRIVILEGED_ROLES_FORBIDDEN_IN_IMPORT = new Set([
  "PLATFORM_SUPER_ADMIN",
  "SUPER_ADMIN",
  "ORGANIZATION_OWNER",
  "OWNER",
  "ORGANIZATION_ADMIN",
  "ADMIN",
  "ZONE_ADMIN",
  "DIVISION_ADMIN",
  "DRM",
]);

/**
 * Bulk-imports employees cleanly.
 * Security invariant: Spreadsheet rows can NEVER grant admin or super-admin roles.
 */
export async function bulkImportOrganizationEmployees(params: {
  db: Firestore;
  organizationId: string;
  actor: AuthContext;
  rows: BulkEmployeeInputRow[];
  autoCreateMissingUnitsAndDepartments?: boolean;
}): Promise<{
  totalRows: number;
  importedCount: number;
  errorCount: number;
  createdDepartments: string[];
  createdUnits: string[];
  results: BulkEmployeeImportRowResult[];
}> {
  const {
    db,
    organizationId,
    actor,
    rows,
    autoCreateMissingUnitsAndDepartments = true,
  } = params;

  const [existingUnitsSnap, existingDeptsSnap, existingEmpsSnap] = await Promise.all([
    orgSubCollection(db, organizationId, "orgUnits").get(),
    orgSubCollection(db, organizationId, "departments").get(),
    orgSubCollection(db, organizationId, "employees").get(),
  ]);

  const unitsById = new Map<string, OrgUnitDoc>();
  const unitsByNameLower = new Map<string, OrgUnitDoc>();
  for (const d of existingUnitsSnap.docs) {
    const u = d.data() as OrgUnitDoc;
    unitsById.set(u.unitId, u);
    unitsByNameLower.set(u.unitName.trim().toLowerCase(), u);
    if (u.unitCode) unitsByNameLower.set(u.unitCode.trim().toLowerCase(), u);
  }

  const deptsByNameLower = new Map<string, DepartmentDoc>();
  for (const d of existingDeptsSnap.docs) {
    const dep = d.data() as DepartmentDoc;
    deptsByNameLower.set(dep.name.trim().toLowerCase(), dep);
  }

  const empByCodeOrName = new Map<string, EmployeeDoc>();
  for (const d of existingEmpsSnap.docs) {
    const e = d.data() as EmployeeDoc;
    if (e.employeeCode) empByCodeOrName.set(e.employeeCode.trim().toLowerCase(), e);
    empByCodeOrName.set(e.fullName.trim().toLowerCase(), e);
  }

  const createdDepartments: string[] = [];
  const createdUnits: string[] = [];
  const results: BulkEmployeeImportRowResult[] = [];
  let importedCount = 0;
  let errorCount = 0;

  for (let i = 0; i < rows.length; i++) {
    const row = rows[i];
    const rowNum = i + 1;
    const warnings: string[] = [];
    const name = (row.name || "").trim();
    const designation = (row.designation || "").trim();
    const department = (row.department || "").trim();
    const rawWa = (row.whatsappNumber || "").replace(/[^\d+]/g, "").trim();
    const whatsapp = rawWa.startsWith("+") ? rawWa : rawWa ? `+${rawWa}` : "";

    if (!name || !designation || !department || !/^\+[1-9]\d{6,14}$/.test(whatsapp)) {
      errorCount += 1;
      results.push({
        rowIndex: rowNum,
        name: name || `Row ${rowNum}`,
        status: "ERROR",
        assignedRole: "EMPLOYEE",
        warnings,
        error:
          "Missing mandatory column or invalid WhatsApp E.164 number (Name, Designation, Department, WhatsApp Number required).",
      });
      continue;
    }

    // Privilege escalation guard
    const rawRoleUpper = (row.requestedRole || "").trim().toUpperCase();
    if (rawRoleUpper && PRIVILEGED_ROLES_FORBIDDEN_IN_IMPORT.has(rawRoleUpper)) {
      warnings.push(
        `Ignored disallowed privileged role "${row.requestedRole}" in spreadsheet; enforced EMPLOYEE.`
      );
    }

    // Resolve or auto-create Department
    let deptDoc = deptsByNameLower.get(department.toLowerCase());
    if (!deptDoc && autoCreateMissingUnitsAndDepartments && isOrgAdminRole(actor.tenantRole)) {
      const deptId = slugifySafeId(department, "dept");
      deptDoc = {
        departmentId: deptId,
        organizationId,
        name: department.slice(0, 80),
        departmentCode: department.slice(0, 6).toUpperCase().replace(/[^A-Z0-9]/g, ""),
        description: `${department} department`,
        headUserId: "",
        active: true,
        createdBy: actor.uid,
      };
      await orgSubCollection(db, organizationId, "departments").doc(deptId).set({
        ...deptDoc,
        createdAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      });
      deptsByNameLower.set(department.toLowerCase(), deptDoc);
      createdDepartments.push(deptDoc.name);
    }

    // Resolve optional Division + Unit hierarchy
    const divName = (row.division || "").trim();
    let divisionDoc = divName ? unitsByNameLower.get(divName.toLowerCase()) : undefined;
    if (divName && !divisionDoc && autoCreateMissingUnitsAndDepartments && isOrgAdminRole(actor.tenantRole)) {
      const divId = slugifySafeId(divName, "unit");
      const rootUnit = Array.from(unitsById.values()).find((u) => !u.parentUnitId);
      const ancestry = computeUnitAncestry(divId, rootUnit?.unitId || "", unitsById);
      divisionDoc = {
        unitId: divId,
        organizationId,
        parentUnitId: rootUnit?.unitId || "",
        parentUnitName: rootUnit?.unitName || "",
        unitType: "DIVISION",
        unitName: divName.slice(0, 120),
        unitCode: divName.slice(0, 6).toUpperCase().replace(/[^A-Z0-9]/g, ""),
        unitPath: ancestry.unitPath,
        unitHierarchyIds: ancestry.unitHierarchyIds,
        hierarchyDepth: ancestry.hierarchyDepth,
        hierarchyOrder: unitsById.size + 1,
        active: true,
        createdBy: actor.uid,
      };
      await orgSubCollection(db, organizationId, "orgUnits").doc(divId).set({
        ...divisionDoc,
        createdAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      });
      unitsById.set(divId, divisionDoc);
      unitsByNameLower.set(divName.toLowerCase(), divisionDoc);
      createdUnits.push(divisionDoc.unitName);
    }

    const unitName = (row.unit || "").trim();
    let unitDoc = unitName ? unitsByNameLower.get(unitName.toLowerCase()) : divisionDoc;
    if (unitName && !unitDoc && autoCreateMissingUnitsAndDepartments) {
      const parentId = divisionDoc?.unitId || getAuthorizedUnitIdsForActor(actor)[0] || "";
      const canCreateUnderParent =
        isOrgAdminRole(actor.tenantRole) ||
        (parentId !== "" &&
          hasInheritedUnitAccess({
            role: actor.tenantRole,
            authorizedUnitIds: getAuthorizedUnitIdsForActor(actor),
            targetUnitId: parentId,
            targetUnitHierarchyIds: unitsById.get(parentId)?.unitHierarchyIds,
          }));
      if (canCreateUnderParent) {
        const unitId = slugifySafeId(unitName, "unit");
        const ancestry = computeUnitAncestry(unitId, parentId, unitsById);
        unitDoc = {
          unitId,
          organizationId,
          parentUnitId: parentId,
          parentUnitName: unitsById.get(parentId)?.unitName || "",
          unitType: "OPERATIONAL_UNIT",
          unitName: unitName.slice(0, 120),
          unitCode: unitName.slice(0, 6).toUpperCase().replace(/[^A-Z0-9]/g, ""),
          unitPath: ancestry.unitPath,
          unitHierarchyIds: ancestry.unitHierarchyIds,
          hierarchyDepth: ancestry.hierarchyDepth,
          hierarchyOrder: unitsById.size + 1,
          active: true,
          createdBy: actor.uid,
        };
        await orgSubCollection(db, organizationId, "orgUnits").doc(unitId).set({
          ...unitDoc,
          createdAt: FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp(),
        });
        unitsById.set(unitId, unitDoc);
        unitsByNameLower.set(unitName.toLowerCase(), unitDoc);
        createdUnits.push(unitDoc.unitName);
      }
    }

    // Scope enforcement if a branch admin imports rows targeting outside their branch
    if (
      !isOrgAdminRole(actor.tenantRole) &&
      unitDoc &&
      !hasInheritedUnitAccess({
        role: actor.tenantRole,
        authorizedUnitIds: getAuthorizedUnitIdsForActor(actor),
        targetUnitId: unitDoc.unitId,
        targetUnitHierarchyIds: unitDoc.unitHierarchyIds,
      })
    ) {
      errorCount += 1;
      results.push({
        rowIndex: rowNum,
        name,
        status: "ERROR",
        assignedRole: "EMPLOYEE",
        warnings,
        error: `Unit "${unitDoc.unitName}" is outside your authorized hierarchy scope.`,
      });
      continue;
    }

    const mgrHint = (row.reportingManager || "").trim().toLowerCase();
    const mgrDoc = mgrHint ? empByCodeOrName.get(mgrHint) : undefined;
    const empCode =
      (row.employeeCode || "").trim().slice(0, 60) ||
      `EMP-${crypto.randomUUID().slice(0, 6).toUpperCase()}`;
    const empId = slugifySafeId(row.employeeCode || `${name}_${whatsapp.slice(-4)}`, "emp");

    const empPayload: EmployeeDoc = {
      employeeId: empId,
      organizationId,
      userId: empId,
      employeeCode: empCode,
      fullName: name.slice(0, 100),
      email: (row.email || "").trim().slice(0, 150),
      mobileNumber: whatsapp,
      whatsappNumber: whatsapp,
      departmentId: deptDoc?.departmentId || slugifySafeId(department, "dept"),
      department: deptDoc?.name || department.slice(0, 80),
      departmentIds: [deptDoc?.departmentId || slugifySafeId(department, "dept")],
      primaryUnitId: unitDoc?.unitId || "",
      primaryUnitName: unitDoc?.unitName || "",
      unitPath: unitDoc?.unitPath || "",
      unitIds: unitDoc ? [unitDoc.unitId] : [],
      unitHierarchyIds: unitDoc?.unitHierarchyIds || [],
      operationalLocation: unitDoc?.unitName || divName || "",
      designation: designation.slice(0, 80),
      skills: [],
      role: "EMPLOYEE",
      tenantRole: "EMPLOYEE",
      reportingManagerId: mgrDoc?.userId || "",
      reportingManagerName: mgrDoc?.fullName || row.reportingManager?.trim() || "",
      managerUids: mgrDoc?.userId ? [mgrDoc.userId] : [],
      teamIds: [],
      active: true,
      availabilityStatus: "AVAILABLE",
      currentOpenTaskCount: 0,
      preferredLanguage: "en-IN",
      whatsappNotificationConsent: true,
      createdBy: actor.uid,
    };

    await orgSubCollection(db, organizationId, "employees").doc(empId).set({
      ...empPayload,
      createdAt: FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp(),
    });
    empByCodeOrName.set(empCode.toLowerCase(), empPayload);
    empByCodeOrName.set(name.toLowerCase(), empPayload);

    importedCount += 1;
    results.push({
      rowIndex: rowNum,
      name,
      status: "IMPORTED",
      employeeId: empId,
      assignedRole: "EMPLOYEE",
      warnings,
    });
  }

  await writeAuditLog(db, {
    organizationId,
    actorId: actor.uid,
    actorEmail: actor.email,
    actorRole: actor.tenantRole,
    action: "BULK_IMPORT_EMPLOYEES",
    targetPath: `organizations/${organizationId}/employees`,
    summary: `Bulk imported ${importedCount}/${rows.length} employees (${errorCount} errors).`,
    metadata: { importedCount, errorCount, createdDepartments, createdUnits },
  });

  return {
    totalRows: rows.length,
    importedCount,
    errorCount,
    createdDepartments,
    createdUnits,
    results,
  };
}
