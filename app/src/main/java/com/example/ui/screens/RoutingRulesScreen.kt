package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Rule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.IntegrationSettingsDoc
import com.example.model.RoutingRule
import com.example.model.UserProfile
import com.example.model.UserRole
import com.example.ui.components.EmptyStateCard
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusSuccessContainer

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoutingRulesScreen(
  rules: List<RoutingRule>,
  users: List<UserProfile>,
  departments: List<String>,
  integrationSettings: IntegrationSettingsDoc,
  effectiveRole: UserRole,
  isBusy: Boolean,
  onNavigateBack: () -> Unit,
  onSaveAutomationSettings: (autoAssignMode: Boolean, requireManagerVerification: Boolean) -> Unit,
  onSaveRule: (
    existingId: String?,
    name: String,
    department: String,
    requiredDesignation: String,
    requiredSkills: List<String>,
    preferredEmployeeIds: List<String>,
    priority: Int,
    autoAssignEnabled: Boolean,
    maxOpenTasksThreshold: Int,
    preferSameDepartment: Boolean,
    preferAvailableOnly: Boolean,
    active: Boolean,
    onDone: () -> Unit,
  ) -> Unit,
  onDeleteRule: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler { onNavigateBack() }

  var autoAssignMode by remember(integrationSettings.autoAssignMode) {
    mutableStateOf(integrationSettings.autoAssignMode)
  }
  var requireManagerVerification by remember(integrationSettings.requireManagerVerificationForCompletion) {
    mutableStateOf(integrationSettings.requireManagerVerificationForCompletion)
  }
  var showEditor by remember { mutableStateOf(false) }
  var editingRule by remember { mutableStateOf<RoutingRule?>(null) }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text("Admin Routing Rules") },
        navigationIcon = {
          IconButton(onClick = onNavigateBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
          }
        },
      )
    },
    floatingActionButton = {
      if (effectiveRole == UserRole.ADMIN) {
        FloatingActionButton(
          onClick = {
            editingRule = null
            showEditor = true
          },
          containerColor = MaterialTheme.colorScheme.primary,
          contentColor = MaterialTheme.colorScheme.onPrimary,
          modifier = Modifier.testTag("add_routing_rule_fab"),
        ) {
          Icon(Icons.Default.Add, contentDescription = "Add Routing Rule")
        }
      }
    },
    modifier = modifier.fillMaxSize(),
  ) { innerPadding ->
    LazyColumn(
      contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 92.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      modifier = Modifier.fillMaxSize().padding(innerPadding),
    ) {
      // Global AI & WhatsApp Automation Controls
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
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(Icons.Default.Rule, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
              Spacer(Modifier.width(8.dp))
              Text("Automation & Completion Policy", style = MaterialTheme.typography.titleMedium)
            }
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text("AI Auto-Assign Mode", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text(
                  "Pre-select & flag high-confidence single matches when a routing rule enables auto-assign.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Switch(
                checked = autoAssignMode,
                enabled = effectiveRole == UserRole.ADMIN,
                onCheckedChange = { autoAssignMode = it },
                modifier = Modifier.testTag("auto_assign_mode_switch"),
              )
            }
            HorizontalDivider()
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text("Require Manager Verification on WhatsApp Completion", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text(
                  "When enabled, WhatsApp completion updates move tasks to Completion Submitted for manager review; when disabled, tasks move directly to Completed.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Switch(
                checked = requireManagerVerification,
                enabled = effectiveRole == UserRole.ADMIN,
                onCheckedChange = { requireManagerVerification = it },
                modifier = Modifier.testTag("require_manager_verification_switch"),
              )
            }
            if (effectiveRole == UserRole.ADMIN) {
              Button(
                onClick = { onSaveAutomationSettings(autoAssignMode, requireManagerVerification) },
                enabled = !isBusy,
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("save_automation_settings_button"),
              ) {
                Text("Save Global Automation Policy")
              }
            }
          }
        }
      }

      item {
        Text(
          text = "Department & Skill Routing Rules (${rules.size})",
          style = MaterialTheme.typography.titleMedium,
          modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
        )
      }

      if (rules.isEmpty()) {
        item {
          Box(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
            EmptyStateCard(
              title = "No routing rules yet",
              subtitle = "Add rules mapping departments, designations, and skills to preferred assignees & workload thresholds.",
              showIllustration = false,
            )
          }
        }
      } else {
        items(rules, key = { it.id.ifBlank { it.ruleId } }) { rule ->
          Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
              .widthIn(max = 760.dp)
              .fillMaxWidth()
              .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
          ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(rule.name, style = MaterialTheme.typography.titleMedium)
                  Text(
                    text = "Dept: ${rule.department.ifBlank { "Any" }} • Priority: ${rule.priority}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
                if (rule.autoAssignEnabled) {
                  Surface(color = StatusSuccessContainer, shape = MaterialTheme.shapes.extraSmall) {
                    Text(
                      text = "AUTO-ASSIGN",
                      color = StatusSuccess,
                      style = MaterialTheme.typography.labelSmall,
                      fontWeight = FontWeight.Bold,
                      modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                  }
                }
              }

              if (rule.requiredDesignation.isNotBlank()) {
                Text("Designation: ${rule.requiredDesignation}", style = MaterialTheme.typography.bodySmall)
              }
              if (rule.requiredSkills.isNotEmpty()) {
                Text("Skills: ${rule.requiredSkills.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
              }
              Text(
                text = "Max open tasks: ${rule.maxOpenTasksThreshold} • Preferred staff: ${rule.preferredEmployeeIds.size} • Active: ${rule.active}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
              )

              if (effectiveRole == UserRole.ADMIN) {
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                  IconButton(
                    onClick = {
                      editingRule = rule
                      showEditor = true
                    },
                  ) {
                    Icon(Icons.Default.Edit, contentDescription = "Edit Rule")
                  }
                  IconButton(
                    onClick = { onDeleteRule(rule.id.ifBlank { rule.ruleId }) },
                  ) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete Rule", tint = StatusDanger)
                  }
                }
              }
            }
          }
        }
      }
    }
  }

  if (showEditor) {
    RoutingRuleEditorDialog(
      initial = editingRule,
      users = users.filter { it.active },
      departments = departments,
      isBusy = isBusy,
      onDismiss = { showEditor = false },
      onSave = { name, dept, desig, skills, prefIds, prio, autoAssign, maxTasks, sameDept, availOnly, active ->
        onSaveRule(
          editingRule?.id?.ifBlank { editingRule?.ruleId },
          name,
          dept,
          desig,
          skills,
          prefIds,
          prio,
          autoAssign,
          maxTasks,
          sameDept,
          availOnly,
          active,
        ) {
          showEditor = false
        }
      },
    )
  }
}

