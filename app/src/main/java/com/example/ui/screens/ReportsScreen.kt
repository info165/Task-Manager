package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.BulkImportExportHelper
import com.example.model.DateFormatUtils
import com.example.model.OperationalReportSummary
import com.example.model.OrgUnit
import com.example.model.TaskAssignment
import com.example.model.TaskItem
import com.example.model.TaskSorting
import com.example.model.TaskStatus
import com.example.model.Team
import com.example.model.UserProfile
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.StatusChip
import com.example.ui.theme.StatusAccepted
import com.example.ui.theme.StatusAssigned
import com.example.ui.theme.StatusBlocked
import com.example.ui.theme.StatusCompleted
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusDueToday
import com.example.ui.theme.StatusInProgress
import com.example.ui.theme.StatusOverdue
import com.example.ui.theme.StatusOverdueBorder
import com.example.ui.theme.StatusOverdueContainer
import com.example.ui.theme.StatusOverdueText
import com.example.ui.theme.StatusSuccess
import com.example.viewmodel.EmployeePerformanceRow
import com.example.viewmodel.ReportDateRange
import com.example.viewmodel.TeamPerformanceRow

private enum class ReportTab(val label: String) {
  DRILLDOWN("Unit & Dept Drill-Down"),
  EMPLOYEE_WISE("Employee Performance"),
  TEAM_WISE("Team Performance"),
  OVERDUE("Overdue Report"),
  PENDING("Pending Report"),
}

