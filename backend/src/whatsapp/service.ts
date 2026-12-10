import crypto from "node:crypto";
import { FieldValue, Timestamp } from "firebase-admin/firestore";
import {
  FfmpegAudioProcessor,
  MAX_WHATSAPP_AUDIO_BYTES,
  TranscodeRunner,
} from "../ai/audioProcessor";
import { GeminiHealthStatus, GeminiTaskService } from "../ai/geminiService";
import { SpeechHealthStatus, SpeechToTextService } from "../ai/speechService";
import { AppConfig } from "../config";
import { FirebaseServices } from "../firebase";
import {
  CommandVerb,
  DEFAULT_ORGANIZATION_ID,
  IntegrationSettingsDoc,
  MetaWebhookPayload,
  ParsedCommand,
  SpeechLanguageCode,
  TaskAssignmentDoc,
  TaskDoc,
  TaskStatus,
  UserDoc,
  WhatsAppIntentClassification,
} from "../types";
import {
  getOrgScopedAssignment,
  getOrgScopedTask,
  listOrgScopedAssignmentsForTask,
  orgSubCollection,
} from "../tenant/tenantCollections";
import { normalizePhoneToE164, parseWhatsAppCommand } from "./commandParser";
import { DispatchResult, HealthCheckResult, WhatsAppProvider } from "./provider";
import {
  MetaOutboundPayload,
  buildCompletionAcknowledgementTemplate,
  buildHelloWorldTemplate,
  buildInWindowTaskActionButtons,
  buildTaskAssignmentTemplate,
  buildTaskReminderTemplate,
  buildTextReply,
} from "./templates";

const TWENTY_FOUR_HOURS_MS = 24 * 60 * 60 * 1000;
const AUTO_REMINDER_COOLDOWN_MS = 12 * 60 * 60 * 1000;
const MAX_AUTO_REMINDERS = 3;
const UNACCEPTED_THRESHOLD_MS = 4 * 60 * 60 * 1000;
const PRE_DEADLINE_WINDOW_MS = 6 * 60 * 60 * 1000;

export function isWithinCustomerServiceWindow(
  lastInboundAt?: Timestamp | null,
  nowMs: number = Date.now()
): boolean {
  if (!lastInboundAt) return false;
  const diff = nowMs - lastInboundAt.toMillis();
  return diff >= 0 && diff < TWENTY_FOUR_HOURS_MS;
}

export function formatDeadlineIST(ts?: Timestamp | null): string {
  if (!ts) return "No deadline specified";
  return (
    new Intl.DateTimeFormat("en-IN", {
      dateStyle: "medium",
      timeStyle: "short",
      timeZone: "Asia/Kolkata",
    }).format(ts.toDate()) + " IST"
  );
}

function logModeLabel(provider: WhatsAppProvider): string {
  return provider.mode === "LIVE" ? "LIVE" : "MOCK_MODE";
}

function isOpenTaskStatus(status: TaskStatus): boolean {
  return (
    status === "ASSIGNED" ||
    status === "ACCEPTED" ||
    status === "IN_PROGRESS" ||
    status === "BLOCKED" ||
    status === "REJECTED"
  );
}

export interface AssignmentDispatchSummary {
  assignmentId: string;
  employeeId: string;
  employeeName: string;
  deliveryStatus: string;
  externalMessageId: string;
  mode: string;
  errorMessage: string;
}

export interface ServiceDependencies {
  speechService?: SpeechToTextService;
  geminiService?: GeminiTaskService;
  audioProcessor?: TranscodeRunner;
}

export type WebhookIncomingMessage = NonNullable<
  NonNullable<
    NonNullable<
      NonNullable<MetaWebhookPayload["entry"]>[number]["changes"]
    >[number]["value"]
  >["messages"]
>[number];

export interface IntegrationHealthDashboardResponse {
  providerMode: "LIVE" | "MOCK";
  connected: boolean;
  status: string;
  details: string;
  graphApiVersion: string;
  businessPhoneDisplay?: string;
  verifiedName?: string;
  credentials: HealthCheckResult["credentials"];
  firebaseStatus: string;
  whatsappConnectionStatus: string;
  webhookStatus: string;
  webhookVerified: boolean;
  webhookProcessingMode: "CAPTURE_ONLY" | "AUTO_UPDATE_TASKS";
  lastWebhookVerifiedAt: string | null;
  lastWebhookReceivedAt: string | null;
  lastSuccessfulMessageAt: string | null;
  failedMessageCount: number;
  asrHealth: SpeechHealthStatus | null;
  geminiHealth: GeminiHealthStatus | null;
}

export interface SimpleWhatsAppHealthResponse {
  ok: boolean;
  backendStatus: "OK" | "ERROR";
  firebaseStatus: "CONNECTED" | "ERROR";
  webhookStatus: "NOT_CONFIGURED" | "AWAITING_VERIFICATION" | "CONNECTED";
  webhookVerified: boolean;
  webhookProcessingMode: "CAPTURE_ONLY" | "AUTO_UPDATE_TASKS";
  providerMode: "LIVE" | "MOCK";
  connectionStatus: string;
  connected: boolean;
  graphApiVersion: string;
  lastWebhookVerifiedAt: string | null;
  lastWebhookReceivedAt: string | null;
  lastTestMessageId: string | null;
  lastTestDeliveryStatus: string | null;
  lastTestRecipient: string | null;
  lastTestError: string | null;
  lastSuccessfulMessageAt: string | null;
  credentialsConfigured: {
    hasAccessToken: boolean;
    hasPhoneNumberId: boolean;
    hasBusinessAccountId: boolean;
    hasAppSecret: boolean;
    hasWebhookVerifyToken: boolean;
    allRequiredForLiveConfigured: boolean;
  };
}

export class FunscholarWhatsAppService {
  private readonly audioProcessor: TranscodeRunner;
  private webhookVerifiedMemory = false;

  constructor(
    private readonly config: AppConfig,
    private readonly firebase: FirebaseServices,
    private readonly provider: WhatsAppProvider,
    private readonly deps: ServiceDependencies = {}
  ) {
    this.audioProcessor = deps.audioProcessor || new FfmpegAudioProcessor();
  }

  private get db() {
    return this.firebase.db;
  }

  private async logWhatsAppMessage(params: {
    organizationId?: string;
    taskId: string;
    taskCode: string;
    assignmentId?: string;
    recipientUserId: string;
    recipientName: string;
    recipientPhoneE164: string;
    direction: "OUTBOUND" | "INBOUND";
    templateName: string;
    messageBody: string;
    deliveryStatus: string;
    mode: string;
    externalMessageId?: string;
    bsuid?: string | null;
    withinCustomerWindow?: boolean;
    aiIntent?: string;
    transcription?: string;
    errorMessage?: string;
    createdBy: string;
    viewerUids: string[];
  }): Promise<string> {
    const id = `wa_${crypto.randomUUID().replace(/-/g, "").slice(0, 12)}`;
    const orgId = params.organizationId || DEFAULT_ORGANIZATION_ID;
    await this.db
      .collection("whatsappMessages")
      .doc(id)
      .set({
        organizationId: orgId,
        taskId: params.taskId.slice(0, 128),
        taskCode: params.taskCode.slice(0, 40),
        ...(params.assignmentId ? { assignmentId: params.assignmentId.slice(0, 128) } : {}),
        recipientUserId: params.recipientUserId.slice(0, 128),
        recipientName: params.recipientName.slice(0, 100),
        recipientPhoneE164: params.recipientPhoneE164.slice(0, 25),
        direction: params.direction,
        templateName: params.templateName.slice(0, 80),
        messageBody: params.messageBody.slice(0, 2000),
        deliveryStatus: params.deliveryStatus.slice(0, 60),
        mode: params.mode.slice(0, 40),
        externalMessageId: (params.externalMessageId || "").slice(0, 150),
        bsuid: (params.bsuid || "").slice(0, 128),
        withinCustomerWindow: Boolean(params.withinCustomerWindow),
        ...(params.aiIntent ? { aiIntent: params.aiIntent.slice(0, 60) } : {}),
        ...(params.transcription ? { transcription: params.transcription.slice(0, 2000) } : {}),
        statusUpdatedAt: FieldValue.serverTimestamp(),
        errorMessage: (params.errorMessage || "").slice(0, 500),
        createdBy: params.createdBy.slice(0, 128),
        viewerUids: Array.from(new Set(params.viewerUids)).slice(0, 80),
        createdAt: FieldValue.serverTimestamp(),
      });
    return id;
  }

