import assert from "node:assert/strict";
import crypto from "node:crypto";
import { AddressInfo } from "node:net";
import { after, before, beforeEach, test } from "node:test";
import { Timestamp } from "firebase-admin/firestore";
import {
  FfmpegAudioProcessor,
  ProcessedAudio,
  TranscodeRunner,
  validateAudioPayload,
} from "../src/ai/audioProcessor";
import {
  DeterministicMockGeminiService,
  GeminiHealthStatus,
  GeminiTaskService,
} from "../src/ai/geminiService";
import {
  SpeechHealthStatus,
  SpeechToTextService,
  TranscriptionResult,
} from "../src/ai/speechService";
import { createApp } from "../src/app";
import { loadConfig } from "../src/config";
import { FirebaseServices, initFirebaseServices } from "../src/firebase";
import { evaluateRoutingCandidates } from "../src/routing/routingEngine";
import {
  RoutingRuleDoc,
  SpeechLanguageCode,
  VoiceTaskExtraction,
} from "../src/types";
import {
  DispatchResult,
  DispatchTarget,
  DownloadedMediaResult,
  HealthCheckResult,
  WhatsAppProvider,
} from "../src/whatsapp/provider";
import { FunscholarWhatsAppService } from "../src/whatsapp/service";
import { MetaOutboundPayload } from "../src/whatsapp/templates";

const EMULATOR_HOST = process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085";
process.env.FIRESTORE_EMULATOR_HOST = EMULATOR_HOST;

const APP_SECRET = "ai_voice_test_secret";
const VERIFY_TOKEN = "ai_voice_verify_token";

function signBody(bodyStr: string): string {
  const sig = crypto
    .createHmac("sha256", APP_SECRET)
    .update(Buffer.from(bodyStr, "utf8"))
    .digest("hex");
  return `sha256=${sig}`;
}

function createSilentWav16kMono(durationMs = 100): Buffer {
  const sampleRate = 16000;
  const numSamples = Math.floor((sampleRate * durationMs) / 1000);
  const dataSize = numSamples * 2;
  const buf = Buffer.alloc(44 + dataSize);
  buf.write("RIFF", 0, "ascii");
  buf.writeUInt32LE(36 + dataSize, 4);
  buf.write("WAVE", 8, "ascii");
  buf.write("fmt ", 12, "ascii");
  buf.writeUInt32LE(16, 16);
  buf.writeUInt16LE(1, 20); // PCM
  buf.writeUInt16LE(1, 22); // Mono
  buf.writeUInt32LE(sampleRate, 24);
  buf.writeUInt32LE(sampleRate * 2, 28);
  buf.writeUInt16LE(2, 32);
  buf.writeUInt16LE(16, 34);
  buf.write("data", 36, "ascii");
  buf.writeUInt32LE(dataSize, 40);
  return buf;
}

class RecordingMediaProvider implements WhatsAppProvider {
  public readonly mode = "MOCK" as const;
  public sentMessages: Array<{ target: DispatchTarget; payload: MetaOutboundPayload }> = [];
  public mediaResponses = new Map<string, DownloadedMediaResult>();

  async sendMessage(
    target: DispatchTarget,
    payload: MetaOutboundPayload
  ): Promise<DispatchResult> {
    this.sentMessages.push({ target, payload });
    return {
      mode: "MOCK",
      deliveryStatus: "MOCK_QUEUED",
      externalMessageId: `mock_ai_wamid_${this.sentMessages.length}`,
      errorMessage: "",
    };
  }

  async downloadMedia(mediaId: string): Promise<DownloadedMediaResult> {
    const entry = this.mediaResponses.get(mediaId);
    if (!entry) {
      throw new Error(`No test media registered for ${mediaId}`);
    }
    return entry;
  }

  async checkHealth(): Promise<HealthCheckResult> {
    return {
      providerMode: "MOCK",
      connected: false,
      status: "MOCK_MODE_ACTIVE",
      details: "Test recording provider with media support",
      credentials: {
        hasAccessToken: false,
        hasPhoneNumberId: false,
        hasBusinessAccountId: false,
        hasAppSecret: true,
        hasWebhookVerifyToken: true,
        hasGeminiApiKey: false,
        allRequiredForLiveConfigured: false,
      },
      graphApiVersion: "v23.0",
    };
  }
}

class StubSpeechService implements SpeechToTextService {
  public readonly mode = "MOCK" as const;
  public nextTranscript = "Assign inspection of school robotics lab to Operations tomorrow at 5 PM";
  public lastLanguage: SpeechLanguageCode | null = null;

