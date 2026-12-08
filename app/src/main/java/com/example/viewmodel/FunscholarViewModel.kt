package com.example.viewmodel

import android.content.ContentResolver
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.FunscholarRepository
import com.example.data.UnauthorizedAccountException
import com.example.model.AvailabilityStatus
import com.example.model.BulkEmployeeImportResult
import com.example.model.BulkEmployeeImportRow
import com.example.model.DateFormatUtils
import com.example.model.DepartmentRecord
import com.example.model.FirestoreDiagnosticsInfo
import com.example.model.HierarchyLevelConfig
import com.example.model.HierarchyTemplateSummary
import com.example.model.IntegrationHealthReport
import com.example.model.IntegrationSettingsDoc
import com.example.model.OnboardingProgress
import com.example.model.OperationalReportSummary
import com.example.model.OrgType
import com.example.model.OrgUnit
import com.example.model.OrgUnitType
import com.example.model.Organization
import com.example.model.OrganizationInvitation
import com.example.model.OrganizationMembership
import com.example.model.OrganizationsMeResponse
import com.example.model.PlatformOrganizationSummary
import com.example.model.RoutingRecommendation
import com.example.model.RoutingRule
import com.example.model.SpeechLanguageOption
import com.example.model.SyncStatus
import com.example.model.TaskAcceptanceCalculator
import com.example.model.TaskAssignment
import com.example.model.TaskCreationOutcome
import com.example.model.TaskEvent
import com.example.model.TaskItem
import com.example.model.TaskPriority
import com.example.model.TaskSorting
import com.example.model.TaskStatus
import com.example.model.Team
import com.example.model.TenantRole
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
import kotlinx.coroutines.flow.distinctUntilChanged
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

