import { Firestore } from "firebase-admin/firestore";
import {
  AvailabilityStatus,
  DEFAULT_ORGANIZATION_ID,
  EmployeeDoc,
  IntegrationSettingsDoc,
  RoutingCandidate,
  RoutingRecommendation,
  RoutingRuleDoc,
  UserDoc,
  VoiceTaskExtraction,
} from "../types";
import { orgSubCollection } from "../tenant/tenantCollections";

interface NormalizedEmployee {
  employeeId: string;
  userId: string;
  employeeCode: string;
  fullName: string;
  department: string;
  designation: string;
  primaryUnitId?: string;
  primaryUnitName?: string;
  unitHierarchyIds?: string[];
  skills: string[];
  whatsappNumber: string;
  active: boolean;
  availabilityStatus: AvailabilityStatus;
  currentOpenTaskCount: number;
}

function normalizeToken(val?: string | null): string {
  return (val || "").trim().toLowerCase();
}

function matchRoutingRule(
  extraction: VoiceTaskExtraction,
  rules: RoutingRuleDoc[]
): RoutingRuleDoc | null {
  const activeRules = rules
    .filter((r) => r.active)
    .sort((a, b) => (b.priority ?? 0) - (a.priority ?? 0));

  const targetDept = normalizeToken(extraction.department);
  const targetDesig = normalizeToken(extraction.requiredDesignation);
  const targetSkills = new Set(extraction.requiredSkills.map(normalizeToken).filter(Boolean));

  let bestRule: RoutingRuleDoc | null = null;
  let bestRuleScore = 0;

  for (const rule of activeRules) {
    let score = 0;
    const ruleDept = normalizeToken(rule.department);
    if (ruleDept && targetDept && ruleDept === targetDept) score += 30;
    else if (ruleDept && targetDept && ruleDept !== targetDept) continue;

    const ruleDesig = normalizeToken(rule.requiredDesignation);
    if (ruleDesig && targetDesig && (ruleDesig.includes(targetDesig) || targetDesig.includes(ruleDesig))) {
      score += 25;
    }

    const ruleSkills = (rule.requiredSkills || []).map(normalizeToken).filter(Boolean);
    for (const sk of ruleSkills) {
      if (targetSkills.has(sk)) score += 15;
    }

    if (!ruleDept && !ruleDesig && ruleSkills.length === 0) {
      score += 5; // catch-all fallback rule
    }

    if (score > bestRuleScore) {
      bestRuleScore = score;
      bestRule = rule;
    }
  }

  return bestRule;
}