  async transcribeAudio(params: {
    audioBytes: Buffer;
    languageCode: SpeechLanguageCode;
  }): Promise<TranscriptionResult> {
    this.lastLanguage = params.languageCode;
    return {
      transcript: this.nextTranscript,
      languageCode: params.languageCode,
      mode: "MOCK",
      confidence: 0.95,
    };
  }

  async checkHealth(): Promise<SpeechHealthStatus> {
    return {
      mode: "MOCK",
      connected: true,
      status: "CONFIGURED",
      details: "Stub Speech-to-Text V2 service active",
      supportedLanguages: ["en-IN", "hi-IN", "bn-IN"],
    };
  }
}

class StubTranscoder implements TranscodeRunner {
  async toLinear16Wav(inputBuffer: Buffer, mimeType: string): Promise<ProcessedAudio> {
    validateAudioPayload(inputBuffer, mimeType);
    return {
      wavBuffer: createSilentWav16kMono(50),
      originalMimeType: mimeType,
      byteSize: inputBuffer.length,
      transcoded: true,
    };
  }
}

let firebase: FirebaseServices;
let provider: RecordingMediaProvider;
let speechService: StubSpeechService;
let geminiService: GeminiTaskService;
let audioProcessor: StubTranscoder;
let service: FunscholarWhatsAppService;
let baseUrl: string;
let server: ReturnType<ReturnType<typeof createApp>["listen"]>;

async function clearCollection(name: string) {
  const snap = await firebase.db.collection(name).get();
  for (const doc of snap.docs) {
    await doc.ref.delete();
  }
}

before(async () => {
  const config = loadConfig({
    GOOGLE_CLOUD_PROJECT: "demo-no-project",
    WHATSAPP_PROVIDER_MODE: "mock",
    AI_PROVIDER_MODE: "mock",
    WHATSAPP_WEBHOOK_AUTO_UPDATE_TASKS: "true",
    META_APP_SECRET: APP_SECRET,
    META_WEBHOOK_VERIFY_TOKEN: VERIFY_TOKEN,
    SCHEDULER_SHARED_SECRET: "sched_secret_ai_test",
  });
  firebase = initFirebaseServices(config);
  provider = new RecordingMediaProvider();
  speechService = new StubSpeechService();
  geminiService = new DeterministicMockGeminiService();
  audioProcessor = new StubTranscoder();
  service = new FunscholarWhatsAppService(config, firebase, provider, {
    speechService,
    geminiService,
    audioProcessor,
  });
  const app = createApp({
    config,
    firebase,
    provider,
    service,
    speechService,
    geminiService,
    audioProcessor,
  });
  await new Promise<void>((resolve) => {
    server = app.listen(0, "127.0.0.1", () => resolve());
  });
  const addr = server.address() as AddressInfo;
  baseUrl = `http://127.0.0.1:${addr.port}`;
});

after(async () => {
  if (server) {
    await new Promise<void>((resolve) => server.close(() => resolve()));
  }
});

beforeEach(async () => {
  provider.sentMessages = [];
  provider.mediaResponses.clear();
  speechService.nextTranscript =
    "Inspect 25 robotics kits for Operations department by tomorrow high priority technician";
  speechService.lastLanguage = null;

  await Promise.all([
    clearCollection("users"),
    clearCollection("employees"),
    clearCollection("departments"),
    clearCollection("routingRules"),
    clearCollection("integrationSettings"),
    clearCollection("voiceTaskDrafts"),
    clearCollection("inboundWhatsAppEvents"),
    clearCollection("tasks"),
    clearCollection("taskAssignments"),
    clearCollection("taskEvents"),
    clearCollection("whatsappMessages"),
    clearCollection("whatsappWebhookEvents"),
    clearCollection("systemSettings"),
  ]);
});

