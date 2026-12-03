import { v2 as speechV2 } from "@google-cloud/speech";
import { AppConfig } from "../config";
import { SpeechLanguageCode } from "../types";

export const SUPPORTED_SPEECH_LANGUAGES: ReadonlySet<SpeechLanguageCode> = new Set([
  "en-IN",
  "hi-IN",
  "bn-IN",
]);

export interface TranscriptionResult {
  transcript: string;
  languageCode: SpeechLanguageCode;
  mode: "LIVE" | "MOCK";
  confidence?: number;
}

export interface SpeechHealthStatus {
  mode: "LIVE" | "MOCK";
  connected: boolean;
  status: string;
  details: string;
  supportedLanguages: SpeechLanguageCode[];
}

export interface SpeechToTextService {
  readonly mode: "LIVE" | "MOCK";
  transcribeAudio(params: {
    audioBytes: Buffer;
    languageCode: SpeechLanguageCode;
    alternativeLanguageCodes?: SpeechLanguageCode[];
  }): Promise<TranscriptionResult>;
  checkHealth(): Promise<SpeechHealthStatus>;
}

export class GoogleCloudSpeechV2Service implements SpeechToTextService {
  public readonly mode = "LIVE" as const;
  private client: speechV2.SpeechClient | null = null;

  constructor(private readonly config: AppConfig) {}

  private getClient(): speechV2.SpeechClient {
    if (!this.client) {
      this.client = new speechV2.SpeechClient();
    }
    return this.client;
  }

  async transcribeAudio(params: {
    audioBytes: Buffer;
    languageCode: SpeechLanguageCode;
    alternativeLanguageCodes?: SpeechLanguageCode[];
  }): Promise<TranscriptionResult> {
    if (!params.audioBytes || params.audioBytes.length === 0) {
      throw new Error("Audio buffer is empty.");
    }

    const client = this.getClient();
    const recognizer = `projects/${this.config.googleCloudProject}/locations/${this.config.speechLocation}/recognizers/_`;
    const languageCodes = Array.from(
      new Set([params.languageCode, ...(params.alternativeLanguageCodes || [])])
    ).slice(0, 3);

    const [response] = await client.recognize({
      recognizer,
      config: {
        autoDecodingConfig: {},
        languageCodes,
        model: this.config.speechModel,
        features: {
          enableAutomaticPunctuation: true,
        },
      },
      content: params.audioBytes,
    });

    const segments: string[] = [];
    let bestConfidence: number | undefined;
    for (const res of response.results || []) {
      const alt = res.alternatives?.[0];
      if (alt?.transcript) {
        segments.push(alt.transcript.trim());
        if (typeof alt.confidence === "number") {
          bestConfidence =
            bestConfidence === undefined
              ? alt.confidence
              : (bestConfidence + alt.confidence) / 2;
        }
      }
    }

    const transcript = segments.join(" ").trim();
    if (!transcript) {
      throw new Error(
        "No intelligible speech detected in the audio recording. Please speak clearly or enter text."
      );
    }

    return {
      transcript,
      languageCode: params.languageCode,
      mode: "LIVE",
      confidence: bestConfidence,
    };
  }

  async checkHealth(): Promise<SpeechHealthStatus> {
    try {
      const client = this.getClient();
      const projectId = await client.getProjectId().catch(() => "");
      if (!projectId) {
        return {
          mode: "LIVE",
          connected: false,
          status: "CREDENTIALS_MISSING",
          details:
            "Google Cloud Application Default Credentials not found in local environment. Deploy to Cloud Run or set GOOGLE_APPLICATION_CREDENTIALS.",
          supportedLanguages: ["en-IN", "hi-IN", "bn-IN"],
        };
      }
      return {
        mode: "LIVE",
        connected: true,
        status: "CONFIGURED",
        details: `Google Cloud Speech-to-Text V2 client initialized (project=${this.config.googleCloudProject}, location=${this.config.speechLocation}, model=${this.config.speechModel}).`,
        supportedLanguages: ["en-IN", "hi-IN", "bn-IN"],
      };
    } catch (err) {
      return {
        mode: "LIVE",
        connected: false,
        status: "ERROR",
        details: err instanceof Error ? err.message : "Speech-to-Text V2 initialization failed.",
        supportedLanguages: ["en-IN", "hi-IN", "bn-IN"],
      };
    }
  }
}

export class MockSpeechToTextService implements SpeechToTextService {
  public readonly mode = "MOCK" as const;

  constructor(
    private readonly cannedTranscript: string = "Assign inspection of 25 robotics kits to Operations team by tomorrow 5 PM high priority"
  ) {}

  async transcribeAudio(params: {
    audioBytes: Buffer;
    languageCode: SpeechLanguageCode;
  }): Promise<TranscriptionResult> {
    if (!params.audioBytes || params.audioBytes.length === 0) {
      throw new Error("Audio buffer is empty.");
    }
    return {
      transcript: this.cannedTranscript,
      languageCode: params.languageCode,
      mode: "MOCK",
      confidence: 0.96,
    };
  }

  async checkHealth(): Promise<SpeechHealthStatus> {
    return {
      mode: "MOCK",
      connected: false,
      status: "MOCK_MODE_ACTIVE",
      details:
        "Speech-to-Text running in MOCK test mode. Set AI_PROVIDER_MODE=auto on Cloud Run for Google Cloud Speech-to-Text V2.",
      supportedLanguages: ["en-IN", "hi-IN", "bn-IN"],
    };
  }
}

export function createSpeechToTextService(config: AppConfig): SpeechToTextService {
  if (config.aiProviderMode === "mock") {
    return new MockSpeechToTextService();
  }
  return new GoogleCloudSpeechV2Service(config);
}
