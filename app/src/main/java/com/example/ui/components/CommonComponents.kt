package com.example.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.DateFormatUtils
import com.example.model.TaskItem
import com.example.model.TaskPriority
import com.example.model.TaskStatus
import com.example.model.UserRole
import com.example.model.WhatsappConfig
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material3.TextButton
import com.example.model.SyncStatus
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusDangerContainer
import com.example.ui.theme.StatusInfo
import com.example.ui.theme.StatusInfoContainer
import com.example.ui.theme.StatusPurple
import com.example.ui.theme.StatusPurpleContainer
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusSuccessContainer
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.StatusWarningContainer

@Composable
fun StatusChip(
  status: TaskStatus,
  isOverdue: Boolean = false,
  modifier: Modifier = Modifier,
) {
  val (bg, fg, text) = when {
    isOverdue && !status.isTerminal && status != TaskStatus.COMPLETION_SUBMITTED ->
      Triple(StatusDangerContainer, StatusDanger, "Overdue")
    status == TaskStatus.APPROVED || status == TaskStatus.COMPLETED ->
      Triple(StatusSuccessContainer, StatusSuccess, status.label)
    status == TaskStatus.COMPLETION_SUBMITTED -> Triple(StatusPurpleContainer, StatusPurple, status.label)
    status == TaskStatus.IN_PROGRESS -> Triple(StatusInfoContainer, StatusInfo, status.label)
    status == TaskStatus.ACCEPTED -> Triple(Color(0xFFE0F2FE), Color(0xFF026AA2), status.label)
    status == TaskStatus.BLOCKED || status == TaskStatus.REJECTED || status == TaskStatus.DECLINED ->
      Triple(StatusDangerContainer, StatusDanger, status.label)
    status == TaskStatus.CANCELLED ->
      Triple(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant, status.label)
    else -> Triple(StatusWarningContainer, StatusWarning, status.label)
  }

  Surface(
    color = bg,
    shape = RoundedCornerShape(8.dp),
    modifier = modifier,
  ) {
    Text(
      text = text,
      color = fg,
      style = MaterialTheme.typography.labelMedium,
      fontWeight = FontWeight.SemiBold,
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
    )
  }
}

@Composable
fun PriorityBadge(priority: TaskPriority, modifier: Modifier = Modifier) {
  val (bg, fg) = when (priority) {
    TaskPriority.CRITICAL -> StatusDangerContainer to StatusDanger
    TaskPriority.HIGH -> StatusWarningContainer to StatusWarning
    TaskPriority.MEDIUM -> StatusInfoContainer to StatusInfo
    TaskPriority.LOW -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
  }
  Surface(
    color = bg,
    shape = RoundedCornerShape(6.dp),
    modifier = modifier,
  ) {
    Text(
      text = priority.label.uppercase(),
      color = fg,
      style = MaterialTheme.typography.labelSmall,
      fontWeight = FontWeight.Bold,
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
    )
  }
}

@Composable
fun RoleBadge(role: UserRole, modifier: Modifier = Modifier) {
  val (bg, fg) = when (role) {
    UserRole.ADMIN -> StatusInfoContainer to StatusInfo
    UserRole.MANAGER -> StatusPurpleContainer to StatusPurple
    UserRole.EMPLOYEE -> StatusSuccessContainer to StatusSuccess
  }
  Surface(
    color = bg,
    shape = RoundedCornerShape(8.dp),
    modifier = modifier,
  ) {
    Text(
      text = role.label,
      color = fg,
      style = MaterialTheme.typography.labelMedium,
      fontWeight = FontWeight.SemiBold,
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
    )
  }
}

