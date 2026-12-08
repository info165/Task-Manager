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
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.filled.Apartment
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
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
import com.example.model.TaskStatus
import com.example.model.UiState
import com.example.model.UserProfile
import com.example.model.UserRole
import com.example.model.WhatsappConfig
import com.example.ui.components.ErrorBannerCard
import com.example.ui.components.PersistenceErrorBanner
import com.example.ui.screens.AdminDashboardScreen
import com.example.ui.screens.CreateTaskScreen
import com.example.ui.screens.EmployeeDashboardScreen
import com.example.ui.screens.EmployeesScreen
import com.example.ui.screens.InviteMemberDialog
import com.example.ui.screens.LoginScreen
import com.example.ui.screens.OnboardingWizardScreen
import com.example.ui.screens.OrgHierarchyScreen
import com.example.ui.screens.OrganizationSwitcherDialog
import com.example.ui.screens.PeopleHubScreen
import com.example.ui.screens.PlatformAdminScreen
import com.example.ui.screens.ReportsScreen
import com.example.ui.screens.RoutingRulesScreen
import com.example.ui.screens.TaskDetailScreen
import com.example.ui.screens.TasksScreen
import com.example.ui.screens.TeamsScreen
import com.example.ui.screens.VoiceTaskConfirmScreen
import com.example.ui.screens.WhatsappSettingsScreen
import com.example.ui.screens.WorkspaceOnboardingScreen
import com.example.ui.theme.CorporateBlue
import com.example.ui.theme.CorporateBlueContainer
import com.example.ui.theme.StatusOverdue
import com.example.viewmodel.FunscholarViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

object AppRoutes {
  const val ROUTE_HOME = "home"
  const val ROUTE_TASKS = "tasks"
  const val ROUTE_PEOPLE = "people"
  const val ROUTE_EMPLOYEES = "employees"
  const val ROUTE_TEAMS = "teams"
  const val ROUTE_REPORTS = "reports"
  const val ROUTE_SETTINGS = "settings"
  const val ROUTE_CREATE_TASK = "create_task"
  const val ROUTE_VOICE_CONFIRM = "voice_confirm"
  const val ROUTE_ROUTING_RULES = "routing_rules"
  const val ROUTE_HIERARCHY = "org_hierarchy"
  const val ROUTE_ONBOARDING_WIZARD = "onboarding_wizard"
  const val ROUTE_PLATFORM_ADMIN = "platform_admin"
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
  val filteredUsersState by viewModel.filteredUsersState.collectAsStateWithLifecycle()
  val teamsState by viewModel.teamsState.collectAsStateWithLifecycle()
  val tasksState by viewModel.tasksState.collectAsStateWithLifecycle()
  val filteredTasksState by viewModel.filteredTasksState.collectAsStateWithLifecycle()
  val assignmentsState by viewModel.assignmentsState.collectAsStateWithLifecycle()
  val eventsState by viewModel.taskEventsState.collectAsStateWithLifecycle()
  val waMessagesState by viewModel.whatsappMessagesState.collectAsStateWithLifecycle()
  val waConfigState by viewModel.whatsappConfigState.collectAsStateWithLifecycle()
  val departmentsState by viewModel.departmentsState.collectAsStateWithLifecycle()
  val departmentRecordsState by viewModel.departmentRecordsState.collectAsStateWithLifecycle()
  val orgUnitsState by viewModel.orgUnitsState.collectAsStateWithLifecycle()
  val selectedHierarchyUnitId by viewModel.selectedHierarchyUnitId.collectAsStateWithLifecycle()
  val hierarchyTemplates by viewModel.hierarchyTemplates.collectAsStateWithLifecycle()
  val operationalReportState by viewModel.operationalReportState.collectAsStateWithLifecycle()
  val platformOrganizations by viewModel.platformOrganizations.collectAsStateWithLifecycle()
  val bulkImportResult by viewModel.bulkImportResult.collectAsStateWithLifecycle()
  val routingRulesState by viewModel.routingRulesState.collectAsStateWithLifecycle()
  val integrationSettingsState by viewModel.integrationSettingsState.collectAsStateWithLifecycle()
  val voiceDraft by viewModel.voiceDraft.collectAsStateWithLifecycle()
  val integrationHealth by viewModel.integrationHealth.collectAsStateWithLifecycle()
  val lastTestDispatch by viewModel.lastTestDispatch.collectAsStateWithLifecycle()
  val whatsappIntegrationError by viewModel.whatsappIntegrationError.collectAsStateWithLifecycle()
  val lastTaskCreationOutcome by viewModel.lastTaskCreationOutcome.collectAsStateWithLifecycle()
  val darkModeEnabled by viewModel.darkModeEnabled.collectAsStateWithLifecycle()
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
  val filteredUsers = (filteredUsersState as? UiState.Success)?.data ?: users
  val teams = (teamsState as? UiState.Success)?.data ?: emptyList()
  val tasks = (tasksState as? UiState.Success)?.data ?: emptyList()
  val filteredTasks = (filteredTasksState as? UiState.Success)?.data ?: tasks
  val assignments = (assignmentsState as? UiState.Success)?.data ?: emptyList()
  val events = (eventsState as? UiState.Success)?.data ?: emptyList()
  val waMessages = (waMessagesState as? UiState.Success)?.data ?: emptyList()
  val waConfig = (waConfigState as? UiState.Success)?.data ?: WhatsappConfig()
  val departments = (departmentsState as? UiState.Success)?.data ?: FunscholarRepository.DEFAULT_DEPARTMENTS
  val departmentRecords = (departmentRecordsState as? UiState.Success)?.data ?: emptyList()
  val orgUnits = (orgUnitsState as? UiState.Success)?.data ?: emptyList()
  val routingRules = (routingRulesState as? UiState.Success)?.data ?: emptyList()
  val integrationSettings = (integrationSettingsState as? UiState.Success)?.data ?: IntegrationSettingsDoc()

