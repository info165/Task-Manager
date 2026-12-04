package com.example.ui.navigation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.filled.Apartment
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.R
import com.example.auth.AuthFeatureFlags
import com.example.auth.attemptAutoSignIn
import com.example.auth.signOut
import com.example.data.BackendPreferencesStore
import com.example.data.FunscholarRepository
import com.example.model.IntegrationSettingsDoc
import com.example.model.UiState
import com.example.model.UserProfile
import com.example.model.UserRole
import com.example.model.WhatsappConfig
import com.example.ui.components.ErrorBannerCard
import com.example.ui.components.PersistenceErrorBanner
import com.example.ui.components.SyncStatusPill
import com.example.ui.screens.AdminDashboardScreen
import com.example.ui.screens.CreateTaskScreen
import com.example.ui.screens.EmployeeDashboardScreen
import com.example.ui.screens.EmployeesScreen
import com.example.ui.screens.InviteMemberDialog
import com.example.ui.screens.LoginScreen
import com.example.ui.screens.OrganizationSwitcherDialog
import com.example.ui.screens.ReportsScreen
import com.example.ui.screens.RoutingRulesScreen
import com.example.ui.screens.TaskDetailScreen
import com.example.ui.screens.TasksScreen
import com.example.ui.screens.TeamsScreen
import com.example.ui.screens.VoiceTaskConfirmScreen
import com.example.ui.screens.WhatsappSettingsScreen
import com.example.ui.screens.WorkspaceOnboardingScreen
import com.example.viewmodel.FunscholarViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

object AppRoutes {
  const val ROUTE_HOME = "home"
  const val ROUTE_TASKS = "tasks"
  const val ROUTE_EMPLOYEES = "employees"
  const val ROUTE_TEAMS = "teams"
  const val ROUTE_REPORTS = "reports"
  const val ROUTE_SETTINGS = "settings"
  const val ROUTE_CREATE_TASK = "create_task"
  const val ROUTE_VOICE_CONFIRM = "voice_confirm"
  const val ROUTE_ROUTING_RULES = "routing_rules"
  const val ROUTE_TASK_DETAIL = "task_detail/{taskId}"

  fun taskDetail(taskId: String): String = "task_detail/$taskId"
}

private data class NavTab(
  val route: String,
  val label: String,
  val icon: ImageVector,
)

