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
  ZONE_ADMIN("Zone Admin"),
  DIVISION_ADMIN("Division Admin"),
  DEPARTMENT_HEAD("Department Head"),
  UNIT_IN_CHARGE("Unit In-Charge"),
  MANAGER("Manager"),
  EMPLOYEE("Employee");

  val isOrgAdmin: Boolean
    get() = this == PLATFORM_SUPER_ADMIN ||
      this == ORGANIZATION_OWNER ||
      this == ORGANIZATION_ADMIN

  val isBranchAdmin: Boolean
    get() = this == ZONE_ADMIN ||
      this == DIVISION_ADMIN ||
      this == UNIT_IN_CHARGE

  val isManagerOrAbove: Boolean
    get() = isOrgAdmin || isBranchAdmin || this == DEPARTMENT_HEAD || this == MANAGER

  fun toLegacyRole(): UserRole = when (this) {
    PLATFORM_SUPER_ADMIN, ORGANIZATION_OWNER, ORGANIZATION_ADMIN -> UserRole.ADMIN
    ZONE_ADMIN, DIVISION_ADMIN, DEPARTMENT_HEAD, UNIT_IN_CHARGE, MANAGER -> UserRole.MANAGER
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

enum class OrgType(val label: String) {
  CORPORATE("Corporate Enterprise"),
  RAILWAY_GOVERNMENT("Railway / Government"),
  MANUFACTURING("Manufacturing / Plant"),
  EDUCATION("Education Group"),
  SERVICES("Services & Field Ops"),
  CUSTOM("Custom Organisation");

  companion object {
    fun fromRaw(raw: String?): OrgType =
      entries.firstOrNull { it.name == raw?.trim()?.uppercase(Locale.US) } ?: CORPORATE
  }
}

enum class OrgUnitType(val label: String) {
  HEADQUARTERS("Headquarters"),
  ZONE("Zone"),
  REGION("Region"),
  DIVISION("Division"),
  BRANCH("Branch"),
  DEPARTMENT("Department"),
  STATION("Station"),
  PLANT("Plant"),
  CAMPUS("Campus"),
  WORKSHOP("Workshop"),
  DEPOT("Depot"),
  OPERATIONAL_UNIT("Operational Unit"),
  TEAM("Team"),
  SECTION("Section"),
  CUSTOM("Custom Unit");

  companion object {
    fun fromRaw(raw: String?): OrgUnitType =
      entries.firstOrNull { it.name == raw?.trim()?.uppercase(Locale.US) } ?: OPERATIONAL_UNIT
  }
}

@Keep
@IgnoreExtraProperties
data class HierarchyLevelConfig(
  val levelId: String = "",
  val unitType: String = OrgUnitType.OPERATIONAL_UNIT.name,
  val label: String = "",
  val order: Int = 0,
  val active: Boolean = true,
) {
  val unitTypeEnum: OrgUnitType get() = OrgUnitType.fromRaw(unitType)
}

@Keep
@IgnoreExtraProperties
data class OnboardingProgress(
  val currentStep: Int = 1,
  val completedSteps: List<Int> = emptyList(),
  val skippedSteps: List<Int> = emptyList(),
  val isCompleted: Boolean = false,
  val updatedAtIso: String = "",
)

@Keep
@IgnoreExtraProperties
data class OrgUnit(
  @DocumentId val id: String = "",
  val unitId: String = "",
  val organizationId: String = "",
  val parentUnitId: String = "",
  val parentUnitName: String = "",
  val unitType: String = OrgUnitType.OPERATIONAL_UNIT.name,
  val unitName: String = "",
  val unitCode: String = "",
  val unitPath: String = "",
  val unitHierarchyIds: List<String> = emptyList(),
  val hierarchyDepth: Int = 0,
  val hierarchyOrder: Int = 0,
  val headUserId: String = "",
  val active: Boolean = true,
  val createdBy: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
) {
  val unitTypeEnum: OrgUnitType get() = OrgUnitType.fromRaw(unitType)
}

data class HierarchyTemplateSummary(
  val templateId: String = "",
  val name: String = "",
  val orgType: String = OrgType.CORPORATE.name,
  val description: String = "",
  val levels: List<HierarchyLevelConfig> = emptyList(),
  val departments: List<String> = emptyList(),
  val unitCount: Int = 0,
)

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
  MEDIUM("Normal", 2),
  HIGH("High", 3),
  CRITICAL("Critical", 4);

  companion object {
    fun fromRaw(raw: String?): TaskPriority =
      entries.firstOrNull { it.name == raw?.uppercase(Locale.US) } ?: MEDIUM
  }
}