  val navTabs = remember(effectiveRole) {
    when (effectiveRole) {
      UserRole.ADMIN, UserRole.MANAGER -> listOf(
        NavTab(AppRoutes.ROUTE_HOME, "Home", Icons.Rounded.Home),
        NavTab(AppRoutes.ROUTE_TASKS, "Tasks", Icons.AutoMirrored.Rounded.Assignment),
        NavTab(AppRoutes.ROUTE_PEOPLE, "People", Icons.Rounded.Groups),
        NavTab(AppRoutes.ROUTE_REPORTS, "Reports", Icons.Rounded.Assessment),
        NavTab(AppRoutes.ROUTE_SETTINGS, "Settings", Icons.Rounded.Settings),
      )
      UserRole.EMPLOYEE -> listOf(
        NavTab(AppRoutes.ROUTE_HOME, "Home", Icons.Rounded.Home),
        NavTab(AppRoutes.ROUTE_TASKS, "Tasks", Icons.AutoMirrored.Rounded.Assignment),
        NavTab(AppRoutes.ROUTE_SETTINGS, "Settings", Icons.Rounded.Settings),
      )
    }
  }

  val showChromeBar = currentRoute != AppRoutes.ROUTE_CREATE_TASK &&
    currentRoute != AppRoutes.ROUTE_VOICE_CONFIRM &&
    currentRoute != AppRoutes.ROUTE_ROUTING_RULES &&
    currentRoute != AppRoutes.ROUTE_HIERARCHY &&
    currentRoute != AppRoutes.ROUTE_ONBOARDING_WIZARD &&
    currentRoute != AppRoutes.ROUTE_PLATFORM_ADMIN &&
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

  val alertCount = remember(tasks, assignments, effectiveRole, currentUserId) {
    if (effectiveRole == UserRole.EMPLOYEE) {
      assignments.count {
        it.employeeId == currentUserId &&
          (it.isOverdue() || it.statusEnum == TaskStatus.ASSIGNED)
      }
    } else {
      tasks.count { it.isOverdue() }
    }
  }

  BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    val useNavRail = maxWidth >= 720.dp

