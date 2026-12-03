package com.example.ui.screens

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.DateFormatUtils
import com.example.model.TaskAssignment
import com.example.model.TaskStatus
import com.example.model.Team
import com.example.model.UserProfile
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.StatusChip
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusSuccess
import com.example.viewmodel.EmployeePerformanceRow
import com.example.viewmodel.ReportDateRange
import com.example.viewmodel.TeamPerformanceRow

private enum class ReportTab(val label: String) {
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
  modifier: Modifier = Modifier,
) {
  var selectedDateRange by remember { mutableStateOf(ReportDateRange.ALL) }
  var selectedReportTab by remember { mutableStateOf(ReportTab.EMPLOYEE_WISE) }

  val rangedAssignments = remember(assignments, selectedDateRange) {
    filterAssignmentsByRange(assignments, selectedDateRange)
  }
  val totalCount = rangedAssignments.size
  val completedCount = rangedAssignments.count { it.statusEnum == TaskStatus.APPROVED }
  val overdueList = remember(rangedAssignments) { rangedAssignments.filter { it.isOverdue() } }
  val pendingList = remember(rangedAssignments) {
    rangedAssignments.filter { it.statusEnum.isPendingWork || it.statusEnum == TaskStatus.COMPLETION_SUBMITTED }
  }
  val completionPct = if (totalCount == 0) 0 else ((completedCount * 100f) / totalCount).toInt()

  val employeeRows = remember(users, assignments, selectedDateRange) {
    computeEmployeePerformance(users, assignments, selectedDateRange)
  }
  val teamRows = remember(teams, assignments, selectedDateRange) {
    computeTeamPerformance(teams, assignments, selectedDateRange)
  }

  LazyColumn(
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    modifier = modifier.fillMaxSize(),
  ) {
    item {
      Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
      ) {
        Text("Performance & Operations Reports", style = MaterialTheme.typography.headlineSmall)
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

    // Overall Completion Summary Card
    item {
      Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
          .widthIn(max = 760.dp)
          .fillMaxWidth()
          .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column {
              Text("Completion Rate (${selectedDateRange.label})", style = MaterialTheme.typography.titleMedium)
              Text(
                text = "$completedCount of $totalCount assignments approved",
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
          Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text("Pending: ${pendingList.size}", style = MaterialTheme.typography.labelLarge)
            Text(
              text = "Overdue: ${overdueList.size}",
              style = MaterialTheme.typography.labelLarge,
              color = StatusDanger,
            )
          }
        }
      }
    }

    // Report category chips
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
              modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
            ) {
              Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                  horizontalArrangement = Arrangement.SpaceBetween,
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(row.name, style = MaterialTheme.typography.titleMedium)
                    Text(row.department, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                  }
                  Text(
                    text = "${row.completionPercent}%",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                  )
                }
                LinearProgressIndicator(
                  progress = { row.completionPercent / 100f },
                  modifier = Modifier.fillMaxWidth().height(6.dp),
                )
                Text(
                  text = "Assigned: ${row.totalAssigned} • Approved: ${row.completed} • Pending: ${row.pending} • Overdue: ${row.overdue}",
                  style = MaterialTheme.typography.bodySmall,
                )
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
              modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
            ) {
              Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                  horizontalArrangement = Arrangement.SpaceBetween,
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(row.teamName, style = MaterialTheme.typography.titleMedium)
                    Text(
                      text = "${row.department} • Leader: ${row.leaderName} (${row.memberCount} members)",
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                  Text(
                    text = "${row.completionPercent}%",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                  )
                }
                LinearProgressIndicator(
                  progress = { row.completionPercent / 100f },
                  modifier = Modifier.fillMaxWidth().height(6.dp),
                )
                Text(
                  text = "Tasks: ${row.totalAssigned} • Approved: ${row.completed} • Overdue: ${row.overdue}",
                  style = MaterialTheme.typography.bodySmall,
                )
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
          items(overdueList, key = { "ov_${it.id}" }) { a ->
            AssignmentReportRowCard(a, onClick = { onOpenTaskDetail(a.taskId) })
          }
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
          items(pendingList, key = { "pend_${it.id}" }) { a ->
            AssignmentReportRowCard(a, onClick = { onOpenTaskDetail(a.taskId) })
          }
        }
      }
    }
  }
}

@Composable
private fun AssignmentReportRowCard(
  assignment: TaskAssignment,
  onClick: () -> Unit,
) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    shape = MaterialTheme.shapes.medium,
    modifier = Modifier
      .widthIn(max = 760.dp)
      .fillMaxWidth()
      .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
      .clickable(onClick = onClick),
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text(
          text = "${assignment.taskCode} • ${assignment.employeeName}",
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.primary,
        )
        StatusChip(status = assignment.statusEnum, isOverdue = assignment.isOverdue())
      }
      Text(assignment.taskTitle, style = MaterialTheme.typography.titleSmall)
      Text(
        text = "${assignment.department} • Deadline: ${DateFormatUtils.formatDateTime(assignment.deadlineAt)}",
        style = MaterialTheme.typography.bodySmall,
        color = if (assignment.isOverdue()) StatusDanger else MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}
