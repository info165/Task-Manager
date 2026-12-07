package com.example.ui.screens

import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Domain
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.AvailabilityStatus
import com.example.model.BulkEmployeeImportResult
import com.example.model.BulkEmployeeImportRow
import com.example.model.DepartmentRecord
import com.example.model.OrgUnit
import com.example.model.SpeechLanguageOption
import com.example.model.Team
import com.example.model.TenantRole
import com.example.model.UserProfile
import com.example.model.UserRole
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.SearchFieldBar

enum class PeopleSectionTab(val label: String) {
  EMPLOYEES("Employees"),
  DEPARTMENTS("Departments"),
  TEAMS("Teams"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeopleHubScreen(
  users: List<UserProfile>,
  teams: List<Team>,
  departments: List<String>,
  departmentRecords: List<DepartmentRecord>,
  orgUnits: List<OrgUnit>,
  effectiveRole: UserRole,
  activeTenantRole: TenantRole,
  isBusy: Boolean,
  onSaveEmployeeEnterprise: (
    existingId: String?,
    name: String,
    email: String,
    mobile: String,
    whatsapp: String,
    department: String,
    role: UserRole,
    managerId: String,
    managerName: String,
    active: Boolean,
    teamIds: List<String>,
    employeeCode: String,
    designation: String,
    skills: List<String>,
    availability: AvailabilityStatus,
    preferredLanguage: SpeechLanguageOption,
    whatsappConsent: Boolean,
    tenantRoleOverride: TenantRole?,
    primaryUnit: OrgUnit?,
    additionalDepartmentIds: List<String>,
    operationalLocation: String,
    onDone: () -> Unit,
  ) -> Unit,
  onToggleActive: (String, Boolean) -> Unit,
  onAddDepartmentEnterprise: (String, String, String, String, () -> Unit) -> Unit,
  onTransferEmployeeUnit: (UserProfile, OrgUnit, String, UserProfile?, () -> Unit) -> Unit,
  onBulkImport: (List<BulkEmployeeImportRow>, Boolean) -> Unit,
  bulkImportResult: BulkEmployeeImportResult?,
  onClearBulkImportResult: () -> Unit,
  onSaveTeam: (
    existingId: String?,
    name: String,
    department: String,
    leader: UserProfile,
    members: List<UserProfile>,
    onDone: () -> Unit,
  ) -> Unit,
  initialTab: PeopleSectionTab = PeopleSectionTab.EMPLOYEES,
  modifier: Modifier = Modifier,
) {
  var selectedTabIndex by remember(initialTab) { mutableIntStateOf(initialTab.ordinal) }
  val tabs = PeopleSectionTab.entries

  Column(modifier = modifier.fillMaxSize()) {
    Surface(
      color = MaterialTheme.colorScheme.surface,
      modifier = Modifier.fillMaxWidth(),
    ) {
      PrimaryTabRow(
        selectedTabIndex = selectedTabIndex,
        containerColor = MaterialTheme.colorScheme.surface,
      ) {
        tabs.forEachIndexed { idx, tab ->
          Tab(
            selected = selectedTabIndex == idx,
            onClick = { selectedTabIndex = idx },
            text = { Text(tab.label) },
            modifier = Modifier.testTag("people_tab_${tab.name.lowercase()}"),
          )
        }
      }
    }

    when (tabs[selectedTabIndex]) {
      PeopleSectionTab.EMPLOYEES -> {
        EmployeesScreen(
          users = users,
          departments = departments,
          effectiveRole = effectiveRole,
          isBusy = isBusy,
          onSaveEmployee = { _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, onDone -> onDone() },
          onToggleActive = onToggleActive,
          onAddDepartment = { name, done -> onAddDepartmentEnterprise(name, "", "", "", done) },
          orgUnits = orgUnits,
          activeTenantRole = activeTenantRole,
          onSaveEmployeeEnterprise = onSaveEmployeeEnterprise,
          onTransferEmployeeUnit = onTransferEmployeeUnit,
          onBulkImport = onBulkImport,
          bulkImportResult = bulkImportResult,
          onClearBulkImportResult = onClearBulkImportResult,
          onAddDepartmentEnterprise = onAddDepartmentEnterprise,
        )
      }
      PeopleSectionTab.DEPARTMENTS -> {
        DepartmentsDirectoryView(
          departments = departments,
          departmentRecords = departmentRecords,
          users = users,
          orgUnits = orgUnits,
          canCreate = effectiveRole == UserRole.ADMIN || effectiveRole == UserRole.MANAGER,
          onAddDepartment = onAddDepartmentEnterprise,
        )
      }
      PeopleSectionTab.TEAMS -> {
        TeamsScreen(
          teams = teams,
          users = users,
          departments = departments,
          effectiveRole = effectiveRole,
          isBusy = isBusy,
          onSaveTeam = onSaveTeam,
        )
      }
    }
  }
}

@Composable
private fun DepartmentsDirectoryView(
  departments: List<String>,
  departmentRecords: List<DepartmentRecord>,
  users: List<UserProfile>,
  orgUnits: List<OrgUnit>,
  canCreate: Boolean,
  onAddDepartment: (String, String, String, String, () -> Unit) -> Unit,
) {
  var searchQuery by remember { mutableStateOf("") }
  var showAddDialog by remember { mutableStateOf(false) }

  val rows = remember(departments, departmentRecords, users, searchQuery) {
    val recordByName = departmentRecords.associateBy { it.name.lowercase() }
    val allNames = (departments + departmentRecords.filter { it.active }.map { it.name }).distinct()
    val q = searchQuery.trim().lowercase()
    allNames.filter { name ->
      val rec = recordByName[name.lowercase()]
      q.isEmpty() || name.lowercase().contains(q) || rec?.departmentCode?.lowercase()?.contains(q) == true
    }.map { name ->
      val rec = recordByName[name.lowercase()]
      val staffCount = users.count { emp ->
        emp.active && (emp.department.equals(name, ignoreCase = true) || name in emp.departmentIds)
      }
      Triple(name, rec, staffCount)
    }
  }

  Column(
    horizontalAlignment = Alignment.CenterHorizontally,
    modifier = Modifier.fillMaxSize(),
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
        Text("Departments (${rows.size})", style = MaterialTheme.typography.headlineSmall)
        if (canCreate) {
          Button(
            onClick = { showAddDialog = true },
            modifier = Modifier.height(44.dp).testTag("departments_add_btn"),
          ) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(Modifier.width(4.dp))
            Text("Add Department")
          }
        }
      }
      SearchFieldBar(
        query = searchQuery,
        onQueryChange = { searchQuery = it },
        placeholder = "Search department or code...",
        testTag = "departments_search_field",
      )
    }

