import crypto from "node:crypto";
import { AppConfig, ProviderMode, getCredentialStatus } from "../config";
import { MetaOutboundPayload } from "./templates";

export interface DispatchTarget {
  phoneE164?: string;
  bsuid?: string | null;
}

export interface DispatchResult {
  mode: ProviderMode;
  deliveryStatus: "MOCK_QUEUED" | "SENT" | "FAILED_CONFIG" | "FAILED_API";
  externalMessageId: string;
  errorMessage: string;
}

export interface HealthCheckResult {
  providerMode: ProviderMode;
  connected: boolean;
  status: string;
  details: string;
  credentials: ReturnType<typeof getCredentialStatus>;
  graphApiVersion: string;
  businessPhoneDisplay?: string;
  verifiedName?: string;
}

export interface DownloadedMediaResult {
  buffer: Buffer;
  mimeType: string;
}

export interface WhatsAppProvider {
  readonly mode: ProviderMode;
  sendMessage(
    target: DispatchTarget,
    payload: MetaOutboundPayload
  ): Promise<DispatchResult>;
  checkHealth(): Promise<HealthCheckResult>;
  downloadMedia?(mediaId: string): Promise<DownloadedMediaResult>;
}

/**
 * Verifies Meta Cloud API X-Hub-Signature-256 header against raw request Buffer.
 */
export function verifyMetaWebhookSignature(
  rawBody: Buffer,
  signatureHeader: string | undefined,
  appSecret: string
): boolean {
  if (!appSecret || !signatureHeader) return false;
  const trimmed = signatureHeader.trim();
  if (!trimmed.startsWith("sha256=")) return false;
  const providedHex = trimmed.slice("sha256=".length);
  if (!/^[a-fA-F0-9]{64}$/.test(providedHex)) return false;

  const expectedHex = crypto
    .createHmac("sha256", appSecret)
    .update(rawBody)
    .digest("hex");

  const providedBuf = Buffer.from(providedHex, "hex");
  const expectedBuf = Buffer.from(expectedHex, "hex");
  if (providedBuf.length !== expectedBuf.length) return false;

  return crypto.timingSafeEqual(providedBuf, expectedBuf);
}

export function timingSafeTokenEqual(a: string, b: string): boolean {
  if (!a || !b) return false;
  const aBuf = Buffer.from(a, "utf8");
  const bBuf = Buffer.from(b, "utf8");
  if (aBuf.length !== bBuf.length) return false;
  return crypto.timingSafeEqual(aBuf, bBuf);
}

export class MockWhatsAppProvider implements WhatsAppProvider {
  public readonly mode: ProviderMode = "MOCK";

  constructor(private readonly config: AppConfig) {}

  async sendMessage(
    target: DispatchTarget,
    _payload: MetaOutboundPayload
  ): Promise<DispatchResult> {
    if (!target.phoneE164 && !target.bsuid) {
      return {
        mode: "MOCK",
        deliveryStatus: "FAILED_CONFIG",
        externalMessageId: "",
        errorMessage: "Missing recipient E.164 WhatsApp number or BSUID.",
      };
    }

    const mockWamid = `mock_wamid_${crypto.randomUUID().replace(/-/g, "").slice(0, 16)}`;
    return {
      mode: "MOCK",
      deliveryStatus: "MOCK_QUEUED",
      externalMessageId: mockWamid,
      errorMessage:
        "MOCK mode active: Meta WhatsApp Cloud API credentials are not configured; message logged only.",
    };
  }

  async checkHealth(): Promise<HealthCheckResult> {
    const credentials = getCredentialStatus(this.config);
    return {
      providerMode: "MOCK",
      connected: false,
      status: "MOCK_MODE_ACTIVE",
      details:
        "Backend reachable, running in MOCK mode. Supply META_WHATSAPP_ACCESS_TOKEN, META_WHATSAPP_PHONE_NUMBER_ID, META_APP_SECRET, and META_WEBHOOK_VERIFY_TOKEN via Google Secret Manager to activate LIVE mode.",
      credentials,
      graphApiVersion: this.config.metaGraphApiVersion,
    };
  }

  async downloadMedia(_mediaId: string): Promise<DownloadedMediaResult> {
    throw new Error(
      "Cannot download WhatsApp media in MOCK mode without META_WHATSAPP_ACCESS_TOKEN."
    );
  }
}

export class MetaCloudWhatsAppProvider implements WhatsAppProvider {
  public readonly mode: ProviderMode = "LIVE";

  constructor(
    private readonly config: AppConfig,
    private readonly fetchFn: typeof fetch = fetch
  ) {}