export async function loadNormalizedDirectory(
  db: Firestore,
  organizationId: string = DEFAULT_ORGANIZATION_ID
): Promise<{
  employees: NormalizedEmployee[];
  rules: RoutingRuleDoc[];
  integrationSettings: IntegrationSettingsDoc | null;
}> {
  const [orgEmpSnap, orgMemSnap, orgRuleSnap, orgSettingsSnap] = await Promise.all([
    orgSubCollection(db, organizationId, "employees").get(),
    orgSubCollection(db, organizationId, "members").get(),
    orgSubCollection(db, organizationId, "routingRules").get(),
    orgSubCollection(db, organizationId, "settings").doc("integration").get(),
  ]);

  const byUserId = new Map<string, NormalizedEmployee>();

  // For org_funscholar only, merge legacy root records if org-scoped subcollections are empty
  if (
    organizationId === DEFAULT_ORGANIZATION_ID &&
    orgEmpSnap.empty &&
    orgMemSnap.empty
  ) {
    const [empSnap, userSnap, ruleSnap, settingsSnap] = await Promise.all([
      db.collection("employees").get(),
      db.collection("users").get(),
      db.collection("routingRules").get(),
      db.collection("integrationSettings").doc("global").get(),
    ]);

    for (const doc of userSnap.docs) {
      const u = doc.data() as UserDoc;
      const uid = u.userId || doc.id;
      byUserId.set(uid, {
        employeeId: uid,
        userId: uid,
        employeeCode: u.employeeCode || uid,
        fullName: u.name || "",
        department: u.department || "",
        designation: u.designation || "",
        skills: u.skills || [],
        whatsappNumber: u.whatsappNumber || "",
        active: Boolean(u.active),
        availabilityStatus: u.availabilityStatus || "AVAILABLE",
        currentOpenTaskCount: u.currentOpenTaskCount ?? 0,
      });
    }

    for (const doc of empSnap.docs) {
      const e = doc.data() as EmployeeDoc;
      const uid = e.userId || doc.id;
      const prev = byUserId.get(uid);
      byUserId.set(uid, {
        employeeId: e.employeeId || doc.id,
        userId: uid,
        employeeCode: e.employeeCode || e.employeeId || prev?.employeeCode || uid,
        fullName: e.fullName || prev?.fullName || "",
        department: e.department || prev?.department || "",
        designation: e.designation || prev?.designation || "",
        primaryUnitId: e.primaryUnitId || prev?.primaryUnitId,
        primaryUnitName: e.primaryUnitName || prev?.primaryUnitName,
        unitHierarchyIds: e.unitHierarchyIds || prev?.unitHierarchyIds,
        skills: e.skills?.length ? e.skills : prev?.skills || [],
        whatsappNumber: e.whatsappNumber || prev?.whatsappNumber || "",
        active: e.active,
        availabilityStatus: e.availabilityStatus || prev?.availabilityStatus || "AVAILABLE",
        currentOpenTaskCount: e.currentOpenTaskCount ?? prev?.currentOpenTaskCount ?? 0,
      });
    }

    const rules = ruleSnap.docs.map((d) => ({
      ...(d.data() as RoutingRuleDoc),
      ruleId: (d.data() as RoutingRuleDoc).ruleId || d.id,
    }));

    return {
      employees: Array.from(byUserId.values()),
      rules,
      integrationSettings: settingsSnap.exists
        ? (settingsSnap.data() as IntegrationSettingsDoc)
        : null,
    };
  }

  for (const doc of orgMemSnap.docs) {
    const m = doc.data() as Record<string, unknown>;
    const uid = String(m.userId || doc.id);
    byUserId.set(uid, {
      employeeId: uid,
      userId: uid,
      employeeCode: uid,
      fullName: String(m.displayName || m.email || ""),
      department: String(m.department || ""),
      designation: "",
      primaryUnitId: String(m.primaryUnitId || ""),
      primaryUnitName: String(m.primaryUnitName || ""),
      skills: [],
      whatsappNumber: "",
      active: Boolean(m.active !== false),
      availabilityStatus: "AVAILABLE",
      currentOpenTaskCount: 0,
    });
  }

  for (const doc of orgEmpSnap.docs) {
    const e = doc.data() as EmployeeDoc;
    const uid = e.userId || doc.id;
    const prev = byUserId.get(uid);
    byUserId.set(uid, {
      employeeId: e.employeeId || doc.id,
      userId: uid,
      employeeCode: e.employeeCode || e.employeeId || prev?.employeeCode || uid,
      fullName: e.fullName || prev?.fullName || "",
      department: e.department || prev?.department || "",
      designation: e.designation || prev?.designation || "",
      primaryUnitId: e.primaryUnitId || prev?.primaryUnitId,
      primaryUnitName: e.primaryUnitName || prev?.primaryUnitName,
      unitHierarchyIds: e.unitHierarchyIds || prev?.unitHierarchyIds,
      skills: e.skills?.length ? e.skills : prev?.skills || [],
      whatsappNumber: e.whatsappNumber || prev?.whatsappNumber || "",
      active: e.active,
      availabilityStatus: e.availabilityStatus || prev?.availabilityStatus || "AVAILABLE",
      currentOpenTaskCount: e.currentOpenTaskCount ?? prev?.currentOpenTaskCount ?? 0,
    });
  }

  const rules = orgRuleSnap.docs.map((d) => ({
    ...(d.data() as RoutingRuleDoc),
    ruleId: (d.data() as RoutingRuleDoc).ruleId || d.id,
  }));

  const integrationSettings = orgSettingsSnap.exists
    ? (orgSettingsSnap.data() as IntegrationSettingsDoc)
    : null;

  return {
    employees: Array.from(byUserId.values()),
    rules,
    integrationSettings,
  };
}

