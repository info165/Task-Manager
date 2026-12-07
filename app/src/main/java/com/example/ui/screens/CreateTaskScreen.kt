package com.example.ui.screens

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.VoiceAudioRecorder
import com.example.model.DateFormatUtils
import com.example.model.DepartmentRecord
import com.example.model.OrgUnit
import com.example.model.SpeechLanguageOption
import com.example.model.TaskCreationOutcome
import com.example.model.TaskPriority
import com.example.model.Team
import com.example.model.UserProfile
import com.example.model.VoiceTaskDraftResult
import com.example.model.WhatsappConfig
import com.example.ui.components.SearchFieldBar
import com.example.ui.theme.StatusCompleted
import com.example.ui.theme.StatusCompletedContainer
import com.example.ui.theme.StatusDueTodayContainer
import com.example.ui.theme.StatusDueTodayText
import com.example.ui.theme.StatusOverdue
import com.example.ui.theme.StatusOverdueContainer
import com.example.ui.theme.StatusOverdueText
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CreateTaskScreen(
  users: List<UserProfile>,
  teams: List<Team>,
  departments: List<String>,
  isBusy: Boolean,
  onUploadAttachment: (android.net.Uri, (String) -> Unit) -> Unit,
  onCreateTask: (
    title: String,
    description: String,
    additionalInstructions: String,
    department: String,
    priority: TaskPriority,
    deadlineMillis: Long,
    assignees: List<UserProfile>,
    team: Team?,
    attachments: List<String>,
  ) -> Unit,
  onNavigateBack: () -> Unit,
  whatsappConfig: WhatsappConfig = WhatsappConfig(),
  orgUnits: List<OrgUnit> = emptyList(),
  departmentRecords: List<DepartmentRecord> = emptyList(),
  onAddDepartment: (name: String, code: String, unitId: String, unitName: String, onDone: () -> Unit) -> Unit = { _, _, _, _, done -> done() },
  onCreateTaskEnterprise: (
    (
      title: String,
      description: String,
      additionalInstructions: String,
      department: String,
      priority: TaskPriority,
      deadlineMillis: Long,
      assignees: List<UserProfile>,
      team: Team?,
      attachments: List<String>,
      selectedUnit: OrgUnit?,
      scheduledStartMillis: Long?,
      estimatedDurationMinutes: Int,
    ) -> Unit
  )? = null,
  onProcessVoiceToDraft: (
    audioFile: File?,
    languageCode: String,
    onExtracted: (VoiceTaskDraftResult) -> Unit,
    onError: (String) -> Unit,
  ) -> Unit = { _, _, _, onErr -> onErr("Voice input is unavailable right now. Continue typing below.") },
  taskCreationOutcome: TaskCreationOutcome? = null,
  onClearOutcome: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val activeUsers = remember(users) { users.filter { it.active } }

  var unitMenuOpen by remember { mutableStateOf(false) }
  var selectedUnit by remember(orgUnits) {
    mutableStateOf(if (orgUnits.size == 1) orgUnits.first() else null)
  }

  var deptSearch by remember { mutableStateOf("") }
  var deptPickerExpanded by remember { mutableStateOf(false) }
  var selectedDepartment by remember(departments) {
    mutableStateOf(departments.firstOrNull() ?: "Operations")
  }
  var showAddDeptDialog by remember { mutableStateOf(false) }

  var empSearch by remember { mutableStateOf("") }
  var showAllOrgStaff by remember { mutableStateOf(false) }
  var selectedTeam by remember { mutableStateOf<Team?>(null) }
  var teamDropdownOpen by remember { mutableStateOf(false) }
  val selectedUserIds = remember { mutableStateListOf<String>() }

  var title by remember { mutableStateOf("") }
  var description by remember { mutableStateOf("") }
  var additionalInstructions by remember { mutableStateOf("") }
  var selectedPriority by remember { mutableStateOf(TaskPriority.MEDIUM) }
  var selectedDeadlinePreset by remember { mutableStateOf("TOMORROW") }
  var hasScheduledStart by remember { mutableStateOf(false) }
  var scheduledStartMillis by remember { mutableLongStateOf(System.currentTimeMillis() + 60L * 60L * 1000L) }
  var deadlineMillis by remember { mutableLongStateOf(computePresetDeadlineMillis("TOMORROW")) }
  var durationMinutesText by remember { mutableStateOf("60") }
  val attachmentLinks = remember { mutableStateListOf<String>() }
  var customLinkInput by remember { mutableStateOf("") }
  var advancedExpanded by remember { mutableStateOf(false) }
  var validationError by remember { mutableStateOf<String?>(null) }

  // Inline voice recording state
  val recorder = remember(context) { VoiceAudioRecorder(context) }
  var isRecording by remember { mutableStateOf(false) }
  var voiceStatusHint by remember { mutableStateOf<String?>(null) }

  DisposableEffect(recorder) {
    onDispose { recorder.release() }
  }

  fun startInlineRecording() {
    voiceStatusHint = null
    recorder.start()
      .onSuccess { isRecording = true }
      .onFailure {
        isRecording = false
        voiceStatusHint = "Voice unavailable — continue typing below."
      }
  }

  fun stopAndExtractVoice() {
    recorder.stop()
      .onSuccess { (file, _) ->
        isRecording = false
        onProcessVoiceToDraft(
          file,
          SpeechLanguageOption.EN_IN.code,
          { draft ->
            val ext = draft.extraction
            if (ext.taskTitle.isNotBlank()) title = ext.taskTitle
            val extractedDesc = ext.taskDescription.ifBlank { draft.transcript }
            if (extractedDesc.isNotBlank()) description = extractedDesc
            if (ext.department.isNotBlank()) {
              val matchedDept = departments.firstOrNull { it.equals(ext.department, ignoreCase = true) }
              if (matchedDept != null) selectedDepartment = matchedDept
            }
            selectedPriority = ext.priority
            parseIsoToMillis(ext.deadlineIso)?.let { parsedMs ->
              deadlineMillis = parsedMs
              selectedDeadlinePreset = "CUSTOM"
            }
            val topRecommended = draft.routing.recommendedEmployeeIds
            if (topRecommended.isNotEmpty()) {
              topRecommended.forEach { uid ->
                if (activeUsers.any { it.userId.ifBlank { it.id } == uid } && !selectedUserIds.contains(uid)) {
                  selectedUserIds.add(uid)
                }
              }
            }
            voiceStatusHint = "Voice draft applied — review fields below."
          },
          { _ ->
            voiceStatusHint = "Voice unavailable — continue typing below."
          },
        )
      }
      .onFailure {
        isRecording = false
        voiceStatusHint = "Voice unavailable — continue typing below."
      }
  }

  val micPermissionLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestPermission(),
  ) { granted ->
    if (granted) startInlineRecording()
    else voiceStatusHint = "Microphone permission declined — continue typing below."
  }

  BackHandler {
    if (isRecording) {
      recorder.cancel()
      isRecording = false
    } else {
      onNavigateBack()
    }
  }

  val photoPickerLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.PickVisualMedia(),
  ) { uri -> if (uri != null) onUploadAttachment(uri) { url -> attachmentLinks.add(url) } }

  val docPickerLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
  ) { uri -> if (uri != null) onUploadAttachment(uri) { url -> attachmentLinks.add(url) } }

  val mergedDepartments = remember(departments, departmentRecords, selectedUnit) {
    val selectedUnitId = selectedUnit?.let { it.unitId.ifBlank { it.id } }.orEmpty()
    val codeByName = departmentRecords.associate { it.name.lowercase() to it }
    val matchingUnit = departmentRecords
      .filter { it.active && selectedUnitId.isNotBlank() && it.unitId == selectedUnitId }
      .map { it.name }
    val orgWide = (departments + departmentRecords.filter { it.active }.map { it.name }).distinct()
    (matchingUnit + orgWide).distinct().map { name ->
      val rec = codeByName[name.lowercase()]
      Triple(name, rec?.departmentCode.orEmpty(), rec?.unitId.orEmpty() == selectedUnitId && selectedUnitId.isNotBlank())
    }
  }

  val selUnitId = selectedUnit?.let { it.unitId.ifBlank { it.id } }.orEmpty()
  val scopedCandidates = remember(activeUsers, showAllOrgStaff, selectedDepartment, selUnitId) {
    activeUsers.filter { emp ->
      if (showAllOrgStaff) true
      else {
        val matchesDept = selectedDepartment.isBlank() ||
          emp.department.equals(selectedDepartment, ignoreCase = true) ||
          selectedDepartment in emp.departmentIds
        val matchesUnit = selUnitId.isBlank() ||
          emp.primaryUnitId == selUnitId ||
          selUnitId in emp.unitHierarchyIds
        matchesDept && matchesUnit
      }
    }.ifEmpty { activeUsers }
  }
  val filteredCandidates = remember(scopedCandidates, empSearch) {
    val q = empSearch.trim().lowercase()
    scopedCandidates.filter { emp ->
      q.isEmpty() ||
        emp.name.lowercase().contains(q) ||
        emp.employeeCode.lowercase().contains(q) ||
        emp.designation.lowercase().contains(q)
    }
  }

  Scaffold(
    containerColor = MaterialTheme.colorScheme.background,
    topBar = {
      TopAppBar(
        title = {
          Text(
            text = "Create Task",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
          )
        },
        navigationIcon = {
          IconButton(
            onClick = {
              if (isRecording) {
                recorder.cancel()
                isRecording = false
              }
              onNavigateBack()
            },
          ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
          }
        },
        colors = TopAppBarDefaults.topAppBarColors(
          containerColor = MaterialTheme.colorScheme.surface,
          titleContentColor = MaterialTheme.colorScheme.onSurface,
        ),
      )
    },
    modifier = modifier.fillMaxSize(),
  ) { innerPadding ->
    Box(
      contentAlignment = Alignment.TopCenter,
      modifier = Modifier.fillMaxSize().padding(innerPadding),
    ) {
      Column(
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier
          .widthIn(max = 680.dp)
          .fillMaxSize()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 20.dp, vertical = 16.dp),
      ) {
        if (isBusy) {
          LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        // 1. WHAT NEEDS TO BE DONE?
        FormSectionCard(title = "What needs to be done?") {
          OutlinedTextField(
            value = title,
            onValueChange = {
              title = it
              if (validationError != null) validationError = null
            },
            label = { Text("Task Title *") },
            placeholder = { Text("e.g., Inspect Signal Panel at Platform 3") },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().testTag("create_task_title_input"),
          )

          OutlinedTextField(
            value = description,
            onValueChange = { description = it },
            label = { Text("Task Description") },
            placeholder = { Text("Type details or tap the microphone to dictate") },
            minLines = 3,
            maxLines = 6,
            shape = RoundedCornerShape(12.dp),
            trailingIcon = {
              IconButton(
                onClick = {
                  if (isRecording) {
                    stopAndExtractVoice()
                  } else {
                    val hasPerm = ContextCompat.checkSelfPermission(
                      context,
                      Manifest.permission.RECORD_AUDIO,
                    ) == PackageManager.PERMISSION_GRANTED
                    if (hasPerm) startInlineRecording()
                    else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                  }
                },
                modifier = Modifier.testTag("create_task_voice_mic_btn"),
              ) {
                Box(
                  contentAlignment = Alignment.Center,
                  modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(
                      if (isRecording) StatusOverdueContainer
                      else MaterialTheme.colorScheme.primaryContainer,
                    ),
                ) {
                  Icon(
                    imageVector = if (isRecording) Icons.Default.Stop else Icons.Default.Mic,
                    contentDescription = if (isRecording) "Stop recording" else "Dictate task details",
                    tint = if (isRecording) StatusOverdue else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                  )
                }
              }
            },
            modifier = Modifier.fillMaxWidth().testTag("create_task_desc_input"),
          )

          AnimatedVisibility(visible = isRecording) {
            Surface(
              color = StatusOverdueContainer,
              shape = RoundedCornerShape(10.dp),
              border = BorderStroke(1.dp, StatusOverdue.copy(alpha = 0.35f)),
              modifier = Modifier.fillMaxWidth().testTag("create_task_recording_bar"),
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
              ) {
                Text(
                  text = "Listening... Speak clearly",
                  style = MaterialTheme.typography.bodySmall,
                  fontWeight = FontWeight.SemiBold,
                  color = StatusOverdueText,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                  TextButton(
                    onClick = {
                      recorder.cancel()
                      isRecording = false
                    },
                  ) { Text("Cancel") }
                  Button(
                    onClick = { stopAndExtractVoice() },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusOverdue),
                  ) { Text("Stop & Fill") }
                }
              }
            }
          }

          if (voiceStatusHint != null) {
            Text(
              text = voiceStatusHint!!,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.testTag("create_task_voice_fallback_notice"),
            )
          }
        }

        // 2. ASSIGN TO WHOM?
        FormSectionCard(title = "Assign to whom?") {
          if (orgUnits.isNotEmpty()) {
            Box(modifier = Modifier.fillMaxWidth()) {
              OutlinedTextField(
                value = selectedUnit?.let { "${it.unitName} (${it.unitTypeEnum.label})" } ?: "All Units (Organisation Root)",
                onValueChange = {},
                readOnly = true,
                label = { Text("Unit / Division") },
                trailingIcon = {
                  IconButton(onClick = { unitMenuOpen = true }) {
                    Icon(Icons.Default.ExpandMore, contentDescription = "Select unit")
                  }
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                  .fillMaxWidth()
                  .clickable { unitMenuOpen = true }
                  .testTag("create_task_unit_dropdown"),
              )
              DropdownMenu(expanded = unitMenuOpen, onDismissRequest = { unitMenuOpen = false }) {
                DropdownMenuItem(
                  text = { Text("All Units (Organisation Root)") },
                  onClick = {
                    selectedUnit = null
                    unitMenuOpen = false
                  },
                )
                orgUnits.forEach { u ->
                  val indent = "  ".repeat(u.hierarchyDepth.coerceIn(0, 4))
                  DropdownMenuItem(
                    text = { Text("$indent${u.unitName} (${u.unitTypeEnum.label})") },
                    onClick = {
                      selectedUnit = u
                      unitMenuOpen = false
                    },
                  )
                }
              }
            }
          }

          // Searchable Department Selector
          Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
              .fillMaxWidth()
              .clickable { deptPickerExpanded = !deptPickerExpanded }
              .testTag("create_task_dept_selector"),
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
              modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = "Department",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                  text = selectedDepartment.ifBlank { "Select Department" },
                  style = MaterialTheme.typography.bodyLarge,
                  fontWeight = FontWeight.Medium,
                  color = MaterialTheme.colorScheme.onSurface,
                )
              }
              Icon(
                imageVector = if (deptPickerExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = "Toggle department picker",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }

          AnimatedVisibility(visible = deptPickerExpanded) {
            Column(
              verticalArrangement = Arrangement.spacedBy(8.dp),
              modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                .padding(12.dp),
            ) {
              Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
              ) {
                Box(modifier = Modifier.weight(1f)) {
                  SearchFieldBar(
                    query = deptSearch,
                    onQueryChange = { deptSearch = it },
                    placeholder = "Search department...",
                    testTag = "create_task_dept_search",
                  )
                }
                OutlinedButton(
                  onClick = { showAddDeptDialog = true },
                  modifier = Modifier.height(48.dp).testTag("create_task_add_dept_btn"),
                ) {
                  Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(4.dp))
                  Text("New")
                }
              }
              val dq = deptSearch.trim().lowercase()
              val visibleDepts = mergedDepartments.filter { (name, code, _) ->
                dq.isEmpty() || name.lowercase().contains(dq) || code.lowercase().contains(dq)
              }
              FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                visibleDepts.forEach { (name, code, _) ->
                  val label = if (code.isNotBlank()) "$name ($code)" else name
                  FilterChip(
                    selected = selectedDepartment.equals(name, ignoreCase = true),
                    onClick = {
                      selectedDepartment = name
                      deptPickerExpanded = false
                    },
                    label = { Text(label) },
                  )
                }
              }
            }
          }

          if (teams.isNotEmpty()) {
            Box(modifier = Modifier.fillMaxWidth()) {
              OutlinedTextField(
                value = selectedTeam?.name ?: "None (Select individuals below)",
                onValueChange = {},
                readOnly = true,
                label = { Text("Quick-fill from Team (Optional)") },
                trailingIcon = {
                  TextButton(onClick = { teamDropdownOpen = true }) { Text("Pick") }
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
              )
              DropdownMenu(expanded = teamDropdownOpen, onDismissRequest = { teamDropdownOpen = false }) {
                DropdownMenuItem(
                  text = { Text("None") },
                  onClick = {
                    selectedTeam = null
                    teamDropdownOpen = false
                  },
                )
                teams.forEach { team ->
                  DropdownMenuItem(
                    text = { Text("${team.name} (${team.memberIds.size} members)") },
                    onClick = {
                      selectedTeam = team
                      selectedDepartment = team.department
                      team.memberIds.forEach { id ->
                        if (!selectedUserIds.contains(id)) selectedUserIds.add(id)
                      }
                      teamDropdownOpen = false
                    },
                  )
                }
              }
            }
          }

          if (selectedUserIds.isNotEmpty()) {
            val selectedEmployees = activeUsers.filter { (it.userId.ifBlank { it.id }) in selectedUserIds }
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              selectedEmployees.forEach { emp ->
                val uid = emp.userId.ifBlank { emp.id }
                InputChip(
                  selected = true,
                  onClick = { selectedUserIds.remove(uid) },
                  label = { Text(emp.name) },
                  trailingIcon = {
                    Icon(Icons.Default.Close, contentDescription = "Remove ${emp.name}", modifier = Modifier.size(16.dp))
                  },
                )
              }
            }
          }

          SearchFieldBar(
            query = empSearch,
            onQueryChange = { empSearch = it },
            placeholder = "Search employees by name or code...",
            testTag = "create_task_emp_search",
          )

          Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
              text = "Showing ${filteredCandidates.size} in $selectedDepartment" +
                (selectedUnit?.let { " • ${it.unitName}" } ?: ""),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.weight(1f),
            )
            TextButton(
              onClick = { showAllOrgStaff = !showAllOrgStaff },
              modifier = Modifier.testTag("create_task_show_all_toggle"),
            ) {
              Text(if (showAllOrgStaff) "Filter by Dept" else "Show All Staff")
            }
          }

          if (filteredCandidates.isEmpty()) {
            Text(
              text = "No active employees matched. Tap 'Show All Staff' or add employees in People.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.error,
            )
          } else {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
              filteredCandidates.forEach { emp ->
                val empUid = emp.userId.ifBlank { emp.id }
                val checked = selectedUserIds.contains(empUid)
                Surface(
                  color = if (checked) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.38f)
                  else MaterialTheme.colorScheme.surface,
                  shape = RoundedCornerShape(10.dp),
                  border = BorderStroke(
                    width = 1.dp,
                    color = if (checked) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                    else MaterialTheme.colorScheme.outlineVariant,
                  ),
                  modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                      if (checked) selectedUserIds.remove(empUid) else selectedUserIds.add(empUid)
                      if (validationError != null) validationError = null
                    }
                    .testTag("create_task_emp_row_$empUid"),
                ) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                  ) {
                    Checkbox(
                      checked = checked,
                      onCheckedChange = { isChecked ->
                        if (isChecked && !selectedUserIds.contains(empUid)) selectedUserIds.add(empUid)
                        else if (!isChecked) selectedUserIds.remove(empUid)
                        if (validationError != null) validationError = null
                      },
                    )
                    Column(modifier = Modifier.weight(1f)) {
                      val codeSuffix = emp.employeeCode.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                      Text("${emp.name}$codeSuffix", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                      Text(
                        text = listOfNotNull(
                          emp.designation.takeIf { it.isNotBlank() },
                          emp.department,
                          emp.whatsappNumber.ifBlank { "No WhatsApp" },
                        ).joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                    }
                  }
                }
              }
            }
          }
        }

        // 3. WHEN IS IT DUE?
        FormSectionCard(title = "When is it due?") {
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            listOf(
              "TODAY" to "Today",
              "TOMORROW" to "Tomorrow",
              "NEXT_WEEK" to "Next Week",
              "CUSTOM" to "Custom Date",
            ).forEach { (key, label) ->
              FilterChip(
                selected = selectedDeadlinePreset == key,
                onClick = {
                  selectedDeadlinePreset = key
                  if (key == "CUSTOM") {
                    pickDateTime(context, deadlineMillis) { deadlineMillis = it }
                  } else {
                    deadlineMillis = computePresetDeadlineMillis(key)
                  }
                },
                label = { Text(label) },
                modifier = Modifier.testTag("deadline_preset_$key"),
              )
            }
          }

          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Due Date & Time",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Text(
                text = DateFormatUtils.formatDateMillis(deadlineMillis),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
              )
            }
            OutlinedButton(
              onClick = {
                selectedDeadlinePreset = "CUSTOM"
                pickDateTime(context, deadlineMillis) { deadlineMillis = it }
              },
              modifier = Modifier.height(44.dp).testTag("pick_deadline_button"),
            ) {
              Icon(Icons.Default.CalendarMonth, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(6.dp))
              Text("Change")
            }
          }
        }

        // 4. PRIORITY
        FormSectionCard(title = "Priority") {
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            TaskPriority.entries.forEach { prio ->
              FilterChip(
                selected = selectedPriority == prio,
                onClick = { selectedPriority = prio },
                label = { Text(prio.label) },
                modifier = Modifier.testTag("prio_${prio.name}"),
              )
            }
          }
        }

        // 5. ADVANCED DETAILS (Collapsible, hidden by default)
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
              modifier = Modifier
                .fillMaxWidth()
                .clickable { advancedExpanded = !advancedExpanded }
                .testTag("create_task_advanced_toggle"),
            ) {
              Column {
                Text(
                  text = "Advanced Details",
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.SemiBold,
                )
                Text(
                  text = "Scheduled start, estimated duration, attachments & instructions",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Icon(
                imageVector = if (advancedExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = "Toggle Advanced Details",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }

            AnimatedVisibility(visible = advancedExpanded) {
              Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                HorizontalDivider()

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text("Scheduled Start Time", style = MaterialTheme.typography.labelLarge)
                    Text(
                      text = if (hasScheduledStart) DateFormatUtils.formatDateMillis(scheduledStartMillis) else "Start immediately",
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                  Switch(checked = hasScheduledStart, onCheckedChange = { hasScheduledStart = it })
                }

                if (hasScheduledStart) {
                  OutlinedButton(
                    onClick = { pickDateTime(context, scheduledStartMillis) { scheduledStartMillis = it } },
                    modifier = Modifier.height(44.dp),
                  ) {
                    Icon(Icons.Default.Schedule, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Pick Scheduled Start")
                  }
                }

                Text("Estimated Duration (minutes)", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                  listOf(15, 30, 60, 120, 240).forEach { mins ->
                    FilterChip(
                      selected = durationMinutesText == mins.toString(),
                      onClick = { durationMinutesText = mins.toString() },
                      label = { Text("${mins}m") },
                    )
                  }
                }
                OutlinedTextField(
                  value = durationMinutesText,
                  onValueChange = { ch -> durationMinutesText = ch.filter { it.isDigit() } },
                  label = { Text("Custom Duration (mins)") },
                  singleLine = true,
                  modifier = Modifier.fillMaxWidth(),
                )

                Text("Attachments (${attachmentLinks.size})", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                  OutlinedButton(
                    onClick = {
                      photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    modifier = Modifier.weight(1f).height(44.dp),
                  ) {
                    Icon(Icons.Default.Image, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Photo")
                  }
                  OutlinedButton(
                    onClick = { docPickerLauncher.launch(arrayOf("*/*")) },
                    modifier = Modifier.weight(1f).height(44.dp),
                  ) {
                    Icon(Icons.Default.AttachFile, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Document")
                  }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                  OutlinedTextField(
                    value = customLinkInput,
                    onValueChange = { customLinkInput = it },
                    label = { Text("Or paste document URL") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                  )
                  OutlinedButton(
                    onClick = {
                      val clean = customLinkInput.trim()
                      if (clean.isNotEmpty()) {
                        attachmentLinks.add(clean)
                        customLinkInput = ""
                      }
                    },
                    modifier = Modifier.height(48.dp),
                  ) { Text("Add") }
                }
                attachmentLinks.forEachIndexed { idx, link ->
                  Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(link, style = MaterialTheme.typography.bodySmall, maxLines = 1, modifier = Modifier.weight(1f))
                    IconButton(onClick = { attachmentLinks.removeAt(idx) }) {
                      Icon(Icons.Default.Close, contentDescription = "Remove attachment")
                    }
                  }
                }

                OutlinedTextField(
                  value = additionalInstructions,
                  onValueChange = { additionalInstructions = it },
                  label = { Text("Additional Instructions") },
                  minLines = 2,
                  maxLines = 4,
                  modifier = Modifier.fillMaxWidth(),
                )
              }
            }
          }
        }

        if (validationError != null) {
          Text(
            text = validationError!!,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.testTag("create_task_validation_error"),
          )
        }

        Button(
          onClick = {
            val assignees = activeUsers.filter { selectedUserIds.contains(it.userId.ifBlank { it.id }) }
            when {
              title.isBlank() -> validationError = "Please enter a task title."
              assignees.isEmpty() && selectedTeam == null ->
                validationError = "Please select at least one employee or team."
              else -> {
                validationError = null
                val startMs = if (hasScheduledStart) scheduledStartMillis else null
                val durationMins = durationMinutesText.toIntOrNull() ?: 0
                if (onCreateTaskEnterprise != null) {
                  onCreateTaskEnterprise(
                    title.trim(),
                    description.trim(),
                    additionalInstructions.trim(),
                    selectedDepartment,
                    selectedPriority,
                    deadlineMillis,
                    assignees,
                    selectedTeam,
                    attachmentLinks.toList(),
                    selectedUnit,
                    startMs,
                    durationMins,
                  )
                } else {
                  onCreateTask(
                    title.trim(),
                    description.trim(),
                    additionalInstructions.trim(),
                    selectedDepartment,
                    selectedPriority,
                    deadlineMillis,
                    assignees,
                    selectedTeam,
                    attachmentLinks.toList(),
                  )
                }
              }
            }
          },
          enabled = !isBusy,
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .testTag("submit_create_task_button"),
        ) {
          Text(
            text = if (isBusy) "ASSIGNING TASK..." else "ASSIGN TASK",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
          )
        }
        Spacer(Modifier.height(24.dp))
      }
    }
  }

  if (showAddDeptDialog) {
    var newDeptName by remember { mutableStateOf("") }
    var newDeptCode by remember { mutableStateOf("") }
    AlertDialog(
      onDismissRequest = { showAddDeptDialog = false },
      title = { Text("Create Department") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          OutlinedTextField(
            value = newDeptName,
            onValueChange = { newDeptName = it },
            label = { Text("Department Name *") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          OutlinedTextField(
            value = newDeptCode,
            onValueChange = { newDeptCode = it },
            label = { Text("Department Code (optional)") },
            placeholder = { Text("e.g., S&T, OPS") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
        }
      },
      confirmButton = {
        Button(
          onClick = {
            if (newDeptName.isNotBlank()) {
              val uid = selectedUnit?.let { it.unitId.ifBlank { it.id } }.orEmpty()
              val uname = selectedUnit?.unitName.orEmpty()
              onAddDepartment(newDeptName.trim(), newDeptCode.trim(), uid, uname) {
                selectedDepartment = newDeptName.trim()
                showAddDeptDialog = false
              }
            }
          },
        ) { Text("Create") }
      },
      dismissButton = { TextButton(onClick = { showAddDeptDialog = false }) { Text("Cancel") } },
    )
  }

  if (taskCreationOutcome != null) {
    val isLiveSent = taskCreationOutcome.whatsappSent
    val statusBg = if (isLiveSent) StatusCompletedContainer else StatusDueTodayContainer
    val statusFg = if (isLiveSent) StatusCompleted else StatusDueTodayText
    AlertDialog(
      onDismissRequest = {
        onClearOutcome()
        onNavigateBack()
      },
      title = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Icon(
            imageVector = if (isLiveSent) Icons.Default.CheckCircle else Icons.Default.WarningAmber,
            contentDescription = null,
            tint = statusFg,
          )
          Text("Task Assigned")
        }
      },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.testTag("task_creation_outcome_dialog")) {
          Text(
            text = "${taskCreationOutcome.taskCode} • ${taskCreationOutcome.taskTitle}",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
          )
          if (taskCreationOutcome.assigneeSummary.isNotBlank()) {
            Text(
              text = "Assigned to: ${taskCreationOutcome.assigneeSummary}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Surface(
            color = statusBg,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Text(
                text = taskCreationOutcome.whatsappStatusLabel,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = statusFg,
              )
              if (taskCreationOutcome.whatsappDetails.isNotBlank()) {
                Text(
                  text = taskCreationOutcome.whatsappDetails,
                  style = MaterialTheme.typography.bodySmall,
                  color = statusFg,
                )
              }
            }
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            onClearOutcome()
            onNavigateBack()
          },
          modifier = Modifier.testTag("task_created_done_button"),
        ) { Text("Done") }
      },
    )
  }
}

