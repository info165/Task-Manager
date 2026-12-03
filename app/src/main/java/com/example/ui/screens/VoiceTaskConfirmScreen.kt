package com.example.ui.screens

import android.app.DatePickerDialog
import android.app.TimePickerDialog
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.AvailabilityStatus
import com.example.model.DateFormatUtils
import com.example.model.RoutingCandidate
import com.example.model.RoutingRecommendation
import com.example.model.TaskPriority
import com.example.model.Team
import com.example.model.UserProfile
import com.example.model.VoiceTaskDraftResult
import com.example.model.VoiceTaskExtraction
import com.example.model.WhatsappConfig
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.MockModeBanner
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusInfo
import com.example.ui.theme.StatusInfoContainer
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusSuccessContainer
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.StatusWarningContainer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun VoiceTaskConfirmScreen(
  draft: VoiceTaskDraftResult?,
  users: List<UserProfile>,
  teams: List<Team>,
  departments: List<String>,
  whatsappConfig: WhatsappConfig,
  isBusy: Boolean,
  onRecomputeRouting: (VoiceTaskExtraction, (RoutingRecommendation) -> Unit) -> Unit,
  onConfirmAndAssign: (
    draftId: String,
    title: String,
    description: String,
    additionalInstructions: String,
    department: String,
    requiredDesignation: String,
    requiredSkills: List<String>,
    location: String,
    completionEvidenceRequired: Boolean,
    priority: TaskPriority,
    deadlineIso: String,
    assignedEmployeeIds: List<String>,
    teamId: String,
    teamName: String,
    transcript: String,
    autoSendWhatsapp: Boolean,
  ) -> Unit,
  onCancelDraft: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  BackHandler { onCancelDraft(draft?.draftId ?: "") }

  if (draft == null) {
    Scaffold(
      topBar = {
        TopAppBar(
          title = { Text("Voice Task Preview") },
          navigationIcon = {
            IconButton(onClick = { onCancelDraft("") }) {
              Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
          },
        )
      },
    ) { innerPadding ->
      Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.fillMaxSize().padding(innerPadding).padding(16.dp),
      ) {
        EmptyStateCard(
          title = "No active voice task draft",
          subtitle = "Tap SPEAK & ASSIGN TASK on the dashboard to dictate a task.",
        )
      }
    }
    return
  }

  val extraction = draft.extraction
  var isEditMode by remember(draft.draftId) { mutableStateOf(false) }

  var title by remember(draft.draftId) { mutableStateOf(extraction.taskTitle) }
  var description by remember(draft.draftId) { mutableStateOf(extraction.taskDescription) }
  var additionalInstructions by remember(draft.draftId) { mutableStateOf("") }
  var department by remember(draft.draftId) {
    mutableStateOf(extraction.department.ifBlank { departments.firstOrNull() ?: "Operations" })
  }
  var requiredDesignation by remember(draft.draftId) { mutableStateOf(extraction.requiredDesignation) }
  var requiredSkillsText by remember(draft.draftId) {
    mutableStateOf(extraction.requiredSkills.joinToString(", "))
  }
  var location by remember(draft.draftId) { mutableStateOf(extraction.location) }
  var evidenceRequired by remember(draft.draftId) { mutableStateOf(extraction.completionEvidenceRequired) }
  var priority by remember(draft.draftId) { mutableStateOf(extraction.priority) }
  var autoSendWhatsapp by remember(draft.draftId) { mutableStateOf(whatsappConfig.autoSendOnTaskAssign) }

  val initialDeadlineMillis = remember(draft.draftId) {
    parseIsoToMillisOrNull(extraction.deadlineIso)
  }
  var hasExplicitDeadline by remember(draft.draftId) {
    mutableStateOf(initialDeadlineMillis != null)
  }
  var deadlineMillis by remember(draft.draftId) {
    mutableLongStateOf(initialDeadlineMillis ?: (System.currentTimeMillis() + 24L * 60 * 60 * 1000))
  }

  var deptMenuOpen by remember { mutableStateOf(false) }
  var selectedTeam by remember(draft.draftId) { mutableStateOf<Team?>(null) }
  val selectedEmployeeIds = remember(draft.draftId) {
    mutableStateListOf<String>().apply {
      addAll(draft.routing.recommendedEmployeeIds)
    }
  }
  var routing by remember(draft.draftId) { mutableStateOf(draft.routing) }
  var validationError by remember { mutableStateOf<String?>(null) }

  val activeEmployees = remember(users) { users.filter { it.active } }

  fun buildCurrentExtraction(): VoiceTaskExtraction {
    val parsedSkills = requiredSkillsText.split(",").map { it.trim() }.filter { it.isNotEmpty() }
    return extraction.copy(
      taskTitle = title.trim(),
      taskDescription = description.trim(),
      department = department.trim(),
      requiredDesignation = requiredDesignation.trim(),
      requiredSkills = parsedSkills,
      priority = priority,
      deadlineIso = if (hasExplicitDeadline) formatMillisAsIso(deadlineMillis) else null,
      location = location.trim(),
      completionEvidenceRequired = evidenceRequired,
    )
  }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text("Task Preview & Assign") },
        navigationIcon = {
          IconButton(onClick = { onCancelDraft(draft.draftId) }) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
          }
        },
        actions = {
          TextButton(
            onClick = { isEditMode = !isEditMode },
            modifier = Modifier.testTag("voice_edit_task_button"),
          ) {
            Icon(Icons.Default.Edit, contentDescription = null)
            Spacer(Modifier.width(4.dp))
            Text(if (isEditMode) "DONE EDIT" else "EDIT TASK")
          }
        },
      )
    },
    modifier = modifier.fillMaxSize(),
  ) { innerPadding ->
    LazyColumn(
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      modifier = Modifier.fillMaxSize().padding(innerPadding),
    ) {
      item {
        Box(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
          MockModeBanner(config = whatsappConfig)
        }
      }

      // Transcript & AI Extraction Status Card
      item {
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          shape = MaterialTheme.shapes.medium,
          modifier = Modifier
            .widthIn(max = 760.dp)
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
              Text(
                text = "Transcript (${draft.languageCode} • ASR: ${draft.asrMode} • AI: ${draft.geminiMode})",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
              )
            }
            Text(
              text = "\"${draft.transcript}\"",
              style = MaterialTheme.typography.bodyMedium,
            )
            if (routing.autoAssignEligible) {
              Surface(color = StatusSuccessContainer, shape = MaterialTheme.shapes.small) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  modifier = Modifier.fillMaxWidth().padding(10.dp),
                ) {
                  Icon(Icons.Default.CheckCircle, contentDescription = null, tint = StatusSuccess)
                  Spacer(Modifier.width(8.dp))
                  Text(
                    text = routing.autoAssignReason.ifBlank { "Single high-confidence assignee matched by Routing Engine." },
                    style = MaterialTheme.typography.bodySmall,
                    color = StatusSuccess,
                  )
                }
              }
            }
            if (extraction.clarificationRequired || extraction.missingInformation.isNotEmpty() || routing.needsClarification) {
              Surface(color = StatusWarningContainer, shape = MaterialTheme.shapes.small) {
                Row(
                  verticalAlignment = Alignment.Top,
                  modifier = Modifier.fillMaxWidth().padding(10.dp),
                ) {
                  Icon(Icons.Default.WarningAmber, contentDescription = null, tint = StatusWarning)
                  Spacer(Modifier.width(8.dp))
                  Column {
                    val alertHeadline = when {
                      extraction.clarificationQuestion.isNotBlank() -> extraction.clarificationQuestion
                      routing.clarificationReason.isNotBlank() -> routing.clarificationReason
                      else -> "Some task details need confirmation before assigning."
                    }
                    Text(alertHeadline, style = MaterialTheme.typography.labelLarge, color = StatusWarning)
                    if (extraction.missingInformation.isNotEmpty()) {
                      Text(
                        text = "Missing/Unspecified: ${extraction.missingInformation.joinToString(", ")}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                      )
                    }
                  }
                }
              }
            }
          }
        }
      }

      // Extracted / Editable Task Details Card
      item {
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          shape = MaterialTheme.shapes.medium,
          modifier = Modifier
            .widthIn(max = 760.dp)
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text("Task Details", style = MaterialTheme.typography.titleMedium)
              TextButton(onClick = { isEditMode = !isEditMode }) {
                Text(if (isEditMode) "Preview Mode" else "Edit Fields")
              }
            }

            if (isEditMode) {
              OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Task Title *") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("voice_title_input"),
              )
              OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("Description") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth().testTag("voice_desc_input"),
              )
              OutlinedTextField(
                value = additionalInstructions,
                onValueChange = { additionalInstructions = it },
                label = { Text("Additional Instructions") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth(),
              )

              Box(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                  value = department,
                  onValueChange = {},
                  readOnly = true,
                  label = { Text("Department") },
                  trailingIcon = {
                    TextButton(onClick = { deptMenuOpen = true }) { Text("Change") }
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
                value = requiredDesignation,
                onValueChange = { requiredDesignation = it },
                label = { Text("Required Designation") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
              )
              OutlinedTextField(
                value = requiredSkillsText,
                onValueChange = { requiredSkillsText = it },
                label = { Text("Required Skills (comma-separated)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
              )
              OutlinedTextField(
                value = location,
                onValueChange = { location = it },
                label = { Text("Location (if applicable)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
              )
            } else {
              PreviewRow("Task Title", title.ifBlank { "Untitled Task" })
              PreviewRow("Description", description.ifBlank { "—" })
              PreviewRow("Department", department.ifBlank { "Unspecified" })
              if (requiredDesignation.isNotBlank()) {
                PreviewRow("Required Designation", requiredDesignation)
              }
              if (requiredSkillsText.isNotBlank()) {
                PreviewRow("Required Skills", requiredSkillsText)
              }
              if (location.isNotBlank()) {
                PreviewRow("Location", location)
              }
              if (extraction.employeeNameMentioned.isNotBlank()) {
                PreviewRow("Mentioned Employee", extraction.employeeNameMentioned)
              }
              PreviewRow("Evidence Required", if (evidenceRequired) "Yes (photo/doc)" else "No")
            }

            Text("Priority", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              TaskPriority.entries.forEach { p ->
                FilterChip(
                  selected = priority == p,
                  onClick = { priority = p },
                  label = { Text(p.label) },
                )
              }
            }

            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text("Completion Evidence Required", modifier = Modifier.weight(1f))
              Switch(checked = evidenceRequired, onCheckedChange = { evidenceRequired = it })
            }

            // Explicit Deadline Picker (never fabricated by AI when absent)
            Surface(
              color = if (hasExplicitDeadline) StatusInfoContainer else StatusWarningContainer,
              shape = MaterialTheme.shapes.small,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.padding(10.dp),
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = if (hasExplicitDeadline) "Deadline (IST)" else "Deadline Not Specified in Speech",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (hasExplicitDeadline) StatusInfo else StatusWarning,
                  )
                  Text(
                    text = if (hasExplicitDeadline) {
                      DateFormatUtils.formatDateMillis(deadlineMillis)
                    } else {
                      "Please pick an explicit deadline before confirming assignment."
                    },
                    style = MaterialTheme.typography.bodySmall,
                  )
                }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(
                  onClick = {
                    val cal = Calendar.getInstance().apply { timeInMillis = deadlineMillis }
                    DatePickerDialog(
                      context,
                      { _, y, m, d ->
                        TimePickerDialog(
                          context,
                          { _, hh, mm ->
                            deadlineMillis = Calendar.getInstance().apply { set(y, m, d, hh, mm, 0) }.timeInMillis
                            hasExplicitDeadline = true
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
                  },
                  modifier = Modifier.testTag("voice_pick_deadline_button"),
                ) {
                  Icon(Icons.Default.Event, contentDescription = null)
                  Spacer(Modifier.width(4.dp))
                  Text(if (hasExplicitDeadline) "Change" else "Set Deadline")
                }
              }
            }

            if (isEditMode) {
              OutlinedButton(
                onClick = {
                  onRecomputeRouting(buildCurrentExtraction()) { newRouting ->
                    routing = newRouting
                    if (newRouting.recommendedEmployeeIds.isNotEmpty()) {
                      selectedEmployeeIds.clear()
                      selectedEmployeeIds.addAll(newRouting.recommendedEmployeeIds)
                    }
                  }
                },
                enabled = !isBusy,
                modifier = Modifier.fillMaxWidth(),
              ) {
                Icon(Icons.Default.Refresh, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Re-run Intelligent Routing Engine")
              }
            }
          }
        }
      }

      // Routing Engine Recommendations & Assignee Selection Card
      item {
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          shape = MaterialTheme.shapes.medium,
          modifier = Modifier
            .widthIn(max = 760.dp)
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Icon(Icons.Default.PersonSearch, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
              Column(modifier = Modifier.weight(1f)) {
                Text("Employee Assignment (${selectedEmployeeIds.size} selected)", style = MaterialTheme.typography.titleMedium)
                if (!routing.matchedRuleName.isNullOrBlank()) {
                  Text(
                    text = "Matched Rule: ${routing.matchedRuleName}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                  )
                }
              }
            }

            if (teams.isNotEmpty()) {
              Text("Assign Entire Team (optional)", style = MaterialTheme.typography.labelLarge)
              FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                teams.filter { it.active }.forEach { team ->
                  FilterChip(
                    selected = selectedTeam?.id == team.id,
                    onClick = {
                      if (selectedTeam?.id == team.id) {
                        selectedTeam = null
                      } else {
                        selectedTeam = team
                        selectedEmployeeIds.clear()
                        selectedEmployeeIds.addAll(team.memberIds.distinct())
                      }
                    },
                    label = { Text("${team.name} (${team.memberIds.size})") },
                  )
                }
              }
            }

            if (routing.candidates.isNotEmpty()) {
              Text("AI Routing Engine Ranked Candidates", style = MaterialTheme.typography.labelLarge)
              routing.candidates.take(6).forEach { cand ->
                RoutingCandidateRow(
                  candidate = cand,
                  selected = selectedEmployeeIds.contains(cand.userId),
                  onToggle = {
                    selectedTeam = null
                    if (selectedEmployeeIds.contains(cand.userId)) {
                      selectedEmployeeIds.remove(cand.userId)
                    } else {
                      selectedEmployeeIds.add(cand.userId)
                    }
                  },
                )
              }
            }

            val nonCandidateEmployees = remember(activeEmployees, routing.candidates) {
              val candIds = routing.candidates.map { it.userId }.toSet()
              activeEmployees.filter { it.userId.ifBlank { it.id } !in candIds }
            }
            if (nonCandidateEmployees.isNotEmpty()) {
              Text("Other Active Directory Employees", style = MaterialTheme.typography.labelLarge)
              nonCandidateEmployees.forEach { emp ->
                val uid = emp.userId.ifBlank { emp.id }
                val checked = selectedEmployeeIds.contains(uid)
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                      selectedTeam = null
                      if (checked) selectedEmployeeIds.remove(uid) else selectedEmployeeIds.add(uid)
                    }
                    .padding(vertical = 4.dp),
                ) {
                  Checkbox(
                    checked = checked,
                    onCheckedChange = {
                      selectedTeam = null
                      if (checked) selectedEmployeeIds.remove(uid) else selectedEmployeeIds.add(uid)
                    },
                  )
                  Column(modifier = Modifier.weight(1f)) {
                    Text(emp.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                      text = listOfNotNull(
                        emp.department.takeIf { it.isNotBlank() },
                        emp.designation.takeIf { it.isNotBlank() },
                        emp.availabilityEnum.label,
                      ).joinToString(" • "),
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }
              }
            }

            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text("Send WhatsApp Task Assignment Immediately", modifier = Modifier.weight(1f))
              Switch(checked = autoSendWhatsapp, onCheckedChange = { autoSendWhatsapp = it })
            }
          }
        }
      }

      if (validationError != null) {
        item {
          Text(
            text = validationError!!,
            color = StatusDanger,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
          )
        }
      }

      // Required 3 Actions: EDIT TASK | CONFIRM & ASSIGN | CANCEL
      item {
        Column(
          verticalArrangement = Arrangement.spacedBy(10.dp),
          modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
        ) {
          Button(
            onClick = {
              when {
                title.isBlank() -> validationError = "Task title cannot be empty."
                !hasExplicitDeadline -> validationError = "Please set an explicit deadline before assigning."
                selectedEmployeeIds.isEmpty() -> validationError = "Select at least one active employee."
                else -> {
                  validationError = null
                  val parsedSkills = requiredSkillsText.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                  onConfirmAndAssign(
                    draft.draftId,
                    title.trim(),
                    description.trim(),
                    additionalInstructions.trim(),
                    department.trim(),
                    requiredDesignation.trim(),
                    parsedSkills,
                    location.trim(),
                    evidenceRequired,
                    priority,
                    formatMillisAsIso(deadlineMillis),
                    selectedEmployeeIds.toList(),
                    selectedTeam?.id ?: "",
                    selectedTeam?.name ?: "",
                    draft.transcript,
                    autoSendWhatsapp,
                  )
                }
              }
            },
            enabled = !isBusy,
            modifier = Modifier.fillMaxWidth().height(52.dp).testTag("voice_confirm_assign_button"),
          ) {
            Icon(Icons.Default.CheckCircle, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (isBusy) "ASSIGNING..." else "CONFIRM & ASSIGN")
          }

          Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth(),
          ) {
            OutlinedButton(
              onClick = { isEditMode = !isEditMode },
              enabled = !isBusy,
              modifier = Modifier.weight(1f).height(48.dp).testTag("voice_edit_toggle_button"),
            ) {
              Icon(Icons.Default.Edit, contentDescription = null)
              Spacer(Modifier.width(6.dp))
              Text("EDIT TASK")
            }
            OutlinedButton(
              onClick = { onCancelDraft(draft.draftId) },
              enabled = !isBusy,
              modifier = Modifier.weight(1f).height(48.dp).testTag("voice_cancel_button"),
            ) {
              Icon(Icons.Default.Close, contentDescription = null)
              Spacer(Modifier.width(6.dp))
              Text("CANCEL")
            }
          }
        }
      }
    }
  }
}

