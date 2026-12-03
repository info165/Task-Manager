import { Timestamp } from "firebase-admin/firestore";

export type UserRole = "ADMIN" | "MANAGER" | "EMPLOYEE";
export type TaskPriority = "LOW" | "MEDIUM" | "HIGH" | "CRITICAL";
export type TaskStatus =
  | "ASSIGNED"
  | "ACCEPTED"
  | "DECLINED"
  | "IN_PROGRESS"
  | "BLOCKED"
  | "COMPLETION_SUBMITTED"
  | "COMPLETED"
  | "APPROVED"
  | "REJECTED"
  | "CANCELLED";

export type AvailabilityStatus = "AVAILABLE" | "BUSY" | "ON_LEAVE" | "OFFLINE";
export type SpeechLanguageCode = "en-IN" | "hi-IN" | "bn-IN";

export interface UserDoc {
  userId: string;
  employeeCode?: string;
  name: string;
  email: string;
  mobileNumber: string;
  whatsappNumber: string;
  whatsappBsuid?: string | null;
  lastWhatsappInboundAt?: Timestamp | null;
  departmentId?: string;
  department: string;
  designation?: string;
  skills?: string[];
  role: UserRole;
  reportingManagerId: string;
  reportingManagerName: string;
  managerUids: string[];
  teamIds: string[];
  active: boolean;
  availabilityStatus?: AvailabilityStatus;
  currentOpenTaskCount?: number;
  preferredLanguage?: SpeechLanguageCode;
  whatsappNotificationConsent?: boolean;
  notificationsEnabled: boolean;
  fcmToken?: string | null;
  createdBy: string;
  createdAt?: Timestamp;
  updatedAt?: Timestamp;
}

export interface EmployeeDoc {
  employeeId: string;
  userId: string;
  fullName: string;
  email?: string;
  mobileNumber?: string;
  whatsappNumber: string;
  departmentId?: string;
  department: string;
  designation?: string;
  skills?: string[];
  reportingManagerId?: string;
  reportingManagerName?: string;
  managerUids?: string[];
  active: boolean;
  availabilityStatus?: AvailabilityStatus;
  currentOpenTaskCount?: number;
  preferredLanguage?: SpeechLanguageCode;
  whatsappNotificationConsent?: boolean;
  createdBy: string;
  createdAt?: Timestamp;
  updatedAt?: Timestamp;
}

export interface RoutingRuleDoc {
  ruleId: string;
  name: string;
  department: string;
  requiredDesignation?: string;
  requiredSkills?: string[];
  preferredEmployeeIds?: string[];
  priority?: number;
  autoAssignEnabled: boolean;
  maxOpenTasksThreshold?: number;
  preferSameDepartment?: boolean;
  preferAvailableOnly?: boolean;
  active: boolean;
  createdBy: string;
  createdAt?: Timestamp;
  updatedAt?: Timestamp;
}

export interface IntegrationSettingsDoc {
  settingType: string;
  autoAssignMode?: boolean;
  requireManagerVerificationForCompletion?: boolean;
  autoSendOnTaskAssign?: boolean;
  backendServiceUrl?: string;
  webhookEndpoint?: string;
  firebaseStatus?: string;
  whatsappMode?: string;
  whatsappStatus?: string;
  webhookStatus?: string;
  lastWebhookReceivedAt?: Timestamp | null;
  asrStatus?: string;
  geminiStatus?: string;
  lastSuccessfulMessageAt?: Timestamp | null;
  failedMessageCount?: number;
  healthSummary?: string;
  updatedBy: string;
  updatedAt?: Timestamp;
}

export interface TaskDoc {
  taskCode: string;
  title: string;
  description: string;
  additionalInstructions: string;
  requiredDesignation?: string;
  requiredSkills?: string[];
  location?: string;
  completionEvidenceRequired?: boolean;
  createdViaVoice?: boolean;
  voiceDraftId?: string;
  transcript?: string;
  createdBy: string;
  createdByName: string;
  assignedEmployeeIds: string[];
  assignedEmployeeNames: string[];
  teamId: string;
  teamName: string;
  department: string;
  priority: TaskPriority;
  status: TaskStatus;
  deadlineAt: Timestamp;
  completedAt?: Timestamp | null;
  completionRemarks: string;
  attachmentLinks: string[];
  evidenceLinks: string[];
  managerUids: string[];
  viewerUids: string[];
  createdAt?: Timestamp;
  updatedAt?: Timestamp;
}

