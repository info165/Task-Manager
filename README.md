# Funscholar Task Manager

Native Android enterprise task management application built with **Kotlin**, **Jetpack Compose (Material 3)**, **Firebase** (Auth, Cloud Firestore, Storage, Cloud Messaging), and a dedicated **Cloud Run Node.js / TypeScript** microservice for **AI-Powered Voice Task Creation (Speech-to-Text V2 + Gemini)**, **Intelligent Routing Rules**, and official **Meta WhatsApp Business Platform Cloud API** integration.

> **Security Boundary:** The Android APK is the master task UI & Firestore client and **never** calls Meta Graph API, Google Cloud Speech-to-Text V2, or Gemini directly, and **never** stores any Meta credentials (`META_WHATSAPP_ACCESS_TOKEN`, `META_APP_SECRET`, `META_WEBHOOK_VERIFY_TOKEN`, etc.) or `GEMINI_API_KEY`. All WhatsApp Cloud API calls, webhook verification, ASR audio transcoding (`ffmpeg`), Speech-to-Text V2 recognition, Gemini extraction/intent classification, and routing execution execute exclusively inside `/backend` on Google Cloud Run.

---

## Architecture Overview

```
+-------------------------------+        Firebase Auth ID Token         +----------------------------------------+
|   Android App (Kotlin / M3)   | ------------------------------------> |  Cloud Run Backend (/backend)          |
|  - Google Sign-In (CredMgr)   |   HTTPS (/api/*, multipart audio)     |  - Express + TypeScript + ffmpeg       |
|  - SPEAK & ASSIGN TASK (ASR)  |                                       |  - Google Cloud Speech-to-Text V2      |
|  - MVVM + StateFlow           |                                       |  - Gemini AI (Secret Manager API Key)  |
|  - Firestore / Storage / FCM  |                                       |  - Intelligent Routing Engine          |
+-------------------------------+                                       +----------------------------------------+
               |                                                                    |            ^
               | Firebase SDK (Firestore Security Rules enforced)                   |            | HMAC-SHA256
               v                                                                    v            | Webhook
+-------------------------------+                                       +----------------------------------------+
|   Firebase Platform           | <------------------------------------ |  Meta WhatsApp Cloud API               |
|  - Named Firestore Database   |   Admin SDK (11 Collections)          |  - graph.facebook.com/v23.0            |
|  - Firebase Storage           |                                       |  - Templates, Buttons & Audio Notes    |
|  - Cloud Messaging (FCM)      |                                       +----------------------------------------+
+-------------------------------+
```

### User Roles & Access Control
- **`ADMIN`** (`info@funscholar.com` bootstrapped admin + promoted admins): Full management over employees (`employeeCode`, designation, skills, availability status, preferred speech language, WhatsApp consent), departments, teams, **SPEAK & ASSIGN TASK** AI voice workflows, **Admin Routing Rules**, global **AI Auto-Assign Mode** & **Require Manager Verification on Completion** toggles, manager approvals, overdue monitoring, and the 8-item **Integration Health Dashboard**.
- **`MANAGER`**: Manage owned teams, create/voice-assign tasks to team members, track progress, send manual reminders, approve or reject employee completion submissions (self-approval of own assignments is blocked), and view team performance.
- **`EMPLOYEE`**: View assigned tasks, deadlines, priorities, transcripts, and instructions; update task status; upload photo/document evidence via Android Photo Picker; submit completion reports; and respond via WhatsApp (buttons, structured commands, natural language in English/Hindi/Bengali, or WhatsApp voice notes).

---

## Firestore Collections (11 Collections)

1. `users` — Auth-bound role & extended profile (`employeeCode`, `designation`, `skills`, `availabilityStatus`, `currentOpenTaskCount`, `preferredLanguage`, `whatsappNotificationConsent`, `whatsappBsuid`).
2. `employees` — Mirror directory synced for routing & department filtering.
3. `departments` — Normalized department documents alongside `systemSettings/departments`.
4. `teams` — Teams and member lists.
5. `tasks` — Master task documents (`FS-YYYY-NNNNN`, voice transcript, required designation/skills, location, completion evidence requirement, deadline, viewer ACL).
6. `taskAssignments` — Per-employee assignment records (supports `ASSIGNED`, `ACCEPTED`, `DECLINED`, `IN_PROGRESS`, `BLOCKED`, `COMPLETION_SUBMITTED`, `COMPLETED`, `APPROVED`, `REJECTED`, `CANCELLED`, plus `completionTranscript`, `lastOutgoingMessageId`).
7. `taskEvents` — Append-only timeline audit trail per task/assignment.
8. `whatsappMessages` — Outbound & inbound WhatsApp logs including `aiIntent` and voice `transcription`.
9. `inboundWhatsAppEvents` — Server-side inbound audit log (blocked from client access).
10. `routingRules` — Admin-configured department, designation, skill, preferred employee, and workload threshold rules.
11. `integrationSettings` (`integrationSettings/global`) & `systemSettings` — Global automation policy (`autoAssignMode`, `requireManagerVerificationForCompletion`), health snapshot fields (`firebaseStatus`, `whatsappStatus`, `webhookStatus`, `asrStatus`, `geminiStatus`, `failedMessageCount`), `whatsappWebhookEvents` (idempotency), `reminderRuns`, and `voiceTaskDrafts`.

