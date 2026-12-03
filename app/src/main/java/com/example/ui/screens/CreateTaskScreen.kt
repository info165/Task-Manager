package com.example.ui.screens

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Image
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
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import com.example.model.DateFormatUtils
import com.example.model.TaskPriority
import com.example.model.Team
import com.example.model.UserProfile
import com.example.model.WhatsappConfig
import com.example.ui.components.MockModeBanner
import java.util.Calendar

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
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val activeUsers = remember(users) { users.filter { it.active } }

  var title by remember { mutableStateOf("") }
  var description by remember { mutableStateOf("") }
  var additionalInstructions by remember { mutableStateOf("") }
  var selectedDepartment by remember(departments) {
    mutableStateOf(departments.firstOrNull() ?: "Operations")
  }
  var deptDropdownOpen by remember { mutableStateOf(false) }
  var selectedPriority by remember { mutableStateOf(TaskPriority.MEDIUM) }
  var selectedTeam by remember { mutableStateOf<Team?>(null) }
  var teamDropdownOpen by remember { mutableStateOf(false) }
  val selectedUserIds = remember { mutableStateListOf<String>() }
  val attachmentLinks = remember { mutableStateListOf<String>() }
  var customLinkInput by remember { mutableStateOf("") }
  var validationError by remember { mutableStateOf<String?>(null) }

  var deadlineMillis by remember {
    mutableLongStateOf(System.currentTimeMillis() + 24L * 60L * 60L * 1000L)
  }

  val photoPickerLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.PickVisualMedia(),
  ) { uri ->
    if (uri != null) {
      onUploadAttachment(uri) { url -> attachmentLinks.add(url) }
    }
  }

  val docPickerLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri != null) {
      onUploadAttachment(uri) { url -> attachmentLinks.add(url) }
    }
  }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text("Create Task") },
        navigationIcon = {
          IconButton(onClick = onNavigateBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
          }
        },
      )
    },
    modifier = modifier.fillMaxSize(),
  ) { innerPadding ->
    Box(
      contentAlignment = Alignment.TopCenter,
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding),
    ) {
      Column(
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
          .widthIn(max = 700.dp)
          .fillMaxSize()
          .verticalScroll(rememberScrollState())
          .padding(16.dp),
      ) {
        MockModeBanner(config = whatsappConfig)

        Text(
          text = "Task ID will be auto-generated in format FS-${Calendar.getInstance().get(Calendar.YEAR)}-NNNNN. Creation date is recorded automatically by Firestore server time.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        OutlinedTextField(
          value = title,
          onValueChange = { title = it },
          label = { Text("Task Title *") },
          placeholder = { Text("e.g., Audit Q4 Student Enrollment Sheet") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("create_task_title_input"),
        )

        OutlinedTextField(
          value = description,
          onValueChange = { description = it },
          label = { Text("Detailed Description") },
          minLines = 3,
          maxLines = 6,
          modifier = Modifier.fillMaxWidth().testTag("create_task_desc_input"),
        )

        // Department picker
        Box(modifier = Modifier.fillMaxWidth()) {
          OutlinedTextField(
            value = selectedDepartment,
            onValueChange = {},
            readOnly = true,
            label = { Text("Department") },
            modifier = Modifier
              .fillMaxWidth()
              .clickable { deptDropdownOpen = true },
            trailingIcon = {
              OutlinedButton(onClick = { deptDropdownOpen = true }) { Text("Choose") }
            },
          )
          DropdownMenu(
            expanded = deptDropdownOpen,
            onDismissRequest = { deptDropdownOpen = false },
          ) {
            departments.forEach { dept ->
              DropdownMenuItem(
                text = { Text(dept) },
                onClick = {
                  selectedDepartment = dept
                  deptDropdownOpen = false
                },
              )
            }
          }
        }

        // Priority chips
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("Priority", style = MaterialTheme.typography.titleSmall)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

        // Due Date & Time Picker
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          shape = MaterialTheme.shapes.medium,
          modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth().padding(14.dp),
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("Due Date & Time", style = MaterialTheme.typography.labelLarge)
              Text(
                text = DateFormatUtils.formatDateMillis(deadlineMillis),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
              )
            }
            OutlinedButton(
              onClick = {
                val cal = Calendar.getInstance().apply { timeInMillis = deadlineMillis }
                DatePickerDialog(
                  context,
                  { _, y, m, d ->
                    TimePickerDialog(
                      context,
                      { _, hh, mm ->
                        val picked = Calendar.getInstance().apply {
                          set(y, m, d, hh, mm, 0)
                        }
                        deadlineMillis = picked.timeInMillis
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
              modifier = Modifier.height(48.dp).testTag("pick_deadline_button"),
            ) {
              Icon(Icons.Default.CalendarMonth, contentDescription = null)
              Spacer(Modifier.width(6.dp))
              Text("Set Deadline")
            }
          }
        }

        // Team Assignment (Optional shortcut)
        if (teams.isNotEmpty()) {
          Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
              value = selectedTeam?.name ?: "None (Individual Assignment)",
              onValueChange = {},
              readOnly = true,
              label = { Text("Assign to Team (Optional)") },
              trailingIcon = {
                OutlinedButton(onClick = { teamDropdownOpen = true }) { Text("Select") }
              },
              modifier = Modifier.fillMaxWidth(),
            )
            DropdownMenu(
              expanded = teamDropdownOpen,
              onDismissRequest = { teamDropdownOpen = false },
            ) {
              DropdownMenuItem(
                text = { Text("None (Individual)") },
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

        // Single / Multiple Employee Multi-Select
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          shape = MaterialTheme.shapes.medium,
          modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
              text = "Assign Employees (${selectedUserIds.size} selected)",
              style = MaterialTheme.typography.titleSmall,
            )
            Text(
              text = "Each selected employee gets an independent task assignment record.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (activeUsers.isEmpty()) {
              Text(
                text = "No active employees found. Add employees in Employee Management first.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
              )
            } else {
              activeUsers.forEach { emp ->
                val empUid = emp.userId.ifBlank { emp.id }
                val checked = selectedUserIds.contains(empUid)
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                      if (checked) selectedUserIds.remove(empUid) else selectedUserIds.add(empUid)
                    }
                    .padding(vertical = 4.dp),
                ) {
                  Checkbox(
                    checked = checked,
                    onCheckedChange = { isChecked ->
                      if (isChecked) {
                        if (!selectedUserIds.contains(empUid)) selectedUserIds.add(empUid)
                      } else {
                        selectedUserIds.remove(empUid)
                      }
                    },
                  )
                  Column(modifier = Modifier.weight(1f)) {
                    Text(emp.name, style = MaterialTheme.typography.bodyMedium)
                    Text(
                      text = "${emp.department} • ${emp.roleEnum.label} • ${emp.whatsappNumber.ifBlank { "No WhatsApp" }}",
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }
              }
            }
          }
        }

        // Attachments (Photo Picker + Document Picker + Optional URL)
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          shape = MaterialTheme.shapes.medium,
          modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Attachments (${attachmentLinks.size})", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
              OutlinedButton(
                onClick = {
                  photoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                  )
                },
                modifier = Modifier.weight(1f).height(48.dp),
              ) {
                Icon(Icons.Default.Image, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Add Photo")
              }
              OutlinedButton(
                onClick = { docPickerLauncher.launch(arrayOf("*/*")) },
                modifier = Modifier.weight(1f).height(48.dp),
              ) {
                Icon(Icons.Default.AttachFile, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Add Doc")
              }
            }

            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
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
              Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
              ) {
                Text(
                  text = link,
                  style = MaterialTheme.typography.bodySmall,
                  maxLines = 1,
                  modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { attachmentLinks.removeAt(idx) }) {
                  Icon(Icons.Default.Close, contentDescription = "Remove attachment")
                }
              }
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

        if (validationError != null) {
          Text(
            text = validationError!!,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
          )
        }

        Button(
          onClick = {
            val assignees = activeUsers.filter {
              selectedUserIds.contains(it.userId.ifBlank { it.id })
            }
            when {
              title.isBlank() -> validationError = "Please enter a task title."
              assignees.isEmpty() -> validationError = "Please select at least one employee."
              else -> {
                validationError = null
                onCreateTask(
                  title,
                  description,
                  additionalInstructions,
                  selectedDepartment,
                  selectedPriority,
                  deadlineMillis,
                  assignees,
                  selectedTeam,
                  attachmentLinks.toList(),
                )
              }
            }
          },
          enabled = !isBusy,
          modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .testTag("submit_create_task_button"),
        ) {
          Text(if (isBusy) "Creating Task..." else "Create & Assign Task")
        }

        Spacer(Modifier.height(24.dp))
      }
    }
  }
}