  private async logInboundAuditEvent(params: {
    wamid: string;
    senderPhoneE164: string;
    employeeId: string;
    messageType: string;
    eventCategory?: string;
    rawText: string;
    buttonId?: string;
    buttonTitle?: string;
    deliveryStatus?: string;
    errorMessage?: string;
    recipientId?: string;
    transcript?: string;
    aiIntent?: string;
    confidence?: number;
    taskCode?: string;
    resultingStatus?: string;
    captureOnly?: boolean;
    outcome: string;
  }): Promise<void> {
    const safeId = params.wamid.replace(/[^a-zA-Z0-9_-]/g, "_").slice(0, 128);
    if (!safeId) return;
    await this.db
      .collection("inboundWhatsAppEvents")
      .doc(safeId)
      .set(
        {
          wamid: params.wamid.slice(0, 150),
          senderPhoneE164: params.senderPhoneE164.slice(0, 25),
          employeeId: params.employeeId.slice(0, 128),
          messageType: params.messageType.slice(0, 40),
          ...(params.eventCategory
            ? { eventCategory: params.eventCategory.slice(0, 60) }
            : {}),
          rawText: params.rawText.slice(0, 2000),
          ...(params.buttonId ? { buttonId: params.buttonId.slice(0, 200) } : {}),
          ...(params.buttonTitle ? { buttonTitle: params.buttonTitle.slice(0, 200) } : {}),
          ...(params.deliveryStatus
            ? { deliveryStatus: params.deliveryStatus.slice(0, 60) }
            : {}),
          ...(params.errorMessage
            ? { errorMessage: params.errorMessage.slice(0, 500) }
            : {}),
          ...(params.recipientId ? { recipientId: params.recipientId.slice(0, 40) } : {}),
          transcript: (params.transcript || "").slice(0, 2000),
          aiIntent: (params.aiIntent || "").slice(0, 60),
          confidence: params.confidence ?? null,
          taskCode: (params.taskCode || "").slice(0, 40),
          resultingStatus: (params.resultingStatus || "").slice(0, 40),
          captureOnly: Boolean(params.captureOnly),
          outcome: params.outcome.slice(0, 200),
          processedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
  }

  private async logTaskEvent(params: {
    organizationId?: string;
    taskId: string;
    taskCode: string;
    assignmentId: string;
    actorId: string;
    actorName: string;
    actorRole: "ADMIN" | "MANAGER" | "EMPLOYEE";
    eventType: string;
    message: string;
    viewerUids: string[];
  }): Promise<void> {
    const id = `evt_${crypto.randomUUID().replace(/-/g, "").slice(0, 12)}`;
    const orgId = params.organizationId || DEFAULT_ORGANIZATION_ID;
    const payload = {
      organizationId: orgId,
      taskId: params.taskId.slice(0, 128),
      taskCode: params.taskCode.slice(0, 40),
      assignmentId: params.assignmentId.slice(0, 128),
      actorId: params.actorId.slice(0, 128),
      actorName: params.actorName.slice(0, 100),
      actorRole: params.actorRole,
      eventType: params.eventType.slice(0, 60),
      message: params.message.slice(0, 1000),
      viewerUids: Array.from(new Set(params.viewerUids)).slice(0, 80),
      createdAt: FieldValue.serverTimestamp(),
    };
    const orgSnap = await this.db.collection("organizations").doc(orgId).get();
    if (orgSnap.exists) {
      await orgSubCollection(this.db, orgId, "taskEvents").doc(id).set(payload);
    } else {
      await this.db.collection("taskEvents").doc(id).set(payload);
    }
  }

  async syncEmployeeOpenTaskCount(
    employeeUid: string,
    organizationId: string = DEFAULT_ORGANIZATION_ID
  ): Promise<void> {
    if (!employeeUid) return;
    try {
      const orgSnap = await orgSubCollection(this.db, organizationId, "taskAssignments")
        .where("employeeId", "==", employeeUid)
        .get();
      const legacySnap =
        orgSnap.empty && organizationId === DEFAULT_ORGANIZATION_ID
          ? await this.db
              .collection("taskAssignments")
              .where("employeeId", "==", employeeUid)
              .get()
          : null;
      const docs = orgSnap.empty && legacySnap ? legacySnap.docs : orgSnap.docs;
      const openCount = docs.filter((d) =>
        isOpenTaskStatus((d.data() as TaskAssignmentDoc).status)
      ).length;

      const userRef = this.db.collection("users").doc(employeeUid);
      const rootEmpRef = this.db.collection("employees").doc(employeeUid);
      const orgEmpRef = orgSubCollection(this.db, organizationId, "employees").doc(employeeUid);
      const [userSnap, rootEmpSnap, orgEmpSnap] = await Promise.all([
        userRef.get(),
        rootEmpRef.get(),
        orgEmpRef.get(),
      ]);
      const updates = {
        currentOpenTaskCount: openCount,
        updatedAt: FieldValue.serverTimestamp(),
      };
      if (orgEmpSnap.exists) await orgEmpRef.update(updates);
      if (organizationId === DEFAULT_ORGANIZATION_ID) {
        if (userSnap.exists) await userRef.update(updates);
        if (rootEmpSnap.exists) await rootEmpRef.update(updates);
      }
    } catch {
      // Non-critical denormalized counter refresh
    }
  }

  private async getIntegrationSettings(
    organizationId: string = DEFAULT_ORGANIZATION_ID
  ): Promise<IntegrationSettingsDoc | null> {
    const orgSnap = await orgSubCollection(this.db, organizationId, "settings")
      .doc("integration")
      .get();
    if (orgSnap.exists) {
      return orgSnap.data() as IntegrationSettingsDoc;
    }
    if (organizationId === DEFAULT_ORGANIZATION_ID) {
      const snap = await this.db.collection("integrationSettings").doc("global").get();
      return snap.exists ? (snap.data() as IntegrationSettingsDoc) : null;
    }
    return null;
  }

  private async sendFcmPushIfEligible(
    user: UserDoc | null,
    title: string,
    body: string,
    data: Record<string, string>
  ): Promise<void> {
    if (!user?.notificationsEnabled || !user.fcmToken) return;
    try {
      await this.firebase.messaging.send({
        token: user.fcmToken,
        notification: { title, body },
        data,
      });
    } catch {
      // Push notifications are optional and must never block task workflows
    }
  }

  /**
   * Explicit Module 10 named API: sends WhatsApp task assignment notification(s).
   */
  async sendWhatsAppTaskAssignment(params: {
    organizationId?: string;
    taskId: string;
    actorUid: string;
    assignmentIds?: string[];
  }): Promise<AssignmentDispatchSummary[]> {
    return this.notifyTaskAssignments(params);
  }

  /**
   * Dispatches WhatsApp task assignment notifications to all (or selected) assignees of a task.
   */
  async notifyTaskAssignments(params: {
    organizationId?: string;
    taskId: string;
    actorUid: string;
    assignmentIds?: string[];
  }): Promise<AssignmentDispatchSummary[]> {
    const orgId = params.organizationId || DEFAULT_ORGANIZATION_ID;
    const { snap: taskSnap } = await getOrgScopedTask(this.db, orgId, params.taskId);
    if (!taskSnap.exists) {
      throw new Error(`Task ${params.taskId} not found.`);
    }
    const task = taskSnap.data() as TaskDoc;

    const { docs: assignDocs } = await listOrgScopedAssignmentsForTask(
      this.db,
      orgId,
      params.taskId
    );

    const assignments = assignDocs
      .filter(
        (d) =>
          !params.assignmentIds ||
          params.assignmentIds.length === 0 ||
          params.assignmentIds.includes(d.id)
      )
      .map((d) => ({ id: d.id, ref: d.ref, data: d.data() as TaskAssignmentDoc }));

    const summaries: AssignmentDispatchSummary[] = [];

    for (const item of assignments) {
      const a = item.data;
      const [userSnap, orgEmpSnap] = await Promise.all([
        this.db.collection("users").doc(a.employeeId).get(),
        orgSubCollection(this.db, orgId, "employees").doc(a.employeeId).get(),
      ]);
      const user = userSnap.exists ? (userSnap.data() as UserDoc) : null;
      const orgEmpPhone = (orgEmpSnap.data()?.whatsappNumber as string | undefined) || "";
      const phone = user?.whatsappNumber || orgEmpPhone || a.employeeWhatsapp || "";
      const bsuid = user?.whatsappBsuid || null;
      const inWindow = isWithinCustomerServiceWindow(user?.lastWhatsappInboundAt);

      const { payload, previewBody } = buildTaskAssignmentTemplate(
        {
          employeeName: a.employeeName,
          taskCode: a.taskCode,
          taskTitle: task.title,
          taskDescription: task.description || "See Funscholar app for details.",
          priority: task.priority,
          deadlineFormatted: formatDeadlineIST(task.deadlineAt),
          instructions: task.additionalInstructions || "Follow standard SOP.",
        },
        this.config.metaTemplateLanguage
      );

      const dispatchRes = await this.provider.sendMessage(
        { phoneE164: phone, bsuid },
        payload
      );

      if (dispatchRes.externalMessageId) {
        await item.ref.update({
          lastOutgoingMessageId: dispatchRes.externalMessageId.slice(0, 150),
          updatedAt: FieldValue.serverTimestamp(),
        });
      }

      await this.logWhatsAppMessage({
        organizationId: orgId,
        taskId: params.taskId,
        taskCode: a.taskCode,
        assignmentId: item.id,
        recipientUserId: a.employeeId,
        recipientName: a.employeeName,
        recipientPhoneE164: phone,
        direction: "OUTBOUND",
        templateName: "task_assignment",
        messageBody: previewBody,
        deliveryStatus: dispatchRes.deliveryStatus,
        mode: logModeLabel(this.provider),
        externalMessageId: dispatchRes.externalMessageId,
        bsuid,
        withinCustomerWindow: inWindow,
        errorMessage: dispatchRes.errorMessage,
        createdBy: params.actorUid,
        viewerUids: a.viewerUids,
      });

      await this.syncEmployeeOpenTaskCount(a.employeeId, orgId);

      await this.sendFcmPushIfEligible(
        user,
        `New Task: ${a.taskCode}`,
        `${task.title} (${task.priority})`,
        { taskId: params.taskId, taskCode: a.taskCode }
      );

      summaries.push({
        assignmentId: item.id,
        employeeId: a.employeeId,
        employeeName: a.employeeName,
        deliveryStatus: dispatchRes.deliveryStatus,
        externalMessageId: dispatchRes.externalMessageId,
        mode: logModeLabel(this.provider),
        errorMessage: dispatchRes.errorMessage,
      });
    }

    return summaries;
  }

  /**
   * Explicit Module 10 named API: sends WhatsApp reminder for an assignment.
   */
  async sendWhatsAppReminder(params: {
    organizationId?: string;
    assignmentId: string;
    actorUid: string;
    reminderType: "MANUAL" | "UNACCEPTED" | "PRE_DEADLINE" | "OVERDUE";
    force?: boolean;
  }) {
    return this.sendReminderForAssignment(params);
  }

  /**
   * Sends a manual or scheduled reminder for an assignment using overdue_task or task_reminder template.
   */
  async sendReminderForAssignment(params: {
    organizationId?: string;
    assignmentId: string;
    actorUid: string;
    reminderType: "MANUAL" | "UNACCEPTED" | "PRE_DEADLINE" | "OVERDUE";
    force?: boolean;
  }): Promise<{ sent: boolean; reason?: string; result?: DispatchResult }> {
    const orgId = params.organizationId || DEFAULT_ORGANIZATION_ID;
    const { ref: assignRef, snap: assignSnap } = await getOrgScopedAssignment(
      this.db,
      orgId,
      params.assignmentId
    );
    if (!assignSnap.exists) {
      return { sent: false, reason: "Assignment not found" };
    }
    const a = assignSnap.data() as TaskAssignmentDoc;

    if (
      a.status === "APPROVED" ||
      a.status === "CANCELLED" ||
      a.status === "DECLINED" ||
      a.status === "COMPLETED" ||
      a.status === "COMPLETION_SUBMITTED"
    ) {
      return { sent: false, reason: `Status is ${a.status}` };
    }

    const nowMs = Date.now();
    const count = a.reminderCount || 0;
    if (!params.force) {
      if (count >= MAX_AUTO_REMINDERS) {
        return { sent: false, reason: "Max automated reminder limit reached" };
      }
      if (
        a.lastReminderAt &&
        nowMs - a.lastReminderAt.toMillis() < AUTO_REMINDER_COOLDOWN_MS
      ) {
        return { sent: false, reason: "Cooldown active" };
      }
      if (
        a.reminderTypeLastSent === params.reminderType &&
        params.reminderType !== "OVERDUE"
      ) {
        return { sent: false, reason: `Already sent ${params.reminderType} reminder` };
      }
    }

    const [userSnap, orgEmpSnap] = await Promise.all([
      this.db.collection("users").doc(a.employeeId).get(),
      orgSubCollection(this.db, a.organizationId || orgId, "employees").doc(a.employeeId).get(),
    ]);
    const user = userSnap.exists ? (userSnap.data() as UserDoc) : null;
    const orgEmpPhone = (orgEmpSnap.data()?.whatsappNumber as string | undefined) || "";
    const phone = user?.whatsappNumber || orgEmpPhone || a.employeeWhatsapp || "";
    const bsuid = user?.whatsappBsuid || null;
    const inWindow = isWithinCustomerServiceWindow(user?.lastWhatsappInboundAt, nowMs);

    const templateName =
      params.reminderType === "OVERDUE" ? "overdue_task" : "task_reminder";
    const { payload, previewBody } = buildTaskReminderTemplate(
      templateName,
      {
        employeeName: a.employeeName,
        taskCode: a.taskCode,
        taskTitle: a.taskTitle,
        priority: a.priority,
        deadlineFormatted: formatDeadlineIST(a.deadlineAt),
      },
      this.config.metaTemplateLanguage
    );

    const dispatchRes = await this.provider.sendMessage(
      { phoneE164: phone, bsuid },
      payload
    );

    await assignRef.update({
      lastReminderAt: FieldValue.serverTimestamp(),
      reminderTypeLastSent: params.reminderType,
      reminderCount: FieldValue.increment(1),
      ...(dispatchRes.externalMessageId
        ? { lastOutgoingMessageId: dispatchRes.externalMessageId.slice(0, 150) }
        : {}),
      updatedAt: FieldValue.serverTimestamp(),
    });

    await this.logWhatsAppMessage({
      organizationId: a.organizationId || orgId,
      taskId: a.taskId,
      taskCode: a.taskCode,
      assignmentId: params.assignmentId,
      recipientUserId: a.employeeId,
      recipientName: a.employeeName,
      recipientPhoneE164: phone,
      direction: "OUTBOUND",
      templateName,
      messageBody: previewBody,
      deliveryStatus: dispatchRes.deliveryStatus,
      mode: logModeLabel(this.provider),
      externalMessageId: dispatchRes.externalMessageId,
      bsuid,
      withinCustomerWindow: inWindow,
      errorMessage: dispatchRes.errorMessage,
      createdBy: params.actorUid,
      viewerUids: a.viewerUids,
    });

    await this.logTaskEvent({
      organizationId: a.organizationId || orgId,
      taskId: a.taskId,
      taskCode: a.taskCode,
      assignmentId: params.assignmentId,
      actorId: params.actorUid,
      actorName: params.actorUid === "system_scheduler" ? "Reminder Scheduler" : "Manager",
      actorRole: "MANAGER",
      eventType: `REMINDER_${params.reminderType}`,
      message: `Sent ${templateName} WhatsApp reminder to ${a.employeeName} (${dispatchRes.mode}).`,
      viewerUids: a.viewerUids,
    });

    await this.sendFcmPushIfEligible(
      user,
      `${params.reminderType === "OVERDUE" ? "Overdue Task" : "Task Reminder"}: ${a.taskCode}`,
      a.taskTitle,
      { taskId: a.taskId, taskCode: a.taskCode }
    );

    return { sent: true, result: dispatchRes };
  }

  /**
   * Scans open assignments for overdue, pre-deadline, or unaccepted tasks with anti-spam safeguards.
   */
  async runScheduledReminders(): Promise<{
    runId: string;
    scanned: number;
    sentCount: number;
    skippedCount: number;
  }> {
    const nowMs = Date.now();
    const seenKeys = new Set<string>();
    const groupSnap = await this.db
      .collectionGroup("taskAssignments")
      .where("status", "in", ["ASSIGNED", "ACCEPTED", "IN_PROGRESS", "BLOCKED", "REJECTED"])
      .get();

    let sentCount = 0;
    let skippedCount = 0;

    for (const doc of groupSnap.docs) {
      const a = doc.data() as TaskAssignmentDoc;
      const docOrgId = a.organizationId || DEFAULT_ORGANIZATION_ID;
      const dedupeKey = `${docOrgId}:${doc.id}`;
      // Prefer org-scoped path over legacy root duplicate if both exist
      const isOrgScopedPath = doc.ref.path.startsWith("organizations/");
      if (seenKeys.has(dedupeKey)) continue;
      if (!isOrgScopedPath && seenKeys.has(`org:${dedupeKey}`)) continue;
      seenKeys.add(dedupeKey);
      if (isOrgScopedPath) seenKeys.add(`org:${dedupeKey}`);

      const deadlineMs = a.deadlineAt?.toMillis() ?? Number.MAX_SAFE_INTEGER;
      const createdMs = a.createdAt?.toMillis() ?? nowMs;

      let reminderType: "OVERDUE" | "PRE_DEADLINE" | "UNACCEPTED" | null = null;
      if (deadlineMs < nowMs) {
        reminderType = "OVERDUE";
      } else if (deadlineMs - nowMs <= PRE_DEADLINE_WINDOW_MS) {
        reminderType = "PRE_DEADLINE";
      } else if (
        a.status === "ASSIGNED" &&
        nowMs - createdMs >= UNACCEPTED_THRESHOLD_MS
      ) {
        reminderType = "UNACCEPTED";
      }

      if (!reminderType) {
        skippedCount += 1;
        continue;
      }

      const res = await this.sendReminderForAssignment({
        organizationId: docOrgId,
        assignmentId: doc.id,
        actorUid: "system_scheduler",
        reminderType,
        force: false,
      });
      if (res.sent) {
        sentCount += 1;
      } else {
        skippedCount += 1;
      }
    }

    const runId = `run_${crypto.randomUUID().replace(/-/g, "").slice(0, 12)}`;
    await this.db
      .collection("reminderRuns")
      .doc(runId)
      .set({
        runId,
        mode: logModeLabel(this.provider),
        sentCount,
        skippedCount,
        createdAt: FieldValue.serverTimestamp(),
      });

    return {
      runId,
      scanned: groupSnap.size,
      sentCount,
      skippedCount,
    };
  }

  /**
   * Approves or rejects an employee's submitted assignment and notifies the employee via WhatsApp & FCM.
   */
  async reviewAssignment(params: {
    organizationId?: string;
    taskId: string;
    assignmentId: string;
    actorUid: string;
    actorProfile: UserDoc;
    decision: "APPROVED" | "REJECTED";
    reviewRemarks: string;
  }): Promise<DispatchResult> {
    const orgId = params.organizationId || DEFAULT_ORGANIZATION_ID;
    const [{ ref: taskRef, snap: taskSnap }, { ref: assignRef, snap: assignSnap }] =
      await Promise.all([
        getOrgScopedTask(this.db, orgId, params.taskId),
        getOrgScopedAssignment(this.db, orgId, params.assignmentId),
      ]);
    if (!taskSnap.exists || !assignSnap.exists) {
      throw new Error("Task or assignment not found.");
    }
    const task = taskSnap.data() as TaskDoc;
    const assignment = assignSnap.data() as TaskAssignmentDoc;

    if (assignment.taskId !== params.taskId) {
      throw new Error("Assignment does not belong to specified task.");
    }

    const cleanRemarks = params.reviewRemarks.trim().slice(0, 2000);

    await assignRef.update({
      status: params.decision,
      reviewRemarks: cleanRemarks,
      ...(params.decision === "APPROVED"
        ? { completedAt: FieldValue.serverTimestamp() }
        : {}),
      updatedAt: FieldValue.serverTimestamp(),
    });

    await this.syncEmployeeOpenTaskCount(assignment.employeeId, orgId);

    const { docs: allAssignDocs } = await listOrgScopedAssignmentsForTask(
      this.db,
      orgId,
      params.taskId
    );

    const allAssignments = allAssignDocs.map((d) => ({
      id: d.id,
      status:
        d.id === params.assignmentId
          ? params.decision
          : ((d.data() as TaskAssignmentDoc).status as TaskStatus),
    }));

    const allApproved =
      params.decision === "APPROVED" &&
      allAssignments.every((a) => a.status === "APPROVED");

    if (allApproved) {
      await taskRef.update({
        status: "APPROVED",
        completedAt: FieldValue.serverTimestamp(),
        completionRemarks: cleanRemarks,
        updatedAt: FieldValue.serverTimestamp(),
      });
    } else if (params.decision === "REJECTED" && allAssignments.length <= 1) {
      await taskRef.update({
        status: "REJECTED",
        updatedAt: FieldValue.serverTimestamp(),
      });
    }

    await this.logTaskEvent({
      organizationId: orgId,
      taskId: params.taskId,
      taskCode: task.taskCode,
      assignmentId: params.assignmentId,
      actorId: params.actorUid,
      actorName: params.actorProfile.name || "Reviewer",
      actorRole: params.actorProfile.role,
      eventType: `REVIEW_${params.decision}`,
      message: `${params.actorProfile.name} marked ${assignment.employeeName}'s assignment as ${params.decision}. ${cleanRemarks}`.trim(),
      viewerUids: task.viewerUids,
    });

    const empSnap = await this.db.collection("users").doc(assignment.employeeId).get();
    const emp = empSnap.exists ? (empSnap.data() as UserDoc) : null;
    const phone = emp?.whatsappNumber || assignment.employeeWhatsapp || "";
    const bsuid = emp?.whatsappBsuid || null;
    const inWindow = isWithinCustomerServiceWindow(emp?.lastWhatsappInboundAt);

    let payload: MetaOutboundPayload;
    let bodyText: string;
    const templateUsed = inWindow ? "session_review_notice" : "task_reminder";

    if (inWindow) {
      const verdictText =
        params.decision === "APPROVED"
          ? `Approved: Task ${task.taskCode} (${task.title}) has been verified and approved.${cleanRemarks ? ` Remarks: ${cleanRemarks}` : ""}`
          : `Action Required: Task ${task.taskCode} (${task.title}) was returned for rework.${cleanRemarks ? ` Remarks: ${cleanRemarks}` : ""} Reply START ${task.taskCode} to resume.`;
      bodyText = verdictText;
      payload =
        params.decision === "REJECTED"
          ? buildInWindowTaskActionButtons(
              `Task ${task.taskCode} Returned`,
              verdictText,
              task.taskCode,
              [
                { verb: "START", title: "Resume Task" },
                { verb: "HELP", title: "Ask Help" },
              ]
            )
          : buildTextReply(verdictText);
    } else {
      const built = buildTaskReminderTemplate(
        "task_reminder",
        {
          employeeName: assignment.employeeName,
          taskCode: task.taskCode,
          taskTitle: `${task.title} [${params.decision}]`,
          priority: task.priority,
          deadlineFormatted: formatDeadlineIST(task.deadlineAt),
        },
        this.config.metaTemplateLanguage
      );
      payload = built.payload;
      bodyText = `${built.previewBody} (Decision: ${params.decision} ${cleanRemarks})`;
    }

    const dispatchRes = await this.provider.sendMessage(
      { phoneE164: phone, bsuid },
      payload
    );

    await this.logWhatsAppMessage({
      organizationId: orgId,
      taskId: params.taskId,
      taskCode: task.taskCode,
      assignmentId: params.assignmentId,
      recipientUserId: assignment.employeeId,
      recipientName: assignment.employeeName,
      recipientPhoneE164: phone,
      direction: "OUTBOUND",
      templateName: templateUsed,
      messageBody: bodyText,
      deliveryStatus: dispatchRes.deliveryStatus,
      mode: logModeLabel(this.provider),
      externalMessageId: dispatchRes.externalMessageId,
      bsuid,
      withinCustomerWindow: inWindow,
      errorMessage: dispatchRes.errorMessage,
      createdBy: params.actorUid,
      viewerUids: assignment.viewerUids,
    });

    await this.sendFcmPushIfEligible(
      emp,
      `Task ${task.taskCode} ${params.decision}`,
      cleanRemarks || task.title,
      { taskId: params.taskId, taskCode: task.taskCode }
    );

    return dispatchRes;
  }

  /**
   * Sends a single admin test message for verifying LIVE Cloud API connectivity.
   * Defaults to Meta's pre-approved hello_world template for initial onboarding.
   */
  async sendTestMessage(params: {
    organizationId?: string;
    toPhoneE164: string;
    actorUid: string;
    taskCode?: string;
    templateName?: "hello_world" | "task_assignment";
    languageCode?: string;
  }): Promise<DispatchResult & { templateName: string; toPhoneE164: string }> {
    const orgId = params.organizationId || DEFAULT_ORGANIZATION_ID;
    const cleanPhone = normalizePhoneToE164(params.toPhoneE164) || "";
    const testCode = params.taskCode || "CONNECTIVITY_TEST";
    const chosenTemplate = params.templateName || "hello_world";
    const built =
      chosenTemplate === "task_assignment"
        ? buildTaskAssignmentTemplate(
            {
              employeeName: "Integration Tester",
              taskCode: testCode,
              taskTitle: "WhatsApp Cloud API Connectivity Verification",
              taskDescription:
                "Automated configuration verification from Funscholar Task Manager.",
              priority: "MEDIUM",
              deadlineFormatted: formatDeadlineIST(Timestamp.now()),
              instructions: "No action required. Reply HELP to verify inbound webhook.",
            },
            params.languageCode || this.config.metaTemplateLanguage
          )
        : buildHelloWorldTemplate(params.languageCode || "en_US");

    const dispatchRes = await this.provider.sendMessage(
      { phoneE164: cleanPhone },
      built.payload
    );

    await this.logWhatsAppMessage({
      organizationId: orgId,
      taskId: testCode,
      taskCode: testCode,
      recipientUserId: params.actorUid,
      recipientName: "Integration Test",
      recipientPhoneE164: cleanPhone,
      direction: "OUTBOUND",
      templateName: chosenTemplate,
      messageBody: built.previewBody,
      deliveryStatus: dispatchRes.deliveryStatus,
      mode: logModeLabel(this.provider),
      externalMessageId: dispatchRes.externalMessageId,
      withinCustomerWindow: false,
      errorMessage: dispatchRes.errorMessage,
      createdBy: params.actorUid,
      viewerUids: [params.actorUid],
    });

    const testUpdate = {
      settingType: "WHATSAPP_CONFIG",
      organizationId: orgId,
      lastTestMessageId: dispatchRes.externalMessageId.slice(0, 150),
      lastTestDeliveryStatus: dispatchRes.deliveryStatus.slice(0, 60),
      lastTestRecipient: cleanPhone.slice(0, 25),
      lastTestError: dispatchRes.errorMessage.slice(0, 500),
      lastTestSentAt: FieldValue.serverTimestamp(),
      updatedBy: params.actorUid,
      updatedAt: FieldValue.serverTimestamp(),
    };

    const orgDocExists = (await this.db.collection("organizations").doc(orgId).get()).exists;
    if (orgDocExists) {
      await orgSubCollection(this.db, orgId, "whatsappConnections")
        .doc("default")
        .set(testUpdate, { merge: true })
        .catch(() => undefined);
    }
    if (orgId === DEFAULT_ORGANIZATION_ID) {
      await this.db
        .collection("systemSettings")
        .doc("whatsappConfig")
        .set(testUpdate, { merge: true })
        .catch(() => undefined);
    }

    return {
      ...dispatchRes,
      templateName: chosenTemplate,
      toPhoneE164: cleanPhone,
    };
  }

  /**
   * Atomically records a webhook event ID in Firestore; returns false if already processed (idempotency).
   */
  private async claimIdempotencyKey(
    docId: string,
    eventType: string,
    details: Record<string, unknown> = {}
  ): Promise<boolean> {
    const safeId = docId.replace(/[^a-zA-Z0-9_.\-:]/g, "_").slice(0, 128);
    try {
      await this.db
        .collection("whatsappWebhookEvents")
        .doc(safeId)
        .create({
          wamid: docId.slice(0, 150),
          eventType,
          ...details,
          processedAt: FieldValue.serverTimestamp(),
        });
      return true;
    } catch (err: unknown) {
      const code = (err as { code?: number | string })?.code;
      if (code === 6 || code === "already-exists") {
        return false;
      }
      throw err;
    }
  }

  /**
   * Strictly identifies an active employee by BSUID or normalized E.164 WhatsApp number (never display name).
   */
  private async findEmployeeByWhatsAppIdentity(
    phoneE164: string | null,
    bsuid: string | null
  ): Promise<(UserDoc & { id: string }) | null> {
    if (bsuid) {
      const byBsuid = await this.db
        .collection("users")
        .where("whatsappBsuid", "==", bsuid)
        .limit(1)
        .get();
      if (!byBsuid.empty) {
        const d = byBsuid.docs[0];
        return { ...(d.data() as UserDoc), id: d.id };
      }
    }

    if (phoneE164) {
      const byPhone = await this.db
        .collection("users")
        .where("whatsappNumber", "==", phoneE164)
        .limit(1)
        .get();
      if (!byPhone.empty) {
        const d = byPhone.docs[0];
        return { ...(d.data() as UserDoc), id: d.id };
      }

      const byOrgEmpPhone = await this.db
        .collectionGroup("employees")
        .where("whatsappNumber", "==", phoneE164)
        .limit(1)
        .get();
      if (!byOrgEmpPhone.empty) {
        const d = byOrgEmpPhone.docs[0];
        const e = d.data() as Record<string, unknown>;
        return {
          id: String(e.userId || d.id),
          userId: String(e.userId || d.id),
          name: String(e.fullName || "Employee"),
          email: String(e.email || ""),
          mobileNumber: String(e.mobileNumber || ""),
          whatsappNumber: String(e.whatsappNumber || phoneE164),
          activeOrganizationId: String(e.organizationId || DEFAULT_ORGANIZATION_ID),
          department: String(e.department || "Operations"),
          role: ((e.role as UserDoc["role"]) || "EMPLOYEE"),
          reportingManagerId: String(e.reportingManagerId || ""),
          reportingManagerName: String(e.reportingManagerName || ""),
          managerUids: Array.isArray(e.managerUids) ? (e.managerUids as string[]) : [],
          teamIds: Array.isArray(e.teamIds) ? (e.teamIds as string[]) : [],
          active: e.active !== false,
          notificationsEnabled: true,
          createdBy: String(e.createdBy || "system"),
        };
      }
    }

    return null;
  }

  private async resolveMessageContext(
    contextMessageId?: string,
    organizationId?: string
  ): Promise<{ taskCode: string | null; organizationId?: string }> {
    if (!contextMessageId) return { taskCode: null, organizationId };
    const msgSnap = await this.db
      .collection("whatsappMessages")
      .where("externalMessageId", "==", contextMessageId)
      .limit(1)
      .get();
    if (!msgSnap.empty) {
      const data = msgSnap.docs[0].data() || {};
      const taskCode = String(data.taskCode || "").trim().toUpperCase();
      const msgOrgId = String(data.organizationId || "").trim() || undefined;
      if (/^[A-Z0-9][A-Z0-9_-]{2,39}$/.test(taskCode)) {
        return { taskCode, organizationId: msgOrgId || organizationId };
      }
    }

    if (organizationId) {
      const orgAssignSnap = await orgSubCollection(this.db, organizationId, "taskAssignments")
        .where("lastOutgoingMessageId", "==", contextMessageId)
        .limit(1)
        .get();
      if (!orgAssignSnap.empty) {
        const assign = orgAssignSnap.docs[0].data() as TaskAssignmentDoc;
        return {
          taskCode: assign.taskCode,
          organizationId: assign.organizationId || organizationId,
        };
      }
    }

    const assignSnap = await this.db
      .collectionGroup("taskAssignments")
      .where("lastOutgoingMessageId", "==", contextMessageId)
      .limit(1)
      .get();
    if (!assignSnap.empty) {
      const doc = assignSnap.docs[0];
      const assign = doc.data() as TaskAssignmentDoc;
      const parentOrg = doc.ref.parent.parent?.id;
      return {
        taskCode: assign.taskCode,
        organizationId: parentOrg || assign.organizationId || organizationId,
      };
    }
    return { taskCode: null, organizationId };
  }

  private async findAssignmentForEmployee(
    taskCode: string,
    employeeUid: string,
    organizationId: string = DEFAULT_ORGANIZATION_ID
  ): Promise<{ id: string; ref: FirebaseFirestore.DocumentReference; data: TaskAssignmentDoc } | null> {
    const deterministicId = `${taskCode}_${employeeUid}`;
    const directScoped = await getOrgScopedAssignment(
      this.db,
      organizationId,
      deterministicId
    );
    if (directScoped.snap.exists) {
      return {
        id: directScoped.snap.id,
        ref: directScoped.ref,
        data: directScoped.snap.data() as TaskAssignmentDoc,
      };
    }

    const qOrg = await orgSubCollection(this.db, organizationId, "taskAssignments")
      .where("taskCode", "==", taskCode)
      .where("employeeId", "==", employeeUid)
      .limit(1)
      .get();
    if (!qOrg.empty) {
      const d = qOrg.docs[0];
      return { id: d.id, ref: d.ref, data: d.data() as TaskAssignmentDoc };
    }

    if (organizationId === DEFAULT_ORGANIZATION_ID) {
      const qSnap = await this.db
        .collection("taskAssignments")
        .where("taskCode", "==", taskCode)
        .where("employeeId", "==", employeeUid)
        .limit(1)
        .get();
      if (!qSnap.empty) {
        const d = qSnap.docs[0];
        return { id: d.id, ref: d.ref, data: d.data() as TaskAssignmentDoc };
      }
    }

    const groupSnap = await this.db
      .collectionGroup("taskAssignments")
      .where("taskCode", "==", taskCode)
      .where("employeeId", "==", employeeUid)
      .limit(5)
      .get();
    if (!groupSnap.empty) {
      const orgScopedDoc =
        groupSnap.docs.find((d) => d.ref.parent.parent?.id) || groupSnap.docs[0];
      return {
        id: orgScopedDoc.id,
        ref: orgScopedDoc.ref,
        data: orgScopedDoc.data() as TaskAssignmentDoc,
      };
    }

    return null;
  }

  private async listActiveAssignmentsForEmployee(
    employeeUid: string,
    organizationId: string = DEFAULT_ORGANIZATION_ID
  ): Promise<Array<{ id: string; ref: FirebaseFirestore.DocumentReference; data: TaskAssignmentDoc }>> {
    const orgSnap = await orgSubCollection(this.db, organizationId, "taskAssignments")
      .where("employeeId", "==", employeeUid)
      .get();
    const docs =
      !orgSnap.empty || organizationId !== DEFAULT_ORGANIZATION_ID
        ? orgSnap.docs
        : (
            await this.db
              .collection("taskAssignments")
              .where("employeeId", "==", employeeUid)
              .get()
          ).docs;

    return docs
      .map((d) => ({ id: d.id, ref: d.ref, data: d.data() as TaskAssignmentDoc }))
      .filter(
        (a) =>
          a.data.status !== "APPROVED" &&
          a.data.status !== "COMPLETED" &&
          a.data.status !== "CANCELLED"
      )
      .slice(0, 8);
  }

  private resolveUnambiguousTaskCodeForCommand(
    verb: CommandVerb,
    activeAssigns: Array<{ id: string; data: TaskAssignmentDoc }>
  ): string | null {
    if (verb === "HELP") return null;
    if (verb === "ACCEPT" || verb === "DECLINE") {
      const awaitingAcceptance = activeAssigns.filter((a) => a.data.status === "ASSIGNED");
      if (awaitingAcceptance.length === 1) {
        return awaitingAcceptance[0].data.taskCode;
      }
      if (awaitingAcceptance.length > 1) {
        return null;
      }
      return activeAssigns.length === 1 ? activeAssigns[0].data.taskCode : null;
    }
    if (verb === "START") {
      const startable = activeAssigns.filter(
        (a) => a.data.status === "ASSIGNED" || a.data.status === "ACCEPTED"
      );
      if (startable.length === 1) {
        return startable[0].data.taskCode;
      }
      if (startable.length > 1) {
        return null;
      }
      return activeAssigns.length === 1 ? activeAssigns[0].data.taskCode : null;
    }
    return activeAssigns.length === 1 ? activeAssigns[0].data.taskCode : null;
  }

  /**
   * Explicit Module 10 named API: sends WhatsApp confirmation message back to the employee.
   */
  async sendWhatsAppConfirmation(params: {
    organizationId?: string;
    employee: UserDoc & { id: string };
    taskId: string;
    taskCode: string;
    payload: MetaOutboundPayload;
    previewBody: string;
    templateName: string;
    viewerUids: string[];
    assignmentId?: string;
    aiIntent?: string;
  }): Promise<void> {
    const orgId =
      params.organizationId || params.employee.activeOrganizationId || DEFAULT_ORGANIZATION_ID;
    const res = await this.provider.sendMessage(
      { phoneE164: params.employee.whatsappNumber, bsuid: params.employee.whatsappBsuid },
      params.payload
    );

    if (res.externalMessageId && params.assignmentId) {
      const { ref } = await getOrgScopedAssignment(this.db, orgId, params.assignmentId);
      await ref
        .update({
          lastOutgoingMessageId: res.externalMessageId.slice(0, 150),
          updatedAt: FieldValue.serverTimestamp(),
        })
        .catch(() => undefined);
    }

    await this.logWhatsAppMessage({
      organizationId: orgId,
      taskId: params.taskId,
      taskCode: params.taskCode,
      assignmentId: params.assignmentId,
      recipientUserId: params.employee.userId || params.employee.id,
      recipientName: params.employee.name,
      recipientPhoneE164: params.employee.whatsappNumber,
      direction: "OUTBOUND",
      templateName: params.templateName,
      messageBody: params.previewBody,
      deliveryStatus: res.deliveryStatus,
      mode: logModeLabel(this.provider),
      externalMessageId: res.externalMessageId,
      bsuid: params.employee.whatsappBsuid,
      withinCustomerWindow: true,
      aiIntent: params.aiIntent,
      errorMessage: res.errorMessage,
      createdBy: "system_webhook",
      viewerUids: params.viewerUids,
    });
  }

  private async notifyReportingManager(params: {
    assignment: TaskAssignmentDoc;
    employee: UserDoc;
    headline: string;
    detail: string;
    eventType: string;
  }): Promise<void> {
    const managerId = params.assignment.managerId || params.employee.reportingManagerId;
    if (!managerId) return;
    const mgrSnap = await this.db.collection("users").doc(managerId).get();
    if (!mgrSnap.exists) return;
    const manager = mgrSnap.data() as UserDoc;

    await this.sendFcmPushIfEligible(manager, params.headline, params.detail, {
      taskId: params.assignment.taskId,
      taskCode: params.assignment.taskCode,
      eventType: params.eventType,
    });

    const mgrPhone = manager.whatsappNumber;
    const mgrBsuid = manager.whatsappBsuid || null;
    if (!mgrPhone && !mgrBsuid) return;

    const mgrInWindow = isWithinCustomerServiceWindow(manager.lastWhatsappInboundAt);
    let payload: MetaOutboundPayload;
    let bodyText: string;
    let templateName: string;

    if (mgrInWindow) {
      templateName = "session_manager_alert";
      bodyText = `${params.headline}\n${params.detail}`;
      payload = buildTextReply(bodyText);
    } else {
      templateName = "task_reminder";
      const built = buildTaskReminderTemplate(
        "task_reminder",
        {
          employeeName: manager.name || "Manager",
          taskCode: params.assignment.taskCode,
          taskTitle: `${params.assignment.taskTitle} (${params.eventType})`,
          priority: params.assignment.priority,
          deadlineFormatted: formatDeadlineIST(params.assignment.deadlineAt),
        },
        this.config.metaTemplateLanguage
      );
      payload = built.payload;
      bodyText = `${params.headline}: ${params.detail}`;
    }

    const dispatchRes = await this.provider.sendMessage(
      { phoneE164: mgrPhone, bsuid: mgrBsuid },
      payload
    );

    await this.logWhatsAppMessage({
      organizationId:
        params.assignment.organizationId ||
        params.employee.activeOrganizationId ||
        DEFAULT_ORGANIZATION_ID,
      taskId: params.assignment.taskId,
      taskCode: params.assignment.taskCode,
      recipientUserId: managerId,
      recipientName: manager.name,
      recipientPhoneE164: mgrPhone,
      direction: "OUTBOUND",
      templateName,
      messageBody: bodyText,
      deliveryStatus: dispatchRes.deliveryStatus,
      mode: logModeLabel(this.provider),
      externalMessageId: dispatchRes.externalMessageId,
      bsuid: mgrBsuid,
      withinCustomerWindow: mgrInWindow,
      errorMessage: dispatchRes.errorMessage,
      createdBy: "system_webhook",
      viewerUids: params.assignment.viewerUids,
    });
  }

  /**
   * Explicit Module 10 named API: updates task/assignment status from verified WhatsApp interaction.
   */
  async updateTaskFromWhatsApp(params: {
    organizationId?: string;
    employee: UserDoc & { id: string };
    cmd: ParsedCommand;
    transcript?: string;
    aiIntent?: string;
  }): Promise<{ outcome: string; resultingStatus?: string; taskCode?: string }> {
    const empUid = params.employee.userId || params.employee.id;
    const requestedOrgId =
      params.organizationId || params.employee.activeOrganizationId || DEFAULT_ORGANIZATION_ID;
    const { cmd } = params;

    if (cmd.verb === "HELP" && !cmd.taskCode) {
      const activeAssigns = await this.listActiveAssignmentsForEmployee(empUid, requestedOrgId);
      const activeListText =
        activeAssigns.length === 0
          ? "You have no active open tasks right now."
          : activeAssigns
              .map((a) => `• ${a.data.taskCode}: ${a.data.taskTitle} [${a.data.status}]`)
              .join("\n");
      const helpMsg =
        `Funscholar Commands:\n` +
        `ACCEPT <TASK_ID>\nDECLINE <TASK_ID> [reason]\nSTART <TASK_ID>\nDONE <TASK_ID> [remarks]\nBLOCKED <TASK_ID> [reason]\nHELP <TASK_ID>\n\n` +
        `Your active tasks:\n${activeListText}`;
      await this.sendWhatsAppConfirmation({
        organizationId: requestedOrgId,
        employee: params.employee,
        taskId: "",
        taskCode: "",
        payload: buildTextReply(helpMsg),
        previewBody: helpMsg,
        templateName: "help_overview",
        viewerUids: [empUid],
      });
      return { outcome: "HELP_SENT" };
    }

    if (!cmd.verb || !cmd.taskCode) {
      // Shared number: another system answers free-text replies, so stay quiet instead of asking for a command.
      if (!this.config.clarificationAutoReply) {
        return { outcome: "CLARIFICATION_SKIPPED" };
      }
      const activeAssigns = await this.listActiveAssignmentsForEmployee(empUid, requestedOrgId);
      const examples =
        activeAssigns.length > 0
          ? `\nYour active task IDs: ${activeAssigns.map((a) => a.data.taskCode).join(", ")}`
          : "";
      const clarifyMsg =
        `Please specify a valid command and Task ID (for example: ACCEPT FS-2026-00001, START FS-2026-00001, DONE FS-2026-00001, BLOCKED FS-2026-00001, or HELP FS-2026-00001).${examples}`;
      await this.sendWhatsAppConfirmation({
        organizationId: requestedOrgId,
        employee: params.employee,
        taskId: "",
        taskCode: "",
        payload: buildTextReply(clarifyMsg),
        previewBody: clarifyMsg,
        templateName: "clarification_prompt",
        viewerUids: [empUid],
        aiIntent: params.aiIntent,
      });
      return { outcome: "CLARIFICATION_REQUESTED" };
    }

    const assignmentEntry = await this.findAssignmentForEmployee(cmd.taskCode, empUid, requestedOrgId);
    if (!assignmentEntry) {
      const { snap: taskExistsSnap } = await getOrgScopedTask(this.db, requestedOrgId, cmd.taskCode);
      const msgText = taskExistsSnap.exists
        ? `Access denied: Task ${cmd.taskCode} is not assigned to you.`
        : `Task ${cmd.taskCode} was not found. Reply HELP to see your active task IDs.`;
      await this.sendWhatsAppConfirmation({
        organizationId: requestedOrgId,
        employee: params.employee,
        taskId: taskExistsSnap.exists ? cmd.taskCode : "",
        taskCode: cmd.taskCode,
        payload: buildTextReply(msgText),
        previewBody: msgText,
        templateName: "unauthorized_or_missing_task",
        viewerUids: [empUid],
      });
      return {
        outcome: taskExistsSnap.exists ? "ACCESS_DENIED_NOT_ASSIGNED" : "TASK_NOT_FOUND",
        taskCode: cmd.taskCode,
      };
    }

    const assignment = assignmentEntry.data;
    const assignmentId = assignmentEntry.id;
    const orgId =
      assignmentEntry.ref.parent.parent?.id || assignment.organizationId || requestedOrgId;

    if (
      assignment.status === "APPROVED" ||
      assignment.status === "COMPLETED" ||
      assignment.status === "CANCELLED"
    ) {
      const lockedMsg = `Task ${cmd.taskCode} is already ${assignment.status} and can no longer be changed.`;
      await this.sendWhatsAppConfirmation({
        organizationId: orgId,
        employee: params.employee,
        taskId: assignment.taskId,
        taskCode: cmd.taskCode,
        payload: buildTextReply(lockedMsg),
        previewBody: lockedMsg,
        templateName: "terminal_status_notice",
        viewerUids: assignment.viewerUids,
        assignmentId,
      });
      return {
        outcome: "TERMINAL_STATUS_LOCKED",
        resultingStatus: assignment.status,
        taskCode: cmd.taskCode,
      };
    }

    if (cmd.verb === "HELP") {
      const { snap: taskSnap } = await getOrgScopedTask(this.db, orgId, assignment.taskId);
      const taskData = taskSnap.exists ? (taskSnap.data() as TaskDoc) : null;
      if (cmd.remarks) {
        await this.logTaskEvent({
          organizationId: orgId,
          taskId: assignment.taskId,
          taskCode: cmd.taskCode,
          assignmentId,
          actorId: empUid,
          actorName: params.employee.name,
          actorRole: params.employee.role || "EMPLOYEE",
          eventType: "WHATSAPP_HELP_QUESTION",
          message: `${params.employee.name} asked via WhatsApp: ${cmd.remarks}`,
          viewerUids: assignment.viewerUids,
        });
        await this.notifyReportingManager({
          assignment,
          employee: params.employee,
          headline: `Help requested on ${cmd.taskCode}`,
          detail: `${params.employee.name} asked: "${cmd.remarks}"`,
          eventType: "HELP_REQUESTED",
        });
      }
      const helpBody =
        `${cmd.taskCode}: ${assignment.taskTitle}\n` +
        `Status: ${assignment.status} • Priority: ${assignment.priority}\n` +
        `Deadline: ${formatDeadlineIST(assignment.deadlineAt)}\n` +
        (taskData?.additionalInstructions
          ? `Instructions: ${taskData.additionalInstructions}\n`
          : "") +
        `Reply: ACCEPT/DECLINE/START/DONE/BLOCKED ${cmd.taskCode}`;

      await this.sendWhatsAppConfirmation({
        organizationId: orgId,
        employee: params.employee,
        taskId: assignment.taskId,
        taskCode: cmd.taskCode,
        payload: buildInWindowTaskActionButtons(
          `Task ${cmd.taskCode}`,
          helpBody,
          cmd.taskCode,
          [
            { verb: "START", title: "IN PROGRESS" },
            { verb: "DONE", title: "DONE" },
            { verb: "BLOCKED", title: "BLOCKED" },
          ]
        ),
        previewBody: helpBody,
        templateName: "task_help_reply",
        viewerUids: assignment.viewerUids,
        assignmentId,
      });
      return {
        outcome: "TASK_HELP_SENT",
        resultingStatus: assignment.status,
        taskCode: cmd.taskCode,
      };
    }

    let nextStatus: TaskStatus;
    if (cmd.verb === "ACCEPT") {
      nextStatus = "ACCEPTED";
    } else if (cmd.verb === "DECLINE") {
      nextStatus = "DECLINED";
    } else if (cmd.verb === "START") {
      nextStatus = "IN_PROGRESS";
    } else if (cmd.verb === "DONE") {
      const settings = await this.getIntegrationSettings(orgId);
      const requireReview =
        settings?.requireManagerVerificationForCompletion !== false;
      nextStatus = requireReview ? "COMPLETION_SUBMITTED" : "COMPLETED";
    } else {
      nextStatus = "BLOCKED";
    }

    if (
      assignment.status === "COMPLETION_SUBMITTED" &&
      (nextStatus === "ACCEPTED" || nextStatus === "IN_PROGRESS" || nextStatus === "DECLINED")
    ) {
      const pendingReviewMsg = `Task ${cmd.taskCode} completion is already submitted and awaiting manager review. Reply HELP ${cmd.taskCode} or BLOCKED ${cmd.taskCode} if an issue arose.`;
      await this.sendWhatsAppConfirmation({
        organizationId: orgId,
        employee: params.employee,
        taskId: assignment.taskId,
        taskCode: cmd.taskCode,
        payload: buildTextReply(pendingReviewMsg),
        previewBody: pendingReviewMsg,
        templateName: "pending_review_notice",
        viewerUids: assignment.viewerUids,
        assignmentId,
      });
      return {
        outcome: "BACKWARD_TRANSITION_BLOCKED",
        resultingStatus: assignment.status,
        taskCode: cmd.taskCode,
      };
    }

    if (assignment.status === "IN_PROGRESS" && nextStatus === "ACCEPTED") {
      const alreadyInProgressMsg = `Task ${cmd.taskCode} is already IN_PROGRESS. Reply DONE ${cmd.taskCode} when completed or BLOCKED ${cmd.taskCode} if stuck.`;
      await this.sendWhatsAppConfirmation({
        organizationId: orgId,
        employee: params.employee,
        taskId: assignment.taskId,
        taskCode: cmd.taskCode,
        payload: buildTextReply(alreadyInProgressMsg),
        previewBody: alreadyInProgressMsg,
        templateName: "already_in_progress_notice",
        viewerUids: assignment.viewerUids,
        assignmentId,
      });
      return {
        outcome: "ALREADY_IN_PROGRESS",
        resultingStatus: assignment.status,
        taskCode: cmd.taskCode,
      };
    }

    const remarksToSave =
      cmd.remarks ||
      (nextStatus === "COMPLETION_SUBMITTED" || nextStatus === "COMPLETED"
        ? "Completion reported via WhatsApp"
        : nextStatus === "DECLINED"
          ? "Declined via WhatsApp"
          : nextStatus === "BLOCKED"
            ? "Blocked reported via WhatsApp"
            : assignment.employeeRemarks || "");

    const assignUpdates: Record<string, unknown> = {
      status: nextStatus,
      employeeRemarks: remarksToSave.slice(0, 2000),
      updatedAt: FieldValue.serverTimestamp(),
    };
    if (nextStatus === "ACCEPTED" && (assignment.status !== "ACCEPTED" || !assignment.acceptedAt)) {
      assignUpdates.acceptedAt = FieldValue.serverTimestamp();
    }
    if (nextStatus === "COMPLETION_SUBMITTED" || nextStatus === "COMPLETED") {
      assignUpdates.submittedAt = FieldValue.serverTimestamp();
      if (params.transcript) {
        assignUpdates.completionTranscript = params.transcript.slice(0, 4000);
      }
      if (nextStatus === "COMPLETED") {
        assignUpdates.completedAt = FieldValue.serverTimestamp();
      }
    }

    await assignmentEntry.ref.update(assignUpdates);

    await this.syncEmployeeOpenTaskCount(empUid, orgId);

    const { ref: taskRef, snap: taskSnap } = await getOrgScopedTask(
      this.db,
      orgId,
      assignment.taskId
    );
    const taskDoc = taskSnap.exists ? (taskSnap.data() as TaskDoc) : null;
    const { docs: allTaskAssignDocs } = await listOrgScopedAssignmentsForTask(
      this.db,
      orgId,
      assignment.taskId
    );
    const totalAssignees = Math.max(
      taskDoc?.assignedEmployeeIds?.length || 0,
      allTaskAssignDocs.length
    );
    if (taskDoc && totalAssignees <= 1) {
      await taskRef.update({
        status: nextStatus,
        completionRemarks: remarksToSave.slice(0, 2000),
        ...(nextStatus === "COMPLETED"
          ? { completedAt: FieldValue.serverTimestamp() }
          : {}),
        updatedAt: FieldValue.serverTimestamp(),
      });
    } else if (taskDoc) {
      await taskRef.update({
        updatedAt: FieldValue.serverTimestamp(),
      });
    }

    await this.logTaskEvent({
      organizationId: orgId,
      taskId: assignment.taskId,
      taskCode: cmd.taskCode,
      assignmentId,
      actorId: empUid,
      actorName: params.employee.name,
      actorRole: params.employee.role || "EMPLOYEE",
      eventType: `WHATSAPP_${nextStatus}`,
      message: `${params.employee.name} updated ${cmd.taskCode} to ${nextStatus} via WhatsApp${cmd.remarks ? `: "${cmd.remarks}"` : "."}`,
      viewerUids: assignment.viewerUids,
    });

    if (nextStatus === "COMPLETION_SUBMITTED" || nextStatus === "COMPLETED") {
      const ack = buildCompletionAcknowledgementTemplate(
        {
          employeeName: params.employee.name,
          taskCode: cmd.taskCode,
          taskTitle: assignment.taskTitle,
          submittedAtFormatted: formatDeadlineIST(Timestamp.now()),
        },
        this.config.metaTemplateLanguage
      );
      await this.sendWhatsAppConfirmation({
        organizationId: orgId,
        employee: params.employee,
        taskId: assignment.taskId,
        taskCode: cmd.taskCode,
        payload: ack.payload,
        previewBody: ack.previewBody,
        templateName: "completion_acknowledgement",
        viewerUids: assignment.viewerUids,
        assignmentId,
        aiIntent: params.aiIntent,
      });
      await this.notifyReportingManager({
        assignment,
        employee: params.employee,
        headline:
          nextStatus === "COMPLETED"
            ? `Task completed: ${cmd.taskCode}`
            : `Completion submitted: ${cmd.taskCode}`,
        detail: `${params.employee.name} reported ${cmd.taskCode} (${assignment.taskTitle}) as ${nextStatus}. Remarks: ${remarksToSave}`,
        eventType: nextStatus,
      });
    } else if (nextStatus === "DECLINED") {
      const askReasonText = cmd.remarks
        ? `${cmd.taskCode} marked DECLINED. Your reporting manager has been notified.`
        : `${cmd.taskCode} marked DECLINED. Please reply with your reason (e.g., BLOCKED ${cmd.taskCode} <reason> or a short note) so your manager can reassign.`;
      await this.sendWhatsAppConfirmation({
        organizationId: orgId,
        employee: params.employee,
        taskId: assignment.taskId,
        taskCode: cmd.taskCode,
        payload: buildTextReply(askReasonText),
        previewBody: askReasonText,
        templateName: "decline_acknowledgement",
        viewerUids: assignment.viewerUids,
        assignmentId,
        aiIntent: params.aiIntent,
      });
      await this.notifyReportingManager({
        assignment,
        employee: params.employee,
        headline: `Task Declined: ${cmd.taskCode}`,
        detail: `${params.employee.name} declined ${cmd.taskCode}: ${remarksToSave}`,
        eventType: "DECLINED",
      });
    } else if (nextStatus === "BLOCKED") {
      const replyText = `${cmd.taskCode} marked BLOCKED. Your reporting manager has been notified.`;
      await this.sendWhatsAppConfirmation({
        organizationId: orgId,
        employee: params.employee,
        taskId: assignment.taskId,
        taskCode: cmd.taskCode,
        payload: buildTextReply(replyText),
        previewBody: replyText,
        templateName: "blocked_acknowledgement",
        viewerUids: assignment.viewerUids,
        assignmentId,
        aiIntent: params.aiIntent,
      });
      await this.notifyReportingManager({
        assignment,
        employee: params.employee,
        headline: `Task Blocked: ${cmd.taskCode}`,
        detail: `${params.employee.name} reported ${cmd.taskCode} as BLOCKED: ${remarksToSave}`,
        eventType: "BLOCKED",
      });
    } else {
      const nextActionButtons =
        nextStatus === "ACCEPTED"
          ? [
              { verb: "START" as const, title: "IN PROGRESS" },
              { verb: "DONE" as const, title: "DONE" },
              { verb: "BLOCKED" as const, title: "BLOCKED" },
            ]
          : [
              { verb: "DONE" as const, title: "DONE" },
              { verb: "BLOCKED" as const, title: "BLOCKED" },
              { verb: "HELP" as const, title: "HELP" },
            ];
      const ackText = `${cmd.taskCode} updated to ${nextStatus}.`;
      await this.sendWhatsAppConfirmation({
        organizationId: orgId,
        employee: params.employee,
        taskId: assignment.taskId,
        taskCode: cmd.taskCode,
        payload: buildInWindowTaskActionButtons(
          `Updated: ${cmd.taskCode}`,
          ackText,
          cmd.taskCode,
          nextActionButtons
        ),
        previewBody: ackText,
        templateName: "status_update_confirmation",
        viewerUids: assignment.viewerUids,
        assignmentId,
        aiIntent: params.aiIntent,
      });
    }

    return {
      outcome: `UPDATED_${nextStatus}`,
      resultingStatus: nextStatus,
      taskCode: cmd.taskCode,
    };
  }

  /**
   * Explicit Module 10 named API: handles WhatsApp interactive/template button replies (YES/NO/IN PROGRESS/DONE).
   */
  async processWhatsAppButtonResponse(params: {
    employee: UserDoc & { id: string };
    msg: WebhookIncomingMessage;
    wamid: string;
    phoneE164: string;
    bsuid: string | null;
  }): Promise<{ outcome: string; resultingStatus?: string; taskCode?: string }> {
    const rawButtonInput =
      params.msg.type === "interactive"
        ? params.msg.interactive?.button_reply?.id ||
          params.msg.interactive?.button_reply?.title ||
          params.msg.interactive?.list_reply?.id ||
          params.msg.interactive?.list_reply?.title ||
          ""
        : params.msg.button?.payload || params.msg.button?.text || "";

    const empOrgId = params.employee.activeOrganizationId || DEFAULT_ORGANIZATION_ID;
    const msgContext = await this.resolveMessageContext(params.msg.context?.id, empOrgId);
    const targetOrgId = msgContext.organizationId || empOrgId;
    const cmd = parseWhatsAppCommand(rawButtonInput, "BUTTON", msgContext.taskCode);
    const empUid = params.employee.userId || params.employee.id;

    // Fallback: if unambiguous open assignment & button was plain YES/NO/IN PROGRESS without context match
    if (cmd.verb && !cmd.taskCode) {
      const active = await this.listActiveAssignmentsForEmployee(empUid, targetOrgId);
      cmd.taskCode = this.resolveUnambiguousTaskCodeForCommand(cmd.verb, active);
    }

    await this.logWhatsAppMessage({
      organizationId: targetOrgId,
      taskId: cmd.taskCode || "",
      taskCode: cmd.taskCode || "",
      recipientUserId: empUid,
      recipientName: params.employee.name,
      recipientPhoneE164: params.employee.whatsappNumber || params.phoneE164 || "",
      direction: "INBOUND",
      templateName: cmd.verb ? `button_${cmd.verb.toLowerCase()}` : "inbound_button",
      messageBody: rawButtonInput.slice(0, 2000),
      deliveryStatus: "RECEIVED",
      mode: logModeLabel(this.provider),
      externalMessageId: params.wamid,
      bsuid: params.bsuid,
      withinCustomerWindow: true,
      createdBy: empUid,
      viewerUids: [empUid, ...params.employee.managerUids],
    });

    return this.updateTaskFromWhatsApp({
      organizationId: targetOrgId,
      employee: params.employee,
      cmd,
    });
  }

  /**
   * Explicit Module 10 named API: downloads Meta audio, transcodes with ffmpeg, runs Speech-to-Text V2 + Gemini intent.
   */
  async processWhatsAppAudio(params: {
    employee: UserDoc & { id: string };
    msg: WebhookIncomingMessage;
    wamid: string;
    phoneE164: string;
    bsuid: string | null;
  }): Promise<{
    outcome: string;
    transcript?: string;
    aiIntent?: string;
    resultingStatus?: string;
    taskCode?: string;
  }> {
    const empUid = params.employee.userId || params.employee.id;
    const empOrgId = params.employee.activeOrganizationId || DEFAULT_ORGANIZATION_ID;
    const mediaId = params.msg.audio?.id || "";

    if (!mediaId || !this.provider.downloadMedia) {
      const msgText =
        "Voice notes cannot be downloaded in the current configuration. Please reply using text commands (e.g. DONE FS-2026-00001).";
      await this.sendWhatsAppConfirmation({
        organizationId: empOrgId,
        employee: params.employee,
        taskId: "",
        taskCode: "",
        payload: buildTextReply(msgText),
        previewBody: msgText,
        templateName: "audio_unsupported_notice",
        viewerUids: [empUid],
      });
      return { outcome: "AUDIO_DOWNLOAD_UNAVAILABLE" };
    }

    if (!this.deps.speechService) {
      const msgText =
        "Voice transcription service is not configured on the server. Please reply with text commands (e.g. DONE FS-2026-00001).";
      await this.sendWhatsAppConfirmation({
        organizationId: empOrgId,
        employee: params.employee,
        taskId: "",
        taskCode: "",
        payload: buildTextReply(msgText),
        previewBody: msgText,
        templateName: "audio_asr_unavailable",
        viewerUids: [empUid],
      });
      return { outcome: "ASR_UNAVAILABLE" };
    }

    try {
      const downloaded = await this.provider.downloadMedia(mediaId);
      const processed = await this.audioProcessor.toLinear16Wav(
        downloaded.buffer,
        downloaded.mimeType || params.msg.audio?.mime_type || "audio/ogg"
      );
      if (processed.byteSize > MAX_WHATSAPP_AUDIO_BYTES) {
        throw new Error("Voice note exceeds 16 MB size limit.");
      }

      const preferredLang: SpeechLanguageCode =
        params.employee.preferredLanguage || "en-IN";
      const altLangs = (["en-IN", "hi-IN", "bn-IN"] as SpeechLanguageCode[]).filter(
        (l) => l !== preferredLang
      );
      const asrResult = await this.deps.speechService.transcribeAudio({
        audioBytes: processed.wavBuffer,
        languageCode: preferredLang,
        alternativeLanguageCodes: altLangs,
      });

      const msgContext = await this.resolveMessageContext(params.msg.context?.id, empOrgId);
      const targetOrgId = msgContext.organizationId || empOrgId;
      const contextTaskCode = msgContext.taskCode;
      const activeAssigns = await this.listActiveAssignmentsForEmployee(empUid, targetOrgId);

      let classification: WhatsAppIntentClassification | null = null;
      if (this.deps.geminiService) {
        classification = await this.deps.geminiService.classifyWhatsAppIntent({
          text: asrResult.transcript,
          languageHint: preferredLang,
          activeAssignments: activeAssigns.map((a) => ({
            taskCode: a.data.taskCode,
            taskTitle: a.data.taskTitle,
            status: a.data.status,
          })),
        });
      }

      const cmd = this.intentToCommand(
        asrResult.transcript,
        "AUDIO",
        classification,
        contextTaskCode,
        activeAssigns
      );

      await this.logWhatsAppMessage({
        organizationId: targetOrgId,
        taskId: cmd.taskCode || "",
        taskCode: cmd.taskCode || "",
        recipientUserId: empUid,
        recipientName: params.employee.name,
        recipientPhoneE164: params.employee.whatsappNumber || params.phoneE164 || "",
        direction: "INBOUND",
        templateName: "inbound_voice_note",
        messageBody: `[Voice Note] ${asrResult.transcript}`.slice(0, 2000),
        deliveryStatus: "RECEIVED",
        mode: logModeLabel(this.provider),
        externalMessageId: params.wamid,
        bsuid: params.bsuid,
        withinCustomerWindow: true,
        aiIntent: classification?.intent,
        transcription: asrResult.transcript,
        createdBy: empUid,
        viewerUids: [empUid, ...params.employee.managerUids],
      });

      if (!cmd.verb) {
        // Non-mutating voice note update or question
        if (classification?.intent === "PROVIDE_UPDATE" && cmd.taskCode) {
          const entry = await this.findAssignmentForEmployee(cmd.taskCode, empUid, targetOrgId);
          if (entry) {
            const entryOrgId =
              entry.ref.parent.parent?.id || entry.data.organizationId || targetOrgId;
            await entry.ref.update({
              employeeRemarks: `Voice note: ${asrResult.transcript}`.slice(0, 2000),
              updatedAt: FieldValue.serverTimestamp(),
            });
            await this.logTaskEvent({
              organizationId: entryOrgId,
              taskId: entry.data.taskId,
              taskCode: cmd.taskCode,
              assignmentId: entry.id,
              actorId: empUid,
              actorName: params.employee.name,
              actorRole: params.employee.role || "EMPLOYEE",
              eventType: "WHATSAPP_VOICE_UPDATE",
              message: `${params.employee.name} sent voice note update: "${asrResult.transcript}"`,
              viewerUids: entry.data.viewerUids,
            });
            const ack = `Progress note recorded for ${cmd.taskCode}. Reply DONE ${cmd.taskCode} when fully completed.`;
            await this.sendWhatsAppConfirmation({
              organizationId: entryOrgId,
              employee: params.employee,
              taskId: entry.data.taskId,
              taskCode: cmd.taskCode,
              payload: buildTextReply(ack),
              previewBody: ack,
              templateName: "voice_update_logged",
              viewerUids: entry.data.viewerUids,
              assignmentId: entry.id,
              aiIntent: classification.intent,
            });
            return {
              outcome: "VOICE_UPDATE_LOGGED",
              transcript: asrResult.transcript,
              aiIntent: classification.intent,
              resultingStatus: entry.data.status,
              taskCode: cmd.taskCode,
            };
          }
        }

        const promptReply =
          `Voice note received: "${asrResult.transcript.slice(0, 120)}". ` +
          `To update a task, clearly state completion or reply ACCEPT/START/DONE/BLOCKED <TASK_ID>.`;
        await this.sendWhatsAppConfirmation({
          organizationId: targetOrgId,
          employee: params.employee,
          taskId: "",
          taskCode: "",
          payload: buildTextReply(promptReply),
          previewBody: promptReply,
          templateName: "voice_clarification",
          viewerUids: [empUid],
          aiIntent: classification?.intent,
        });
        return {
          outcome: "VOICE_CLARIFICATION_REQUESTED",
          transcript: asrResult.transcript,
          aiIntent: classification?.intent,
        };
      }

      const res = await this.updateTaskFromWhatsApp({
        organizationId: targetOrgId,
        employee: params.employee,
        cmd,
        transcript: asrResult.transcript,
        aiIntent: classification?.intent,
      });

      return {
        ...res,
        transcript: asrResult.transcript,
        aiIntent: classification?.intent,
      };
    } catch (err) {
      const errMsg = err instanceof Error ? err.message : "Voice note processing failed.";
      await this.logWhatsAppMessage({
        organizationId: empOrgId,
        taskId: "",
        taskCode: "",
        recipientUserId: empUid,
        recipientName: params.employee.name,
        recipientPhoneE164: params.employee.whatsappNumber || params.phoneE164 || "",
        direction: "INBOUND",
        templateName: "inbound_voice_note_error",
        messageBody: `[Voice Note mediaId=${mediaId}]`,
        deliveryStatus: "AUDIO_PROCESS_ERROR",
        mode: logModeLabel(this.provider),
        externalMessageId: params.wamid,
        bsuid: params.bsuid,
        withinCustomerWindow: true,
        errorMessage: errMsg.slice(0, 500),
        createdBy: empUid,
        viewerUids: [empUid],
      });
      const fallbackMsg =
        "We could not transcribe that voice note automatically. Please reply using text commands like DONE FS-2026-00001.";
      await this.sendWhatsAppConfirmation({
        organizationId: empOrgId,
        employee: params.employee,
        taskId: "",
        taskCode: "",
        payload: buildTextReply(fallbackMsg),
        previewBody: fallbackMsg,
        templateName: "voice_error_fallback",
        viewerUids: [empUid],
      });
      return { outcome: `AUDIO_ERROR: ${errMsg}` };
    }
  }

  private intentToCommand(
    rawText: string,
    source: "TEXT" | "AUDIO",
    classification: WhatsAppIntentClassification | null,
    contextTaskCode: string | null,
    activeAssigns: Array<{ id: string; data: TaskAssignmentDoc }>
  ): ParsedCommand {
    const strictCmd = parseWhatsAppCommand(rawText, source, contextTaskCode);
    if (strictCmd.verb) return strictCmd;

    if (!classification) {
      return strictCmd;
    }

    let verb: CommandVerb | null = null;
    if (classification.intent === "ACCEPT_TASK") verb = "ACCEPT";
    else if (classification.intent === "DECLINE_TASK") verb = "DECLINE";
    else if (classification.intent === "START_TASK") verb = "START";
    else if (classification.intent === "REPORT_BLOCKER") verb = "BLOCKED";
    else if (classification.intent === "ASK_QUESTION") verb = "HELP";
    else if (
      classification.intent === "COMPLETE_TASK" &&
      classification.isUnambiguousCompletion &&
      (source !== "TEXT" || (classification.confidence ?? 0) >= 0.85)
    ) {
      verb = "DONE";
    }

    const explicitCodeMatch = rawText.match(/\b(FS-\d{4}-\d{5})\b/i);
    let taskCode =
      (explicitCodeMatch ? explicitCodeMatch[1].toUpperCase() : null) ||
      classification.taskCode ||
      contextTaskCode ||
      null;

    if (!taskCode && verb) {
      taskCode = this.resolveUnambiguousTaskCodeForCommand(verb, activeAssigns);
    }

    return {
      verb,
      taskCode,
      remarks: classification.remarks || rawText,
      rawText,
      source: "AI_INTENT",
    };
  }

  /**
   * Explicit Module 10 named API: processes an individual incoming WhatsApp message (text, button, or audio).
   */
  async processIncomingWhatsAppMessage(
    msg: WebhookIncomingMessage,
    contactsByWaId: Map<string, { wa_id?: string; user_id?: string }>
  ): Promise<{ counted: boolean }> {
    const wamid = msg.id || "";
    if (!wamid) return { counted: false };

    const contact = msg.from ? contactsByWaId.get(msg.from) : undefined;
    const phoneE164 = normalizePhoneToE164(msg.from || contact?.wa_id || null);
    const bsuid = (msg.from_user_id || contact?.user_id || "").trim() || null;

    const employee = await this.findEmployeeByWhatsAppIdentity(phoneE164, bsuid);
    const rawPreview =
      msg.text?.body ||
      msg.interactive?.button_reply?.id ||
      msg.interactive?.button_reply?.title ||
      msg.button?.payload ||
      msg.button?.text ||
      (msg.audio ? `[audio:${msg.audio.id || "unknown"}]` : "");

    if (!employee || !employee.active) {
      await this.logWhatsAppMessage({
        taskId: "",
        taskCode: "",
        recipientUserId: "",
        recipientName: "Unrecognized Sender",
        recipientPhoneE164: phoneE164 || "",
        direction: "INBOUND",
        templateName: "inbound_unlinked",
        messageBody: rawPreview.slice(0, 2000),
        deliveryStatus: "REJECTED_UNLINKED",
        mode: logModeLabel(this.provider),
        externalMessageId: wamid,
        bsuid,
        withinCustomerWindow: false,
        errorMessage: employee
          ? "Matched employee account is deactivated."
          : "No active employee matched this WhatsApp number or BSUID.",
        createdBy: "system_webhook",
        viewerUids: [],
      });
      await this.logInboundAuditEvent({
        wamid,
        senderPhoneE164: phoneE164 || "",
        employeeId: employee?.id || "",
        messageType: msg.type || "unknown",
        rawText: rawPreview,
        outcome: employee ? "DEACTIVATED_EMPLOYEE" : "UNLINKED_SENDER",
      });
      if ((phoneE164 || bsuid) && this.config.unlinkedSenderAutoReply) {
        await this.provider.sendMessage(
          { phoneE164: phoneE164 || undefined, bsuid },
          buildTextReply(
            "Your WhatsApp profile is not linked to an active Funscholar employee account. Please contact your administrator."
          )
        );
      }
      return { counted: true };
    }

    const empUid = employee.userId || employee.id;
    const userUpdate: Record<string, unknown> = {
      lastWhatsappInboundAt: FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp(),
    };
    if (bsuid && employee.whatsappBsuid !== bsuid) {
      userUpdate.whatsappBsuid = bsuid;
    }
    await this.db.collection("users").doc(employee.id).update(userUpdate);

    // 1. Audio / voice note branch
    if (msg.type === "audio" && msg.audio?.id) {
      const audioRes = await this.processWhatsAppAudio({
        employee,
        msg,
        wamid,
        phoneE164: phoneE164 || "",
        bsuid,
      });
      await this.logInboundAuditEvent({
        wamid,
        senderPhoneE164: employee.whatsappNumber || phoneE164 || "",
        employeeId: empUid,
        messageType: "audio",
        rawText: rawPreview,
        transcript: audioRes.transcript,
        aiIntent: audioRes.aiIntent,
        taskCode: audioRes.taskCode,
        resultingStatus: audioRes.resultingStatus,
        outcome: audioRes.outcome,
      });
      return { counted: true };
    }

    // 2. Interactive / template quick-reply button branch
    if (msg.type === "interactive" || msg.type === "button") {
      const btnRes = await this.processWhatsAppButtonResponse({
        employee,
        msg,
        wamid,
        phoneE164: phoneE164 || "",
        bsuid,
      });
      await this.logInboundAuditEvent({
        wamid,
        senderPhoneE164: employee.whatsappNumber || phoneE164 || "",
        employeeId: empUid,
        messageType: msg.type,
        rawText: rawPreview,
        taskCode: btnRes.taskCode,
        resultingStatus: btnRes.resultingStatus,
        outcome: btnRes.outcome,
      });
      return { counted: true };
    }

    // 3. Text branch (strict CLI command first, context/unambiguous resolution, then Gemini natural-language intent if available)
    const empOrgId = employee.activeOrganizationId || DEFAULT_ORGANIZATION_ID;
    const rawText = msg.text?.body || "";
    const msgContext = await this.resolveMessageContext(msg.context?.id, empOrgId);
    const targetOrgId = msgContext.organizationId || empOrgId;
    const contextTaskCode = msgContext.taskCode;
    const activeAssigns = await this.listActiveAssignmentsForEmployee(empUid, targetOrgId);
    let cmd = parseWhatsAppCommand(rawText, "TEXT", contextTaskCode);
    let classification: WhatsAppIntentClassification | null = null;

    if (cmd.verb && !cmd.taskCode) {
      cmd.taskCode = this.resolveUnambiguousTaskCodeForCommand(cmd.verb, activeAssigns);
    }

    if (!cmd.verb && rawText.trim() && this.deps.geminiService) {
      try {
        classification = await this.deps.geminiService.classifyWhatsAppIntent({
          text: rawText,
          languageHint: employee.preferredLanguage || "en-IN",
          activeAssignments: activeAssigns.map((a) => ({
            taskCode: a.data.taskCode,
            taskTitle: a.data.taskTitle,
            status: a.data.status,
          })),
        });
        cmd = this.intentToCommand(
          rawText,
          "TEXT",
          classification,
          contextTaskCode,
          activeAssigns
        );
      } catch {
        // Degrade safely to strict clarification prompt
      }
    }

    await this.logWhatsAppMessage({
      organizationId: targetOrgId,
      taskId: cmd.taskCode || "",
      taskCode: cmd.taskCode || "",
      recipientUserId: empUid,
      recipientName: employee.name,
      recipientPhoneE164: employee.whatsappNumber || phoneE164 || "",
      direction: "INBOUND",
      templateName: cmd.verb ? `command_${cmd.verb.toLowerCase()}` : "inbound_text",
      messageBody: rawText.slice(0, 2000),
      deliveryStatus: "RECEIVED",
      mode: logModeLabel(this.provider),
      externalMessageId: wamid,
      bsuid,
      withinCustomerWindow: true,
      aiIntent: classification?.intent,
      createdBy: empUid,
      viewerUids: [empUid, ...employee.managerUids],
    });

    if (!cmd.verb && classification?.intent === "PROVIDE_UPDATE" && cmd.taskCode) {
      const entry = await this.findAssignmentForEmployee(cmd.taskCode, empUid, targetOrgId);
      if (entry) {
        const entryOrgId =
          entry.ref.parent.parent?.id || entry.data.organizationId || targetOrgId;
        await entry.ref.update({
          employeeRemarks: rawText.slice(0, 2000),
          updatedAt: FieldValue.serverTimestamp(),
        });
        await this.logTaskEvent({
          organizationId: entryOrgId,
          taskId: entry.data.taskId,
          taskCode: cmd.taskCode,
          assignmentId: entry.id,
          actorId: empUid,
          actorName: employee.name,
          actorRole: employee.role || "EMPLOYEE",
          eventType: "WHATSAPP_PROGRESS_UPDATE",
          message: `${employee.name} shared progress via WhatsApp: "${rawText.slice(0, 400)}"`,
          viewerUids: entry.data.viewerUids,
        });
        const ack = `Progress update saved on ${cmd.taskCode}. Reply DONE ${cmd.taskCode} once completed.`;
        await this.sendWhatsAppConfirmation({
          organizationId: entryOrgId,
          employee,
          taskId: entry.data.taskId,
          taskCode: cmd.taskCode,
          payload: buildTextReply(ack),
          previewBody: ack,
          templateName: "progress_update_logged",
          viewerUids: entry.data.viewerUids,
          assignmentId: entry.id,
          aiIntent: classification.intent,
        });
        await this.logInboundAuditEvent({
          wamid,
          senderPhoneE164: employee.whatsappNumber || phoneE164 || "",
          employeeId: empUid,
          messageType: "text",
          rawText,
          aiIntent: classification.intent,
          confidence: classification.confidence,
          taskCode: cmd.taskCode,
          resultingStatus: entry.data.status,
          outcome: "PROGRESS_UPDATE_LOGGED",
        });
        return { counted: true };
      }
    }

    const res = await this.updateTaskFromWhatsApp({
      organizationId: targetOrgId,
      employee,
      cmd,
      aiIntent: classification?.intent,
    });

    await this.logInboundAuditEvent({
      wamid,
      senderPhoneE164: employee.whatsappNumber || phoneE164 || "",
      employeeId: empUid,
      messageType: "text",
      rawText,
      aiIntent: classification?.intent,
      confidence: classification?.confidence,
      taskCode: res.taskCode || cmd.taskCode || "",
      resultingStatus: res.resultingStatus,
      outcome: res.outcome,
    });

    return { counted: true };
  }

  /**
   * Records that Meta's GET /webhooks/whatsapp verification handshake succeeded.
   */
  async recordWebhookVerified(): Promise<void> {
    this.webhookVerifiedMemory = true;
    try {
      await this.db
        .collection("systemSettings")
        .doc("whatsappConfig")
        .set(
          {
            settingType: "WHATSAPP_CONFIG",
            webhookVerified: true,
            webhookStatus: "CONNECTED",
            lastWebhookVerifiedAt: FieldValue.serverTimestamp(),
            updatedBy: "meta_webhook_verify",
            updatedAt: FieldValue.serverTimestamp(),
          },
          { merge: true }
        );
    } catch {
      // Never fail Meta's challenge response if Firestore metadata write is momentarily unavailable
    }
  }

  /**
   * Capture-only handler for incoming Meta messages when WHATSAPP_WEBHOOK_AUTO_UPDATE_TASKS=false.
   * Persists the event and inbound log in Firestore without altering any task or assignment statuses
   * and without sending automated outbound replies.
   */
  private async processCapturedWebhookMessage(
    msg: WebhookIncomingMessage,
    contactsByWaId: Map<string, { wa_id?: string; user_id?: string }>
  ): Promise<{ counted: boolean }> {
    const wamid = msg.id || "";
    if (!wamid) return { counted: false };

    const contact = msg.from ? contactsByWaId.get(msg.from) : undefined;
    const phoneE164 = normalizePhoneToE164(msg.from || contact?.wa_id || null);
    const bsuid = (msg.from_user_id || contact?.user_id || "").trim() || null;

    const buttonId =
      msg.type === "interactive"
        ? msg.interactive?.button_reply?.id || msg.interactive?.list_reply?.id || ""
        : msg.type === "button"
          ? msg.button?.payload || ""
          : "";
    const buttonTitle =
      msg.type === "interactive"
        ? msg.interactive?.button_reply?.title || msg.interactive?.list_reply?.title || ""
        : msg.type === "button"
          ? msg.button?.text || ""
          : "";

    const rawText =
      msg.text?.body ||
      [buttonTitle, buttonId].filter(Boolean).join(" | ") ||
      (msg.audio ? `[audio:${msg.audio.id || "unknown"}]` : `[${msg.type || "unknown"}]`);

    const eventCategory =
      msg.type === "interactive" || msg.type === "button"
        ? "INTERACTIVE_BUTTON_RESPONSE"
        : msg.type === "text"
          ? "INCOMING_TEXT_MESSAGE"
          : msg.type === "audio"
            ? "INBOUND_AUDIO_MESSAGE"
            : "INCOMING_MESSAGE";

    const employee = await this.findEmployeeByWhatsAppIdentity(phoneE164, bsuid);
    const empUid = employee ? employee.userId || employee.id : "";
    const empOrgId = employee?.activeOrganizationId || DEFAULT_ORGANIZATION_ID;

    const msgContext = await this.resolveMessageContext(msg.context?.id, empOrgId);
    const contextTaskCode = msgContext.taskCode;
    const explicitTaskMatch = rawText.match(/\b(FS-\d{4}-\d{5})\b/i);
    const detectedTaskCode =
      (explicitTaskMatch ? explicitTaskMatch[1].toUpperCase() : null) ||
      contextTaskCode ||
      "";

    if (employee && employee.active) {
      const userUpdate: Record<string, unknown> = {
        lastWhatsappInboundAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      };
      if (bsuid && employee.whatsappBsuid !== bsuid) {
        userUpdate.whatsappBsuid = bsuid;
      }
      await this.db
        .collection("users")
        .doc(employee.id)
        .update(userUpdate)
        .catch(() => undefined);
    }

    await this.logWhatsAppMessage({
      organizationId: empOrgId,
      taskId: detectedTaskCode,
      taskCode: detectedTaskCode,
      recipientUserId: empUid,
      recipientName: employee?.name || "WhatsApp Sender",
      recipientPhoneE164: employee?.whatsappNumber || phoneE164 || "",
      direction: "INBOUND",
      templateName: eventCategory.toLowerCase(),
      messageBody: rawText.slice(0, 2000),
      deliveryStatus: "RECEIVED",
      mode: logModeLabel(this.provider),
      externalMessageId: wamid,
      bsuid,
      withinCustomerWindow: Boolean(employee && employee.active),
      createdBy: empUid || "system_webhook",
      viewerUids: employee ? [empUid, ...(employee.managerUids || [])] : [],
    });

    await this.logInboundAuditEvent({
      wamid,
      senderPhoneE164: employee?.whatsappNumber || phoneE164 || "",
      employeeId: empUid,
      messageType: msg.type || "unknown",
      eventCategory,
      rawText,
      buttonId,
      buttonTitle,
      taskCode: detectedTaskCode,
      captureOnly: true,
      outcome: "CAPTURED_NO_TASK_MUTATION",
    });

    return { counted: true };
  }

  /**
   * Handles incoming Meta Cloud API webhook notifications (messages, button replies, delivery/read/failed statuses).
   */
  async handleWebhookPayload(payload: MetaWebhookPayload): Promise<{
    processedMessages: number;
    processedStatuses: number;
    duplicatesSkipped: number;
    captureOnly: boolean;
  }> {
    let processedMessages = 0;
    let processedStatuses = 0;
    let duplicatesSkipped = 0;
    const captureOnly = !this.config.webhookAutoUpdateTasks;

    if (payload.object && payload.object !== "whatsapp_business_account") {
      return { processedMessages, processedStatuses, duplicatesSkipped, captureOnly };
    }

    const entries = payload.entry || [];
    let anyChange = false;

    for (const entry of entries) {
      for (const change of entry.changes || []) {
        const value = change.value;
        if (!value) continue;

        const contactsByWaId = new Map<string, { wa_id?: string; user_id?: string }>();
        for (const c of value.contacts || []) {
          if (c.wa_id) contactsByWaId.set(c.wa_id, c);
        }

        // 1. Outgoing message delivery, read receipt, and failure statuses
        for (const st of value.statuses || []) {
          anyChange = true;
          const wamid = st.id || "";
          if (!wamid) continue;

          const mappedStatus = (st.status || "UNKNOWN").toUpperCase();
          const statusKey = `status_${wamid}_${mappedStatus}`;
          const eventCategory =
            mappedStatus === "FAILED"
              ? "FAILED_MESSAGE_STATUS"
              : mappedStatus === "READ"
                ? "READ_RECEIPT"
                : "MESSAGE_DELIVERY_STATUS";

          const errDetail = st.errors?.[0]
            ? `${st.errors[0].title || "Meta error"} (${st.errors[0].code || 0}): ${st.errors[0].message || ""}`.trim()
            : "";

          const claimed = await this.claimIdempotencyKey(statusKey, "STATUS_UPDATE", {
            originalWamid: wamid.slice(0, 150),
            eventCategory,
            deliveryStatus: mappedStatus,
            recipientId: (st.recipient_id || "").slice(0, 40),
            recipientUserId: (st.recipient_user_id || "").slice(0, 128),
            metaTimestamp: (st.timestamp || "").slice(0, 40),
            errorCode: st.errors?.[0]?.code ?? null,
            errorTitle: (st.errors?.[0]?.title || "").slice(0, 200),
            errorMessage: errDetail.slice(0, 500),
            captureOnly,
          });
          if (!claimed) {
            duplicatesSkipped += 1;
            continue;
          }

          await this.logInboundAuditEvent({
            wamid: statusKey,
            senderPhoneE164:
              normalizePhoneToE164(st.recipient_id || null) || st.recipient_id || "",
            employeeId: "",
            messageType: "status",
            eventCategory,
            rawText: `[${mappedStatus}] wamid=${wamid}${errDetail ? ` (${errDetail})` : ""}`,
            deliveryStatus: mappedStatus,
            errorMessage: errDetail,
            recipientId: st.recipient_id || "",
            captureOnly,
            outcome: `STATUS_${mappedStatus}_RECORDED`,
          });

          const msgSnap = await this.db
            .collection("whatsappMessages")
            .where("externalMessageId", "==", wamid)
            .limit(5)
            .get();

          for (const doc of msgSnap.docs) {
            await doc.ref.update({
              deliveryStatus: mappedStatus,
              statusUpdatedAt: FieldValue.serverTimestamp(),
              ...(mappedStatus === "READ" ? { readAt: FieldValue.serverTimestamp() } : {}),
              ...(errDetail ? { errorMessage: errDetail.slice(0, 500) } : {}),
            });
          }

          const waCfgRef = this.db.collection("systemSettings").doc("whatsappConfig");
          const waCfgSnap = await waCfgRef.get().catch(() => null);
          if (waCfgSnap?.exists && waCfgSnap.data()?.lastTestMessageId === wamid) {
            await waCfgRef
              .set(
                {
                  settingType: "WHATSAPP_CONFIG",
                  lastTestDeliveryStatus: mappedStatus,
                  lastTestError: errDetail.slice(0, 500),
                  updatedBy: "system_webhook",
                  updatedAt: FieldValue.serverTimestamp(),
                },
                { merge: true }
              )
              .catch(() => undefined);
          }
          processedStatuses += 1;
        }

        // 2. Inbound text messages, interactive button responses, & audio notes
        for (const msg of value.messages || []) {
          anyChange = true;
          const wamid = msg.id || "";
          if (!wamid) continue;

          const contact = msg.from ? contactsByWaId.get(msg.from) : undefined;
          const phoneE164 = normalizePhoneToE164(msg.from || contact?.wa_id || null);
          const bsuid = (msg.from_user_id || contact?.user_id || "").trim() || null;
          const buttonId =
            msg.type === "interactive"
              ? msg.interactive?.button_reply?.id || msg.interactive?.list_reply?.id || ""
              : msg.type === "button"
                ? msg.button?.payload || ""
                : "";
          const buttonTitle =
            msg.type === "interactive"
              ? msg.interactive?.button_reply?.title || msg.interactive?.list_reply?.title || ""
              : msg.type === "button"
                ? msg.button?.text || ""
                : "";
          const eventCategory =
            msg.type === "interactive" || msg.type === "button"
              ? "INTERACTIVE_BUTTON_RESPONSE"
              : msg.type === "text"
                ? "INCOMING_TEXT_MESSAGE"
                : msg.type === "audio"
                  ? "INBOUND_AUDIO_MESSAGE"
                  : "INCOMING_MESSAGE";

          const claimed = await this.claimIdempotencyKey(`msg_${wamid}`, "INBOUND_MESSAGE", {
            originalWamid: wamid.slice(0, 150),
            eventCategory,
            messageType: (msg.type || "unknown").slice(0, 40),
            fromPhoneE164: (phoneE164 || "").slice(0, 25),
            fromWaId: (msg.from || "").slice(0, 40),
            fromBsuid: (bsuid || "").slice(0, 128),
            contextMessageId: (msg.context?.id || "").slice(0, 150),
            textBody: (msg.text?.body || "").slice(0, 2000),
            buttonId: buttonId.slice(0, 200),
            buttonTitle: buttonTitle.slice(0, 200),
            metaTimestamp: (msg.timestamp || "").slice(0, 40),
            captureOnly,
          });
          if (!claimed) {
            duplicatesSkipped += 1;
            continue;
          }

          const out = captureOnly
            ? await this.processCapturedWebhookMessage(msg, contactsByWaId)
            : await this.processIncomingWhatsAppMessage(msg, contactsByWaId);
          if (out.counted) processedMessages += 1;
        }
      }
    }

    if (processedMessages > 0 || processedStatuses > 0) {
      await this.db
        .collection("systemSettings")
        .doc("whatsappConfig")
        .set(
          {
            settingType: "WHATSAPP_CONFIG",
            lastWebhookReceivedAt: FieldValue.serverTimestamp(),
            updatedBy: "system_webhook",
            updatedAt: FieldValue.serverTimestamp(),
          },
          { merge: true }
        );
    }

    return { processedMessages, processedStatuses, duplicatesSkipped, captureOnly };
  }

  /**
   * Public rate-limited health summary for GET /api/whatsapp/health.
   * Never reports CONNECTED until Meta webhook verification has succeeded, and never exposes secrets.
   */
  async getSimpleWhatsAppWebhookHealth(): Promise<SimpleWhatsAppHealthResponse> {
    const waHealth = await this.provider.checkHealth();
    let firebaseStatus: "CONNECTED" | "ERROR" = "CONNECTED";
    let webhookVerified = false;
    let lastWebhookVerifiedAt: string | null = null;
    let lastWebhookReceivedAt: string | null = null;
    let lastTestMessageId: string | null = null;
    let lastTestDeliveryStatus: string | null = null;
    let lastTestRecipient: string | null = null;
    let lastTestError: string | null = null;
    let lastSuccessfulMessageAt: string | null = null;

    try {
      const [configSnap, msgSnap] = await Promise.all([
        this.db.collection("systemSettings").doc("whatsappConfig").get(),
        this.db
          .collection("whatsappMessages")
          .where("direction", "==", "OUTBOUND")
          .limit(50)
          .get(),
      ]);
      const data = configSnap.data();
      webhookVerified = data?.webhookVerified === true;
      const verifiedTs = data?.lastWebhookVerifiedAt as Timestamp | undefined;
      if (verifiedTs) {
        lastWebhookVerifiedAt = verifiedTs.toDate().toISOString();
      }
      const receivedTs = data?.lastWebhookReceivedAt as Timestamp | undefined;
      if (receivedTs) {
        lastWebhookReceivedAt = receivedTs.toDate().toISOString();
      }
      lastTestMessageId =
        typeof data?.lastTestMessageId === "string" && data.lastTestMessageId.trim()
          ? data.lastTestMessageId.trim()
          : null;
      lastTestDeliveryStatus =
        typeof data?.lastTestDeliveryStatus === "string" && data.lastTestDeliveryStatus.trim()
          ? data.lastTestDeliveryStatus.trim()
          : null;
      lastTestRecipient =
        typeof data?.lastTestRecipient === "string" && data.lastTestRecipient.trim()
          ? data.lastTestRecipient.trim()
          : null;
      lastTestError =
        typeof data?.lastTestError === "string" && data.lastTestError.trim()
          ? data.lastTestError.trim()
          : null;

      let newestSuccessMs = 0;
      for (const d of msgSnap.docs) {
        const msgData = d.data();
        const st = String(msgData.deliveryStatus || "").toUpperCase();
        if (st === "SENT" || st === "DELIVERED" || st === "READ") {
          const ts = (msgData.statusUpdatedAt || msgData.createdAt) as Timestamp | undefined;
          const ms = ts?.toMillis() || 0;
          if (ms > newestSuccessMs) newestSuccessMs = ms;
        }
      }
      if (newestSuccessMs > 0) {
        lastSuccessfulMessageAt = new Date(newestSuccessMs).toISOString();
      }
    } catch {
      firebaseStatus = "ERROR";
      webhookVerified = this.webhookVerifiedMemory;
    }

    const webhookStatus: "NOT_CONFIGURED" | "AWAITING_VERIFICATION" | "CONNECTED" =
      !waHealth.credentials.hasAppSecret || !waHealth.credentials.hasWebhookVerifyToken
        ? "NOT_CONFIGURED"
        : !webhookVerified
          ? "AWAITING_VERIFICATION"
          : "CONNECTED";

    const connected = Boolean(waHealth.connected && webhookVerified);
    const connectionStatus = !webhookVerified
      ? waHealth.connected
        ? "AWAITING_WEBHOOK_VERIFICATION"
        : waHealth.status
      : waHealth.connected
        ? "CONNECTED"
        : waHealth.status;

    return {
      ok: firebaseStatus === "CONNECTED",
      backendStatus: "OK",
      firebaseStatus,
      webhookStatus,
      webhookVerified,
      webhookProcessingMode: this.config.webhookAutoUpdateTasks
        ? "AUTO_UPDATE_TASKS"
        : "CAPTURE_ONLY",
      providerMode: waHealth.providerMode,
      connectionStatus,
      connected,
      graphApiVersion: waHealth.graphApiVersion,
      lastWebhookVerifiedAt,
      lastWebhookReceivedAt,
      lastTestMessageId,
      lastTestDeliveryStatus,
      lastTestRecipient,
      lastTestError,
      lastSuccessfulMessageAt,
      credentialsConfigured: {
        hasAccessToken: waHealth.credentials.hasAccessToken,
        hasPhoneNumberId: waHealth.credentials.hasPhoneNumberId,
        hasBusinessAccountId: waHealth.credentials.hasBusinessAccountId,
        hasAppSecret: waHealth.credentials.hasAppSecret,
        hasWebhookVerifyToken: waHealth.credentials.hasWebhookVerifyToken,
        allRequiredForLiveConfigured: waHealth.credentials.allRequiredForLiveConfigured,
      },
    };
  }

  /**
   * Builds Module 10 Integration Health Dashboard metrics cleanly and honestly.
   */
  async getIntegrationHealthDashboard(): Promise<IntegrationHealthDashboardResponse> {
    const waHealth = await this.provider.checkHealth();
    const asrHealth = this.deps.speechService
      ? await this.deps.speechService.checkHealth()
      : null;
    const geminiHealth = this.deps.geminiService
      ? await this.deps.geminiService.checkHealth()
      : null;

    let firebaseStatus = "CONNECTED";
    let webhookVerified = false;
    let lastWebhookVerifiedIso: string | null = null;
    let lastWebhookIso: string | null = null;
    let lastSuccessIso: string | null = null;
    let failedCount = 0;

    try {
      const [configSnap, msgSnap] = await Promise.all([
        this.db.collection("systemSettings").doc("whatsappConfig").get(),
        this.db.collection("whatsappMessages").limit(100).get(),
      ]);

      const cfgData = configSnap.data();
      webhookVerified = cfgData?.webhookVerified === true;
      const verifiedTs = cfgData?.lastWebhookVerifiedAt as Timestamp | undefined;
      if (verifiedTs) {
        lastWebhookVerifiedIso = verifiedTs.toDate().toISOString();
      }
      const lastHookTs = cfgData?.lastWebhookReceivedAt as Timestamp | undefined;
      if (lastHookTs) {
        lastWebhookIso = lastHookTs.toDate().toISOString();
      }

      let newestSuccessMs = 0;
      for (const d of msgSnap.docs) {
        const data = d.data();
        const status = String(data.deliveryStatus || "").toUpperCase();
        if (status.startsWith("FAILED") || status.includes("ERROR")) {
          failedCount += 1;
        }
        if (
          data.direction === "OUTBOUND" &&
          (status === "SENT" || status === "DELIVERED" || status === "READ")
        ) {
          const ts = (data.statusUpdatedAt || data.createdAt) as Timestamp | undefined;
          const ms = ts?.toMillis() || 0;
          if (ms > newestSuccessMs) newestSuccessMs = ms;
        }
      }
      if (newestSuccessMs > 0) {
        lastSuccessIso = new Date(newestSuccessMs).toISOString();
      }
    } catch {
      firebaseStatus = "ERROR";
      webhookVerified = this.webhookVerifiedMemory;
    }

    const webhookStatus =
      !waHealth.credentials.hasAppSecret || !waHealth.credentials.hasWebhookVerifyToken
        ? "NOT_CONFIGURED"
        : !webhookVerified
          ? "AWAITING_VERIFICATION"
          : "CONNECTED";

    const connected = Boolean(waHealth.connected && webhookVerified);
    const whatsappConnectionStatus = !webhookVerified
      ? waHealth.connected
        ? "AWAITING_WEBHOOK_VERIFICATION"
        : waHealth.status
      : waHealth.connected
        ? "CONNECTED"
        : waHealth.status;

    return {
      ...waHealth,
      connected,
      firebaseStatus,
      whatsappConnectionStatus,
      webhookStatus,
      webhookVerified,
      webhookProcessingMode: this.config.webhookAutoUpdateTasks
        ? "AUTO_UPDATE_TASKS"
        : "CAPTURE_ONLY",
      lastWebhookVerifiedAt: lastWebhookVerifiedIso,
      lastWebhookReceivedAt: lastWebhookIso,
      lastSuccessfulMessageAt: lastSuccessIso,
      failedMessageCount: failedCount,
      asrHealth,
      geminiHealth,
    };
  }
}