---

## 1. Android Application Setup

### Prerequisites
- **JDK 17+** (Android `compileOptions` targets Java 11 bytecode; AGP requires JDK 17+)
- **Android SDK** (`compileSdk = 36`, `minSdk = 24`, `targetSdk = 36`)
- **Gradle** (`gradle` installed in PATH; Gradle version configured in `gradle/wrapper/gradle-wrapper.properties`)

### Build & Configuration Notes
1. **Application ID & Namespace:**
   - `applicationId`: `com.aistudio.funscholar.tmvkqr`
   - `namespace`: `com.example`
2. **Permissions & Zero Secrets in APK:**
   - `RECORD_AUDIO` runtime permission is requested only when tapping **SPEAK & ASSIGN TASK** (with text fallback if denied or no mic).
   - Photo/document evidence uses the zero-permission Android Photo Picker (`ActivityResultContracts.PickVisualMedia`).
   - Do **not** add Meta WhatsApp credentials or `GEMINI_API_KEY` to `.env`, `.env.example`, `strings.xml`, `BuildConfig`, or `app/build.gradle.kts`.
   - `android:allowBackup="false"` protects enterprise session state.
3. **Google Sign-In Setup:**
   - Debug signing SHA-1/SHA-256 certificates are registered in Firebase via `app/google-services.json`.
   - For release builds, register your upload/release keystore SHA-1 and SHA-256 in **Firebase Console -> Project Settings -> Your Android App** and regenerate `google-services.json`.
4. **Compile Locally:**
   ```bash
   gradle :app:assembleDebug
   ```

---

## 2. Firebase Configuration

- **GCP / Firebase Project ID:** `task-manager-516610`
- **Named Firestore Database ID:** `ai-studio-android-funschol-f6c3f9ae-ba0b-45c2-8f33-04696daabb9f` (configured in `app/src/main/res/values/firebase_applet_config.xml` and backend env `FIRESTORE_DATABASE_ID`)
- **Bootstrapped Admin Email:** `info@funscholar.com`

### Manual Firebase Console Steps (If Provisioning a New Project)
1. **Authentication:** Enable **Google** sign-in provider in Firebase Authentication.
2. **Cloud Firestore:** Create the named Firestore database and deploy `/firestore.rules`:
   ```bash
   firebase deploy --only firestore:rules --project task-manager-516610
   ```
3. **Firebase Storage (Optional Evidence Uploads):** Enable Firebase Storage for `task_evidence/{taskId}/{assignmentId}/...`.
4. **Firebase Cloud Messaging (Optional Push Alerts):** Enable Cloud Messaging API in GCP; `FunscholarMessagingService` stores device FCM tokens on `/users/{uid}.fcmToken`.

---

## 3. Secret Manager & AI Speech Configuration

Store all Meta WhatsApp, Gemini AI, and Scheduler secrets in **Google Cloud Secret Manager**—never in `.env.example`, client code, or Firestore documents.

```bash
export PROJECT_ID="task-manager-516610"

gcloud services enable \
  secretmanager.googleapis.com \
  speech.googleapis.com \
  --project="$PROJECT_ID"

for SECRET in \
  meta-whatsapp-access-token \
  meta-whatsapp-phone-number-id \
  meta-whatsapp-waba-id \
  meta-app-secret \
  meta-webhook-verify-token \
  funscholar-scheduler-secret \
  gemini-api-key; do
  gcloud secrets create "$SECRET" --project="$PROJECT_ID" --replication-policy="automatic" || true
done
```

