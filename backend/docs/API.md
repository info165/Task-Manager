# Backend API & Webhook Reference

Base URL: `https://<your-cloud-run-service>.run.app`

## 1. Public Endpoints

### `GET /health`
Liveness check. Returns non-sensitive runtime status (`providerMode`: `"MOCK"` or `"LIVE"`).

### `GET /api/whatsapp/health`
Public rate-limited WhatsApp Cloud API, Webhook & Firebase health endpoint (returns zero tokens/secrets or PII).
- Returns `backendStatus`, `firebaseStatus` (`"CONNECTED"` or `"ERROR"`), `webhookStatus` (`"NOT_CONFIGURED"` | `"AWAITING_VERIFICATION"` | `"CONNECTED"`), `webhookVerified`, `webhookProcessingMode` (`"CAPTURE_ONLY"` when `WHATSAPP_WEBHOOK_AUTO_UPDATE_TASKS=false` or `"AUTO_UPDATE_TASKS"` when `true`), `providerMode`, `connectionStatus`, `lastWebhookVerifiedAt`, `lastWebhookReceivedAt`, and credential readiness booleans.
- **Important:** `webhookStatus` and `connectionStatus` NEVER report `"CONNECTED"` until Meta's `GET /webhooks/whatsapp` verification handshake has actually succeeded.

### `GET /webhooks/whatsapp`
Meta Webhook verification handshake.
- Query params: `hub.mode=subscribe`, `hub.verify_token`, `hub.challenge`
- Compares `hub.verify_token` against `META_WEBHOOK_VERIFY_TOKEN` using timing-safe comparison.
- Records `systemSettings/whatsappConfig.webhookVerified = true` and returns `200 text/plain` with `hub.challenge`; otherwise returns `403`.

### `POST /webhooks/whatsapp`
Receives incoming Meta WhatsApp Cloud API webhook events:
- **Incoming WhatsApp text messages**
- **Interactive button responses** (`interactive.button_reply`, `interactive.list_reply`, `button`)
- **Message delivery statuses** (`sent`, `delivered`)
- **Failed message statuses** (`failed` with Meta error code/message)
- **Read receipts** (`read`)
- Header required: `X-Hub-Signature-256: sha256=<hex>` computed over the exact raw request bytes (`Buffer`) using `META_APP_SECRET`.
- Prevents duplicate processing via atomic Firestore document creation keyed by WhatsApp `wamid` (`whatsappWebhookEvents`).
- **Capture-only first-stage mode (default `WHATSAPP_WEBHOOK_AUTO_UPDATE_TASKS=false`):** Persists all received events in Firestore (`whatsappWebhookEvents`, `inboundWhatsAppEvents`, `whatsappMessages`) and returns HTTP 200 without modifying any task or assignment statuses or sending outbound replies.
- **Task automation mode (`WHATSAPP_WEBHOOK_AUTO_UPDATE_TASKS=true`):** Enables interactive commands/buttons and voice note task transitions:
  - `ACCEPT FS-2026-00001` -> updates assignment to `ACCEPTED`
  - `START FS-2026-00001` -> updates assignment to `IN_PROGRESS`
  - `DONE FS-2026-00001 [remarks]` -> updates assignment to `COMPLETION_SUBMITTED` and notifies reporting manager (never auto-approves)
  - `BLOCKED FS-2026-00001 [reason]` -> updates assignment to `BLOCKED` and notifies reporting manager
  - `HELP FS-2026-00001 [question]` -> returns task details, instructions, and interactive command buttons; notifies manager if question included
  - Quick-reply button payloads: `CMD:ACCEPT:FS-2026-00001`, `CMD:START:FS-2026-00001`, `CMD:DONE:FS-2026-00001`, `CMD:BLOCKED:FS-2026-00001`, `CMD:HELP:FS-2026-00001`.

---

## 2. Authenticated REST API (`/api/*`)

All `/api/*` routes require `Authorization: Bearer <FirebaseAuthIdToken>`.

### `GET /api/integrations/whatsapp/health`
- Roles: `ADMIN`, `MANAGER`
- Returns provider mode (`MOCK` or `LIVE`), credential readiness booleans (never values), and when `LIVE`, verifies connectivity with Meta Graph API `GET /{phone_number_id}`. Updates `systemSettings/whatsappConfig`.

### `POST /api/whatsapp/test-send`
- Roles: `ADMIN`
- Body: `{ "toPhoneE164": "+919876543210", "templateName": "hello_world", "languageCode": "en_US" }`
- Sends a real Meta Graph API message using the pre-approved `hello_world` template (never simulates delivery). Returns HTTP `503` if `LIVE` credentials are missing, `502` on Meta Graph API errors, or `200` with `{ ok: true, messageId, deliveryStatus }`.

### `POST /api/whatsapp/send-task`
- Roles: `ADMIN` or Manager managing `taskId`
- Body: `{ "taskId": "FS-2026-00001", "assignmentIds": ["FS-2026-00001_uid"] }`
- Dispatches real `task_assignment` WhatsApp Cloud API messages for the task (never simulates delivery) and returns `messageIds` and per-assignee `results`.

### `POST /api/integrations/whatsapp/test`
- Roles: `ADMIN`
- Body: `{ "toPhoneE164": "+919876543210", "taskCode": "FS-2026-00000" }`
- Dispatches a single test template via the active provider (`MOCK` or `LIVE`) and logs to `whatsappMessages`.

### `POST /api/tasks/:taskId/notify`
- Roles: `ADMIN` or Manager managing `:taskId`
- Body (optional): `{ "assignmentIds": ["FS-2026-00001_uid"] }`
- Sends `task_assignment` WhatsApp notifications (and optional FCM push) for all/selected assignees.

### `POST /api/tasks/:taskId/assignments/:assignmentId/remind`
- Roles: `ADMIN` or Manager of the assignment
- Sends `task_reminder` (or `overdue_task` if past deadline) to the assigned employee.

### `POST /api/tasks/:taskId/assignments/:assignmentId/review`
- Roles: `ADMIN` or Manager of the assignment
- Body: `{ "decision": "APPROVED" | "REJECTED", "reviewRemarks": "Verified" }`
- Updates assignment (and parent task when all assignees are approved), writes immutable `TaskEvent`, and notifies the employee via WhatsApp + FCM.

---

## 3. Cloud Scheduler Endpoint

### `POST /internal/scheduler/reminders`
- Header required: `X-Scheduler-Secret: <SCHEDULER_SHARED_SECRET>`
- Scans active assignments for `OVERDUE`, `PRE_DEADLINE` (<= 6h remaining), and `UNACCEPTED` (>= 4h unaccepted) conditions.
- Enforces anti-spam cooldown (`>= 12 hours` between reminders, maximum 3 automated reminders per assignment) and logs each run to `/reminderRuns/{runId}`.