data class TaskCreationOutcome(
  val taskCode: String,
  val taskTitle: String,
  val assigneeSummary: String,
  val whatsappSent: Boolean,
  val whatsappStatusLabel: String,
  val whatsappDetails: String,
)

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
  val orgType: String = OrgType.CORPORATE.name,
  val logoUrl: String = "",
  val hierarchyTemplate: String = "",
  val hierarchyLevels: List<HierarchyLevelConfig> = emptyList(),
  val onboardingProgress: OnboardingProgress = OnboardingProgress(),
  val planTier: String = "FREE",
  val status: String = "ACTIVE",
  val maxEmployees: Int = 250,
  val whatsappEnabled: Boolean = true,
  val voiceAiEnabled: Boolean = true,
  val ownerUserId: String = "",
  val bootstrapped: Boolean = false,
  val defaultDepartments: List<String> = emptyList(),
  val createdBy: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
) {
  val orgTypeEnum: OrgType get() = OrgType.fromRaw(orgType)
}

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
  val departmentIds: List<String> = emptyList(),
  val primaryUnitId: String = "",
  val primaryUnitName: String = "",
  val unitPath: String = "",
  val authorizedUnitIds: List<String> = emptyList(),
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

  fun resolvedAuthorizedUnitIds(): List<String> =
    (listOf(primaryUnitId) + authorizedUnitIds).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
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
  val primaryUnitId: String = "",
  val primaryUnitName: String = "",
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
  val departmentCode: String = "",
  val unitId: String = "",
  val unitName: String = "",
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
  val departmentIds: List<String> = emptyList(),
  val primaryUnitId: String = "",
  val primaryUnitName: String = "",
  val unitPath: String = "",
  val unitIds: List<String> = emptyList(),
  val unitHierarchyIds: List<String> = emptyList(),
  val operationalLocation: String = "",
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
  val unitId: String = "",
  val unitName: String = "",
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
  val unitId: String = "",
  val unitName: String = "",
  val unitPath: String = "",
  val unitHierarchyIds: List<String> = emptyList(),
  val departmentId: String = "",
  val completionEvidenceRequired: Boolean = false,
  val createdViaVoice: Boolean = false,
  val voiceDraftId: String = "",
  val transcript: String = "",
  val createdBy: String = "",
  val createdByName: String = "",
  val reportingManagerId: String = "",
  val assignedEmployeeIds: List<String> = emptyList(),
  val assignedEmployeeNames: List<String> = emptyList(),
  val teamId: String = "",
  val teamName: String = "",
  val department: String = "",
  val priority: String = TaskPriority.MEDIUM.name,
  val status: String = TaskStatus.ASSIGNED.name,
  val scheduledStartAt: Timestamp? = null,
  val deadlineAt: Timestamp? = null,
  val estimatedDurationMinutes: Int = 0,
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

  fun isDueToday(): Boolean {
    if (statusEnum.isTerminal || statusEnum == TaskStatus.COMPLETION_SUBMITTED) return false
    return DateFormatUtils.isToday(deadlineAt) && !isOverdue()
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
  val unitId: String = "",
  val unitName: String = "",
  val unitHierarchyIds: List<String> = emptyList(),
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
  val scheduledStartAt: Timestamp? = null,
  val deadlineAt: Timestamp? = null,
  val estimatedDurationMinutes: Int = 0,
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

  fun isDueToday(): Boolean {
    if (statusEnum.isTerminal || statusEnum == TaskStatus.COMPLETION_SUBMITTED) return false
    return DateFormatUtils.isToday(deadlineAt) && !isOverdue()
  }
}

data class BulkEmployeeImportRow(
  val name: String,
  val designation: String,
  val department: String,
  val whatsappNumber: String,
  val unit: String = "",
  val division: String = "",
  val employeeCode: String = "",
  val reportingManager: String = "",
  val email: String = "",
  val requestedRole: String = "",
)

data class BulkEmployeeRowResult(
  val rowIndex: Int,
  val name: String,
  val status: String,
  val assignedRole: String = TenantRole.EMPLOYEE.name,
  val warnings: List<String> = emptyList(),
  val error: String = "",
)

