import { GoogleGenAI } from "@google/genai";
import { z } from "zod";
import { AppConfig } from "../config";
import {
  SpeechLanguageCode,
  TaskAssignmentDoc,
  TaskPriority,
  VoiceTaskExtraction,
  WhatsAppIntentClassification,
  WhatsAppIntentType,
} from "../types";

const voiceExtractionSchema = z.object({
  taskTitle: z.string().max(150).default("Untitled Task"),
  taskDescription: z.string().max(4000).default(""),
  department: z.string().max(80).default(""),
  requiredDesignation: z.string().max(80).default(""),
  requiredSkills: z.array(z.string().max(60)).max(15).default([]),
  employeeNameMentioned: z.string().max(100).default(""),
  priority: z.enum(["LOW", "MEDIUM", "HIGH", "CRITICAL"]).default("MEDIUM"),
  deadlineIso: z.string().nullable().default(null),
  deadlineDisplay: z.string().nullable().default(null),
  location: z.string().max(150).default(""),
  completionEvidenceRequired: z.boolean().default(false),
  missingInformation: z.array(z.string().max(120)).max(10).default([]),
  clarificationRequired: z.boolean().default(false),
  clarificationQuestion: z.string().max(400).default(""),
});

const whatsappIntentSchema = z.object({
  intent: z.enum([
    "ACCEPT_TASK",
    "DECLINE_TASK",
    "START_TASK",
    "COMPLETE_TASK",
    "REPORT_BLOCKER",
    "PROVIDE_UPDATE",
    "ASK_QUESTION",
    "UNKNOWN",
  ]),
  confidence: z.number().min(0).max(1).default(0.5),
  isUnambiguousCompletion: z.boolean().default(false),
  taskCode: z.string().nullable().default(null),
  remarks: z.string().max(1000).default(""),
  reason: z.string().max(300).default(""),
  languageDetected: z.string().max(30).default("unknown"),
});

export interface GeminiHealthStatus {
  mode: "LIVE" | "MOCK";
  connected: boolean;
  status: string;
  model: string;
  details: string;
}

export interface GeminiTaskService {
  readonly mode: "LIVE" | "MOCK";
  extractVoiceTask(params: {
    transcript: string;
    languageCode: SpeechLanguageCode;
    departments: string[];
    nowDate?: Date;
  }): Promise<VoiceTaskExtraction>;
  classifyWhatsAppIntent(params: {
    text: string;
    languageHint?: SpeechLanguageCode;
    activeAssignments: Array<{ taskCode: string; taskTitle: string; status: string }>;
  }): Promise<WhatsAppIntentClassification>;
  checkHealth(): Promise<GeminiHealthStatus>;
}

export function formatCurrentIstContext(nowDate: Date = new Date()): {
  isoIst: string;
  readableIst: string;
  weekdayIst: string;
} {
  const formatter = new Intl.DateTimeFormat("sv-SE", {
    timeZone: "Asia/Kolkata",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
    second: "2-digit",
    hour12: false,
  });
  const parts = formatter.format(nowDate).replace(" ", "T");
  const isoIst = `${parts}+05:30`;
  const readableIst = new Intl.DateTimeFormat("en-IN", {
    dateStyle: "full",
    timeStyle: "short",
    timeZone: "Asia/Kolkata",
  }).format(nowDate);
  const weekdayIst = new Intl.DateTimeFormat("en-IN", {
    weekday: "long",
    timeZone: "Asia/Kolkata",
  }).format(nowDate);
  return { isoIst, readableIst, weekdayIst };
}

function sanitizeJsonResponse(raw: string): unknown {
  const trimmed = raw.trim();
  const fenceMatch = trimmed.match(/```(?:json)?\s*([\s\S]*?)```/i);
  const candidate = fenceMatch ? fenceMatch[1].trim() : trimmed;
  return JSON.parse(candidate);
}

function validateDeadlineIso(iso: string | null): string | null {
  if (!iso) return null;
  const parsed = Date.parse(iso);
  if (Number.isNaN(parsed)) return null;
  return new Date(parsed).toISOString();
}

export class LiveGeminiTaskService implements GeminiTaskService {
  public readonly mode = "LIVE" as const;
  private client: GoogleGenAI | null = null;

  constructor(private readonly config: AppConfig) {}

  private getClient(): GoogleGenAI {
    if (!this.config.geminiApiKey) {
      throw new Error(
        "GEMINI_API_KEY is not configured in server secrets. Add gemini-api-key to Cloud Run Secret Manager."
      );
    }
    if (!this.client) {
      this.client = new GoogleGenAI({ apiKey: this.config.geminiApiKey });
    }
    return this.client;
  }

