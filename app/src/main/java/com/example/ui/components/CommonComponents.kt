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
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Today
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
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.model.DateFormatUtils
import com.example.model.SyncStatus
import com.example.model.TaskItem
import com.example.model.TaskPriority
import com.example.model.TaskStatus
import com.example.model.TenantRole
import com.example.model.UserRole
import com.example.model.WhatsappConfig
import com.example.ui.theme.StatusAccepted
import com.example.ui.theme.StatusAcceptedContainer
import com.example.ui.theme.StatusAssigned
import com.example.ui.theme.StatusAssignedContainer
import com.example.ui.theme.StatusBlocked
import com.example.ui.theme.StatusBlockedContainer
import com.example.ui.theme.StatusCompleted
import com.example.ui.theme.StatusCompletedContainer
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusDangerContainer
import com.example.ui.theme.StatusDueToday
import com.example.ui.theme.StatusDueTodayContainer
import com.example.ui.theme.StatusInProgress
import com.example.ui.theme.StatusInProgressContainer
import com.example.ui.theme.StatusInfo
import com.example.ui.theme.StatusInfoContainer
import com.example.ui.theme.StatusOverdue
import com.example.ui.theme.StatusOverdueBorder
import com.example.ui.theme.StatusOverdueContainer
import com.example.ui.theme.StatusOverdueText
import com.example.ui.theme.StatusPurple
import com.example.ui.theme.StatusPurpleContainer
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusSuccessContainer
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.StatusWarningContainer

private data class StatusVisualSpec(
  val containerColor: Color,
  val contentColor: Color,
  val label: String,
  val icon: ImageVector,
)

@Composable
fun StatusChip(
  status: TaskStatus,
  isOverdue: Boolean = false,
  isDueToday: Boolean = false,
  modifier: Modifier = Modifier,
) {
  val spec = when {
    isOverdue && !status.isTerminal && status != TaskStatus.COMPLETION_SUBMITTED ->
      StatusVisualSpec(StatusOverdueContainer, StatusOverdueText, "Overdue", Icons.Default.ErrorOutline)
    status == TaskStatus.BLOCKED ->
      StatusVisualSpec(StatusBlockedContainer, StatusBlocked, "Blocked", Icons.Default.Block)
    status == TaskStatus.REJECTED || status == TaskStatus.DECLINED ->
      StatusVisualSpec(StatusBlockedContainer, StatusBlocked, status.label, Icons.Default.Cancel)
    isDueToday && !status.isTerminal && status != TaskStatus.COMPLETION_SUBMITTED ->
      StatusVisualSpec(StatusDueTodayContainer, StatusDueToday, "Due Today", Icons.Default.Today)
    status == TaskStatus.APPROVED || status == TaskStatus.COMPLETED ->
      StatusVisualSpec(StatusCompletedContainer, StatusCompleted, "Completed", Icons.Default.CheckCircle)
    status == TaskStatus.COMPLETION_SUBMITTED ->
      StatusVisualSpec(StatusAcceptedContainer, StatusAccepted, status.label, Icons.Default.HourglassTop)
    status == TaskStatus.IN_PROGRESS ->
      StatusVisualSpec(StatusInProgressContainer, StatusInProgress, "In Progress", Icons.Default.PlayCircleOutline)
    status == TaskStatus.ACCEPTED ->
      StatusVisualSpec(StatusAcceptedContainer, StatusAccepted, "Accepted", Icons.Default.ThumbUp)
    status == TaskStatus.CANCELLED ->
      StatusVisualSpec(
        MaterialTheme.colorScheme.surfaceVariant,
        MaterialTheme.colorScheme.onSurfaceVariant,
        "Cancelled",
        Icons.Default.Cancel,
      )
    else ->
      StatusVisualSpec(StatusAssignedContainer, StatusAssigned, "Assigned", Icons.AutoMirrored.Filled.Assignment)
  }

  Surface(
    color = spec.containerColor,
    shape = RoundedCornerShape(8.dp),
    modifier = modifier.border(0.8.dp, spec.contentColor.copy(alpha = 0.25f), RoundedCornerShape(8.dp)),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
      Icon(
        imageVector = spec.icon,
        contentDescription = spec.label,
        tint = spec.contentColor,
        modifier = Modifier.size(13.dp),
      )
      Spacer(Modifier.width(4.dp))
      Text(
        text = spec.label,
        color = spec.contentColor,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
      )
    }
  }
}

