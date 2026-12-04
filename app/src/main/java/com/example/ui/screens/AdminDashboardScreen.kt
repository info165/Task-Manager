package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.filled.AddTask
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PendingActions
import androidx.compose.material.icons.filled.Rule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.VoiceAudioRecorder
import com.example.model.DateFormatUtils
import com.example.model.SpeechLanguageOption
import com.example.model.TaskAssignment
import com.example.model.TaskItem
import com.example.model.TaskStatus
import com.example.model.Team
import com.example.model.TenantRole
import com.example.model.UserProfile
import com.example.model.UserRole
import com.example.model.WhatsappConfig
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.MetricKpiCard
import com.example.ui.components.MockModeBanner
import com.example.ui.components.RoleBadge
import com.example.ui.components.StatusChip
import com.example.ui.components.TaskSummaryCard
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusDangerContainer
import com.example.ui.theme.StatusInfo
import com.example.ui.theme.StatusPurple
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.viewmodel.AdminDashboardMetrics
import java.io.File
import kotlinx.coroutines.delay

@Composable
fun AdminDashboardScreen(
  profile: UserProfile,
  effectiveRole: UserRole,
  metrics: AdminDashboardMetrics,
  tasks: List<TaskItem>,
  assignments: List<TaskAssignment>,
  users: List<UserProfile>,
  teams: List<Team>,
  onCreateTask: () -> Unit,
  onOpenTaskDetail: (String) -> Unit,
  onOpenEmployees: () -> Unit,
  onOpenTeams: () -> Unit,
  onOpenReports: () -> Unit,
  onOpenWhatsappSettings: () -> Unit,
  onOpenTasksFiltered: (String) -> Unit,
  whatsappConfig: WhatsappConfig = WhatsappConfig(),
  isBusy: Boolean = false,
  voiceProcessingError: String? = null,
  onProcessVoiceInput: (audioFile: File?, transcriptOverride: String, languageCode: String) -> Unit = { _, _, _ -> },
  onClearVoiceError: () -> Unit = {},
  onOpenRoutingRules: () -> Unit = {},
  organizationName: String = "",
  tenantRole: TenantRole? = null,
  modifier: Modifier = Modifier,
) {
  val awaitingApproval = assignments.filter { it.statusEnum == TaskStatus.COMPLETION_SUBMITTED }
  val overdueTasks = tasks.filter { it.isOverdue() }
  var showVoiceDialog by remember { mutableStateOf(false) }

  LazyColumn(
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    modifier = modifier.fillMaxSize(),
  ) {
    item {
      Column(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "Welcome back, ${profile.name}",
              style = MaterialTheme.typography.headlineSmall,
              color = MaterialTheme.colorScheme.onBackground,
            )
            val orgPrefix = organizationName.ifBlank { "Organization" }
            val roleLabel = tenantRole?.label ?: effectiveRole.label
            Text(
              text = "$orgPrefix • $roleLabel • ${profile.department}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          RoleBadge(role = effectiveRole)
        }
      }
    }

    item {
      Box(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
        MockModeBanner(config = whatsappConfig)
      }
    }

    // Prominent AI Voice Task Creation CTA (Admin / Manager)
    item {
      Button(
        onClick = {
          onClearVoiceError()
          showVoiceDialog = true
        },
        colors = ButtonDefaults.buttonColors(
          containerColor = MaterialTheme.colorScheme.primary,
          contentColor = MaterialTheme.colorScheme.onPrimary,
        ),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
          .widthIn(max = 760.dp)
          .fillMaxWidth()
          .height(54.dp)
          .testTag("speak_assign_task_button"),
      ) {
        Icon(Icons.Default.Mic, contentDescription = "Speak and assign task")
        Spacer(Modifier.width(10.dp))
        Text(
          text = "SPEAK & ASSIGN TASK",
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.Bold,
        )
      }
    }

    // Quick Action Bar
    item {
      LazyRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
      ) {
        item {
          Button(
            onClick = onCreateTask,
            modifier = Modifier.height(48.dp).testTag("admin_create_task_button"),
          ) {
            Icon(Icons.Default.AddTask, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Create Task")
          }
        }
        if (effectiveRole == UserRole.ADMIN) {
          item {
            QuickTonalAction("Routing Rules", Icons.Default.Rule, onOpenRoutingRules, "admin_routing_rules_btn")
          }
          item {
            QuickTonalAction("Employees", Icons.Default.Badge, onOpenEmployees, "admin_employees_btn")
          }
          item {
            QuickTonalAction("Teams", Icons.Default.Groups, onOpenTeams, "admin_teams_btn")
          }
          item {
            QuickTonalAction("Reports", Icons.Default.Assessment, onOpenReports, "admin_reports_btn")
          }
          item {
            QuickTonalAction("WhatsApp", Icons.Default.Settings, onOpenWhatsappSettings, "admin_wa_btn")
          }
        } else {
          item {
            QuickTonalAction("My Team", Icons.Default.Groups, onOpenTeams, "mgr_teams_btn")
          }
          item {
            QuickTonalAction("Reports", Icons.Default.Assessment, onOpenReports, "mgr_reports_btn")
          }
        }
      }
    }

    // 7 Admin KPI Cards in clean 2-column rows
    item {
      Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
      ) {
        Text(
          text = "Operations Snapshot",
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onBackground,
        )

        Row(
          horizontalArrangement = Arrangement.spacedBy(12.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          MetricKpiCard(
            title = "Total Employees",
            value = metrics.totalEmployees.toString(),
            icon = Icons.Default.Badge,
            accentColor = StatusInfo,
            onClick = onOpenEmployees,
            modifier = Modifier.weight(1f),
          )
          MetricKpiCard(
            title = "Total Teams",
            value = metrics.totalTeams.toString(),
            icon = Icons.Default.Groups,
            accentColor = StatusPurple,
            onClick = onOpenTeams,
            modifier = Modifier.weight(1f),
          )
        }

        Row(
          horizontalArrangement = Arrangement.spacedBy(12.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          MetricKpiCard(
            title = "Total Tasks",
            value = metrics.totalTasks.toString(),
            icon = Icons.AutoMirrored.Filled.Assignment,
            accentColor = StatusInfo,
            onClick = { onOpenTasksFiltered("ALL") },
            modifier = Modifier.weight(1f),
          )
          MetricKpiCard(
            title = "Tasks Completed",
            value = metrics.tasksCompleted.toString(),
            icon = Icons.Default.CheckCircle,
            accentColor = StatusSuccess,
            onClick = { onOpenTasksFiltered("APPROVED") },
            modifier = Modifier.weight(1f),
          )
        }

        Row(
          horizontalArrangement = Arrangement.spacedBy(12.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          MetricKpiCard(
            title = "Tasks Pending",
            value = metrics.tasksPending.toString(),
            icon = Icons.Default.PendingActions,
            accentColor = StatusWarning,
            onClick = { onOpenTasksFiltered("IN_PROGRESS") },
            modifier = Modifier.weight(1f),
          )
          MetricKpiCard(
            title = "Overdue Tasks",
            value = metrics.overdueTasks.toString(),
            icon = Icons.Default.Error,
            accentColor = StatusDanger,
            onClick = { onOpenTasksFiltered("OVERDUE") },
            modifier = Modifier.weight(1f),
          )
        }

        MetricKpiCard(
          title = "Tasks Awaiting Approval (Employee Completion Submitted)",
          value = metrics.awaitingApproval.toString(),
          icon = Icons.Default.HourglassTop,
          accentColor = StatusPurple,
          onClick = { onOpenTasksFiltered("COMPLETION_SUBMITTED") },
          modifier = Modifier.fillMaxWidth(),
        )
      }
    }

    // Awaiting Approval Queue
    item {
      Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
      ) {
        Text(
          text = "Awaiting Verification (${awaitingApproval.size})",
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onBackground,
        )
        if (awaitingApproval.isEmpty()) {
          EmptyStateCard(
            title = "No pending approvals",
            subtitle = "Submitted completion reports from employees will appear here for review.",
            showIllustration = false,
          )
        }
      }
    }

    items(awaitingApproval.take(5), key = { "await_${it.id}" }) { assignment ->
      Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
          .widthIn(max = 760.dp)
          .fillMaxWidth()
          .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
          .clickable { onOpenTaskDetail(assignment.taskId) },
      ) {
        Column(modifier = Modifier.padding(14.dp)) {
          Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(
              text = "${assignment.taskCode} • ${assignment.employeeName}",
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.primary,
              fontWeight = FontWeight.Bold,
            )
            StatusChip(status = assignment.statusEnum)
          }
          Spacer(Modifier.height(6.dp))
          Text(
            text = assignment.taskTitle,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
          )
          if (assignment.employeeRemarks.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
              text = "Remarks: ${assignment.employeeRemarks}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Spacer(Modifier.height(6.dp))
          Text(
            text = "Submitted ${DateFormatUtils.formatDateTime(assignment.submittedAt ?: assignment.updatedAt)} — Tap to review",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
          )
        }
      }
    }

    // Overdue Tasks Alert
    if (overdueTasks.isNotEmpty()) {
      item {
        Text(
          text = "Overdue Tasks (${overdueTasks.size})",
          style = MaterialTheme.typography.titleMedium,
          color = StatusDanger,
          modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
        )
      }
      items(overdueTasks.take(5), key = { "overdue_${it.id}" }) { task ->
        Box(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
          TaskSummaryCard(task = task, onClick = { onOpenTaskDetail(task.id) })
        }
      }
    }

    if (tasks.isEmpty()) {
      item {
        Box(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
          EmptyStateCard(
            title = "Ready to assign your first task",
            subtitle = "Tap SPEAK & ASSIGN TASK or Create Task to issue trackable FS-2026 tasks.",
          )
        }
      }
    }
  }

  if (showVoiceDialog) {
    VoiceTaskCaptureDialog(
      defaultLanguage = SpeechLanguageOption.fromCode(profile.preferredLanguage),
      isBusy = isBusy,
      externalError = voiceProcessingError,
      onDismiss = { showVoiceDialog = false },
      onSubmit = { file, text, langCode ->
        onProcessVoiceInput(file, text, langCode)
      },
    )
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VoiceTaskCaptureDialog(
  defaultLanguage: SpeechLanguageOption,
  isBusy: Boolean,
  externalError: String?,
  onDismiss: () -> Unit,
  onSubmit: (audioFile: File?, transcriptOverride: String, languageCode: String) -> Unit,
) {
  val context = LocalContext.current
  val recorder = remember(context) { VoiceAudioRecorder(context) }

  var selectedLang by remember { mutableStateOf(defaultLanguage) }
  var isRecording by remember { mutableStateOf(false) }
  var elapsedSeconds by remember { mutableIntStateOf(0) }
  var typedFallback by remember { mutableStateOf("") }
  var localError by remember { mutableStateOf<String?>(null) }

  DisposableEffect(recorder) {
    onDispose {
      recorder.release()
    }
  }

  LaunchedEffect(isRecording) {
    elapsedSeconds = 0
    while (isRecording) {
      delay(1000L)
      elapsedSeconds += 1
    }
  }

  fun beginRecording() {
    val startRes = recorder.start()
    if (startRes.isSuccess) {
      localError = null
      isRecording = true
    } else {
      isRecording = false
      localError = startRes.exceptionOrNull()?.localizedMessage ?: "Unable to start microphone recorder."
    }
  }

  val permissionLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestPermission(),
  ) { granted ->
    if (granted) {
      beginRecording()
    } else {
      localError = "Microphone permission was denied. Grant RECORD_AUDIO or type your task below."
    }
  }

  AlertDialog(
    onDismissRequest = {
      if (!isBusy) {
        recorder.cancel()
        onDismiss()
      }
    },
    title = { Text("Speak & Assign Task (AI)") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
          text = "Select spoken language for Google Cloud Speech-to-Text V2:",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          SpeechLanguageOption.entries.forEach { lang ->
            FilterChip(
              selected = selectedLang == lang,
              onClick = { if (!isRecording && !isBusy) selectedLang = lang },
              label = { Text(lang.displayLabel) },
              modifier = Modifier.testTag("voice_lang_${lang.code}"),
            )
          }
        }

        Surface(
          color = if (isRecording) StatusDangerContainer else MaterialTheme.colorScheme.surfaceVariant,
          shape = MaterialTheme.shapes.medium,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(14.dp),
          ) {
            if (isBusy) {
              CircularProgressIndicator(modifier = Modifier.size(28.dp))
              Text(
                text = "Transcribing speech & extracting structured task via Gemini...",
                style = MaterialTheme.typography.bodySmall,
              )
            } else if (isRecording) {
              Text(
                text = "Recording (${elapsedSeconds}s) • ${selectedLang.displayLabel}",
                style = MaterialTheme.typography.titleSmall,
                color = StatusDanger,
                fontWeight = FontWeight.Bold,
              )
              Button(
                onClick = {
                  isRecording = false
                  val stopRes = recorder.stop()
                  stopRes.onSuccess { (file, _) ->
                    onSubmit(file, "", selectedLang.code)
                  }.onFailure { err ->
                    localError = err.localizedMessage ?: "Failed to finalize recording."
                  }
                },
                colors = ButtonDefaults.buttonColors(containerColor = StatusDanger),
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("voice_stop_analyze_button"),
              ) {
                Icon(Icons.Default.Stop, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Stop & Analyze Task")
              }
            } else {
              Button(
                onClick = {
                  val hasPermission = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO,
                  ) == PackageManager.PERMISSION_GRANTED
                  if (hasPermission) {
                    beginRecording()
                  } else {
                    permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                  }
                },
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("voice_start_record_button"),
              ) {
                Icon(Icons.Default.Mic, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Tap to Start Recording")
              }
            }
          }
        }

        OutlinedTextField(
          value = typedFallback,
          onValueChange = { typedFallback = it },
          label = { Text("Or enter/dictate instruction directly") },
          placeholder = { Text("e.g. Assign electrical safety check in Mumbai plant tomorrow 4 PM, urgent") },
          minLines = 2,
          enabled = !isRecording && !isBusy,
          modifier = Modifier.fillMaxWidth().testTag("voice_text_fallback_input"),
        )

        val errToShow = localError ?: externalError
        if (!errToShow.isNullOrBlank()) {
          Text(
            text = errToShow,
            color = StatusDanger,
            style = MaterialTheme.typography.bodySmall,
          )
        }
      }
    },
    confirmButton = {
      if (typedFallback.isNotBlank() && !isRecording) {
        Button(
          onClick = { onSubmit(null, typedFallback.trim(), selectedLang.code) },
          enabled = !isBusy,
          modifier = Modifier.testTag("voice_analyze_text_button"),
        ) {
          Text("Analyze Text")
        }
      }
    },
    dismissButton = {
      OutlinedButton(
        onClick = {
          recorder.cancel()
          isRecording = false
          onDismiss()
        },
        enabled = !isBusy,
      ) { Text("Close") }
    },
  )
}

@Composable
private fun QuickTonalAction(
  label: String,
  icon: ImageVector,
  onClick: () -> Unit,
  tag: String,
) {
  FilledTonalButton(
    onClick = onClick,
    modifier = Modifier.height(48.dp).testTag(tag),
  ) {
    Icon(icon, contentDescription = label)
    Spacer(Modifier.width(6.dp))
    Text(label)
  }
}