async function seedDirectoryFixture() {
  const now = Timestamp.now();

  await firebase.db.collection("systemSettings").doc("departments").set({
    settingType: "DEPARTMENTS",
    departments: ["Operations", "Content", "Accounts"],
    updatedBy: "admin_1",
    updatedAt: now,
  });

  await firebase.db.collection("users").doc("admin_1").set({
    userId: "admin_1",
    employeeCode: "EMP-001",
    name: "Funscholar Admin",
    email: "info@funscholar.com",
    mobileNumber: "+919899999999",
    whatsappNumber: "+919899999999",
    department: "Operations",
    designation: "Director",
    role: "ADMIN",
    reportingManagerId: "",
    reportingManagerName: "",
    managerUids: [],
    teamIds: [],
    active: true,
    availabilityStatus: "AVAILABLE",
    currentOpenTaskCount: 0,
    preferredLanguage: "en-IN",
    notificationsEnabled: true,
    createdBy: "admin_1",
    createdAt: now,
    updatedAt: now,
  });

  await firebase.db.collection("users").doc("mgr_1").set({
    userId: "mgr_1",
    employeeCode: "EMP-002",
    name: "Manager Priya",
    email: "priya@funscholar.com",
    mobileNumber: "+919800000001",
    whatsappNumber: "+919800000001",
    department: "Operations",
    designation: "Operations Lead",
    role: "MANAGER",
    reportingManagerId: "admin_1",
    reportingManagerName: "Funscholar Admin",
    managerUids: ["admin_1"],
    teamIds: [],
    active: true,
    availabilityStatus: "AVAILABLE",
    currentOpenTaskCount: 1,
    preferredLanguage: "en-IN",
    notificationsEnabled: true,
    createdBy: "admin_1",
    createdAt: now,
    updatedAt: now,
  });

  await firebase.db.collection("users").doc("emp_tech").set({
    userId: "emp_tech",
    employeeCode: "EMP-101",
    name: "Rohan Das",
    email: "rohan@funscholar.com",
    mobileNumber: "+919876543210",
    whatsappNumber: "+919876543210",
    department: "Operations",
    designation: "Field Technician",
    skills: ["robotics", "hardware", "logistics"],
    role: "EMPLOYEE",
    reportingManagerId: "mgr_1",
    reportingManagerName: "Manager Priya",
    managerUids: ["mgr_1"],
    teamIds: [],
    active: true,
    availabilityStatus: "AVAILABLE",
    currentOpenTaskCount: 1,
    preferredLanguage: "hi-IN",
    whatsappNotificationConsent: true,
    notificationsEnabled: true,
    createdBy: "admin_1",
    createdAt: now,
    updatedAt: now,
  });

  await firebase.db.collection("users").doc("emp_leave").set({
    userId: "emp_leave",
    employeeCode: "EMP-102",
    name: "Kiran Sen",
    email: "kiran@funscholar.com",
    mobileNumber: "+919811112222",
    whatsappNumber: "+919811112222",
    department: "Operations",
    designation: "Field Technician",
    skills: ["robotics"],
    role: "EMPLOYEE",
    reportingManagerId: "mgr_1",
    reportingManagerName: "Manager Priya",
    managerUids: ["mgr_1"],
    teamIds: [],
    active: true,
    availabilityStatus: "ON_LEAVE",
    currentOpenTaskCount: 0,
    preferredLanguage: "bn-IN",
    notificationsEnabled: true,
    createdBy: "admin_1",
    createdAt: now,
    updatedAt: now,
  });

  await firebase.db.collection("users").doc("emp_inactive").set({
    userId: "emp_inactive",
    employeeCode: "EMP-103",
    name: "Former Staff",
    email: "former@funscholar.com",
    mobileNumber: "+919822223333",
    whatsappNumber: "+919822223333",
    department: "Operations",
    designation: "Technician",
    skills: ["robotics"],
    role: "EMPLOYEE",
    reportingManagerId: "mgr_1",
    reportingManagerName: "Manager Priya",
    managerUids: ["mgr_1"],
    teamIds: [],
    active: false,
    availabilityStatus: "OFFLINE",
    currentOpenTaskCount: 0,
    preferredLanguage: "en-IN",
    notificationsEnabled: false,
    createdBy: "admin_1",
    createdAt: now,
    updatedAt: now,
  });

  await firebase.db.collection("routingRules").doc("rule_ops_tech").set({
    ruleId: "rule_ops_tech",
    name: "Operations Robotics Rule",
    department: "Operations",
    requiredDesignation: "Technician",
    requiredSkills: ["robotics"],
    preferredEmployeeIds: ["emp_tech"],
    priority: 90,
    autoAssignEnabled: true,
    maxOpenTasksThreshold: 5,
    preferSameDepartment: true,
    preferAvailableOnly: true,
    active: true,
    createdBy: "admin_1",
    createdAt: now,
    updatedAt: now,
  });
}

// =========================================================================
// 1. PURE UNIT TESTS: AUDIO VALIDATION, GEMINI EXTRACTION/INTENT, ROUTING
// =========================================================================

test("Audio processor validates MIME/size limits and accepts genuine 16kHz mono WAV directly", async () => {
  assert.throws(
    () => validateAudioPayload(Buffer.alloc(0), "audio/mp4"),
    /empty/i
  );
  assert.throws(
    () => validateAudioPayload(Buffer.from([1, 2, 3]), "image/png"),
    /Unsupported audio MIME type/i
  );
  assert.throws(
    () => validateAudioPayload(Buffer.alloc(20), "audio/mp4", 10),
    /maximum allowed size/i
  );

  const processor = new FfmpegAudioProcessor();
  const wav = createSilentWav16kMono(100);
  const out = await processor.toLinear16Wav(wav, "audio/wav");
  assert.equal(out.transcoded, false);
  assert.equal(out.wavBuffer.length, wav.length);
});