@Composable
fun MockModeBanner(
  config: WhatsappConfig = WhatsappConfig(),
  modifier: Modifier = Modifier,
) {
  val isLiveConnected = config.mode == "LIVE" && config.connectionStatus == "CONNECTED"
  val containerColor = if (isLiveConnected) StatusSuccessContainer else StatusWarningContainer
  val accentColor = if (isLiveConnected) StatusSuccess else StatusWarning
  val headline = when {
    isLiveConnected -> "WHATSAPP CLOUD API CONNECTED"
    config.backendServiceUrl.isNotBlank() -> "WHATSAPP BACKEND CONFIGURED • VERIFY HEALTH"
    else -> "WHATSAPP MOCK MODE ACTIVE"
  }
  val subtext = when {
    isLiveConnected -> "Live Meta WhatsApp Business Cloud API delivery & webhook sync active."
    config.backendServiceUrl.isNotBlank() ->
      "Cloud Run URL set. Tap Refresh Health in WhatsApp Settings to check Secret Manager credentials & live status."
    else ->
      "Messages are logged in Firestore. Deploy /backend to Cloud Run & enter its URL in Settings."
  }

  Surface(
    color = containerColor,
    shape = RoundedCornerShape(12.dp),
    modifier = modifier
      .fillMaxWidth()
      .border(1.dp, accentColor.copy(alpha = 0.35f), RoundedCornerShape(12.dp)),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
      Icon(
        imageVector = if (isLiveConnected) Icons.Default.CheckCircle else Icons.Default.WarningAmber,
        contentDescription = headline,
        tint = accentColor,
        modifier = Modifier.size(20.dp),
      )
      Spacer(modifier = Modifier.width(10.dp))
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = headline,
          style = MaterialTheme.typography.labelLarge,
          color = accentColor,
          fontWeight = FontWeight.Bold,
        )
        Text(
          text = subtext,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurface,
        )
      }
    }
  }
}