@Composable
fun PriorityBadge(priority: TaskPriority, modifier: Modifier = Modifier) {
  val (bg, fg) = when (priority) {
    TaskPriority.CRITICAL -> StatusOverdueContainer to StatusOverdue
    TaskPriority.HIGH -> StatusBlockedContainer to StatusBlocked
    TaskPriority.MEDIUM -> StatusAssignedContainer to StatusAssigned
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
fun RoleBadge(
  role: UserRole,
  tenantRole: TenantRole? = null,
  modifier: Modifier = Modifier,
) {
  val (bg, fg) = when (role) {
    UserRole.ADMIN -> StatusAssignedContainer to StatusAssigned
    UserRole.MANAGER -> StatusAcceptedContainer to StatusAccepted
    UserRole.EMPLOYEE -> StatusInProgressContainer to StatusInProgress
  }
  val text = tenantRole?.label ?: role.label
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
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
    )
  }
}

@Composable
fun EnterpriseOrgLogoBadge(
  organizationName: String,
  logoUrl: String = "",
  size: Dp = 40.dp,
  modifier: Modifier = Modifier,
) {
  val initials = organizationName
    .split(Regex("\\s+"))
    .filter { it.isNotBlank() }
    .take(2)
    .joinToString("") { it.first().uppercaseChar().toString() }
    .ifBlank { "TM" }

  if (logoUrl.startsWith("http")) {
    AsyncImage(
      model = logoUrl,
      contentDescription = "$organizationName logo",
      contentScale = ContentScale.Crop,
      modifier = modifier
        .size(size)
        .clip(RoundedCornerShape(10.dp))
        .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(10.dp)),
    )
  } else {
    Box(
      contentAlignment = Alignment.Center,
      modifier = modifier
        .size(size)
        .clip(RoundedCornerShape(10.dp))
        .background(Color.White.copy(alpha = 0.16f))
        .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(10.dp)),
    ) {
      Text(
        text = initials,
        color = Color.White,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
      )
    }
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
  containerTint: Color = MaterialTheme.colorScheme.surface,
  modifier: Modifier = Modifier,
) {
  Card(
    colors = CardDefaults.cardColors(containerColor = containerTint),
    shape = MaterialTheme.shapes.medium,
    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    modifier = modifier
      .border(
        width = 1.dp,
        color = if (containerTint != MaterialTheme.colorScheme.surface) accentColor.copy(alpha = 0.35f)
        else MaterialTheme.colorScheme.outlineVariant,
        shape = MaterialTheme.shapes.medium,
      )
      .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
  ) {
    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Box(
          contentAlignment = Alignment.Center,
          modifier = Modifier
            .size(26.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(accentColor.copy(alpha = 0.14f)),
        ) {
          Icon(
            imageVector = icon,
            contentDescription = title,
            tint = accentColor,
            modifier = Modifier.size(15.dp),
          )
        }
        Text(
          text = value,
          style = MaterialTheme.typography.titleLarge,
          color = if (containerTint != MaterialTheme.colorScheme.surface) accentColor
          else MaterialTheme.colorScheme.onSurface,
          fontWeight = FontWeight.Bold,
        )
      }
      Spacer(modifier = Modifier.height(3.dp))
      Text(
        text = title,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
fun TaskSummaryCard(
  task: TaskItem,
  onClick: () -> Unit,
  effectiveStatus: TaskStatus = task.statusEnum,
  acceptanceSummary: String? = null,
  modifier: Modifier = Modifier,
) {
  val overdue = task.isOverdue() &&
    !effectiveStatus.isTerminal &&
    effectiveStatus != TaskStatus.COMPLETION_SUBMITTED
  val dueToday = !overdue &&
    !effectiveStatus.isTerminal &&
    effectiveStatus != TaskStatus.COMPLETION_SUBMITTED &&
    DateFormatUtils.isToday(task.deadlineAt)
  val ownerDisplay = task.assignedEmployeeNames.firstOrNull()?.takeIf { it.isNotBlank() }
    ?.let { first ->
      if (task.assignedEmployeeNames.size > 1) "$first +${task.assignedEmployeeNames.size - 1}"
      else first
    }
    ?: task.teamName.ifBlank { "Unassigned" }
  val deptUnitLabel = buildString {
    append(task.department.ifBlank { "Operations" })
    if (task.unitName.isNotBlank()) {
      append(" • ")
      append(task.unitName)
    }
  }

  Card(
    colors = CardDefaults.cardColors(
      containerColor = if (overdue) StatusOverdueContainer else MaterialTheme.colorScheme.surface,
    ),
    shape = MaterialTheme.shapes.medium,
    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    modifier = modifier
      .fillMaxWidth()
      .border(
        width = 1.dp,
        color = if (overdue) StatusOverdueBorder else MaterialTheme.colorScheme.outlineVariant,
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
          color = if (overdue) StatusOverdueText else MaterialTheme.colorScheme.primary,
          fontWeight = FontWeight.Bold,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
          PriorityBadge(priority = task.priorityEnum)
          StatusChip(status = effectiveStatus, isOverdue = overdue, isDueToday = dueToday)
        }
      }

      Spacer(modifier = Modifier.height(8.dp))

      Text(
        text = task.title,
        style = MaterialTheme.typography.titleMedium,
        color = if (overdue) StatusOverdueText else MaterialTheme.colorScheme.onSurface,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )

      if (!acceptanceSummary.isNullOrBlank()) {
        Spacer(modifier = Modifier.height(6.dp))
        Surface(
          color = StatusAcceptedContainer,
          shape = RoundedCornerShape(6.dp),
          modifier = Modifier
            .border(0.8.dp, StatusAccepted.copy(alpha = 0.28f), RoundedCornerShape(6.dp))
            .testTag("task_acceptance_summary_${task.taskCode}"),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
          ) {
            Icon(
              imageVector = Icons.Default.ThumbUp,
              contentDescription = acceptanceSummary,
              tint = StatusAccepted,
              modifier = Modifier.size(12.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
              text = acceptanceSummary,
              style = MaterialTheme.typography.labelSmall,
              color = StatusAccepted,
              fontWeight = FontWeight.SemiBold,
            )
          }
        }
      }

      Spacer(modifier = Modifier.height(6.dp))

      Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Icon(
          imageVector = Icons.Default.Person,
          contentDescription = "Task Owner",
          tint = if (overdue) StatusOverdueText else MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(14.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(
          text = "$ownerDisplay • $deptUnitLabel",
          style = MaterialTheme.typography.bodySmall,
          color = if (overdue) StatusOverdueText else MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
        )
      }

      Spacer(modifier = Modifier.height(8.dp))

      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth(),
      ) {
        if (task.estimatedDurationMinutes > 0) {
          Text(
            text = "Est: ${task.estimatedDurationMinutes}m",
            style = MaterialTheme.typography.labelSmall,
            color = if (overdue) StatusOverdueText else MaterialTheme.colorScheme.onSurfaceVariant,
          )
        } else {
          Spacer(Modifier.width(1.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(
            imageVector = Icons.Default.AccessTime,
            contentDescription = "Deadline",
            tint = when {
              overdue -> StatusOverdueText
              dueToday -> StatusDueToday
              else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.size(14.dp),
          )
          Spacer(modifier = Modifier.width(4.dp))
          Text(
            text = DateFormatUtils.formatDateTime(task.deadlineAt),
            style = MaterialTheme.typography.labelMedium,
            color = when {
              overdue -> StatusOverdueText
              dueToday -> StatusDueToday
              else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
            fontWeight = if (overdue || dueToday) FontWeight.SemiBold else FontWeight.Normal,
          )
        }
      }
    }
  }
}

@Composable
fun AttentionIndicatorCard(
  label: String,
  count: Int,
  containerColor: Color,
  contentColor: Color,
  borderColor: Color,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    color = containerColor,
    shape = RoundedCornerShape(14.dp),
    modifier = modifier
      .border(1.dp, borderColor, RoundedCornerShape(14.dp))
      .clickable(onClick = onClick),
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      Text(
        text = count.toString(),
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        color = contentColor,
      )
      Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = contentColor,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
fun SimpleHomeTaskCard(
  title: String,
  assigneeLabel: String,
  deadlineText: String,
  status: TaskStatus,
  isOverdue: Boolean,
  isDueToday: Boolean,
  onClick: () -> Unit,
  acceptanceSummary: String? = null,
  acceptanceTag: String? = null,
  modifier: Modifier = Modifier,
) {
  val cardBg = if (isOverdue) StatusOverdueContainer else MaterialTheme.colorScheme.surface
  val borderColor = if (isOverdue) StatusOverdueBorder else MaterialTheme.colorScheme.outlineVariant
  val titleColor = if (isOverdue) StatusOverdueText else MaterialTheme.colorScheme.onSurface
  val metaColor = if (isOverdue) StatusOverdueText else MaterialTheme.colorScheme.onSurfaceVariant

  Card(
    colors = CardDefaults.cardColors(containerColor = cardBg),
    shape = RoundedCornerShape(14.dp),
    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    modifier = modifier
      .fillMaxWidth()
      .border(1.dp, borderColor, RoundedCornerShape(14.dp))
      .clickable(onClick = onClick),
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text(
          text = title,
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.SemiBold,
          color = titleColor,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f).padding(end = 10.dp),
        )
        StatusChip(status = status, isOverdue = isOverdue, isDueToday = isDueToday)
      }
      if (!acceptanceSummary.isNullOrBlank()) {
        Surface(
          color = StatusAcceptedContainer,
          shape = RoundedCornerShape(6.dp),
          modifier = Modifier
            .border(0.8.dp, StatusAccepted.copy(alpha = 0.28f), RoundedCornerShape(6.dp))
            .then(if (!acceptanceTag.isNullOrBlank()) Modifier.testTag(acceptanceTag) else Modifier),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
          ) {
            Icon(
              imageVector = Icons.Default.ThumbUp,
              contentDescription = acceptanceSummary,
              tint = StatusAccepted,
              modifier = Modifier.size(12.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
              text = acceptanceSummary,
              style = MaterialTheme.typography.labelSmall,
              color = StatusAccepted,
              fontWeight = FontWeight.SemiBold,
            )
          }
        }
      }
      Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier.weight(1f).padding(end = 8.dp),
        ) {
          Icon(
            imageVector = Icons.Default.Person,
            contentDescription = null,
            tint = metaColor,
            modifier = Modifier.size(14.dp),
          )
          Spacer(Modifier.width(4.dp))
          Text(
            text = assigneeLabel,
            style = MaterialTheme.typography.bodySmall,
            color = metaColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(
            imageVector = Icons.Default.AccessTime,
            contentDescription = null,
            tint = metaColor,
            modifier = Modifier.size(14.dp),
          )
          Spacer(Modifier.width(4.dp))
          Text(
            text = deadlineText,
            style = MaterialTheme.typography.labelMedium,
            color = metaColor,
            fontWeight = if (isOverdue || isDueToday) FontWeight.SemiBold else FontWeight.Normal,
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
