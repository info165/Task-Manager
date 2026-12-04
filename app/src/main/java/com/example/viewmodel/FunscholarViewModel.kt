package com.example.viewmodel

import android.content.ContentResolver
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.FunscholarRepository
import com.example.data.UnauthorizedAccountException
import com.example.model.AvailabilityStatus
import com.example.model.DateFormatUtils
import com.example.model.IntegrationHealthReport
import com.example.model.IntegrationSettingsDoc
import com.example.model.RoutingRecommendation
import com.example.model.RoutingRule
import com.example.model.SpeechLanguageOption
import com.example.model.TaskAssignment
import com.example.model.TaskEvent
import com.example.model.TaskItem
import com.example.model.TaskPriority
import com.example.model.TaskStatus
import com.example.model.Team
import com.example.model.UiState
import com.example.model.UserProfile
import com.example.model.UserRole
import com.example.model.VoiceTaskDraftResult
import com.example.model.VoiceTaskExtraction
import com.example.model.WhatsappConfig
import com.example.model.WhatsappMessageLog
import com.example.model.WhatsappTestDispatchResult
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AdminDashboardMetrics(
  val totalEmployees: Int = 0,
  val totalTeams: Int = 0,
  val totalTasks: Int = 0,
  val tasksCompleted: Int = 0,
  val tasksPending: Int = 0,
  val overdueTasks: Int = 0,
  val awaitingApproval: Int = 0,
)

data class EmployeeDashboardMetrics(
  val myTasksCount: Int = 0,
  val todaysTasksCount: Int = 0,
  val upcomingDeadlinesCount: Int = 0,
  val pendingTasksCount: Int = 0,
  val completedTasksCount: Int = 0,
  val overdueTasksCount: Int = 0,
)

data class EmployeePerformanceRow(
  val userId: String,
  val name: String,
  val department: String,
  val totalAssigned: Int,
  val completed: Int,
  val pending: Int,
  val overdue: Int,
  val completionPercent: Int,
)

data class TeamPerformanceRow(
  val teamId: String,
  val teamName: String,
  val department: String,
  val leaderName: String,
  val memberCount: Int,
  val totalAssigned: Int,
  val completed: Int,
  val overdue: Int,
  val completionPercent: Int,
)

enum class ReportDateRange(val label: String, val days: Int?) {
  TODAY("Today", 1),
  LAST_7_DAYS("7 Days", 7),
  LAST_30_DAYS("30 Days", 30),
  ALL("All Time", null),
}