private data class TenantScope(
  val orgId: String,
  val tenantRole: TenantRole,
  val profile: UserProfile?,
  val activeMembership: OrganizationMembership?,
  val isReady: Boolean,
  val errorMessage: String?,
)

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

  private val _isWorkspaceLoading = MutableStateFlow(true)
  val isWorkspaceLoading: StateFlow<Boolean> = _isWorkspaceLoading.asStateFlow()

  private val _workspaceState = MutableStateFlow<OrganizationsMeResponse?>(null)
  val workspaceState: StateFlow<OrganizationsMeResponse?> = _workspaceState.asStateFlow()

  private val _selectedOrgIdOverride = MutableStateFlow<String?>(null)
  private val _selectedHierarchyUnitId = MutableStateFlow("")
  val selectedHierarchyUnitId: StateFlow<String> = _selectedHierarchyUnitId.asStateFlow()

  private val _hierarchyTemplates = MutableStateFlow<List<HierarchyTemplateSummary>>(emptyList())
  val hierarchyTemplates: StateFlow<List<HierarchyTemplateSummary>> = _hierarchyTemplates.asStateFlow()

  private val _operationalReportState = MutableStateFlow<OperationalReportSummary?>(null)
  val operationalReportState: StateFlow<OperationalReportSummary?> = _operationalReportState.asStateFlow()

  private val _platformOrganizations = MutableStateFlow<List<PlatformOrganizationSummary>>(emptyList())
  val platformOrganizations: StateFlow<List<PlatformOrganizationSummary>> = _platformOrganizations.asStateFlow()

  private val _bulkImportResult = MutableStateFlow<BulkEmployeeImportResult?>(null)
  val bulkImportResult: StateFlow<BulkEmployeeImportResult?> = _bulkImportResult.asStateFlow()

  private val _diagnosticsInfo = MutableStateFlow<FirestoreDiagnosticsInfo?>(null)
  val diagnosticsInfo: StateFlow<FirestoreDiagnosticsInfo?> = _diagnosticsInfo.asStateFlow()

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

  private val _lastTaskCreationOutcome = MutableStateFlow<TaskCreationOutcome?>(null)
  val lastTaskCreationOutcome: StateFlow<TaskCreationOutcome?> = _lastTaskCreationOutcome.asStateFlow()

  val darkModeEnabled: StateFlow<Boolean> = repository.observeDarkModeEnabled()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), false)

  val syncStatus: StateFlow<SyncStatus> = repository.syncStatus
  val persistenceError: StateFlow<String?> = repository.lastPersistenceError

  init {
    ensureProfileLoaded()
  }

  fun clearPersistenceError() {
    repository.clearPersistenceError()
  }

  fun setDarkModeEnabled(enabled: Boolean) {
    viewModelScope.launch {
      repository.setDarkModeEnabled(enabled)
    }
  }

  fun clearTaskCreationOutcome() {
    _lastTaskCreationOutcome.value = null
  }

  fun retryProfileInitialization() {
    _profileEnsureError.value = null
    _unauthorizedError.value = null
    ensureProfileLoaded()
  }

  private fun ensureProfileLoaded() {
    viewModelScope.launch {
      _isWorkspaceLoading.value = true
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
          _isWorkspaceLoading.value = false
        } else {
          _profileEnsureError.value = null
          _unauthorizedError.value = null
          _workspaceState.value = runCatching {
            repository.workspace.fetchWorkspaceState(firebaseUser)
          }.getOrNull()
          _isWorkspaceLoading.value = false
        }
      } else {
        _isWorkspaceLoading.value = false
      }
    }
  }

  fun refreshWorkspace() {
    viewModelScope.launch {
      val firebaseUser = Firebase.auth.currentUser ?: return@launch
      if (firebaseUser.uid != currentUserId) return@launch
      _isWorkspaceLoading.value = true
      _workspaceState.value = runCatching {
        repository.workspace.fetchWorkspaceState(firebaseUser)
      }.getOrNull()
      _isWorkspaceLoading.value = false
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

  val memberships: StateFlow<List<OrganizationMembership>> = combine(
    repository.workspace.observeMemberships(currentUserId).catch { emit(emptyList()) },
    _workspaceState,
  ) { live, fallback ->
    if (live.isNotEmpty()) live else fallback?.memberships.orEmpty()
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
    initialValue = emptyList(),
  )

  val organizations: StateFlow<List<Organization>> = combine(memberships, _workspaceState) { mems, ws ->
    mems to ws?.organizations.orEmpty()
  }.flatMapLatest { (mems, cachedOrgs) ->
    if (mems.isEmpty()) {
      flowOf(cachedOrgs)
    } else {
      val fetched = runCatching { repository.workspace.fetchOrganizationsForMemberships(mems) }.getOrDefault(emptyList())
      val merged = linkedMapOf<String, Organization>()
      cachedOrgs.forEach { merged[it.organizationId.ifBlank { it.id }] = it }
      fetched.forEach { merged[it.organizationId.ifBlank { it.id }] = it }
      flowOf(merged.values.toList())
    }
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
    initialValue = emptyList(),
  )

  val pendingInvitations: StateFlow<List<OrganizationInvitation>> = _workspaceState
    .map { it?.pendingInvitations.orEmpty() }
    .stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
      initialValue = emptyList(),
    )

  val activeOrganizationId: StateFlow<String> = combine(
    currentUserState,
    memberships,
    _workspaceState,
    _selectedOrgIdOverride,
  ) { profileState, mems, ws, overrideId ->
    val profile = (profileState as? UiState.Success)?.data
    val memIds = mems.map { it.organizationId }.filter { it.isNotBlank() }.toSet()
    val candidates = listOfNotNull(
      overrideId?.takeIf { it.isNotBlank() },
      profile?.activeOrganizationId?.takeIf { it.isNotBlank() },
      ws?.activeOrganizationId?.takeIf { it.isNotBlank() },
      mems.firstOrNull()?.organizationId?.takeIf { it.isNotBlank() },
    )
    if (memIds.isNotEmpty()) {
      candidates.firstOrNull { it in memIds } ?: mems.first().organizationId
    } else {
      candidates.firstOrNull() ?: ""
    }
  }.distinctUntilChanged().stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
    initialValue = "",
  )

  val activeOrganization: StateFlow<Organization?> = combine(organizations, activeOrganizationId) { orgs, activeId ->
    if (activeId.isBlank()) null
    else orgs.firstOrNull { (it.organizationId.ifBlank { it.id }) == activeId }
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
    initialValue = null,
  )

  val activeTenantRole: StateFlow<TenantRole> = combine(
    currentUserState,
    memberships,
    activeOrganizationId,
  ) { profileState, mems, orgId ->
    val profile = (profileState as? UiState.Success)?.data
    if (profile?.isPlatformSuperAdmin == true) {
      TenantRole.PLATFORM_SUPER_ADMIN
    } else {
      val matchingMem = mems.firstOrNull { it.organizationId == orgId }
      matchingMem?.tenantRoleEnum ?: (profile?.tenantRoleEnum ?: TenantRole.EMPLOYEE)
    }
  }.distinctUntilChanged().stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
    initialValue = TenantRole.EMPLOYEE,
  )

  val needsOrganizationSetup: StateFlow<Boolean> = combine(
    currentUserState,
    isWorkspaceLoading,
    memberships,
    activeOrganizationId,
  ) { profileState, wsLoading, mems, activeId ->
    val profile = (profileState as? UiState.Success)?.data
    profile != null && !wsLoading && mems.isEmpty() && activeId.isBlank()
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
    initialValue = false,
  )

  val effectiveRole: StateFlow<UserRole> = combine(
    activeTenantRole,
    _previewRoleOverride,
  ) { tenantRole, override ->
    val actualRole = tenantRole.toLegacyRole()
    if (tenantRole.isOrgAdmin && override != null) override else actualRole
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
    initialValue = UserRole.EMPLOYEE,
  )

  val isPlatformSuperAdmin: StateFlow<Boolean> = currentUserState
    .map { state -> (state as? UiState.Success)?.data?.isPlatformSuperAdmin == true }
    .distinctUntilChanged()
    .stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
      initialValue = false,
    )

  val activeMembership: StateFlow<OrganizationMembership?> = combine(
    memberships,
    activeOrganizationId,
  ) { mems, orgId ->
    mems.firstOrNull { it.organizationId == orgId }
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
    initialValue = null,
  )

  private val tenantScope: StateFlow<TenantScope> = combine(
    currentUserState,
    activeOrganizationId,
    activeTenantRole,
    activeMembership,
  ) { profileState, orgId, tenantRole, membership ->
    when (profileState) {
      is UiState.Loading -> TenantScope(orgId, tenantRole, null, membership, isReady = false, errorMessage = null)
      is UiState.Error -> TenantScope(orgId, tenantRole, null, membership, isReady = false, errorMessage = profileState.message)
      is UiState.Success -> TenantScope(orgId, tenantRole, profileState.data, membership, isReady = true, errorMessage = null)
    }
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
    initialValue = TenantScope("", TenantRole.EMPLOYEE, null, null, isReady = false, errorMessage = null),
  )

  val usersState: StateFlow<UiState<List<UserProfile>>> = tenantScope
    .flatMapLatest { scope ->
      when {
        scope.errorMessage != null -> flowOf(UiState.Error(scope.errorMessage))
        !scope.isReady -> flowOf(UiState.Loading)
        scope.orgId.isBlank() -> flowOf(UiState.Success(emptyList()))
        else -> repository.observeUsers(
          uid = currentUserId,
          organizationId = scope.orgId,
          tenantRole = scope.tenantRole,
          authorizedUnitIds = scope.activeMembership?.resolvedAuthorizedUnitIds().orEmpty(),
        ).toUiState("employees")
      }
    }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Loading)

  val filteredUsersState: StateFlow<UiState<List<UserProfile>>> = combine(
    usersState,
    _selectedHierarchyUnitId,
  ) { state, unitFilter ->
    if (unitFilter.isBlank() || state !is UiState.Success) state
    else UiState.Success(
      state.data.filter { u ->
        u.primaryUnitId == unitFilter || unitFilter in u.unitHierarchyIds
      },
    )
  }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Loading)

  val teamsState: StateFlow<UiState<List<Team>>> = tenantScope
    .flatMapLatest { scope ->
      when {
        scope.errorMessage != null -> flowOf(UiState.Error(scope.errorMessage))
        !scope.isReady -> flowOf(UiState.Loading)
        scope.orgId.isBlank() -> flowOf(UiState.Success(emptyList()))
        else -> repository.observeTeams(currentUserId, scope.orgId).toUiState("teams")
      }
    }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Loading)

  val tasksState: StateFlow<UiState<List<TaskItem>>> = tenantScope
    .flatMapLatest { scope ->
      when {
        scope.errorMessage != null -> flowOf(UiState.Error(scope.errorMessage))
        !scope.isReady -> flowOf(UiState.Loading)
        scope.orgId.isBlank() -> flowOf(UiState.Success(emptyList()))
        else -> repository.observeTasks(
          uid = currentUserId,
          organizationId = scope.orgId,
          tenantRole = scope.tenantRole,
          primaryUnitId = scope.activeMembership?.primaryUnitId.orEmpty(),
        ).toUiState("tasks")
      }
    }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Loading)

  val filteredTasksState: StateFlow<UiState<List<TaskItem>>> = combine(
    tasksState,
    _selectedHierarchyUnitId,
  ) { state, unitFilter ->
    if (state !is UiState.Success) state
    else {
      val scoped = if (unitFilter.isBlank()) {
        state.data
      } else {
        state.data.filter { t ->
          t.unitId == unitFilter || unitFilter in t.unitHierarchyIds
        }
      }
      UiState.Success(TaskSorting.sortTasksOverdueFirst(scoped))
    }
  }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Loading)

  val assignmentsState: StateFlow<UiState<List<TaskAssignment>>> = tenantScope
    .flatMapLatest { scope ->
      when {
        scope.errorMessage != null -> flowOf(UiState.Error(scope.errorMessage))
        !scope.isReady -> flowOf(UiState.Loading)
        scope.orgId.isBlank() -> flowOf(UiState.Success(emptyList()))
        else -> repository.observeAssignments(
          uid = currentUserId,
          organizationId = scope.orgId,
          tenantRole = scope.tenantRole,
          primaryUnitId = scope.activeMembership?.primaryUnitId.orEmpty(),
        ).toUiState("assignments")
      }
    }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Loading)

  val taskEventsState: StateFlow<UiState<List<TaskEvent>>> = tenantScope
    .flatMapLatest { scope ->
      when {
        scope.errorMessage != null -> flowOf(UiState.Error(scope.errorMessage))
        !scope.isReady -> flowOf(UiState.Loading)
        scope.orgId.isBlank() -> flowOf(UiState.Success(emptyList()))
        else -> repository.observeAllTaskEvents(currentUserId, scope.orgId, scope.tenantRole).toUiState("task events")
      }
    }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Loading)

  val whatsappMessagesState: StateFlow<UiState<List<WhatsappMessageLog>>> = tenantScope
    .flatMapLatest { scope ->
      when {
        scope.errorMessage != null -> flowOf(UiState.Error(scope.errorMessage))
        !scope.isReady -> flowOf(UiState.Loading)
        scope.orgId.isBlank() -> flowOf(UiState.Success(emptyList()))
        else -> repository.observeWhatsappMessages(
          uid = currentUserId,
          organizationId = scope.orgId,
          isPlatformSuperAdmin = scope.profile?.isPlatformSuperAdmin == true,
        ).toUiState("WhatsApp logs")
      }
    }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Loading)

  val whatsappConfigState: StateFlow<UiState<WhatsappConfig>> = tenantScope
    .flatMapLatest { scope ->
      when {
        scope.errorMessage != null -> flowOf(UiState.Error(scope.errorMessage))
        !scope.isReady -> flowOf(UiState.Loading)
        else -> repository.observeWhatsappConfig(currentUserId, scope.orgId, scope.tenantRole).toUiState("WhatsApp settings")
      }
    }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Loading)

  val departmentsState: StateFlow<UiState<List<String>>> = tenantScope
    .flatMapLatest { scope ->
      when {
        scope.errorMessage != null -> flowOf(UiState.Error(scope.errorMessage))
        !scope.isReady -> flowOf(UiState.Loading)
        scope.orgId.isBlank() -> flowOf(UiState.Success(FunscholarRepository.DEFAULT_DEPARTMENTS))
        else -> repository.observeDepartments(currentUserId, scope.orgId).toUiState("departments")
      }
    }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Loading)

  val departmentRecordsState: StateFlow<UiState<List<DepartmentRecord>>> = tenantScope
    .flatMapLatest { scope ->
      when {
        scope.errorMessage != null -> flowOf(UiState.Error(scope.errorMessage))
        !scope.isReady -> flowOf(UiState.Loading)
        scope.orgId.isBlank() -> flowOf(UiState.Success(emptyList()))
        else -> repository.observeDepartmentRecords(currentUserId, scope.orgId).toUiState("department records")
      }
    }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Loading)

  val orgUnitsState: StateFlow<UiState<List<OrgUnit>>> = tenantScope
    .flatMapLatest { scope ->
      when {
        scope.errorMessage != null -> flowOf(UiState.Error(scope.errorMessage))
        !scope.isReady -> flowOf(UiState.Loading)
        scope.orgId.isBlank() -> flowOf(UiState.Success(emptyList()))
        else -> repository.workspace.observeOrgUnits(currentUserId, scope.orgId).toUiState("organization units")
      }
    }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Loading)

  val routingRulesState: StateFlow<UiState<List<RoutingRule>>> = tenantScope
    .flatMapLatest { scope ->
      when {
        scope.errorMessage != null -> flowOf(UiState.Error(scope.errorMessage))
        !scope.isReady -> flowOf(UiState.Loading)
        scope.orgId.isBlank() -> flowOf(UiState.Success(emptyList()))
        else -> repository.observeRoutingRules(currentUserId, scope.orgId, scope.tenantRole).toUiState("routing rules")
      }
    }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Loading)

  val integrationSettingsState: StateFlow<UiState<IntegrationSettingsDoc>> = tenantScope
    .flatMapLatest { scope ->
      when {
        scope.errorMessage != null -> flowOf(UiState.Error(scope.errorMessage))
        !scope.isReady -> flowOf(UiState.Loading)
        scope.orgId.isBlank() -> flowOf(UiState.Success(IntegrationSettingsDoc()))
        else -> repository.observeIntegrationSettings(currentUserId, scope.orgId, scope.tenantRole).toUiState("integration settings")
      }
    }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Loading)

  fun setSelectedHierarchyUnit(unitId: String) {
    _selectedHierarchyUnitId.value = unitId
  }

  fun setAdminPreviewRole(role: UserRole?) {
    _previewRoleOverride.value = role
  }

  // --- WORKSPACE / ORGANIZATION ACTIONS ---

  fun createOrganization(
    organizationName: String,
    ownerName: String,
    whatsappNumber: String,
    onSuccess: () -> Unit = {},
  ) {
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.workspace.createOrganization(organizationName, ownerName, whatsappNumber)
      _isBusy.value = false
      res.onSuccess { org ->
        val newOrgId = org.organizationId.ifBlank { org.id }
        _selectedOrgIdOverride.value = newOrgId
        _integrationHealth.value = null
        _lastTestDispatch.value = null
        _voiceDraft.value = null
        _previewRoleOverride.value = null
        refreshWorkspace()
        _actionMessage.emit("Created workspace: ${org.name}")
        onSuccess()
      }.onFailure { err ->
        _actionMessage.emit(err.localizedMessage ?: "Failed to create organization")
      }
    }
  }

  fun switchOrganization(orgId: String) {
    if (orgId.isBlank() || orgId == activeOrganizationId.value) return
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.workspace.switchActiveOrganization(orgId)
      _isBusy.value = false
      res.onSuccess {
        _selectedOrgIdOverride.value = orgId
        _selectedHierarchyUnitId.value = ""
        _integrationHealth.value = null
        _lastTestDispatch.value = null
        _voiceDraft.value = null
        _previewRoleOverride.value = null
        _diagnosticsInfo.value = null
        _operationalReportState.value = null
        refreshWorkspace()
        _actionMessage.emit("Switched active organization.")
      }.onFailure { err ->
        _actionMessage.emit(err.localizedMessage ?: "Failed to switch organization")
      }
    }
  }

  fun inviteMember(
    inviteEmail: String,
    inviteName: String,
    whatsappNumber: String,
    role: TenantRole,
    department: String,
    onSuccess: () -> Unit = {},
  ) {
    val orgId = activeOrganizationId.value
    val orgName = activeOrganization.value?.name.orEmpty().ifBlank { orgId }
    val actor = (currentUserState.value as? UiState.Success)?.data ?: return
    if (orgId.isBlank()) return
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.workspace.createInvitation(
        orgId = orgId,
        orgName = orgName,
        actorProfile = actor,
        inviteEmail = inviteEmail,
        inviteName = inviteName,
        whatsappNumber = whatsappNumber,
        role = role,
        department = department,
      )
      _isBusy.value = false
      res.onSuccess {
        _actionMessage.emit("Invitation sent to $inviteEmail ($role)")
        onSuccess()
      }.onFailure { err ->
        _actionMessage.emit(err.localizedMessage ?: "Failed to create invitation")
      }
    }
  }

  fun acceptInvitation(invitation: OrganizationInvitation, onSuccess: () -> Unit = {}) {
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.workspace.acceptInvitation(invitation)
      _isBusy.value = false
      res.onSuccess { orgId ->
        _selectedOrgIdOverride.value = orgId
        _integrationHealth.value = null
        _lastTestDispatch.value = null
        _voiceDraft.value = null
        _previewRoleOverride.value = null
        refreshWorkspace()
        _actionMessage.emit("Joined ${invitation.organizationName.ifBlank { orgId }}")
        onSuccess()
      }.onFailure { err ->
        _actionMessage.emit(err.localizedMessage ?: "Failed to accept invitation")
      }
    }
  }

  fun migrateLegacyData() {
    val orgId = activeOrganizationId.value
    if (orgId.isBlank()) return
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.workspace.migrateLegacyData(orgId)
      _isBusy.value = false
      res.onSuccess { msg ->
        refreshWorkspace()
        _actionMessage.emit(msg)
      }.onFailure { err ->
        _actionMessage.emit(err.localizedMessage ?: "Legacy migration failed")
      }
    }
  }

  fun runFirestoreDiagnostics(expectedDatabaseId: String) {
    val orgId = activeOrganizationId.value.takeIf { it.isNotBlank() }
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.workspace.runFirestoreDiagnostics(expectedDatabaseId, orgId)
      _isBusy.value = false
      res.onSuccess { info ->
        _diagnosticsInfo.value = info
        _actionMessage.emit(info.message.ifBlank { "Firestore connected: ${info.firestoreDatabaseId}" })
      }.onFailure { err ->
        _actionMessage.emit(err.localizedMessage ?: "Firestore diagnostic failed")
      }
    }
  }

  // --- METRICS & REPORTING ---

  fun computeAdminMetrics(
    users: List<UserProfile>,
    teams: List<Team>,
    tasks: List<TaskItem>,
    assignments: List<TaskAssignment>,
  ): AdminDashboardMetrics {
    val activeEmployees = users.count { it.active }
    val activeTeams = teams.count { it.active }
    val summaries = tasks.map { task ->
      val taskAssigns = TaskAcceptanceCalculator.assignmentsForTask(task, assignments)
      task to TaskAcceptanceCalculator.summarize(task, taskAssigns)
    }
    val completed = summaries.count { (_, s) ->
      s.effectiveStatus == TaskStatus.APPROVED || s.effectiveStatus == TaskStatus.COMPLETED
    }
    val overdue = summaries.count { (task, s) ->
      task.isOverdue() &&
        !s.effectiveStatus.isTerminal &&
        s.effectiveStatus != TaskStatus.COMPLETION_SUBMITTED
    }
    val awaiting = assignments.count { it.statusEnum == TaskStatus.COMPLETION_SUBMITTED }
    val pending = summaries.count { (_, s) -> s.effectiveStatus.isPendingWork }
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

  // --- DOMAIN ACTIONS ---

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
    tenantRoleOverride: TenantRole? = null,
    primaryUnit: OrgUnit? = null,
    additionalDepartmentIds: List<String> = emptyList(),
    operationalLocation: String = "",
  ) = runMutation(if (existingId == null) "Employee added" else "Employee updated", onSuccess) {
    repository.saveEmployee(
      organizationId = activeOrganizationId.value,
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
      tenantRoleOverride = tenantRoleOverride,
      primaryUnit = primaryUnit,
      additionalDepartmentIds = additionalDepartmentIds,
      operationalLocation = operationalLocation,
    )
  }

  fun toggleEmployeeActive(userId: String, active: Boolean) =
    runMutation(if (active) "Employee activated" else "Employee deactivated") {
      repository.toggleEmployeeActive(activeOrganizationId.value, userId, active)
    }

  fun updateOwnContactAndNotifications(
    name: String,
    mobileRaw: String,
    whatsappRaw: String,
    notificationsEnabled: Boolean,
    fcmToken: String? = null,
    onSuccess: () -> Unit = {},
  ) = runMutation("Profile settings saved", onSuccess) {
    repository.updateOwnContactAndNotifications(
      organizationId = activeOrganizationId.value,
      name = name,
      mobileRaw = mobileRaw,
      whatsappRaw = whatsappRaw,
      notificationsEnabled = notificationsEnabled,
      fcmToken = fcmToken,
    )
  }

  fun saveTeam(
    existingId: String?,
    name: String,
    department: String,
    leader: UserProfile,
    members: List<UserProfile>,
    onSuccess: () -> Unit = {},
  ) = runMutation(if (existingId == null) "Team created" else "Team updated", onSuccess) {
    repository.saveTeam(activeOrganizationId.value, existingId, name, department, leader, members)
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
    selectedUnit: OrgUnit? = null,
    scheduledStartAtMillis: Long? = null,
    estimatedDurationMinutes: Int = 0,
  ) {
    val actor = (currentUserState.value as? UiState.Success)?.data ?: return
    val orgId = activeOrganizationId.value
    val resolvedAssignees = if (assignees.isNotEmpty()) {
      assignees
    } else if (team != null) {
      val allUsers = (usersState.value as? UiState.Success)?.data.orEmpty()
      val memberSet = (team.memberIds + team.leaderId).filter { it.isNotBlank() }.toSet()
      allUsers.filter { (it.userId.ifBlank { it.id }) in memberSet }
    } else {
      emptyList()
    }
    viewModelScope.launch {
      _isBusy.value = true
      _lastTaskCreationOutcome.value = null
      val res = repository.createTaskWithOutcome(
        organizationId = orgId,
        actorProfile = actor,
        title = title,
        description = description,
        additionalInstructions = additionalInstructions,
        department = department,
        priority = priority,
        deadlineAtMillis = deadlineAtMillis,
        assignees = resolvedAssignees,
        team = team,
        attachmentLinks = attachmentLinks,
        selectedUnit = selectedUnit,
        scheduledStartAtMillis = scheduledStartAtMillis,
        estimatedDurationMinutes = estimatedDurationMinutes,
      )
      _isBusy.value = false
      res.onSuccess { outcome ->
        _lastTaskCreationOutcome.value = outcome
        _actionMessage.emit("${outcome.taskCode}: ${outcome.whatsappStatusLabel}")
        onSuccess(outcome.taskCode)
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
        organizationId = activeOrganizationId.value,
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
        organizationId = activeOrganizationId.value,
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
      repository.updateTaskPriorityAndDeadline(
        organizationId = activeOrganizationId.value,
        actorProfile = actor,
        task = task,
        assignments = assignments,
        newPriority = newPriority,
        newDeadlineMillis = newDeadlineMillis,
      )
    }
  }

  fun reassignTask(task: TaskItem, newEmployee: UserProfile) {
    val actor = (currentUserState.value as? UiState.Success)?.data ?: return
    runMutation("Added ${newEmployee.name} to ${task.taskCode}") {
      repository.reassignTaskToEmployee(activeOrganizationId.value, actor, task, newEmployee)
    }
  }

  fun addTaskComment(task: TaskItem, comment: String, onSuccess: () -> Unit = {}) {
    val actor = (currentUserState.value as? UiState.Success)?.data ?: return
    runMutation("Comment posted", onSuccess) {
      repository.addTaskComment(activeOrganizationId.value, actor, task, comment)
    }
  }

  fun sendReminderMock(task: TaskItem, assignment: TaskAssignment) {
    val actor = (currentUserState.value as? UiState.Success)?.data ?: return
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.sendReminderMock(activeOrganizationId.value, actor, task, assignment)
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
  ) {
    val orgId = activeOrganizationId.value
    viewModelScope.launch {
      _isBusy.value = true
      val res = try {
        repository.saveWhatsappConfig(
          organizationId = orgId,
          businessPhoneRaw = businessPhoneRaw,
          backendServiceUrl = backendServiceUrl,
          webhookEndpoint = webhookEndpoint,
          autoSendOnAssign = autoSendOnAssign,
        )
      } catch (e: CancellationException) {
        _isBusy.value = false
        throw e
      } catch (e: Exception) {
        Result.failure(e)
      }
      _isBusy.value = false
      res.onSuccess { msg ->
        _actionMessage.emit(msg)
        val cleanUrl = backendServiceUrl.trim().trimEnd('/')
        if (cleanUrl.isNotBlank()) {
          checkWhatsappBackendHealth(cleanUrl)
        } else {
          _integrationHealth.value = null
          _whatsappIntegrationError.value = null
        }
      }.onFailure { err ->
        _actionMessage.emit(err.localizedMessage ?: "Failed to save WhatsApp settings")
      }
    }
  }

  fun checkWhatsappBackendHealth(backendUrlOverride: String? = null) {
    val orgId = activeOrganizationId.value.takeIf { it.isNotBlank() }
    viewModelScope.launch {
      _isBusy.value = true
      _whatsappIntegrationError.value = null
      val res = repository.fetchIntegrationHealth(orgId, backendUrlOverride)
      _isBusy.value = false
      res.onSuccess { report ->
        _integrationHealth.value = report
        val prefix = if (report.connected) "LIVE CONNECTED" else "${report.providerMode} (${report.status})"
        val summary = report.details.ifBlank { "Backend health refreshed (${report.backendStatus})." }
        _actionMessage.emit("$prefix: $summary")
      }.onFailure { err ->
        _integrationHealth.value = null
        val msg = err.localizedMessage ?: "Backend health check failed"
        _whatsappIntegrationError.value = msg
        _actionMessage.emit(msg)
      }
    }
  }

  fun sendWhatsappTestMessage(backendUrlOverride: String?, toPhoneRaw: String) {
    val orgId = activeOrganizationId.value.takeIf { it.isNotBlank() }
    viewModelScope.launch {
      _isBusy.value = true
      _whatsappIntegrationError.value = null
      val res = repository.sendBackendTestMessage(orgId, backendUrlOverride, toPhoneRaw)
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

  fun addDepartment(
    existing: List<String>,
    newDept: String,
    onSuccess: () -> Unit = {},
    departmentCode: String = "",
    unitId: String = "",
    unitName: String = "",
  ) =
    runMutation("Department added", onSuccess) {
      repository.addDepartment(
        organizationId = activeOrganizationId.value,
        existingDepartments = existing,
        newDepartment = newDept,
        departmentCode = departmentCode,
        unitId = unitId,
        unitName = unitName,
      )
    }

  // --- ENTERPRISE HIERARCHY, BULK IMPORT, ONBOARDING & PLATFORM ADMIN ---

  fun loadHierarchyTemplates() {
    viewModelScope.launch {
      _hierarchyTemplates.value = repository.workspace.fetchHierarchyTemplates()
    }
  }

  fun createOrgUnit(
    parentUnitId: String,
    parentUnitName: String,
    unitType: OrgUnitType,
    unitName: String,
    unitCode: String,
    headUserId: String = "",
    onSuccess: () -> Unit = {},
  ) {
    val orgId = activeOrganizationId.value
    if (orgId.isBlank()) return
    val existing = (orgUnitsState.value as? UiState.Success)?.data.orEmpty()
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.workspace.createOrgUnit(
        organizationId = orgId,
        parentUnitId = parentUnitId,
        parentUnitName = parentUnitName,
        unitType = unitType,
        unitName = unitName,
        unitCode = unitCode,
        existingUnits = existing,
        headUserId = headUserId,
      )
      _isBusy.value = false
      res.onSuccess { unit ->
        _actionMessage.emit("Unit '${unit.unitName}' created.")
        onSuccess()
      }.onFailure { err ->
        _actionMessage.emit(err.localizedMessage ?: "Failed to create organizational unit")
      }
    }
  }

  fun saveHierarchyLevels(levels: List<HierarchyLevelConfig>, onSuccess: () -> Unit = {}) {
    val orgId = activeOrganizationId.value
    if (orgId.isBlank()) return
    runMutation("Hierarchy levels saved", onSuccess) {
      repository.workspace.saveHierarchyLevels(orgId, levels)
    }
  }

  fun applyHierarchyTemplate(templateId: String, onSuccess: () -> Unit = {}) {
    val orgId = activeOrganizationId.value
    if (orgId.isBlank()) return
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.workspace.applyHierarchyTemplate(orgId, templateId)
      _isBusy.value = false
      res.onSuccess { msg ->
        refreshWorkspace()
        _actionMessage.emit(msg)
        onSuccess()
      }.onFailure { err ->
        _actionMessage.emit(err.localizedMessage ?: "Failed to apply hierarchy template")
      }
    }
  }

  fun saveOnboardingProgress(
    progress: OnboardingProgress,
    orgType: OrgType? = null,
    logoUrl: String? = null,
    name: String? = null,
    onSuccess: () -> Unit = {},
  ) {
    val orgId = activeOrganizationId.value
    if (orgId.isBlank()) return
    runMutation(
      if (progress.isCompleted) "Organisation onboarding completed" else "Onboarding progress saved",
      onSuccess = {
        refreshWorkspace()
        onSuccess()
      },
    ) {
      repository.workspace.updateOnboardingProgress(orgId, progress, orgType, logoUrl, name)
    }
  }

  fun transferEmployeeUnit(
    employee: UserProfile,
    newUnit: OrgUnit,
    newDepartment: String,
    newReportingManager: UserProfile?,
    onSuccess: () -> Unit = {},
  ) {
    val orgId = activeOrganizationId.value
    if (orgId.isBlank()) return
    runMutation("${employee.name} transferred to ${newUnit.unitName}", onSuccess) {
      repository.transferEmployeeUnit(orgId, employee, newUnit, newDepartment, newReportingManager)
    }
  }

  fun bulkImportEmployees(
    rows: List<BulkEmployeeImportRow>,
    autoCreateMissingUnitsAndDepartments: Boolean = true,
    onComplete: (BulkEmployeeImportResult) -> Unit = {},
  ) {
    val orgId = activeOrganizationId.value
    if (orgId.isBlank()) return
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.bulkImportEmployees(orgId, rows, autoCreateMissingUnitsAndDepartments)
      _isBusy.value = false
      res.onSuccess { result ->
        _bulkImportResult.value = result
        _actionMessage.emit("Imported ${result.importedCount}/${result.totalRows} employees (${result.errorCount} skipped).")
        onComplete(result)
      }.onFailure { err ->
        _actionMessage.emit(err.localizedMessage ?: "Bulk import failed")
      }
    }
  }

  fun clearBulkImportResult() {
    _bulkImportResult.value = null
  }

  fun refreshOperationalReport(
    unitIdFilter: String = _selectedHierarchyUnitId.value,
    departmentFilter: String = "",
  ) {
    val orgId = activeOrganizationId.value
    if (orgId.isBlank()) return
    val tasks = (tasksState.value as? UiState.Success)?.data.orEmpty()
    val users = (usersState.value as? UiState.Success)?.data.orEmpty()
    val wa = (whatsappMessagesState.value as? UiState.Success)?.data.orEmpty()
    viewModelScope.launch {
      val summary = repository.fetchOperationalReportSummary(
        organizationId = orgId,
        tasks = tasks,
        users = users,
        waMessages = wa,
        unitIdFilter = unitIdFilter,
        departmentFilter = departmentFilter,
      )
      _operationalReportState.value = summary
    }
  }

  fun loadPlatformOrganizations() {
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.workspace.fetchPlatformOrganizations()
      _isBusy.value = false
      res.onSuccess { list ->
        _platformOrganizations.value = list
      }.onFailure { err ->
        _actionMessage.emit(err.localizedMessage ?: "Failed to load customer organizations")
      }
    }
  }

  fun createPlatformOrganization(
    organizationName: String,
    orgType: OrgType,
    hierarchyTemplate: String,
    logoUrl: String,
    initialAdminEmail: String,
    initialAdminName: String,
    planTier: String,
    maxEmployees: Int,
    whatsappEnabled: Boolean,
    voiceAiEnabled: Boolean,
    onSuccess: () -> Unit = {},
  ) {
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.workspace.createPlatformOrganization(
        organizationName = organizationName,
        orgType = orgType,
        hierarchyTemplate = hierarchyTemplate,
        logoUrl = logoUrl,
        initialAdminEmail = initialAdminEmail,
        initialAdminName = initialAdminName,
        planTier = planTier,
        maxEmployees = maxEmployees,
        whatsappEnabled = whatsappEnabled,
        voiceAiEnabled = voiceAiEnabled,
      )
      _isBusy.value = false
      res.onSuccess { orgId ->
        loadPlatformOrganizations()
        refreshWorkspace()
        _actionMessage.emit("Customer organisation created ($orgId).")
        onSuccess()
      }.onFailure { err ->
        _actionMessage.emit(err.localizedMessage ?: "Failed to create customer organisation")
      }
    }
  }

  fun updatePlatformOrganization(
    orgId: String,
    status: String? = null,
    planTier: String? = null,
    maxEmployees: Int? = null,
    whatsappEnabled: Boolean? = null,
    voiceAiEnabled: Boolean? = null,
  ) {
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.workspace.updatePlatformOrganization(
        orgId = orgId,
        status = status,
        planTier = planTier,
        maxEmployees = maxEmployees,
        whatsappEnabled = whatsappEnabled,
        voiceAiEnabled = voiceAiEnabled,
      )
      _isBusy.value = false
      res.onSuccess {
        loadPlatformOrganizations()
        _actionMessage.emit("Organisation settings updated.")
      }.onFailure { err ->
        _actionMessage.emit(err.localizedMessage ?: "Failed to update organisation")
      }
    }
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
      organizationId = activeOrganizationId.value,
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
      repository.deleteRoutingRule(activeOrganizationId.value, ruleId)
    }

  fun saveAutomationSettings(
    autoAssignMode: Boolean,
    requireManagerVerification: Boolean,
  ) = runMutation("Automation settings saved") {
    repository.saveAutomationSettings(activeOrganizationId.value, autoAssignMode, requireManagerVerification)
  }

  fun processVoiceInput(
    audioFile: File?,
    transcriptOverride: String,
    languageCode: String,
    onReady: () -> Unit,
  ) {
    val orgId = activeOrganizationId.value
    viewModelScope.launch {
      _isBusy.value = true
      _voiceProcessingError.value = null
      val res = repository.processVoiceTask(orgId, audioFile, transcriptOverride, languageCode)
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

  fun processVoiceToTaskDraft(
    audioFile: File?,
    languageCode: String,
    onExtracted: (VoiceTaskDraftResult) -> Unit,
    onError: (String) -> Unit,
  ) {
    val orgId = activeOrganizationId.value
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.processVoiceTask(orgId, audioFile, "", languageCode)
      audioFile?.let { runCatching { it.delete() } }
      _isBusy.value = false
      res.onSuccess { draft ->
        onExtracted(draft)
      }.onFailure { err ->
        val msg = err.localizedMessage ?: "Voice recognition unavailable right now. Please type below."
        onError(msg)
      }
    }
  }

  fun refreshVoiceRouting(
    extraction: VoiceTaskExtraction,
    onUpdated: (RoutingRecommendation) -> Unit = {},
  ) {
    val orgId = activeOrganizationId.value
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.recomputeRouting(orgId, extraction)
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
    val orgId = activeOrganizationId.value
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.confirmVoiceTaskDraft(
        organizationId = orgId,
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
    val orgId = activeOrganizationId.value
    viewModelScope.launch {
      if (draftId.isNotBlank()) {
        runCatching { repository.cancelVoiceTaskDraft(orgId, draftId) }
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
