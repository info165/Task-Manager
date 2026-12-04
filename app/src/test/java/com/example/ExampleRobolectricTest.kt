package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.model.TaskAssignment
import com.example.model.TaskItem
import com.example.model.TaskStatus
import com.example.model.Team
import com.example.model.UserProfile
import com.example.model.UserRole
import com.example.model.WhatsappConfig
import com.example.ui.components.MockModeBanner
import com.example.ui.screens.AdminDashboardScreen
import com.example.ui.screens.LoginScreen
import com.example.ui.screens.WhatsappSettingsScreen
import com.example.ui.theme.FunscholarTheme
import com.example.viewmodel.AdminDashboardMetrics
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
  fun `adminDashboardScreen displays SPEAK & ASSIGN TASK and hides Admin-only staff action when role is MANAGER`() {
    val mgrProfile = UserProfile(
      id = "mgr_1",
      userId = "mgr_1",
      name = "Manager Priya",
      role = UserRole.MANAGER.name,
      department = "Operations",
    )
    composeTestRule.setContent {
      FunscholarTheme {
        AdminDashboardScreen(
          profile = mgrProfile,
          effectiveRole = UserRole.MANAGER,
          metrics = AdminDashboardMetrics(totalEmployees = 12, totalTeams = 3, totalTasks = 8),
          tasks = emptyList<TaskItem>(),
          assignments = emptyList<TaskAssignment>(),
          users = emptyList(),
          teams = emptyList<Team>(),
          onCreateTask = {},
          onOpenTaskDetail = {},
          onOpenEmployees = {},
          onOpenTeams = {},
          onOpenReports = {},
          onOpenWhatsappSettings = {},
          onOpenTasksFiltered = {},
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("speak_assign_task_button").assertIsDisplayed()
    composeTestRule.onNodeWithTag("admin_create_task_button").assertIsDisplayed()
    composeTestRule.onNodeWithTag("mgr_teams_btn").assertIsDisplayed()
    composeTestRule.onNodeWithTag("admin_employees_btn").assertDoesNotExist()
    composeTestRule.onNodeWithTag("admin_wa_btn").assertDoesNotExist()
  }

  @Test
  fun `whatsappSettingsScreen hides admin backend config for EMPLOYEE role`() {
    val emp = UserProfile(
      id = "emp_1",
      userId = "emp_1",
      name = "Aarav Sharma",
      email = "aarav@funscholar.com",
      whatsappNumber = "+919876543210",
      role = UserRole.EMPLOYEE.name,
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
    composeTestRule.onNodeWithTag("sign_out_button").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("backend_url_input").assertDoesNotExist()
    composeTestRule.onNodeWithText("WhatsApp Cloud API Integration").assertDoesNotExist()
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
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("wa_backend_connection"))
    composeTestRule.onNodeWithText("CONNECTION_FAILED").assertIsDisplayed()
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
}
