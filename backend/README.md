# Funscholar Task Manager — WhatsApp Cloud API Backend

Secure, independently deployable **Node.js + TypeScript + Express + Firebase Admin SDK** microservice for integrating **Funscholar Task Manager** with the official **Meta WhatsApp Business Platform Cloud API** on **Google Cloud Run**.

## Architecture Principles

1. **Zero Meta Credentials in Android APK:** The Android application never calls `graph.facebook.com` and never accesses any Meta tokens, App Secrets, or webhook verification tokens. All Meta credentials live in **Google Cloud Secret Manager** and are injected into Cloud Run as server-side environment variables.
2. **Firebase Admin SDK + Named Firestore Database:** Targets the named Firestore database (`ai-studio-android-funschol-f6c3f9ae-ba0b-45c2-8f33-04696daabb9f` by default) and enforces Firebase ID token + RBAC verification on every `/api/*` endpoint.
3. **MOCK vs LIVE Provider:**
   - Runs in `MOCK` mode by default when Meta credentials are not configured (`MOCK_QUEUED` logs, zero fabricated live delivery claims).
   - Activates `LIVE` mode automatically (or via `WHATSAPP_PROVIDER_MODE=live`) when `META_WHATSAPP_ACCESS_TOKEN`, `META_WHATSAPP_PHONE_NUMBER_ID`, `META_APP_SECRET`, and `META_WEBHOOK_VERIFY_TOKEN` are supplied.
4. **Strict Security & 24-Hour Customer Service Window:**
   - Verifies Meta webhook requests via `X-Hub-Signature-256` (HMAC-SHA256) against raw request bytes.
   - Deduplicates webhook events using WhatsApp message IDs (`wamid`) stored in `/whatsappWebhookEvents/{id}` (client SDK access denied in `firestore.rules`).
   - Matches employees strictly by normalized E.164 WhatsApp number or Meta Business-Scoped User ID (`bsuid`)—never display names.
   - Tracks `lastWhatsappInboundAt` per user to enforce Meta's 24-hour customer service window (approved templates outside 24h; interactive quick-reply buttons or text inside 24h).
   - Never auto-approves completed tasks; `DONE <TASK_ID>` sets `COMPLETION_SUBMITTED` and notifies the reporting manager.

## Local Development & Testing

```bash
cd backend
npm install
npm run typecheck
FIRESTORE_EMULATOR_HOST=127.0.0.1:8085 npm test
```

## Documentation Index

- [REST & Webhook API Specification](./docs/API.md)
- [Environment Variables & Secret Manager](./docs/ENVIRONMENT.md)
- [Cloud Run & Cloud Scheduler Deployment Guide](./docs/DEPLOYMENT.md)
- [Meta WhatsApp Setup & Message Templates](./docs/WHATSAPP_SETUP.md)


## Webhook smoke test (no real WhatsApp traffic)

Verifies handshake, signature rejection, signed inbound message handling and wamid de-duplication against local or deployed backends:

```bash
BACKEND_URL=https://<cloud-run-url> META_APP_SECRET=... META_WEBHOOK_VERIFY_TOKEN=... \
FROM_PHONE=919876543210 TASK_CODE=TSK-1234 COMMAND=DONE node scripts/webhook-smoke.mjs
```

The final line reports whether the backend is in `CAPTURE_ONLY` (replies are logged but do not change task status) or `AUTO_UPDATE_TASKS`. Set `WHATSAPP_WEBHOOK_AUTO_UPDATE_TASKS=true` on Cloud Run for replies to update tasks.