@OptIn(ExperimentalCoroutinesApi::class)
class FunscholarViewModel(
  private val repository: FunscholarRepository,
  private val currentUserId: String,
) : ViewModel() {

  private val _isBusy = MutableStateFlow(false)
  val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

  private val _actionMessage = MutableSharedFlow<String>(extraBufferCapacity = 8)
  val actionMessage: SharedFlow<String> = _actionMessage.asSharedFlow()

  private val _previewRoleOverride = MutableStateFlow<UserRole?>(null)
  val previewRoleOverride: StateFlow<UserRole?> = _previewRoleOverride.asStateFlow()

  private val _profileEnsureError = MutableStateFlow<String?>(null)
  private val _unauthorizedError = MutableStateFlow<String?>(null)
  val unauthorizedError: StateFlow<String?> = _unauthorizedError.asStateFlow()

  private val _voiceDraft = MutableStateFlow<VoiceTaskDraftResult?>(null)
  val voiceDraft: StateFlow<VoiceTaskDraftResult?> = _voiceDraft.asStateFlow()

  private val _voiceProcessingError = MutableStateFlow<String?>(null)
  val voiceProcessingError: StateFlow<String?> = _voiceProcessingError.asStateFlow()

  private val _integrationHealth = MutableStateFlow<IntegrationHealthReport?>(null)
  val integrationHealth: StateFlow<IntegrationHealthReport?> = _integrationHealth.asStateFlow()

  private val _lastTestDispatch = MutableStateFlow<WhatsappTestDispatchResult?>(null)
  val lastTestDispatch: StateFlow<WhatsappTestDispatchResult?> = _lastTestDispatch.asStateFlow()

  private val _whatsappIntegrationError = MutableStateFlow<String?>(null)
  val whatsappIntegrationError: StateFlow<String?> = _whatsappIntegrationError.asStateFlow()

  init {
    ensureProfileLoaded()
  }

  fun retryProfileInitialization() {
    _profileEnsureError.value = null
    _unauthorizedError.value = null
    ensureProfileLoaded()
  }

  private fun ensureProfileLoaded() {
    viewModelScope.launch {
      val firebaseUser = Firebase.auth.currentUser
      if (firebaseUser != null && firebaseUser.uid == currentUserId) {
        val result = repository.ensureCurrentUserProfile(firebaseUser)
        if (result.isFailure) {
          val err = result.exceptionOrNull()
          if (err is UnauthorizedAccountException) {
            _unauthorizedError.value = err.message ?: "Account not authorised."
          } else {
            _profileEnsureError.value = err?.localizedMessage ?: "Failed to load your Task Manager profile."
          }
        } else {
          _profileEnsureError.value = null
          _unauthorizedError.value = null
        }
      }
    }
  }

  val currentUserState: StateFlow<UiState<UserProfile?>> = combine(
    repository.observeCurrentUser(currentUserId).toUiState("profile"),
    _profileEnsureError,
    _unauthorizedError,
  ) { state, ensureErr, unauthErr ->
    when {
      unauthErr != null -> UiState.Error(unauthErr)
      ensureErr != null && state is UiState.Success && state.data == null -> UiState.Error(ensureErr)
      else -> state
    }
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
    initialValue = UiState.Loading,
  )

  val effectiveRole: StateFlow<UserRole> = combine(
    currentUserState,
    _previewRoleOverride,
  ) { profileState, override ->
    val actualRole = (profileState as? UiState.Success)?.data?.roleEnum ?: UserRole.EMPLOYEE
    if (actualRole == UserRole.ADMIN && override != null) override else actualRole
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
    initialValue = UserRole.EMPLOYEE,
  )

  val usersState: StateFlow<UiState<List<UserProfile>>> = currentUserState
    .flatMapLatest { profileState ->
      when (profileState) {
        is UiState.Loading -> flowOf(UiState.Loading)
        is UiState.Error -> flowOf(UiState.Error(profileState.message))
        is UiState.Success -> {
          val role = profileState.data?.roleEnum ?: UserRole.EMPLOYEE
          repository.observeUsers(currentUserId, role).toUiState("employees")
        }
      }
    }
    .stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
      initialValue = UiState.Loading,
    )

  val teamsState: StateFlow<UiState<List<Team>>> = repository.observeTeams(currentUserId)
    .toUiState("teams")
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Loading)

  val tasksState: StateFlow<UiState<List<TaskItem>>> = repository.observeTasks(currentUserId)
    .toUiState("tasks")
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Loading)

  val assignmentsState: StateFlow<UiState<List<TaskAssignment>>> = repository.observeAssignments(currentUserId)
    .toUiState("assignments")
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Loading)

  val taskEventsState: StateFlow<UiState<List<TaskEvent>>> = repository.observeAllTaskEvents(currentUserId)
    .toUiState("task events")
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Loading)

  val whatsappMessagesState: StateFlow<UiState<List<WhatsappMessageLog>>> = repository.observeWhatsappMessages(currentUserId)
    .toUiState("WhatsApp logs")
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Loading)

  val whatsappConfigState: StateFlow<UiState<WhatsappConfig>> = repository.observeWhatsappConfig()
    .toUiState("WhatsApp settings")
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Loading)

  val departmentsState: StateFlow<UiState<List<String>>> = repository.observeDepartments()
    .toUiState("departments")
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Loading)

  val routingRulesState: StateFlow<UiState<List<RoutingRule>>> = currentUserState
    .flatMapLatest { profileState ->
      when (profileState) {
        is UiState.Loading -> flowOf(UiState.Loading)
        is UiState.Error -> flowOf(UiState.Error(profileState.message))
        is UiState.Success -> {
          val role = profileState.data?.roleEnum ?: UserRole.EMPLOYEE
          repository.observeRoutingRules(currentUserId, role).toUiState("routing rules")
        }
      }
    }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Loading)

  val integrationSettingsState: StateFlow<UiState<IntegrationSettingsDoc>> = currentUserState
    .flatMapLatest { profileState ->
      when (profileState) {
        is UiState.Loading -> flowOf(UiState.Loading)
        is UiState.Error -> flowOf(UiState.Error(profileState.message))
        is UiState.Success -> {
          val role = profileState.data?.roleEnum ?: UserRole.EMPLOYEE
          repository.observeIntegrationSettings(currentUserId, role).toUiState("integration settings")
        }
      }
    }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Loading)

  fun setAdminPreviewRole(role: UserRole?) {
    _previewRoleOverride.value = role
  }

  fun computeAdminMetrics(
    users: List<UserProfile>,
    teams: List<Team>,
    tasks: List<TaskItem>,
    assignments: List<TaskAssignment>,
  ): AdminDashboardMetrics {
    val activeEmployees = users.count { it.active }
    val activeTeams = teams.count { it.active }
    val completed = tasks.count {
      it.statusEnum == TaskStatus.APPROVED || it.statusEnum == TaskStatus.COMPLETED
    }
    val overdue = tasks.count { it.isOverdue() }
    val awaiting = assignments.count { it.statusEnum == TaskStatus.COMPLETION_SUBMITTED }
    val pending = tasks.count { it.statusEnum.isPendingWork }
    return AdminDashboardMetrics(
      totalEmployees = activeEmployees,
      totalTeams = activeTeams,
      totalTasks = tasks.size,
      tasksCompleted = completed,
      tasksPending = pending,
      overdueTasks = overdue,
      awaitingApproval = awaiting,
    )
  }

  fun computeEmployeeMetrics(assignments: List<TaskAssignment>): EmployeeDashboardMetrics {
    val mine = assignments.filter { it.employeeId == currentUserId }
    return EmployeeDashboardMetrics(
      myTasksCount = mine.size,
      todaysTasksCount = mine.count { DateFormatUtils.isToday(it.deadlineAt) && !it.statusEnum.isTerminal },
      upcomingDeadlinesCount = mine.count { DateFormatUtils.isWithinNextDays(it.deadlineAt, 3) && !it.statusEnum.isTerminal },
      pendingTasksCount = mine.count { it.statusEnum.isPendingWork || it.statusEnum == TaskStatus.COMPLETION_SUBMITTED },
      completedTasksCount = mine.count {
        it.statusEnum == TaskStatus.APPROVED || it.statusEnum == TaskStatus.COMPLETED
      },
      overdueTasksCount = mine.count { it.isOverdue() },
    )
  }

  fun computeEmployeePerformance(
    users: List<UserProfile>,
    assignments: List<TaskAssignment>,
    dateRange: ReportDateRange,
  ): List<EmployeePerformanceRow> {
    val filtered = filterAssignmentsByRange(assignments, dateRange)
    return users.map { user ->
      val uid = user.userId.ifBlank { user.id }
      val userAssigns = filtered.filter { it.employeeId == uid }
      val total = userAssigns.size
      val completed = userAssigns.count {
        it.statusEnum == TaskStatus.APPROVED || it.statusEnum == TaskStatus.COMPLETED
      }
      val pending = userAssigns.count { it.statusEnum.isPendingWork || it.statusEnum == TaskStatus.COMPLETION_SUBMITTED }
      val overdue = userAssigns.count { it.isOverdue() }
      val pct = if (total == 0) 0 else ((completed * 100f) / total).toInt()
      EmployeePerformanceRow(
        userId = uid,
        name = user.name,
        department = user.department,
        totalAssigned = total,
        completed = completed,
        pending = pending,
        overdue = overdue,
        completionPercent = pct,
      )
    }.sortedByDescending { it.totalAssigned }
  }

  fun computeTeamPerformance(
    teams: List<Team>,
    assignments: List<TaskAssignment>,
    dateRange: ReportDateRange,
  ): List<TeamPerformanceRow> {
    val filtered = filterAssignmentsByRange(assignments, dateRange)
    return teams.map { team ->
      val memberSet = (team.memberIds + team.leaderId).toSet()
      val teamAssigns = filtered.filter { it.employeeId in memberSet }
      val total = teamAssigns.size
      val completed = teamAssigns.count {
        it.statusEnum == TaskStatus.APPROVED || it.statusEnum == TaskStatus.COMPLETED
      }
      val overdue = teamAssigns.count { it.isOverdue() }
      val pct = if (total == 0) 0 else ((completed * 100f) / total).toInt()
      TeamPerformanceRow(
        teamId = team.id,
        teamName = team.name,
        department = team.department,
        leaderName = team.leaderName,
        memberCount = team.memberIds.size,
        totalAssigned = total,
        completed = completed,
        overdue = overdue,
        completionPercent = pct,
      )
    }.sortedByDescending { it.totalAssigned }
  }

  fun filterAssignmentsByRange(
    assignments: List<TaskAssignment>,
    range: ReportDateRange,
  ): List<TaskAssignment> {
    val days = range.days ?: return assignments
    val cutoff = System.currentTimeMillis() - days * 24L * 60L * 60L * 1000L
    return assignments.filter { a ->
      val time = a.createdAt?.toDate()?.time ?: a.deadlineAt?.toDate()?.time ?: System.currentTimeMillis()
      time >= cutoff
    }
  }

  // --- ACTIONS ---

  fun saveEmployee(
    existingId: String?,
    name: String,
    email: String,
    mobileRaw: String,
    whatsappRaw: String,
    department: String,
    role: UserRole,
    reportingManagerId: String,
    reportingManagerName: String,
    active: Boolean,
    teamIds: List<String>,
    onSuccess: () -> Unit = {},
    employeeCode: String = "",
    designation: String = "",
    skills: List<String> = emptyList(),
    availabilityStatus: AvailabilityStatus = AvailabilityStatus.AVAILABLE,
    preferredLanguage: SpeechLanguageOption = SpeechLanguageOption.EN_IN,
    whatsappNotificationConsent: Boolean = true,
  ) = runMutation(if (existingId == null) "Employee added" else "Employee updated", onSuccess) {
    repository.saveEmployee(
      existingId = existingId,
      name = name,
      email = email,
      mobileRaw = mobileRaw,
      whatsappRaw = whatsappRaw,
      department = department,
      role = role,
      reportingManagerId = reportingManagerId,
      reportingManagerName = reportingManagerName,
      active = active,
      teamIds = teamIds,
      employeeCode = employeeCode,
      designation = designation,
      skills = skills,
      availabilityStatus = availabilityStatus,
      preferredLanguage = preferredLanguage,
      whatsappNotificationConsent = whatsappNotificationConsent,
    )
  }

  fun toggleEmployeeActive(userId: String, active: Boolean) =
    runMutation(if (active) "Employee activated" else "Employee deactivated") {
      repository.toggleEmployeeActive(userId, active)
    }

  fun updateOwnContactAndNotifications(
    name: String,
    mobileRaw: String,
    whatsappRaw: String,
    notificationsEnabled: Boolean,
    fcmToken: String? = null,
    onSuccess: () -> Unit = {},
  ) = runMutation("Profile settings saved", onSuccess) {
    repository.updateOwnContactAndNotifications(name, mobileRaw, whatsappRaw, notificationsEnabled, fcmToken)
  }

  fun saveTeam(
    existingId: String?,
    name: String,
    department: String,
    leader: UserProfile,
    members: List<UserProfile>,
    onSuccess: () -> Unit = {},
  ) = runMutation(if (existingId == null) "Team created" else "Team updated", onSuccess) {
    repository.saveTeam(existingId, name, department, leader, members)
  }

  fun createTask(
    title: String,
    description: String,
    additionalInstructions: String,
    department: String,
    priority: TaskPriority,
    deadlineAtMillis: Long,
    assignees: List<UserProfile>,
    team: Team?,
    attachmentLinks: List<String>,
    onSuccess: (String) -> Unit = {},
  ) {
    val actor = (currentUserState.value as? UiState.Success)?.data ?: return
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.createTaskWithAssignments(
        actorProfile = actor,
        title = title,
        description = description,
        additionalInstructions = additionalInstructions,
        department = department,
        priority = priority,
        deadlineAtMillis = deadlineAtMillis,
        assignees = assignees,
        team = team,
        attachmentLinks = attachmentLinks,
      )
      _isBusy.value = false
      res.onSuccess { taskCode ->
        val waMode = (whatsappConfigState.value as? UiState.Success)?.data?.mode
        val msg = if (waMode == "LIVE") {
          "Task $taskCode created & dispatched via WhatsApp Cloud API"
        } else {
          "Task $taskCode created & logged (WhatsApp MOCK MODE)"
        }
        _actionMessage.emit(msg)
        onSuccess(taskCode)
      }.onFailure { err ->
        _actionMessage.emit(err.localizedMessage ?: "Failed to create task")
      }
    }
  }

  fun updateAssignmentProgress(
    assignment: TaskAssignment,
    newStatus: TaskStatus,
    remarks: String,
    evidenceLinks: List<String>,
    totalAssigneesCount: Int,
  ) {
    val actor = (currentUserState.value as? UiState.Success)?.data ?: return
    runMutation("Assignment marked ${newStatus.label}") {
      repository.updateAssignmentByEmployee(
        actorProfile = actor,
        assignment = assignment,
        newStatus = newStatus,
        remarks = remarks,
        evidenceLinks = evidenceLinks,
        totalAssigneesCount = totalAssigneesCount,
      )
    }
  }

  fun reviewAssignment(
    task: TaskItem,
    assignment: TaskAssignment,
    allAssignmentsForTask: List<TaskAssignment>,
    decision: TaskStatus,
    reviewRemarks: String,
  ) {
    val actor = (currentUserState.value as? UiState.Success)?.data ?: return
    runMutation("Assignment ${decision.label}") {
      repository.reviewAssignmentByManagerOrAdmin(
        actorProfile = actor,
        task = task,
        assignment = assignment,
        allAssignmentsForTask = allAssignmentsForTask,
        decision = decision,
        reviewRemarks = reviewRemarks,
      )
    }
  }

  fun updateTaskPriorityAndDeadline(
    task: TaskItem,
    assignments: List<TaskAssignment>,
    newPriority: TaskPriority,
    newDeadlineMillis: Long,
  ) {
    val actor = (currentUserState.value as? UiState.Success)?.data ?: return
    runMutation("Task priority & deadline updated") {
      repository.updateTaskPriorityAndDeadline(actor, task, assignments, newPriority, newDeadlineMillis)
    }
  }

  fun reassignTask(task: TaskItem, newEmployee: UserProfile) {
    val actor = (currentUserState.value as? UiState.Success)?.data ?: return
    runMutation("Added ${newEmployee.name} to ${task.taskCode}") {
      repository.reassignTaskToEmployee(actor, task, newEmployee)
    }
  }

  fun addTaskComment(task: TaskItem, comment: String, onSuccess: () -> Unit = {}) {
    val actor = (currentUserState.value as? UiState.Success)?.data ?: return
    runMutation("Comment posted", onSuccess) {
      repository.addTaskComment(actor, task, comment)
    }
  }

  fun sendReminderMock(task: TaskItem, assignment: TaskAssignment) {
    val actor = (currentUserState.value as? UiState.Success)?.data ?: return
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.sendReminderMock(actor, task, assignment)
      _isBusy.value = false
      res.onSuccess { msg ->
        _actionMessage.emit(msg)
      }.onFailure { err ->
        _actionMessage.emit(err.localizedMessage ?: "Failed to log reminder")
      }
    }
  }

  fun saveWhatsappConfig(
    businessPhoneRaw: String,
    backendServiceUrl: String,
    webhookEndpoint: String,
    autoSendOnAssign: Boolean,
  ) = runMutation("WhatsApp integration settings saved") {
    repository.saveWhatsappConfig(businessPhoneRaw, backendServiceUrl, webhookEndpoint, autoSendOnAssign)
  }

  fun checkWhatsappBackendHealth(backendUrlOverride: String? = null) {
    viewModelScope.launch {
      _isBusy.value = true
      _whatsappIntegrationError.value = null
      val res = repository.fetchIntegrationHealth(backendUrlOverride)
      _isBusy.value = false
      res.onSuccess { report ->
        _integrationHealth.value = report
        val prefix = if (report.connected) "LIVE CONNECTED" else "${report.providerMode} (${report.status})"
        _actionMessage.emit("$prefix: ${report.details}")
      }.onFailure { err ->
        val msg = err.localizedMessage ?: "Backend health check failed"
        _whatsappIntegrationError.value = msg
        _actionMessage.emit(msg)
      }
    }
  }

  fun sendWhatsappTestMessage(backendUrlOverride: String?, toPhoneRaw: String) {
    viewModelScope.launch {
      _isBusy.value = true
      _whatsappIntegrationError.value = null
      val res = repository.sendBackendTestMessage(backendUrlOverride, toPhoneRaw)
      _isBusy.value = false
      res.onSuccess { result ->
        _lastTestDispatch.value = result
        val msg = if (result.messageId.isNotBlank()) {
          "WhatsApp test sent (${result.deliveryStatus}) • ID: ${result.messageId}"
        } else {
          "WhatsApp test response: ${result.deliveryStatus}"
        }
        _actionMessage.emit(msg)
      }.onFailure { err ->
        val msg = err.localizedMessage ?: "Test message dispatch failed"
        _whatsappIntegrationError.value = msg
        _actionMessage.emit(msg)
      }
    }
  }

  fun addDepartment(existing: List<String>, newDept: String, onSuccess: () -> Unit = {}) =
    runMutation("Department added", onSuccess) {
      repository.addDepartment(existing, newDept)
    }

  fun saveRoutingRule(
    existingId: String?,
    name: String,
    department: String,
    requiredDesignation: String,
    requiredSkills: List<String>,
    preferredEmployeeIds: List<String>,
    priority: Int,
    autoAssignEnabled: Boolean,
    maxOpenTasksThreshold: Int,
    preferSameDepartment: Boolean,
    preferAvailableOnly: Boolean,
    active: Boolean,
    onSuccess: () -> Unit = {},
  ) = runMutation(if (existingId == null) "Routing rule created" else "Routing rule updated", onSuccess) {
    repository.saveRoutingRule(
      existingId = existingId,
      name = name,
      department = department,
      requiredDesignation = requiredDesignation,
      requiredSkills = requiredSkills,
      preferredEmployeeIds = preferredEmployeeIds,
      priority = priority,
      autoAssignEnabled = autoAssignEnabled,
      maxOpenTasksThreshold = maxOpenTasksThreshold,
      preferSameDepartment = preferSameDepartment,
      preferAvailableOnly = preferAvailableOnly,
      active = active,
    )
  }

  fun deleteRoutingRule(ruleId: String) =
    runMutation("Routing rule deleted") {
      repository.deleteRoutingRule(ruleId)
    }

  fun saveAutomationSettings(
    autoAssignMode: Boolean,
    requireManagerVerification: Boolean,
  ) = runMutation("Automation settings saved") {
    repository.saveAutomationSettings(autoAssignMode, requireManagerVerification)
  }

  fun processVoiceInput(
    audioFile: File?,
    transcriptOverride: String,
    languageCode: String,
    onReady: () -> Unit,
  ) {
    viewModelScope.launch {
      _isBusy.value = true
      _voiceProcessingError.value = null
      val res = repository.processVoiceTask(audioFile, transcriptOverride, languageCode)
      audioFile?.let { runCatching { it.delete() } }
      _isBusy.value = false
      res.onSuccess { draft ->
        _voiceDraft.value = draft
        onReady()
      }.onFailure { err ->
        val msg = err.localizedMessage ?: "Voice AI processing failed"
        _voiceProcessingError.value = msg
        _actionMessage.emit(msg)
      }
    }
  }

  fun refreshVoiceRouting(
    extraction: VoiceTaskExtraction,
    onUpdated: (RoutingRecommendation) -> Unit = {},
  ) {
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.recomputeRouting(extraction)
      _isBusy.value = false
      res.onSuccess { routing ->
        _voiceDraft.value = _voiceDraft.value?.copy(extraction = extraction, routing = routing)
        onUpdated(routing)
      }.onFailure { err ->
        _actionMessage.emit(err.localizedMessage ?: "Failed to refresh employee routing")
      }
    }
  }

  fun confirmVoiceDraft(
    draftId: String,
    title: String,
    description: String,
    additionalInstructions: String,
    department: String,
    requiredDesignation: String,
    requiredSkills: List<String>,
    location: String,
    completionEvidenceRequired: Boolean,
    priority: TaskPriority,
    deadlineIso: String,
    assignedEmployeeIds: List<String>,
    teamId: String,
    teamName: String,
    transcript: String,
    autoSendWhatsapp: Boolean,
    onSuccess: (String) -> Unit,
  ) {
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.confirmVoiceTaskDraft(
        draftId = draftId,
        title = title,
        description = description,
        additionalInstructions = additionalInstructions,
        department = department,
        requiredDesignation = requiredDesignation,
        requiredSkills = requiredSkills,
        location = location,
        completionEvidenceRequired = completionEvidenceRequired,
        priority = priority,
        deadlineIso = deadlineIso,
        assignedEmployeeIds = assignedEmployeeIds,
        teamId = teamId,
        teamName = teamName,
        transcript = transcript,
        autoSendWhatsapp = autoSendWhatsapp,
      )
      _isBusy.value = false
      res.onSuccess { (taskCode, msg) ->
        _voiceDraft.value = null
        _actionMessage.emit(msg)
        onSuccess(taskCode)
      }.onFailure { err ->
        _actionMessage.emit(err.localizedMessage ?: "Failed to confirm voice task")
      }
    }
  }

  fun cancelVoiceDraft(draftId: String, onDone: () -> Unit = {}) {
    viewModelScope.launch {
      if (draftId.isNotBlank()) {
        runCatching { repository.cancelVoiceTaskDraft(draftId) }
      }
      _voiceDraft.value = null
      _voiceProcessingError.value = null
      onDone()
    }
  }

  fun clearVoiceProcessingError() {
    _voiceProcessingError.value = null
  }

  fun uploadFile(
    uri: Uri,
    folder: String,
    contentResolver: ContentResolver,
    onUploaded: (String) -> Unit,
  ) {
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.uploadAttachmentOrEvidence(uri, folder, contentResolver)
      _isBusy.value = false
      res.onSuccess { url ->
        _actionMessage.emit("File uploaded to Firebase Storage")
        onUploaded(url)
      }.onFailure { err ->
        _actionMessage.emit(err.localizedMessage ?: "Upload failed")
      }
    }
  }

  private fun runMutation(
    successMessage: String,
    onSuccess: () -> Unit = {},
    block: suspend () -> Result<Unit>,
  ) {
    viewModelScope.launch {
      _isBusy.value = true
      val res = try {
        block()
      } catch (e: CancellationException) {
        _isBusy.value = false
        throw e
      } catch (e: Exception) {
        Result.failure(e)
      }
      _isBusy.value = false
      res.onSuccess {
        _actionMessage.emit(successMessage)
        onSuccess()
      }.onFailure { err ->
        _actionMessage.emit(err.localizedMessage ?: "Operation failed")
      }
    }
  }

  private fun <T> Flow<T>.toUiState(label: String): Flow<UiState<T>> =
    map<T, UiState<T>> { UiState.Success(it) }
      .catch { error ->
        val firestoreError = generateSequence(error) { it.cause }
          .filterIsInstance<FirebaseFirestoreException>()
          .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val rootError = firestoreError ?: error
        Log.w(TAG, "Error observing $label", rootError)
        emit(UiState.Error(rootError.localizedMessage ?: "Failed to load $label"))
      }

  private companion object {
    const val TAG = "FunscholarVM"
    const val STOP_TIMEOUT_MILLIS = 5000L
  }
}
