# Environment Variables & Google Cloud Secret Manager

Never place Meta WhatsApp credentials or `GEMINI_API_KEY` in Android source code, `google-services.json`, `.env.example`, Firestore documents, or container logs.

## Required Server-Side Secrets

| Variable | Secret Manager Name | Description |
| --- | --- | --- |
| `META_WHATSAPP_ACCESS_TOKEN` | `meta-whatsapp-access-token` | Permanent System User token from Meta Business Manager (`whatsapp_business_messaging`) |
| `META_WHATSAPP_PHONE_NUMBER_ID` | `meta-whatsapp-phone-number-id` | Numeric Phone Number ID from Meta WhatsApp Manager |
| `META_WHATSAPP_BUSINESS_ACCOUNT_ID` | `meta-whatsapp-waba-id` | WhatsApp Business Account (WABA) ID |
| `META_APP_SECRET` | `meta-app-secret` | Meta App Secret used to validate `X-Hub-Signature-256` HMAC-SHA256 webhook signatures |
| `META_WEBHOOK_VERIFY_TOKEN` | `meta-webhook-verify-token` | High-entropy random string configured in Meta Webhook settings |
| `META_GRAPH_API_VERSION` | Env var (`v23.0`) | Meta Graph API version (`v23.0`) |
| `GEMINI_API_KEY` | `gemini-api-key` | Server-side Gemini API key for voice task JSON extraction and WhatsApp intent classification |
| `SCHEDULER_SHARED_SECRET` | `funscholar-scheduler-secret` | High-entropy shared secret sent by Cloud Scheduler `X-Scheduler-Secret` header |

## Optional Runtime Env Vars

- `GOOGLE_CLOUD_PROJECT`: `task-manager-516610`
- `FIRESTORE_DATABASE_ID`: `ai-studio-android-funschol-f6c3f9ae-ba0b-45c2-8f33-04696daabb9f`
- `WHATSAPP_PROVIDER_MODE`: `auto` (default), `mock`, or `live`
- `AI_PROVIDER_MODE`: `auto` (default), `mock`, or `live`
- `GEMINI_MODEL`: `gemini-2.5-flash` (default)
- `SPEECH_LOCATION`: `global` (default; uses Google Cloud Speech-to-Text V2 via Cloud Run ADC)
- `SPEECH_MODEL`: `long` (default; supports `en-IN`, `hi-IN`, `bn-IN`)
- `ENFORCE_APP_CHECK`: `false` (default) or `true` in hardened production
- `WHATSAPP_WEBHOOK_AUTO_UPDATE_TASKS`: `false` (default first-stage capture-only mode — saves all webhook events in Firestore without changing task statuses) or `true` (enables automated task status transitions from WhatsApp)
- `META_TEMPLATE_LANGUAGE`: `en_US` (default)
- `BOOTSTRAPPED_ADMIN_EMAIL`: `info@funscholar.com`

## Creating Secrets in Google Cloud Secret Manager

```bash
export PROJECT_ID="task-manager-516610"

for SECRET in \
  meta-whatsapp-access-token \
  meta-whatsapp-phone-number-id \
  meta-whatsapp-waba-id \
  meta-app-secret \
  meta-webhook-verify-token \
  gemini-api-key \
  funscholar-scheduler-secret; do
  gcloud secrets create "$SECRET" --project="$PROJECT_ID" --replication-policy="automatic" || true
done

# Populate each secret (example — repeat for each secret)
printf '%s' "YOUR_PERMANENT_META_SYSTEM_USER_TOKEN" | \
  gcloud secrets versions add meta-whatsapp-access-token --project="$PROJECT_ID" --data-file=-
```