export interface TaskAssignmentDoc {
  taskId: string;
  taskCode: string;
  taskTitle: string;
  department: string;
  priority: TaskPriority;
  employeeId: string;
  employeeName: string;
  employeeWhatsapp: string;
  managerId: string;
  createdBy: string;
  status: TaskStatus;
  employeeRemarks: string;
  reviewRemarks: string;
  completionTranscript?: string;
  lastOutgoingMessageId?: string;
  evidenceLinks: string[];
  viewerUids: string[];
  deadlineAt: Timestamp;
  acceptedAt?: Timestamp | null;
  submittedAt?: Timestamp | null;
  completedAt?: Timestamp | null;
  lastReminderAt?: Timestamp | null;
  reminderTypeLastSent?: string | null;
  reminderCount?: number;
  createdAt?: Timestamp;
  updatedAt?: Timestamp;
}

export interface VoiceTaskExtraction {
  taskTitle: string;
  taskDescription: string;
  department: string;
  requiredDesignation: string;
  requiredSkills: string[];
  employeeNameMentioned: string;
  priority: TaskPriority;
  deadlineIso: string | null;
  deadlineDisplay: string | null;
  location: string;
  completionEvidenceRequired: boolean;
  missingInformation: string[];
  clarificationRequired: boolean;
  clarificationQuestion: string;
}

export interface RoutingCandidate {
  employeeId: string;
  userId: string;
  employeeCode: string;
  fullName: string;
  department: string;
  designation: string;
  skills: string[];
  whatsappNumber: string;
  availabilityStatus: AvailabilityStatus;
  currentOpenTaskCount: number;
  score: number;
  matchReasons: string[];
  warnings: string[];
}

export interface RoutingRecommendation {
  candidates: RoutingCandidate[];
  recommendedEmployeeIds: string[];
  autoAssignEligible: boolean;
  autoAssignReason: string;
  needsClarification: boolean;
  clarificationReason: string;
  matchedRuleId: string | null;
  matchedRuleName: string | null;
}

export interface VoiceTaskDraftDoc {
  draftId: string;
  createdBy: string;
  languageCode: SpeechLanguageCode;
  transcript: string;
  asrMode: "LIVE" | "MOCK" | "TEXT_INPUT";
  geminiMode: "LIVE" | "MOCK";
  extraction: VoiceTaskExtraction;
  routing: RoutingRecommendation;
  status: "DRAFT" | "CONFIRMED" | "CANCELLED";
  confirmedTaskId?: string;
  createdAt?: Timestamp;
  updatedAt?: Timestamp;
}

export type WhatsAppIntentType =
  | "ACCEPT_TASK"
  | "DECLINE_TASK"
  | "START_TASK"
  | "COMPLETE_TASK"
  | "REPORT_BLOCKER"
  | "PROVIDE_UPDATE"
  | "ASK_QUESTION"
  | "UNKNOWN";

export interface WhatsAppIntentClassification {
  intent: WhatsAppIntentType;
  confidence: number;
  isUnambiguousCompletion: boolean;
  taskCode: string | null;
  remarks: string;
  reason: string;
  languageDetected: string;
}

export type CommandVerb =
  | "ACCEPT"
  | "DECLINE"
  | "START"
  | "DONE"
  | "BLOCKED"
  | "HELP";

export interface ParsedCommand {
  verb: CommandVerb | null;
  taskCode: string | null;
  remarks: string;
  rawText: string;
  source: "BUTTON" | "TEXT" | "AUDIO" | "AI_INTENT";
}

export interface MetaWebhookPayload {
  object?: string;
  entry?: Array<{
    id?: string;
    changes?: Array<{
      field?: string;
      value?: {
        messaging_product?: string;
        metadata?: {
          display_phone_number?: string;
          phone_number_id?: string;
        };
        contacts?: Array<{
          profile?: { name?: string };
          wa_id?: string;
          user_id?: string;
        }>;
        messages?: Array<{
          from?: string;
          from_user_id?: string;
          id?: string;
          timestamp?: string;
          type?: string;
          context?: {
            from?: string;
            id?: string;
          };
          text?: { body?: string };
          button?: { payload?: string; text?: string };
          interactive?: {
            type?: string;
            button_reply?: { id?: string; title?: string };
            list_reply?: { id?: string; title?: string };
          };
          audio?: {
            id?: string;
            mime_type?: string;
            voice?: boolean;
            sha256?: string;
          };
        }>;
        statuses?: Array<{
          id?: string;
          status?: string;
          timestamp?: string;
          recipient_id?: string;
          recipient_user_id?: string;
          errors?: Array<{ code?: number; title?: string; message?: string }>;
        }>;
      };
    }>;
  }>;
}
