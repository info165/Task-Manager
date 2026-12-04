import crypto from "node:crypto";
import express, { Request, Response, Router } from "express";
import { FieldValue, Timestamp } from "firebase-admin/firestore";
import multer from "multer";
import { z } from "zod";
import {
  FfmpegAudioProcessor,
  MAX_ADMIN_AUDIO_BYTES,
  TranscodeRunner,
} from "../ai/audioProcessor";
import { GeminiTaskService } from "../ai/geminiService";
import {
  SUPPORTED_SPEECH_LANGUAGES,
  SpeechToTextService,
} from "../ai/speechService";
import { AppConfig } from "../config";
import { FirebaseServices } from "../firebase";
import { createFirebaseAuthMiddleware, requireRole } from "../middleware/auth";
import {
  evaluateRoutingCandidates,
  loadNormalizedDirectory,
} from "../routing/routingEngine";
import {
  SpeechLanguageCode,
  TaskAssignmentDoc,
  TaskDoc,
  UserDoc,
  VoiceTaskExtraction,
} from "../types";
import { normalizePhoneToE164 } from "../whatsapp/commandParser";
import { WhatsAppProvider } from "../whatsapp/provider";
import { FunscholarWhatsAppService } from "../whatsapp/service";

const SAFE_DOC_ID_REGEX = /^[a-zA-Z0-9_-]{1,128}$/;

function isValidDocIdParam(val: string): boolean {
  return SAFE_DOC_ID_REGEX.test(val);
}

const notifySchema = z.object({
  assignmentIds: z.array(z.string().regex(SAFE_DOC_ID_REGEX)).max(50).optional(),
});

const reviewSchema = z.object({
  decision: z.enum(["APPROVED", "REJECTED"]),
  reviewRemarks: z.string().max(2000).default(""),
});

const testMessageSchema = z.object({
  toPhoneE164: z.string().min(7).max(25),
  taskCode: z
    .string()
    .regex(/^FS-\d{4}-\d{5}$/)
    .optional(),
  templateName: z.enum(["hello_world", "task_assignment"]).optional(),
  languageCode: z.string().min(2).max(20).optional(),
});

const sendTaskSchema = z.object({
  taskId: z.string().regex(SAFE_DOC_ID_REGEX),
  assignmentIds: z.array(z.string().regex(SAFE_DOC_ID_REGEX)).max(50).optional(),
});

const routingRecommendSchema = z.object({
  extraction: z.object({
    taskTitle: z.string().max(150).default(""),
    taskDescription: z.string().max(4000).default(""),
    department: z.string().max(80).default(""),
    requiredDesignation: z.string().max(80).default(""),
    requiredSkills: z.array(z.string().max(60)).max(20).default([]),
    employeeNameMentioned: z.string().max(100).default(""),
    priority: z.enum(["LOW", "MEDIUM", "HIGH", "CRITICAL"]).default("MEDIUM"),
    deadlineIso: z.string().nullable().default(null),
    deadlineDisplay: z.string().nullable().default(null),
    location: z.string().max(150).default(""),
    completionEvidenceRequired: z.boolean().default(false),
    missingInformation: z.array(z.string().max(120)).max(10).default([]),
    clarificationRequired: z.boolean().default(false),
    clarificationQuestion: z.string().max(400).default(""),
  }),
});

const confirmVoiceTaskSchema = z.object({
  title: z.string().min(1).max(150),
  description: z.string().max(4000).default(""),
  additionalInstructions: z.string().max(2000).default(""),
  department: z.string().min(1).max(80),
  requiredDesignation: z.string().max(80).default(""),
  requiredSkills: z.array(z.string().max(60)).max(20).default([]),
  location: z.string().max(150).default(""),
  completionEvidenceRequired: z.boolean().default(false),
  priority: z.enum(["LOW", "MEDIUM", "HIGH", "CRITICAL"]).default("MEDIUM"),
  deadlineIso: z.string().min(4),
  assignedEmployeeIds: z.array(z.string().regex(SAFE_DOC_ID_REGEX)).min(1).max(50),
  teamId: z.string().max(128).default(""),
  teamName: z.string().max(80).default(""),
  transcript: z.string().max(4000).default(""),
  autoSendWhatsapp: z.boolean().default(true),
});

