import { App, applicationDefault, getApps, initializeApp } from "firebase-admin/app";
import { AppCheck, getAppCheck } from "firebase-admin/app-check";
import { Auth, getAuth } from "firebase-admin/auth";
import { Firestore, getFirestore } from "firebase-admin/firestore";
import { Messaging, getMessaging } from "firebase-admin/messaging";
import { AppConfig } from "./config";

export interface FirebaseServices {
  app: App;
  db: Firestore;
  auth: Auth;
  messaging: Messaging;
  appCheck: AppCheck;
}

export interface FirestoreDiagnostics {
  projectId: string;
  firestoreDatabaseId: string;
  connected: boolean;
  emulatorHost: string | null;
  serviceAccountEmail: string | null;
  error: string | null;
}

export function initFirebaseServices(config: AppConfig): FirebaseServices {
  const existing = getApps();
  const app =
    existing.length > 0
      ? existing[0]
      : initializeApp(
          process.env.FIRESTORE_EMULATOR_HOST
            ? { projectId: config.googleCloudProject }
            : {
                credential: applicationDefault(),
                projectId: config.googleCloudProject,
              }
        );

  const db = getFirestore(app, config.firestoreDatabaseId);
  db.settings({ ignoreUndefinedProperties: true });

  return {
    app,
    db,
    auth: getAuth(app),
    messaging: getMessaging(app),
    appCheck: getAppCheck(app),
  };
}

async function resolveRuntimeServiceAccountEmail(): Promise<string | null> {
  if (process.env.FIRESTORE_EMULATOR_HOST) {
    return "emulator-local@demo.local";
  }
  if (process.env.K_SERVICE) {
    // Cloud Run metadata server exposes only non-secret identity email
    try {
      const controller = new AbortController();
      const timeout = setTimeout(() => controller.abort(), 800);
      const res = await fetch(
        "http://metadata.google.internal/computeMetadata/v1/instance/service-accounts/default/email",
        {
          headers: { "Metadata-Flavor": "Google" },
          signal: controller.signal,
        }
      );
      clearTimeout(timeout);
      if (res.ok) {
        const text = (await res.text()).trim();
        if (text) return text;
      }
    } catch {
      // Metadata server unreachable outside GCP
    }
  }
  return null;
}

export async function verifyFirestoreDiagnostics(
  firebase: FirebaseServices,
  config: AppConfig
): Promise<FirestoreDiagnostics> {
  const emulatorHost = process.env.FIRESTORE_EMULATOR_HOST || null;
  const serviceAccountEmail = await resolveRuntimeServiceAccountEmail();
  try {
    await firebase.db.collection("organizations").limit(1).get();
    return {
      projectId: config.googleCloudProject,
      firestoreDatabaseId: config.firestoreDatabaseId,
      connected: true,
      emulatorHost,
      serviceAccountEmail,
      error: null,
    };
  } catch (err) {
    return {
      projectId: config.googleCloudProject,
      firestoreDatabaseId: config.firestoreDatabaseId,
      connected: false,
      emulatorHost,
      serviceAccountEmail,
      error: err instanceof Error ? err.message : "Firestore connection check failed.",
    };
  }
}