data class BulkEmployeeImportResult(
  val totalRows: Int = 0,
  val importedCount: Int = 0,
  val errorCount: Int = 0,
  val createdDepartments: List<String> = emptyList(),
  val createdUnits: List<String> = emptyList(),
  val results: List<BulkEmployeeRowResult> = emptyList(),
)

data class DepartmentMetricBreakdown(
  val department: String,
  val total: Int = 0,
  val completed: Int = 0,
  val overdue: Int = 0,
)

data class UnitMetricBreakdown(
  val unitId: String,
  val unitName: String,
  val total: Int = 0,
  val completed: Int = 0,
  val overdue: Int = 0,
)

data class EmployeeMetricBreakdown(
  val employeeId: String,
  val name: String,
  val total: Int = 0,
  val completed: Int = 0,
  val overdue: Int = 0,
)

data class OperationalReportSummary(
  val organizationId: String = "",
  val employeeCount: Int = 0,
  val totalTasks: Int = 0,
  val assignedCount: Int = 0,
  val acceptedCount: Int = 0,
  val inProgressCount: Int = 0,
  val blockedCount: Int = 0,
  val completedCount: Int = 0,
  val overdueCount: Int = 0,
  val pendingApprovalCount: Int = 0,
  val averageCompletionMinutes: Int = 0,
  val whatsappDeliveryFailures: Int = 0,
  val byDepartment: List<DepartmentMetricBreakdown> = emptyList(),
  val byUnit: List<UnitMetricBreakdown> = emptyList(),
  val byEmployee: List<EmployeeMetricBreakdown> = emptyList(),
)

data class PlatformOrganizationSummary(
  val organizationId: String = "",
  val name: String = "",
  val orgType: String = OrgType.CORPORATE.name,
  val logoUrl: String = "",
  val hierarchyTemplate: String = "",
  val planTier: String = "FREE",
  val status: String = "ACTIVE",
  val employeeCount: Int = 0,
  val maxEmployees: Int = 250,
  val subscriptionStatus: String = "ACTIVE",
  val whatsappEnabled: Boolean = true,
  val voiceAiEnabled: Boolean = true,
  val whatsappConnectionStatus: String = "NOT_CONFIGURED",
  val onboardingCompleted: Boolean = false,
  val onboardingStep: Int = 1,
)

object HierarchyAccessHelper {
  fun hasInheritedUnitAccess(
    role: TenantRole,
    authorizedUnitIds: List<String>,
    targetUnitId: String?,
    targetUnitHierarchyIds: List<String> = emptyList(),
    targetUnitPath: String = "",
  ): Boolean {
    if (role.isOrgAdmin) return true
    if (authorizedUnitIds.isEmpty()) return false
    val targetIds = buildSet {
      targetUnitHierarchyIds.forEach { id -> if (id.isNotBlank()) add(id.trim()) }
      if (!targetUnitId.isNullOrBlank()) add(targetUnitId.trim())
      if (targetUnitPath.isNotBlank()) {
        targetUnitPath.split("/").forEach { seg -> if (seg.isNotBlank()) add(seg.trim()) }
      }
    }
    if (targetIds.isEmpty()) return false
    return authorizedUnitIds.any { it.trim() in targetIds }
  }

  fun computeAncestry(
    unitId: String,
    parentUnitId: String,
    unitMap: Map<String, OrgUnit>,
  ): Triple<String, List<String>, Int> {
    if (parentUnitId.isBlank()) return Triple(unitId, listOf(unitId), 0)
    val parent = unitMap[parentUnitId]
    if (parent == null) return Triple("$parentUnitId/$unitId", listOf(parentUnitId, unitId), 1)
    val baseIds = parent.unitHierarchyIds.ifEmpty {
      parent.unitPath.split("/").filter { it.isNotBlank() }
    }
    val nextIds = (baseIds + unitId).distinct().take(20)
    val path = "${parent.unitPath.ifBlank { parentUnitId }}/$unitId".take(500)
    return Triple(path, nextIds, (nextIds.size - 1).coerceAtLeast(0))
  }
}

object TaskSorting {
  fun sortTasksOverdueFirst(
    tasks: List<TaskItem>,
    nowMillis: Long = System.currentTimeMillis(),
  ): List<TaskItem> = tasks.sortedWith(
    compareByDescending<TaskItem> { it.isOverdue(nowMillis) }
      .thenBy { it.statusEnum.isTerminal }
      .thenByDescending { it.priorityEnum.sortOrder }
      .thenBy { it.deadlineAt?.toDate()?.time ?: Long.MAX_VALUE }
  )

