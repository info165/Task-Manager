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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DomainAdd
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.example.model.AvailabilityStatus
import com.example.model.BulkEmployeeImportResult
import com.example.model.BulkEmployeeImportRow
import com.example.model.OrgUnit
import com.example.model.PhoneFormatUtils
import com.example.model.SpeechLanguageOption
import com.example.model.TenantRole
import com.example.model.UserProfile
import com.example.model.UserRole
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.RoleBadge
import com.example.ui.components.SearchFieldBar
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusDangerContainer
import com.example.ui.theme.StatusInfo
import com.example.ui.theme.StatusInfoContainer
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusSuccessContainer

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EmployeesScreen(
  users: List<UserProfile>,
  departments: List<String>,
  effectiveRole: UserRole,
  isBusy: Boolean,
  onSaveEmployee: (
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
    onDone: () -> Unit,
  ) -> Unit,
  onToggleActive: (String, Boolean) -> Unit,
  onAddDepartment: (String, () -> Unit) -> Unit,
  orgUnits: List<OrgUnit> = emptyList(),
  activeTenantRole: TenantRole = TenantRole.ORGANIZATION_ADMIN,
  onSaveEmployeeEnterprise: (
    (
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
    ) -> Unit
  )? = null,
  onTransferEmployeeUnit: (UserProfile, OrgUnit, String, UserProfile?, () -> Unit) -> Unit = { _, _, _, _, done -> done() },
  onBulkImport: (List<BulkEmployeeImportRow>, Boolean) -> Unit = { _, _ -> },
  bulkImportResult: BulkEmployeeImportResult? = null,
  onClearBulkImportResult: () -> Unit = {},
  onAddDepartmentEnterprise: ((String, String, String, String, () -> Unit) -> Unit)? = null,
  modifier: Modifier = Modifier,
) {
  var searchQuery by remember { mutableStateOf("") }
  var selectedDeptFilter by remember { mutableStateOf<String?>(null) }
  var selectedUnitFilter by remember { mutableStateOf<String?>(null) }
  var editingUser by remember { mutableStateOf<UserProfile?>(null) }
  var transferUser by remember { mutableStateOf<UserProfile?>(null) }
  var showEditor by remember { mutableStateOf(false) }
  var showDeptDialog by remember { mutableStateOf(false) }
  var showBulkImportDialog by remember { mutableStateOf(false) }

  val filteredUsers = remember(users, searchQuery, selectedDeptFilter, selectedUnitFilter) {
    val q = searchQuery.trim().lowercase()
    users.filter { emp ->
      val matchesDept = selectedDeptFilter == null ||
        emp.department.equals(selectedDeptFilter, ignoreCase = true) ||
        selectedDeptFilter!! in emp.departmentIds
      val matchesUnit = selectedUnitFilter == null ||
        emp.primaryUnitId == selectedUnitFilter ||
        selectedUnitFilter!! in emp.unitHierarchyIds
      val matchesQ = q.isEmpty() ||
        emp.name.lowercase().contains(q) ||
        emp.employeeCode.lowercase().contains(q) ||
        emp.email.lowercase().contains(q) ||
        emp.department.lowercase().contains(q) ||
        emp.primaryUnitName.lowercase().contains(q) ||
        emp.designation.lowercase().contains(q) ||
        emp.skills.any { s -> s.lowercase().contains(q) } ||
        emp.whatsappNumber.lowercase().contains(q)
      matchesDept && matchesUnit && matchesQ
    }
  }

  Scaffold(
    containerColor = MaterialTheme.colorScheme.background,
    floatingActionButton = {
      if (effectiveRole == UserRole.ADMIN) {
        FloatingActionButton(
          onClick = {
            editingUser = null
            showEditor = true
          },
          containerColor = MaterialTheme.colorScheme.primary,
          contentColor = MaterialTheme.colorScheme.onPrimary,
          modifier = Modifier.testTag("employees_fab_add"),
        ) {
          Icon(Icons.Default.Add, contentDescription = "Add Employee")
        }
      }
    },
    modifier = modifier.fillMaxSize(),
  ) { innerPadding ->
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      modifier = Modifier.fillMaxSize().padding(innerPadding),
    ) {
      Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
      ) {
        Row(
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text("Employees (${filteredUsers.size})", style = MaterialTheme.typography.headlineSmall)
          if (effectiveRole == UserRole.ADMIN) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              OutlinedButton(
                onClick = {
                  onClearBulkImportResult()
                  showBulkImportDialog = true
                },
                modifier = Modifier.height(44.dp).testTag("employees_bulk_import_btn"),
              ) {
                Icon(Icons.Default.UploadFile, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("Import Excel")
              }
              OutlinedButton(
                onClick = { showDeptDialog = true },
                modifier = Modifier.height(44.dp),
              ) {
                Icon(Icons.Default.DomainAdd, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("New Dept")
              }
            }
          }
        }
        SearchFieldBar(
          query = searchQuery,
          onQueryChange = { searchQuery = it },
          placeholder = "Search name, code, unit, designation, skills, WhatsApp...",
          testTag = "employees_search_field",
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          items(departments) { dept ->
            FilterChip(
              selected = selectedDeptFilter == dept,
              onClick = { selectedDeptFilter = if (selectedDeptFilter == dept) null else dept },
              label = { Text(dept) },
            )
          }
          items(orgUnits, key = { "u_${it.unitId.ifBlank { it.id }}" }) { u ->
            val uid = u.unitId.ifBlank { u.id }
            FilterChip(
              selected = selectedUnitFilter == uid,
              onClick = { selectedUnitFilter = if (selectedUnitFilter == uid) null else uid },
              label = { Text(u.unitName) },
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
        if (filteredUsers.isEmpty()) {
          item {
            Box(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
              EmptyStateCard(
                title = "No employees found",
                subtitle = "Add individual staff or use Bulk Import (CSV / XLSX) to onboard entire units quickly.",
              )
            }
          }
        } else {
          items(filteredUsers, key = { it.id }) { emp ->
            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
              shape = MaterialTheme.shapes.medium,
              modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
            ) {
              Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = if (emp.employeeCode.isNotBlank()) "${emp.name} (${emp.employeeCode})" else emp.name,
                      style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                      text = listOfNotNull(
                        emp.designation.takeIf { it.isNotBlank() },
                        emp.email.ifBlank { "No email" },
                      ).joinToString(" • "),
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                  Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    RoleBadge(role = emp.roleEnum, tenantRole = emp.tenantRoleEnum)
                    Surface(
                      color = if (emp.active) StatusSuccessContainer else StatusDangerContainer,
                      shape = MaterialTheme.shapes.extraSmall,
                    ) {
                      Text(
                        text = if (emp.active) "Active" else "Inactive",
                        color = if (emp.active) StatusSuccess else StatusDanger,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                      )
                    }
                  }
                }

                val extraDepts = emp.departmentIds.filter { !it.equals(emp.department, ignoreCase = true) }
                Text(
                  text = listOfNotNull(
                    "Dept: ${emp.department}" + if (extraDepts.isNotEmpty()) " (+${extraDepts.joinToString(", ")})" else "",
                    emp.primaryUnitName.takeIf { it.isNotBlank() }?.let { "Unit: $it" },
                    "Manager: ${emp.reportingManagerName.ifBlank { "Unassigned" }}",
                  ).joinToString(" • "),
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                  Surface(color = StatusInfoContainer, shape = MaterialTheme.shapes.extraSmall) {
                    Text(
                      text = "${emp.availabilityEnum.label} • ${emp.currentOpenTaskCount} open",
                      color = StatusInfo,
                      style = MaterialTheme.typography.labelSmall,
                      fontWeight = FontWeight.SemiBold,
                      modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                  }
                  Text(
                    text = "Lang: ${SpeechLanguageOption.fromCode(emp.preferredLanguage).shortTag} • Consent: ${if (emp.whatsappNotificationConsent) "Yes" else "No"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }

                if (emp.skills.isNotEmpty()) {
                  Text(
                    text = "Skills: ${emp.skills.joinToString(", ")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }

                Text(
                  text = "Mobile: ${emp.mobileNumber.ifBlank { "—" }} • WhatsApp (E.164): ${emp.whatsappNumber.ifBlank { "Not set" }}",
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.primary,
                )

                if (effectiveRole == UserRole.ADMIN) {
                  Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                  ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                      Text("Active", style = MaterialTheme.typography.bodySmall)
                      Spacer(Modifier.width(8.dp))
                      Switch(
                        checked = emp.active,
                        onCheckedChange = { checked -> onToggleActive(emp.userId.ifBlank { emp.id }, checked) },
                      )
                    }
                    Row {
                      if (orgUnits.isNotEmpty()) {
                        OutlinedButton(
                          onClick = { transferUser = emp },
                          modifier = Modifier.height(40.dp).testTag("transfer_unit_btn_${emp.id}"),
                        ) {
                          Icon(Icons.Default.SwapHoriz, contentDescription = "Transfer Unit")
                          Spacer(Modifier.width(4.dp))
                          Text("Transfer")
                        }
                      }
                      IconButton(
                        onClick = {
                          editingUser = emp
                          showEditor = true
                        },
                      ) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit Employee")
                      }
                    }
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
    EmployeeEditorDialog(
      initial = editingUser,
      allUsers = users,
      departments = departments,
      orgUnits = orgUnits,
      activeTenantRole = activeTenantRole,
      isBusy = isBusy,
      onDismiss = { showEditor = false },
      onSave = { name, email, mobile, wa, dept, role, mgrId, mgrName, active, code, desig, skills, avail, lang, consent, tenantRoleOverride, unit, extraDepts, opLoc ->
        if (onSaveEmployeeEnterprise != null) {
          onSaveEmployeeEnterprise(
            editingUser?.id, name, email, mobile, wa, dept, role, mgrId, mgrName, active,
            editingUser?.teamIds ?: emptyList(), code, desig, skills, avail, lang, consent,
            tenantRoleOverride, unit, extraDepts, opLoc,
          ) { showEditor = false }
        } else {
          onSaveEmployee(
            editingUser?.id, name, email, mobile, wa, dept, role, mgrId, mgrName, active,
            editingUser?.teamIds ?: emptyList(), code, desig, skills, avail, lang, consent,
          ) { showEditor = false }
        }
      },
    )
  }

  if (transferUser != null) {
    val emp = transferUser!!
    val mgrs = users.filter { it.active && it.id != emp.id && it.tenantRoleEnum.isManagerOrAbove }
    UnitTransferDialog(
      employee = emp,
      orgUnits = orgUnits,
      departments = departments,
      managerCandidates = mgrs,
      isBusy = isBusy,
      onDismiss = { transferUser = null },
      onConfirmTransfer = { unit, dept, mgr ->
        onTransferEmployeeUnit(emp, unit, dept, mgr) { transferUser = null }
      },
    )
  }

  if (showBulkImportDialog) {
    BulkEmployeeImportDialog(
      isBusy = isBusy,
      importResult = bulkImportResult,
      onRunImport = onBulkImport,
      onClearResult = onClearBulkImportResult,
      onDismiss = { showBulkImportDialog = false },
    )
  }

  if (showDeptDialog) {
    var deptName by remember { mutableStateOf("") }
    var deptCode by remember { mutableStateOf("") }
    var deptUnit by remember { mutableStateOf<OrgUnit?>(null) }
    var unitMenu by remember { mutableStateOf(false) }
    AlertDialog(
      onDismissRequest = { showDeptDialog = false },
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
              if (onAddDepartmentEnterprise != null) {
                val uid = deptUnit?.let { it.unitId.ifBlank { it.id } }.orEmpty()
                onAddDepartmentEnterprise(deptName.trim(), deptCode.trim(), uid, deptUnit?.unitName.orEmpty()) {
                  showDeptDialog = false
                }
              } else {
                onAddDepartment(deptName.trim()) { showDeptDialog = false }
              }
            }
          },
        ) { Text("Add") }
      },
      dismissButton = { TextButton(onClick = { showDeptDialog = false }) { Text("Cancel") } },
    )
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmployeeEditorDialog(
  initial: UserProfile?,
  allUsers: List<UserProfile>,
  departments: List<String>,
  orgUnits: List<OrgUnit>,
  activeTenantRole: TenantRole,
  isBusy: Boolean,
  onDismiss: () -> Unit,
  onSave: (
    name: String, email: String, mobile: String, whatsapp: String, dept: String,
    role: UserRole, mgrId: String, mgrName: String, active: Boolean,
    employeeCode: String, designation: String, skills: List<String>,
    availability: AvailabilityStatus, preferredLanguage: SpeechLanguageOption,
    whatsappConsent: Boolean, tenantRoleOverride: TenantRole?, primaryUnit: OrgUnit?,
    additionalDeptIds: List<String>, operationalLocation: String,
  ) -> Unit,
) {
  var employeeCode by remember { mutableStateOf(initial?.employeeCode ?: "") }
  var name by remember { mutableStateOf(initial?.name ?: "") }
  var email by remember { mutableStateOf(initial?.email ?: "") }
  var mobile by remember { mutableStateOf(initial?.mobileNumber ?: "") }
  var whatsapp by remember { mutableStateOf(initial?.whatsappNumber ?: "+91") }
  var dept by remember { mutableStateOf(initial?.department?.ifBlank { null } ?: (departments.firstOrNull() ?: "Operations")) }
  val extraDepts = remember {
    mutableStateListOf<String>().apply {
      initial?.departmentIds?.filter { !it.equals(initial.department, true) }?.forEach { add(it) }
    }
  }
  var selectedUnit by remember {
    mutableStateOf(orgUnits.firstOrNull { (it.unitId.ifBlank { it.id }) == initial?.primaryUnitId })
  }
  var operationalLocation by remember { mutableStateOf(initial?.operationalLocation ?: "") }
  var designation by remember { mutableStateOf(initial?.designation ?: "") }
  var skillsText by remember { mutableStateOf(initial?.skills?.joinToString(", ") ?: "") }
  var selectedTenantRole by remember { mutableStateOf(initial?.tenantRoleEnum ?: TenantRole.EMPLOYEE) }
  var managerId by remember { mutableStateOf(initial?.reportingManagerId ?: "") }
  var managerName by remember { mutableStateOf(initial?.reportingManagerName ?: "") }
  var active by remember { mutableStateOf(initial?.active ?: true) }
  var availability by remember { mutableStateOf(initial?.availabilityEnum ?: AvailabilityStatus.AVAILABLE) }
  var preferredLang by remember { mutableStateOf(SpeechLanguageOption.fromCode(initial?.preferredLanguage)) }
  var waConsent by remember { mutableStateOf(initial?.whatsappNotificationConsent ?: true) }
  var errorText by remember { mutableStateOf<String?>(null) }

  var deptMenuOpen by remember { mutableStateOf(false) }
  var unitMenuOpen by remember { mutableStateOf(false) }
  var mgrMenuOpen by remember { mutableStateOf(false) }

  val assignableTenantRoles = remember(activeTenantRole) {
    val all = TenantRole.entries.filter { it != TenantRole.PLATFORM_SUPER_ADMIN }
    if (activeTenantRole.isOrgAdmin) all else all.filter { !it.isOrgAdmin }
  }
  val managerCandidates = remember(allUsers, initial) {
    allUsers.filter { it.active && it.id != initial?.id && it.tenantRoleEnum.isManagerOrAbove }
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(if (initial == null) "Add Employee" else "Edit Employee") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
        OutlinedTextField(value = employeeCode, onValueChange = { employeeCode = it }, label = { Text("Employee Code (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Full Name *") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("emp_name_input"))
        OutlinedTextField(value = designation, onValueChange = { designation = it }, label = { Text("Designation") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = skillsText, onValueChange = { skillsText = it }, label = { Text("Skills (comma-separated)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Company Email") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = mobile, onValueChange = { mobile = it }, label = { Text("Mobile Number") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = whatsapp, onValueChange = { whatsapp = it }, label = { Text("WhatsApp E.164 (+91...)") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("emp_whatsapp_input"))
        OutlinedTextField(value = operationalLocation, onValueChange = { operationalLocation = it }, label = { Text("Operational Location / Post") }, singleLine = true, modifier = Modifier.fillMaxWidth())

        if (orgUnits.isNotEmpty()) {
          Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
              value = selectedUnit?.let { "${it.unitName} (${it.unitTypeEnum.label})" } ?: "Organisation Root",
              onValueChange = {},
              readOnly = true,
              label = { Text("Primary Unit / Division / Station") },
              trailingIcon = { TextButton(onClick = { unitMenuOpen = true }) { Text("Pick") } },
              modifier = Modifier.fillMaxWidth(),
            )
            DropdownMenu(expanded = unitMenuOpen, onDismissRequest = { unitMenuOpen = false }) {
              DropdownMenuItem(text = { Text("Organisation Root") }, onClick = { selectedUnit = null; unitMenuOpen = false })
              orgUnits.forEach { u ->
                DropdownMenuItem(text = { Text("${u.unitName} (${u.unitTypeEnum.label})") }, onClick = { selectedUnit = u; unitMenuOpen = false })
              }
            }
          }
        }

        Box(modifier = Modifier.fillMaxWidth()) {
          OutlinedTextField(
            value = dept,
            onValueChange = {},
            readOnly = true,
            label = { Text("Primary Department") },
            trailingIcon = { TextButton(onClick = { deptMenuOpen = true }) { Text("Pick") } },
            modifier = Modifier.fillMaxWidth(),
          )
          DropdownMenu(expanded = deptMenuOpen, onDismissRequest = { deptMenuOpen = false }) {
            departments.forEach { d ->
              DropdownMenuItem(text = { Text(d) }, onClick = { dept = d; deptMenuOpen = false })
            }
          }
        }

        if (departments.size > 1) {
          Text("Additional Matrix Departments", style = MaterialTheme.typography.labelLarge)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            departments.filter { !it.equals(dept, true) }.forEach { d ->
              val sel = extraDepts.contains(d)
              FilterChip(
                selected = sel,
                onClick = { if (sel) extraDepts.remove(d) else extraDepts.add(d) },
                label = { Text(d) },
              )
            }
          }
        }

        Box(modifier = Modifier.fillMaxWidth()) {
          OutlinedTextField(
            value = managerName.ifBlank { "No Reporting Manager" },
            onValueChange = {},
            readOnly = true,
            label = { Text("Reporting Manager") },
            trailingIcon = { TextButton(onClick = { mgrMenuOpen = true }) { Text("Pick") } },
            modifier = Modifier.fillMaxWidth(),
          )
          DropdownMenu(expanded = mgrMenuOpen, onDismissRequest = { mgrMenuOpen = false }) {
            DropdownMenuItem(text = { Text("None") }, onClick = { managerId = ""; managerName = ""; mgrMenuOpen = false })
            managerCandidates.forEach { mgr ->
              DropdownMenuItem(
                text = { Text("${mgr.name} (${mgr.tenantRoleEnum.label})") },
                onClick = { managerId = mgr.userId.ifBlank { mgr.id }; managerName = mgr.name; mgrMenuOpen = false },
              )
            }
          }
        }

        Text("Enterprise Role", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          assignableTenantRoles.forEach { r ->
            FilterChip(
              selected = selectedTenantRole == r,
              onClick = { selectedTenantRole = r },
              label = { Text(r.label) },
            )
          }
        }

        Text("Availability & Language", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          AvailabilityStatus.entries.forEach { av ->
            FilterChip(selected = availability == av, onClick = { availability = av }, label = { Text(av.label) })
          }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          SpeechLanguageOption.entries.forEach { lang ->
            FilterChip(selected = preferredLang == lang, onClick = { preferredLang = lang }, label = { Text(lang.shortTag) })
          }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
          Text("WhatsApp Notification Consent", modifier = Modifier.weight(1f))
          Switch(checked = waConsent, onCheckedChange = { waConsent = it })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text("Account Active", modifier = Modifier.weight(1f))
          Switch(checked = active, onCheckedChange = { active = it })
        }
        if (errorText != null) {
          Text(errorText!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          val normalizedWa = PhoneFormatUtils.normalizeToE164(whatsapp)
          when {
            name.isBlank() -> errorText = "Name is required."
            !PhoneFormatUtils.isValidE164OrEmpty(normalizedWa) ->
              errorText = "Enter valid E.164 WhatsApp number (e.g. +919876543210)."
            else -> {
              val parsedSkills = skillsText.split(",").map { it.trim() }.filter { it.isNotEmpty() }
              onSave(
                name, email, mobile, normalizedWa, dept, selectedTenantRole.toLegacyRole(),
                managerId, managerName, active, employeeCode, designation, parsedSkills,
                availability, preferredLang, waConsent, selectedTenantRole, selectedUnit,
                extraDepts.toList(), operationalLocation.trim(),
              )
            }
          }
        },
        enabled = !isBusy,
        modifier = Modifier.testTag("save_employee_button"),
      ) { Text(if (isBusy) "Saving..." else "Save") }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}