@Composable
fun ReportsScreen(
  users: List<UserProfile>,
  teams: List<Team>,
  assignments: List<TaskAssignment>,
  computeEmployeePerformance: (List<UserProfile>, List<TaskAssignment>, ReportDateRange) -> List<EmployeePerformanceRow>,
  computeTeamPerformance: (List<Team>, List<TaskAssignment>, ReportDateRange) -> List<TeamPerformanceRow>,
  filterAssignmentsByRange: (List<TaskAssignment>, ReportDateRange) -> List<TaskAssignment>,
  onOpenTaskDetail: (String) -> Unit,
  tasks: List<TaskItem> = emptyList(),
  organizationName: String = "Organisation",
  operationalReport: OperationalReportSummary? = null,
  orgUnits: List<OrgUnit> = emptyList(),
  selectedUnitId: String = "",
  onSelectUnitId: (String) -> Unit = {},
  onRefreshReport: (String, String) -> Unit = { _, _ -> },
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  var selectedDateRange by remember { mutableStateOf(ReportDateRange.ALL) }
  var selectedReportTab by remember { mutableStateOf(ReportTab.DRILLDOWN) }
  var selectedDrillDept by remember { mutableStateOf<String?>(null) }

  LaunchedEffect(selectedUnitId, selectedDrillDept, tasks.size, assignments.size) {
    onRefreshReport(selectedUnitId, selectedDrillDept.orEmpty())
  }

  val scopedTasks = remember(tasks, selectedUnitId, selectedDrillDept) {
    TaskSorting.sortTasksOverdueFirst(
      tasks.filter { t ->
        val matchesUnit = selectedUnitId.isBlank() || t.unitId == selectedUnitId || selectedUnitId in t.unitHierarchyIds
        val matchesDept = selectedDrillDept.isNullOrBlank() || t.department.equals(selectedDrillDept, ignoreCase = true)
        matchesUnit && matchesDept
      },
    )
  }

  val rangedAssignments = remember(assignments, selectedDateRange) {
    filterAssignmentsByRange(assignments, selectedDateRange)
  }
  val totalCount = operationalReport?.totalTasks ?: rangedAssignments.size
  val completedCount = operationalReport?.completedCount
    ?: rangedAssignments.count { it.statusEnum == TaskStatus.APPROVED || it.statusEnum == TaskStatus.COMPLETED }
  val overdueList = remember(rangedAssignments) { TaskSorting.sortAssignmentsOverdueFirst(rangedAssignments.filter { it.isOverdue() }) }
  val pendingList = remember(rangedAssignments) {
    TaskSorting.sortAssignmentsOverdueFirst(
      rangedAssignments.filter { it.statusEnum.isPendingWork || it.statusEnum == TaskStatus.COMPLETION_SUBMITTED },
    )
  }
  val completionPct = if (totalCount == 0) 0 else ((completedCount * 100f) / totalCount).toInt()

  val employeeRows = remember(users, assignments, selectedDateRange) {
    computeEmployeePerformance(users, assignments, selectedDateRange)
  }
  val teamRows = remember(teams, assignments, selectedDateRange) {
    computeTeamPerformance(teams, assignments, selectedDateRange)
  }

  val selectedUnitName = remember(orgUnits, selectedUnitId) {
    orgUnits.firstOrNull { (it.unitId.ifBlank { it.id }) == selectedUnitId }?.unitName ?: "All Units"
  }

  val summaryForExport = operationalReport ?: OperationalReportSummary(
    totalTasks = totalCount,
    completedCount = completedCount,
    overdueCount = overdueList.size,
    pendingApprovalCount = rangedAssignments.count { it.statusEnum == TaskStatus.COMPLETION_SUBMITTED },
    blockedCount = rangedAssignments.count { it.statusEnum == TaskStatus.BLOCKED },
    employeeCount = users.size,
  )

  val exportCsvLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.CreateDocument("text/csv"),
  ) { uri ->
    if (uri != null) {
      val csv = BulkImportExportHelper.generateOperationalReportCsv(
        organizationName = organizationName,
        scopeLabel = selectedUnitName,
        summary = summaryForExport,
        tasks = scopedTasks,
      )
      writeBytesToUri(context, uri, csv.toByteArray(Charsets.UTF_8))
    }
  }

  val exportXlsxLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
  ) { uri ->
    if (uri != null) {
      val bytes = BulkImportExportHelper.generateOperationalReportXlsxBytes(
        organizationName = organizationName,
        scopeLabel = selectedUnitName,
        summary = summaryForExport,
        tasks = scopedTasks,
      )
      writeBytesToUri(context, uri, bytes)
    }
  }

  LazyColumn(
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    modifier = modifier.fillMaxSize(),
  ) {
    item {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
        Row(
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text("Operational Reporting", style = MaterialTheme.typography.headlineSmall)
          OutlinedButton(
            onClick = { onRefreshReport(selectedUnitId, selectedDrillDept.orEmpty()) },
            modifier = Modifier.height(40.dp),
          ) {
            Icon(Icons.Default.Refresh, contentDescription = "Refresh report")
            Spacer(Modifier.width(4.dp))
            Text("Refresh")
          }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
          OutlinedButton(
            onClick = { exportCsvLauncher.launch("task_manager_report.csv") },
            modifier = Modifier.weight(1f).height(44.dp).testTag("export_report_csv_btn"),
          ) {
            Icon(Icons.Default.Download, contentDescription = null)
            Spacer(Modifier.width(4.dp))
            Text("Export CSV")
          }
          OutlinedButton(
            onClick = { exportXlsxLauncher.launch("task_manager_report.xlsx") },
            modifier = Modifier.weight(1f).height(44.dp).testTag("export_report_xlsx_btn"),
          ) {
            Icon(Icons.Default.Download, contentDescription = null)
            Spacer(Modifier.width(4.dp))
            Text("Export XLSX")
          }
        }

        if (orgUnits.isNotEmpty()) {
          LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
              FilterChip(
                selected = selectedUnitId.isBlank(),
                onClick = { onSelectUnitId("") },
                label = { Text("All Units") },
              )
            }
            items(orgUnits, key = { it.unitId.ifBlank { it.id } }) { unit ->
              val uid = unit.unitId.ifBlank { unit.id }
              FilterChip(
                selected = selectedUnitId == uid,
                onClick = { onSelectUnitId(if (selectedUnitId == uid) "" else uid) },
                label = { Text(unit.unitName) },
              )
            }
          }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          items(ReportDateRange.entries) { range ->
            FilterChip(
              selected = selectedDateRange == range,
              onClick = { selectedDateRange = range },
              label = { Text(range.label) },
            )
          }
        }
      }
    }

    // Executive Operational Metrics Summary Card
    item {
      Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column {
              Text("Scope: $selectedUnitName", style = MaterialTheme.typography.titleMedium)
              Text(
                text = "$completedCount of $totalCount tasks completed • Avg completion: ${summaryForExport.averageCompletionMinutes} min",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Text(
              text = "$completionPct%",
              style = MaterialTheme.typography.headlineMedium,
              color = MaterialTheme.colorScheme.primary,
              fontWeight = FontWeight.Bold,
            )
          }
          LinearProgressIndicator(
            progress = { completionPct / 100f },
            color = StatusSuccess,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth().height(10.dp),
          )
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            MiniStatPill("Assigned", summaryForExport.assignedCount, StatusAssigned, Modifier.weight(1f))
            MiniStatPill("Accepted", summaryForExport.acceptedCount, StatusAccepted, Modifier.weight(1f))
            MiniStatPill("In Progress", summaryForExport.inProgressCount, StatusInProgress, Modifier.weight(1f))
            MiniStatPill("Blocked", summaryForExport.blockedCount, StatusBlocked, Modifier.weight(1f))
          }
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            MiniStatPill("Awaiting Appr", summaryForExport.pendingApprovalCount, StatusDueToday, Modifier.weight(1f))
            MiniStatPill("Overdue", summaryForExport.overdueCount, StatusOverdue, Modifier.weight(1f))
            MiniStatPill("Completed", summaryForExport.completedCount, StatusCompleted, Modifier.weight(1f))
            MiniStatPill("WA Failed", summaryForExport.whatsappDeliveryFailures, StatusDanger, Modifier.weight(1f))
          }
        }
      }
    }

    item {
      LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
      ) {
        items(ReportTab.entries) { tab ->
          FilterChip(
            selected = selectedReportTab == tab,
            onClick = { selectedReportTab = tab },
            label = { Text(tab.label) },
          )
        }
      }
    }

    when (selectedReportTab) {
      ReportTab.DRILLDOWN -> {
        if (summaryForExport.byUnit.isNotEmpty()) {
          item {
            Text(
              text = "Unit / Division Drill-Down (Tap to scope)",
              style = MaterialTheme.typography.titleSmall,
              modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
            )
          }
          items(summaryForExport.byUnit, key = { "u_${it.unitId}" }) { unitMetric ->
            BreakdownRowCard(
              title = unitMetric.unitName,
              subtitle = "Total: ${unitMetric.total} • Completed: ${unitMetric.completed} • Overdue: ${unitMetric.overdue}",
              selected = selectedUnitId == unitMetric.unitId,
              onClick = { onSelectUnitId(if (selectedUnitId == unitMetric.unitId) "" else unitMetric.unitId) },
            )
          }
        }
        if (summaryForExport.byDepartment.isNotEmpty()) {
          item {
            Text(
              text = "Department Breakdown (Tap to filter tasks)",
              style = MaterialTheme.typography.titleSmall,
              modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
            )
          }
          items(summaryForExport.byDepartment, key = { "d_${it.department}" }) { deptMetric ->
            BreakdownRowCard(
              title = deptMetric.department,
              subtitle = "Total: ${deptMetric.total} • Completed: ${deptMetric.completed} • Overdue: ${deptMetric.overdue}",
              selected = selectedDrillDept == deptMetric.department,
              onClick = {
                selectedDrillDept = if (selectedDrillDept == deptMetric.department) null else deptMetric.department
              },
            )
          }
        }
        if (summaryForExport.byUnit.isEmpty() && summaryForExport.byDepartment.isEmpty()) {
          item {
            Box(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
              EmptyStateCard("No operational drill-down data yet", "Create tasks across units and departments to view hierarchy metrics.", showIllustration = false)
            }
          }
        }
      }

      ReportTab.EMPLOYEE_WISE -> {
        if (employeeRows.isEmpty()) {
          item {
            Box(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
              EmptyStateCard("No employee metrics yet", "Assign tasks to employees to track completion metrics.", showIllustration = false)
            }
          }
        } else {
          items(employeeRows, key = { it.userId }) { row ->
            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
              shape = MaterialTheme.shapes.medium,
              modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
            ) {
              Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(row.name, style = MaterialTheme.typography.titleMedium)
                    Text(row.department, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                  }
                  Text("${row.completionPercent}%", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                }
                LinearProgressIndicator(progress = { row.completionPercent / 100f }, modifier = Modifier.fillMaxWidth().height(6.dp))
                Text("Assigned: ${row.totalAssigned} • Approved: ${row.completed} • Pending: ${row.pending} • Overdue: ${row.overdue}", style = MaterialTheme.typography.bodySmall)
              }
            }
          }
        }
      }

      ReportTab.TEAM_WISE -> {
        if (teamRows.isEmpty()) {
          item {
            Box(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
              EmptyStateCard("No team metrics yet", "Create teams to view team-wise completion analytics.", showIllustration = false)
            }
          }
        } else {
          items(teamRows, key = { it.teamId }) { row ->
            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
              shape = MaterialTheme.shapes.medium,
              modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
            ) {
              Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(row.teamName, style = MaterialTheme.typography.titleMedium)
                    Text("${row.department} • Leader: ${row.leaderName} (${row.memberCount} members)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                  }
                  Text("${row.completionPercent}%", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                }
                LinearProgressIndicator(progress = { row.completionPercent / 100f }, modifier = Modifier.fillMaxWidth().height(6.dp))
                Text("Tasks: ${row.totalAssigned} • Approved: ${row.completed} • Overdue: ${row.overdue}", style = MaterialTheme.typography.bodySmall)
              }
            }
          }
        }
      }

      ReportTab.OVERDUE -> {
        if (overdueList.isEmpty()) {
          item {
            Box(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
              EmptyStateCard("Zero overdue tasks", "All tasks in the selected date window are on track.", showIllustration = false)
            }
          }
        } else {
          items(overdueList, key = { "ov_${it.id}" }) { a -> AssignmentReportRowCard(a, onClick = { onOpenTaskDetail(a.taskId) }) }
        }
      }

      ReportTab.PENDING -> {
        if (pendingList.isEmpty()) {
          item {
            Box(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
              EmptyStateCard("No pending tasks", "No pending assignments in the selected date window.", showIllustration = false)
            }
          }
        } else {
          items(pendingList, key = { "pend_${it.id}" }) { a -> AssignmentReportRowCard(a, onClick = { onOpenTaskDetail(a.taskId) }) }
        }
      }
    }
  }
}

