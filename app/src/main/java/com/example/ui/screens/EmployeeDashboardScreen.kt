package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.DateFormatUtils
import com.example.model.TaskAssignment
import com.example.model.TaskSorting
import com.example.model.TaskStatus
import com.example.model.UserProfile
import com.example.ui.components.AttentionIndicatorCard
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.SimpleHomeTaskCard
import com.example.ui.theme.StatusAssignedBorder
import com.example.ui.theme.StatusAssignedContainer
import com.example.ui.theme.StatusAssignedText
import com.example.ui.theme.StatusDueTodayBorder
import com.example.ui.theme.StatusDueTodayContainer
import com.example.ui.theme.StatusDueTodayText
import com.example.ui.theme.StatusOverdueBorder
import com.example.ui.theme.StatusOverdueContainer
import com.example.ui.theme.StatusOverdueText

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EmployeeDashboardScreen(
  profile: UserProfile,
  assignments: List<TaskAssignment>,
  currentUserId: String,
  onOpenTaskDetail: (String) -> Unit,
  onOpenTasksFiltered: (String) -> Unit = {},
  isBusy: Boolean = false,
  onQuickUpdateAssignment: (TaskAssignment, TaskStatus) -> Unit = { _, _ -> },
  modifier: Modifier = Modifier,
) {
  val myActiveAssignments = remember(assignments, currentUserId) {
    TaskSorting.sortAssignmentsOverdueFirst(
      assignments.filter {
        it.employeeId == currentUserId &&
          !it.statusEnum.isTerminal &&
          it.statusEnum != TaskStatus.COMPLETION_SUBMITTED
      },
    )
  }

  val overdueCount = remember(myActiveAssignments) { myActiveAssignments.count { it.isOverdue() } }
  val dueTodayCount = remember(myActiveAssignments) {
    myActiveAssignments.count { it.isDueToday() && !it.isOverdue() }
  }
  val awaitingAcceptanceCount = remember(myActiveAssignments) {
    myActiveAssignments.count { it.statusEnum == TaskStatus.ASSIGNED }
  }
  val recentTasks = remember(myActiveAssignments) { myActiveAssignments.take(5) }

  val firstName = remember(profile.name) {
    profile.name.trim().split(Regex("\\s+")).firstOrNull()?.takeIf { it.isNotBlank() } ?: "there"
  }
  val greeting = remember { timeAwareGreeting() }

  LazyColumn(
    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
    verticalArrangement = Arrangement.spacedBy(20.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    modifier = modifier.fillMaxSize(),
  ) {
    item {
      Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
          .widthIn(max = 680.dp)
          .fillMaxWidth()
          .testTag("employee_welcome_section"),
      ) {
        Text(
          text = "$greeting, $firstName",
          style = MaterialTheme.typography.headlineMedium,
          fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
          text = "Here's what needs your attention today.",
          style = MaterialTheme.typography.bodyLarge,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    val hasAttentionItems = overdueCount > 0 || dueTodayCount > 0 || awaitingAcceptanceCount > 0
    if (hasAttentionItems) {
      item {
        Row(
          horizontalArrangement = Arrangement.spacedBy(10.dp),
          modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
        ) {
          if (overdueCount > 0) {
            AttentionIndicatorCard(
              label = "Overdue",
              count = overdueCount,
              containerColor = StatusOverdueContainer,
              contentColor = StatusOverdueText,
              borderColor = StatusOverdueBorder,
              onClick = { onOpenTasksFiltered("OVERDUE") },
              modifier = Modifier.weight(1f),
            )
          }
          if (dueTodayCount > 0) {
            AttentionIndicatorCard(
              label = "Due Today",
              count = dueTodayCount,
              containerColor = StatusDueTodayContainer,
              contentColor = StatusDueTodayText,
              borderColor = StatusDueTodayBorder,
              onClick = { onOpenTasksFiltered("ALL") },
              modifier = Modifier.weight(1f),
            )
          }
          if (awaitingAcceptanceCount > 0) {
            AttentionIndicatorCard(
              label = "Awaiting Acceptance",
              count = awaitingAcceptanceCount,
              containerColor = StatusAssignedContainer,
              contentColor = StatusAssignedText,
              borderColor = StatusAssignedBorder,
              onClick = { onOpenTasksFiltered("ASSIGNED") },
              modifier = Modifier.weight(1f),
            )
          }
        }
      }
    }

    item {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
      ) {
        Text(
          text = "My Tasks",
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.SemiBold,
          color = MaterialTheme.colorScheme.onBackground,
        )
        TextButton(onClick = { onOpenTasksFiltered("ALL") }) {
          Text("View All")
        }
      }
    }

    if (recentTasks.isEmpty()) {
      item {
        Box(modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth()) {
          EmptyStateCard(
            title = "All caught up",
            subtitle = "You have no pending tasks right now.",
            showIllustration = false,
          )
        }
      }
    } else {
      items(recentTasks, key = { it.id }) { assignment ->
        Column(
          verticalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
        ) {
          SimpleHomeTaskCard(
            title = assignment.taskTitle,
            assigneeLabel = assignment.department.ifBlank { "My Assignment" },
            deadlineText = DateFormatUtils.formatDateTime(assignment.deadlineAt),
            status = assignment.statusEnum,
            isOverdue = assignment.isOverdue(),
            isDueToday = assignment.isDueToday(),
            onClick = { onOpenTaskDetail(assignment.taskId) },
          )

          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            if (assignment.statusEnum == TaskStatus.ASSIGNED) {
              OutlinedButton(
                onClick = { onQuickUpdateAssignment(assignment, TaskStatus.ACCEPTED) },
                enabled = !isBusy,
                modifier = Modifier.height(44.dp).testTag("emp_accept_${assignment.taskCode}"),
              ) {
                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Accept")
              }
            }
            if (assignment.statusEnum == TaskStatus.ASSIGNED || assignment.statusEnum == TaskStatus.ACCEPTED) {
              FilledTonalButton(
                onClick = { onQuickUpdateAssignment(assignment, TaskStatus.IN_PROGRESS) },
                enabled = !isBusy,
                modifier = Modifier.height(44.dp).testTag("emp_start_${assignment.taskCode}"),
              ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Start")
              }
            }
            Button(
              onClick = { onQuickUpdateAssignment(assignment, TaskStatus.COMPLETION_SUBMITTED) },
              enabled = !isBusy,
              modifier = Modifier.height(44.dp).testTag("emp_complete_${assignment.taskCode}"),
            ) {
              Icon(Icons.Default.DoneAll, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Complete")
            }
          }
        }
      }
    }
  }
}
