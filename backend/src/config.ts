import { parseForwardUrls } from "./whatsapp/forwarder";
export type ProviderMode = "MOCK" | "LIVE";

export interface AppConfig {
  port: number;
  nodeEnv: string;
  googleCloudProject: string;
  firestoreDatabaseId: string;
  bootstrappedAdminEmail: string;
  requestedProviderMode: "auto" | "mock" | "live";
  effectiveProviderMode: ProviderMode;
  metaAccessToken: string;
  metaPhoneNumberId: string;
  metaBusinessAccountId: string;
  metaAppSecret: string;
  metaWebhookVerifyToken: string;
  metaGraphApiVersion: string;
  metaTemplateLanguage: string;
  publicBackendUrl: string;
  schedulerSharedSecret: string;
  geminiApiKey: string;
  geminiModel: string;
  speechLocation: string;
  speechModel: string;
  aiProviderMode: "auto" | "mock" | "live";
  enforceAppCheck: boolean;
  webhookAutoUpdateTasks: boolean;
  webhookForwardUrls: string[];
  unlinkedSenderAutoReply: boolean;
  clarificationAutoReply: boolean;
}

export interface CredentialStatus {
  hasAccessToken: boolean;
  hasPhoneNumberId: boolean;
  hasBusinessAccountId: boolean;
  hasAppSecret: boolean;
  hasWebhookVerifyToken: boolean;
  hasGeminiApiKey: boolean;
  allRequiredForLiveConfigured: boolean;
}

const DEFAULT_DATABASE_ID =
  "ai-studio-android-funschol-f6c3f9ae-ba0b-45c2-8f33-04696daabb9f";

export function loadConfig(env: NodeJS.ProcessEnv = process.env): AppConfig {
  const port = Number.parseInt(env.PORT || "8080", 10) || 8080;
  const nodeEnv = env.NODE_ENV || "development";
  const googleCloudProject = (env.GOOGLE_CLOUD_PROJECT || "task-manager-516610").trim();
  const firestoreDatabaseId = (
    env.FIRESTORE_DATABASE_ID || DEFAULT_DATABASE_ID
  ).trim();
  const bootstrappedAdminEmail = (
    env.BOOTSTRAPPED_ADMIN_EMAIL || "info@funscholar.com"
  ).trim();

  const rawMode = (env.WHATSAPP_PROVIDER_MODE || "auto").trim().toLowerCase();
  const requestedProviderMode: "auto" | "mock" | "live" =
    rawMode === "live" ? "live" : rawMode === "mock" ? "mock" : "auto";

  const metaAccessToken = (env.META_WHATSAPP_ACCESS_TOKEN || "").trim();
  const metaPhoneNumberId = (env.META_WHATSAPP_PHONE_NUMBER_ID || "").trim();
  const metaBusinessAccountId = (
    env.META_WHATSAPP_BUSINESS_ACCOUNT_ID || ""
  ).trim();
  const metaAppSecret = (env.META_APP_SECRET || "").trim();
  const metaWebhookVerifyToken = (
    env.META_WEBHOOK_VERIFY_TOKEN || ""
  ).trim();
  const metaGraphApiVersion = (
    env.META_GRAPH_API_VERSION || "v23.0"
  ).trim();
  const metaTemplateLanguage = (
    env.META_TEMPLATE_LANGUAGE || "en_US"
  ).trim();
  const publicBackendUrl = (env.PUBLIC_BACKEND_URL || "").trim();
  const schedulerSharedSecret = (env.SCHEDULER_SHARED_SECRET || "").trim();

  const geminiApiKey = (env.GEMINI_API_KEY || "").trim();
  const geminiModel = (env.GEMINI_MODEL || "gemini-2.5-flash").trim();
  const speechLocation = (env.SPEECH_LOCATION || "global").trim();
  const speechModel = (env.SPEECH_MODEL || "long").trim();
  const rawAiMode = (env.AI_PROVIDER_MODE || "auto").trim().toLowerCase();
  const aiProviderMode: "auto" | "mock" | "live" =
    rawAiMode === "live" ? "live" : rawAiMode === "mock" ? "mock" : "auto";
  const enforceAppCheck = (env.ENFORCE_APP_CHECK || "false").trim().toLowerCase() === "true";
  const webhookAutoUpdateTasks =
    (env.WHATSAPP_WEBHOOK_AUTO_UPDATE_TASKS || "false").trim().toLowerCase() === "true";

  // Optional: re-post verified webhook events to other systems sharing this number (comma-separated https URLs)
  const webhookForwardUrls = parseForwardUrls(env.WEBHOOK_FORWARD_URLS);
  // Set to "false" when the number is shared, so people who belong to the other system are not told they are unknown
  const unlinkedSenderAutoReply =
    (env.UNLINKED_SENDER_AUTOREPLY || "true").trim().toLowerCase() !== "false";
  // Set to "false" when the number is shared, so free-text replies meant for the other system don't get a "specify a command" message
  const clarificationAutoReply =
    (env.CLARIFICATION_AUTOREPLY || "true").trim().toLowerCase() !== "false";

  const hasLiveCreds = Boolean(
    metaAccessToken &&
      metaPhoneNumberId &&
      metaAppSecret &&
      metaWebhookVerifyToken
  );

  if (requestedProviderMode === "live" && !hasLiveCreds) {
    throw new Error(
      "WHATSAPP_PROVIDER_MODE=live requires META_WHATSAPP_ACCESS_TOKEN, META_WHATSAPP_PHONE_NUMBER_ID, META_APP_SECRET, and META_WEBHOOK_VERIFY_TOKEN."
    );
  }

  const effectiveProviderMode: ProviderMode =
    requestedProviderMode === "mock"
      ? "MOCK"
      : hasLiveCreds
        ? "LIVE"
        : "MOCK";

  return {
    port,
    nodeEnv,
    googleCloudProject,
    firestoreDatabaseId,
    bootstrappedAdminEmail,
    requestedProviderMode,
    effectiveProviderMode,
    metaAccessToken,
    metaPhoneNumberId,
    metaBusinessAccountId,
    metaAppSecret,
    metaWebhookVerifyToken,
    metaGraphApiVersion,
    metaTemplateLanguage,
    publicBackendUrl,
    schedulerSharedSecret,
    geminiApiKey,
    geminiModel,
    speechLocation,
    speechModel,
    aiProviderMode,
    enforceAppCheck,
    webhookAutoUpdateTasks,
    webhookForwardUrls,
    unlinkedSenderAutoReply,
    clarificationAutoReply,
  };
}

export function getCredentialStatus(config: AppConfig): CredentialStatus {
  const hasAccessToken = config.metaAccessToken.length > 0;
  const hasPhoneNumberId = config.metaPhoneNumberId.length > 0;
  const hasBusinessAccountId = config.metaBusinessAccountId.length > 0;
  const hasAppSecret = config.metaAppSecret.length > 0;
  const hasWebhookVerifyToken = config.metaWebhookVerifyToken.length > 0;
  const hasGeminiApiKey = config.geminiApiKey.length > 0;
  return {
    hasAccessToken,
    hasPhoneNumberId,
    hasBusinessAccountId,
    hasAppSecret,
    hasWebhookVerifyToken,
    hasGeminiApiKey,
    allRequiredForLiveConfigured:
      hasAccessToken &&
      hasPhoneNumberId &&
      hasAppSecret &&
      hasWebhookVerifyToken,
  };
}