@Composable
private fun FormSectionCard(
  title: String,
  content: @Composable () -> Unit,
) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    shape = RoundedCornerShape(14.dp),
    modifier = Modifier
      .fillMaxWidth()
      .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
  ) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
      )
      content()
    }
  }
}

private fun computePresetDeadlineMillis(preset: String): Long {
  val now = Calendar.getInstance()
  val cal = Calendar.getInstance()
  when (preset) {
    "TODAY" -> {
      cal.set(Calendar.HOUR_OF_DAY, 18)
      cal.set(Calendar.MINUTE, 0)
      cal.set(Calendar.SECOND, 0)
      if (cal.timeInMillis <= now.timeInMillis) {
        cal.timeInMillis = now.timeInMillis + 2L * 60L * 60L * 1000L
      }
    }
    "NEXT_WEEK" -> {
      cal.add(Calendar.DAY_OF_YEAR, 7)
      cal.set(Calendar.HOUR_OF_DAY, 18)
      cal.set(Calendar.MINUTE, 0)
      cal.set(Calendar.SECOND, 0)
    }
    else -> {
      cal.add(Calendar.DAY_OF_YEAR, 1)
      cal.set(Calendar.HOUR_OF_DAY, 18)
      cal.set(Calendar.MINUTE, 0)
      cal.set(Calendar.SECOND, 0)
    }
  }
  return cal.timeInMillis
}

private fun parseIsoToMillis(iso: String?): Long? {
  if (iso.isNullOrBlank()) return null
  val patterns = listOf("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd'T'HH:mm", "yyyy-MM-dd")
  for (p in patterns) {
    runCatching {
      val sdf = SimpleDateFormat(p, Locale.US)
      return sdf.parse(iso)?.time
    }
  }
  return null
}

private fun pickDateTime(
  context: android.content.Context,
  initialMillis: Long,
  onPicked: (Long) -> Unit,
) {
  val cal = Calendar.getInstance().apply { timeInMillis = initialMillis }
  DatePickerDialog(
    context,
    { _, y, m, d ->
      TimePickerDialog(
        context,
        { _, hh, mm ->
          val picked = Calendar.getInstance().apply { set(y, m, d, hh, mm, 0) }
          onPicked(picked.timeInMillis)
        },
        cal.get(Calendar.HOUR_OF_DAY),
        cal.get(Calendar.MINUTE),
        false,
      ).show()
    },
    cal.get(Calendar.YEAR),
    cal.get(Calendar.MONTH),
    cal.get(Calendar.DAY_OF_MONTH),
  ).show()
}