    LazyColumn(
      contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 92.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      modifier = Modifier.fillMaxSize(),
    ) {
      if (rows.isEmpty()) {
        item {
          Box(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
            EmptyStateCard(
              title = "No departments found",
              subtitle = "Add a department to organise employees and task routing.",
              showIllustration = false,
            )
          }
        }
      } else {
        items(rows, key = { it.first }) { (name, rec, staffCount) ->
          Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
              .widthIn(max = 760.dp)
              .fillMaxWidth()
              .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
              modifier = Modifier.padding(16.dp).fillMaxWidth(),
            ) {
              Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.Domain, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Column {
                  val codeSuffix = rec?.departmentCode?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                  Text("$name$codeSuffix", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                  Text(
                    text = rec?.unitName?.takeIf { it.isNotBlank() } ?: "Organisation-wide",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
              Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(8.dp),
              ) {
                Text(
                  text = "$staffCount staff",
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.primary,
                  fontWeight = FontWeight.SemiBold,
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
              }
            }
          }
        }
      }
    }
  }

  if (showAddDialog) {
    var deptName by remember { mutableStateOf("") }
    var deptCode by remember { mutableStateOf("") }
    var deptUnit by remember { mutableStateOf<OrgUnit?>(null) }
    var unitMenu by remember { mutableStateOf(false) }
    AlertDialog(
      onDismissRequest = { showAddDialog = false },
      title = { Text("Add Department") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(
            value = deptName,
            onValueChange = { deptName = it },
            label = { Text("Department Name *") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          OutlinedTextField(
            value = deptCode,
            onValueChange = { deptCode = it },
            label = { Text("Department Code (optional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          if (orgUnits.isNotEmpty()) {
            Box(modifier = Modifier.fillMaxWidth()) {
              OutlinedTextField(
                value = deptUnit?.unitName ?: "Organisation-wide",
                onValueChange = {},
                readOnly = true,
                label = { Text("Link to Unit (optional)") },
                trailingIcon = { TextButton(onClick = { unitMenu = true }) { Text("Pick") } },
                modifier = Modifier.fillMaxWidth(),
              )
              DropdownMenu(expanded = unitMenu, onDismissRequest = { unitMenu = false }) {
                DropdownMenuItem(text = { Text("Organisation-wide") }, onClick = { deptUnit = null; unitMenu = false })
                orgUnits.forEach { u ->
                  DropdownMenuItem(text = { Text(u.unitName) }, onClick = { deptUnit = u; unitMenu = false })
                }
              }
            }
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            if (deptName.isNotBlank()) {
              val uid = deptUnit?.let { it.unitId.ifBlank { it.id } }.orEmpty()
              onAddDepartment(deptName.trim(), deptCode.trim(), uid, deptUnit?.unitName.orEmpty()) {
                showAddDialog = false
              }
            }
          },
        ) { Text("Add") }
      },
      dismissButton = { TextButton(onClick = { showAddDialog = false }) { Text("Cancel") } },
    )
  }
}