  async sendMessage(
    target: DispatchTarget,
    payload: MetaOutboundPayload
  ): Promise<DispatchResult> {
    const cleanPhone = (target.phoneE164 || "").replace(/^\+/, "");
    const cleanBsuid = (target.bsuid || "").trim();

    if (!cleanPhone && !cleanBsuid) {
      return {
        mode: "LIVE",
        deliveryStatus: "FAILED_CONFIG",
        externalMessageId: "",
        errorMessage: "Employee has neither E.164 WhatsApp number nor BSUID.",
      };
    }

    const requestBody: MetaOutboundPayload = { ...payload };
    if (cleanPhone) {
      requestBody.to = cleanPhone;
    } else if (cleanBsuid) {
      requestBody.recipient = cleanBsuid;
    }

    const url = `https://graph.facebook.com/${this.config.metaGraphApiVersion}/${this.config.metaPhoneNumberId}/messages`;

    try {
      const response = await this.fetchFn(url, {
        method: "POST",
        headers: {
          Authorization: `Bearer ${this.config.metaAccessToken}`,
          "Content-Type": "application/json",
        },
        body: JSON.stringify(requestBody),
      });

      const json = (await response.json().catch(() => ({}))) as {
        messages?: Array<{ id?: string }>;
        error?: { message?: string; code?: number };
      };

      if (!response.ok) {
        const errMsg =
          json?.error?.message || `Meta Graph API returned HTTP ${response.status}`;
        return {
          mode: "LIVE",
          deliveryStatus: "FAILED_API",
          externalMessageId: "",
          errorMessage: errMsg.slice(0, 450),
        };
      }

      const wamid = json?.messages?.[0]?.id || "";
      return {
        mode: "LIVE",
        deliveryStatus: "SENT",
        externalMessageId: wamid,
        errorMessage: "",
      };
    } catch (err) {
      const message = err instanceof Error ? err.message : "Network error calling Meta Graph API";
      return {
        mode: "LIVE",
        deliveryStatus: "FAILED_API",
        externalMessageId: "",
        errorMessage: message.slice(0, 450),
      };
    }
  }

  async downloadMedia(mediaId: string): Promise<DownloadedMediaResult> {
    const safeId = mediaId.trim();
    if (!/^[a-zA-Z0-9_-]{3,128}$/.test(safeId)) {
      throw new Error("Invalid Meta media ID.");
    }

    const metaUrl = `https://graph.facebook.com/${this.config.metaGraphApiVersion}/${safeId}`;
    const metaResp = await this.fetchFn(metaUrl, {
      method: "GET",
      headers: {
        Authorization: `Bearer ${this.config.metaAccessToken}`,
      },
    });
    if (!metaResp.ok) {
      throw new Error(`Failed to fetch Meta media metadata (HTTP ${metaResp.status}).`);
    }
    const metaJson = (await metaResp.json()) as {
      url?: string;
      mime_type?: string;
      file_size?: number;
    };
    if (!metaJson.url) {
      throw new Error("Meta media metadata did not return a download URL.");
    }

    const fileResp = await this.fetchFn(metaJson.url, {
      method: "GET",
      headers: {
        Authorization: `Bearer ${this.config.metaAccessToken}`,
      },
    });
    if (!fileResp.ok) {
      throw new Error(`Failed to download Meta audio binary (HTTP ${fileResp.status}).`);
    }
    const arrayBuf = await fileResp.arrayBuffer();
    return {
      buffer: Buffer.from(arrayBuf),
      mimeType: metaJson.mime_type || fileResp.headers.get("content-type") || "audio/ogg",
    };
  }

  async checkHealth(): Promise<HealthCheckResult> {
    const credentials = getCredentialStatus(this.config);
    const url = `https://graph.facebook.com/${this.config.metaGraphApiVersion}/${this.config.metaPhoneNumberId}?fields=display_phone_number,verified_name,quality_rating`;

    try {
      const response = await this.fetchFn(url, {
        method: "GET",
        headers: {
          Authorization: `Bearer ${this.config.metaAccessToken}`,
        },
      });
      const json = (await response.json().catch(() => ({}))) as {
        display_phone_number?: string;
        verified_name?: string;
        error?: { message?: string };
      };

      if (!response.ok) {
        return {
          providerMode: "LIVE",
          connected: false,
          status: "GRAPH_API_ERROR",
          details: json?.error?.message || `Graph API returned HTTP ${response.status}`,
          credentials,
          graphApiVersion: this.config.metaGraphApiVersion,
        };
      }

      return {
        providerMode: "LIVE",
        connected: true,
        status: "CONNECTED",
        details: `Connected to Meta WhatsApp Business Cloud API (${json.verified_name || "Verified Business"}).`,
        credentials,
        graphApiVersion: this.config.metaGraphApiVersion,
        businessPhoneDisplay: json.display_phone_number,
        verifiedName: json.verified_name,
      };
    } catch (err) {
      return {
        providerMode: "LIVE",
        connected: false,
        status: "NETWORK_ERROR",
        details: err instanceof Error ? err.message : "Failed to reach Meta Graph API",
        credentials,
        graphApiVersion: this.config.metaGraphApiVersion,
      };
    }
  }
}

export function createWhatsAppProvider(
  config: AppConfig,
  fetchFn: typeof fetch = fetch
): WhatsAppProvider {
  return config.effectiveProviderMode === "LIVE"
    ? new MetaCloudWhatsAppProvider(config, fetchFn)
    : new MockWhatsAppProvider(config);
}
