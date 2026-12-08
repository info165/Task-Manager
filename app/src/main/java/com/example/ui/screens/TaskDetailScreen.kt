package com.example.ui.screens

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EditCalendar
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.model.DateFormatUtils
import com.example.model.TaskAcceptanceCalculator
import com.example.model.TaskAssignment
import com.example.model.TaskEvent
import com.example.model.TaskItem
import com.example.model.TaskPriority
import com.example.model.TaskStatus
import com.example.model.UserProfile
import com.example.model.UserRole
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.PriorityBadge
import com.example.ui.components.StatusChip
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusSuccess
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TaskDetailScreen(
  task: TaskItem?,
  assignments: List<TaskAssignment>,
  events: List<TaskEvent>,
  allUsers: List<UserProfile>,
  currentUserId: String,
  effectiveRole: UserRole,
  isBusy: Boolean,
  onNavigateBack: () -> Unit,
  onUpdateAssignment: (TaskAssignment, TaskStatus, String, List<String>, Int) -> Unit,
  onReviewAssignment: (TaskItem, TaskAssignment, List<TaskAssignment>, TaskStatus, String) -> Unit,
  onSendReminder: (TaskItem, TaskAssignment) -> Unit,
  onUpdatePriorityAndDeadline: (TaskItem, List<TaskAssignment>, TaskPriority, Long) -> Unit,
  onReassignEmployee: (TaskItem, UserProfile) -> Unit,
  onAddComment: (TaskItem, String, () -> Unit) -> Unit,
  onUploadEvidence: (Uri, (String) -> Unit) -> Unit,
  isBackendConfigured: Boolean = false,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  var commentText by remember { mutableStateOf("") }
  var showEditDialog by remember { mutableStateOf(false) }
  var showAddAssigneeMenu by remember { mutableStateOf(false) }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text(task?.taskCode ?: "Task Details") },
        navigationIcon = {
          IconButton(onClick = onNavigateBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
          }
        },
        actions = {
          if (task != null && (effectiveRole == UserRole.ADMIN || effectiveRole == UserRole.MANAGER)) {
            IconButton(
              onClick = { showEditDialog = true },
              modifier = Modifier.testTag("task_edit_meta_button"),
            ) {
              Icon(Icons.Default.EditCalendar, contentDescription = "Edit Priority & Deadline")
            }
            Box {
              IconButton(onClick = { showAddAssigneeMenu = true }) {
                Icon(Icons.Default.PersonAdd, contentDescription = "Assign Additional Employee")
              }
              DropdownMenu(
                expanded = showAddAssigneeMenu,
                onDismissRequest = { showAddAssigneeMenu = false },
              ) {
                allUsers
                  .filter { it.active && !task.assignedEmployeeIds.contains(it.userId.ifBlank { it.id }) }
                  .forEach { emp ->
                    DropdownMenuItem(
                      text = { Text("${emp.name} (${emp.department})") },
                      onClick = {
                        showAddAssigneeMenu = false
                        onReassignEmployee(task, emp)
                      },
                    )
                  }
              }
            }
          }
        },
      )
    },
    modifier = modifier.fillMaxSize(),
  ) { innerPadding ->
    if (task == null) {
      Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.fillMaxSize().padding(innerPadding).padding(16.dp),
      ) {
        EmptyStateCard(
          title = "Task not found",
          subtitle = "This task may have been removed or you do not have access.",
        )
      }
      return@Scaffold
    }

    LazyColumn(
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      modifier = Modifier.fillMaxSize().padding(innerPadding),
    ) {
      // Master Task Header Card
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
            Row(
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                text = task.taskCode,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
              )
              Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val acceptanceSummary = remember(task, assignments) {
                  TaskAcceptanceCalculator.summarize(task, assignments)
                }
                PriorityBadge(priority = task.priorityEnum)
                StatusChip(
                  status = acceptanceSummary.effectiveStatus,
                  isOverdue = task.isOverdue() &&
                    !acceptanceSummary.effectiveStatus.isTerminal &&
                    acceptanceSummary.effectiveStatus != TaskStatus.COMPLETION_SUBMITTED,
                )
              }
            }

            Text(
              text = task.title,
              style = MaterialTheme.typography.headlineSmall,
              color = MaterialTheme.colorScheme.onSurface,
            )

            if (task.description.isNotBlank()) {
              Text(
                text = task.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
              )
            }

            if (task.additionalInstructions.isNotBlank()) {
              Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth(),
              ) {
                Column(modifier = Modifier.padding(12.dp)) {
                  Text("Additional Instructions", style = MaterialTheme.typography.labelLarge)
                  Spacer(Modifier.height(4.dp))
                  Text(task.additionalInstructions, style = MaterialTheme.typography.bodySmall)
                }
              }
            }

            HorizontalDivider()

            InfoLine("Department", task.department)
            if (task.unitName.isNotBlank() || task.unitPath.isNotBlank()) {
              InfoLine("Unit / Division", task.unitName.ifBlank { task.unitPath })
            }
            if (task.requiredDesignation.isNotBlank()) {
              InfoLine("Required Designation", task.requiredDesignation)
            }
            if (task.requiredSkills.isNotEmpty()) {
              InfoLine("Required Skills", task.requiredSkills.joinToString(", "))
            }
            if (task.location.isNotBlank()) {
              InfoLine("Location", task.location)
            }
            InfoLine("Created By", "${task.createdByName} on ${DateFormatUtils.formatDateTime(task.createdAt)}")
            if (task.scheduledStartAt != null) {
              InfoLine("Scheduled Start", DateFormatUtils.formatDateTime(task.scheduledStartAt))
            }
            InfoLine("Deadline", DateFormatUtils.formatDateTime(task.deadlineAt))
            if (task.estimatedDurationMinutes > 0) {
              InfoLine("Estimated Duration", "${task.estimatedDurationMinutes} mins")
            }
            if (task.teamName.isNotBlank()) {
              InfoLine("Team", task.teamName)
            }
            InfoLine("Assigned Employees", task.assignedEmployeeNames.joinToString(", ").ifBlank { "None" })

            if (task.createdViaVoice && task.transcript.isNotBlank()) {
              Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)),
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth(),
              ) {
                Column(modifier = Modifier.padding(10.dp)) {
                  Text("AI Voice Task Transcript", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                  Spacer(Modifier.height(4.dp))
                  Text("\"${task.transcript}\"", style = MaterialTheme.typography.bodySmall)
                }
              }
            }

            if (task.attachmentLinks.isNotEmpty()) {
              Text("Attachments (${task.attachmentLinks.size})", style = MaterialTheme.typography.titleSmall)
              task.attachmentLinks.forEach { url ->
                AttachmentPreviewRow(url = url)
              }
            }
          }
        }
      }

      // Independent Multi-Employee Assignment Cards
      item {
        val acceptanceSummary = remember(task, assignments) {
          TaskAcceptanceCalculator.summarize(task, assignments)
        }
        val headerLabel = acceptanceSummary.acceptanceSummaryLabel
          ?.let { "Employee Assignments (${assignments.size}) • $it" }
          ?: "Employee Assignments (${assignments.size})"
        Text(
          text = headerLabel,
          style = MaterialTheme.typography.titleMedium,
          modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
        )
      }

      items(assignments, key = { it.id }) { assignment ->
        Box(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
          AssignmentActionCard(
            task = task,
            assignment = assignment,
            allAssignments = assignments,
            isMine = assignment.employeeId == currentUserId,
            canVerify = effectiveRole == UserRole.ADMIN || effectiveRole == UserRole.MANAGER,
            isBusy = isBusy,
            onUpdateAssignment = onUpdateAssignment,
            onReviewAssignment = onReviewAssignment,
            onSendReminder = onSendReminder,
            onUploadEvidence = onUploadEvidence,
            isBackendConfigured = isBackendConfigured,
          )
        }
      }

      // Comments Box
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
            Text("Add Task Comment", style = MaterialTheme.typography.titleSmall)
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              OutlinedTextField(
                value = commentText,
                onValueChange = { commentText = it },
                placeholder = { Text("Post update or question...") },
                modifier = Modifier.weight(1f).testTag("task_comment_input"),
              )
              IconButton(
                onClick = {
                  if (commentText.isNotBlank()) {
                    onAddComment(task, commentText) { commentText = "" }
                  }
                },
                enabled = !isBusy && commentText.isNotBlank(),
                modifier = Modifier.size(48.dp).testTag("task_comment_send"),
              ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send Comment")
              }
            }
          }
        }
      }

      // Activity Timeline
      item {
        Text(
          text = "Activity Timeline (${events.size})",
          style = MaterialTheme.typography.titleMedium,
          modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
        )
      }

      if (events.isEmpty()) {
        item {
          Box(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
            EmptyStateCard(
              title = "No activity yet",
              subtitle = "Every assignment update, comment, and verification is logged here.",
              showIllustration = false,
            )
          }
        }
      } else {
        items(events, key = { it.id }) { event ->
          Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = MaterialTheme.shapes.small,
            modifier = Modifier
              .widthIn(max = 760.dp)
              .fillMaxWidth()
              .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small),
          ) {
            Column(modifier = Modifier.padding(12.dp)) {
              Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
              ) {
                Text(
                  text = "${event.actorName} (${event.actorRole})",
                  style = MaterialTheme.typography.labelLarge,
                  color = MaterialTheme.colorScheme.primary,
                )
                Text(
                  text = DateFormatUtils.formatDateTime(event.createdAt),
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Spacer(Modifier.height(4.dp))
              Text(
                text = event.message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
              )
            }
          }
        }
      }
    }

    if (showEditDialog) {
      var editedPriority by remember { mutableStateOf(task.priorityEnum) }
      var editedDeadline by remember {
        mutableLongStateOf(task.deadlineAt?.toDate()?.time ?: System.currentTimeMillis())
      }
      AlertDialog(
        onDismissRequest = { showEditDialog = false },
        title = { Text("Update Priority & Deadline") },
        text = {
          Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              TaskPriority.entries.forEach { p ->
                FilterChip(
                  selected = editedPriority == p,
                  onClick = { editedPriority = p },
                  label = { Text(p.label) },
                )
              }
            }
            Text("Deadline: ${DateFormatUtils.formatDateMillis(editedDeadline)}")
            OutlinedButton(
              onClick = {
                val cal = Calendar.getInstance().apply { timeInMillis = editedDeadline }
                DatePickerDialog(
                  context,
                  { _, y, m, d ->
                    TimePickerDialog(
                      context,
                      { _, hh, mm ->
                        editedDeadline = Calendar.getInstance().apply { set(y, m, d, hh, mm, 0) }.timeInMillis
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
            ) { Text("Pick New Date & Time") }
          }
        },
        confirmButton = {
          Button(
            onClick = {
              showEditDialog = false
              onUpdatePriorityAndDeadline(task, assignments, editedPriority, editedDeadline)
            },
          ) { Text("Save") }
        },
        dismissButton = {
          TextButton(onClick = { showEditDialog = false }) { Text("Cancel") }
        },
      )
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AssignmentActionCard(
  task: TaskItem,
  assignment: TaskAssignment,
  allAssignments: List<TaskAssignment>,
  isMine: Boolean,
  canVerify: Boolean,
  isBusy: Boolean,
  onUpdateAssignment: (TaskAssignment, TaskStatus, String, List<String>, Int) -> Unit,
  onReviewAssignment: (TaskItem, TaskAssignment, List<TaskAssignment>, TaskStatus, String) -> Unit,
  onSendReminder: (TaskItem, TaskAssignment) -> Unit,
  onUploadEvidence: (Uri, (String) -> Unit) -> Unit,
  isBackendConfigured: Boolean = false,
) {
  var employeeRemarks by remember(assignment.id, assignment.employeeRemarks) {
    mutableStateOf(assignment.employeeRemarks)
  }
  var reviewRemarks by remember(assignment.id, assignment.reviewRemarks) {
    mutableStateOf(assignment.reviewRemarks)
  }
  val evidenceList = remember(assignment.id, assignment.evidenceLinks) {
    mutableStateListOf<String>().apply { addAll(assignment.evidenceLinks) }
  }
  var evidenceLinkInput by remember { mutableStateOf("") }

  val photoLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.PickVisualMedia(),
  ) { uri ->
    if (uri != null) onUploadEvidence(uri) { url -> evidenceList.add(url) }
  }

  val docLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri != null) onUploadEvidence(uri) { url -> evidenceList.add(url) }
  }

  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    shape = MaterialTheme.shapes.medium,
    modifier = Modifier
      .fillMaxWidth()
      .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = assignment.employeeName,
            style = MaterialTheme.typography.titleMedium,
          )
          Text(
            text = "WhatsApp: ${assignment.employeeWhatsapp.ifBlank { "Not set" }}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        StatusChip(status = assignment.statusEnum, isOverdue = assignment.isOverdue())
      }

      if (assignment.employeeRemarks.isNotBlank()) {
        InfoLine("Employee Remarks", assignment.employeeRemarks)
      }
      if (assignment.completionTranscript.isNotBlank()) {
        InfoLine("WhatsApp Voice Transcript", "\"${assignment.completionTranscript}\"")
      }
      if (assignment.reviewRemarks.isNotBlank()) {
        InfoLine("Reviewer Remarks", assignment.reviewRemarks)
      }

      if (evidenceList.isNotEmpty()) {
        Text("Completion Evidence (${evidenceList.size})", style = MaterialTheme.typography.labelLarge)
        evidenceList.forEach { url ->
          AttachmentPreviewRow(url = url)
        }
      }

      // Employee controls (own assignment & not terminal)
      if (isMine && !assignment.statusEnum.isTerminal) {
        HorizontalDivider()
        Text("Update My Progress", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        OutlinedTextField(
          value = employeeRemarks,
          onValueChange = { employeeRemarks = it },
          label = { Text("Progress / Completion Remarks") },
          minLines = 2,
          modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedButton(
            onClick = {
              photoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            modifier = Modifier.weight(1f).height(48.dp),
          ) {
            Icon(Icons.Default.Image, contentDescription = null)
            Spacer(Modifier.width(4.dp))
            Text("Upload Photo")
          }
          OutlinedButton(
            onClick = { docLauncher.launch(arrayOf("*/*")) },
            modifier = Modifier.weight(1f).height(48.dp),
          ) {
            Icon(Icons.Default.AttachFile, contentDescription = null)
            Spacer(Modifier.width(4.dp))
            Text("Upload Doc")
          }
        }
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedTextField(
            value = evidenceLinkInput,
            onValueChange = { evidenceLinkInput = it },
            label = { Text("Or paste evidence link") },
            singleLine = true,
            modifier = Modifier.weight(1f),
          )
          OutlinedButton(
            onClick = {
              if (evidenceLinkInput.isNotBlank()) {
                evidenceList.add(evidenceLinkInput.trim())
                evidenceLinkInput = ""
              }
            },
            modifier = Modifier.height(48.dp),
          ) { Text("Add") }
        }

        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedButton(
            onClick = {
              onUpdateAssignment(assignment, TaskStatus.ACCEPTED, employeeRemarks, evidenceList.toList(), allAssignments.size)
            },
            enabled = !isBusy,
          ) { Text("Accept") }
          OutlinedButton(
            onClick = {
              onUpdateAssignment(assignment, TaskStatus.IN_PROGRESS, employeeRemarks, evidenceList.toList(), allAssignments.size)
            },
            enabled = !isBusy,
          ) { Text("In Progress") }
          OutlinedButton(
            onClick = {
              onUpdateAssignment(assignment, TaskStatus.BLOCKED, employeeRemarks, evidenceList.toList(), allAssignments.size)
            },
            enabled = !isBusy,
          ) { Text("Blocked") }
          Button(
            onClick = {
              onUpdateAssignment(assignment, TaskStatus.COMPLETION_SUBMITTED, employeeRemarks, evidenceList.toList(), allAssignments.size)
            },
            enabled = !isBusy,
          ) { Text("Submit Completion") }
        }
      }

      // Manager / Admin verification & reminder controls
      if (canVerify) {
        HorizontalDivider()
        OutlinedTextField(
          value = reviewRemarks,
          onValueChange = { reviewRemarks = it },
          label = { Text("Manager / Admin Review Remarks") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          if (!assignment.statusEnum.isTerminal) {
            Button(
              onClick = {
                onReviewAssignment(task, assignment, allAssignments, TaskStatus.APPROVED, reviewRemarks)
              },
              enabled = !isBusy,
              colors = ButtonDefaults.buttonColors(containerColor = StatusSuccess),
            ) {
              Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Approve")
            }
            OutlinedButton(
              onClick = {
                onReviewAssignment(task, assignment, allAssignments, TaskStatus.REJECTED, reviewRemarks)
              },
              enabled = !isBusy,
            ) {
              Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Reject")
            }
            OutlinedButton(
              onClick = { onSendReminder(task, assignment) },
              enabled = !isBusy,
            ) {
              Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text(if (isBackendConfigured) "Remind via WA" else "Remind (Mock WA)")
            }
            TextButton(
              onClick = {
                onReviewAssignment(task, assignment, allAssignments, TaskStatus.CANCELLED, reviewRemarks)
              },
              enabled = !isBusy,
            ) {
              Text("Cancel", color = StatusDanger)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun InfoLine(label: String, value: String) {
  Row(modifier = Modifier.fillMaxWidth()) {
    Text(
      text = "$label: ",
      style = MaterialTheme.typography.labelLarge,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
      text = value,
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurface,
      modifier = Modifier.weight(1f),
    )
  }
}

@Composable
private fun AttachmentPreviewRow(url: String) {
  val looksLikeImage = url.contains(".jpg", true) || url.contains(".jpeg", true) ||
    url.contains(".png", true) || url.contains(".webp", true) || url.contains("alt=media", true)
  Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    modifier = Modifier
      .fillMaxWidth()
      .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
      .padding(8.dp),
  ) {
    if (looksLikeImage && url.startsWith("http")) {
      AsyncImage(
        model = url,
        contentDescription = "Attachment thumbnail",
        contentScale = ContentScale.Crop,
        modifier = Modifier.size(44.dp).clip(RoundedCornerShape(6.dp)),
      )
    } else {
      Icon(Icons.Default.AttachFile, contentDescription = "Attachment", tint = MaterialTheme.colorScheme.primary)
    }
    Text(
      text = url,
      style = MaterialTheme.typography.bodySmall,
      maxLines = 2,
      modifier = Modifier.weight(1f),
    )
  }
}
