package com.example.ui.screens

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import com.example.model.BulkEmployeeImportResult
import com.example.model.BulkEmployeeImportRow
import com.example.model.OrgUnit
import com.example.model.UserProfile
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusDangerContainer
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusSuccessContainer

@Composable
fun BulkEmployeeImportDialog(
  isBusy: Boolean,
  importResult: BulkEmployeeImportResult?,
  onRunImport: (List<BulkEmployeeImportRow>, Boolean) -> Unit,
  onClearResult: () -> Unit,
  onDismiss: () -> Unit,
) {
  val context = LocalContext.current
  var parsedRows by remember { mutableStateOf<List<BulkEmployeeImportRow>>(emptyList()) }
  var selectedFileName by remember { mutableStateOf("") }
  var fileError by remember { mutableStateOf<String?>(null) }
  var autoCreateUnitsAndDepts by remember { mutableStateOf(true) }

  val privilegedAttempts = remember(parsedRows) {
    parsedRows.count { BulkImportExportHelper.isPrivilegedRoleAttempt(it.requestedRole) }
  }

  val csvTemplateLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.CreateDocument("text/csv"),
  ) { uri ->
    if (uri != null) {
      writeBytesToUri(context, uri, BulkImportExportHelper.generateEmployeeCsvTemplate().toByteArray(Charsets.UTF_8))
    }
  }

  val xlsxTemplateLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
  ) { uri ->
    if (uri != null) {
      writeBytesToUri(context, uri, BulkImportExportHelper.generateEmployeeXlsxTemplateBytes())
    }
  }

  val uploadFileLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri != null) {
      onClearResult()
      val name = queryDisplayName(context, uri)
      selectedFileName = name
      val bytes = runCatching {
        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
      }.getOrNull()
      if (bytes == null || bytes.isEmpty()) {
        fileError = "Unable to read selected file."
        parsedRows = emptyList()
      } else {
        val rows = runCatching { BulkImportExportHelper.parseEmployeeRows(bytes, name) }.getOrDefault(emptyList())
        if (rows.isEmpty()) {
          fileError = "No valid employee rows found. Ensure headers match the template."
        } else {
          fileError = null
        }
        parsedRows = rows
      }
    }
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Bulk Employee Import (CSV / XLSX)") },
    text = {
      Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.verticalScroll(rememberScrollState()),
      ) {
        Text(
          text = "Mandatory columns: Name, Designation, Department, WhatsApp Number (+91...). Optional: Unit, Division, Employee Code, Reporting Manager, Email.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
          OutlinedButton(
            onClick = { csvTemplateLauncher.launch("task_manager_employees_template.csv") },
            modifier = Modifier.weight(1f).testTag("download_csv_template_btn"),
          ) { Text("CSV Template") }
          OutlinedButton(
            onClick = { xlsxTemplateLauncher.launch("task_manager_employees_template.xlsx") },
            modifier = Modifier.weight(1f).testTag("download_xlsx_template_btn"),
          ) { Text("XLSX Template") }
        }

        Button(
          onClick = {
            uploadFileLauncher.launch(
              arrayOf(
                "text/csv",
                "text/comma-separated-values",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "application/octet-stream",
                "*/*",
              ),
            )
          },
          enabled = !isBusy,
          modifier = Modifier.fillMaxWidth().height(48.dp).testTag("upload_bulk_file_btn"),
        ) { Text("Select CSV or XLSX File") }

        if (selectedFileName.isNotBlank()) {
          Text(
            text = "File: $selectedFileName (${parsedRows.size} row(s) parsed)",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
          )
        }

        if (privilegedAttempts > 0) {
          Surface(color = StatusDangerContainer, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
            Text(
              text = "Security notice: $privilegedAttempts row(s) requested Admin/Owner role. Spreadsheet uploads never grant elevated privileges and will clamp those rows to Employee.",
              color = StatusDanger,
              style = MaterialTheme.typography.bodySmall,
              modifier = Modifier.padding(10.dp),
            )
          }
        }

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
          Text(
            text = "Auto-create missing Units & Departments",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
          )
          Switch(checked = autoCreateUnitsAndDepts, onCheckedChange = { autoCreateUnitsAndDepts = it })
        }

        if (fileError != null) {
          Text(fileError!!, color = StatusDanger, style = MaterialTheme.typography.bodySmall)
        }

        if (importResult != null) {
          HorizontalDivider()
          Surface(
            color = if (importResult.errorCount == 0) StatusSuccessContainer else StatusDangerContainer,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Text(
                text = "Imported ${importResult.importedCount} / ${importResult.totalRows} (${importResult.errorCount} skipped)",
                fontWeight = FontWeight.Bold,
                color = if (importResult.errorCount == 0) StatusSuccess else StatusDanger,
                style = MaterialTheme.typography.bodyMedium,
              )
              if (importResult.createdDepartments.isNotEmpty()) {
                Text("Created Depts: ${importResult.createdDepartments.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
              }
              if (importResult.createdUnits.isNotEmpty()) {
                Text("Created Units: ${importResult.createdUnits.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
              }
              importResult.results.filter { it.error.isNotBlank() }.take(5).forEach { r ->
                Text("Row ${r.rowIndex} (${r.name}): ${r.error}", color = StatusDanger, style = MaterialTheme.typography.bodySmall)
              }
            }
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = { onRunImport(parsedRows, autoCreateUnitsAndDepts) },
        enabled = !isBusy && parsedRows.isNotEmpty(),
        modifier = Modifier.testTag("run_bulk_import_btn"),
      ) { Text(if (isBusy) "Importing..." else "Import Employees") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Close") }
    },
  )
}