Add each secret version:
```bash
printf '%s' "<META_SYSTEM_USER_TOKEN>" | gcloud secrets versions add meta-whatsapp-access-token --project="$PROJECT_ID" --data-file=-
printf '%s' "<PHONE_NUMBER_ID>"         | gcloud secrets versions add meta-whatsapp-phone-number-id --project="$PROJECT_ID" --data-file=-
printf '%s' "<WABA_ID>"                 | gcloud secrets versions add meta-whatsapp-waba-id --project="$PROJECT_ID" --data-file=-
printf '%s' "<META_APP_SECRET>"         | gcloud secrets versions add meta-app-secret --project="$PROJECT_ID" --data-file=-
printf '%s' "<RANDOM_VERIFY_TOKEN>"     | gcloud secrets versions add meta-webhook-verify-token --project="$PROJECT_ID" --data-file=-
printf '%s' "<RANDOM_SCHEDULER_SECRET>" | gcloud secrets versions add funscholar-scheduler-secret --project="$PROJECT_ID" --data-file=-
printf '%s' "<GEMINI_API_KEY>"          | gcloud secrets versions add gemini-api-key --project="$PROJECT_ID" --data-file=-
```

| Environment Variable | Secret Manager / Config | Purpose |
| --- | --- | --- |
| `META_WHATSAPP_ACCESS_TOKEN` | `meta-whatsapp-access-token` | Permanent Meta System User token (`whatsapp_business_messaging`) |
| `META_WHATSAPP_PHONE_NUMBER_ID` | `meta-whatsapp-phone-number-id` | Numeric WhatsApp Business Phone Number ID |
| `META_WHATSAPP_BUSINESS_ACCOUNT_ID` | `meta-whatsapp-waba-id` | WhatsApp Business Account ID |
| `META_APP_SECRET` | `meta-app-secret` | Validates `X-Hub-Signature-256` raw-body HMAC signatures |
| `META_WEBHOOK_VERIFY_TOKEN` | `meta-webhook-verify-token` | Validates `GET /webhooks/whatsapp` challenge handshake |
| `META_GRAPH_API_VERSION` | Env var (`v23.0`) | Meta Graph API version |
| `WHATSAPP_WEBHOOK_AUTO_UPDATE_TASKS` | Env var (`false`) | `false` = capture-only webhook persistence (no task status mutation); `true` = automate task status transitions |
| `SCHEDULER_SHARED_SECRET` | `funscholar-scheduler-secret` | Authorizes `POST /internal/scheduler/reminders` |
| `GEMINI_API_KEY` | `gemini-api-key` | Server-side Gemini voice extraction & multilingual WhatsApp intent |
| `GEMINI_MODEL` | Env var (`gemini-2.5-flash`) | Gemini model ID |
| `SPEECH_LOCATION` | Env var (`global`) | Google Cloud Speech-to-Text V2 recognizer location (`en-IN`, `hi-IN`, `bn-IN`) |
| `SPEECH_MODEL` | Env var (`long`) | Google Cloud Speech-to-Text V2 model |
| `AI_PROVIDER_MODE` | Env var (`auto` or `mock`) | Set `auto` in Cloud Run production; `mock` for offline test suites |

---

## 4. Cloud Run Deployment

`/backend/Dockerfile` bundles `node:20-slim` and installs **`ffmpeg`** so inbound Android `.m4a` and WhatsApp `.ogg`/`.opus` voice notes are safely transcoded to 16kHz mono PCM WAV (`pcm_s16le`) before Speech-to-Text V2 recognition.

### Service Account & IAM
```bash
export PROJECT_ID="task-manager-516610"
export REGION="asia-south1"
export SA_NAME="funscholar-wa-backend"
export SA_EMAIL="${SA_NAME}@${PROJECT_ID}.iam.gserviceaccount.com"

gcloud services enable \
  run.googleapis.com \
  cloudbuild.googleapis.com \
  cloudscheduler.googleapis.com \
  firestore.googleapis.com \
  speech.googleapis.com \
  --project="$PROJECT_ID"

gcloud iam service-accounts create "$SA_NAME" \
  --display-name="Funscholar WhatsApp Backend" \
  --project="$PROJECT_ID"

gcloud projects add-iam-policy-binding "$PROJECT_ID" --member="serviceAccount:${SA_EMAIL}" --role="roles/datastore.user"
gcloud projects add-iam-policy-binding "$PROJECT_ID" --member="serviceAccount:${SA_EMAIL}" --role="roles/firebaseauth.admin"
gcloud projects add-iam-policy-binding "$PROJECT_ID" --member="serviceAccount:${SA_EMAIL}" --role="roles/secretmanager.secretAccessor"
gcloud projects add-iam-policy-binding "$PROJECT_ID" --member="serviceAccount:${SA_EMAIL}" --role="roles/speech.client"
```

