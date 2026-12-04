package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface UiState<out T> {
  data object Loading : UiState<Nothing>
  data class Success<T>(val data: T) : UiState<T>
  data class Error(val message: String) : UiState<Nothing>
}

enum class UserRole(val label: String) {
  ADMIN("Admin"),
  MANAGER("Manager"),
  EMPLOYEE("Employee");

  companion object {
    fun fromRaw(raw: String?): UserRole =
      entries.firstOrNull { it.name == raw?.uppercase(Locale.US) } ?: EMPLOYEE
  }
}

enum class TenantRole(val label: String) {
  PLATFORM_SUPER_ADMIN("Platform Super Admin"),
  ORGANIZATION_OWNER("Organization Owner"),
  ORGANIZATION_ADMIN("Organization Admin"),
  DEPARTMENT_HEAD("Department Head"),
  MANAGER("Manager"),
  EMPLOYEE("Employee");

  val isOrgAdmin: Boolean
    get() = this == PLATFORM_SUPER_ADMIN ||
      this == ORGANIZATION_OWNER ||
      this == ORGANIZATION_ADMIN

  val isManagerOrAbove: Boolean
    get() = isOrgAdmin || this == DEPARTMENT_HEAD || this == MANAGER

  fun toLegacyRole(): UserRole = when (this) {
    PLATFORM_SUPER_ADMIN, ORGANIZATION_OWNER, ORGANIZATION_ADMIN -> UserRole.ADMIN
    DEPARTMENT_HEAD, MANAGER -> UserRole.MANAGER
    EMPLOYEE -> UserRole.EMPLOYEE
  }

  companion object {
    fun fromRaw(raw: String?): TenantRole {
      val norm = raw?.trim()?.uppercase(Locale.US) ?: return EMPLOYEE
      if (norm == "ADMIN") return ORGANIZATION_ADMIN
      return entries.firstOrNull { it.name == norm } ?: EMPLOYEE
    }
  }
}

enum class SyncStatus(val label: String) {
  IDLE("Ready"),
  SAVING("Saving..."),
  SAVED("Saved to Cloud"),
  PENDING_SYNCHRONISATION("Pending Synchronisation"),
  FAILED("Save Failed"),
}

enum class AvailabilityStatus(val label: String) {
  AVAILABLE("Available"),
  BUSY("Busy"),
  ON_LEAVE("On Leave"),
  OFFLINE("Offline");

  companion object {
    fun fromRaw(raw: String?): AvailabilityStatus =
      entries.firstOrNull { it.name == raw?.uppercase(Locale.US) } ?: AVAILABLE
  }
}

enum class SpeechLanguageOption(
  val code: String,
  val displayLabel: String,
  val shortTag: String,
) {
  EN_IN("en-IN", "English (India)", "English"),
  HI_IN("hi-IN", "हिन्दी (India)", "हिन्दी"),
  BN_IN("bn-IN", "বাংলা (India)", "বাংলা");

  companion object {
    fun fromCode(code: String?): SpeechLanguageOption =
      entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: EN_IN
  }
}

enum class TaskPriority(val label: String, val sortOrder: Int) {
  LOW("Low", 1),
  MEDIUM("Medium", 2),
  HIGH("High", 3),
  CRITICAL("Critical", 4);

  companion object {
    fun fromRaw(raw: String?): TaskPriority =
      entries.firstOrNull { it.name == raw?.uppercase(Locale.US) } ?: MEDIUM
  }
}

enum class TaskStatus(val label: String) {
  ASSIGNED("Assigned"),
  ACCEPTED("Accepted"),
  DECLINED("Declined"),
  IN_PROGRESS("In Progress"),
  BLOCKED("Blocked"),
  COMPLETION_SUBMITTED("Completion Submitted"),
  COMPLETED("Completed"),
  APPROVED("Approved"),
  REJECTED("Rejected"),
  CANCELLED("Cancelled");

  val isTerminal: Boolean
    get() = this == APPROVED || this == COMPLETED || this == CANCELLED

  val isPendingWork: Boolean
    get() = this == ASSIGNED ||
      this == ACCEPTED ||
      this == IN_PROGRESS ||
      this == BLOCKED ||
      this == REJECTED ||
      this == DECLINED

  companion object {
    fun fromRaw(raw: String?): TaskStatus =
      entries.firstOrNull { it.name == raw?.uppercase(Locale.US) } ?: ASSIGNED
  }
}