    Row(modifier = Modifier.fillMaxSize()) {
      if (useNavRail && showChromeBar) {
        NavigationRail(
          containerColor = MaterialTheme.colorScheme.surface,
          contentColor = MaterialTheme.colorScheme.onSurface,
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
              colors = NavigationRailItemDefaults.colors(
                selectedIconColor = CorporateBlue,
                selectedTextColor = CorporateBlue,
                indicatorColor = CorporateBlueContainer,
                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
              ),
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
            val canSwitchOrg = organizations.size > 1 || activeTenantRole.isOrgAdmin
            Column {
              TopAppBar(
                title = {
                  Column(
                    modifier = Modifier
                      .let { m ->
                        if (canSwitchOrg) m.clickable { showOrgSwitcherDialog = true } else m
                      }
                      .padding(vertical = 2.dp)
                      .testTag("topbar_org_switcher"),
                  ) {
                    Text(
                      text = "Task Manager",
                      style = MaterialTheme.typography.titleMedium,
                      fontWeight = FontWeight.Bold,
                      color = MaterialTheme.colorScheme.onSurface,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                      Icon(
                        imageVector = Icons.Default.Apartment,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(12.dp),
                      )
                      Spacer(Modifier.width(4.dp))
                      Text(
                        text = activeOrgLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                      )
                      if (canSwitchOrg) {
                        Icon(
                          imageVector = Icons.Default.ArrowDropDown,
                          contentDescription = "Switch organization",
                          tint = MaterialTheme.colorScheme.onSurfaceVariant,
                          modifier = Modifier.size(15.dp),
                        )
                      }
                    }
                  }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                  containerColor = MaterialTheme.colorScheme.surface,
                  titleContentColor = MaterialTheme.colorScheme.onSurface,
                ),
                actions = {
                  IconButton(
                    onClick = {
                      tasksInitialFilter = if (alertCount > 0) "OVERDUE" else "ALL"
                      navController.navigate(AppRoutes.ROUTE_TASKS) {
                        popUpTo(AppRoutes.ROUTE_HOME) { saveState = true }
                        launchSingleTop = true
                      }
                    },
                    modifier = Modifier.testTag("topbar_notifications_button"),
                  ) {
                    if (alertCount > 0) {
                      BadgedBox(
                        badge = {
                          Badge(
                            containerColor = StatusOverdue,
                            contentColor = Color.White,
                          ) {
                            Text(if (alertCount > 99) "99+" else alertCount.toString())
                          }
                        },
                      ) {
                        Icon(
                          imageVector = Icons.Outlined.Notifications,
                          contentDescription = "Overdue & alerts",
                          tint = MaterialTheme.colorScheme.onSurface,
                        )
                      }
                    } else {
                      Icon(
                        imageVector = Icons.Outlined.Notifications,
                        contentDescription = "Notifications",
                        tint = MaterialTheme.colorScheme.onSurface,
                      )
                    }
                  }
                  IconButton(
                    onClick = {
                      navController.navigate(AppRoutes.ROUTE_SETTINGS) {
                        popUpTo(AppRoutes.ROUTE_HOME) { saveState = true }
                        launchSingleTop = true
                      }
                    },
                    modifier = Modifier.testTag("topbar_profile_button"),
                  ) {
                    Icon(
                      imageVector = Icons.Outlined.Person,
                      contentDescription = "Profile & Settings",
                      tint = MaterialTheme.colorScheme.onSurface,
                    )
                  }
                },
              )
              HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
            }
          }
        },
        bottomBar = {
          if (!useNavRail && showChromeBar) {
            Column {
              HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
              NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                tonalElevation = 0.dp,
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
                    label = {
                      Text(
                        text = tab.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                      )
                    },
                    colors = NavigationBarItemDefaults.colors(
                      selectedIconColor = CorporateBlue,
                      selectedTextColor = CorporateBlue,
                      indicatorColor = CorporateBlueContainer,
                      unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                      unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                    modifier = Modifier.testTag("nav_bar_${tab.route}"),
                  )
                }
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
                EmployeeDashboardScreen(
                  profile = activeProfile,
                  assignments = assignments,
                  currentUserId = currentUserId,
                  onOpenTaskDetail = { taskId ->
                    navController.navigate(AppRoutes.taskDetail(taskId))
                  },
                  onOpenTasksFiltered = { filterKey ->
                    tasksInitialFilter = filterKey
                    navController.navigate(AppRoutes.ROUTE_TASKS)
                  },
                  isBusy = isBusy,
                  onQuickUpdateAssignment = { a, status ->
                    viewModel.updateAssignmentProgress(a, status, a.employeeRemarks, a.evidenceLinks, 1)
                  },
                )
              } else {
                AdminDashboardScreen(
                  profile = activeProfile,
                  effectiveRole = effectiveRole,
                  tasks = filteredTasks,
                  assignments = assignments,
                  onCreateTask = { navController.navigate(AppRoutes.ROUTE_CREATE_TASK) },
                  onOpenTaskDetail = { taskId ->
                    navController.navigate(AppRoutes.taskDetail(taskId))
                  },
                  onOpenTasksFiltered = { filterKey ->
                    tasksInitialFilter = filterKey
                    navController.navigate(AppRoutes.ROUTE_TASKS)
                  },
                  organizationName = activeOrganization?.name.orEmpty(),
                  tenantRole = activeTenantRole,
                  orgUnits = orgUnits,
                  selectedUnitId = selectedHierarchyUnitId,
                  onSelectUnitId = viewModel::setSelectedHierarchyUnit,
                )
              }
            }

            composable(AppRoutes.ROUTE_TASKS) {
              TasksScreen(
                tasks = filteredTasks,
                assignments = assignments,
                departments = departments,
                effectiveRole = effectiveRole,
                initialFilterKey = tasksInitialFilter,
                onCreateTask = { navController.navigate(AppRoutes.ROUTE_CREATE_TASK) },
                onOpenTaskDetail = { taskId ->
                  navController.navigate(AppRoutes.taskDetail(taskId))
                },
                orgUnits = orgUnits,
                selectedUnitId = selectedHierarchyUnitId,
                onSelectUnitId = viewModel::setSelectedHierarchyUnit,
              )
            }

            composable(AppRoutes.ROUTE_PEOPLE) {
              PeopleHubScreen(
                users = users,
                teams = teams,
                departments = departments,
                departmentRecords = departmentRecords,
                orgUnits = orgUnits,
                effectiveRole = effectiveRole,
                activeTenantRole = activeTenantRole,
                isBusy = isBusy,
                onSaveEmployeeEnterprise = { existingId, name, email, mobile, wa, dept, role, mgrId, mgrName, active, teamIds, empCode, desig, skills, avail, lang, consent, tRole, unit, extraDepts, opLoc, onDone ->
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
                    tenantRoleOverride = tRole,
                    primaryUnit = unit,
                    additionalDepartmentIds = extraDepts,
                    operationalLocation = opLoc,
                  )
                },
                onToggleActive = { uid, active -> viewModel.toggleEmployeeActive(uid, active) },
                onAddDepartmentEnterprise = { newDept, code, unitId, unitName, onDone ->
                  viewModel.addDepartment(departments, newDept, onDone, code, unitId, unitName)
                },
                onTransferEmployeeUnit = { emp, newUnit, newDept, newMgr, onDone ->
                  viewModel.transferEmployeeUnit(emp, newUnit, newDept, newMgr, onDone)
                },
                onBulkImport = { rows, autoCreate ->
                  viewModel.bulkImportEmployees(rows, autoCreate)
                },
                bulkImportResult = bulkImportResult,
                onClearBulkImportResult = viewModel::clearBulkImportResult,
                onSaveTeam = { existingId, name, dept, leader, members, onDone ->
                  viewModel.saveTeam(existingId, name, dept, leader, members, onDone)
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
                orgUnits = orgUnits,
                activeTenantRole = activeTenantRole,
                onSaveEmployeeEnterprise = { existingId, name, email, mobile, wa, dept, role, mgrId, mgrName, active, teamIds, empCode, desig, skills, avail, lang, consent, tRole, unit, extraDepts, opLoc, onDone ->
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
                    tenantRoleOverride = tRole,
                    primaryUnit = unit,
                    additionalDepartmentIds = extraDepts,
                    operationalLocation = opLoc,
                  )
                },
                onTransferEmployeeUnit = { emp, newUnit, newDept, newMgr, onDone ->
                  viewModel.transferEmployeeUnit(emp, newUnit, newDept, newMgr, onDone)
                },
                onBulkImport = { rows, autoCreate ->
                  viewModel.bulkImportEmployees(rows, autoCreate)
                },
                bulkImportResult = bulkImportResult,
                onClearBulkImportResult = viewModel::clearBulkImportResult,
                onAddDepartmentEnterprise = { newDept, code, unitId, unitName, onDone ->
                  viewModel.addDepartment(departments, newDept, onDone, code, unitId, unitName)
                },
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
                users = filteredUsers,
                teams = teams,
                assignments = assignments,
                computeEmployeePerformance = viewModel::computeEmployeePerformance,
                computeTeamPerformance = viewModel::computeTeamPerformance,
                filterAssignmentsByRange = viewModel::filterAssignmentsByRange,
                onOpenTaskDetail = { taskId ->
                  navController.navigate(AppRoutes.taskDetail(taskId))
                },
                tasks = filteredTasks,
                organizationName = activeOrganization?.name.orEmpty().ifBlank { "Organisation" },
                operationalReport = operationalReportState,
                orgUnits = orgUnits,
                selectedUnitId = selectedHierarchyUnitId,
                onSelectUnitId = viewModel::setSelectedHierarchyUnit,
                onRefreshReport = viewModel::refreshOperationalReport,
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
                darkModeEnabled = darkModeEnabled,
                onToggleDarkMode = viewModel::setDarkModeEnabled,
                onOpenPeople = { navController.navigate(AppRoutes.ROUTE_PEOPLE) },
                onOpenHierarchy = { navController.navigate(AppRoutes.ROUTE_HIERARCHY) },
                onOpenOnboardingWizard = { navController.navigate(AppRoutes.ROUTE_ONBOARDING_WIZARD) },
                onOpenRoutingRules = { navController.navigate(AppRoutes.ROUTE_ROUTING_RULES) },
                onOpenPlatformAdmin = { navController.navigate(AppRoutes.ROUTE_PLATFORM_ADMIN) },
                employeeCount = users.count { it.active },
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
                  )
                },
                onNavigateBack = {
                  viewModel.clearTaskCreationOutcome()
                  navController.popBackStack()
                },
                whatsappConfig = waConfig,
                orgUnits = orgUnits,
                departmentRecords = departmentRecords,
                onAddDepartment = { name, code, unitId, unitName, done ->
                  viewModel.addDepartment(departments, name, done, code, unitId, unitName)
                },
                onCreateTaskEnterprise = { title, desc, instr, dept, prio, deadline, assignees, team, attachments, unit, startMs, durationMins ->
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
                    selectedUnit = unit,
                    scheduledStartAtMillis = startMs,
                    estimatedDurationMinutes = durationMins,
                  )
                },
                onProcessVoiceToDraft = { file, lang, onExtracted, onErr ->
                  viewModel.processVoiceToTaskDraft(file, lang, onExtracted, onErr)
                },
                taskCreationOutcome = lastTaskCreationOutcome,
                onClearOutcome = viewModel::clearTaskCreationOutcome,
              )
            }

            composable(AppRoutes.ROUTE_HIERARCHY) {
              OrgHierarchyScreen(
                organization = activeOrganization,
                orgUnits = orgUnits,
                users = users,
                templates = hierarchyTemplates,
                effectiveRole = effectiveRole,
                isBusy = isBusy,
                onNavigateBack = { navController.popBackStack() },
                onLoadTemplates = viewModel::loadHierarchyTemplates,
                onApplyTemplate = { tplId -> viewModel.applyHierarchyTemplate(tplId) },
                onCreateOrgUnit = { parentId, parentName, unitType, unitName, unitCode, headUserId, done ->
                  viewModel.createOrgUnit(parentId, parentName, unitType, unitName, unitCode, headUserId, done)
                },
                onSaveHierarchyLevels = { levels -> viewModel.saveHierarchyLevels(levels) },
              )
            }

            composable(AppRoutes.ROUTE_ONBOARDING_WIZARD) {
              OnboardingWizardScreen(
                organization = activeOrganization,
                orgUnits = orgUnits,
                departments = departments,
                whatsappConfig = waConfig,
                integrationSettings = integrationSettings,
                isBusy = isBusy,
                onSaveOnboarding = { progress, orgType, logoUrl, name, done ->
                  viewModel.saveOnboardingProgress(progress, orgType, logoUrl, name, done)
                },
                onApplyHierarchyTemplate = { tplId -> viewModel.applyHierarchyTemplate(tplId) },
                onSaveAutomationSettings = viewModel::saveAutomationSettings,
                onOpenHierarchy = { navController.navigate(AppRoutes.ROUTE_HIERARCHY) },
                onOpenEmployees = { navController.navigate(AppRoutes.ROUTE_PEOPLE) },
                onOpenInviteMember = { showInviteDialog = true },
                onOpenWhatsappSettings = { navController.navigate(AppRoutes.ROUTE_SETTINGS) },
                onNavigateBack = { navController.popBackStack() },
              )
            }

            composable(AppRoutes.ROUTE_PLATFORM_ADMIN) {
              PlatformAdminScreen(
                organizations = platformOrganizations,
                isBusy = isBusy,
                onNavigateBack = { navController.popBackStack() },
                onRefreshOrganizations = viewModel::loadPlatformOrganizations,
                onCreateOrganization = { name, orgType, templateId, logoUrl, adminEmail, adminName, planTier, maxEmp, waEn, voiceEn, done ->
                  viewModel.createPlatformOrganization(
                    organizationName = name,
                    orgType = orgType,
                    hierarchyTemplate = templateId,
                    logoUrl = logoUrl,
                    initialAdminEmail = adminEmail,
                    initialAdminName = adminName,
                    planTier = planTier,
                    maxEmployees = maxEmp,
                    whatsappEnabled = waEn,
                    voiceAiEnabled = voiceEn,
                    onSuccess = done,
                  )
                },
                onUpdateOrganization = viewModel::updatePlatformOrganization,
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
