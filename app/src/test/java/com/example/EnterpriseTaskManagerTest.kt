package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.data.BulkImportExportHelper
import com.example.model.HierarchyAccessHelper
import com.example.model.IntegrationSettingsDoc
import com.example.model.OnboardingProgress
import com.example.model.OperationalReportSummary
import com.example.model.OrgType
import com.example.model.OrgUnit
import com.example.model.OrgUnitType
import com.example.model.Organization
import com.example.model.PlatformOrganizationSummary
import com.example.model.TaskCreationOutcome
import com.example.model.TaskItem
import com.example.model.TaskPriority
import com.example.model.TaskSorting
import com.example.model.TaskStatus
import com.example.model.TenantRole
import com.example.model.UserProfile
import com.example.model.UserRole
import com.example.model.WhatsappConfig
import com.example.ui.components.StatusChip
import com.example.ui.screens.CreateTaskScreen
import com.example.ui.screens.OnboardingWizardScreen
import com.example.ui.screens.PeopleHubScreen
import com.example.ui.screens.PlatformAdminScreen
import com.example.ui.theme.FunscholarTheme
import com.google.firebase.Timestamp
import java.util.Date
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EnterpriseTaskManagerTest {

  @get:Rule
  val composeTestRule = createComposeRule()

  @Test
  fun `statusChip renders all 7 semantic operational statuses cleanly`() {
    composeTestRule.setContent {
      FunscholarTheme {
        Column {
          StatusChip(status = TaskStatus.ASSIGNED, isOverdue = true)
          StatusChip(status = TaskStatus.BLOCKED)
          StatusChip(status = TaskStatus.ASSIGNED, isDueToday = true)
          StatusChip(status = TaskStatus.ASSIGNED)
          StatusChip(status = TaskStatus.ACCEPTED)
          StatusChip(status = TaskStatus.IN_PROGRESS)
          StatusChip(status = TaskStatus.APPROVED)
        }
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Overdue").assertIsDisplayed()
    composeTestRule.onNodeWithText("Blocked").assertIsDisplayed()
    composeTestRule.onNodeWithText("Due Today").assertIsDisplayed()
    composeTestRule.onNodeWithText("Assigned").assertIsDisplayed()
    composeTestRule.onNodeWithText("Accepted").assertIsDisplayed()
    composeTestRule.onNodeWithText("In Progress").assertIsDisplayed()
    composeTestRule.onNodeWithText("Completed").assertIsDisplayed()
  }

  @Test
  fun `taskSorting always places overdue tasks before future critical tasks`() {
    val now = 1_750_000_000_000L
    val futureCritical = TaskItem(
      id = "t_future",
      taskCode = "FS-2026-00010",
      priority = TaskPriority.CRITICAL.name,
      status = TaskStatus.ASSIGNED.name,
      deadlineAt = Timestamp(Date(now + 3600_000L)),
    )
    val overdueLow = TaskItem(
      id = "t_overdue",
      taskCode = "FS-2026-00002",
      priority = TaskPriority.LOW.name,
      status = TaskStatus.IN_PROGRESS.name,
      deadlineAt = Timestamp(Date(now - 3600_000L)),
    )
    val sorted = TaskSorting.sortTasksOverdueFirst(listOf(futureCritical, overdueLow), nowMillis = now)
    assertEquals("t_overdue", sorted.first().id)
  }

  @Test
  fun `createTaskScreen provides single scrollable form with inline mic, searchable dept, Normal default priority, and ASSIGN TASK`() {
    val howrahUnit = OrgUnit(
      id = "unit_hwh",
      unitId = "unit_hwh",
      unitName = "Howrah Division",
      unitType = OrgUnitType.DIVISION.name,
      unitCode = "HWH",
    )
    val staff = UserProfile(
      id = "emp_2",
      userId = "emp_2",
      employeeCode = "ER-HWH-101",
      name = "Subhajit Sen",
      department = "Operating",
      primaryUnitId = "unit_hwh",
      primaryUnitName = "Howrah Division",
      whatsappNumber = "+919830011223",
      active = true,
    )

    var capturedTitle = ""
    var capturedUnitId = ""
    var capturedDuration = 0
    var capturedPriority = TaskPriority.LOW

    composeTestRule.setContent {
      FunscholarTheme {
        CreateTaskScreen(
          users = listOf(staff),
          teams = emptyList(),
          departments = listOf("Operating", "Signal and Telecom"),
          isBusy = false,
          onUploadAttachment = { _, _ -> },
          onCreateTask = { _, _, _, _, _, _, _, _, _ -> },
          onNavigateBack = {},
          orgUnits = listOf(howrahUnit),
          onCreateTaskEnterprise = { title, _, _, _, prio, _, _, _, _, unit, _, duration ->
            capturedTitle = title
            capturedPriority = prio
            capturedUnitId = unit?.unitId.orEmpty()
            capturedDuration = duration
          },
        )
      }
    }
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("create_task_voice_mic_btn").assertIsDisplayed()
    composeTestRule.onNodeWithTag("create_task_title_input").performTextInput("Inspect Yard Points")
    composeTestRule.onNodeWithTag("create_task_emp_row_emp_2").performScrollTo().performClick()
    composeTestRule.onNodeWithTag("submit_create_task_button").performScrollTo().performClick()

    assertEquals("Inspect Yard Points", capturedTitle)
    assertEquals(TaskPriority.MEDIUM, capturedPriority)
    assertEquals("Normal", capturedPriority.label)
    assertEquals("unit_hwh", capturedUnitId)
    assertEquals(60, capturedDuration)
  }

  @Test
  fun `createTaskScreen displays WhatsApp Cloud API confirmation dialog on taskCreationOutcome`() {
    var doneClicked = false
    val outcome = TaskCreationOutcome(
      taskCode = "FS-2026-00042",
      taskTitle = "Check Signal Point 12",
      assigneeSummary = "Subhajit Sen",
      whatsappSent = true,
      whatsappStatusLabel = "Sent via WhatsApp Cloud API (1)",
      whatsappDetails = "Dispatched to +919830011223",
    )

    composeTestRule.setContent {
      FunscholarTheme {
        CreateTaskScreen(
          users = emptyList(),
          teams = emptyList(),
          departments = listOf("Operating"),
          isBusy = false,
          onUploadAttachment = { _, _ -> },
          onCreateTask = { _, _, _, _, _, _, _, _, _ -> },
          onNavigateBack = { doneClicked = true },
          taskCreationOutcome = outcome,
          onClearOutcome = {},
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("task_creation_outcome_dialog").assertIsDisplayed()
    composeTestRule.onNodeWithText("Sent via WhatsApp Cloud API (1)").assertIsDisplayed()
    composeTestRule.onNodeWithTag("task_created_done_button").performClick()
    assertTrue(doneClicked)
  }

  @Test
  fun `peopleHubScreen switches between Employees, Departments, and Teams tabs`() {
    val staff = UserProfile(
      id = "emp_1",
      userId = "emp_1",
      name = "Aarav Verma",
      department = "Operations",
      active = true,
    )
    composeTestRule.setContent {
      FunscholarTheme {
        PeopleHubScreen(
          users = listOf(staff),
          teams = emptyList(),
          departments = listOf("Operations", "Engineering"),
          departmentRecords = emptyList(),
          orgUnits = emptyList(),
          effectiveRole = UserRole.ADMIN,
          activeTenantRole = TenantRole.ORGANIZATION_ADMIN,
          isBusy = false,
          onSaveEmployeeEnterprise = { _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, done -> done() },
          onToggleActive = { _, _ -> },
          onAddDepartmentEnterprise = { _, _, _, _, done -> done() },
          onTransferEmployeeUnit = { _, _, _, _, done -> done() },
          onBulkImport = { _, _ -> },
          bulkImportResult = null,
          onClearBulkImportResult = {},
          onSaveTeam = { _, _, _, _, _, done -> done() },
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Import Excel").assertIsDisplayed()
    composeTestRule.onNodeWithText("Aarav Verma").assertIsDisplayed()

    composeTestRule.onNodeWithTag("people_tab_departments").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Departments (2)").assertIsDisplayed()

    composeTestRule.onNodeWithTag("people_tab_teams").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Teams (0)").assertIsDisplayed()
  }

  @Test
  fun `bulkImportExportHelper parses CSV and XLSX templates and blocks privilege escalation`() {
    val csv = BulkImportExportHelper.generateEmployeeCsvTemplate()
    val parsedCsv = BulkImportExportHelper.parseEmployeeRows(csv.toByteArray(), "staff.csv")
    assertEquals(2, parsedCsv.size)
    assertEquals("Subhajit Sen", parsedCsv.first().name)
    assertEquals("+919830011223", parsedCsv.first().whatsappNumber)

    val xlsxBytes = BulkImportExportHelper.generateEmployeeXlsxTemplateBytes()
    val parsedXlsx = BulkImportExportHelper.parseEmployeeRows(xlsxBytes, "staff.xlsx")
    assertEquals(2, parsedXlsx.size)
    assertEquals("Priya Chatterjee", parsedXlsx[1].name)

    assertTrue(BulkImportExportHelper.isPrivilegedRoleAttempt("ORGANIZATION_ADMIN"))
    assertEquals(TenantRole.EMPLOYEE, BulkImportExportHelper.sanitizeBulkImportRole("ORGANIZATION_ADMIN"))
    assertEquals(TenantRole.EMPLOYEE, BulkImportExportHelper.sanitizeBulkImportRole("PLATFORM_SUPER_ADMIN"))
    assertEquals(TenantRole.MANAGER, BulkImportExportHelper.sanitizeBulkImportRole("MANAGER"))

    val reportXlsx = BulkImportExportHelper.generateOperationalReportXlsxBytes(
      organizationName = "Eastern Railway",
      scopeLabel = "Howrah Division",
      summary = OperationalReportSummary(totalTasks = 10, completedCount = 7, overdueCount = 1),
      tasks = listOf(TaskItem(id = "1", taskCode = "FS-2026-00001", title = "Relay Test", department = "Signal and Telecom")),
    )
    assertTrue(reportXlsx.size > 200)
    assertEquals(0x50.toByte(), reportXlsx[0])
    assertEquals(0x4B.toByte(), reportXlsx[1])
  }

  @Test
  fun `hierarchyAccessHelper enforces downward unit inheritance only`() {
    assertTrue(
      HierarchyAccessHelper.hasInheritedUnitAccess(
        role = TenantRole.ZONE_ADMIN,
        authorizedUnitIds = listOf("unit_er"),
        targetUnitId = "unit_hwh_stn",
        targetUnitHierarchyIds = listOf("unit_er", "unit_hwh_div", "unit_hwh_stn"),
      ),
    )
    assertFalse(
      HierarchyAccessHelper.hasInheritedUnitAccess(
        role = TenantRole.DIVISION_ADMIN,
        authorizedUnitIds = listOf("unit_slda_div"),
        targetUnitId = "unit_hwh_stn",
        targetUnitHierarchyIds = listOf("unit_er", "unit_hwh_div", "unit_hwh_stn"),
      ),
    )
    assertFalse(
      HierarchyAccessHelper.hasInheritedUnitAccess(
        role = TenantRole.UNIT_IN_CHARGE,
        authorizedUnitIds = listOf("unit_hwh_stn"),
        targetUnitId = "unit_er",
        targetUnitHierarchyIds = listOf("unit_er"),
      ),
    )
  }

  @Test
  fun `onboardingWizardScreen supports skipping optional steps and completing wizard`() {
    var savedStep = 0
    var savedCompleted = false
    val org = Organization(
      id = "org_er",
      organizationId = "org_er",
      name = "Eastern Railway",
      orgType = OrgType.RAILWAY_GOVERNMENT.name,
      onboardingProgress = OnboardingProgress(currentStep = 5),
    )
    composeTestRule.setContent {
      FunscholarTheme {
        OnboardingWizardScreen(
          organization = org,
          orgUnits = emptyList(),
          departments = listOf("Operating"),
          whatsappConfig = WhatsappConfig(),
          integrationSettings = IntegrationSettingsDoc(),
          isBusy = false,
          onSaveOnboarding = { prog, _, _, _, done ->
            savedStep = prog.currentStep
            savedCompleted = prog.isCompleted
            done()
          },
          onApplyHierarchyTemplate = {},
          onSaveAutomationSettings = { _, _ -> },
          onOpenHierarchy = {},
          onOpenEmployees = {},
          onOpenInviteMember = {},
          onOpenWhatsappSettings = {},
          onNavigateBack = {},
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("wizard_skip_step_btn").performClick()
    composeTestRule.waitForIdle()
    assertEquals(6, savedStep)
    assertFalse(savedCompleted)
  }

  @Test
  fun `platformAdminScreen renders customer organisations and creation fab`() {
    val orgSummary = PlatformOrganizationSummary(
      organizationId = "org_railway_er",
      name = "Eastern Railway",
      orgType = OrgType.RAILWAY_GOVERNMENT.name,
      planTier = "ENTERPRISE",
      status = "ACTIVE",
      employeeCount = 142,
      maxEmployees = 5000,
    )
    composeTestRule.setContent {
      FunscholarTheme {
        PlatformAdminScreen(
          organizations = listOf(orgSummary),
          isBusy = false,
          onNavigateBack = {},
          onRefreshOrganizations = {},
          onCreateOrganization = { _, _, _, _, _, _, _, _, _, _, _ -> },
          onUpdateOrganization = { _, _, _, _, _, _ -> },
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Eastern Railway").assertIsDisplayed()
    composeTestRule.onNodeWithTag("platform_create_org_fab").assertIsDisplayed()
  }
}
