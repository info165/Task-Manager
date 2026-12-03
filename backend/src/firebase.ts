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