### Deploy Service
Run from `/backend`:
```bash
gcloud run deploy funscholar-whatsapp-backend \
  --source . \
  --region="$REGION" \
  --project="$PROJECT_ID" \
  --service-account="$SA_EMAIL" \
  --allow-unauthenticated \
  --set-env-vars="NODE_ENV=production,GOOGLE_CLOUD_PROJECT=${PROJECT_ID},FIRESTORE_DATABASE_ID=ai-studio-android-funschol-f6c3f9ae-ba0b-45c2-8f33-04696daabb9f,META_GRAPH_API_VERSION=v23.0,WHATSAPP_PROVIDER_MODE=auto,WHATSAPP_WEBHOOK_AUTO_UPDATE_TASKS=false,AI_PROVIDER_MODE=auto,GEMINI_MODEL=gemini-2.5-flash,SPEECH_LOCATION=global,SPEECH_MODEL=long,META_TEMPLATE_LANGUAGE=en_US,BOOTSTRAPPED_ADMIN_EMAIL=info@funscholar.com" \
  --set-secrets="META_WHATSAPP_ACCESS_TOKEN=meta-whatsapp-access-token:latest,META_WHATSAPP_PHONE_NUMBER_ID=meta-whatsapp-phone-number-id:latest,META_WHATSAPP_BUSINESS_ACCOUNT_ID=meta-whatsapp-waba-id:latest,META_APP_SECRET=meta-app-secret:latest,META_WEBHOOK_VERIFY_TOKEN=meta-webhook-verify-token:latest,SCHEDULER_SHARED_SECRET=funscholar-scheduler-secret:latest,GEMINI_API_KEY=gemini-api-key:latest"
```

### Hourly Overdue & Pre-Deadline Reminder Scheduler
```bash
export SERVICE_URL="https://<your-cloud-run-service-url>"
export SCHEDULER_SECRET="$(gcloud secrets versions access latest --secret=funscholar-scheduler-secret --project=$PROJECT_ID)"

gcloud scheduler jobs create http funscholar-task-reminders \
  --location="$REGION" \
  --schedule="0 * * * *" \
  --uri="${SERVICE_URL}/internal/scheduler/reminders" \
  --http-method=POST \
  --headers="X-Scheduler-Secret=${SCHEDULER_SECRET}" \
  --project="$PROJECT_ID"
```

---

## 5. Voice Task Creation, Routing Rules & WhatsApp Automation

### Voice Task Creation (`SPEAK & ASSIGN TASK`)
1. Admin taps **SPEAK & ASSIGN TASK**, chooses speech language (`en-IN`, `hi-IN`, or `bn-IN`), records audio (or enters fallback text), and uploads securely to `POST /api/voice-tasks/process`.
2. Backend converts audio to 16kHz mono WAV (`ffmpeg`), transcribes with Google Cloud Speech-to-Text V2, and runs server-side Gemini with current `Asia/Kolkata` date/time context. Gemini never fabricates missing deadlines or employee phone numbers.
3. **Routing Engine** evaluates active Firestore `employees` and Admin `routingRules` (availability gating, department/designation/skill match, open workload threshold, optional global `autoAssignMode`).
4. **Task Preview & Confirm Screen** lets Admin inspect the transcript, edit fields (`EDIT TASK`), adjust deadline/assignees/team, run `CONFIRM & ASSIGN`, or `CANCEL` the draft.

### WhatsApp Commands, Interactive Buttons & Voice Notes
- **Quick-Reply Buttons (`task_assignment` & session buttons):** Supports `YES`/`ACCEPT`, `NO`/`DECLINE` (prompts for decline reason & notifies manager), `IN PROGRESS`/`START`, `DONE`, `BLOCKED`, `HELP` using `CMD:<VERB>:<TASK_ID>` payloads or Meta `context.id` message-correlation.
- **Structured Commands:** `ACCEPT <TASK_ID>`, `DECLINE <TASK_ID> [reason]`, `START <TASK_ID>`, `DONE <TASK_ID> [remarks]`, `BLOCKED <TASK_ID> [reason]`, `HELP <TASK_ID> [question]`.
- **Natural-Language & WhatsApp Voice Notes (English / Hindi / Bengali):**
  - Inbound WhatsApp `audio` messages are downloaded from Meta Media API, transcoded via `ffmpeg`, transcribed with Speech-to-Text V2, and classified by Gemini (`"Kaam ho gaya."`, `"কাজ শেষ হয়েছে।"`, etc.).
  - Strict completion guardrail: ambiguous messages trigger clarification instead of falsely completing tasks; updates apply strictly to the sender's own assignments.
  - Depending on Admin policy toggle **`requireManagerVerificationForCompletion`**, WhatsApp completion updates either transition to `COMPLETION_SUBMITTED` for manager review (default) or directly to `COMPLETED`.

