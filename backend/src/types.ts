import { Timestamp } from "firebase-admin/firestore";

export type UserRole = "ADMIN" | "MANAGER" | "EMPLOYEE";

export type TenantRole =
  | "PLATFORM_SUPER_ADMIN"
  | "ORGANIZATION_OWNER"
  | "ORGANIZATION_ADMIN"
  | "DEPARTMENT_HEAD"
  | "MANAGER"
  | "EMPLOYEE";

export const DEFAULT_ORGANIZATION_ID = "org_funscholar";
export const DEFAULT_ORGANIZATION_NAME = "Funscholar Innovations Pvt Ltd";

export function normalizeTenantRole(
  rawRole?: string | null,
  isPlatformSuperAdmin = false
): TenantRole {
  if (isPlatformSuperAdmin) return "PLATFORM_SUPER_ADMIN";
  const upper = (rawRole || "").trim().toUpperCase();
  switch (upper) {
    case "PLATFORM_SUPER_ADMIN":
      return "PLATFORM_SUPER_ADMIN";
    case "ORGANIZATION_OWNER":
    case "OWNER":
      return "ORGANIZATION_OWNER";
    case "ORGANIZATION_ADMIN":
    case "ADMIN":
      return "ORGANIZATION_ADMIN";
    case "DEPARTMENT_HEAD":
      return "DEPARTMENT_HEAD";
    case "MANAGER":
      return "MANAGER";
    default:
      return "EMPLOYEE";
  }
}

export function tenantRoleToLegacyRole(role: TenantRole): UserRole {
  switch (role) {
    case "PLATFORM_SUPER_ADMIN":
    case "ORGANIZATION_OWNER":
    case "ORGANIZATION_ADMIN":
      return "ADMIN";
    case "DEPARTMENT_HEAD":
    case "MANAGER":
      return "MANAGER";
    default:
      return "EMPLOYEE";
  }
}

export function isOrgAdminRole(role: TenantRole | UserRole): boolean {
  return (
    role === "PLATFORM_SUPER_ADMIN" ||
    role === "ORGANIZATION_OWNER" ||
    role === "ORGANIZATION_ADMIN" ||
    role === "ADMIN"
  );
}

export function isOrgManagerOrAboveRole(role: TenantRole | UserRole): boolean {
  return (
    isOrgAdminRole(role) ||
    role === "DEPARTMENT_HEAD" ||
    role === "MANAGER"
  );
}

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
export type AccountStatus = "ACTIVE" | "INVITED" | "SUSPENDED";
export type PlanTier = "FREE" | "PRO" | "ENTERPRISE";
export type OrganizationStatus = "ACTIVE" | "SUSPENDED";
export type InvitationStatus = "PENDING" | "ACCEPTED" | "REVOKED" | "EXPIRED";

export interface OrganizationDoc {
  organizationId: string;
  name: string;
  slug: string;
  planTier: PlanTier;
  status: OrganizationStatus;
  ownerUserId: string;
  bootstrapped?: boolean;
  defaultDepartments?: string[];
  createdBy: string;
  createdAt?: Timestamp;
  updatedAt?: Timestamp;
}

export interface OrganizationMembershipDoc {
  membershipId: string;
  organizationId: string;
  organizationName: string;
  userId: string;
  email: string;
  displayName?: string;
  role: TenantRole;
  departmentId?: string;
  department: string;
  reportingManagerId?: string;
  reportingManagerName?: string;
  managerUids?: string[];
  active: boolean;
  invitedBy?: string;
  joinedAt?: Timestamp;
  createdAt?: Timestamp;
  updatedAt?: Timestamp;
}

export interface DepartmentDoc {
  departmentId: string;
  organizationId: string;
  name: string;
  description?: string;
  headUserId?: string;
  active: boolean;
  createdBy: string;
  createdAt?: Timestamp;
  updatedAt?: Timestamp;
}

export interface InvitationDoc {
  invitationId: string;
  organizationId: string;
  organizationName: string;
  email: string;
  name: string;
  whatsappNumber?: string;
  role: TenantRole;
  departmentId?: string;
  department: string;
  status: InvitationStatus;
  invitedBy: string;
  invitedByName: string;
  acceptedByUserId?: string;
  createdAt?: Timestamp;
  updatedAt?: Timestamp;
  expiresAt?: Timestamp;
}

export interface AuditLogDoc {
  auditLogId: string;
  organizationId: string;
  actorId: string;
  actorEmail: string;
  actorRole: string;
  action: string;
  targetPath: string;
  summary: string;
  metadata?: Record<string, unknown>;
  createdAt?: Timestamp;
}

export interface SubscriptionDoc {
  subscriptionId: string;
  organizationId: string;
  planTier: PlanTier;
  status: "ACTIVE" | "TRIALING" | "PAST_DUE" | "CANCELLED";
  maxEmployees: number;
  whatsappEnabled: boolean;
  voiceAiEnabled: boolean;
  updatedAt?: Timestamp;
}

export interface WhatsAppConnectionDoc {
  connectionId: string;
  organizationId: string;
  mode: string;
  connectionStatus: string;
  webhookStatus: string;
  webhookVerified: boolean;
  businessPhoneNumber?: string;
  graphApiVersion?: string;
  backendServiceUrl?: string;
  lastHealthCheckAt?: Timestamp;
  healthCheckSummary?: string;
  lastWebhookVerifiedAt?: Timestamp;
  lastWebhookReceivedAt?: Timestamp;
  lastTestMessageId?: string;
  lastTestDeliveryStatus?: string;
  lastTestRecipient?: string;
  lastTestError?: string;
  lastTestSentAt?: Timestamp;
  updatedBy: string;
  updatedAt?: Timestamp;
}

export interface UserDoc {
  userId: string;
  employeeCode?: string;
  name: string;
  email: string;
  mobileNumber: string;
  whatsappNumber: string;
  whatsappBsuid?: string | null;
  lastWhatsappInboundAt?: Timestamp | null;
  accountStatus?: AccountStatus;
  activeOrganizationId?: string;
  organizationIds?: string[];
  isPlatformSuperAdmin?: boolean;
  departmentId?: string;
  department: string;
  designation?: string;
  skills?: string[];
  role: UserRole;
  tenantRole?: TenantRole;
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
  organizationId?: string;
  userId: string;
  employeeCode?: string;
  fullName: string;
  email?: string;
  mobileNumber?: string;
  whatsappNumber: string;
  departmentId?: string;
  department: string;
  designation?: string;
  skills?: string[];
  role?: string;
  reportingManagerId?: string;
  reportingManagerName?: string;
  managerUids?: string[];
  teamIds?: string[];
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
  organizationId?: string;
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
  organizationId?: string;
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
  organizationId?: string;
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
  organizationId?: string;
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
  organizationId?: string;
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
