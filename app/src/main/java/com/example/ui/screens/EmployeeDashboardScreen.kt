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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.PendingActions
import androidx.compose.material.icons.filled.Today
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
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
import com.example.model.UserProfile
import com.example.model.UserRole
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.MetricKpiCard
import com.example.ui.components.PriorityBadge
import com.example.ui.components.RoleBadge
import com.example.ui.components.StatusChip
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusInfo
import com.example.ui.theme.StatusPurple
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.viewmodel.EmployeeDashboardMetrics

private enum class EmployeeTaskBucket(val label: String) {
  MY_TASKS("My Tasks"),
  TODAY("Today's Tasks"),
  UPCOMING("Upcoming Deadlines"),
  PENDING("Pending"),
  COMPLETED("Completed"),
  OVERDUE("Overdue"),
}

@Composable
fun EmployeeDashboardScreen(
  profile: UserProfile,
  metrics: EmployeeDashboardMetrics,
  assignments: List<TaskAssignment>,
  currentUserId: String,
  onOpenTaskDetail: (String) -> Unit,
  organizationName: String = "",
  modifier: Modifier = Modifier,
) {
  var selectedBucket by remember { mutableStateOf(EmployeeTaskBucket.MY_TASKS) }

  val myAssignments = remember(assignments, currentUserId) {
    assignments.filter { it.employeeId == currentUserId }
  }

  val visibleAssignments = remember(myAssignments, selectedBucket) {
    when (selectedBucket) {
      EmployeeTaskBucket.MY_TASKS -> myAssignments
      EmployeeTaskBucket.TODAY -> myAssignments.filter { DateFormatUtils.isToday(it.deadlineAt) && !it.statusEnum.isTerminal }
      EmployeeTaskBucket.UPCOMING -> myAssignments.filter { DateFormatUtils.isWithinNextDays(it.deadlineAt, 3) && !it.statusEnum.isTerminal }
      EmployeeTaskBucket.PENDING -> myAssignments.filter { it.statusEnum.isPendingWork || it.statusEnum == TaskStatus.COMPLETION_SUBMITTED }
      EmployeeTaskBucket.COMPLETED -> myAssignments.filter { it.statusEnum == TaskStatus.APPROVED }
      EmployeeTaskBucket.OVERDUE -> myAssignments.filter { it.isOverdue() }
    }
  }

  LazyColumn(
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    modifier = modifier.fillMaxSize(),
  ) {
    item {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Hello, ${profile.name}",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
          )
          val orgPrefix = if (organizationName.isNotBlank()) "$organizationName • " else ""
          Text(
            text = "$orgPrefix${profile.department} • WhatsApp: ${profile.whatsappNumber.ifBlank { "Not configured" }}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        RoleBadge(role = UserRole.EMPLOYEE)
      }
    }

    // 6 Employee Dashboard KPI cards
    item {
      Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
      ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
          MetricKpiCard(
            title = "My Tasks",
            value = metrics.myTasksCount.toString(),
            icon = Icons.AutoMirrored.Filled.Assignment,
            accentColor = StatusInfo,
            onClick = { selectedBucket = EmployeeTaskBucket.MY_TASKS },
            modifier = Modifier.weight(1f),
          )
          MetricKpiCard(
            title = "Today's Tasks",
            value = metrics.todaysTasksCount.toString(),
            icon = Icons.Default.Today,
            accentColor = StatusPurple,
            onClick = { selectedBucket = EmployeeTaskBucket.TODAY },
            modifier = Modifier.weight(1f),
          )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
          MetricKpiCard(
            title = "Upcoming Deadlines",
            value = metrics.upcomingDeadlinesCount.toString(),
            icon = Icons.Default.Event,
            accentColor = StatusInfo,
            onClick = { selectedBucket = EmployeeTaskBucket.UPCOMING },
            modifier = Modifier.weight(1f),
          )
          MetricKpiCard(
            title = "Pending Tasks",
            value = metrics.pendingTasksCount.toString(),
            icon = Icons.Default.PendingActions,
            accentColor = StatusWarning,
            onClick = { selectedBucket = EmployeeTaskBucket.PENDING },
            modifier = Modifier.weight(1f),
          )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
          MetricKpiCard(
            title = "Completed Tasks",
            value = metrics.completedTasksCount.toString(),
            icon = Icons.Default.CheckCircle,
            accentColor = StatusSuccess,
            onClick = { selectedBucket = EmployeeTaskBucket.COMPLETED },
            modifier = Modifier.weight(1f),
          )
          MetricKpiCard(
            title = "Overdue Tasks",
            value = metrics.overdueTasksCount.toString(),
            icon = Icons.Default.Error,
            accentColor = StatusDanger,
            onClick = { selectedBucket = EmployeeTaskBucket.OVERDUE },
            modifier = Modifier.weight(1f),
          )
        }
      }
    }

    item {
      LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
      ) {
        items(EmployeeTaskBucket.entries) { bucket ->
          FilterChip(
            selected = selectedBucket == bucket,
            onClick = { selectedBucket = bucket },
            label = { Text(bucket.label) },
          )
        }
      }
    }

    if (visibleAssignments.isEmpty()) {
      item {
        Box(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
          EmptyStateCard(
            title = "No tasks in ${selectedBucket.label}",
            subtitle = "Assigned tasks and deadlines from your manager will appear here automatically.",
          )
        }
      }
    } else {
      items(visibleAssignments, key = { it.id }) { assignment ->
        val overdue = assignment.isOverdue()
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          shape = MaterialTheme.shapes.medium,
          modifier = Modifier
            .widthIn(max = 760.dp)
            .fillMaxWidth()
            .border(
              1.dp,
              if (overdue) StatusDanger.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outlineVariant,
              MaterialTheme.shapes.medium,
            )
            .clickable { onOpenTaskDetail(assignment.taskId) },
        ) {
          Column(modifier = Modifier.padding(16.dp)) {
            Row(
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                text = assignment.taskCode,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
              )
              Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PriorityBadge(priority = assignment.priorityEnum)
                StatusChip(status = assignment.statusEnum, isOverdue = overdue)
              }
            }
            Spacer(Modifier.height(8.dp))
            Text(
              text = assignment.taskTitle,
              style = MaterialTheme.typography.titleMedium,
              color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(6.dp))
            Row(
              horizontalArrangement = Arrangement.SpaceBetween,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                text = assignment.department,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Spacer(Modifier.width(8.dp))
              Text(
                text = "Due ${DateFormatUtils.formatDateTime(assignment.deadlineAt)}",
                style = MaterialTheme.typography.labelMedium,
                color = if (overdue) StatusDanger else MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }
    }
  }
}