  async extractVoiceTask(params: {
    transcript: string;
    languageCode: SpeechLanguageCode;
    departments: string[];
    nowDate?: Date;
  }): Promise<VoiceTaskExtraction> {
    const ai = this.getClient();
    const { isoIst, readableIst, weekdayIst } = formatCurrentIstContext(
      params.nowDate || new Date()
    );

    const prompt = [
      `You are the structured task-extraction engine for Funscholar Task Manager.`,
      `Current Asia/Kolkata date and time: ${readableIst} (${weekdayIst}, ISO: ${isoIst}).`,
      `Input transcript language hint: ${params.languageCode} (may be English, Hindi, Bengali, or Hinglish/mixed).`,
      `Known company departments: ${params.departments.join(", ") || "Operations, Logistics, Content, Academic, Accounts, Support"}.`,
      ``,
      `TASK EXTRACTION RULES:`,
      `1. Extract structured fields into valid JSON ONLY matching the exact keys requested.`,
      `2. Never invent or guess a deadline. If no date or time was spoken in the transcript, return "deadlineIso": null and "deadlineDisplay": null, and include "deadline" in "missingInformation".`,
      `3. If a relative date or time IS spoken (e.g., "today 5 PM", "tomorrow", "kal subah 10 baje", "আগামীকাল বিকেল ৪টে"), resolve it strictly using the Asia/Kolkata (+05:30) reference timestamp above.`,
      `4. Never invent employee IDs, phone numbers, or emails. Only copy a spoken person's name into "employeeNameMentioned" if mentioned.`,
      `5. Map "priority" to one of: LOW, MEDIUM, HIGH, CRITICAL (default MEDIUM if unspoken).`,
      `6. If task title/action is too vague or critical details like assignee/department/deadline are missing, set "clarificationRequired": true and list concise field names in "missingInformation".`,
      ``,
      `Required JSON keys:`,
      `{`,
      `  "taskTitle": string (short actionable English title, <= 120 chars),`,
      `  "taskDescription": string (detailed English/clear description),`,
      `  "department": string (best matching company department or ""),`,
      `  "requiredDesignation": string (e.g., "Technician", "Coordinator", "Accountant", or ""),`,
      `  "requiredSkills": string[],`,
      `  "employeeNameMentioned": string (name if explicitly spoken, else ""),`,
      `  "priority": "LOW" | "MEDIUM" | "HIGH" | "CRITICAL",`,
      `  "deadlineIso": string | null (ISO 8601 with +05:30 offset if spoken, else null),`,
      `  "deadlineDisplay": string | null (human readable IST string if spoken, else null),`,
      `  "location": string (site/city/room if spoken, else ""),`,
      `  "completionEvidenceRequired": boolean,`,
      `  "missingInformation": string[],`,
      `  "clarificationRequired": boolean,`,
      `  "clarificationQuestion": string`,
      `}`,
      ``,
      `Transcript:`,
      `"""${params.transcript.slice(0, 3000)}"""`,
    ].join("\n");

    const response = await ai.models.generateContent({
      model: this.config.geminiModel,
      contents: prompt,
      config: {
        temperature: 0.1,
        responseMimeType: "application/json",
      },
    });

    const rawText = response.text || "";
    const parsedJson = sanitizeJsonResponse(rawText);
    const validated = voiceExtractionSchema.parse(parsedJson);
    const safeDeadline = validateDeadlineIso(validated.deadlineIso);

    const missing = new Set(validated.missingInformation);
    if (!safeDeadline) missing.add("deadline");

    return {
      ...validated,
      taskTitle: validated.taskTitle.trim() || "New Voice Task",
      deadlineIso: safeDeadline,
      deadlineDisplay: safeDeadline ? validated.deadlineDisplay : null,
      missingInformation: Array.from(missing),
      clarificationRequired:
        validated.clarificationRequired || !validated.taskTitle.trim(),
    };
  }

