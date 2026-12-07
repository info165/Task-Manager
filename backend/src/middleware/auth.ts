import { NextFunction, Request, Response } from "express";
import { AppConfig } from "../config";
import { FirebaseServices } from "../firebase";
import {
  DEFAULT_ORGANIZATION_ID,
  DEFAULT_ORGANIZATION_NAME,
  OrganizationMembershipDoc,
  TenantRole,
  UserDoc,
  UserRole,
  normalizeTenantRole,
  tenantRoleToLegacyRole,
} from "../types";
import { timingSafeTokenEqual } from "../whatsapp/provider";

export interface AuthContext {
  uid: string;
  email: string;
  role: UserRole;
  tenantRole: TenantRole;
  isPlatformSuperAdmin: boolean;
  organizationId: string | null;
  organizationName: string | null;
  membership: OrganizationMembershipDoc | null;
  profile: UserDoc;
}

declare global {
  namespace Express {
    interface Request {
      authContext?: AuthContext;
    }
  }
}

const SAFE_ORG_ID_REGEX = /^[a-zA-Z0-9_-]{2,128}$/;

export function createFirebaseAuthMiddleware(
  config: AppConfig,
  firebase: FirebaseServices
) {
  return async (req: Request, res: Response, next: NextFunction): Promise<void> => {
    try {
      if (config.enforceAppCheck) {
        const appCheckToken = (req.header("x-firebase-appcheck") || "").trim();
        if (!appCheckToken) {
          res.status(401).json({ error: "Missing Firebase App Check token." });
          return;
        }
        try {
          await firebase.appCheck.verifyToken(appCheckToken);
        } catch {
          res.status(401).json({ error: "Invalid Firebase App Check token." });
          return;
        }
      }

      const authHeader = req.header("authorization") || "";
      if (!authHeader.startsWith("Bearer ")) {
        res.status(401).json({ error: "Missing Bearer ID token." });
        return;
      }
      const idToken = authHeader.slice("Bearer ".length).trim();
      if (!idToken) {
        res.status(401).json({ error: "Empty Bearer ID token." });
        return;
      }

      const decoded = await firebase.auth.verifyIdToken(idToken);
      const uid = decoded.uid;
      const email = (decoded.email || "").trim();
      const isBootstrappedAdmin =
        decoded.email_verified === true &&
        email.toLowerCase() === config.bootstrappedAdminEmail.toLowerCase();

      const userSnap = await firebase.db.collection("users").doc(uid).get();
      const hasExistingProfile = userSnap.exists;

      const profile: UserDoc = hasExistingProfile
        ? (userSnap.data() as UserDoc)
        : ({
            userId: uid,
            name: decoded.name || (isBootstrappedAdmin ? "Funscholar Admin" : email || "User"),
            email,
            mobileNumber: "",
            whatsappNumber: "",
            accountStatus: "ACTIVE",
            activeOrganizationId: isBootstrappedAdmin ? DEFAULT_ORGANIZATION_ID : "",
            organizationIds: isBootstrappedAdmin ? [DEFAULT_ORGANIZATION_ID] : [],
            isPlatformSuperAdmin: false,
            department: isBootstrappedAdmin ? "Management" : "Operations",
            role: isBootstrappedAdmin ? "ADMIN" : "EMPLOYEE",
            tenantRole: isBootstrappedAdmin ? "ORGANIZATION_OWNER" : "EMPLOYEE",
            reportingManagerId: "",
            reportingManagerName: "",
            managerUids: [],
            teamIds: [],
            active: true,
            notificationsEnabled: true,
            createdBy: uid,
          } as UserDoc);

      if (hasExistingProfile && !profile.active && !isBootstrappedAdmin) {
        res.status(403).json({ error: "Account is deactivated." });
        return;
      }

      const isPlatformSuperAdmin = Boolean(profile.isPlatformSuperAdmin);

      // Determine requested organizationId strictly from server-verified memberships
      const headerOrgId = (req.header("x-organization-id") || "").trim();
      if (headerOrgId && !SAFE_ORG_ID_REGEX.test(headerOrgId)) {
        res.status(400).json({ error: "Invalid X-Organization-Id header." });
        return;
      }

      let candidateOrgId =
        headerOrgId ||
        (profile.activeOrganizationId || "").trim() ||
        (Array.isArray(profile.organizationIds) && profile.organizationIds[0]) ||
        "";

      if (!candidateOrgId && (isBootstrappedAdmin || hasExistingProfile)) {
        // Backward compatibility: legacy users seeded without activeOrganizationId resolve to org_funscholar
        candidateOrgId = DEFAULT_ORGANIZATION_ID;
      }

      let membership: OrganizationMembershipDoc | null = null;
      let resolvedOrgId: string | null = null;
      let resolvedOrgName: string | null = null;

      if (candidateOrgId) {
        const memId = `${candidateOrgId}_${uid}`;
        const memSnap = await firebase.db
          .collection("organizationMemberships")
          .doc(memId)
          .get();

        if (memSnap.exists) {
          const m = memSnap.data() as OrganizationMembershipDoc;
          if (!m.active && !isBootstrappedAdmin && !isPlatformSuperAdmin) {
            res.status(403).json({ error: "Organization membership is deactivated." });
            return;
          }
          membership = m;
          resolvedOrgId = m.organizationId;
          resolvedOrgName = m.organizationName || m.organizationId;
        } else if (headerOrgId && !isBootstrappedAdmin && !isPlatformSuperAdmin) {
          // Strict cross-tenant denial: user explicitly requested an org they do not belong to
          res.status(403).json({
            error: "Access denied: you are not a member of the requested organization.",
          });
          return;
        } else if (
          candidateOrgId === DEFAULT_ORGANIZATION_ID &&
          (isBootstrappedAdmin || hasExistingProfile)
        ) {
          // Transition compatibility when legacy root user doc exists for org_funscholar prior to migration
          resolvedOrgId = DEFAULT_ORGANIZATION_ID;
          resolvedOrgName = DEFAULT_ORGANIZATION_NAME;
        }
      }

      const tenantRole: TenantRole = isPlatformSuperAdmin
        ? "PLATFORM_SUPER_ADMIN"
        : isBootstrappedAdmin && (!resolvedOrgId || resolvedOrgId === DEFAULT_ORGANIZATION_ID)
          ? "ORGANIZATION_OWNER"
          : membership
            ? normalizeTenantRole(membership.role, false)
            : normalizeTenantRole(profile.tenantRole || profile.role, false);

      const effectiveLegacyRole: UserRole = tenantRoleToLegacyRole(tenantRole);

      req.authContext = {
        uid,
        email,
        role: effectiveLegacyRole,
        tenantRole,
        isPlatformSuperAdmin,
        organizationId: resolvedOrgId,
        organizationName: resolvedOrgName,
        membership,
        profile: {
          ...profile,
          userId: uid,
          email: profile.email || email,
          role: effectiveLegacyRole,
          tenantRole,
          department: membership?.department || profile.department || "Operations",
        },
      };
      next();
    } catch {
      res.status(401).json({ error: "Invalid or expired Firebase ID token." });
    }
  };
}