@Composable
private fun MiniStatPill(
  label: String,
  count: Int,
  color: androidx.compose.ui.graphics.Color,
  modifier: Modifier = Modifier,
) {
  Surface(
    color = color.copy(alpha = 0.08f),
    shape = MaterialTheme.shapes.small,
    modifier = modifier.border(1.dp, color.copy(alpha = 0.25f), MaterialTheme.shapes.small),
  ) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp)) {
      Text(count.toString(), style = MaterialTheme.typography.titleMedium, color = color, fontWeight = FontWeight.Bold)
      Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
  }
}

@Composable
private fun BreakdownRowCard(
  title: String,
  subtitle: String,
  selected: Boolean,
  onClick: () -> Unit,
) {
  Card(
    colors = CardDefaults.cardColors(
      containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
      else MaterialTheme.colorScheme.surface,
    ),
    shape = MaterialTheme.shapes.medium,
    modifier = Modifier
      .widthIn(max = 760.dp)
      .fillMaxWidth()
      .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
      .clickable(onClick = onClick),
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
      Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
  }
}

@Composable
private fun AssignmentReportRowCard(
  assignment: TaskAssignment,
  onClick: () -> Unit,
) {
  val overdue = assignment.isOverdue()
  Card(
    colors = CardDefaults.cardColors(
      containerColor = if (overdue) StatusOverdueContainer else MaterialTheme.colorScheme.surface,
    ),
    shape = MaterialTheme.shapes.medium,
    modifier = Modifier
      .widthIn(max = 760.dp)
      .fillMaxWidth()
      .border(
        width = 1.dp,
        color = if (overdue) StatusOverdueBorder else MaterialTheme.colorScheme.outlineVariant,
        shape = MaterialTheme.shapes.medium,
      )
      .clickable(onClick = onClick),
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(
          text = "${assignment.taskCode} • ${assignment.employeeName}",
          style = MaterialTheme.typography.labelLarge,
          color = if (overdue) StatusOverdueText else MaterialTheme.colorScheme.primary,
        )
        StatusChip(status = assignment.statusEnum, isOverdue = overdue)
      }
      Text(
        text = assignment.taskTitle,
        style = MaterialTheme.typography.titleSmall,
        color = if (overdue) StatusOverdueText else MaterialTheme.colorScheme.onSurface,
      )
      Text(
        text = "${assignment.department} • Deadline: ${DateFormatUtils.formatDateTime(assignment.deadlineAt)}",
        style = MaterialTheme.typography.bodySmall,
        color = if (overdue) StatusOverdueText else MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}
