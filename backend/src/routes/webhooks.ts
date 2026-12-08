import express, { Request, Response, Router } from "express";
import { AppConfig } from "../config";
import { MetaWebhookPayload } from "../types";
import {
  timingSafeTokenEqual,
  verifyMetaWebhookSignature,
} from "../whatsapp/provider";
import { forwardWebhook } from "../whatsapp/forwarder";
import { FunscholarWhatsAppService } from "../whatsapp/service";

export function createWebhookRouter(
  config: AppConfig,
  service: FunscholarWhatsAppService
): Router {
  const router = Router();

  /**
   * GET /webhooks/whatsapp
   * Meta Webhook verification handshake.
   * Only after this succeeds will health checks report the webhook as CONNECTED.
   */
  router.get("/whatsapp", async (req: Request, res: Response) => {
    const mode = typeof req.query["hub.mode"] === "string" ? req.query["hub.mode"] : "";
    const token =
      typeof req.query["hub.verify_token"] === "string"
        ? req.query["hub.verify_token"]
        : "";
    const challenge =
      typeof req.query["hub.challenge"] === "string" ? req.query["hub.challenge"] : "";

    if (
      mode === "subscribe" &&
      challenge.length > 0 &&
      config.metaWebhookVerifyToken.length > 0 &&
      timingSafeTokenEqual(token, config.metaWebhookVerifyToken)
    ) {
      await service.recordWebhookVerified();
      res.status(200).type("text/plain").send(challenge);
      return;
    }

    res.status(403).type("text/plain").send("Forbidden");
  });

  /**
   * POST /webhooks/whatsapp
   * Receives incoming WhatsApp messages, button responses, and delivery/read/failure statuses.
   * Uses express.raw() to preserve exact bytes for HMAC-SHA256 verification.
   */
  router.post(
    "/whatsapp",
    express.raw({ type: "application/json", limit: "2mb" }),
    async (req: Request, res: Response) => {
      const rawBody = Buffer.isBuffer(req.body)
        ? req.body
        : Buffer.from(
            typeof req.body === "string" ? req.body : JSON.stringify(req.body || {}),
            "utf8"
          );

      const sigHeader = req.header("x-hub-signature-256");

      if (!config.metaAppSecret) {
        res.status(503).json({
          error: "META_APP_SECRET is required to verify webhook signatures.",
        });
        return;
      }

      if (!verifyMetaWebhookSignature(rawBody, sigHeader, config.metaAppSecret)) {
        res.status(401).json({ error: "Invalid X-Hub-Signature-256 signature." });
        return;
      }

      // Share the verified event with any other system using this number (does not wait for it)
      void forwardWebhook(config.webhookForwardUrls, rawBody, sigHeader);

      let payload: MetaWebhookPayload;
      try {
        payload = JSON.parse(rawBody.toString("utf8")) as MetaWebhookPayload;
      } catch {
        res.status(400).json({ error: "Malformed JSON webhook payload." });
        return;
      }

      try {
        const result = await service.handleWebhookPayload(payload);
        res.status(200).json({ ok: true, ...result });
      } catch (err) {
        const message =
          err instanceof Error ? err.message : "Failed to process WhatsApp webhook.";
        res.status(500).json({ error: message });
      }
    }
  );

  return router;
}
