import express, { Application } from "express";
import { FfmpegAudioProcessor, TranscodeRunner } from "./ai/audioProcessor";
import { GeminiTaskService, createGeminiTaskService } from "./ai/geminiService";
import {
  SpeechToTextService,
  createSpeechToTextService,
} from "./ai/speechService";
import { AppConfig } from "./config";
import { FirebaseServices } from "./firebase";
import { createSlidingWindowRateLimiter } from "./middleware/rateLimit";
import { createApiRouter } from "./routes/api";
import { createSchedulerRouter } from "./routes/scheduler";
import { createWebhookRouter } from "./routes/webhooks";
import { WhatsAppProvider } from "./whatsapp/provider";
import { FunscholarWhatsAppService } from "./whatsapp/service";

export function createApp(params: {
  config: AppConfig;
  firebase: FirebaseServices;
  provider: WhatsAppProvider;
  service: FunscholarWhatsAppService;
  speechService?: SpeechToTextService;
  geminiService?: GeminiTaskService;
  audioProcessor?: TranscodeRunner;
}): Application {
  const { config, firebase, provider, service } = params;
  const speechService = params.speechService || createSpeechToTextService(config);
  const geminiService = params.geminiService || createGeminiTaskService(config);
  const audioProcessor = params.audioProcessor || new FfmpegAudioProcessor();

  const app = express();
  app.set("trust proxy", 1);
  app.disable("x-powered-by");

  app.use((_req, res, next) => {
    res.setHeader("X-Content-Type-Options", "nosniff");
    res.setHeader("X-Frame-Options", "DENY");
    res.setHeader("Referrer-Policy", "no-referrer");
    next();
  });

  // Public liveness check (exposes zero secrets)
  app.get("/health", (_req, res) => {
    res.json({
      status: "ok",
      service: "funscholar-whatsapp-backend",
      providerMode: provider.mode,
    });
  });

  const webhookLimiter = createSlidingWindowRateLimiter({
    windowMs: 60_000,
    maxRequests: 240,
    bucketName: "webhooks",
  });

  const apiLimiter = createSlidingWindowRateLimiter({
    windowMs: 60_000,
    maxRequests: 120,
    bucketName: "api",
  });

  // Mount webhook router BEFORE express.json() so raw Buffer bytes remain intact for HMAC verification
  app.use("/webhooks", webhookLimiter, createWebhookRouter(config, service));

  // Public rate-limited WhatsApp webhook & Firebase health check (exposes zero secrets/PII)
  app.get("/api/whatsapp/health", apiLimiter, async (_req, res) => {
    res.setHeader("Cache-Control", "no-store");
    try {
      const health = await service.getSimpleWhatsAppWebhookHealth();
      res.status(200).json(health);
    } catch (err) {
      res.status(500).json({
        ok: false,
        backendStatus: "ERROR",
        firebaseStatus: "ERROR",
        webhookStatus: "ERROR",
        error: err instanceof Error ? err.message : "Health check failed.",
      });
    }
  });

  // JSON parsing for authenticated API and scheduler routes
  app.use(express.json({ limit: "1mb" }));

  app.use(
    "/api",
    apiLimiter,
    (_req, res, next) => {
      res.setHeader("Cache-Control", "no-store");
      next();
    },
    createApiRouter(config, firebase, provider, service, {
      speechService,
      geminiService,
      audioProcessor,
    })
  );
  app.use(
    "/internal/scheduler",
    (_req, res, next) => {
      res.setHeader("Cache-Control", "no-store");
      next();
    },
    createSchedulerRouter(config, service)
  );

  return app;
}
