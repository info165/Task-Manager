import { NextFunction, Request, Response } from "express";
import { AppConfig } from "../config";
import { FirebaseServices } from "../firebase";
import { UserDoc, UserRole } from "../types";
import { timingSafeTokenEqual } from "../whatsapp/provider";

export interface AuthContext {
  uid: string;
  email: string;
  role: UserRole;
  profile: UserDoc;
}

declare global {
  namespace Express {
    interface Request {
      authContext?: AuthContext;
    }
  }
}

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
      if (!userSnap.exists && !isBootstrappedAdmin) {
        res.status(403).json({ error: "User profile not provisioned." });
        return;
      }

      const profile = userSnap.exists
        ? (userSnap.data() as UserDoc)
        : ({
            userId: uid,
            name: decoded.name || "Admin",
            email,
            mobileNumber: "",
            whatsappNumber: "",
            department: "Management",
            role: "ADMIN",
            reportingManagerId: "",
            reportingManagerName: "",
            managerUids: [],
            teamIds: [],
            active: true,
            notificationsEnabled: true,
            createdBy: uid,
          } as UserDoc);

      if (!profile.active && !isBootstrappedAdmin) {
        res.status(403).json({ error: "Employee account is deactivated." });
        return;
      }

      const effectiveRole: UserRole = isBootstrappedAdmin ? "ADMIN" : profile.role;
      req.authContext = {
        uid,
        email,
        role: effectiveRole,
        profile,
      };
      next();
    } catch {
      res.status(401).json({ error: "Invalid or expired Firebase ID token." });
    }
  };
}

export function requireRole(...allowedRoles: UserRole[]) {
  return (req: Request, res: Response, next: NextFunction): void => {
    const ctx = req.authContext;
    if (!ctx) {
      res.status(401).json({ error: "Unauthenticated." });
      return;
    }
    if (!allowedRoles.includes(ctx.role)) {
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