export interface ApiRouterDeps {
  speechService?: SpeechToTextService;
  geminiService?: GeminiTaskService;
  audioProcessor?: TranscodeRunner;
}

export function createApiRouter(
  config: AppConfig,
  firebase: FirebaseServices,
  provider: WhatsAppProvider,
  service: FunscholarWhatsAppService,
  deps: ApiRouterDeps = {}
): Router {
  const router = Router();
  const requireAuth = createFirebaseAuthMiddleware(config, firebase);
  const audioProcessor = deps.audioProcessor || new FfmpegAudioProcessor();

  const upload = multer({
    storage: multer.memoryStorage(),
    limits: { fileSize: MAX_ADMIN_AUDIO_BYTES },
  });

  router.use(requireAuth);

  const handleHealthRequest = async (req: Request, res: Response) => {
    try {
      const health = await service.getIntegrationHealthDashboard();
      const actorUid = req.authContext!.uid;

      await Promise.all([
        firebase.db
          .collection("systemSettings")
          .doc("whatsappConfig")
          .set(
            {
              settingType: "WHATSAPP_CONFIG",
              mode: health.providerMode === "LIVE" ? "LIVE" : "MOCK_MODE",
              connectionStatus: health.whatsappConnectionStatus,
              lastHealthCheckAt: FieldValue.serverTimestamp(),
              healthCheckSummary: health.details.slice(0, 300),
              ...(health.businessPhoneDisplay
                ? {
                    businessPhoneNumber:
                      normalizePhoneToE164(health.businessPhoneDisplay) || "",
                  }
                : {}),
              updatedBy: actorUid,
              updatedAt: FieldValue.serverTimestamp(),
            },
            { merge: true }
          ),
        firebase.db
          .collection("integrationSettings")
          .doc("global")
          .set(
            {
              settingType: "INTEGRATION_HEALTH",
              firebaseStatus: health.firebaseStatus,
              whatsappMode: health.providerMode === "LIVE" ? "LIVE" : "MOCK_MODE",
              whatsappStatus: health.whatsappConnectionStatus,
              webhookStatus: health.webhookStatus,
              asrStatus: health.asrHealth?.status || "UNCONFIGURED",
              geminiStatus: health.geminiHealth?.status || "UNCONFIGURED",
              failedMessageCount: health.failedMessageCount,
              healthSummary: health.details.slice(0, 400),
              updatedBy: actorUid,
              updatedAt: FieldValue.serverTimestamp(),
            },
            { merge: true }
          ),
      ]);

      res.json(health);
    } catch (err) {
      res.status(500).json({
        error: err instanceof Error ? err.message : "Health check failed.",
      });
    }
  };

  /**
   * GET /api/integrations/whatsapp/health and GET /api/integrations/health
   * Verifies Firebase, Meta WhatsApp, Webhook, Speech-to-Text V2, Gemini, and message metrics.
   */
  router.get(
    "/integrations/whatsapp/health",
    requireRole("ADMIN", "MANAGER"),
    handleHealthRequest
  );
  router.get(
    "/integrations/health",
    requireRole("ADMIN", "MANAGER"),
    handleHealthRequest
  );

  /**
   * POST /api/integrations/whatsapp/test
   * Admin-only connectivity test dispatch (preserves existing endpoint).
   */
  router.post(
    "/integrations/whatsapp/test",
    requireRole("ADMIN"),
    async (req: Request, res: Response) => {
      const parsed = testMessageSchema.safeParse(req.body);
      if (!parsed.success) {
        res
          .status(400)
          .json({ error: "Invalid test message request.", details: parsed.error.issues });
        return;
      }

      const normalized = normalizePhoneToE164(parsed.data.toPhoneE164);
      if (!normalized) {
        res
          .status(400)
          .json({ error: "Phone number must be valid E.164 format (e.g. +919876543210)." });
        return;
      }

      try {
        const result = await service.sendTestMessage({
          toPhoneE164: normalized,
          actorUid: req.authContext!.uid,
          taskCode: parsed.data.taskCode,
          templateName: parsed.data.templateName || "hello_world",
          languageCode: parsed.data.languageCode,
        });
        res.json({
          ...result,
          messageId: result.externalMessageId,
        });
      } catch (err) {
        res.status(500).json({
          error: err instanceof Error ? err.message : "Test message failed.",
        });
      }
    }
  );

  /**
   * POST /api/whatsapp/test-send
   * Admin-only live Meta Cloud API test using approved hello_world template.
   * Never simulates successful delivery when LIVE credentials are missing or Graph API fails.
   */
  router.post(
    "/whatsapp/test-send",
    requireRole("ADMIN"),
    async (req: Request, res: Response) => {
      const parsed = testMessageSchema.safeParse(req.body);
      if (!parsed.success) {
        res
          .status(400)
          .json({ error: "Invalid test message request.", details: parsed.error.issues });
        return;
      }

      const normalized = normalizePhoneToE164(parsed.data.toPhoneE164);
      if (!normalized) {
        res
          .status(400)
          .json({ error: "Phone number must be valid E.164 format (e.g. +919876543210)." });
        return;
      }

      if (provider.mode !== "LIVE") {
        res.status(503).json({
          ok: false,
          mode: provider.mode,
          deliveryStatus: "FAILED_CONFIG",
          messageId: "",
          externalMessageId: "",
          error:
            "WhatsApp Cloud API is not configured in LIVE mode. Set META_WHATSAPP_ACCESS_TOKEN, META_WHATSAPP_PHONE_NUMBER_ID, META_APP_SECRET, and META_WEBHOOK_VERIFY_TOKEN via Secret Manager.",
        });
        return;
      }

      try {
        const result = await service.sendTestMessage({
          toPhoneE164: normalized,
          actorUid: req.authContext!.uid,
          taskCode: parsed.data.taskCode,
          templateName: parsed.data.templateName || "hello_world",
          languageCode: parsed.data.languageCode || "en_US",
        });

        if (result.deliveryStatus !== "SENT" || !result.externalMessageId) {
          res.status(502).json({
            ok: false,
            mode: result.mode,
            deliveryStatus: result.deliveryStatus,
            messageId: result.externalMessageId,
            externalMessageId: result.externalMessageId,
            templateName: result.templateName,
            toPhoneE164: result.toPhoneE164,
            error:
              result.errorMessage ||
              "Meta Graph API failed to accept the WhatsApp test message.",
          });
          return;
        }

        res.status(200).json({
          ok: true,
          mode: result.mode,
          deliveryStatus: result.deliveryStatus,
          messageId: result.externalMessageId,
          externalMessageId: result.externalMessageId,
          templateName: result.templateName,
          toPhoneE164: result.toPhoneE164,
          errorMessage: "",
        });
      } catch (err) {
        res.status(500).json({
          ok: false,
          error: err instanceof Error ? err.message : "Test message failed.",
        });
      }
    }
  );

  /**
   * POST /api/whatsapp/send-task
   * Dispatches real WhatsApp task_assignment messages for a Firestore task via Meta Graph API.
   * Never simulates successful delivery.
   */
  router.post(
    "/whatsapp/send-task",
    requireRole("ADMIN", "MANAGER"),
    async (req: Request, res: Response) => {
      const parsed = sendTaskSchema.safeParse(req.body || {});
      if (!parsed.success) {
        res.status(400).json({
          error: "Invalid request payload. Expected taskId.",
          details: parsed.error.issues,
        });
        return;
      }

      if (provider.mode !== "LIVE") {
        res.status(503).json({
          ok: false,
          mode: provider.mode,
          error:
            "WhatsApp Cloud API is not configured in LIVE mode on Cloud Run.",
        });
        return;
      }

      const { taskId, assignmentIds } = parsed.data;
      const actor = req.authContext!;
      const taskSnap = await firebase.db.collection("tasks").doc(taskId).get();
      if (!taskSnap.exists) {
        res.status(404).json({ error: "Task not found." });
        return;
      }
      const task = taskSnap.data() as TaskDoc;
      if (
        actor.role !== "ADMIN" &&
        task.createdBy !== actor.uid &&
        !task.managerUids?.includes(actor.uid)
      ) {
        res.status(403).json({ error: "You do not manage this task." });
        return;
      }

      try {
        const results = await service.sendWhatsAppTaskAssignment({
          taskId,
          actorUid: actor.uid,
          assignmentIds,
        });
        const messageIds = results
          .map((r) => r.externalMessageId)
          .filter((id) => Boolean(id));
        const allFailed =
          results.length > 0 &&
          results.every((r) => r.deliveryStatus.startsWith("FAILED"));

        if (allFailed) {
          res.status(502).json({
            ok: false,
            taskId,
            results,
            messageIds,
            error:
              results
                .map((r) => r.errorMessage)
                .filter(Boolean)
                .join("; ") || "Meta Graph API delivery failed.",
          });
          return;
        }

        res.status(200).json({
          ok: true,
          taskId,
          results,
          messageIds,
        });
      } catch (err) {
        res.status(500).json({
          ok: false,
          error: err instanceof Error ? err.message : "Failed to send task message.",
        });
      }
    }
  );

  /**
   * POST /api/voice-tasks/process
   * Receives recorded Admin/Manager audio (multipart "audio") OR fallback transcript text,
   * runs Google Cloud Speech-to-Text V2 (en-IN/hi-IN/bn-IN), extracts structured task JSON
   * via server-side Gemini, evaluates Firestore employees/routingRules, and stores a draft.
   */
  router.post(
    "/voice-tasks/process",
    requireRole("ADMIN", "MANAGER"),
    upload.single("audio"),
    async (req: Request, res: Response) => {
      try {
        const actor = req.authContext!;
        const rawLang = String(
          req.body?.languageCode || actor.profile.preferredLanguage || "en-IN"
        ).trim() as SpeechLanguageCode;
        const languageCode: SpeechLanguageCode = SUPPORTED_SPEECH_LANGUAGES.has(rawLang)
          ? rawLang
          : "en-IN";

        const textOverride = String(req.body?.transcript || "").trim();
        let transcript = textOverride;
        let asrMode: "LIVE" | "MOCK" | "TEXT_INPUT" = "TEXT_INPUT";

        if (req.file && req.file.buffer && req.file.buffer.length > 0) {
          if (!deps.speechService) {
            res.status(503).json({
              error: "Speech-to-Text V2 service is not configured on this backend.",
              code: "ASR_NOT_CONFIGURED",
            });
            return;
          }
          const processed = await audioProcessor.toLinear16Wav(
            req.file.buffer,
            req.file.mimetype || "audio/mp4"
          );
          const asrOut = await deps.speechService.transcribeAudio({
            audioBytes: processed.wavBuffer,
            languageCode,
          });
          transcript = asrOut.transcript;
          asrMode = asrOut.mode;
        }

        if (!transcript) {
          res.status(400).json({
            error: "Either an audio recording or a non-empty transcript is required.",
          });
          return;
        }

        if (!deps.geminiService) {
          res.status(503).json({
            error: "Gemini server service is not configured on this backend.",
            code: "GEMINI_NOT_CONFIGURED",
          });
          return;
        }

        const [deptSettingsSnap, deptColSnap, directory] = await Promise.all([
          firebase.db.collection("systemSettings").doc("departments").get(),
          firebase.db.collection("departments").where("active", "==", true).get(),
          loadNormalizedDirectory(firebase.db),
        ]);

        const deptNames = new Set<string>(
          (deptSettingsSnap.data()?.departments as string[] | undefined) || []
        );
        for (const d of deptColSnap.docs) {
          const name = String(d.data()?.name || "").trim();
          if (name) deptNames.add(name);
        }

        const extraction: VoiceTaskExtraction =
          await deps.geminiService.extractVoiceTask({
            transcript,
            languageCode,
            departments: Array.from(deptNames),
          });

        const globalAutoAssign = Boolean(
          directory.integrationSettings?.autoAssignMode
        );
        const routing = evaluateRoutingCandidates({
          extraction,
          employees: directory.employees,
          rules: directory.rules,
          globalAutoAssignMode: globalAutoAssign,
        });

        const draftId = `draft_${crypto.randomUUID().replace(/-/g, "").slice(0, 12)}`;
        await firebase.db.collection("voiceTaskDrafts").doc(draftId).set({
          draftId,
          createdBy: actor.uid,
          languageCode,
          transcript: transcript.slice(0, 4000),
          asrMode,
          geminiMode: deps.geminiService.mode,
          extraction,
          routing,
          status: "DRAFT",
          createdAt: FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp(),
        });

        res.json({
          draftId,
          languageCode,
          transcript,
          asrMode,
          geminiMode: deps.geminiService.mode,
          extraction,
          routing,
        });
      } catch (err) {
        const msg =
          err instanceof Error ? err.message : "Voice task processing failed.";
        const status =
          msg.includes("GEMINI_API_KEY") || msg.includes("Credentials") ? 503 : 500;
        res.status(status).json({ error: msg });
      }
    }
  );

  /**
   * POST /api/routing/recommend
   * Re-evaluates Firestore employees and Admin routing rules when fields are edited.
   */
  router.post(
    "/routing/recommend",
    requireRole("ADMIN", "MANAGER"),
    async (req: Request, res: Response) => {
      const parsed = routingRecommendSchema.safeParse(req.body);
      if (!parsed.success) {
        res
          .status(400)
          .json({ error: "Invalid extraction payload.", details: parsed.error.issues });
        return;
      }
      try {
        const directory = await loadNormalizedDirectory(firebase.db);
        const recommendation = evaluateRoutingCandidates({
          extraction: parsed.data.extraction,
          employees: directory.employees,
          rules: directory.rules,
          globalAutoAssignMode: Boolean(directory.integrationSettings?.autoAssignMode),
        });
        res.json(recommendation);
      } catch (err) {
        res.status(500).json({
          error:
            err instanceof Error ? err.message : "Failed to compute routing candidates.",
        });
      }
    }
  );

  /**
   * POST /api/voice-tasks/:draftId/confirm
   * Persists the verified Task + per-employee TaskAssignments, marks draft CONFIRMED,
   * and triggers automatic WhatsApp assignment dispatch.
   */
  router.post(
    "/voice-tasks/:draftId/confirm",
    requireRole("ADMIN", "MANAGER"),
    async (req: Request, res: Response) => {
      const draftId = String(req.params.draftId);
      if (!isValidDocIdParam(draftId)) {
        res.status(400).json({ error: "Invalid draftId." });
        return;
      }

      const parsed = confirmVoiceTaskSchema.safeParse(req.body);
      if (!parsed.success) {
        res
          .status(400)
          .json({ error: "Invalid task confirmation payload.", details: parsed.error.issues });
        return;
      }

      const data = parsed.data;
      const deadlineMs = Date.parse(data.deadlineIso);
      if (Number.isNaN(deadlineMs)) {
        res.status(400).json({ error: "Invalid deadlineIso date format." });
        return;
      }

      const actor = req.authContext!;
      const draftRef = firebase.db.collection("voiceTaskDrafts").doc(draftId);
      const draftSnap = await draftRef.get();
      if (!draftSnap.exists) {
        res.status(404).json({ error: "Voice task draft not found." });
        return;
      }
      const draftData = draftSnap.data()!;
      if (actor.role !== "ADMIN" && draftData.createdBy !== actor.uid) {
        res.status(403).json({ error: "You do not own this voice task draft." });
        return;
      }
      if (draftData.status === "CONFIRMED" && draftData.confirmedTaskId) {
        res.json({
          ok: true,
          taskId: draftData.confirmedTaskId,
          taskCode: draftData.confirmedTaskId,
          alreadyConfirmed: true,
          whatsappDispatchResults: [],
        });
        return;
      }

      // Strictly validate all selected employees exist & are active in Firestore
      const uniqueEmployeeIds = Array.from(new Set(data.assignedEmployeeIds));
      const userSnaps = await Promise.all(
        uniqueEmployeeIds.map((uid) => firebase.db.collection("users").doc(uid).get())
      );

      const assignees: Array<{ uid: string; doc: UserDoc }> = [];
      for (const snap of userSnaps) {
        if (!snap.exists) {
          res.status(400).json({ error: `Assignee ${snap.id} does not exist.` });
          return;
        }
        const u = snap.data() as UserDoc;
        if (!u.active) {
          res.status(400).json({ error: `Assignee ${u.name} (${snap.id}) is inactive.` });
          return;
        }
        if (
          actor.role === "MANAGER" &&
          u.reportingManagerId !== actor.uid &&
          !u.managerUids?.includes(actor.uid) &&
          u.userId !== actor.uid
        ) {
          res.status(403).json({
            error: `Manager can only assign team members (${u.name} is outside your team).`,
          });
          return;
        }
        assignees.push({ uid: snap.id, doc: u });
      }

      try {
        const year = new Date().getUTCFullYear();
        const taskCode = await firebase.db.runTransaction(async (tx) => {
          const counterRef = firebase.db.collection("systemSettings").doc("taskCounter");
          const counterSnap = await tx.get(counterRef);
          const curYear = (counterSnap.data()?.year as number | undefined) || year;
          const prevSeq = curYear === year ? (counterSnap.data()?.lastSequence as number | undefined) || 0 : 0;
          const nextSeq = prevSeq + 1;
          tx.set(
            counterRef,
            {
              settingType: "TASK_COUNTER",
              year,
              lastSequence: nextSeq,
              updatedBy: actor.uid,
              updatedAt: FieldValue.serverTimestamp(),
            },
            { merge: true }
          );
          return `FS-${year}-${String(nextSeq).padStart(5, "0")}`;
        });

        const managerUids = new Set<string>([actor.uid]);
        const viewerUids = new Set<string>([actor.uid]);
        for (const a of assignees) {
          viewerUids.add(a.uid);
          if (a.doc.reportingManagerId) {
            managerUids.add(a.doc.reportingManagerId);
            viewerUids.add(a.doc.reportingManagerId);
          }
          for (const m of a.doc.managerUids || []) {
            managerUids.add(m);
            viewerUids.add(m);
          }
        }

        const deadlineTs = Timestamp.fromMillis(deadlineMs);
        const batch = firebase.db.batch();
        const taskRef = firebase.db.collection("tasks").doc(taskCode);

        batch.set(taskRef, {
          taskCode,
          title: data.title.trim().slice(0, 150),
          description: data.description.trim().slice(0, 4000),
          additionalInstructions: data.additionalInstructions.trim().slice(0, 2000),
          requiredDesignation: data.requiredDesignation.trim().slice(0, 80),
          requiredSkills: data.requiredSkills.slice(0, 20),
          location: data.location.trim().slice(0, 150),
          completionEvidenceRequired: data.completionEvidenceRequired,
          createdViaVoice: true,
          voiceDraftId: draftId,
          transcript: (data.transcript || String(draftData.transcript || "")).slice(0, 4000),
          createdBy: actor.uid,
          createdByName: actor.profile.name || actor.email,
          assignedEmployeeIds: assignees.map((a) => a.uid),
          assignedEmployeeNames: assignees.map((a) => a.doc.name),
          teamId: data.teamId,
          teamName: data.teamName,
          department: data.department.trim().slice(0, 80),
          priority: data.priority,
          status: "ASSIGNED",
          deadlineAt: deadlineTs,
          completedAt: null,
          completionRemarks: "",
          attachmentLinks: [],
          evidenceLinks: [],
          managerUids: Array.from(managerUids).slice(0, 20),
          viewerUids: Array.from(viewerUids).slice(0, 80),
          createdAt: FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp(),
        });

        for (const a of assignees) {
          const assignId = `${taskCode}_${a.uid}`;
          const assignRef = firebase.db.collection("taskAssignments").doc(assignId);
          const empViewers = Array.from(
            new Set([actor.uid, a.uid, ...(a.doc.managerUids || [])])
          ).slice(0, 80);

          batch.set(assignRef, {
            taskId: taskCode,
            taskCode,
            taskTitle: data.title.trim().slice(0, 150),
            department: data.department.trim().slice(0, 80),
            priority: data.priority,
            employeeId: a.uid,
            employeeName: a.doc.name,
            employeeWhatsapp: a.doc.whatsappNumber || "",
            managerId: a.doc.reportingManagerId || actor.uid,
            createdBy: actor.uid,
            status: "ASSIGNED",
            employeeRemarks: "",
            reviewRemarks: "",
            evidenceLinks: [],
            viewerUids: empViewers,
            deadlineAt: deadlineTs,
            acceptedAt: null,
            submittedAt: null,
            completedAt: null,
            lastReminderAt: null,
            reminderTypeLastSent: null,
            reminderCount: 0,
            createdAt: FieldValue.serverTimestamp(),
            updatedAt: FieldValue.serverTimestamp(),
          });
        }

        const evtId = `evt_${crypto.randomUUID().replace(/-/g, "").slice(0, 12)}`;
        batch.set(firebase.db.collection("taskEvents").doc(evtId), {
          taskId: taskCode,
          taskCode,
          assignmentId: "",
          actorId: actor.uid,
          actorName: actor.profile.name || actor.email,
          actorRole: actor.role,
          eventType: "TASK_CREATED_VOICE",
          message: `Created via Voice/AI & assigned to ${assignees.map((a) => a.doc.name).join(", ")}.`,
          viewerUids: Array.from(viewerUids).slice(0, 80),
          createdAt: FieldValue.serverTimestamp(),
        });

        batch.update(draftRef, {
          status: "CONFIRMED",
          confirmedTaskId: taskCode,
          updatedAt: FieldValue.serverTimestamp(),
        });

        await batch.commit();

        const whatsappDispatchResults = data.autoSendWhatsapp
          ? await service.sendWhatsAppTaskAssignment({
              taskId: taskCode,
              actorUid: actor.uid,
            })
          : [];

        res.json({
          ok: true,
          taskId: taskCode,
          taskCode,
          whatsappDispatchResults,
        });
      } catch (err) {
        res.status(500).json({
          error:
            err instanceof Error ? err.message : "Failed to confirm and assign voice task.",
        });
      }
    }
  );

  /**
   * POST /api/voice-tasks/:draftId/cancel
   */
  router.post(
    "/voice-tasks/:draftId/cancel",
    requireRole("ADMIN", "MANAGER"),
    async (req: Request, res: Response) => {
      const draftId = String(req.params.draftId);
      if (!isValidDocIdParam(draftId)) {
        res.status(400).json({ error: "Invalid draftId." });
        return;
      }
      const draftRef = firebase.db.collection("voiceTaskDrafts").doc(draftId);
      const snap = await draftRef.get();
      if (!snap.exists) {
        res.status(404).json({ error: "Draft not found." });
        return;
      }
      if (req.authContext!.role !== "ADMIN" && snap.data()?.createdBy !== req.authContext!.uid) {
        res.status(403).json({ error: "Forbidden." });
        return;
      }
      await draftRef.update({
        status: "CANCELLED",
        updatedAt: FieldValue.serverTimestamp(),
      });
      res.json({ ok: true, draftId, status: "CANCELLED" });
    }
  );

  /**
   * POST /api/tasks/:taskId/notify
   * Sends WhatsApp task_assignment messages for a task (Admin or Task Manager/Creator).
   */
  router.post(
    "/tasks/:taskId/notify",
    requireRole("ADMIN", "MANAGER"),
    async (req: Request, res: Response) => {
      const parsed = notifySchema.safeParse(req.body || {});
      if (!parsed.success) {
        res.status(400).json({ error: "Invalid request payload." });
        return;
      }

      const taskId = String(req.params.taskId);
      if (!isValidDocIdParam(taskId)) {
        res.status(400).json({ error: "Invalid taskId parameter." });
        return;
      }
      const actor = req.authContext!;
      const taskSnap = await firebase.db.collection("tasks").doc(taskId).get();
      if (!taskSnap.exists) {
        res.status(404).json({ error: "Task not found." });
        return;
      }
      const task = taskSnap.data() as TaskDoc;
      if (
        actor.role !== "ADMIN" &&
        task.createdBy !== actor.uid &&
        !task.managerUids?.includes(actor.uid)
      ) {
        res.status(403).json({ error: "You do not manage this task." });
        return;
      }

      try {
        const results = await service.sendWhatsAppTaskAssignment({
          taskId,
          actorUid: actor.uid,
          assignmentIds: parsed.data.assignmentIds,
        });
        res.json({ ok: true, taskId, results });
      } catch (err) {
        res.status(500).json({
          error: err instanceof Error ? err.message : "Failed to notify assignees.",
        });
      }
    }
  );

  /**
   * POST /api/tasks/:taskId/assignments/:assignmentId/remind
   * Triggers a manual WhatsApp reminder (Admin or Assignment Manager).
   */
  router.post(
    "/tasks/:taskId/assignments/:assignmentId/remind",
    requireRole("ADMIN", "MANAGER"),
    async (req: Request, res: Response) => {
      const taskId = String(req.params.taskId);
      const assignmentId = String(req.params.assignmentId);
      if (!isValidDocIdParam(taskId) || !isValidDocIdParam(assignmentId)) {
        res.status(400).json({ error: "Invalid taskId or assignmentId parameter." });
        return;
      }
      const actor = req.authContext!;

      const assignSnap = await firebase.db
        .collection("taskAssignments")
        .doc(assignmentId)
        .get();
      if (!assignSnap.exists) {
        res.status(404).json({ error: "Assignment not found." });
        return;
      }
      const assignment = assignSnap.data() as TaskAssignmentDoc;
      if (assignment.taskId !== taskId) {
        res.status(400).json({ error: "Assignment does not match taskId." });
        return;
      }
      const managesAssignment =
        assignment.managerId === actor.uid ||
        assignment.createdBy === actor.uid ||
        (assignment.viewerUids?.includes(actor.uid) && assignment.employeeId !== actor.uid);
      if (actor.role !== "ADMIN" && !managesAssignment) {
        res.status(403).json({ error: "You do not manage this assignment." });
        return;
      }

      try {
        const isOverdue = assignment.deadlineAt.toMillis() < Date.now();
        const out = await service.sendWhatsAppReminder({
          assignmentId,
          actorUid: actor.uid,
          reminderType: isOverdue ? "OVERDUE" : "MANUAL",
          force: true,
        });
        res.json({ ok: out.sent, ...out });
      } catch (err) {
        res.status(500).json({
          error: err instanceof Error ? err.message : "Failed to send reminder.",
        });
      }
    }
  );

  /**
   * POST /api/tasks/:taskId/assignments/:assignmentId/review
   * Manager/Admin approval or rejection with WhatsApp & FCM notification.
   */
  router.post(
    "/tasks/:taskId/assignments/:assignmentId/review",
    requireRole("ADMIN", "MANAGER"),
    async (req: Request, res: Response) => {
      const parsed = reviewSchema.safeParse(req.body);
      if (!parsed.success) {
        res.status(400).json({ error: "Invalid review payload." });
        return;
      }

      const taskId = String(req.params.taskId);
      const assignmentId = String(req.params.assignmentId);
      if (!isValidDocIdParam(taskId) || !isValidDocIdParam(assignmentId)) {
        res.status(400).json({ error: "Invalid taskId or assignmentId parameter." });
        return;
      }
      const actor = req.authContext!;

      const assignSnap = await firebase.db
        .collection("taskAssignments")
        .doc(assignmentId)
        .get();
      if (!assignSnap.exists) {
        res.status(404).json({ error: "Assignment not found." });
        return;
      }
      const assignment = assignSnap.data() as TaskAssignmentDoc;
      if (assignment.taskId !== taskId) {
        res.status(400).json({ error: "Assignment does not match taskId." });
        return;
      }
      const canManageAssignment =
        assignment.employeeId !== actor.uid &&
        (assignment.managerId === actor.uid ||
          assignment.createdBy === actor.uid ||
          assignment.viewerUids?.includes(actor.uid));
      if (actor.role !== "ADMIN" && !canManageAssignment) {
        res.status(403).json({
          error:
            assignment.employeeId === actor.uid
              ? "Managers cannot self-approve or self-review their own assignment."
              : "You do not manage this assignment.",
        });
        return;
      }

      try {
        const dispatch = await service.reviewAssignment({
          taskId,
          assignmentId,
          actorUid: actor.uid,
          actorProfile: actor.profile,
          decision: parsed.data.decision,
          reviewRemarks: parsed.data.reviewRemarks,
        });
        res.json({ ok: true, decision: parsed.data.decision, dispatch });
      } catch (err) {
        res.status(500).json({
          error: err instanceof Error ? err.message : "Failed to review assignment.",
        });
      }
    }
  );

  // Multer error handler (e.g. file too large)
  router.use(
    (err: unknown, _req: Request, res: Response, next: express.NextFunction) => {
      if (err instanceof multer.MulterError) {
        res.status(400).json({ error: err.message });
        return;
      }
      next(err);
    }
  );

  return router;
}