@Composable
fun AppContent() {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val credentialManager = remember(context) { CredentialManager.create(context) }

  var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
  var checkedAutoSignIn by remember {
    mutableStateOf(!AuthFeatureFlags.ENABLE_GOOGLE_SIGN_IN || Firebase.auth.currentUser != null)
  }
  var authErrorMessage by remember { mutableStateOf<String?>(null) }

  DisposableEffect(Unit) {
    val listener = FirebaseAuth.AuthStateListener { auth ->
      currentUser = auth.currentUser
    }
    Firebase.auth.addAuthStateListener(listener)
    onDispose { Firebase.auth.removeAuthStateListener(listener) }
  }

  LaunchedEffect(Unit) {
    if (AuthFeatureFlags.ENABLE_GOOGLE_SIGN_IN && Firebase.auth.currentUser == null) {
      attemptAutoSignIn(
        context = context,
        credentialManager = credentialManager,
        onAuthSuccess = {
          authErrorMessage = null
          currentUser = Firebase.auth.currentUser
          checkedAutoSignIn = true
        },
        onUnauthenticated = {
          checkedAutoSignIn = true
        },
        scope = scope,
      )
    }
  }

  val user = currentUser
  if (user == null) {
    if (!checkedAutoSignIn) {
      Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          CircularProgressIndicator()
          Text(
            text = "Task Manager",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
          )
        }
      }
    } else {
      LoginScreen(
        onAuthSuccess = {
          authErrorMessage = null
          currentUser = Firebase.auth.currentUser
        },
        initialError = authErrorMessage,
        onClearExternalError = { authErrorMessage = null },
      )
    }
  } else {
    val uid = user.uid
    key(uid) {
      AuthenticatedWorkspace(
        currentUserId = uid,
        onUnauthorized = { reason ->
          authErrorMessage = reason
          signOut(
            credentialManager = credentialManager,
            scope = scope,
            onSignOutComplete = { currentUser = null },
          )
        },
        onSignOutRequested = {
          authErrorMessage = null
          signOut(
            credentialManager = credentialManager,
            scope = scope,
            onSignOutComplete = { currentUser = null },
          )
        },
      )
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AuthenticatedWorkspace(
  currentUserId: String,
  onUnauthorized: (String) -> Unit,
  onSignOutRequested: () -> Unit,
) {
  val context = LocalContext.current
  val viewModel: FunscholarViewModel = viewModel(
    key = currentUserId,
    factory = viewModelFactory {
      initializer {
        val app = checkNotNull(this[APPLICATION_KEY]) { "APPLICATION_KEY missing" }
        val dbId = app.getString(R.string.firestore_database_id)
        val db = FirebaseFirestore.getInstance(dbId)
        val prefsStore = BackendPreferencesStore(app.applicationContext)
        FunscholarViewModel(
          repository = FunscholarRepository(db = db, backendPreferencesStore = prefsStore),
          currentUserId = currentUserId,
        )
      }
    },
  )

  val profileState by viewModel.currentUserState.collectAsStateWithLifecycle()
  val unauthorizedError by viewModel.unauthorizedError.collectAsStateWithLifecycle()
  val effectiveRole by viewModel.effectiveRole.collectAsStateWithLifecycle()
  val isWorkspaceLoading by viewModel.isWorkspaceLoading.collectAsStateWithLifecycle()
  val memberships by viewModel.memberships.collectAsStateWithLifecycle()
  val organizations by viewModel.organizations.collectAsStateWithLifecycle()
  val pendingInvitations by viewModel.pendingInvitations.collectAsStateWithLifecycle()
  val activeOrganizationId by viewModel.activeOrganizationId.collectAsStateWithLifecycle()
  val activeOrganization by viewModel.activeOrganization.collectAsStateWithLifecycle()
  val activeTenantRole by viewModel.activeTenantRole.collectAsStateWithLifecycle()
  val needsOrganizationSetup by viewModel.needsOrganizationSetup.collectAsStateWithLifecycle()
  val syncStatus by viewModel.syncStatus.collectAsStateWithLifecycle()
  val persistenceError by viewModel.persistenceError.collectAsStateWithLifecycle()
  val diagnosticsInfo by viewModel.diagnosticsInfo.collectAsStateWithLifecycle()

  LaunchedEffect(unauthorizedError) {
    val msg = unauthorizedError
    if (msg != null) {
      onUnauthorized(msg)
    }
  }
  val previewOverride by viewModel.previewRoleOverride.collectAsStateWithLifecycle()
  val usersState by viewModel.usersState.collectAsStateWithLifecycle()
  val teamsState by viewModel.teamsState.collectAsStateWithLifecycle()
  val tasksState by viewModel.tasksState.collectAsStateWithLifecycle()
  val assignmentsState by viewModel.assignmentsState.collectAsStateWithLifecycle()
  val eventsState by viewModel.taskEventsState.collectAsStateWithLifecycle()
  val waMessagesState by viewModel.whatsappMessagesState.collectAsStateWithLifecycle()
  val waConfigState by viewModel.whatsappConfigState.collectAsStateWithLifecycle()
  val departmentsState by viewModel.departmentsState.collectAsStateWithLifecycle()
  val routingRulesState by viewModel.routingRulesState.collectAsStateWithLifecycle()
  val integrationSettingsState by viewModel.integrationSettingsState.collectAsStateWithLifecycle()
  val voiceDraft by viewModel.voiceDraft.collectAsStateWithLifecycle()
  val voiceProcessingError by viewModel.voiceProcessingError.collectAsStateWithLifecycle()
  val integrationHealth by viewModel.integrationHealth.collectAsStateWithLifecycle()
  val lastTestDispatch by viewModel.lastTestDispatch.collectAsStateWithLifecycle()
  val whatsappIntegrationError by viewModel.whatsappIntegrationError.collectAsStateWithLifecycle()
  val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()

  var showOrgSwitcherDialog by remember { mutableStateOf(false) }
  var showInviteDialog by remember { mutableStateOf(false) }

  val snackbarHostState = remember { SnackbarHostState() }
  LaunchedEffect(Unit) {
    viewModel.actionMessage.collect { msg ->
      snackbarHostState.showSnackbar(msg)
    }
  }

  val navController = rememberNavController()
  val backStackEntry by navController.currentBackStackEntryAsState()
  val currentRoute = backStackEntry?.destination?.route ?: AppRoutes.ROUTE_HOME
  var tasksInitialFilter by remember { mutableStateOf("ALL") }

  val profile = (profileState as? UiState.Success)?.data
  val users = (usersState as? UiState.Success)?.data ?: emptyList()
  val teams = (teamsState as? UiState.Success)?.data ?: emptyList()
  val tasks = (tasksState as? UiState.Success)?.data ?: emptyList()
  val assignments = (assignmentsState as? UiState.Success)?.data ?: emptyList()
  val events = (eventsState as? UiState.Success)?.data ?: emptyList()
  val waMessages = (waMessagesState as? UiState.Success)?.data ?: emptyList()
  val waConfig = (waConfigState as? UiState.Success)?.data ?: WhatsappConfig()
  val departments = (departmentsState as? UiState.Success)?.data ?: FunscholarRepository.DEFAULT_DEPARTMENTS
  val routingRules = (routingRulesState as? UiState.Success)?.data ?: emptyList()
  val integrationSettings = (integrationSettingsState as? UiState.Success)?.data ?: IntegrationSettingsDoc()

  val navTabs = remember(effectiveRole) {
    when (effectiveRole) {
      UserRole.ADMIN -> listOf(
        NavTab(AppRoutes.ROUTE_HOME, "Dashboard", Icons.Default.Dashboard),
        NavTab(AppRoutes.ROUTE_TASKS, "Tasks", Icons.AutoMirrored.Filled.Assignment),
        NavTab(AppRoutes.ROUTE_EMPLOYEES, "Staff", Icons.Default.Badge),
        NavTab(AppRoutes.ROUTE_REPORTS, "Reports", Icons.Default.Assessment),
        NavTab(AppRoutes.ROUTE_SETTINGS, "WhatsApp", Icons.Default.Settings),
      )
      UserRole.MANAGER -> listOf(
        NavTab(AppRoutes.ROUTE_HOME, "Dashboard", Icons.Default.Dashboard),
        NavTab(AppRoutes.ROUTE_TASKS, "Tasks", Icons.AutoMirrored.Filled.Assignment),
        NavTab(AppRoutes.ROUTE_TEAMS, "Teams", Icons.Default.Groups),
        NavTab(AppRoutes.ROUTE_REPORTS, "Reports", Icons.Default.Assessment),
        NavTab(AppRoutes.ROUTE_SETTINGS, "Settings", Icons.Default.Settings),
      )
      UserRole.EMPLOYEE -> listOf(
        NavTab(AppRoutes.ROUTE_HOME, "My Hub", Icons.Default.Dashboard),
        NavTab(AppRoutes.ROUTE_TASKS, "Tasks", Icons.AutoMirrored.Filled.Assignment),
        NavTab(AppRoutes.ROUTE_SETTINGS, "Profile", Icons.Default.Settings),
      )
    }
  }

  val showChromeBar = currentRoute != AppRoutes.ROUTE_CREATE_TASK &&
    currentRoute != AppRoutes.ROUTE_VOICE_CONFIRM &&
    currentRoute != AppRoutes.ROUTE_ROUTING_RULES &&
    !currentRoute.startsWith("task_detail/")

  val waitingForWorkspace = profile == null ||
    (isWorkspaceLoading && memberships.isEmpty() && activeOrganizationId.isBlank())

  if (unauthorizedError != null || (profileState is UiState.Loading && profile == null) || (profileState is UiState.Success && waitingForWorkspace)) {
    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
      Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CircularProgressIndicator()
        Text("Loading Task Manager...", style = MaterialTheme.typography.bodyMedium)
      }
    }
    return
  }

  if (profileState is UiState.Error && profile == null) {
    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize().padding(24.dp)) {
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        ErrorBannerCard((profileState as UiState.Error).message)
        Spacer(modifier = Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
          Button(onClick = { viewModel.retryProfileInitialization() }) {
            Text("Retry")
          }
          OutlinedButton(onClick = onSignOutRequested) {
            Text("Sign out")
          }
        }
      }
    }
    return
  }

  val activeProfile = profile ?: UserProfile(id = currentUserId, userId = currentUserId)

  if (needsOrganizationSetup) {
    Box(modifier = Modifier.fillMaxSize()) {
      WorkspaceOnboardingScreen(
        profile = activeProfile,
        pendingInvitations = pendingInvitations,
        isBusy = isBusy,
        onCreateOrganization = { orgName, ownerName, wa ->
          viewModel.createOrganization(orgName, ownerName, wa)
        },
        onAcceptInvitation = { inv ->
          viewModel.acceptInvitation(inv)
        },
        onRefreshInvitations = viewModel::refreshWorkspace,
        onSignOut = onSignOutRequested,
      )
      if (persistenceError != null) {
        PersistenceErrorBanner(
          message = persistenceError!!,
          onDismiss = viewModel::clearPersistenceError,
          modifier = Modifier
            .align(Alignment.TopCenter)
            .padding(16.dp),
        )
      }
      SnackbarHost(
        hostState = snackbarHostState,
        modifier = Modifier.align(Alignment.BottomCenter),
      )
    }
    return
  }

  BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    val useNavRail = maxWidth >= 720.dp

    Row(modifier = Modifier.fillMaxSize()) {
      if (useNavRail && showChromeBar) {
        NavigationRail(
          containerColor = MaterialTheme.colorScheme.surface,
        ) {
          navTabs.forEach { tab ->
            NavigationRailItem(
              selected = currentRoute == tab.route,
              onClick = {
                navController.navigate(tab.route) {
                  popUpTo(AppRoutes.ROUTE_HOME) { saveState = true }
                  launchSingleTop = true
                  restoreState = true
                }
              },
              icon = { Icon(tab.icon, contentDescription = tab.label) },
              label = { Text(tab.label) },
              modifier = Modifier.testTag("nav_rail_${tab.route}"),
            )
          }
        }
      }

      Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
          if (showChromeBar) {
            val activeOrgLabel = activeOrganization?.name?.ifBlank { activeOrganizationId }
              ?: activeOrganizationId.ifBlank { "Workspace" }
            TopAppBar(
              title = {
                Column(
                  modifier = Modifier
                    .clickable { showOrgSwitcherDialog = true }
                    .padding(vertical = 4.dp)
                    .testTag("topbar_org_switcher"),
                ) {
                  Text(
                    text = "Task Manager",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                      imageVector = Icons.Default.Apartment,
                      contentDescription = "Active organization",
                      tint = MaterialTheme.colorScheme.onSurfaceVariant,
                      modifier = Modifier.size(13.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                      text = activeOrgLabel,
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                    Icon(
                      imageVector = Icons.Default.ArrowDropDown,
                      contentDescription = "Switch organization",
                      tint = MaterialTheme.colorScheme.onSurfaceVariant,
                      modifier = Modifier.size(16.dp),
                    )
                  }
                }
              },
              colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface,
                titleContentColor = MaterialTheme.colorScheme.primary,
              ),
              actions = {
                SyncStatusPill(
                  syncStatus = syncStatus,
                  modifier = Modifier.padding(end = 4.dp),
                )
                if (effectiveRole == UserRole.ADMIN) {
                  IconButton(onClick = { navController.navigate(AppRoutes.ROUTE_TEAMS) }) {
                    Icon(Icons.Default.Groups, contentDescription = "Teams Management")
                  }
                }
              },
            )
          }
        },
        bottomBar = {
          if (!useNavRail && showChromeBar) {
            NavigationBar(
              containerColor = MaterialTheme.colorScheme.surface,
            ) {
              navTabs.forEach { tab ->
                NavigationBarItem(
                  selected = currentRoute == tab.route,
                  onClick = {
                    navController.navigate(tab.route) {
                      popUpTo(AppRoutes.ROUTE_HOME) { saveState = true }
                      launchSingleTop = true
                      restoreState = true
                    }
                  },
                  icon = { Icon(tab.icon, contentDescription = tab.label) },
                  label = { Text(tab.label) },
                  modifier = Modifier.testTag("nav_bar_${tab.route}"),
                )
              }
            }
          }
        },
        modifier = Modifier.weight(1f),
      ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
          if (persistenceError != null) {
            PersistenceErrorBanner(
              message = persistenceError!!,
              onDismiss = viewModel::clearPersistenceError,
              modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
          }

          // Surface any stream error cleanly without crashing
          val firstStreamError = listOfNotNull(
            (tasksState as? UiState.Error)?.message,
            (assignmentsState as? UiState.Error)?.message,
          ).firstOrNull()
          if (firstStreamError != null) {
            Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
              ErrorBannerCard(message = firstStreamError)
            }
          }

          NavHost(
            navController = navController,
            startDestination = AppRoutes.ROUTE_HOME,
            modifier = Modifier.fillMaxSize(),
          ) {
            composable(AppRoutes.ROUTE_HOME) {
              if (effectiveRole == UserRole.EMPLOYEE) {
                val empMetrics = remember(assignments, currentUserId) {
                  viewModel.computeEmployeeMetrics(assignments)
                }
                EmployeeDashboardScreen(
                  profile = activeProfile,
                  metrics = empMetrics,
                  assignments = assignments,
                  currentUserId = currentUserId,
                  onOpenTaskDetail = { taskId ->
                    navController.navigate(AppRoutes.taskDetail(taskId))
                  },
                  organizationName = activeOrganization?.name.orEmpty(),
                )
              } else {
                val adminMetrics = remember(users, teams, tasks, assignments) {
                  viewModel.computeAdminMetrics(users, teams, tasks, assignments)
                }
                AdminDashboardScreen(
                  profile = activeProfile,
                  effectiveRole = effectiveRole,
                  metrics = adminMetrics,
                  tasks = tasks,
                  assignments = assignments,
                  users = users,
                  teams = teams,
                  onCreateTask = { navController.navigate(AppRoutes.ROUTE_CREATE_TASK) },
                  onOpenTaskDetail = { taskId ->
                    navController.navigate(AppRoutes.taskDetail(taskId))
                  },
                  onOpenEmployees = { navController.navigate(AppRoutes.ROUTE_EMPLOYEES) },
                  onOpenTeams = { navController.navigate(AppRoutes.ROUTE_TEAMS) },
                  onOpenReports = { navController.navigate(AppRoutes.ROUTE_REPORTS) },
                  onOpenWhatsappSettings = { navController.navigate(AppRoutes.ROUTE_SETTINGS) },
                  onOpenTasksFiltered = { filterKey ->
                    tasksInitialFilter = filterKey
                    navController.navigate(AppRoutes.ROUTE_TASKS)
                  },
                  whatsappConfig = waConfig,
                  isBusy = isBusy,
                  voiceProcessingError = voiceProcessingError,
                  onProcessVoiceInput = { file, transcriptOverride, langCode ->
                    viewModel.processVoiceInput(file, transcriptOverride, langCode) {
                      navController.navigate(AppRoutes.ROUTE_VOICE_CONFIRM)
                    }
                  },
                  onClearVoiceError = viewModel::clearVoiceProcessingError,
                  onOpenRoutingRules = { navController.navigate(AppRoutes.ROUTE_ROUTING_RULES) },
                  organizationName = activeOrganization?.name.orEmpty(),
                  tenantRole = activeTenantRole,
                )
              }
            }

            composable(AppRoutes.ROUTE_TASKS) {
              TasksScreen(
                tasks = tasks,
                departments = departments,
                effectiveRole = effectiveRole,
                initialFilterKey = tasksInitialFilter,
                onCreateTask = { navController.navigate(AppRoutes.ROUTE_CREATE_TASK) },
                onOpenTaskDetail = { taskId ->
                  navController.navigate(AppRoutes.taskDetail(taskId))
                },
              )
            }

            composable(AppRoutes.ROUTE_EMPLOYEES) {
              EmployeesScreen(
                users = users,
                departments = departments,
                effectiveRole = effectiveRole,
                isBusy = isBusy,
                onSaveEmployee = { existingId, name, email, mobile, wa, dept, role, mgrId, mgrName, active, teamIds, empCode, desig, skills, avail, lang, consent, onDone ->
                  viewModel.saveEmployee(
                    existingId = existingId,
                    name = name,
                    email = email,
                    mobileRaw = mobile,
                    whatsappRaw = wa,
                    department = dept,
                    role = role,
                    reportingManagerId = mgrId,
                    reportingManagerName = mgrName,
                    active = active,
                    teamIds = teamIds,
                    onSuccess = onDone,
                    employeeCode = empCode,
                    designation = desig,
                    skills = skills,
                    availabilityStatus = avail,
                    preferredLanguage = lang,
                    whatsappNotificationConsent = consent,
                  )
                },
                onToggleActive = { uid, active -> viewModel.toggleEmployeeActive(uid, active) },
                onAddDepartment = { newDept, onDone -> viewModel.addDepartment(departments, newDept, onDone) },
              )
            }

            composable(AppRoutes.ROUTE_TEAMS) {
              TeamsScreen(
                teams = teams,
                users = users,
                departments = departments,
                effectiveRole = effectiveRole,
                isBusy = isBusy,
                onSaveTeam = { existingId, name, dept, leader, members, onDone ->
                  viewModel.saveTeam(existingId, name, dept, leader, members, onDone)
                },
              )
            }

            composable(AppRoutes.ROUTE_REPORTS) {
              ReportsScreen(
                users = users,
                teams = teams,
                assignments = assignments,
                computeEmployeePerformance = viewModel::computeEmployeePerformance,
                computeTeamPerformance = viewModel::computeTeamPerformance,
                filterAssignmentsByRange = viewModel::filterAssignmentsByRange,
                onOpenTaskDetail = { taskId ->
                  navController.navigate(AppRoutes.taskDetail(taskId))
                },
              )
            }

            composable(AppRoutes.ROUTE_SETTINGS) {
              val dbId = remember(context) { context.getString(R.string.firestore_database_id) }
              WhatsappSettingsScreen(
                profile = activeProfile,
                previewRoleOverride = previewOverride,
                config = waConfig,
                messages = waMessages,
                isBusy = isBusy,
                onSetPreviewRole = viewModel::setAdminPreviewRole,
                onSaveOwnProfile = { name, mobile, wa, notif, token ->
                  viewModel.updateOwnContactAndNotifications(name, mobile, wa, notif, token)
                },
                onSaveWhatsappConfig = { phone, backendUrl, webhook, auto ->
                  viewModel.saveWhatsappConfig(phone, backendUrl, webhook, auto)
                },
                onCheckBackendHealth = viewModel::checkWhatsappBackendHealth,
                onSendTestMessage = viewModel::sendWhatsappTestMessage,
                onSignOut = onSignOutRequested,
                integrationSettings = integrationSettings,
                integrationHealth = integrationHealth,
                lastTestDispatch = lastTestDispatch,
                integrationError = whatsappIntegrationError,
                activeOrganization = activeOrganization,
                activeOrganizationId = activeOrganizationId,
                activeTenantRole = activeTenantRole,
                organizationCount = organizations.size,
                syncStatus = syncStatus,
                firestoreDatabaseId = dbId,
                diagnosticsInfo = diagnosticsInfo,
                onOpenOrgSwitcher = { showOrgSwitcherDialog = true },
                onOpenInviteMember = { showInviteDialog = true },
                onRunFirestoreDiagnostics = { viewModel.runFirestoreDiagnostics(dbId) },
                onMigrateLegacyData = viewModel::migrateLegacyData,
              )
            }

            composable(AppRoutes.ROUTE_ROUTING_RULES) {
              RoutingRulesScreen(
                rules = routingRules,
                users = users,
                departments = departments,
                integrationSettings = integrationSettings,
                effectiveRole = effectiveRole,
                isBusy = isBusy,
                onNavigateBack = { navController.popBackStack() },
                onSaveAutomationSettings = viewModel::saveAutomationSettings,
                onSaveRule = { existingId, name, dept, desig, skills, prefIds, prio, autoAssign, maxTasks, sameDept, availOnly, active, onDone ->
                  viewModel.saveRoutingRule(
                    existingId = existingId,
                    name = name,
                    department = dept,
                    requiredDesignation = desig,
                    requiredSkills = skills,
                    preferredEmployeeIds = prefIds,
                    priority = prio,
                    autoAssignEnabled = autoAssign,
                    maxOpenTasksThreshold = maxTasks,
                    preferSameDepartment = sameDept,
                    preferAvailableOnly = availOnly,
                    active = active,
                    onSuccess = onDone,
                  )
                },
                onDeleteRule = viewModel::deleteRoutingRule,
              )
            }

            composable(AppRoutes.ROUTE_VOICE_CONFIRM) {
              VoiceTaskConfirmScreen(
                draft = voiceDraft,
                users = users,
                teams = teams,
                departments = departments,
                whatsappConfig = waConfig,
                isBusy = isBusy,
                onRecomputeRouting = viewModel::refreshVoiceRouting,
                onConfirmAndAssign = { draftId, title, desc, instr, dept, desig, skills, loc, evReq, prio, deadlineIso, empIds, teamId, teamName, transcript, autoWa ->
                  viewModel.confirmVoiceDraft(
                    draftId = draftId,
                    title = title,
                    description = desc,
                    additionalInstructions = instr,
                    department = dept,
                    requiredDesignation = desig,
                    requiredSkills = skills,
                    location = loc,
                    completionEvidenceRequired = evReq,
                    priority = prio,
                    deadlineIso = deadlineIso,
                    assignedEmployeeIds = empIds,
                    teamId = teamId,
                    teamName = teamName,
                    transcript = transcript,
                    autoSendWhatsapp = autoWa,
                    onSuccess = { taskCode ->
                      navController.navigate(AppRoutes.taskDetail(taskCode)) {
                        popUpTo(AppRoutes.ROUTE_HOME)
                      }
                    },
                  )
                },
                onCancelDraft = { draftId ->
                  viewModel.cancelVoiceDraft(draftId) {
                    navController.popBackStack()
                  }
                },
              )
            }

            composable(AppRoutes.ROUTE_CREATE_TASK) {
              CreateTaskScreen(
                users = users,
                teams = teams,
                departments = departments,
                isBusy = isBusy,
                onUploadAttachment = { uri, onUploaded ->
                  viewModel.uploadFile(uri, "task_attachments", context.contentResolver, onUploaded)
                },
                onCreateTask = { title, desc, instr, dept, prio, deadline, assignees, team, attachments ->
                  viewModel.createTask(
                    title = title,
                    description = desc,
                    additionalInstructions = instr,
                    department = dept,
                    priority = prio,
                    deadlineAtMillis = deadline,
                    assignees = assignees,
                    team = team,
                    attachmentLinks = attachments,
                    onSuccess = { navController.popBackStack() },
                  )
                },
                onNavigateBack = { navController.popBackStack() },
                whatsappConfig = waConfig,
              )
            }

            composable(
              route = AppRoutes.ROUTE_TASK_DETAIL,
              arguments = listOf(navArgument("taskId") { type = NavType.StringType }),
            ) { entry ->
              val taskId = entry.arguments?.getString("taskId") ?: ""
              val task = remember(tasks, taskId) { tasks.firstOrNull { it.id == taskId } }
              val taskAssignments = remember(assignments, taskId) {
                assignments.filter { it.taskId == taskId }
              }
              val taskEvents = remember(events, taskId) {
                events.filter { it.taskId == taskId }
              }

              TaskDetailScreen(
                task = task,
                assignments = taskAssignments,
                events = taskEvents,
                allUsers = users,
                currentUserId = currentUserId,
                effectiveRole = effectiveRole,
                isBusy = isBusy,
                onNavigateBack = { navController.popBackStack() },
                onUpdateAssignment = viewModel::updateAssignmentProgress,
                onReviewAssignment = viewModel::reviewAssignment,
                onSendReminder = viewModel::sendReminderMock,
                onUpdatePriorityAndDeadline = viewModel::updateTaskPriorityAndDeadline,
                onReassignEmployee = viewModel::reassignTask,
                onAddComment = viewModel::addTaskComment,
                onUploadEvidence = { uri, onUploaded ->
                  viewModel.uploadFile(uri, "task_evidence", context.contentResolver, onUploaded)
                },
                isBackendConfigured = waConfig.backendServiceUrl.isNotBlank() &&
                  (integrationHealth?.providerMode == "LIVE" || waConfig.mode == "LIVE"),
              )
            }
          }
        }
      }
    }
  }

  if (showOrgSwitcherDialog) {
    OrganizationSwitcherDialog(
      organizations = organizations,
      memberships = memberships,
      activeOrganizationId = activeOrganizationId,
      profile = activeProfile,
      isBusy = isBusy,
      onSelectOrganization = { orgId -> viewModel.switchOrganization(orgId) },
      onCreateOrganization = { orgName, ownerName, wa ->
        viewModel.createOrganization(orgName, ownerName, wa)
      },
      onDismiss = { showOrgSwitcherDialog = false },
    )
  }

  if (showInviteDialog) {
    InviteMemberDialog(
      organizationName = activeOrganization?.name?.ifBlank { activeOrganizationId } ?: "Workspace",
      departments = departments,
      isBusy = isBusy,
      onSendInvite = { email, name, wa, role, dept ->
        viewModel.inviteMember(
          inviteEmail = email,
          inviteName = name,
          whatsappNumber = wa,
          role = role,
          department = dept,
          onSuccess = { showInviteDialog = false },
        )
      },
      onDismiss = { showInviteDialog = false },
    )
  }
}