@Keep
@IgnoreExtraProperties
data class Organization(
  @DocumentId val id: String = "",
  val organizationId: String = "",
  val name: String = "",
  val slug: String = "",
  val planTier: String = "FREE",
  val status: String = "ACTIVE",
  val ownerUserId: String = "",
  val bootstrapped: Boolean = false,
  val defaultDepartments: List<String> = emptyList(),
  val createdBy: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class OrganizationMembership(
  @DocumentId val id: String = "",
  val membershipId: String = "",
  val organizationId: String = "",
  val organizationName: String = "",
  val userId: String = "",
  val email: String = "",
  val displayName: String = "",
  val role: String = TenantRole.EMPLOYEE.name,
  val departmentId: String = "",
  val department: String = "",
  val reportingManagerId: String = "",
  val reportingManagerName: String = "",
  val managerUids: List<String> = emptyList(),
  val active: Boolean = true,
  val invitedBy: String = "",
  val invitationId: String = "",
  @ServerTimestamp val joinedAt: Timestamp? = null,
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
) {
  val tenantRoleEnum: TenantRole get() = TenantRole.fromRaw(role)
}

@Keep
@IgnoreExtraProperties
data class OrganizationInvitation(
  @DocumentId val id: String = "",
  val invitationId: String = "",
  val organizationId: String = "",
  val organizationName: String = "",
  val email: String = "",
  val name: String = "",
  val whatsappNumber: String = "",
  val role: String = TenantRole.EMPLOYEE.name,
  val departmentId: String = "",
  val department: String = "",
  val status: String = "PENDING",
  val invitedBy: String = "",
  val invitedByName: String = "",
  val acceptedByUserId: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
) {
  val tenantRoleEnum: TenantRole get() = TenantRole.fromRaw(role)
}

@Keep
@IgnoreExtraProperties
data class DepartmentRecord(
  @DocumentId val id: String = "",
  val departmentId: String = "",
  val organizationId: String = "",
  val name: String = "",
  val description: String = "",
  val headUserId: String = "",
  val active: Boolean = true,
  val createdBy: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
)

data class FirestoreDiagnosticsInfo(
  val projectId: String = "",
  val firestoreDatabaseId: String = "",
  val connected: Boolean = false,
  val activeOrganizationId: String = "",
  val activeOrganizationName: String = "",
  val tenantRole: String = "",
  val legacyRole: String = "",
  val membershipVerified: Boolean = false,
  val message: String = "",
)

data class OrganizationsMeResponse(
  val uid: String = "",
  val email: String = "",
  val activeOrganizationId: String? = null,
  val tenantRole: TenantRole = TenantRole.EMPLOYEE,
  val memberships: List<OrganizationMembership> = emptyList(),
  val organizations: List<Organization> = emptyList(),
  val pendingInvitations: List<OrganizationInvitation> = emptyList(),
)

@Keep
@IgnoreExtraProperties
data class UserProfile(
  @DocumentId val id: String = "",
  val userId: String = "",
  val employeeCode: String = "",
  val name: String = "",
  val email: String = "",
  val mobileNumber: String = "",
  val whatsappNumber: String = "",
  val accountStatus: String = "ACTIVE",
  val activeOrganizationId: String = "",
  val organizationIds: List<String> = emptyList(),
  val isPlatformSuperAdmin: Boolean = false,
  val departmentId: String = "",
  val department: String = "",
  val designation: String = "",
  val skills: List<String> = emptyList(),
  val role: String = UserRole.EMPLOYEE.name,
  val tenantRole: String = "",
  val reportingManagerId: String = "",
  val reportingManagerName: String = "",
  val managerUids: List<String> = emptyList(),
  val teamIds: List<String> = emptyList(),
  val active: Boolean = true,
  val availabilityStatus: String = AvailabilityStatus.AVAILABLE.name,
  val currentOpenTaskCount: Int = 0,
  val preferredLanguage: String = SpeechLanguageOption.EN_IN.code,
  val whatsappNotificationConsent: Boolean = true,
  val notificationsEnabled: Boolean = true,
  val fcmToken: String? = null,
  val whatsappBsuid: String? = null,
  val lastWhatsappInboundAt: Timestamp? = null,
  val createdBy: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
) {
  val roleEnum: UserRole get() = UserRole.fromRaw(role)
  val tenantRoleEnum: TenantRole get() = TenantRole.fromRaw(tenantRole.ifBlank { role })
  val availabilityEnum: AvailabilityStatus get() = AvailabilityStatus.fromRaw(availabilityStatus)
}

@Keep
@IgnoreExtraProperties
data class Team(
  @DocumentId val id: String = "",
  val organizationId: String = "",
  val name: String = "",
  val department: String = "",
  val leaderId: String = "",
  val leaderName: String = "",
  val memberIds: List<String> = emptyList(),
  val memberNames: List<String> = emptyList(),
  val viewerUids: List<String> = emptyList(),
  val active: Boolean = true,
  val createdBy: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class TaskItem(
  @DocumentId val id: String = "",
  val organizationId: String = "",
  val taskCode: String = "",
  val title: String = "",
  val description: String = "",
  val additionalInstructions: String = "",
  val requiredDesignation: String = "",
  val requiredSkills: List<String> = emptyList(),
  val location: String = "",
  val completionEvidenceRequired: Boolean = false,
  val createdViaVoice: Boolean = false,
  val voiceDraftId: String = "",
  val transcript: String = "",
  val createdBy: String = "",
  val createdByName: String = "",
  val assignedEmployeeIds: List<String> = emptyList(),
  val assignedEmployeeNames: List<String> = emptyList(),
  val teamId: String = "",
  val teamName: String = "",
  val department: String = "",
  val priority: String = TaskPriority.MEDIUM.name,
  val status: String = TaskStatus.ASSIGNED.name,
  val deadlineAt: Timestamp? = null,
  val completedAt: Timestamp? = null,
  val completionRemarks: String = "",
  val attachmentLinks: List<String> = emptyList(),
  val evidenceLinks: List<String> = emptyList(),
  val managerUids: List<String> = emptyList(),
  val viewerUids: List<String> = emptyList(),
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
) {
  val priorityEnum: TaskPriority get() = TaskPriority.fromRaw(priority)
  val statusEnum: TaskStatus get() = TaskStatus.fromRaw(status)

  fun isOverdue(nowMillis: Long = System.currentTimeMillis()): Boolean {
    val deadline = deadlineAt?.toDate()?.time ?: return false
    return !statusEnum.isTerminal &&
      statusEnum != TaskStatus.COMPLETION_SUBMITTED &&
      deadline < nowMillis
  }
}

@Keep
@IgnoreExtraProperties
data class TaskAssignment(
  @DocumentId val id: String = "",
  val organizationId: String = "",
  val taskId: String = "",
  val taskCode: String = "",
  val taskTitle: String = "",
  val department: String = "",
  val priority: String = TaskPriority.MEDIUM.name,
  val employeeId: String = "",
  val employeeName: String = "",
  val employeeWhatsapp: String = "",
  val managerId: String = "",
  val createdBy: String = "",
  val status: String = TaskStatus.ASSIGNED.name,
  val employeeRemarks: String = "",
  val reviewRemarks: String = "",
  val completionTranscript: String = "",
  val lastOutgoingMessageId: String = "",
  val evidenceLinks: List<String> = emptyList(),
  val viewerUids: List<String> = emptyList(),
  val deadlineAt: Timestamp? = null,
  val acceptedAt: Timestamp? = null,
  val submittedAt: Timestamp? = null,
  val completedAt: Timestamp? = null,
  val lastReminderAt: Timestamp? = null,
  val reminderTypeLastSent: String? = null,
  val reminderCount: Long = 0L,
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
) {
  val priorityEnum: TaskPriority get() = TaskPriority.fromRaw(priority)
  val statusEnum: TaskStatus get() = TaskStatus.fromRaw(status)

  fun isOverdue(nowMillis: Long = System.currentTimeMillis()): Boolean {
    val deadline = deadlineAt?.toDate()?.time ?: return false
    return !statusEnum.isTerminal &&
      statusEnum != TaskStatus.COMPLETION_SUBMITTED &&
      deadline < nowMillis
  }
}

@Keep
@IgnoreExtraProperties
data class TaskEvent(
  @DocumentId val id: String = "",
  val organizationId: String = "",
  val taskId: String = "",
  val taskCode: String = "",
  val assignmentId: String = "",
  val actorId: String = "",
  val actorName: String = "",
  val actorRole: String = UserRole.EMPLOYEE.name,
  val eventType: String = "",
  val message: String = "",
  val viewerUids: List<String> = emptyList(),
  @ServerTimestamp val createdAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class WhatsappMessageLog(
  @DocumentId val id: String = "",
  val organizationId: String = "",
  val taskId: String = "",
  val taskCode: String = "",
  val recipientUserId: String = "",
  val recipientName: String = "",
  val recipientPhoneE164: String = "",
  val direction: String = "OUTBOUND",
  val templateName: String = "",
  val messageBody: String = "",
  val deliveryStatus: String = "MOCK_QUEUED",
  val mode: String = "MOCK_MODE",
  val externalMessageId: String = "",
  val bsuid: String = "",
  val withinCustomerWindow: Boolean = false,
  val aiIntent: String = "",
  val transcription: String = "",
  val statusUpdatedAt: Timestamp? = null,
  val errorMessage: String = "",
  val createdBy: String = "",
  val viewerUids: List<String> = emptyList(),
  @ServerTimestamp val createdAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class WhatsappConfig(
  @DocumentId val id: String = "whatsappConfig",
  val organizationId: String = "",
  val connectionId: String = "default",
  val settingType: String = "WHATSAPP_CONFIG",
  val mode: String = "MOCK_MODE",
  val connectionStatus: String = "MOCK_MODE_DISCONNECTED",
  val businessPhoneNumber: String = "+919000000000",
  val backendServiceUrl: String = "",
  val webhookEndpoint: String = "",
  val webhookVerified: Boolean = false,
  val webhookStatus: String = "NOT_CONFIGURED",
  val lastWebhookVerifiedAt: Timestamp? = null,
  val lastWebhookReceivedAt: Timestamp? = null,
  val lastHealthCheckAt: Timestamp? = null,
  val healthCheckSummary: String = "",
  val lastTestMessageId: String = "",
  val lastTestDeliveryStatus: String = "",
  val lastTestRecipient: String = "",
  val lastTestError: String = "",
  val lastTestSentAt: Timestamp? = null,
  val templateTaskAssignedStatus: String = "PENDING_WEBHOOK_SETUP",
  val templateReminderStatus: String = "PENDING_WEBHOOK_SETUP",
  val templateOverdueTaskStatus: String = "PENDING_WEBHOOK_SETUP",
  val templateCompletionStatus: String = "PENDING_WEBHOOK_SETUP",
  val autoSendOnTaskAssign: Boolean = true,
  val updatedBy: String = "",
  @ServerTimestamp val updatedAt: Timestamp? = null,
)

data class WhatsappTestDispatchResult(
  val ok: Boolean = false,
  val mode: String = "MOCK",
  val deliveryStatus: String = "",
  val messageId: String = "",
  val recipientPhoneE164: String = "",
  val templateName: String = "hello_world",
  val errorMessage: String = "",
)

@Keep
@IgnoreExtraProperties
data class RoutingRule(
  @DocumentId val id: String = "",
  val organizationId: String = "",
  val ruleId: String = "",
  val name: String = "",
  val department: String = "",
  val requiredDesignation: String = "",
  val requiredSkills: List<String> = emptyList(),
  val preferredEmployeeIds: List<String> = emptyList(),
  val priority: Int = 50,
  val autoAssignEnabled: Boolean = false,
  val maxOpenTasksThreshold: Int = 5,
  val preferSameDepartment: Boolean = true,
  val preferAvailableOnly: Boolean = true,
  val active: Boolean = true,
  val createdBy: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class IntegrationSettingsDoc(
  @DocumentId val id: String = "global",
  val organizationId: String = "",
  val settingType: String = "INTEGRATION_HEALTH",
  val autoAssignMode: Boolean = false,
  val requireManagerVerificationForCompletion: Boolean = true,
  val firebaseStatus: String = "CONNECTED",
  val whatsappMode: String = "MOCK_MODE",
  val whatsappStatus: String = "NOT_CHECKED",
  val webhookStatus: String = "NOT_CONFIGURED",
  val asrStatus: String = "NOT_CHECKED",
  val geminiStatus: String = "NOT_CHECKED",
  val lastSuccessfulMessageAt: Timestamp? = null,
  val failedMessageCount: Long = 0L,
  val healthSummary: String = "",
  val updatedBy: String = "",
  @ServerTimestamp val updatedAt: Timestamp? = null,
)

data class VoiceTaskExtraction(
  val taskTitle: String = "",
  val taskDescription: String = "",
  val department: String = "",
  val requiredDesignation: String = "",
  val requiredSkills: List<String> = emptyList(),
  val employeeNameMentioned: String = "",
  val priority: TaskPriority = TaskPriority.MEDIUM,
  val deadlineIso: String? = null,
  val deadlineDisplay: String? = null,
  val location: String = "",
  val completionEvidenceRequired: Boolean = false,
  val missingInformation: List<String> = emptyList(),
  val clarificationRequired: Boolean = false,
  val clarificationQuestion: String = "",
)

data class RoutingCandidate(
  val employeeId: String = "",
  val userId: String = "",
  val employeeCode: String = "",
  val fullName: String = "",
  val department: String = "",
  val designation: String = "",
  val skills: List<String> = emptyList(),
  val whatsappNumber: String = "",
  val availabilityStatus: AvailabilityStatus = AvailabilityStatus.AVAILABLE,
  val currentOpenTaskCount: Int = 0,
  val score: Int = 0,
  val matchReasons: List<String> = emptyList(),
  val warnings: List<String> = emptyList(),
)

data class RoutingRecommendation(
  val candidates: List<RoutingCandidate> = emptyList(),
  val recommendedEmployeeIds: List<String> = emptyList(),
  val autoAssignEligible: Boolean = false,
  val autoAssignReason: String = "",
  val needsClarification: Boolean = false,
  val clarificationReason: String = "",
  val matchedRuleId: String? = null,
  val matchedRuleName: String? = null,
)

data class VoiceTaskDraftResult(
  val draftId: String = "",
  val languageCode: String = SpeechLanguageOption.EN_IN.code,
  val transcript: String = "",
  val asrMode: String = "TEXT_INPUT",
  val geminiMode: String = "LIVE",
  val extraction: VoiceTaskExtraction = VoiceTaskExtraction(),
  val routing: RoutingRecommendation = RoutingRecommendation(),
)

data class ServiceHealthNode(
  val configured: Boolean = false,
  val mode: String = "UNCONFIGURED",
  val status: String = "NOT_CONFIGURED",
  val details: String = "",
  val model: String = "",
)

data class IntegrationHealthReport(
  val backendStatus: String = "NOT_CHECKED",
  val providerMode: String = "MOCK",
  val connected: Boolean = false,
  val status: String = "UNKNOWN",
  val details: String = "",
  val businessPhoneDisplay: String = "",
  val phoneNumberIdConfigured: Boolean = false,
  val graphApiVersion: String = "",
  val firebaseStatus: String = "UNKNOWN",
  val whatsappConnectionStatus: String = "UNKNOWN",
  val webhookStatus: String = "NOT_CONFIGURED",
  val webhookVerified: Boolean = false,
  val lastWebhookReceivedAt: String? = null,
  val lastSuccessfulMessageAt: String? = null,
  val lastTestMessageId: String? = null,
  val lastTestDeliveryStatus: String? = null,
  val lastTestRecipient: String? = null,
  val lastTestError: String? = null,
  val failedMessageCount: Int = 0,
  val asrHealth: ServiceHealthNode? = null,
  val geminiHealth: ServiceHealthNode? = null,
)

object PhoneFormatUtils {
  private val e164Regex = Regex("^\\+[1-9][0-9]{6,14}$")

  /**
   * Normalizes Indian 10-digit numbers (e.g. 9876543210 or 09876543210) to +91XXXXXXXXXX,
   * or strips spaces/dashes from an explicit +<country> E.164 input.
   */
  fun normalizeToE164(raw: String): String {
    val cleaned = raw.trim().replace(" ", "").replace("-", "").replace("(", "").replace(")", "")
    if (cleaned.isEmpty()) return ""
    if (cleaned.startsWith("+")) return cleaned
    if (cleaned.startsWith("91") && cleaned.length == 12) return "+$cleaned"
    if (cleaned.startsWith("0") && cleaned.length == 11) return "+91${cleaned.drop(1)}"
    if (cleaned.length == 10 && cleaned.all { it.isDigit() }) return "+91$cleaned"
    return "+$cleaned"
  }

  fun isValidE164OrEmpty(phone: String): Boolean =
    phone.isEmpty() || e164Regex.matches(phone)
}

object DateFormatUtils {
  private val dateTimeFormatter = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault())
  private val dateOnlyFormatter = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())

  fun formatDateTime(timestamp: Timestamp?): String {
    val date = timestamp?.toDate() ?: return "Pending timestamp"
    return dateTimeFormatter.format(date)
  }

  fun formatDateOnly(timestamp: Timestamp?): String {
    val date = timestamp?.toDate() ?: return "—"
    return dateOnlyFormatter.format(date)
  }

  fun formatDateMillis(millis: Long): String = dateTimeFormatter.format(Date(millis))

  fun isToday(timestamp: Timestamp?): Boolean {
    val target = timestamp?.toDate() ?: return false
    val fmt = SimpleDateFormat("yyyyMMdd", Locale.US)
    return fmt.format(target) == fmt.format(Date())
  }

  fun isWithinNextDays(timestamp: Timestamp?, days: Int): Boolean {
    val time = timestamp?.toDate()?.time ?: return false
    val now = System.currentTimeMillis()
    val limit = now + days * 24L * 60L * 60L * 1000L
    return time in now..limit
  }
}

object TaskIdFormatter {
  fun formatTaskCode(year: Long, sequence: Long): String {
    return "FS-$year-${sequence.toString().padStart(5, '0')}"
  }
}
