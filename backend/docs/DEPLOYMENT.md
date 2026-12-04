# Google Cloud Run & Cloud Scheduler Deployment Guide

## 1. Prerequisites

- Google Cloud project: `task-manager-516610`
- Enabled APIs:
  ```bash
  gcloud services enable \
    run.googleapis.com \
    cloudbuild.googleapis.com \
    secretmanager.googleapis.com \
    cloudscheduler.googleapis.com \
    firestore.googleapis.com \
    --project=task-manager-516610
  ```
- Secrets populated in Secret Manager (see `./ENVIRONMENT.md`).

## 2. Create Dedicated Service Account

```bash
export PROJECT_ID="task-manager-516610"
export REGION="asia-south1"
export SA_NAME="funscholar-wa-backend"
export SA_EMAIL="${SA_NAME}@${PROJECT_ID}.iam.gserviceaccount.com"

gcloud iam service-accounts create "$SA_NAME" \
  --display-name="Funscholar WhatsApp Cloud API Backend" \
  --project="$PROJECT_ID"

# Allow Firestore & Auth Admin SDK access
gcloud projects add-iam-policy-binding "$PROJECT_ID" \
  --member="serviceAccount:${SA_EMAIL}" \
  --role="roles/datastore.user"

gcloud projects add-iam-policy-binding "$PROJECT_ID" \
  --member="serviceAccount:${SA_EMAIL}" \
  --role="roles/firebaseauth.admin"

gcloud projects add-iam-policy-binding "$PROJECT_ID" \
  --member="serviceAccount:${SA_EMAIL}" \
  --role="roles/secretmanager.secretAccessor"
```

## 3. Deploy to Google Cloud Run

Upload or extract the `backend/` folder into Cloud Shell first, `cd` into it, and verify `Dockerfile` is present (`ls -la Dockerfile package.json`). Deploying from `~` or the Android project root triggers Buildpacks and will fail; when run inside `backend/`, Cloud Run prints `Building using Dockerfile`.

```bash
gcloud run deploy funscholar-whatsapp-backend \
  --source . \
  --region="$REGION" \
  --project="$PROJECT_ID" \
  --service-account="$SA_EMAIL" \
  --allow-unauthenticated \
  --set-env-vars="NODE_ENV=production,GOOGLE_CLOUD_PROJECT=${PROJECT_ID},FIRESTORE_DATABASE_ID=ai-studio-android-funschol-f6c3f9ae-ba0b-45c2-8f33-04696daabb9f,META_GRAPH_API_VERSION=v23.0,WHATSAPP_PROVIDER_MODE=auto,WHATSAPP_WEBHOOK_AUTO_UPDATE_TASKS=false,AI_PROVIDER_MODE=auto" \
  --set-secrets="META_WHATSAPP_ACCESS_TOKEN=meta-whatsapp-access-token:latest,META_WHATSAPP_PHONE_NUMBER_ID=meta-whatsapp-phone-number-id:latest,META_WHATSAPP_BUSINESS_ACCOUNT_ID=meta-whatsapp-waba-id:latest,META_APP_SECRET=meta-app-secret:latest,META_WEBHOOK_VERIFY_TOKEN=meta-webhook-verify-token:latest,SCHEDULER_SHARED_SECRET=funscholar-scheduler-secret:latest,GEMINI_API_KEY=gemini-api-key:latest"
```

Note the resulting Cloud Run URL (e.g. `https://funscholar-whatsapp-backend-xxxxxx-el.a.run.app`).

> **Note:** `--allow-unauthenticated` is required only so Meta's webhook servers and the Android app can reach the HTTP endpoints; every endpoint enforces its own cryptographic check (`X-Hub-Signature-256` on `/webhooks/whatsapp`, Firebase Auth ID token + RBAC on `/api/*`, and `X-Scheduler-Secret` on `/internal/scheduler/*`).
> Set `WHATSAPP_WEBHOOK_AUTO_UPDATE_TASKS=false` for the initial webhook capture integration so all incoming events/statuses are saved to Firestore without modifying task statuses yet. Set `WHATSAPP_WEBHOOK_AUTO_UPDATE_TASKS=true` once ready to activate WhatsApp-driven task status updates.

## 4. Verify Health & Meta Webhook Handshake

1. Check `/api/whatsapp/health` before Meta verification (`webhookStatus` must be `AWAITING_VERIFICATION`, never `CONNECTED`):
   ```bash
   export SERVICE_URL="https://funscholar-whatsapp-backend-xxxxxx-el.a.run.app"
   curl -sS "${SERVICE_URL}/api/whatsapp/health"
   ```
2. Configure the Meta App Dashboard Webhook Callback URL `${SERVICE_URL}/webhooks/whatsapp` with Verify Token from Secret Manager (`meta-webhook-verify-token`) and click **Verify and Save**, or test the handshake manually:
   ```bash
   export VERIFY_TOKEN="$(gcloud secrets versions access latest --secret=meta-webhook-verify-token --project=$PROJECT_ID)"
   curl -i "${SERVICE_URL}/webhooks/whatsapp?hub.mode=subscribe&hub.verify_token=${VERIFY_TOKEN}&hub.challenge=hello_meta_123"
   # Expect HTTP 200 and plain-text body: hello_meta_123
   ```
3. Re-check `/api/whatsapp/health` — `webhookStatus` and `webhookVerified` now report `CONNECTED` / `true`.

## 5. Configure Cloud Scheduler for Automated Reminders

```bash
export SCHEDULER_SECRET="$(gcloud secrets versions access latest --secret=funscholar-scheduler-secret --project=$PROJECT_ID)"

gcloud scheduler jobs create http funscholar-task-reminders \
  --location="$REGION" \
  --schedule="0 * * * *" \
  --uri="${SERVICE_URL}/internal/scheduler/reminders" \
  --http-method=POST \
  --headers="X-Scheduler-Secret=${SCHEDULER_SECRET}" \
  --project="$PROJECT_ID"
```

## 6. Connect the Android App

1. Open **Funscholar Task Manager** signed in as Admin (`info@funscholar.com`).
2. Go to **WhatsApp Settings**.
3. Enter **Backend Service URL**: `${SERVICE_URL}`
4. Enter **Webhook Callback URL**: `${SERVICE_URL}/webhooks/whatsapp`
5. Tap **Save Integration Settings**, then **Check Integration Health**.
6. Only once `providerMode == LIVE`, `webhookVerified == true`, and `connectionStatus == CONNECTED` should you run **Send Test WhatsApp Message**.