---

## 6. Meta WhatsApp API, Webhook & Template Setup

1. Create a **Business** app in [Meta for Developers](https://developers.facebook.com/) with **WhatsApp** enabled, generate a permanent System User Access Token (`whatsapp_business_messaging`, `whatsapp_business_management`), and configure Webhook Callback URL `https://<cloud-run-url>/webhooks/whatsapp` (field: `messages`).
2. Health & Verification Gating:
   - `GET /api/whatsapp/health` reports `backendStatus`, `firebaseStatus`, and `webhookStatus` (`AWAITING_VERIFICATION` until `GET /webhooks/whatsapp` succeeds, never `CONNECTED` prematurely) and never exposes Meta tokens or secrets.
   - `POST /webhooks/whatsapp` validates `X-Hub-Signature-256` against raw request bytes using `META_APP_SECRET`, deduplicates by WhatsApp `wamid`, and captures incoming text messages, interactive button responses, delivery statuses (`sent`, `delivered`), failed statuses (`failed`), and read receipts (`read`) in Firestore (`WHATSAPP_WEBHOOK_AUTO_UPDATE_TASKS=false` preserves task statuses without auto-mutating them).
3. Submit the four **UTILITY** templates in Meta WhatsApp Manager (`en_US`) documented in `/backend/docs/WHATSAPP_SETUP.md`:
   - `task_assignment` (quick-reply buttons: `YES`, `NO`, `IN PROGRESS`)
   - `task_reminder` (quick-reply buttons: `IN PROGRESS`, `DONE`)
   - `overdue_task` (quick-reply buttons: `IN PROGRESS`, `DONE`)
   - `completion_acknowledgement`

---

## 7. Testing Instructions

### Prerequisites
Start the local Firestore emulator (port `8085`):
```bash
firebase emulators:start --only firestore
```

### A. Firestore Security Rules Suite
```bash
FIRESTORE_EMULATOR_HOST=127.0.0.1:8085 node --test firestore.test.js
```
Verifies default deny, Admin/Manager/Employee RBAC, self-approval denial for managers, E.164 phone checks, task/assignment state boundaries, and lockdown of backend-only collections (`whatsappWebhookEvents`, `reminderRuns`, `inboundWhatsAppEvents`, `voiceTaskDrafts`).

### B. Backend Typecheck, Unit, Emulator Integration & Security Audit
```bash
cd backend
npm run typecheck
npm run build
FIRESTORE_EMULATOR_HOST=127.0.0.1:8085 npm test
npm audit --audit-level=high
```
Verifies webhook handshake, `X-Hub-Signature-256` HMAC rejection/acceptance, `wamid` idempotency, audio validation, Speech/Gemini mock extraction & multilingual intent classification, routing rules/availability/workload scoring, multipart upload -> confirm -> interactive `YES`/`NO`/`IN PROGRESS` -> `DECLINED`/WhatsApp voice note isolation, completion verification toggle, and 8-item Integration Health Dashboard endpoint.

### C. Android Build, Robolectric UI & Unit Tests
```bash
gradle :app:compileDebugKotlin
gradle :app:testDebugUnitTest
```
Verifies domain rules, E.164 normalization, `COMPLETED`/`DECLINED` status transitions, `BackendWhatsAppClient` multipart/confirm/health HTTP tests, zero Meta/Gemini secrets in `BuildConfig`, and Compose Robolectric UI rendering (`SPEAK & ASSIGN TASK`, `VoiceTaskConfirmScreen`, `RoutingRulesScreen`, and 8-item `Integration Health Dashboard`).

---

## 8. Production Deployment & Verification Checklist

1. Deploy Firestore rules (`firebase deploy --only firestore:rules --project task-manager-516610`).
2. Provision all 7 Google Cloud Secret Manager secrets (including `gemini-api-key`) and enable `speech.googleapis.com` + `roles/speech.client`.
3. Deploy `/backend` to Google Cloud Run and create the hourly Cloud Scheduler job (Section 4).
4. Configure and verify the Meta WhatsApp Webhook + subscribe to `messages`.
5. Submit and verify approval of all 4 Meta `UTILITY` templates (Section 6).
6. Sign into the Android app as Admin (`info@funscholar.com`), open **Settings & Integration Health**, save the HTTPS Cloud Run `Backend Service URL`, tap **Refresh Health** to verify all 8 integration health metrics, and run **Send Test WhatsApp Message**.
7. Verify live end-to-end audio recording on a physical Android device and live Meta Graph API delivery before announcing production rollout (local emulator/unit tests use deterministic test doubles for Speech-to-Text V2, Gemini API, and Meta Graph API).
