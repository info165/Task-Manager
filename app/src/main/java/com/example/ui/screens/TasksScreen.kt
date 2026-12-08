package com.example.ui.screens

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.OrgUnit
import com.example.model.TaskAcceptanceCalculator
import com.example.model.TaskAssignment
import com.example.model.TaskItem
import com.example.model.TaskPriority
import com.example.model.TaskSorting
import com.example.model.UserRole
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.SearchFieldBar
import com.example.ui.components.TaskSummaryCard

enum class TaskFilterTab(val label: String, val key: String) {
  ALL("All Tasks", "ALL"),
  ASSIGNED("Assigned", "ASSIGNED"),
  ACCEPTED("Accepted", "ACCEPTED"),
  IN_PROGRESS("In Progress", "IN_PROGRESS"),
  BLOCKED("Blocked", "BLOCKED"),
  DECLINED("Declined", "DECLINED"),
  COMPLETION_SUBMITTED("Completion Submitted", "COMPLETION_SUBMITTED"),
  APPROVED("Completed & Approved", "APPROVED"),
  OVERDUE("Overdue", "OVERDUE"),
}

@Composable
fun TasksScreen(
  tasks: List<TaskItem>,
  departments: List<String>,
  effectiveRole: UserRole,
  initialFilterKey: String,
  onCreateTask: () -> Unit,
  onOpenTaskDetail: (String) -> Unit,
  assignments: List<TaskAssignment> = emptyList(),
  orgUnits: List<OrgUnit> = emptyList(),
  selectedUnitId: String = "",
  onSelectUnitId: (String) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  var searchQuery by remember { mutableStateOf("") }
  var selectedTab by remember(initialFilterKey) {
    mutableStateOf(
      TaskFilterTab.entries.firstOrNull { it.key == initialFilterKey } ?: TaskFilterTab.ALL
    )
  }
  var selectedPriority by remember { mutableStateOf<TaskPriority?>(null) }
  var selectedDepartment by remember { mutableStateOf<String?>(null) }

  val summariesByTaskKey = remember(tasks, assignments) {
    tasks.associate { task ->
      val key = task.id.ifBlank { task.taskCode }
      val taskAssignments = TaskAcceptanceCalculator.assignmentsForTask(task, assignments)
      key to TaskAcceptanceCalculator.summarize(task, taskAssignments)
    }
  }

  val filteredTasks = remember(
    tasks,
    summariesByTaskKey,
    searchQuery,
    selectedTab,
    selectedPriority,
    selectedDepartment,
  ) {
    val matching = tasks.filter { task ->
      val key = task.id.ifBlank { task.taskCode }
      val summary = summariesByTaskKey[key] ?: TaskAcceptanceCalculator.summarize(task, emptyList())
      val matchesTab = TaskAcceptanceCalculator.matchesFilterKey(selectedTab.key, task, summary)
      val matchesPriority = selectedPriority == null || task.priorityEnum == selectedPriority
      val matchesDept = selectedDepartment == null || task.department.equals(selectedDepartment, ignoreCase = true)
      val q = searchQuery.trim().lowercase()
      val matchesQuery = q.isEmpty() ||
        task.taskCode.lowercase().contains(q) ||
        task.title.lowercase().contains(q) ||
        task.department.lowercase().contains(q) ||
        task.unitName.lowercase().contains(q) ||
        task.assignedEmployeeNames.any { it.lowercase().contains(q) }
      matchesTab && matchesPriority && matchesDept && matchesQuery
    }
    TaskSorting.sortTasksOverdueFirst(matching)
  }

  Scaffold(
    containerColor = MaterialTheme.colorScheme.background,
    floatingActionButton = {
      if (effectiveRole == UserRole.ADMIN || effectiveRole == UserRole.MANAGER) {
        FloatingActionButton(
          onClick = onCreateTask,
          containerColor = MaterialTheme.colorScheme.primary,
          contentColor = MaterialTheme.colorScheme.onPrimary,
          modifier = Modifier.testTag("tasks_fab_create"),
        ) {
          Icon(Icons.Default.Add, contentDescription = "Create Task")
        }
      }
    },
    modifier = modifier.fillMaxSize(),
  ) { innerPadding ->
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding),
    ) {
      Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
          .widthIn(max = 760.dp)
          .fillMaxWidth()
          .padding(horizontal = 16.dp, vertical = 12.dp),
      ) {
        Row(
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = "Tasks & Operations",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
          )
          Text(
            text = "${filteredTasks.size} task(s)",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
          )
        }

        SearchFieldBar(
          query = searchQuery,
          onQueryChange = { searchQuery = it },
          placeholder = "Search by ID, title, employee, dept, unit",
          testTag = "tasks_search_field",
        )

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

        // Status Tabs
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          items(TaskFilterTab.entries) { tab ->
            FilterChip(
              selected = selectedTab == tab,
              onClick = { selectedTab = tab },
              label = { Text(tab.label) },
              modifier = Modifier.testTag("task_tab_${tab.key}"),
            )
          }
        }

        // Priority & Department quick filters
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          items(TaskPriority.entries) { prio ->
            FilterChip(
              selected = selectedPriority == prio,
              onClick = {
                selectedPriority = if (selectedPriority == prio) null else prio
              },
              label = { Text(prio.label) },
            )
          }
          items(departments) { dept ->
            FilterChip(
              selected = selectedDepartment == dept,
              onClick = {
                selectedDepartment = if (selectedDepartment == dept) null else dept
              },
              label = { Text(dept) },
            )
          }
        }
      }

      LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 92.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxSize(),
      ) {
        if (filteredTasks.isEmpty()) {
          item {
            Spacer(Modifier.height(8.dp))
            Box(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
              EmptyStateCard(
                title = "No matching tasks",
                subtitle = "Try clearing your filters or create a new task.",
              )
            }
          }
        } else {
          items(filteredTasks, key = { it.id.ifBlank { it.taskCode } }) { task ->
            val summary = summariesByTaskKey[task.id.ifBlank { task.taskCode }]
              ?: TaskAcceptanceCalculator.summarize(task, emptyList())
            Box(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
              TaskSummaryCard(
                task = task,
                effectiveStatus = summary.effectiveStatus,
                acceptanceSummary = summary.acceptanceSummaryLabel,
                onClick = { onOpenTaskDetail(task.id) },
              )
            }
          }
        }
      }
    }
  }
}
