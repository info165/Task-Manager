import { Request, Response, Router } from "express";
import { AppConfig } from "../config";
import { createSchedulerAuthMiddleware } from "../middleware/auth";
import { FunscholarWhatsAppService } from "../whatsapp/service";

export function createSchedulerRouter(
  config: AppConfig,
  service: FunscholarWhatsAppService
): Router {
  const router = Router();
  const requireScheduler = createSchedulerAuthMiddleware(config);

  /**
   * POST /internal/scheduler/reminders
   * Triggered by Google Cloud Scheduler on a recurring schedule (e.g., every 1 hour).
   */
  router.post(
    "/reminders",
    requireScheduler,
    async (_req: Request, res: Response) => {
      try {
        const summary = await service.runScheduledReminders();
        res.json({ ok: true, ...summary });
      } catch (err) {
        res.status(500).json({
          error: err instanceof Error ? err.message : "Scheduled reminder run failed.",
        });
      }
    }
  );

  return router;
}
