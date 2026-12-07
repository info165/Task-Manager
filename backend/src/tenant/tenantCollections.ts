import { CollectionReference, DocumentReference, Firestore } from "firebase-admin/firestore";
import { DEFAULT_ORGANIZATION_ID } from "../types";

export function orgDocRef(db: Firestore, organizationId: string): DocumentReference {
  return db.collection("organizations").doc(organizationId);
}

export function orgSubCollection(
  db: Firestore,
  organizationId: string,
  subCollection:
    | "members"
    | "employees"
    | "departments"
    | "orgUnits"
    | "teams"
    | "tasks"
    | "taskAssignments"
    | "taskEvents"
    | "routingRules"
    | "voiceTaskDrafts"
    | "whatsappConnections"
    | "settings"
): CollectionReference {
  return orgDocRef(db, organizationId).collection(subCollection);
}

export async function getOrgScopedTask(
  db: Firestore,
  organizationId: string,
  taskId: string
) {
  const scopedRef = orgSubCollection(db, organizationId, "tasks").doc(taskId);
  const scopedSnap = await scopedRef.get();
  if (scopedSnap.exists) {
    return { ref: scopedRef, snap: scopedSnap, isLegacyFallback: false };
  }
  if (organizationId === DEFAULT_ORGANIZATION_ID) {
    const legacyRef = db.collection("tasks").doc(taskId);
    const legacySnap = await legacyRef.get();
    if (legacySnap.exists) {
      return { ref: legacyRef, snap: legacySnap, isLegacyFallback: true };
    }
  }
  return { ref: scopedRef, snap: scopedSnap, isLegacyFallback: false };
}

export async function getOrgScopedAssignment(
  db: Firestore,
  organizationId: string,
  assignmentId: string
) {
  const scopedRef = orgSubCollection(db, organizationId, "taskAssignments").doc(assignmentId);
  const scopedSnap = await scopedRef.get();
  if (scopedSnap.exists) {
    return { ref: scopedRef, snap: scopedSnap, isLegacyFallback: false };
  }
  if (organizationId === DEFAULT_ORGANIZATION_ID) {
    const legacyRef = db.collection("taskAssignments").doc(assignmentId);
    const legacySnap = await legacyRef.get();
    if (legacySnap.exists) {
      return { ref: legacyRef, snap: legacySnap, isLegacyFallback: true };
    }
  }
  return { ref: scopedRef, snap: scopedSnap, isLegacyFallback: false };
}

export async function listOrgScopedAssignmentsForTask(
  db: Firestore,
  organizationId: string,
  taskId: string
) {
  const scopedSnap = await orgSubCollection(db, organizationId, "taskAssignments")
    .where("taskId", "==", taskId)
    .get();
  if (!scopedSnap.empty || organizationId !== DEFAULT_ORGANIZATION_ID) {
    return { docs: scopedSnap.docs, isLegacyFallback: false };
  }
  const legacySnap = await db
    .collection("taskAssignments")
    .where("taskId", "==", taskId)
    .get();
  return { docs: legacySnap.docs, isLegacyFallback: !legacySnap.empty };
}