  fun sortAssignmentsOverdueFirst(
    assignments: List<TaskAssignment>,
    nowMillis: Long = System.currentTimeMillis(),
  ): List<TaskAssignment> = assignments.sortedWith(
    compareByDescending<TaskAssignment> { it.isOverdue(nowMillis) }
      .thenBy { it.statusEnum.isTerminal }
      .thenByDescending { it.priorityEnum.sortOrder }
      .thenBy { it.deadlineAt?.toDate()?.time ?: Long.MAX_VALUE }
  )
}

data class TaskAcceptanceSummary(
  val totalAssignees: Int,
  val acceptedCount: Int,
  val awaitingAcceptanceCount: Int,
  val declinedCount: Int,
  val inProgressCount: Int,
  val blockedCount: Int,
  val submittedCount: Int,
  val completedCount: Int,
  val effectiveStatus: TaskStatus,
  val acceptanceSummaryLabel: String?,
  val hasAssignmentRecords: Boolean,
  val hasAnyExplicitAccepted: Boolean,
  val isAwaitingAcceptance: Boolean,
)

object TaskAcceptanceCalculator {
  private val acceptedOrProgressedStatuses = setOf(
    TaskStatus.ACCEPTED,
    TaskStatus.IN_PROGRESS,
    TaskStatus.COMPLETION_SUBMITTED,
    TaskStatus.COMPLETED,
    TaskStatus.APPROVED,
  )

  fun assignmentsForTask(
    task: TaskItem,
    allAssignments: List<TaskAssignment>,
  ): List<TaskAssignment> {
    if (allAssignments.isEmpty()) return emptyList()
    return allAssignments.filter { assignment ->
      (task.id.isNotBlank() && assignment.taskId == task.id) ||
        (task.taskCode.isNotBlank() && assignment.taskCode == task.taskCode)
    }
  }