@Composable
fun MetricKpiCard(
  title: String,
  value: String,
  icon: ImageVector,
  accentColor: Color,
  onClick: (() -> Unit)? = null,
  modifier: Modifier = Modifier,
) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    shape = MaterialTheme.shapes.medium,
    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    modifier = modifier
      .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
      .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
  ) {
    Column(modifier = Modifier.padding(14.dp)) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Box(
          contentAlignment = Alignment.Center,
          modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(accentColor.copy(alpha = 0.12f)),
        ) {
          Icon(
            imageVector = icon,
            contentDescription = title,
            tint = accentColor,
            modifier = Modifier.size(20.dp),
          )
        }
        Text(
          text = value,
          style = MaterialTheme.typography.headlineMedium,
          color = MaterialTheme.colorScheme.onSurface,
          fontWeight = FontWeight.Bold,
        )
      }
      Spacer(modifier = Modifier.height(10.dp))
      Text(
        text = title,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
fun TaskSummaryCard(
  task: TaskItem,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val overdue = task.isOverdue()
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    shape = MaterialTheme.shapes.medium,
    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    modifier = modifier
      .fillMaxWidth()
      .border(
        width = 1.dp,
        color = if (overdue) StatusDanger.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outlineVariant,
        shape = MaterialTheme.shapes.medium,
      )
      .clickable(onClick = onClick)
      .testTag("task_card_${task.taskCode}"),
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text(
          text = task.taskCode,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.primary,
          fontWeight = FontWeight.Bold,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          PriorityBadge(priority = task.priorityEnum)
          StatusChip(status = task.statusEnum, isOverdue = overdue)
        }
      }

      Spacer(modifier = Modifier.height(8.dp))

      Text(
        text = task.title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )

      if (task.description.isNotBlank()) {
        Spacer(modifier = Modifier.height(4.dp))
        Text(
          text = task.description,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
      }

      Spacer(modifier = Modifier.height(12.dp))

      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text(
          text = "${task.department} • ${task.assignedEmployeeNames.size} assignee(s)",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(
            imageVector = Icons.Default.AccessTime,
            contentDescription = "Deadline",
            tint = if (overdue) StatusDanger else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(14.dp),
          )
          Spacer(modifier = Modifier.width(4.dp))
          Text(
            text = DateFormatUtils.formatDateOnly(task.deadlineAt),
            style = MaterialTheme.typography.labelMedium,
            color = if (overdue) StatusDanger else MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}

@Composable
fun SearchFieldBar(
  query: String,
  onQueryChange: (String) -> Unit,
  placeholder: String,
  testTag: String,
  modifier: Modifier = Modifier,
) {
  OutlinedTextField(
    value = query,
    onValueChange = onQueryChange,
    placeholder = { Text(placeholder, style = MaterialTheme.typography.bodyMedium) },
    leadingIcon = {
      Icon(
        imageVector = Icons.Default.Search,
        contentDescription = "Search",
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    },
    trailingIcon = {
      if (query.isNotEmpty()) {
        IconButton(onClick = { onQueryChange("") }) {
          Icon(
            imageVector = Icons.Default.Close,
            contentDescription = "Clear search",
          )
        }
      }
    },
    singleLine = true,
    shape = MaterialTheme.shapes.medium,
    colors = OutlinedTextFieldDefaults.colors(
      focusedContainerColor = MaterialTheme.colorScheme.surface,
      unfocusedContainerColor = MaterialTheme.colorScheme.surface,
      focusedBorderColor = MaterialTheme.colorScheme.primary,
      unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
    ),
    modifier = modifier
      .fillMaxWidth()
      .testTag(testTag),
  )
}

@Composable
fun EmptyStateCard(
  title: String,
  subtitle: String,
  showIllustration: Boolean = true,
  modifier: Modifier = Modifier,
) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    shape = MaterialTheme.shapes.large,
    modifier = modifier
      .fillMaxWidth()
      .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large),
  ) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      modifier = Modifier
        .fillMaxWidth()
        .padding(24.dp),
    ) {
      if (showIllustration) {
        Image(
          painter = painterResource(id = R.drawable.img_tasks_empty_1796231360624),
          contentDescription = title,
          contentScale = ContentScale.Crop,
          modifier = Modifier
            .size(160.dp, 120.dp)
            .clip(MaterialTheme.shapes.medium),
        )
        Spacer(modifier = Modifier.height(16.dp))
      } else {
        Box(
          contentAlignment = Alignment.Center,
          modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer),
        ) {
          Icon(
            imageVector = Icons.Default.Info,
            contentDescription = title,
            tint = MaterialTheme.colorScheme.primary,
          )
        }
        Spacer(modifier = Modifier.height(12.dp))
      }
      Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Spacer(modifier = Modifier.height(6.dp))
      Text(
        text = subtitle,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@Composable
fun ErrorBannerCard(message: String, modifier: Modifier = Modifier) {
  Surface(
    color = StatusDangerContainer,
    shape = MaterialTheme.shapes.medium,
    modifier = modifier
      .fillMaxWidth()
      .border(1.dp, StatusDanger.copy(alpha = 0.35f), MaterialTheme.shapes.medium),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      modifier = Modifier.padding(14.dp),
    ) {
      Icon(
        imageVector = Icons.Default.ErrorOutline,
        contentDescription = "Error",
        tint = StatusDanger,
      )
      Spacer(modifier = Modifier.width(10.dp))
      Text(
        text = message,
        style = MaterialTheme.typography.bodyMedium,
        color = StatusDanger,
      )
    }
  }
}

@Composable
fun SyncStatusPill(
  syncStatus: SyncStatus,
  modifier: Modifier = Modifier,
) {
  val (bg, fg, icon) = when (syncStatus) {
    SyncStatus.SAVING -> Triple(StatusInfoContainer, StatusInfo, Icons.Default.CloudUpload)
    SyncStatus.SAVED -> Triple(StatusSuccessContainer, StatusSuccess, Icons.Default.CloudDone)
    SyncStatus.PENDING_SYNCHRONISATION -> Triple(StatusWarningContainer, StatusWarning, Icons.Default.CloudSync)
    SyncStatus.FAILED -> Triple(StatusDangerContainer, StatusDanger, Icons.Default.CloudOff)
    SyncStatus.IDLE -> Triple(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant, Icons.Default.CloudDone)
  }

  Surface(
    color = bg,
    shape = RoundedCornerShape(20.dp),
    modifier = modifier.testTag("sync_status_pill"),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = syncStatus.label,
        tint = fg,
        modifier = Modifier.size(14.dp),
      )
      Spacer(modifier = Modifier.width(4.dp))
      Text(
        text = syncStatus.label,
        color = fg,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
      )
    }
  }
}

@Composable
fun PersistenceErrorBanner(
  message: String,
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    color = StatusDangerContainer,
    shape = MaterialTheme.shapes.medium,
    modifier = modifier
      .fillMaxWidth()
      .border(1.dp, StatusDanger.copy(alpha = 0.45f), MaterialTheme.shapes.medium)
      .testTag("persistence_error_banner"),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 6.dp),
    ) {
      Icon(
        imageVector = Icons.Default.CloudOff,
        contentDescription = "Persistence Error",
        tint = StatusDanger,
        modifier = Modifier.size(20.dp),
      )
      Spacer(modifier = Modifier.width(8.dp))
      Text(
        text = message,
        style = MaterialTheme.typography.bodySmall,
        color = StatusDanger,
        modifier = Modifier.weight(1f),
      )
      TextButton(onClick = onDismiss) {
        Text("Dismiss", color = StatusDanger)
      }
    }
  }
}