  async classifyWhatsAppIntent(params: {
    text: string;
    languageHint?: SpeechLanguageCode;
    activeAssignments: Array<{ taskCode: string; taskTitle: string; status: string }>;
  }): Promise<WhatsAppIntentClassification> {
    const ai = this.getClient();
    const tasksContext =
      params.activeAssignments.length === 0
        ? "None"
        : params.activeAssignments
            .map((a) => `- ${a.taskCode}: ${a.taskTitle} (current status: ${a.status})`)
            .join("\n");

    const prompt = [
      `You are the WhatsApp message intent classifier for Funscholar Task Manager.`,
      `Employees may write or send voice-note transcripts in English, Hindi, or Bengali (including transliterated Hindi/Bengali).`,
      `Examples:`,
      `- "Kaam ho gaya." / "काम हो गया" / "কাজ শেষ হয়েছে।" / "Done" / "Completed the delivery" -> COMPLETE_TASK (isUnambiguousCompletion: true)`,
      `- "Task start kar diya" / "শুরু করেছি" -> START_TASK`,
      `- "I accept this task" / "Haan kar lunga" -> ACCEPT_TASK`,
      `- "Cannot do this today, I am on leave" -> DECLINE_TASK`,
      `- "Stuck at gate, no key" / "Problem aa gayi hai" -> REPORT_BLOCKER`,
      `- "Still working on it, 50% done" -> PROVIDE_UPDATE (NOT COMPLETE_TASK!)`,
      `- "Kab tak complete karna hai?" / "Please share address" / "Okay" -> ASK_QUESTION or UNKNOWN (isUnambiguousCompletion: false)`,
      ``,
      `STRICT SAFETY RULE: Set "isUnambiguousCompletion": true ONLY when the employee clearly states the work/task is finished or completed. NEVER set it true for greetings, questions, partial progress, or vague phrases.`,
      ``,
      `Employee's active assignments:`,
      tasksContext,
      ``,
      `Language hint: ${params.languageHint || "auto"}`,
      `Employee message: """${params.text.slice(0, 1500)}"""`,
      ``,
      `Return valid JSON ONLY:`,
      `{`,
      `  "intent": "ACCEPT_TASK" | "DECLINE_TASK" | "START_TASK" | "COMPLETE_TASK" | "REPORT_BLOCKER" | "PROVIDE_UPDATE" | "ASK_QUESTION" | "UNKNOWN",`,
      `  "confidence": number (0.0 to 1.0),`,
      `  "isUnambiguousCompletion": boolean,`,
      `  "taskCode": string | null (FS-YYYY-NNNNN if explicitly mentioned or clearly matching one active assignment),`,
      `  "remarks": string (concise English summary + original phrase),`,
      `  "reason": string (why this intent was chosen),`,
      `  "languageDetected": string`,
      `}`,
    ].join("\n");

    const response = await ai.models.generateContent({
      model: this.config.geminiModel,
      contents: prompt,
      config: {
        temperature: 0.0,
        responseMimeType: "application/json",
      },
    });

    const parsedJson = sanitizeJsonResponse(response.text || "");
    const validated = whatsappIntentSchema.parse(parsedJson);
    const normalizedCode =
      validated.taskCode && /^FS-\d{4}-\d{5}$/i.test(validated.taskCode.trim())
        ? validated.taskCode.trim().toUpperCase()
        : null;

    return {
      ...validated,
      taskCode: normalizedCode,
      isUnambiguousCompletion:
        validated.intent === "COMPLETE_TASK" &&
        validated.isUnambiguousCompletion &&
        validated.confidence >= 0.7,
    };
  }

  async checkHealth(): Promise<GeminiHealthStatus> {
    if (!this.config.geminiApiKey) {
      return {
        mode: "LIVE",
        connected: false,
        status: "NOT_CONFIGURED",
        model: this.config.geminiModel,
        details:
          "GEMINI_API_KEY is missing in server environment / Secret Manager.",
      };
    }

    return {
      mode: "LIVE",
      connected: true,
      status: "CONFIGURED",
      model: this.config.geminiModel,
      details: `Server-side Gemini SDK configured (${this.config.geminiModel}).`,
    };
  }
}

/**
 * Explicit mock implementation used ONLY when AI_PROVIDER_MODE=mock or injected in tests.
 */
export class DeterministicMockGeminiService implements GeminiTaskService {
  public readonly mode = "MOCK" as const;