export function evaluateRoutingCandidates(params: {
  extraction: VoiceTaskExtraction;
  employees: NormalizedEmployee[];
  rules: RoutingRuleDoc[];
  globalAutoAssignMode: boolean;
}): RoutingRecommendation {
  const { extraction, employees, rules, globalAutoAssignMode } = params;

  const matchedRule = matchRoutingRule(extraction, rules);
  const effectiveDept = normalizeToken(extraction.department || matchedRule?.department || "");
  const effectiveDesig = normalizeToken(
    extraction.requiredDesignation || matchedRule?.requiredDesignation || ""
  );
  const effectiveSkills = Array.from(
    new Set([
      ...extraction.requiredSkills.map(normalizeToken).filter(Boolean),
      ...(matchedRule?.requiredSkills || []).map(normalizeToken).filter(Boolean),
    ])
  );
  const spokenName = normalizeToken(extraction.employeeNameMentioned);
  const maxWorkload = matchedRule?.maxOpenTasksThreshold ?? 8;
  const preferAvailableOnly = matchedRule?.preferAvailableOnly ?? true;
  const preferredSet = new Set(matchedRule?.preferredEmployeeIds || []);

  const activeEmployees = employees.filter((e) => e.active);
  const candidates: RoutingCandidate[] = [];

  for (const emp of activeEmployees) {
    const reasons: string[] = [];
    const warnings: string[] = [];
    let score = 0;

    if (spokenName) {
      const fullLower = normalizeToken(emp.fullName);
      const parts = fullLower.split(/\s+/).filter(Boolean);
      if (fullLower === spokenName) {
        score += 120;
        reasons.push("Exact spoken name match");
      } else if (fullLower.includes(spokenName) || parts.some((p) => p === spokenName)) {
        score += 90;
        reasons.push(`Matched spoken name "${extraction.employeeNameMentioned}"`);
      }
    }

    if (emp.availabilityStatus === "ON_LEAVE" || emp.availabilityStatus === "OFFLINE") {
      if (!spokenName || score < 80) {
        continue;
      }
      warnings.push(`Currently ${emp.availabilityStatus}`);
      score -= 30;
    } else if (emp.availabilityStatus === "AVAILABLE") {
      score += 20;
      reasons.push("Available");
    } else if (emp.availabilityStatus === "BUSY") {
      if (preferAvailableOnly && !spokenName) {
        score -= 10;
      }
      warnings.push("Marked BUSY");
    }

    if (preferredSet.has(emp.userId) || preferredSet.has(emp.employeeId)) {
      score += 40;
      reasons.push(`Preferred in rule "${matchedRule?.name}"`);
    }

    const empDept = normalizeToken(emp.department);
    if (effectiveDept && empDept === effectiveDept) {
      score += 35;
      reasons.push(`Department: ${emp.department}`);
    } else if (effectiveDept && matchedRule?.preferSameDepartment) {
      score -= 10;
    }

    const empDesig = normalizeToken(emp.designation);
    if (
      effectiveDesig &&
      empDesig &&
      (empDesig === effectiveDesig ||
        empDesig.includes(effectiveDesig) ||
        effectiveDesig.includes(empDesig))
    ) {
      score += 30;
      reasons.push(`Designation: ${emp.designation}`);
    }

    const empSkillsLower = emp.skills.map(normalizeToken);
    const matchedSkills = effectiveSkills.filter((sk) =>
      empSkillsLower.some((es) => es === sk || es.includes(sk) || sk.includes(es))
    );
    if (matchedSkills.length > 0) {
      score += matchedSkills.length * 20;
      reasons.push(`Skills: ${matchedSkills.join(", ")}`);
    }

    const openCount = emp.currentOpenTaskCount || 0;
    if (openCount >= maxWorkload) {
      score -= 25;
      warnings.push(`High open task load (${openCount}/${maxWorkload})`);
    } else {
      score += Math.max(0, 12 - openCount * 2);
      if (openCount <= 2) {
        reasons.push(`Low workload (${openCount} open)`);
      }
    }

    if (!emp.whatsappNumber) {
      warnings.push("Missing WhatsApp E.164 number");
      score -= 15;
    }

    if (score > 0 || (!effectiveDept && !spokenName && !effectiveDesig && effectiveSkills.length === 0)) {
      candidates.push({
        employeeId: emp.employeeId,
        userId: emp.userId,
        employeeCode: emp.employeeCode,
        fullName: emp.fullName,
        department: emp.department,
        designation: emp.designation,
        skills: emp.skills,
        whatsappNumber: emp.whatsappNumber,
        availabilityStatus: emp.availabilityStatus,
        currentOpenTaskCount: openCount,
        score,
        matchReasons: reasons,
        warnings,
      });
    }
  }

  candidates.sort((a, b) => {
    if (b.score !== a.score) return b.score - a.score;
    return a.currentOpenTaskCount - b.currentOpenTaskCount;
  });

  const top = candidates.slice(0, 8);
  const topScore = top[0]?.score ?? 0;
  const secondScore = top[1]?.score ?? 0;

  let needsClarification = Boolean(extraction.clarificationRequired);
  let clarificationReason = extraction.clarificationQuestion || "";

  if (top.length === 0) {
    needsClarification = true;
    clarificationReason =
      clarificationReason ||
      "No active eligible employee matched the spoken criteria. Please choose assignees manually.";
  } else if (spokenName && top.length > 1 && topScore - secondScore <= 15) {
    needsClarification = true;
    clarificationReason = `Multiple employees closely match "${extraction.employeeNameMentioned}". Please select the exact assignee.`;
  } else if (!spokenName && top.length > 1 && topScore - secondScore <= 5 && topScore < 60) {
    needsClarification = true;
    clarificationReason =
      clarificationReason ||
      "Multiple suitable employees are available. Please confirm assignee selection.";
  }

  const ruleAutoAssign = matchedRule ? matchedRule.autoAssignEnabled : true;
  const autoAssignEligible = Boolean(
    globalAutoAssignMode &&
      ruleAutoAssign &&
      !needsClarification &&
      top.length >= 1 &&
      top[0].warnings.length === 0 &&
      top[0].score >= 50 &&
      (top.length === 1 || topScore - secondScore >= 15)
  );

  const recommendedEmployeeIds =
    top.length > 0 && top[0].score >= 25 ? [top[0].userId] : [];

  return {
    candidates: top,
    recommendedEmployeeIds,
    autoAssignEligible,
    autoAssignReason: autoAssignEligible
      ? `Auto-assign ready: ${top[0].fullName} (${top[0].matchReasons.join(", ")})`
      : needsClarification
        ? clarificationReason
        : "Admin confirmation recommended before dispatch.",
    needsClarification,
    clarificationReason,
    matchedRuleId: matchedRule?.ruleId || null,
    matchedRuleName: matchedRule?.name || null,
  };
}
