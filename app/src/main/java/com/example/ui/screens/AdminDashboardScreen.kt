package com.example.ui.screens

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.DateFormatUtils
import com.example.model.OrgUnit
import com.example.model.TaskAcceptanceCalculator
import com.example.model.TaskAssignment
import com.example.model.TaskItem
import com.example.model.TaskSorting
import com.example.model.TaskStatus
import com.example.model.TenantRole
import com.example.model.UserProfile
import com.example.model.UserRole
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
import java.util.Calendar

@Composable
fun AdminDashboardScreen(
  profile: UserProfile,
  effectiveRole: UserRole,
  tasks: List<TaskItem>,
  onCreateTask: () -> Unit,
  onOpenTaskDetail: (String) -> Unit,
  onOpenTasksFiltered: (String) -> Unit,
  assignments: List<TaskAssignment> = emptyList(),
  organizationName: String = "",
  tenantRole: TenantRole? = null,
  orgUnits: List<OrgUnit> = emptyList(),
  selectedUnitId: String = "",
  onSelectUnitId: (String) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val roleScopedTasks = remember(tasks, profile, effectiveRole, tenantRole) {
    val activeTenant = tenantRole ?: profile.tenantRoleEnum
    when {
      activeTenant == TenantRole.DEPARTMENT_HEAD && profile.department.isNotBlank() -> {
        tasks.filter {
          it.department.equals(profile.department, ignoreCase = true) ||
            it.createdBy == profile.userId.ifBlank { profile.id }
        }.ifEmpty { tasks }
      }
      effectiveRole == UserRole.MANAGER && !activeTenant.isOrgAdmin -> {
        val myUid = profile.userId.ifBlank { profile.id }
        tasks.filter { t ->
          t.createdBy == myUid ||
            myUid in t.managerUids ||
            (profile.primaryUnitId.isNotBlank() &&
              (t.unitId == profile.primaryUnitId || profile.primaryUnitId in t.unitHierarchyIds)) ||
            (profile.department.isNotBlank() && t.department.equals(profile.department, ignoreCase = true))
        }.ifEmpty { tasks }
      }
      else -> tasks
    }
  }

  val summariesByTaskKey = remember(roleScopedTasks, assignments) {
    roleScopedTasks.associate { task ->
      val key = task.id.ifBlank { task.taskCode }
      val taskAssignments = TaskAcceptanceCalculator.assignmentsForTask(task, assignments)
      key to TaskAcceptanceCalculator.summarize(task, taskAssignments)
    }
  }

  val sortedActiveTasks = remember(roleScopedTasks, summariesByTaskKey) {
    TaskSorting.sortTasksOverdueFirst(
      roleScopedTasks.filter { task ->
        val summary = summariesByTaskKey[task.id.ifBlank { task.taskCode }]
        !(summary?.effectiveStatus ?: task.statusEnum).isTerminal
      },
    )
  }
  val overdueCount = remember(sortedActiveTasks, summariesByTaskKey) {
    sortedActiveTasks.count { task ->
      val summary = summariesByTaskKey[task.id.ifBlank { task.taskCode }]
      val effective = summary?.effectiveStatus ?: task.statusEnum
      task.isOverdue() && !effective.isTerminal && effective != TaskStatus.COMPLETION_SUBMITTED
    }
  }
  val dueTodayCount = remember(sortedActiveTasks, summariesByTaskKey) {
    sortedActiveTasks.count { task ->
      val summary = summariesByTaskKey[task.id.ifBlank { task.taskCode }]
      val effective = summary?.effectiveStatus ?: task.statusEnum
      DateFormatUtils.isToday(task.deadlineAt) &&
        !task.isOverdue() &&
        !effective.isTerminal &&
        effective != TaskStatus.COMPLETION_SUBMITTED
    }
  }
  val awaitingAcceptanceCount = remember(sortedActiveTasks, summariesByTaskKey) {
    sortedActiveTasks.count { task ->
      val summary = summariesByTaskKey[task.id.ifBlank { task.taskCode }]
      summary?.isAwaitingAcceptance ?: (task.statusEnum == TaskStatus.ASSIGNED)
    }
  }
  val recentTasks = remember(sortedActiveTasks) { sortedActiveTasks.take(5) }

  val firstName = remember(profile.name) {
    profile.name.trim().split(Regex("\\s+")).firstOrNull()?.takeIf { it.isNotBlank() } ?: "there"
  }
  val greeting = remember { timeAwareGreeting() }

  var unitMenuExpanded by remember { mutableStateOf(false) }
  val selectedUnit = remember(orgUnits, selectedUnitId) {
    orgUnits.firstOrNull { (it.unitId.ifBlank { it.id }) == selectedUnitId }
  }

  LazyColumn(
    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
    verticalArrangement = Arrangement.spacedBy(20.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    modifier = modifier.fillMaxSize(),
  ) {
    // Clean Welcome Section + unobtrusive unit scope selector when applicable
    item {
      Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
          .widthIn(max = 680.dp)
          .fillMaxWidth()
          .testTag("home_welcome_section"),
      ) {
        if (orgUnits.isNotEmpty()) {
          Box {
            Surface(
              color = MaterialTheme.colorScheme.surface,
              shape = RoundedCornerShape(10.dp),
              border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
              modifier = Modifier
                .clickable { unitMenuExpanded = true }
                .testTag("home_unit_selector"),
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
              ) {
                Icon(
                  imageVector = Icons.Default.AccountTree,
                  contentDescription = "Scope",
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                  text = selectedUnit?.unitName ?: organizationName.ifBlank { "All Units" },
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.onSurface,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                  imageVector = Icons.Default.ArrowDropDown,
                  contentDescription = "Select unit",
                  tint = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.size(16.dp),
                )
              }
            }
            DropdownMenu(
              expanded = unitMenuExpanded,
              onDismissRequest = { unitMenuExpanded = false },
            ) {
              DropdownMenuItem(
                text = { Text("All Units") },
                onClick = {
                  onSelectUnitId("")
                  unitMenuExpanded = false
                },
              )
              orgUnits.forEach { u ->
                val uid = u.unitId.ifBlank { u.id }
                val indent = "  ".repeat(u.hierarchyDepth.coerceIn(0, 4))
                DropdownMenuItem(
                  text = { Text("$indent${u.unitName}") },
                  onClick = {
                    onSelectUnitId(uid)
                    unitMenuExpanded = false
                  },
                )
              }
            }
          }
          Spacer(Modifier.height(4.dp))
        }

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

    // Attention Summary — ONLY up to 3 compact coloured indicators, hidden when 0
    val hasAttentionItems = overdueCount > 0 || dueTodayCount > 0 || awaitingAcceptanceCount > 0
    if (hasAttentionItems) {
      item {
        Row(
          horizontalArrangement = Arrangement.spacedBy(10.dp),
          modifier = Modifier
            .widthIn(max = 680.dp)
            .fillMaxWidth()
            .testTag("home_attention_summary"),
        ) {
          if (overdueCount > 0) {
            AttentionIndicatorCard(
              label = "Overdue",
              count = overdueCount,
              containerColor = StatusOverdueContainer,
              contentColor = StatusOverdueText,
              borderColor = StatusOverdueBorder,
              onClick = { onOpenTasksFiltered("OVERDUE") },
              modifier = Modifier.weight(1f).testTag("attention_overdue_card"),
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
              modifier = Modifier.weight(1f).testTag("attention_due_today_card"),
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
              modifier = Modifier.weight(1f).testTag("attention_awaiting_card"),
            )
          }
        }
      }
    }

    // ONE Primary Action
    item {
      Button(
        onClick = onCreateTask,
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
          containerColor = MaterialTheme.colorScheme.primary,
          contentColor = MaterialTheme.colorScheme.onPrimary,
        ),
        modifier = Modifier
          .widthIn(max = 680.dp)
          .fillMaxWidth()
          .height(52.dp)
          .testTag("admin_create_task_button"),
      ) {
        Icon(Icons.Default.Add, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(
          text = "CREATE NEW TASK",
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.Bold,
        )
      }
    }

    // Recent Tasks (3-5 active tasks + View All)
    item {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
      ) {
        Text(
          text = "Recent Tasks",
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.SemiBold,
          color = MaterialTheme.colorScheme.onBackground,
        )
        TextButton(
          onClick = { onOpenTasksFiltered("ALL") },
          modifier = Modifier.testTag("home_view_all_tasks_btn"),
        ) {
          Text("View All")
        }
      }
    }

    if (recentTasks.isEmpty()) {
      item {
        Box(modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth()) {
          EmptyStateCard(
            title = "All caught up",
            subtitle = "Tap CREATE NEW TASK above whenever you're ready to assign work.",
            showIllustration = false,
          )
        }
      }
    } else {
      items(recentTasks, key = { "recent_${it.id.ifBlank { it.taskCode }}" }) { task ->
        val summary = summariesByTaskKey[task.id.ifBlank { task.taskCode }]
          ?: TaskAcceptanceCalculator.summarize(task, emptyList())
        val effectiveStatus = summary.effectiveStatus
        val overdue = task.isOverdue() &&
          !effectiveStatus.isTerminal &&
          effectiveStatus != TaskStatus.COMPLETION_SUBMITTED
        val dueToday = !overdue &&
          !effectiveStatus.isTerminal &&
          effectiveStatus != TaskStatus.COMPLETION_SUBMITTED &&
          DateFormatUtils.isToday(task.deadlineAt)
        val assignee = task.assignedEmployeeNames.firstOrNull()?.takeIf { it.isNotBlank() }
          ?.let { first ->
            if (task.assignedEmployeeNames.size > 1) "$first +${task.assignedEmployeeNames.size - 1}"
            else first
          }
          ?: task.teamName.ifBlank { "Unassigned" }

        Box(modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth()) {
          SimpleHomeTaskCard(
            title = task.title,
            assigneeLabel = assignee,
            deadlineText = DateFormatUtils.formatDateTime(task.deadlineAt),
            status = effectiveStatus,
            isOverdue = overdue,
            isDueToday = dueToday,
            acceptanceSummary = summary.acceptanceSummaryLabel,
            acceptanceTag = "home_task_acceptance_${task.taskCode}",
            onClick = { onOpenTaskDetail(task.id) },
            modifier = Modifier.testTag("home_task_card_${task.taskCode}"),
          )
        }
      }
    }
  }
}

internal fun timeAwareGreeting(): String {
  val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
  return when {
    hour < 12 -> "Good morning"
    hour < 17 -> "Good afternoon"
    else -> "Good evening"
  }
}