  fun summarize(
    task: TaskItem,
    taskAssignments: List<TaskAssignment>,
  ): TaskAcceptanceSummary {
    val distinctAssignments = taskAssignments
      .distinctBy { it.id.ifBlank { "${it.taskCode}_${it.employeeId}" } }

    if (distinctAssignments.isEmpty()) {
      val fallbackTotal = task.assignedEmployeeIds.size
      val status = task.statusEnum
      val accepted = if (status in acceptedOrProgressedStatuses) fallbackTotal else 0
      val awaiting = if (status == TaskStatus.ASSIGNED) fallbackTotal else 0
      val label = if (fallbackTotal > 1 && accepted > 0 && !status.isTerminal) {
        "$accepted/$fallbackTotal Accepted"
      } else {
        null
      }
      return TaskAcceptanceSummary(
        totalAssignees = fallbackTotal,
        acceptedCount = accepted,
        awaitingAcceptanceCount = awaiting,
        declinedCount = if (status == TaskStatus.DECLINED) fallbackTotal else 0,
        inProgressCount = if (status == TaskStatus.IN_PROGRESS) fallbackTotal else 0,
        blockedCount = if (status == TaskStatus.BLOCKED) fallbackTotal else 0,
        submittedCount = if (status == TaskStatus.COMPLETION_SUBMITTED) fallbackTotal else 0,
        completedCount = if (status == TaskStatus.COMPLETED || status == TaskStatus.APPROVED) fallbackTotal else 0,
        effectiveStatus = status,
        acceptanceSummaryLabel = label,
        hasAssignmentRecords = false,
        hasAnyExplicitAccepted = status == TaskStatus.ACCEPTED,
        isAwaitingAcceptance = status == TaskStatus.ASSIGNED,
      )
    }

    val totalAssignees = maxOf(task.assignedEmployeeIds.size, distinctAssignments.size)
    val acceptedCount = distinctAssignments.count { it.statusEnum in acceptedOrProgressedStatuses }
    val explicitAcceptedCount = distinctAssignments.count { it.statusEnum == TaskStatus.ACCEPTED }
    val missingRows = (totalAssignees - distinctAssignments.size).coerceAtLeast(0)
    val awaitingAcceptanceCount = distinctAssignments.count { it.statusEnum == TaskStatus.ASSIGNED } + missingRows
    val declinedCount = distinctAssignments.count { it.statusEnum == TaskStatus.DECLINED }
    val inProgressCount = distinctAssignments.count { it.statusEnum == TaskStatus.IN_PROGRESS }
    val blockedCount = distinctAssignments.count { it.statusEnum == TaskStatus.BLOCKED }
    val submittedCount = distinctAssignments.count { it.statusEnum == TaskStatus.COMPLETION_SUBMITTED }
    val completedCount = distinctAssignments.count {
      it.statusEnum == TaskStatus.COMPLETED || it.statusEnum == TaskStatus.APPROVED
    }
    val approvedCount = distinctAssignments.count { it.statusEnum == TaskStatus.APPROVED }

    val effectiveStatus = if (totalAssignees <= 1 && distinctAssignments.size == 1) {
      distinctAssignments.first().statusEnum
    } else {
      when {
        task.statusEnum == TaskStatus.CANCELLED ||
          distinctAssignments.all { it.statusEnum == TaskStatus.CANCELLED } -> TaskStatus.CANCELLED
        distinctAssignments.size >= totalAssignees && approvedCount == distinctAssignments.size -> TaskStatus.APPROVED
        distinctAssignments.size >= totalAssignees && completedCount == distinctAssignments.size -> TaskStatus.COMPLETED
        distinctAssignments.size >= totalAssignees &&
          submittedCount > 0 &&
          distinctAssignments.all { it.statusEnum == TaskStatus.COMPLETION_SUBMITTED || it.statusEnum.isTerminal } ->
          TaskStatus.COMPLETION_SUBMITTED
        blockedCount > 0 && inProgressCount == 0 && submittedCount == 0 -> TaskStatus.BLOCKED
        inProgressCount > 0 -> TaskStatus.IN_PROGRESS
        totalAssignees > 0 && acceptedCount >= totalAssignees -> TaskStatus.ACCEPTED
        totalAssignees > 0 && declinedCount >= totalAssignees -> TaskStatus.DECLINED
        else -> task.statusEnum
      }
    }

    val acceptanceSummaryLabel =
      if (totalAssignees > 1 && acceptedCount > 0 && !effectiveStatus.isTerminal) {
        "$acceptedCount/$totalAssignees Accepted"
      } else {
        null
      }

    return TaskAcceptanceSummary(
      totalAssignees = totalAssignees,
      acceptedCount = acceptedCount,
      awaitingAcceptanceCount = awaitingAcceptanceCount,
      declinedCount = declinedCount,
      inProgressCount = inProgressCount,
      blockedCount = blockedCount,
      submittedCount = submittedCount,
      completedCount = completedCount,
      effectiveStatus = effectiveStatus,
      acceptanceSummaryLabel = acceptanceSummaryLabel,
      hasAssignmentRecords = true,
      hasAnyExplicitAccepted = explicitAcceptedCount > 0 || effectiveStatus == TaskStatus.ACCEPTED,
      isAwaitingAcceptance = awaitingAcceptanceCount > 0 && !effectiveStatus.isTerminal,
    )
  }

  fun matchesFilterKey(
    filterKey: String,
    task: TaskItem,
    summary: TaskAcceptanceSummary,
  ): Boolean = when (filterKey) {
    "ALL" -> true
    "ASSIGNED" ->
      if (summary.hasAssignmentRecords) {
        summary.isAwaitingAcceptance
      } else {
        task.statusEnum == TaskStatus.ASSIGNED
      }
    "ACCEPTED" ->
      if (summary.hasAssignmentRecords) {
        summary.effectiveStatus == TaskStatus.ACCEPTED ||
          (summary.hasAnyExplicitAccepted && !summary.effectiveStatus.isTerminal)
      } else {
        task.statusEnum == TaskStatus.ACCEPTED
      }
    "IN_PROGRESS" ->
      summary.effectiveStatus == TaskStatus.IN_PROGRESS || summary.inProgressCount > 0
    "BLOCKED" ->
      summary.effectiveStatus == TaskStatus.BLOCKED || summary.blockedCount > 0
    "DECLINED" ->
      summary.effectiveStatus == TaskStatus.DECLINED || summary.declinedCount > 0
    "COMPLETION_SUBMITTED" ->
      summary.effectiveStatus == TaskStatus.COMPLETION_SUBMITTED || summary.submittedCount > 0
    "APPROVED" ->
      summary.effectiveStatus == TaskStatus.APPROVED || summary.effectiveStatus == TaskStatus.COMPLETED
    "OVERDUE" ->
      task.isOverdue() &&
        !summary.effectiveStatus.isTerminal &&
        summary.effectiveStatus != TaskStatus.COMPLETION_SUBMITTED
    else -> true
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