test("DeterministicMockGeminiService resolves relative dates in IST, never invents missing deadlines, and classifies multilingual WhatsApp intents safely", async () => {
  const mock = new DeterministicMockGeminiService();
  const nowDate = new Date("2026-04-01T06:00:00.000Z");

  // With spoken deadline
  const withDeadline = await mock.extractVoiceTask({
    transcript: "Prepare robotics kits for Operations tomorrow critical",
    languageCode: "en-IN",
    departments: ["Operations", "Accounts"],
    nowDate,
  });
  assert.equal(withDeadline.priority, "CRITICAL");
  assert.equal(withDeadline.department, "Operations");
  assert.ok(withDeadline.deadlineIso, "Explicit 'tomorrow' must resolve to an ISO deadline");

  // Without spoken deadline -> NEVER fabricate a deadline
  const noDeadline = await mock.extractVoiceTask({
    transcript: "Check warehouse stock",
    languageCode: "hi-IN",
    departments: ["Operations"],
    nowDate,
  });
  assert.equal(noDeadline.deadlineIso, null);
  assert.ok(noDeadline.missingInformation.includes("deadline"));
  assert.equal(noDeadline.clarificationRequired, true);

  // Multilingual intent classification
  const hiDone = await mock.classifyWhatsAppIntent({ text: "Kaam ho gaya." });
  assert.equal(hiDone.intent, "COMPLETE_TASK");
  assert.equal(hiDone.isUnambiguousCompletion, true);

  const bnDone = await mock.classifyWhatsAppIntent({ text: "কাজ শেষ হয়েছে।" });
  assert.equal(bnDone.intent, "COMPLETE_TASK");
  assert.equal(bnDone.isUnambiguousCompletion, true);

  const ambiguousDone = await mock.classifyWhatsAppIntent({ text: "Done?" });
  assert.notEqual(ambiguousDone.intent, "COMPLETE_TASK");
  assert.equal(ambiguousDone.isUnambiguousCompletion, false);
});

test("Routing Engine excludes inactive/on-leave staff, ranks skills/department/workload, and enforces clarification on ambiguous or empty matches", () => {
  const extraction: VoiceTaskExtraction = {
    taskTitle: "Repair robotics sensor",
    taskDescription: "Replace sensor module",
    department: "Operations",
    requiredDesignation: "Technician",
    requiredSkills: ["robotics"],
    employeeNameMentioned: "",
    priority: "HIGH",
    deadlineIso: "2026-04-02T11:30:00.000Z",
    deadlineDisplay: "Tomorrow 5 PM",
    location: "",
    completionEvidenceRequired: false,
    missingInformation: [],
    clarificationRequired: false,
    clarificationQuestion: "",
  };

  const rules: RoutingRuleDoc[] = [
    {
      ruleId: "r1",
      name: "Ops Tech Rule",
      department: "Operations",
      requiredDesignation: "Technician",
      requiredSkills: ["robotics"],
      preferredEmployeeIds: ["emp_tech"],
      priority: 100,
      autoAssignEnabled: true,
      maxOpenTasksThreshold: 5,
      preferSameDepartment: true,
      preferAvailableOnly: true,
      active: true,
      createdBy: "admin_1",
    },
  ];

  const recommendation = evaluateRoutingCandidates({
    extraction,
    rules,
    globalAutoAssignMode: true,
    employees: [
      {
        employeeId: "emp_tech",
        userId: "emp_tech",
        employeeCode: "EMP-101",
        fullName: "Rohan Das",
        department: "Operations",
        designation: "Field Technician",
        skills: ["robotics", "hardware"],
        whatsappNumber: "+919876543210",
        active: true,
        availabilityStatus: "AVAILABLE",
        currentOpenTaskCount: 1,
      },
      {
        employeeId: "emp_leave",
        userId: "emp_leave",
        employeeCode: "EMP-102",
        fullName: "Kiran Sen",
        department: "Operations",
        designation: "Field Technician",
        skills: ["robotics"],
        whatsappNumber: "+919811112222",
        active: true,
        availabilityStatus: "ON_LEAVE",
        currentOpenTaskCount: 0,
      },
      {
        employeeId: "emp_inactive",
        userId: "emp_inactive",
        employeeCode: "EMP-103",
        fullName: "Former Staff",
        department: "Operations",
        designation: "Technician",
        skills: ["robotics"],
        whatsappNumber: "+919822223333",
        active: false,
        availabilityStatus: "AVAILABLE",
        currentOpenTaskCount: 0,
      },
    ],
  });

  assert.equal(recommendation.candidates.length, 1);
  assert.equal(recommendation.candidates[0].userId, "emp_tech");
  assert.equal(recommendation.autoAssignEligible, true);
  assert.deepEqual(recommendation.recommendedEmployeeIds, ["emp_tech"]);

  // Tie scenario -> needsClarification = true, autoAssignEligible = false
  const tieRec = evaluateRoutingCandidates({
    extraction: { ...extraction, employeeNameMentioned: "Amit" },
    rules: [],
    globalAutoAssignMode: true,
    employees: [
      {
        employeeId: "e_a1",
        userId: "e_a1",
        employeeCode: "1",
        fullName: "Amit Kumar",
        department: "Operations",
        designation: "Technician",
        skills: ["robotics"],
        whatsappNumber: "+919000000001",
        active: true,
        availabilityStatus: "AVAILABLE",
        currentOpenTaskCount: 1,
      },
      {
        employeeId: "e_a2",
        userId: "e_a2",
        employeeCode: "2",
        fullName: "Amit Verma",
        department: "Operations",
        designation: "Technician",
        skills: ["robotics"],
        whatsappNumber: "+919000000002",
        active: true,
        availabilityStatus: "AVAILABLE",
        currentOpenTaskCount: 1,
      },
    ],
  });
  assert.equal(tieRec.needsClarification, true);
  assert.equal(tieRec.autoAssignEligible, false);
});