export function requireTenantMembership() {
  return (req: Request, res: Response, next: NextFunction): void => {
    const ctx = req.authContext;
    if (!ctx) {
      res.status(401).json({ error: "Unauthenticated." });
      return;
    }
    if (!ctx.organizationId) {
      res.status(403).json({
        error: "No active organization membership. Create or join an organization first.",
        code: "ORGANIZATION_REQUIRED",
      });
      return;
    }
    next();
  };
}

export function requireRole(...allowedRoles: Array<UserRole | TenantRole>) {
  return (req: Request, res: Response, next: NextFunction): void => {
    const ctx = req.authContext;
    if (!ctx) {
      res.status(401).json({ error: "Unauthenticated." });
      return;
    }
    if (ctx.isPlatformSuperAdmin) {
      next();
      return;
    }
    const matchesLegacy = allowedRoles.includes(ctx.role);
    const matchesTenant = allowedRoles.includes(ctx.tenantRole);
    if (!matchesLegacy && !matchesTenant) {
      res.status(403).json({
        error: `Access denied. Required role: ${allowedRoles.join(" or ")}.`,
      });
      return;
    }
    next();
  };
}

export function createSchedulerAuthMiddleware(config: AppConfig) {
  return (req: Request, res: Response, next: NextFunction): void => {
    const providedSecret = (req.header("x-scheduler-secret") || "").trim();
    if (!config.schedulerSharedSecret) {
      res.status(503).json({
        error: "Scheduler endpoint is disabled because SCHEDULER_SHARED_SECRET is not configured.",
      });
      return;
    }
    if (!timingSafeTokenEqual(providedSecret, config.schedulerSharedSecret)) {
      res.status(401).json({ error: "Unauthorized scheduler request." });
      return;
    }
    next();
  };
}