@Composable
private fun PreviewRow(label: String, value: String) {
  Row(modifier = Modifier.fillMaxWidth()) {
    Text(
      text = "$label: ",
      style = MaterialTheme.typography.labelLarge,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
      text = value,
      style = MaterialTheme.typography.bodyMedium,
      modifier = Modifier.weight(1f),
    )
  }
}

@Composable
private fun RoutingCandidateRow(
  candidate: RoutingCandidate,
  selected: Boolean,
  onToggle: () -> Unit,
) {
  val borderColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
  Surface(
    color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surface,
    shape = MaterialTheme.shapes.small,
    modifier = Modifier
      .fillMaxWidth()
      .border(1.dp, borderColor, MaterialTheme.shapes.small)
      .clickable(onClick = onToggle),
  ) {
    Row(
      verticalAlignment = Alignment.Top,
      modifier = Modifier.padding(10.dp),
    ) {
      Checkbox(checked = selected, onCheckedChange = { onToggle() })
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = candidate.fullName,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
          )
          Surface(color = StatusInfoContainer, shape = MaterialTheme.shapes.extraSmall) {
            Text(
              text = "Score ${candidate.score}",
              color = StatusInfo,
              style = MaterialTheme.typography.labelSmall,
              fontWeight = FontWeight.Bold,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            )
          }
        }
        Text(
          text = listOfNotNull(
            candidate.department.takeIf { it.isNotBlank() },
            candidate.designation.takeIf { it.isNotBlank() },
            candidate.availabilityStatus.label,
            "${candidate.currentOpenTaskCount} open task(s)",
          ).joinToString(" • "),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (candidate.matchReasons.isNotEmpty()) {
          Text(
            text = "Match: ${candidate.matchReasons.joinToString("; ")}",
            style = MaterialTheme.typography.labelSmall,
            color = StatusSuccess,
          )
        }
        if (candidate.warnings.isNotEmpty()) {
          Text(
            text = "Note: ${candidate.warnings.joinToString("; ")}",
            style = MaterialTheme.typography.labelSmall,
            color = StatusWarning,
          )
        }
      }
    }
  }
}

private fun parseIsoToMillisOrNull(iso: String?): Long? {
  if (iso.isNullOrBlank()) return null
  val patterns = listOf(
    "yyyy-MM-dd'T'HH:mm:ssXXX",
    "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
    "yyyy-MM-dd'T'HH:mm:ss'Z'",
    "yyyy-MM-dd HH:mm",
    "yyyy-MM-dd",
  )
  for (pattern in patterns) {
    try {
      val sdf = SimpleDateFormat(pattern, Locale.US)
      if (pattern.endsWith("'Z'")) {
        sdf.timeZone = TimeZone.getTimeZone("UTC")
      }
      val parsed = sdf.parse(iso.trim())
      if (parsed != null) return parsed.time
    } catch (_: Exception) {
    }
  }
  return null
}

private fun formatMillisAsIso(millis: Long): String {
  val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US)
  sdf.timeZone = TimeZone.getTimeZone("Asia/Kolkata")
  return sdf.format(Date(millis))
}