// =========================================================================
// 2. HTTP + FIRESTORE EMULATOR END-TO-END VOICE, ROUTING, WHATSAPP, HEALTH
// =========================================================================

test("Voice task multipart upload -> AI extraction -> confirm -> interactive WhatsApp buttons -> DECLINED & audio intent workflow", async () => {
  await seedDirectoryFixture();
  await firebase.db.collection("integrationSettings").doc("global").set({
    settingType: "INTEGRATION_HEALTH",
    autoAssignMode: true,
    requireManagerVerificationForCompletion: true,
    updatedBy: "admin_1",
  });

  const authMock = firebase.auth as unknown as {
    verifyIdToken: (tok: string) => Promise<{ uid: string; email?: string; email_verified?: boolean; name?: string }>;
  };
  const originalVerify = authMock.verifyIdToken.bind(firebase.auth);
  authMock.verifyIdToken = async (tok: string) => {
    if (tok === "token_admin") return { uid: "admin_1", email: "info@funscholar.com", email_verified: true, name: "Admin" };
    if (tok === "token_mgr") return { uid: "mgr_1", email: "priya@funscholar.com", email_verified: true, name: "Manager Priya" };
    throw new Error("Invalid token");
  };

  try {
    // 1. Upload multipart audio (.m4a simulation) in Hindi India (hi-IN)
    const form = new FormData();
    form.append("languageCode", "hi-IN");
    form.append(
      "audio",
      new Blob([new Uint8Array(createSilentWav16kMono(120))], { type: "audio/mp4" }),
      "voice_cmd.m4a"
    );

    const processRes = await fetch(`${baseUrl}/api/voice-tasks/process`, {
      method: "POST",
      headers: { Authorization: "Bearer token_admin" },
      body: form,
    });
    assert.equal(processRes.status, 200);
    const draft = (await processRes.json()) as {
      draftId: string;
      languageCode: string;
      asrMode: string;
      extraction: VoiceTaskExtraction;
      routing: {
        recommendedEmployeeIds: string[];
        autoAssignEligible: boolean;
        matchedRuleId: string | null;
      };
    };
    assert.ok(draft.draftId.startsWith("draft_"));
    assert.equal(draft.languageCode, "hi-IN");
    assert.equal(speechService.lastLanguage, "hi-IN");
    assert.equal(draft.asrMode, "MOCK");
    assert.equal(draft.routing.matchedRuleId, "rule_ops_tech");
    assert.equal(draft.routing.autoAssignEligible, true);
    assert.deepEqual(draft.routing.recommendedEmployeeIds, ["emp_tech"]);

    // 2. Recompute routing via POST /api/routing/recommend
    const recomputeRes = await fetch(`${baseUrl}/api/routing/recommend`, {
      method: "POST",
      headers: {
        Authorization: "Bearer token_admin",
        "Content-Type": "application/json",
      },
      body: JSON.stringify({ extraction: draft.extraction }),
    });
    assert.equal(recomputeRes.status, 200);
    const recomputeBody = (await recomputeRes.json()) as { recommendedEmployeeIds: string[] };
    assert.deepEqual(recomputeBody.recommendedEmployeeIds, ["emp_tech"]);

    // 3. Reject inactive employee confirmation
    const badConfirm = await fetch(`${baseUrl}/api/voice-tasks/${draft.draftId}/confirm`, {
      method: "POST",
      headers: {
        Authorization: "Bearer token_admin",
        "Content-Type": "application/json",
      },
      body: JSON.stringify({
        title: "Robotics Check",
        description: "Inspect kits",
        department: "Operations",
        priority: "HIGH",
        deadlineIso: "2026-04-02T11:30:00.000Z",
        assignedEmployeeIds: ["emp_inactive"],
        autoSendWhatsapp: true,
      }),
    });
    assert.equal(badConfirm.status, 400);

    // 4. Confirm valid draft -> creates Task FS-YYYY-00001 & Assignment & dispatches WhatsApp
    const confirmRes = await fetch(`${baseUrl}/api/voice-tasks/${draft.draftId}/confirm`, {
      method: "POST",
      headers: {
        Authorization: "Bearer token_admin",
        "Content-Type": "application/json",
      },
      body: JSON.stringify({
        title: "Inspect Robotics Kits",
        description: "Verify 25 robotics kits in Operations bay",
        department: "Operations",
        requiredDesignation: "Technician",
        requiredSkills: ["robotics"],
        location: "Main Lab",
        completionEvidenceRequired: true,
        priority: "HIGH",
        deadlineIso: "2026-04-02T11:30:00.000Z",
        assignedEmployeeIds: ["emp_tech"],
        transcript: "Inspect 25 robotics kits",
        autoSendWhatsapp: true,
      }),
    });
    assert.equal(confirmRes.status, 200);
    const confirmJson = (await confirmRes.json()) as {
      taskCode: string;
      whatsappDispatchResults: Array<{ externalMessageId: string }>;
    };
    const taskCode = confirmJson.taskCode;
    assert.match(taskCode, /^FS-\d{4}-00001$/);
    const outgoingId = confirmJson.whatsappDispatchResults[0].externalMessageId;
    assert.ok(outgoingId);

    const assignSnap = await firebase.db
      .collection("taskAssignments")
      .doc(`${taskCode}_emp_tech`)
      .get();
    assert.equal(assignSnap.data()?.lastOutgoingMessageId, outgoingId);

    // 5. WhatsApp interactive button reply "YES" matching by context.id -> ACCEPTED
    const yesButtonPayload = JSON.stringify({
      object: "whatsapp_business_account",
      entry: [
        {
          changes: [
            {
              field: "messages",
              value: {
                messages: [
                  {
                    id: "wamid.yes_ctx",
                    from: "919876543210",
                    type: "button",
                    context: { id: outgoingId },
                    button: { text: "YES", payload: "YES" },
                  },
                ],
              },
            },
          ],
        },
      ],
    });
    const yesRes = await fetch(`${baseUrl}/webhooks/whatsapp`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "X-Hub-Signature-256": signBody(yesButtonPayload),
      },
      body: yesButtonPayload,
    });
    assert.equal(yesRes.status, 200);
    assert.equal(
      (await firebase.db.collection("taskAssignments").doc(`${taskCode}_emp_tech`).get()).data()?.status,
      "ACCEPTED"
    );

    // 6. WhatsApp interactive button reply "NO" -> DECLINED + manager alert
    const noButtonPayload = JSON.stringify({
      object: "whatsapp_business_account",
      entry: [
        {
          changes: [
            {
              field: "messages",
              value: {
                messages: [
                  {
                    id: "wamid.no_ctx",
                    from: "919876543210",
                    type: "interactive",
                    context: { id: outgoingId },
                    interactive: {
                      type: "button_reply",
                      button_reply: { id: "NO", title: "NO" },
                    },
                  },
                ],
              },
            },
          ],
        },
      ],
    });
    await fetch(`${baseUrl}/webhooks/whatsapp`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "X-Hub-Signature-256": signBody(noButtonPayload),
      },
      body: noButtonPayload,
    });
    assert.equal(
      (await firebase.db.collection("taskAssignments").doc(`${taskCode}_emp_tech`).get()).data()?.status,
      "DECLINED"
    );
    assert.ok(
      provider.sentMessages.some((m) => m.target.phoneE164 === "+919800000001"),
      "Decline must alert reporting manager"
    );

    // 7. WhatsApp incoming voice note (audio) saying Hindi completion -> transcribed + COMPLETION_SUBMITTED
    provider.mediaResponses.set("media_audio_hindi_1", {
      buffer: createSilentWav16kMono(80),
      mimeType: "audio/ogg; codecs=opus",
    });
    speechService.nextTranscript = `Kaam ho gaya ${taskCode}`;

    const audioWebhook = JSON.stringify({
      object: "whatsapp_business_account",
      entry: [
        {
          changes: [
            {
              field: "messages",
              value: {
                messages: [
                  {
                    id: "wamid.audio_1",
                    from: "919876543210",
                    type: "audio",
                    audio: { id: "media_audio_hindi_1", mime_type: "audio/ogg", voice: true },
                  },
                ],
              },
            },
          ],
        },
      ],
    });
    const audioRes = await fetch(`${baseUrl}/webhooks/whatsapp`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "X-Hub-Signature-256": signBody(audioWebhook),
      },
      body: audioWebhook,
    });
    assert.equal(audioRes.status, 200);

    const afterAudioAssign = (
      await firebase.db.collection("taskAssignments").doc(`${taskCode}_emp_tech`).get()
    ).data()!;
    assert.equal(afterAudioAssign.status, "COMPLETION_SUBMITTED");
    assert.equal(afterAudioAssign.completionTranscript, `Kaam ho gaya ${taskCode}`);

    const inboundAudit = (
      await firebase.db.collection("inboundWhatsAppEvents").doc("wamid_audio_1").get()
    ).data()!;
    assert.equal(inboundAudit.aiIntent, "COMPLETE_TASK");
    assert.equal(inboundAudit.resultingStatus, "COMPLETION_SUBMITTED");

    // 8. Integration Health Dashboard endpoint returns all expected nodes & gates webhookStatus=CONNECTED on Meta verify
    const preHealthRes = await fetch(`${baseUrl}/api/whatsapp/health`);
    assert.equal(preHealthRes.status, 200);
    const preHealth = (await preHealthRes.json()) as {
      webhookStatus: string;
      webhookVerified: boolean;
      connectionStatus: string;
    };
    assert.equal(preHealth.webhookStatus, "AWAITING_VERIFICATION");
    assert.equal(preHealth.webhookVerified, false);
    assert.notEqual(preHealth.connectionStatus, "CONNECTED");

    const verifyRes = await fetch(
      `${baseUrl}/webhooks/whatsapp?hub.mode=subscribe&hub.verify_token=${VERIFY_TOKEN}&hub.challenge=chk_voice_1`
    );
    assert.equal(verifyRes.status, 200);
    assert.equal(await verifyRes.text(), "chk_voice_1");

    const healthRes = await fetch(`${baseUrl}/api/integrations/health`, {
      headers: { Authorization: "Bearer token_admin" },
    });
    assert.equal(healthRes.status, 200);
    const healthJson = (await healthRes.json()) as {
      firebaseStatus: string;
      whatsappConnectionStatus: string;
      webhookStatus: string;
      webhookVerified: boolean;
      lastWebhookReceivedAt: string | null;
      lastSuccessfulMessageAt: string | null;
      failedMessageCount: number;
      asrHealth: { status: string } | null;
      geminiHealth: { status: string } | null;
    };
    assert.equal(healthJson.firebaseStatus, "CONNECTED");
    assert.equal(healthJson.webhookStatus, "CONNECTED");
    assert.equal(healthJson.webhookVerified, true);
    assert.ok(healthJson.lastWebhookReceivedAt);
    assert.equal(healthJson.asrHealth?.status, "CONFIGURED");
    assert.equal(healthJson.geminiHealth?.status, "MOCK_MODE_ACTIVE");
    assert.equal(typeof healthJson.failedMessageCount, "number");
  } finally {
    authMock.verifyIdToken = originalVerify;
  }
});