@Composable
private fun RoutingRuleEditorDialog(
  initial: RoutingRule?,
  users: List<UserProfile>,
  departments: List<String>,
  isBusy: Boolean,
  onDismiss: () -> Unit,
  onSave: (
    name: String,
    department: String,
    requiredDesignation: String,
    requiredSkills: List<String>,
    preferredEmployeeIds: List<String>,
    priority: Int,
    autoAssignEnabled: Boolean,
    maxOpenTasksThreshold: Int,
    preferSameDepartment: Boolean,
    preferAvailableOnly: Boolean,
    active: Boolean,
  ) -> Unit,
) {
  var name by remember { mutableStateOf(initial?.name ?: "") }
  var department by remember { mutableStateOf(initial?.department?.ifBlank { null } ?: (departments.firstOrNull() ?: "Operations")) }
  var designation by remember { mutableStateOf(initial?.requiredDesignation ?: "") }
  var skillsText by remember { mutableStateOf(initial?.requiredSkills?.joinToString(", ") ?: "") }
  var priorityText by remember { mutableStateOf((initial?.priority ?: 50).toString()) }
  var maxTasksText by remember { mutableStateOf((initial?.maxOpenTasksThreshold ?: 5).toString()) }
  var autoAssignEnabled by remember { mutableStateOf(initial?.autoAssignEnabled ?: true) }
  var preferSameDepartment by remember { mutableStateOf(initial?.preferSameDepartment ?: true) }
  var preferAvailableOnly by remember { mutableStateOf(initial?.preferAvailableOnly ?: true) }
  var active by remember { mutableStateOf(initial?.active ?: true) }
  var deptMenuOpen by remember { mutableStateOf(false) }
  var errorText by remember { mutableStateOf<String?>(null) }

  val preferredIds = remember {
    mutableStateListOf<String>().apply { addAll(initial?.preferredEmployeeIds ?: emptyList()) }
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(if (initial == null) "Create Routing Rule" else "Edit Routing Rule") },
    text = {
      Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.verticalScroll(rememberScrollState()),
      ) {
        OutlinedTextField(
          value = name,
          onValueChange = { name = it },
          label = { Text("Rule Name *") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("rule_name_input"),
        )
        Box(modifier = Modifier.fillMaxWidth()) {
          OutlinedTextField(
            value = department,
            onValueChange = {},
            readOnly = true,
            label = { Text("Department") },
            trailingIcon = {
              TextButton(onClick = { deptMenuOpen = true }) { Text("Pick") }
            },
            modifier = Modifier.fillMaxWidth(),
          )
          DropdownMenu(expanded = deptMenuOpen, onDismissRequest = { deptMenuOpen = false }) {
            departments.forEach { d ->
              DropdownMenuItem(
                text = { Text(d) },
                onClick = {
                  department = d
                  deptMenuOpen = false
                },
              )
            }
          }
        }
        OutlinedTextField(
          value = designation,
          onValueChange = { designation = it },
          label = { Text("Required Designation") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = skillsText,
          onValueChange = { skillsText = it },
          label = { Text("Required Skills (comma-separated)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(
            value = priorityText,
            onValueChange = { priorityText = it.filter { ch -> ch.isDigit() } },
            label = { Text("Priority (0-1000)") },
            singleLine = true,
            modifier = Modifier.weight(1f),
          )
          OutlinedTextField(
            value = maxTasksText,
            onValueChange = { maxTasksText = it.filter { ch -> ch.isDigit() } },
            label = { Text("Max Open Tasks") },
            singleLine = true,
            modifier = Modifier.weight(1f),
          )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text("Auto-assign single match", modifier = Modifier.weight(1f))
          Switch(checked = autoAssignEnabled, onCheckedChange = { autoAssignEnabled = it })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text("Prefer available staff only", modifier = Modifier.weight(1f))
          Switch(checked = preferAvailableOnly, onCheckedChange = { preferAvailableOnly = it })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text("Rule Active", modifier = Modifier.weight(1f))
          Switch(checked = active, onCheckedChange = { active = it })
        }

        if (users.isNotEmpty()) {
          Text("Preferred Employees (${preferredIds.size})", style = MaterialTheme.typography.labelLarge)
          users.take(15).forEach { emp ->
            val uid = emp.userId.ifBlank { emp.id }
            val checked = preferredIds.contains(uid)
            Row(
              verticalAlignment = Alignment.CenterVertically,
              modifier = Modifier
                .fillMaxWidth()
                .clickable {
                  if (checked) preferredIds.remove(uid) else preferredIds.add(uid)
                },
            ) {
              Checkbox(
                checked = checked,
                onCheckedChange = {
                  if (checked) preferredIds.remove(uid) else preferredIds.add(uid)
                },
              )
              Text("${emp.name} (${emp.department})", style = MaterialTheme.typography.bodySmall)
            }
          }
        }

        if (errorText != null) {
          Text(errorText!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          if (name.isBlank()) {
            errorText = "Rule name is required."
          } else {
            val skills = skillsText.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            val prio = (priorityText.toIntOrNull() ?: 50).coerceIn(0, 1000)
            val maxT = (maxTasksText.toIntOrNull() ?: 5).coerceIn(1, 100)
            onSave(
              name,
              department,
              designation,
              skills,
              preferredIds.toList(),
              prio,
              autoAssignEnabled,
              maxT,
              preferSameDepartment,
              preferAvailableOnly,
              active,
            )
          }
        },
        enabled = !isBusy,
        modifier = Modifier.testTag("save_routing_rule_button"),
      ) { Text("Save Rule") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    },
  )
}