  async extractVoiceTask(params: {
    transcript: string;
    languageCode: SpeechLanguageCode;
    departments: string[];
    nowDate?: Date;
  }): Promise<VoiceTaskExtraction> {
    const text = params.transcript.trim();
    const lower = text.toLowerCase();
    const priority: TaskPriority =
      lower.includes("critical") || lower.includes("urgent")
        ? "CRITICAL"
        : lower.includes("high")
          ? "HIGH"
          : lower.includes("low")
            ? "LOW"
            : "MEDIUM";

    const matchedDept =
      params.departments.find((d) => lower.includes(d.toLowerCase())) || "";

    let deadlineIso: string | null = null;
    let deadlineDisplay: string | null = null;
    const base = params.nowDate || new Date();
    if (lower.includes("tomorrow") || lower.includes("kal") || text.includes("আগামীকাল")) {
      const target = new Date(base.getTime() + 24 * 60 * 60 * 1000);
      target.setUTCHours(11, 30, 0, 0); // 17:00 IST
      deadlineIso = target.toISOString();
      deadlineDisplay = "Tomorrow, 5:00 PM IST";
    } else if (lower.includes("today") || lower.includes("aaj")) {
      const target = new Date(base.getTime() + 4 * 60 * 60 * 1000);
      deadlineIso = target.toISOString();
      deadlineDisplay = "Today (+4h) IST";
    }

    const missingInformation: string[] = [];
    if (!deadlineIso) missingInformation.push("deadline");
    if (!matchedDept) missingInformation.push("department");

    return {
      taskTitle: text.slice(0, 72) || "Voice Assigned Task",
      taskDescription: text,
      department: matchedDept,
      requiredDesignation: lower.includes("technician")
        ? "Technician"
        : lower.includes("accountant")
          ? "Accountant"
          : "",
      requiredSkills: lower.includes("robotics") ? ["robotics"] : [],
      employeeNameMentioned: "",
      priority,
      deadlineIso,
      deadlineDisplay,
      location: "",
      completionEvidenceRequired:
        lower.includes("photo") || lower.includes("proof") || lower.includes("evidence"),
      missingInformation,
      clarificationRequired: missingInformation.length > 0,
      clarificationQuestion:
        missingInformation.length > 0
          ? `Please confirm ${missingInformation.join(", ")}.`
          : "",
    };
  }

  async classifyWhatsAppIntent(params: {
    text: string;
  }): Promise<WhatsAppIntentClassification> {
    const raw = params.text.trim();
    const lower = raw.toLowerCase();
    const codeMatch = raw.match(/\b(FS-\d{4}-\d{5})\b/i);
    const taskCode = codeMatch ? codeMatch[1].toUpperCase() : null;

    const hasNegationOrPartial =
      /\b(not|no|never|isn't|isnt|aren't|arent|haven't|havent|hasn't|hasnt|didn't|didnt|don't|dont|yet|almost|nearly|half|partially|pending|will|to be|when|if|check|whether)\b/i.test(
        lower
      ) ||
      /\b\d{1,2}\s*%/i.test(lower) ||
      /\bnahi\b/i.test(lower) ||
      raw.includes("নয়") ||
      raw.includes("বাকি");

    let intent: WhatsAppIntentType = "UNKNOWN";
    let unambiguous = false;
    if (/\b(help|madad|sahayata)\b/i.test(lower)) {
      intent = "ASK_QUESTION";
    } else if (
      !hasNegationOrPartial &&
      (/\b(done|completed|finished)\b/i.test(lower) ||
        /kaam\s+ho\s+gaya/i.test(lower) ||
        raw.includes("काम हो गया") ||
        raw.includes("কাজ শেষ") ||
        raw.includes("হয়ে গেছে"))
    ) {
      if (!raw.includes("?")) {
        intent = "COMPLETE_TASK";
        unambiguous = true;
      } else {
        intent = "ASK_QUESTION";
      }
    } else if (
      !hasNegationOrPartial &&
      (/^\s*(accept|accepted|yes|ok i accept|i accept|haan)\b/i.test(lower) ||
        /\b(accept the task|i accept|ok i will|haan kar lunga)\b/i.test(lower))
    ) {
      intent = "ACCEPT_TASK";
    } else if (/\b(decline|cannot do|can't do|on leave)\b/i.test(lower)) {
      intent = "DECLINE_TASK";
    } else if (/\b(start|started|beginning|working now)\b/i.test(lower)) {
      intent = "START_TASK";
    } else if (/\b(blocked|stuck|issue|problem)\b/i.test(lower)) {
      intent = "REPORT_BLOCKER";
    } else if (raw.includes("?")) {
      intent = "ASK_QUESTION";
    }

    return {
      intent,
      confidence: intent === "UNKNOWN" ? 0.35 : 0.92,
      isUnambiguousCompletion: unambiguous,
      taskCode,
      remarks: raw,
      reason: `Matched deterministic rule (${intent})`,
      languageDetected: "auto",
    };
  }

  async checkHealth(): Promise<GeminiHealthStatus> {
    return {
      mode: "MOCK",
      connected: false,
      status: "MOCK_MODE_ACTIVE",
      model: "deterministic-mock",
      details:
        "Gemini service running in MOCK test mode. Configure GEMINI_API_KEY in Secret Manager and set AI_PROVIDER_MODE=auto for live Gemini.",
    };
  }
}

export function createGeminiTaskService(config: AppConfig): GeminiTaskService {
  if (config.aiProviderMode === "mock") {
    return new DeterministicMockGeminiService();
  }
  return new LiveGeminiTaskService(config);
}