test("WhatsApp completion transitions directly to COMPLETED when requireManagerVerificationForCompletion is disabled and cancels drafts cleanly", async () => {
  await seedDirectoryFixture();
  await firebase.db.collection("integrationSettings").doc("global").set({
    settingType: "INTEGRATION_HEALTH",
    autoAssignMode: false,
    requireManagerVerificationForCompletion: false,
    updatedBy: "admin_1",
  });

  const now = Timestamp.now();
  const future = Timestamp.fromMillis(Date.now() + 3600_000);
  await firebase.db.collection("tasks").doc("FS-2026-00050").set({
    taskCode: "FS-2026-00050",
    title: "Bengali Lab Check",
    description: "Check Bengali textbooks",
    additionalInstructions: "",
    createdBy: "mgr_1",
    createdByName: "Manager Priya",
    assignedEmployeeIds: ["emp_tech"],
    assignedEmployeeNames: ["Rohan Das"],
    teamId: "",
    teamName: "",
    department: "Operations",
    priority: "MEDIUM",
    status: "IN_PROGRESS",
    deadlineAt: future,
    completionRemarks: "",
    attachmentLinks: [],
    evidenceLinks: [],
    managerUids: ["mgr_1"],
    viewerUids: ["mgr_1", "emp_tech"],
    createdAt: now,
    updatedAt: now,
  });
  await firebase.db.collection("taskAssignments").doc("FS-2026-00050_emp_tech").set({
    taskId: "FS-2026-00050",
    taskCode: "FS-2026-00050",
    taskTitle: "Bengali Lab Check",
    department: "Operations",
    priority: "MEDIUM",
    employeeId: "emp_tech",
    employeeName: "Rohan Das",
    employeeWhatsapp: "+919876543210",
    managerId: "mgr_1",
    createdBy: "mgr_1",
    status: "IN_PROGRESS",
    employeeRemarks: "",
    reviewRemarks: "",
    evidenceLinks: [],
    viewerUids: ["mgr_1", "emp_tech"],
    deadlineAt: future,
    createdAt: now,
    updatedAt: now,
  });

  // Cross-employee audio from emp_leave targeting emp_tech's task MUST NOT modify emp_tech's task
  provider.mediaResponses.set("media_cross_1", {
    buffer: createSilentWav16kMono(50),
    mimeType: "audio/ogg",
  });
  speechService.nextTranscript = "কাজ শেষ হয়েছে FS-2026-00050";
  const crossAudio = JSON.stringify({
    object: "whatsapp_business_account",
    entry: [
      {
        changes: [
          {
            field: "messages",
            value: {
              messages: [
                {
                  id: "wamid.cross_audio",
                  from: "919811112222",
                  type: "audio",
                  audio: { id: "media_cross_1", mime_type: "audio/ogg" },
                },
              ],
            },
          },
        ],
      },
    ],
  });
  await fetch(`${baseUrl}/webhooks/whatsapp`, {
    method: "POST",
    headers: { "Content-Type": "application/json", "X-Hub-Signature-256": signBody(crossAudio) },
    body: crossAudio,
  });
  assert.equal(
    (await firebase.db.collection("taskAssignments").doc("FS-2026-00050_emp_tech").get()).data()?.status,
    "IN_PROGRESS"
  );

  // Genuine owner emp_tech sends Bengali text completion -> moves directly to COMPLETED
  const ownerBnText = JSON.stringify({
    object: "whatsapp_business_account",
    entry: [
      {
        changes: [
          {
            field: "messages",
            value: {
              messages: [
                {
                  id: "wamid.bn_owner",
                  from: "919876543210",
                  type: "text",
                  text: { body: "কাজ শেষ হয়েছে।" },
                },
              ],
            },
          },
        ],
      },
    ],
  });
  await fetch(`${baseUrl}/webhooks/whatsapp`, {
    method: "POST",
    headers: { "Content-Type": "application/json", "X-Hub-Signature-256": signBody(ownerBnText) },
    body: ownerBnText,
  });
  assert.equal(
    (await firebase.db.collection("taskAssignments").doc("FS-2026-00050_emp_tech").get()).data()?.status,
    "COMPLETED"
  );

  // Verify draft cancel endpoint marks voiceTaskDrafts CANCELLED
  const authMock = firebase.auth as unknown as {
    verifyIdToken: (tok: string) => Promise<{ uid: string; email?: string; email_verified?: boolean }>;
  };
  const origVerify = authMock.verifyIdToken.bind(firebase.auth);
  authMock.verifyIdToken = async () => ({ uid: "admin_1", email: "info@funscholar.com", email_verified: true });
  try {
    const pRes = await fetch(`${baseUrl}/api/voice-tasks/process`, {
      method: "POST",
      headers: {
        Authorization: "Bearer token_admin",
        "Content-Type": "application/json",
      },
      body: JSON.stringify({ transcript: "Draft to cancel", languageCode: "en-IN" }),
    });
    const pJson = (await pRes.json()) as { draftId: string };
    const cancelRes = await fetch(`${baseUrl}/api/voice-tasks/${pJson.draftId}/cancel`, {
      method: "POST",
      headers: { Authorization: "Bearer token_admin" },
    });
    assert.equal(cancelRes.status, 200);
    assert.equal(
      (await firebase.db.collection("voiceTaskDrafts").doc(pJson.draftId).get()).data()?.status,
      "CANCELLED"
    );
  } finally {
    authMock.verifyIdToken = origVerify;
  }
});