@Composable
fun UnitTransferDialog(
  employee: UserProfile,
  orgUnits: List<OrgUnit>,
  departments: List<String>,
  managerCandidates: List<UserProfile>,
  isBusy: Boolean,
  onDismiss: () -> Unit,
  onConfirmTransfer: (newUnit: OrgUnit, newDepartment: String, newManager: UserProfile?) -> Unit,
) {
  var selectedUnit by remember(employee.primaryUnitId, orgUnits) {
    mutableStateOf(
      orgUnits.firstOrNull { (it.unitId.ifBlank { it.id }) == employee.primaryUnitId } ?: orgUnits.firstOrNull(),
    )
  }
  var selectedDept by remember(employee.department) {
    mutableStateOf(employee.department.ifBlank { departments.firstOrNull() ?: "Operations" })
  }
  var selectedMgr by remember(employee.reportingManagerId, managerCandidates) {
    mutableStateOf(managerCandidates.firstOrNull { (it.userId.ifBlank { it.id }) == employee.reportingManagerId })
  }
  var unitMenu by remember { mutableStateOf(false) }
  var deptMenu by remember { mutableStateOf(false) }
  var mgrMenu by remember { mutableStateOf(false) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Transfer ${employee.name}") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          text = "Update unit, department, and reporting manager in one atomic transfer.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box(modifier = Modifier.fillMaxWidth()) {
          OutlinedTextField(
            value = selectedUnit?.unitName ?: "No units configured",
            onValueChange = {},
            readOnly = true,
            label = { Text("New Unit / Station / Division") },
            trailingIcon = { TextButton(onClick = { unitMenu = true }) { Text("Pick") } },
            modifier = Modifier.fillMaxWidth(),
          )
          DropdownMenu(expanded = unitMenu, onDismissRequest = { unitMenu = false }) {
            orgUnits.forEach { u ->
              DropdownMenuItem(
                text = { Text("${u.unitName} (${u.unitTypeEnum.label})") },
                onClick = {
                  selectedUnit = u
                  unitMenu = false
                },
              )
            }
          }
        }

        Box(modifier = Modifier.fillMaxWidth()) {
          OutlinedTextField(
            value = selectedDept,
            onValueChange = {},
            readOnly = true,
            label = { Text("New Department") },
            trailingIcon = { TextButton(onClick = { deptMenu = true }) { Text("Pick") } },
            modifier = Modifier.fillMaxWidth(),
          )
          DropdownMenu(expanded = deptMenu, onDismissRequest = { deptMenu = false }) {
            departments.forEach { d ->
              DropdownMenuItem(
                text = { Text(d) },
                onClick = {
                  selectedDept = d
                  deptMenu = false
                },
              )
            }
          }
        }

        Box(modifier = Modifier.fillMaxWidth()) {
          OutlinedTextField(
            value = selectedMgr?.name ?: "Keep / Unassigned",
            onValueChange = {},
            readOnly = true,
            label = { Text("New Reporting Manager") },
            trailingIcon = { TextButton(onClick = { mgrMenu = true }) { Text("Pick") } },
            modifier = Modifier.fillMaxWidth(),
          )
          DropdownMenu(expanded = mgrMenu, onDismissRequest = { mgrMenu = false }) {
            DropdownMenuItem(
              text = { Text("Unassigned") },
              onClick = {
                selectedMgr = null
                mgrMenu = false
              },
            )
            managerCandidates.forEach { mgr ->
              DropdownMenuItem(
                text = { Text("${mgr.name} (${mgr.department})") },
                onClick = {
                  selectedMgr = mgr
                  mgrMenu = false
                },
              )
            }
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = { selectedUnit?.let { onConfirmTransfer(it, selectedDept, selectedMgr) } },
        enabled = !isBusy && selectedUnit != null,
        modifier = Modifier.testTag("confirm_transfer_unit_btn"),
      ) { Text(if (isBusy) "Transferring..." else "Confirm Transfer") }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}

fun queryDisplayName(context: Context, uri: Uri): String {
  context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
    if (idx >= 0 && cursor.moveToFirst()) {
      return cursor.getString(idx) ?: "upload"
    }
  }
  return uri.lastPathSegment ?: "upload"
}

fun writeBytesToUri(context: Context, uri: Uri, bytes: ByteArray) {
  runCatching {
    context.contentResolver.openOutputStream(uri)?.use { out ->
      out.write(bytes)
      out.flush()
    }
  }
}
