package com.example.ui.screens

import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.example.model.HierarchyLevelConfig
import com.example.model.HierarchyTemplateSummary
import com.example.model.OrgType
import com.example.model.OrgUnit
import com.example.model.OrgUnitType
import com.example.model.Organization
import com.example.model.UserProfile
import com.example.model.UserRole
import com.example.ui.components.EmptyStateCard
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun OrgHierarchyScreen(
  organization: Organization?,
  orgUnits: List<OrgUnit>,
  users: List<UserProfile>,
  templates: List<HierarchyTemplateSummary>,
  effectiveRole: UserRole,
  isBusy: Boolean,
  onNavigateBack: () -> Unit,
  onLoadTemplates: () -> Unit,
  onApplyTemplate: (String) -> Unit,
  onCreateOrgUnit: (
    parentUnitId: String,
    parentUnitName: String,
    unitType: OrgUnitType,
    unitName: String,
    unitCode: String,
    headUserId: String,
    onDone: () -> Unit,
  ) -> Unit,
  onSaveHierarchyLevels: (List<HierarchyLevelConfig>) -> Unit,
  modifier: Modifier = Modifier,
) {
  LaunchedEffect(Unit) {
    onLoadTemplates()
  }

  val fallbackTemplates = remember {
    listOf(
      HierarchyTemplateSummary(
        templateId = "RAILWAY_ZONAL",
        name = "Indian Railways — Zonal & Divisional Matrix",
        orgType = OrgType.RAILWAY_GOVERNMENT.name,
        description = "Zonal Railway -> HQ & Divisions (DRM) -> Branches -> Stations, Workshops & Depots.",
        unitCount = 12,
      ),
      HierarchyTemplateSummary(
        templateId = "CORPORATE_MULTI_BRANCH",
        name = "Corporate Multi-Branch",
        orgType = OrgType.CORPORATE.name,
        description = "Headquarters -> Regional Offices -> Branches & Operational Teams.",
        unitCount = 4,
      ),
      HierarchyTemplateSummary(
        templateId = "MANUFACTURING_PLANTS",
        name = "Manufacturing Plants",
        orgType = OrgType.MANUFACTURING.name,
        description = "Central HQ -> Plants -> Workshops & Production Sections.",
        unitCount = 3,
      ),
      HierarchyTemplateSummary(
        templateId = "EDUCATION_GROUP",
        name = "Education Group",
        orgType = OrgType.EDUCATION.name,
        description = "Group HQ -> Campuses -> Academic & Operational Units.",
        unitCount = 2,
      ),
      HierarchyTemplateSummary(
        templateId = "SERVICES_NETWORK",
        name = "Field & Services Network",
        orgType = OrgType.SERVICES.name,
        description = "Central HQ -> City Clusters -> Service Depots.",
        unitCount = 2,
      ),
    )
  }
  val activeTemplates = if (templates.isNotEmpty()) templates else fallbackTemplates

  var showAddUnitDialog by remember { mutableStateOf(false) }
  var showLevelsEditor by remember { mutableStateOf(false) }
  val canEdit = effectiveRole == UserRole.ADMIN

  val sortedUnits = remember(orgUnits) {
    orgUnits.sortedWith(
      compareBy<OrgUnit> { it.unitPath.ifBlank { it.unitName } }
        .thenBy { it.hierarchyDepth }
        .thenBy { it.hierarchyOrder },
    )
  }

  val childCountByParent = remember(orgUnits) {
    orgUnits.groupingBy { it.parentUnitId }.eachCount()
  }
  val userById = remember(users) {
    users.associateBy { it.userId.ifBlank { it.id } }
  }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text("Organisational Hierarchy") },
        navigationIcon = {
          IconButton(onClick = onNavigateBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
          }
        },
        actions = {
          if (canEdit) {
            TextButton(
              onClick = { showLevelsEditor = true },
              modifier = Modifier.testTag("hierarchy_edit_levels_btn"),
            ) {
              Text("Edit Levels")
            }
          }
        },
      )
    },
    floatingActionButton = {
      if (canEdit) {
        FloatingActionButton(
          onClick = { showAddUnitDialog = true },
          containerColor = MaterialTheme.colorScheme.primary,
          contentColor = MaterialTheme.colorScheme.onPrimary,
          modifier = Modifier.testTag("hierarchy_add_unit_fab"),
        ) {
          Icon(Icons.Default.Add, contentDescription = "Add Organisational Unit")
        }
      }
    },
    modifier = modifier.fillMaxSize(),
  ) { innerPadding ->
    LazyColumn(
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      modifier = Modifier.fillMaxSize().padding(innerPadding),
    ) {
      // Organisation Hierarchy Levels Overview
      item {
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          shape = MaterialTheme.shapes.large,
          modifier = Modifier.widthIn(max = 780.dp).fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.AccountTree, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(organization?.name?.ifBlank { "Organisation Structure" } ?: "Organisation Structure", style = MaterialTheme.typography.titleMedium)
              }
              Text("${sortedUnits.size} unit(s)", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            val levels = organization?.hierarchyLevels.orEmpty().sortedBy { it.order }
            if (levels.isNotEmpty()) {
              FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                levels.filter { it.active }.forEachIndexed { idx, lvl ->
                  Surface(color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f), shape = MaterialTheme.shapes.small) {
                    Text(
                      text = "${idx + 1}. ${lvl.label.ifBlank { lvl.unitTypeEnum.label }}",
                      style = MaterialTheme.typography.labelSmall,
                      modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                  }
                }
              }
            } else {
              Text(
                text = "Configure multi-tier organisational levels (Zone, Division, Branch, Plant, Campus, Station) or apply an industry template below.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }

      // Industry Templates (including Indian Railways Zonal Matrix)
      if (canEdit) {
        item {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.widthIn(max = 780.dp).fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("Hierarchy Templates (1-Tap Provision)", style = MaterialTheme.typography.titleMedium)
            }
            activeTemplates.forEach { tpl ->
              Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                  modifier = Modifier.fillMaxWidth().padding(14.dp),
                ) {
                  Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(tpl.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(tpl.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (tpl.unitCount > 0) {
                      Text("Includes ${tpl.unitCount} structured units & departments", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                  }
                  Spacer(Modifier.width(10.dp))
                  OutlinedButton(
                    onClick = { onApplyTemplate(tpl.templateId) },
                    enabled = !isBusy,
                    modifier = Modifier.height(44.dp).testTag("apply_template_${tpl.templateId}"),
                  ) {
                    Text(if (organization?.hierarchyTemplate == tpl.templateId) "Applied" else "Apply")
                  }
                }
              }
            }
          }
        }
      }

      item {
        Text(
          text = "Visual Unit Tree (${sortedUnits.size})",
          style = MaterialTheme.typography.titleMedium,
          modifier = Modifier.widthIn(max = 780.dp).fillMaxWidth(),
        )
      }

      if (sortedUnits.isEmpty()) {
        item {
          Box(modifier = Modifier.widthIn(max = 780.dp).fillMaxWidth()) {
            EmptyStateCard(
              title = "No organisational units yet",
              subtitle = "Apply a hierarchy template above or tap '+' to add a Zone, Division, Plant, Branch, or Station.",
            )
          }
        }
      } else {
        items(sortedUnits, key = { it.unitId.ifBlank { it.id } }) { unit ->
          val uid = unit.unitId.ifBlank { unit.id }
          val childCount = childCountByParent[uid] ?: 0
          val headName = userById[unit.headUserId]?.name.orEmpty()
          val indentDp = (unit.hierarchyDepth.coerceIn(0, 5) * 14).dp
          Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
              .widthIn(max = 780.dp)
              .fillMaxWidth()
              .padding(start = indentDp)
              .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
              .testTag("org_unit_card_$uid"),
          ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                  text = unit.unitName + if (unit.unitCode.isNotBlank()) " (${unit.unitCode})" else "",
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.SemiBold,
                  modifier = Modifier.weight(1f),
                )
                Surface(color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f), shape = MaterialTheme.shapes.extraSmall) {
                  Text(
                    text = unit.unitTypeEnum.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                  )
                }
              }
              Text(
                text = listOfNotNull(
                  unit.parentUnitName.takeIf { it.isNotBlank() }?.let { "Parent: $it" },
                  if (childCount > 0) "$childCount sub-unit(s)" else null,
                  headName.takeIf { it.isNotBlank() }?.let { "Head: $it" },
                ).joinToString(" • ").ifBlank { "Top-level organisational root unit" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }
    }
  }

  if (showAddUnitDialog) {
    var parentUnit by remember { mutableStateOf<OrgUnit?>(null) }
    var unitType by remember { mutableStateOf(OrgUnitType.DIVISION) }
    var unitName by remember { mutableStateOf("") }
    var unitCode by remember { mutableStateOf("") }
    var headUser by remember { mutableStateOf<UserProfile?>(null) }
    var parentMenu by remember { mutableStateOf(false) }
    var typeMenu by remember { mutableStateOf(false) }
    var headMenu by remember { mutableStateOf(false) }

    AlertDialog(
      onDismissRequest = { showAddUnitDialog = false },
      title = { Text("Add Organisational Unit") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
          Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
              value = parentUnit?.unitName ?: "Organisation Root (Top Level)",
              onValueChange = {},
              readOnly = true,
              label = { Text("Parent Unit") },
              trailingIcon = { TextButton(onClick = { parentMenu = true }) { Text("Pick") } },
              modifier = Modifier.fillMaxWidth(),
            )
            DropdownMenu(expanded = parentMenu, onDismissRequest = { parentMenu = false }) {
              DropdownMenuItem(text = { Text("Organisation Root") }, onClick = { parentUnit = null; parentMenu = false })
              sortedUnits.forEach { u ->
                DropdownMenuItem(text = { Text("${u.unitName} (${u.unitTypeEnum.label})") }, onClick = { parentUnit = u; parentMenu = false })
              }
            }
          }
          Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
              value = unitType.label,
              onValueChange = {},
              readOnly = true,
              label = { Text("Unit Type") },
              trailingIcon = { TextButton(onClick = { typeMenu = true }) { Text("Pick") } },
              modifier = Modifier.fillMaxWidth(),
            )
            DropdownMenu(expanded = typeMenu, onDismissRequest = { typeMenu = false }) {
              OrgUnitType.entries.forEach { t ->
                DropdownMenuItem(text = { Text(t.label) }, onClick = { unitType = t; typeMenu = false })
              }
            }
          }
          OutlinedTextField(value = unitName, onValueChange = { unitName = it }, label = { Text("Unit Name *") }, placeholder = { Text("e.g., Howrah Division") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("new_unit_name_input"))
          OutlinedTextField(value = unitCode, onValueChange = { unitCode = it }, label = { Text("Unit Code (optional)") }, placeholder = { Text("e.g., HWH") }, singleLine = true, modifier = Modifier.fillMaxWidth())
          Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
              value = headUser?.name ?: "No Unit Head assigned",
              onValueChange = {},
              readOnly = true,
              label = { Text("Unit Head (optional)") },
              trailingIcon = { TextButton(onClick = { headMenu = true }) { Text("Pick") } },
              modifier = Modifier.fillMaxWidth(),
            )
            DropdownMenu(expanded = headMenu, onDismissRequest = { headMenu = false }) {
              DropdownMenuItem(text = { Text("None") }, onClick = { headUser = null; headMenu = false })
              users.filter { it.active }.forEach { u ->
                DropdownMenuItem(text = { Text("${u.name} (${u.department})") }, onClick = { headUser = u; headMenu = false })
              }
            }
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            if (unitName.isNotBlank()) {
              onCreateOrgUnit(
                parentUnit?.let { it.unitId.ifBlank { it.id } }.orEmpty(),
                parentUnit?.unitName.orEmpty(),
                unitType,
                unitName.trim(),
                unitCode.trim(),
                headUser?.let { it.userId.ifBlank { it.id } }.orEmpty(),
              ) { showAddUnitDialog = false }
            }
          },
          enabled = !isBusy && unitName.isNotBlank(),
          modifier = Modifier.testTag("confirm_create_unit_btn"),
        ) { Text("Create Unit") }
      },
      dismissButton = { TextButton(onClick = { showAddUnitDialog = false }) { Text("Cancel") } },
    )
  }

  if (showLevelsEditor) {
    val editableLevels = remember(organization?.hierarchyLevels) {
      mutableStateListOf<HierarchyLevelConfig>().apply {
        val current = organization?.hierarchyLevels.orEmpty().sortedBy { it.order }
        if (current.isNotEmpty()) addAll(current)
        else {
          add(HierarchyLevelConfig("lvl_hq", OrgUnitType.HEADQUARTERS.name, "Headquarters", 0, true))
          add(HierarchyLevelConfig("lvl_div", OrgUnitType.DIVISION.name, "Division", 1, true))
          add(HierarchyLevelConfig("lvl_unit", OrgUnitType.OPERATIONAL_UNIT.name, "Operational Unit", 2, true))
        }
      }
    }
    var newLevelType by remember { mutableStateOf(OrgUnitType.BRANCH) }
    var newLevelLabel by remember { mutableStateOf("") }
    var lvlTypeMenu by remember { mutableStateOf(false) }

    AlertDialog(
      onDismissRequest = { showLevelsEditor = false },
      title = { Text("Configure Hierarchy Levels (Max 8)") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
          editableLevels.forEachIndexed { idx, lvl ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
              Text("${idx + 1}. ${lvl.label.ifBlank { lvl.unitTypeEnum.label }}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
              IconButton(
                onClick = {
                  if (idx > 0) {
                    val prev = editableLevels[idx - 1]
                    editableLevels[idx - 1] = lvl.copy(order = idx - 1)
                    editableLevels[idx] = prev.copy(order = idx)
                  }
                },
                enabled = idx > 0,
              ) { Icon(Icons.Default.ArrowUpward, contentDescription = "Move Up") }
              IconButton(
                onClick = {
                  if (idx < editableLevels.lastIndex) {
                    val next = editableLevels[idx + 1]
                    editableLevels[idx + 1] = lvl.copy(order = idx + 1)
                    editableLevels[idx] = next.copy(order = idx)
                  }
                },
                enabled = idx < editableLevels.lastIndex,
              ) { Icon(Icons.Default.ArrowDownward, contentDescription = "Move Down") }
              IconButton(
                onClick = { if (editableLevels.size > 1) editableLevels.removeAt(idx) },
                enabled = editableLevels.size > 1,
              ) { Icon(Icons.Default.Delete, contentDescription = "Remove Level") }
            }
          }
          if (editableLevels.size < 8) {
            Box(modifier = Modifier.fillMaxWidth()) {
              OutlinedTextField(
                value = newLevelType.label,
                onValueChange = {},
                readOnly = true,
                label = { Text("New Level Type") },
                trailingIcon = { TextButton(onClick = { lvlTypeMenu = true }) { Text("Pick") } },
                modifier = Modifier.fillMaxWidth(),
              )
              DropdownMenu(expanded = lvlTypeMenu, onDismissRequest = { lvlTypeMenu = false }) {
                OrgUnitType.entries.forEach { t ->
                  DropdownMenuItem(text = { Text(t.label) }, onClick = { newLevelType = t; lvlTypeMenu = false })
                }
              }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
              OutlinedTextField(
                value = newLevelLabel,
                onValueChange = { newLevelLabel = it },
                label = { Text("Custom Level Label") },
                singleLine = true,
                modifier = Modifier.weight(1f),
              )
              OutlinedButton(
                onClick = {
                  editableLevels.add(
                    HierarchyLevelConfig(
                      levelId = "lvl_${UUID.randomUUID().toString().take(6)}",
                      unitType = newLevelType.name,
                      label = newLevelLabel.trim().ifBlank { newLevelType.label },
                      order = editableLevels.size,
                      active = true,
                    ),
                  )
                  newLevelLabel = ""
                },
              ) { Text("Add") }
            }
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            val reindexed = editableLevels.mapIndexed { idx, l -> l.copy(order = idx) }
            onSaveHierarchyLevels(reindexed)
            showLevelsEditor = false
          },
          enabled = !isBusy,
        ) { Text("Save Levels") }
      },
      dismissButton = { TextButton(onClick = { showLevelsEditor = false }) { Text("Cancel") } },
    )
  }
}
