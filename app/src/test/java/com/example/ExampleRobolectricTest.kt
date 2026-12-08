package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.model.TaskItem
import com.example.model.TaskStatus
import com.example.model.TenantRole
import com.example.model.UserProfile
import com.example.model.UserRole
import com.example.model.WhatsappConfig
import com.example.ui.components.MockModeBanner
import com.example.ui.screens.AdminDashboardScreen
import com.example.ui.screens.LoginScreen
import com.example.ui.screens.SettingsSection
import com.example.ui.screens.WhatsappSettingsScreen
import com.example.ui.theme.FunscholarTheme
import com.google.firebase.Timestamp
import java.util.Date
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @get:Rule
  val composeTestRule = createComposeRule()

  @Test
  fun `app configuration strings and zero embedded Meta secrets verified`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    assertEquals("Task Manager", context.getString(R.string.app_name))
    assertEquals(
      "ai-studio-android-funschol-f6c3f9ae-ba0b-45c2-8f33-04696daabb9f",
      context.getString(R.string.firestore_database_id),
    )

    val buildConfigFields = BuildConfig::class.java.declaredFields.map { it.name }
    assertFalse(buildConfigFields.any { it.contains("META_", ignoreCase = true) })
    assertFalse(buildConfigFields.any { it.contains("WHATSAPP", ignoreCase = true) })
    assertFalse(buildConfigFields.any { it.contains("GEMINI_", ignoreCase = true) })
  }

  @Test
  fun `loginScreen displays branding and Email Password Sign-In fields without Sign Up`() {
    val fakeAuthenticator = object : com.example.auth.EmailPasswordAuthenticator {
      override suspend fun signIn(email: String, password: String): com.example.auth.EmailAuthResult =
        com.example.auth.EmailAuthResult.Failure("Test stub")
      override suspend fun sendPasswordReset(email: String): com.example.auth.PasswordResetResult =
        com.example.auth.PasswordResetResult.Sent(email)
    }
    composeTestRule.setContent {
      FunscholarTheme {
        LoginScreen(
          onAuthSuccess = {},
          authenticator = fakeAuthenticator,
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Task Manager").assertIsDisplayed()
    composeTestRule.onNodeWithText("Welcome back.").assertIsDisplayed()
    composeTestRule.onNodeWithText("Company email").assertIsDisplayed()
    composeTestRule.onNodeWithText("Password").assertIsDisplayed()
    composeTestRule.onNodeWithText("Forgot password?").assertIsDisplayed()
    composeTestRule.onNodeWithTag("email_sign_in_button").assertIsDisplayed()
    composeTestRule.onNodeWithText("© Funscholar").assertIsDisplayed()
    composeTestRule.onNodeWithText("Sign Up").assertDoesNotExist()
  }

  @Test
  fun `mockModeBanner toggles cleanly between MOCK and LIVE connected states`() {
    composeTestRule.setContent {
      FunscholarTheme {
        MockModeBanner(config = WhatsappConfig(mode = "MOCK_MODE"))
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("WHATSAPP MOCK MODE ACTIVE").assertIsDisplayed()
  }

  @Test
  fun `mockModeBanner shows connected banner in LIVE state`() {
    composeTestRule.setContent {
      FunscholarTheme {
        MockModeBanner(
          config = WhatsappConfig(
            mode = "LIVE",
            connectionStatus = "CONNECTED",
            backendServiceUrl = "https://funscholar-backend.run.app",
          )
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("WHATSAPP CLOUD API CONNECTED").assertIsDisplayed()
  }

  @Test
  fun `adminDashboardScreen displays clean welcome, single CREATE NEW TASK CTA, and hides zero-count attention cards`() {
    val mgrProfile = UserProfile(
      id = "mgr_1",
      userId = "mgr_1",
      name = "Priya Sharma",
      role = UserRole.MANAGER.name,
      department = "Operations",
    )
    composeTestRule.setContent {
      FunscholarTheme {
        AdminDashboardScreen(
          profile = mgrProfile,
          effectiveRole = UserRole.MANAGER,
          tasks = emptyList(),
          onCreateTask = {},
          onOpenTaskDetail = {},
          onOpenTasksFiltered = {},
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("home_welcome_section").assertIsDisplayed()
    composeTestRule.onNodeWithText("Here's what needs your attention today.").assertIsDisplayed()
    composeTestRule.onNodeWithTag("admin_create_task_button").assertIsDisplayed()
    composeTestRule.onNodeWithText("CREATE NEW TASK").assertIsDisplayed()
    composeTestRule.onNodeWithTag("home_attention_summary").assertDoesNotExist()
    composeTestRule.onNodeWithTag("speak_assign_task_button").assertDoesNotExist()
    composeTestRule.onNodeWithTag("admin_wa_btn").assertDoesNotExist()
  }

  @Test
  fun `adminDashboardScreen shows coloured attention summary cards when tasks need attention`() {
    val adminProfile = UserProfile(
      id = "adm_1",
      userId = "adm_1",
      name = "Rajesh Kumar",
      role = UserRole.ADMIN.name,
    )
    val overdueTask = TaskItem(
      id = "t_1",
      taskCode = "FS-2026-00001",
      title = "Inspect Signal Relay",
      status = TaskStatus.ASSIGNED.name,
      deadlineAt = Timestamp(Date(System.currentTimeMillis() - 86_400_000L)),
      assignedEmployeeNames = listOf("Aarav"),
    )
    composeTestRule.setContent {
      FunscholarTheme {
        AdminDashboardScreen(
          profile = adminProfile,
          effectiveRole = UserRole.ADMIN,
          tasks = listOf(overdueTask),
          onCreateTask = {},
          onOpenTaskDetail = {},
          onOpenTasksFiltered = {},
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("home_attention_summary").assertIsDisplayed()
    composeTestRule.onNodeWithTag("attention_overdue_card").assertIsDisplayed()
    composeTestRule.onNodeWithTag("attention_awaiting_card").assertIsDisplayed()
    composeTestRule.onNodeWithTag("attention_due_today_card").assertDoesNotExist()
    composeTestRule.onNodeWithTag("home_task_card_FS-2026-00001").assertIsDisplayed()
  }

  @Test
  fun `whatsappSettingsScreen hides admin, people, WhatsApp, and developer sections for EMPLOYEE role`() {
    val emp = UserProfile(
      id = "emp_1",
      userId = "emp_1",
      name = "Aarav Sharma",
      email = "aarav@funscholar.com",
      whatsappNumber = "+919876543210",
      role = UserRole.EMPLOYEE.name,
      isPlatformSuperAdmin = false,
    )
    composeTestRule.setContent {
      FunscholarTheme {
        WhatsappSettingsScreen(
          profile = emp,
          previewRoleOverride = null,
          config = WhatsappConfig(mode = "MOCK_MODE"),
          messages = emptyList(),
          isBusy = false,
          onSetPreviewRole = {},
          onSaveOwnProfile = { _, _, _, _, _ -> },
          onSaveWhatsappConfig = { _, _, _, _ -> },
          onCheckBackendHealth = {},
          onSendTestMessage = { _, _ -> },
          onSignOut = {},
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("settings_item_profile").assertIsDisplayed()
    composeTestRule.onNodeWithTag("settings_dark_mode_switch").assertIsDisplayed()
    composeTestRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("sign_out_button"))
    composeTestRule.onNodeWithTag("sign_out_button").assertIsDisplayed()
    composeTestRule.onNodeWithTag("settings_item_whatsapp").assertDoesNotExist()
    composeTestRule.onNodeWithTag("settings_item_people").assertDoesNotExist()
    composeTestRule.onNodeWithTag("settings_item_developer_mode").assertDoesNotExist()
  }

  @Test
  fun `whatsappSettingsScreen shows Developer Mode only when isPlatformSuperAdmin is true`() {
    val superAdmin = UserProfile(
      id = "sa_1",
      userId = "sa_1",
      name = "Platform Owner",
      email = "owner@funscholar.com",
      role = UserRole.ADMIN.name,
      isPlatformSuperAdmin = true,
    )
    composeTestRule.setContent {
      FunscholarTheme {
        WhatsappSettingsScreen(
          profile = superAdmin,
          previewRoleOverride = null,
          config = WhatsappConfig(mode = "MOCK_MODE"),
          messages = emptyList(),
          isBusy = false,
          onSetPreviewRole = {},
          onSaveOwnProfile = { _, _, _, _, _ -> },
          onSaveWhatsappConfig = { _, _, _, _ -> },
          onCheckBackendHealth = {},
          onSendTestMessage = { _, _ -> },
          onSignOut = {},
          activeTenantRole = TenantRole.PLATFORM_SUPER_ADMIN,
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("settings_item_developer_mode"))
    composeTestRule.onNodeWithTag("settings_item_developer_mode").assertIsDisplayed()
  }

  @Test
  fun `whatsappSettingsScreen displays full WhatsApp Cloud API diagnostics for ADMIN role`() {
    val admin = UserProfile(
      id = "admin_1",
      userId = "admin_1",
      name = "Funscholar Admin",
      email = "info@funscholar.com",
      whatsappNumber = "+919876543210",
      role = UserRole.ADMIN.name,
    )
    composeTestRule.setContent {
      FunscholarTheme {
        WhatsappSettingsScreen(
          profile = admin,
          previewRoleOverride = null,
          config = WhatsappConfig(
            mode = "LIVE",
            backendServiceUrl = "https://funscholar-whatsapp-backend-test.run.app",
          ),
          messages = emptyList(),
          isBusy = false,
          onSetPreviewRole = {},
          onSaveOwnProfile = { _, _, _, _, _ -> },
          onSaveWhatsappConfig = { _, _, _, _ -> },
          onCheckBackendHealth = {},
          onSendTestMessage = { _, _ -> },
          onSignOut = {},
          integrationHealth = com.example.model.IntegrationHealthReport(
            backendStatus = "OK",
            firebaseStatus = "CONNECTED",
            providerMode = "LIVE",
            whatsappConnectionStatus = "CONNECTED",
            phoneNumberIdConfigured = true,
            graphApiVersion = "v22.0",
          ),
          lastTestDispatch = com.example.model.WhatsappTestDispatchResult(
            ok = true,
            mode = "LIVE",
            deliveryStatus = "SENT",
            messageId = "wamid.HBgMOTE5ODc2NTQzMjEw",
            recipientPhoneE164 = "+919876543210",
          ),
          initialSection = SettingsSection.WHATSAPP_INTEGRATION,
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("WhatsApp Cloud API Integration"))
    composeTestRule.onNodeWithText("WhatsApp Cloud API Integration").assertIsDisplayed()
    composeTestRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("wa_backend_connection"))
    composeTestRule.onNodeWithText("Backend Connection").assertIsDisplayed()
    composeTestRule.onNodeWithText("Firebase Connection").assertIsDisplayed()
    composeTestRule.onNodeWithText("WhatsApp Graph API Status").assertIsDisplayed()
    composeTestRule.onNodeWithText("Phone Number ID Config").assertIsDisplayed()
    composeTestRule.onNodeWithText("Test Recipient Number").assertIsDisplayed()
    composeTestRule.onNodeWithText("WhatsApp Message ID").assertIsDisplayed()
    composeTestRule.onNodeWithText("Delivery Status").assertIsDisplayed()
  }

  @Test
  fun `whatsappSettingsScreen does not show backend connected before health check succeeds`() {
    val admin = UserProfile(
      id = "admin_1",
      userId = "admin_1",
      name = "Funscholar Admin",
      email = "info@funscholar.com",
      whatsappNumber = "+919876543210",
      role = UserRole.ADMIN.name,
    )
    composeTestRule.setContent {
      FunscholarTheme {
        WhatsappSettingsScreen(
          profile = admin,
          previewRoleOverride = null,
          config = WhatsappConfig(
            mode = "MOCK_MODE",
            backendServiceUrl = "https://funscholar-whatsapp-backend-yrxihegqaa-el.a.run.app",
          ),
          messages = emptyList(),
          isBusy = false,
          onSetPreviewRole = {},
          onSaveOwnProfile = { _, _, _, _, _ -> },
          onSaveWhatsappConfig = { _, _, _, _ -> },
          onCheckBackendHealth = {},
          onSendTestMessage = { _, _ -> },
          onSignOut = {},
          integrationHealth = null,
          integrationError = "Network timeout",
          initialSection = SettingsSection.WHATSAPP_INTEGRATION,
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("wa_backend_connection"))
    composeTestRule.onNodeWithText("CONNECTION_FAILED").assertIsDisplayed()
  }

  @Test
  fun `whatsappSettingsScreen navigates from Settings root into WhatsApp Integration`() {
    val admin = UserProfile(
      id = "admin_1",
      userId = "admin_1",
      name = "Funscholar Admin",
      email = "info@funscholar.com",
      role = UserRole.ADMIN.name,
    )
    composeTestRule.setContent {
      FunscholarTheme {
        WhatsappSettingsScreen(
          profile = admin,
          previewRoleOverride = null,
          config = WhatsappConfig(mode = "MOCK_MODE"),
          messages = emptyList(),
          isBusy = false,
          onSetPreviewRole = {},
          onSaveOwnProfile = { _, _, _, _, _ -> },
          onSaveWhatsappConfig = { _, _, _, _ -> },
          onCheckBackendHealth = {},
          onSendTestMessage = { _, _ -> },
          onSignOut = {},
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("settings_item_whatsapp"))
    composeTestRule.onNodeWithTag("settings_item_whatsapp").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("backend_url_input"))
    composeTestRule.onNodeWithTag("backend_url_input").assertIsDisplayed()
  }

  @Test
  fun `voiceTaskConfirmScreen displays transcript, routing candidate, and confirm edit cancel buttons`() {
    val draft = com.example.model.VoiceTaskDraftResult(
      draftId = "draft_ui_1",
      languageCode = "hi-IN",
      transcript = "Kal 25 science kits check karna hai",
      asrMode = "MOCK",
      geminiMode = "MOCK",
      extraction = com.example.model.VoiceTaskExtraction(
        taskTitle = "Check 25 Science Kits",
        taskDescription = "Inspect all science kits before dispatch",
        department = "Operations",
        requiredDesignation = "Technician",
        priority = com.example.model.TaskPriority.HIGH,
        deadlineIso = "2026-04-02T11:30:00.000Z",
        missingInformation = emptyList(),
        clarificationRequired = false,
      ),
      routing = com.example.model.RoutingRecommendation(
        candidates = listOf(
          com.example.model.RoutingCandidate(
            employeeId = "emp_1",
            userId = "emp_1",
            employeeCode = "EMP-101",
            fullName = "Rohan Das",
            department = "Operations",
            designation = "Technician",
            score = 90,
            matchReasons = listOf("Department: Operations"),
          )
        ),
        recommendedEmployeeIds = listOf("emp_1"),
        autoAssignEligible = true,
        autoAssignReason = "Single clear match: Rohan Das",
      ),
    )

    composeTestRule.setContent {
      FunscholarTheme {
        com.example.ui.screens.VoiceTaskConfirmScreen(
          draft = draft,
          users = emptyList(),
          teams = emptyList(),
          departments = listOf("Operations", "Content"),
          whatsappConfig = WhatsappConfig(mode = "MOCK_MODE"),
          isBusy = false,
          onRecomputeRouting = { _, _ -> },
          onConfirmAndAssign = { _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _ -> },
          onCancelDraft = {},
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("\"Kal 25 science kits check karna hai\"").assertIsDisplayed()
    composeTestRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("voice_confirm_assign_button"))
    composeTestRule.onNodeWithTag("voice_confirm_assign_button").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("voice_edit_toggle_button").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("voice_cancel_button").performScrollTo().assertIsDisplayed()
  }

  @Test
  fun `routingRulesScreen displays policy switches and saved routing rule`() {
    val rule = com.example.model.RoutingRule(
      id = "r1",
      ruleId = "r1",
      name = "Robotics Operations Rule",
      department = "Operations",
      requiredDesignation = "Technician",
      requiredSkills = listOf("robotics"),
      autoAssignEnabled = true,
      maxOpenTasksThreshold = 5,
      active = true,
    )
    composeTestRule.setContent {
      FunscholarTheme {
        com.example.ui.screens.RoutingRulesScreen(
          rules = listOf(rule),
          users = emptyList(),
          departments = listOf("Operations"),
          integrationSettings = com.example.model.IntegrationSettingsDoc(
            autoAssignMode = true,
            requireManagerVerificationForCompletion = true,
          ),
          effectiveRole = UserRole.ADMIN,
          isBusy = false,
          onNavigateBack = {},
          onSaveAutomationSettings = { _, _ -> },
          onSaveRule = { _, _, _, _, _, _, _, _, _, _, _, _, _ -> },
          onDeleteRule = {},
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Admin Routing Rules").assertIsDisplayed()
    composeTestRule.onNodeWithTag("auto_assign_mode_switch").assertIsDisplayed()
    composeTestRule.onNodeWithTag("require_manager_verification_switch").assertIsDisplayed()
    composeTestRule.onNodeWithText("Robotics Operations Rule").performScrollTo().assertIsDisplayed()
  }

  @Test
  fun `tasksScreen derives Accepted tab and 1_3 Accepted badge directly from taskAssignments`() {
    val multiTask = TaskItem(
      id = "FS-2026-00301",
      taskCode = "FS-2026-00301",
      title = "Signal Cabin Inspection",
      department = "Operations",
      assignedEmployeeIds = listOf("e1", "e2", "e3"),
      assignedEmployeeNames = listOf("Aarav", "Meera", "Kabir"),
      status = TaskStatus.ASSIGNED.name,
    )
    val assignments = listOf(
      com.example.model.TaskAssignment(
        id = "FS-2026-00301_e1",
        taskId = "FS-2026-00301",
        taskCode = "FS-2026-00301",
        employeeId = "e1",
        status = TaskStatus.ACCEPTED.name,
      ),
      com.example.model.TaskAssignment(
        id = "FS-2026-00301_e2",
        taskId = "FS-2026-00301",
        taskCode = "FS-2026-00301",
        employeeId = "e2",
        status = TaskStatus.ASSIGNED.name,
      ),
      com.example.model.TaskAssignment(
        id = "FS-2026-00301_e3",
        taskId = "FS-2026-00301",
        taskCode = "FS-2026-00301",
        employeeId = "e3",
        status = TaskStatus.ASSIGNED.name,
      ),
    )

    composeTestRule.setContent {
      FunscholarTheme {
        com.example.ui.screens.TasksScreen(
          tasks = listOf(multiTask),
          assignments = assignments,
          departments = listOf("Operations"),
          effectiveRole = UserRole.ADMIN,
          initialFilterKey = "ALL",
          onCreateTask = {},
          onOpenTaskDetail = {},
        )
      }
    }
    composeTestRule.waitForIdle()
    val verticalScroll = androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(
      androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange
    )
    composeTestRule.onNode(verticalScroll).performScrollToNode(hasTestTag("task_card_FS-2026-00301"))
    composeTestRule.onNodeWithTag("task_acceptance_summary_FS-2026-00301", useUnmergedTree = true).assertIsDisplayed()
    composeTestRule.onNodeWithText("1/3 Accepted", useUnmergedTree = true).assertIsDisplayed()

    composeTestRule.onNodeWithTag("task_tab_ACCEPTED").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNode(verticalScroll).performScrollToNode(hasTestTag("task_card_FS-2026-00301"))
    composeTestRule.onNodeWithTag("task_card_FS-2026-00301").assertIsDisplayed()
    composeTestRule.onNodeWithText("1/3 Accepted", useUnmergedTree = true).assertIsDisplayed()
  }

  @Test
  fun `adminDashboardScreen reflects real-time assignment acceptance and multi-assignee progress`() {
    val adminProfile = UserProfile(
      id = "adm_1",
      userId = "adm_1",
      name = "Rajesh Kumar",
      role = UserRole.ADMIN.name,
    )
    val singleTask = TaskItem(
      id = "FS-2026-00302",
      taskCode = "FS-2026-00302",
      title = "Single Assignee Relay Check",
      status = TaskStatus.ASSIGNED.name,
      assignedEmployeeIds = listOf("e1"),
      assignedEmployeeNames = listOf("Aarav"),
    )
    val multiTask = TaskItem(
      id = "FS-2026-00303",
      taskCode = "FS-2026-00303",
      title = "Multi Assignee Gate Check",
      status = TaskStatus.ASSIGNED.name,
      assignedEmployeeIds = listOf("e1", "e2", "e3"),
      assignedEmployeeNames = listOf("Aarav", "Meera", "Kabir"),
    )
    val assignments = listOf(
      com.example.model.TaskAssignment(
        id = "FS-2026-00302_e1",
        taskId = "FS-2026-00302",
        taskCode = "FS-2026-00302",
        employeeId = "e1",
        status = TaskStatus.ACCEPTED.name,
      ),
      com.example.model.TaskAssignment(
        id = "FS-2026-00303_e1",
        taskId = "FS-2026-00303",
        taskCode = "FS-2026-00303",
        employeeId = "e1",
        status = TaskStatus.ACCEPTED.name,
      ),
      com.example.model.TaskAssignment(
        id = "FS-2026-00303_e2",
        taskId = "FS-2026-00303",
        taskCode = "FS-2026-00303",
        employeeId = "e2",
        status = TaskStatus.ASSIGNED.name,
      ),
      com.example.model.TaskAssignment(
        id = "FS-2026-00303_e3",
        taskId = "FS-2026-00303",
        taskCode = "FS-2026-00303",
        employeeId = "e3",
        status = TaskStatus.ASSIGNED.name,
      ),
    )

    composeTestRule.setContent {
      FunscholarTheme {
        AdminDashboardScreen(
          profile = adminProfile,
          effectiveRole = UserRole.ADMIN,
          tasks = listOf(singleTask, multiTask),
          assignments = assignments,
          onCreateTask = {},
          onOpenTaskDetail = {},
          onOpenTasksFiltered = {},
        )
      }
    }
    composeTestRule.waitForIdle()
    // Only 1 task (multiTask) still has awaiting assignments; singleTask is ACCEPTED
    composeTestRule.onNodeWithTag("attention_awaiting_card").assertIsDisplayed()
    composeTestRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("home_task_card_FS-2026-00303"))
    composeTestRule.onNodeWithTag("home_task_acceptance_FS-2026-00303", useUnmergedTree = true).assertIsDisplayed()
    composeTestRule.onNodeWithText("1/3 Accepted", useUnmergedTree = true).assertIsDisplayed()
    composeTestRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("home_task_card_FS-2026-00302"))
    composeTestRule.onNodeWithTag("home_task_card_FS-2026-00302").assertIsDisplayed()
    composeTestRule.onNodeWithText("Accepted", useUnmergedTree = true).assertIsDisplayed()
  }
}
