package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.DateFormatUtils
import com.example.model.IntegrationHealthReport
import com.example.model.IntegrationSettingsDoc
import com.example.model.PhoneFormatUtils
import com.example.model.UserProfile
import com.example.model.UserRole
import com.example.model.WhatsappConfig
import com.example.model.WhatsappMessageLog
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.MockModeBanner
import com.example.ui.components.RoleBadge
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusDangerContainer
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.StatusWarningContainer
import com.google.firebase.messaging.FirebaseMessaging

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WhatsappSettingsScreen(
  profile: UserProfile,
  previewRoleOverride: UserRole?,
  config: WhatsappConfig,
  messages: List<WhatsappMessageLog>,
  isBusy: Boolean,
  onSetPreviewRole: (UserRole?) -> Unit,
  onSaveOwnProfile: (String, String, String, Boolean, String?) -> Unit,
  onSaveWhatsappConfig: (String, String, String, Boolean) -> Unit,
  onCheckBackendHealth: (String?) -> Unit,
  onSendTestMessage: (String?, String) -> Unit,
  onSignOut: () -> Unit,
  integrationSettings: IntegrationSettingsDoc = IntegrationSettingsDoc(),
  integrationHealth: IntegrationHealthReport? = null,
  modifier: Modifier = Modifier,
) {
  var myName by remember(profile.name) { mutableStateOf(profile.name) }
  var myMobile by remember(profile.mobileNumber) { mutableStateOf(profile.mobileNumber) }
  var myWhatsapp by remember(profile.whatsappNumber) { mutableStateOf(profile.whatsappNumber) }
  var notifEnabled by remember(profile.notificationsEnabled) { mutableStateOf(profile.notificationsEnabled) }

  var bizPhone by remember(config.businessPhoneNumber) { mutableStateOf(config.businessPhoneNumber) }
  var backendUrl by remember(config.backendServiceUrl) { mutableStateOf(config.backendServiceUrl) }
  var webhookUrl by remember(config.webhookEndpoint) { mutableStateOf(config.webhookEndpoint) }
  var autoSend by remember(config.autoSendOnTaskAssign) { mutableStateOf(config.autoSendOnTaskAssign) }
  var testRecipientPhone by remember(profile.whatsappNumber) { mutableStateOf(profile.whatsappNumber) }
  var profileError by remember { mutableStateOf<String?>(null) }

  val notificationPermLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestPermission(),
  ) { granted ->
    if (granted) {
      FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
        onSaveOwnProfile(myName, myMobile, myWhatsapp, true, token)
      }
    }
  }

  val totalLogs = messages.size
  val mockQueued = messages.count { it.deliveryStatus == "MOCK_QUEUED" }
  val deliveredOrSent = messages.count { it.deliveryStatus in setOf("SENT", "DELIVERED", "READ") }
  val failedLogs = messages.filter { it.deliveryStatus.startsWith("FAILED") }

  val firebaseStatus = integrationHealth?.firebaseStatus ?: integrationSettings.firebaseStatus
  val waConnStatus = integrationHealth?.whatsappConnectionStatus ?: config.connectionStatus
  val webhookStatus = integrationHealth?.webhookStatus ?: integrationSettings.webhookStatus
  val asrStatus = integrationHealth?.asrHealth?.status ?: integrationSettings.asrStatus
  val geminiStatus = integrationHealth?.geminiHealth?.status ?: integrationSettings.geminiStatus
  val lastWebhookText = integrationHealth?.lastWebhookReceivedAt
    ?: if (config.lastWebhookReceivedAt != null) DateFormatUtils.formatDateTime(config.lastWebhookReceivedAt) else "Never received"
  val lastSuccessText = integrationHealth?.lastSuccessfulMessageAt
    ?: if (integrationSettings.lastSuccessfulMessageAt != null) DateFormatUtils.formatDateTime(integrationSettings.lastSuccessfulMessageAt) else "None yet"
  val failedCount = integrationHealth?.failedMessageCount ?: failedLogs.size

  LazyColumn(
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    modifier = modifier.fillMaxSize(),
  ) {
    item {
      Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
      ) {
        Text("Settings & Integration Health", style = MaterialTheme.typography.headlineSmall)
        MockModeBanner(config = config)
      }
    }

    // My Account & E.164 WhatsApp Profile Card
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
            Column(modifier = Modifier.weight(1f)) {
              Text("My Profile & Contact", style = MaterialTheme.typography.titleMedium)
              Text(profile.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            RoleBadge(role = profile.roleEnum)
          }

          OutlinedTextField(
            value = myName,
            onValueChange = { myName = it },
            label = { Text("Display Name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          OutlinedTextField(
            value = myMobile,
            onValueChange = { myMobile = it },
            label = { Text("Mobile Number") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          OutlinedTextField(
            value = myWhatsapp,
            onValueChange = { myWhatsapp = it },
            label = { Text("WhatsApp E.164 (+91...)") },
            supportingText = { Text("10-digit Indian numbers normalize automatically to +91") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )

          if (!profile.whatsappBsuid.isNullOrBlank()) {
            StatusRow("WhatsApp BSUID", profile.whatsappBsuid)
          }
          if (profile.lastWhatsappInboundAt != null) {
            StatusRow("Last WhatsApp Reply", DateFormatUtils.formatDateTime(profile.lastWhatsappInboundAt))
          }

          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
              Icon(Icons.Default.Notifications, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
              Spacer(Modifier.width(8.dp))
              Column {
                Text("Push Notifications (FCM)", style = MaterialTheme.typography.bodyMedium)
                Text("Optional task & deadline alerts", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              }
            }
            Switch(
              checked = notifEnabled,
              onCheckedChange = { checked ->
                notifEnabled = checked
                if (checked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                  notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
              },
            )
          }

          if (profileError != null) {
            Text(profileError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
          }

          Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
              onClick = {
                val normalized = PhoneFormatUtils.normalizeToE164(myWhatsapp)
                if (!PhoneFormatUtils.isValidE164OrEmpty(normalized)) {
                  profileError = "Enter a valid E.164 WhatsApp number (e.g., +919876543210)."
                } else {
                  profileError = null
                  onSaveOwnProfile(myName, myMobile, normalized, notifEnabled, null)
                }
              },
              enabled = !isBusy,
              modifier = Modifier.weight(1f).height(48.dp),
            ) { Text("Save Profile") }

            OutlinedButton(
              onClick = onSignOut,
              colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusDanger),
              modifier = Modifier.height(48.dp).testTag("sign_out_button"),
            ) {
              Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Sign Out")
              Spacer(Modifier.width(6.dp))
              Text("Sign Out")
            }
          }
        }
      }
    }

    // Admin-only Role Preview Switcher
    if (profile.roleEnum == UserRole.ADMIN) {
      item {
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          shape = MaterialTheme.shapes.medium,
          modifier = Modifier
            .widthIn(max = 760.dp)
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Admin Workspace Preview Mode", style = MaterialTheme.typography.titleSmall)
            Text(
              text = "Preview how Manager or Employee dashboards appear without changing your Firestore Admin permissions.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              UserRole.entries.forEach { r ->
                val active = (previewRoleOverride ?: UserRole.ADMIN) == r
                FilterChip(
                  selected = active,
                  onClick = { onSetPreviewRole(if (r == UserRole.ADMIN) null else r) },
                  label = { Text("${r.label} View") },
                )
              }
            }
          }
        }
      }
    }

    // Integration Health Dashboard (Module 10) & WhatsApp Settings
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
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.HealthAndSafety, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text("Integration Health Dashboard", style = MaterialTheme.typography.titleMedium)
          }

          StatusRow("Firebase Connection", firebaseStatus)
          StatusRow("WhatsApp Connection", "${config.mode} • $waConnStatus")
          StatusRow("Meta Webhook Status", webhookStatus)
          StatusRow("Last Webhook Received", lastWebhookText)
          StatusRow("ASR Service (Speech-to-Text V2)", asrStatus)
          StatusRow("Gemini AI Service", geminiStatus)
          StatusRow("Last Successful WhatsApp Msg", lastSuccessText)
          StatusRow("Failed Message Count", failedCount.toString(), highlightDanger = failedCount > 0)
          StatusRow(
            "Message Delivery Summary",
            "$totalLogs logged • $deliveredOrSent live • $mockQueued mock • ${failedLogs.size} failed",
          )

          if (integrationHealth?.asrHealth?.details?.isNotBlank() == true) {
            Text("ASR: ${integrationHealth.asrHealth.details}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          if (integrationHealth?.geminiHealth?.details?.isNotBlank() == true) {
            Text("Gemini: ${integrationHealth.geminiHealth.details}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          if (config.healthCheckSummary.isNotBlank()) {
            Text(
              text = config.healthCheckSummary,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }

          HorizontalDivider()
          Text("Meta Approved Templates Required", style = MaterialTheme.typography.titleSmall)
          StatusRow("task_assignment", config.templateTaskAssignedStatus)
          StatusRow("task_reminder", config.templateReminderStatus)
          StatusRow("overdue_task", config.templateOverdueTaskStatus)
          StatusRow("completion_acknowledgement", config.templateCompletionStatus)

          if (profile.roleEnum == UserRole.ADMIN) {
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(Icons.Default.Settings, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
              Spacer(Modifier.width(6.dp))
              Text("Cloud Run & Meta Backend Configuration", style = MaterialTheme.typography.titleSmall)
            }
            Text(
              text = "Meta Access Tokens, App Secrets, and Gemini API keys are stored exclusively in Google Cloud Secret Manager on the Cloud Run backend — never in this app.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
              value = backendUrl,
              onValueChange = { backendUrl = it },
              label = { Text("Cloud Run Backend Service URL") },
              placeholder = { Text("https://funscholar-whatsapp-backend-xxxx.run.app") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth().testTag("backend_url_input"),
            )
            OutlinedTextField(
              value = webhookUrl,
              onValueChange = { webhookUrl = it },
              label = { Text("Meta Webhook Callback URL") },
              placeholder = { Text("https://funscholar-whatsapp-backend-xxxx.run.app/webhooks/whatsapp") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
              value = bizPhone,
              onValueChange = { bizPhone = it },
              label = { Text("Business Phone Number (E.164)") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text("Auto-dispatch WhatsApp on task assignment", modifier = Modifier.weight(1f))
              Switch(checked = autoSend, onCheckedChange = { autoSend = it })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
              Button(
                onClick = { onSaveWhatsappConfig(bizPhone, backendUrl, webhookUrl, autoSend) },
                enabled = !isBusy,
                modifier = Modifier.weight(1f).height(48.dp).testTag("save_wa_config_button"),
              ) { Text("Save Settings") }
              OutlinedButton(
                onClick = { onCheckBackendHealth(backendUrl) },
                enabled = !isBusy && backendUrl.isNotBlank(),
                modifier = Modifier.weight(1f).height(48.dp).testTag("check_wa_health_button"),
              ) { Text("Refresh Health") }
            }

            HorizontalDivider()
            Text("Send Integration Test Dispatch", style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(
              value = testRecipientPhone,
              onValueChange = { testRecipientPhone = it },
              label = { Text("Test Recipient WhatsApp E.164 (+91...)") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(
              onClick = { onSendTestMessage(backendUrl, testRecipientPhone) },
              enabled = !isBusy && backendUrl.isNotBlank() && testRecipientPhone.isNotBlank(),
              modifier = Modifier.fillMaxWidth().height(48.dp).testTag("send_wa_test_button"),
            ) { Text("Send Test WhatsApp Message") }
          }
        }
      }
    }

    // Message & Failed Message Logs
    item {
      Text(
        text = "WhatsApp Dispatch & Webhook Logs (${messages.size})",
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
      )
    }

    if (messages.isEmpty()) {
      item {
        Box(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
          EmptyStateCard(
            title = "No WhatsApp message logs yet",
            subtitle = "Assigning tasks, receiving employee voice/text commands, or sending reminders logs entries here.",
            showIllustration = false,
          )
        }
      }
    } else {
      items(messages.take(25), key = { it.id }) { log ->
        val isFailed = log.deliveryStatus.startsWith("FAILED") || log.deliveryStatus.startsWith("REJECTED")
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          shape = MaterialTheme.shapes.medium,
          modifier = Modifier
            .widthIn(max = 760.dp)
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                text = "${log.direction} • ${log.taskCode.ifBlank { "SYSTEM" }} • ${log.recipientName}",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
              )
              Spacer(Modifier.width(8.dp))
              Surface(
                color = if (isFailed) StatusDangerContainer else StatusWarningContainer,
                shape = MaterialTheme.shapes.extraSmall,
              ) {
                Text(
                  text = "${log.mode} • ${log.deliveryStatus}",
                  color = if (isFailed) StatusDanger else StatusWarning,
                  style = MaterialTheme.typography.labelSmall,
                  fontWeight = FontWeight.Bold,
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
              }
            }
            Text(
              text = "Phone: ${log.recipientPhoneE164.ifBlank { "—" }} • Template: ${log.templateName}" +
                (if (log.withinCustomerWindow) " • Inside 24h Window" else "") +
                (if (log.aiIntent.isNotBlank()) " • AI Intent: ${log.aiIntent}" else ""),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (log.externalMessageId.isNotBlank()) {
              Text(
                text = "Message ID: ${log.externalMessageId}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            if (log.transcription.isNotBlank()) {
              Text(
                text = "Voice Transcript: \"${log.transcription}\"",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
              )
            }
            Text(log.messageBody, style = MaterialTheme.typography.bodySmall)
            if (log.errorMessage.isNotBlank()) {
              Text(
                text = log.errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = if (isFailed) StatusDanger else StatusWarning,
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun StatusRow(
  label: String,
  value: String,
  highlightDanger: Boolean = false,
) {
  Row(
    horizontalArrangement = Arrangement.SpaceBetween,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.width(12.dp))
    val valueColor = when {
      highlightDanger -> StatusDanger
      value.contains("CONNECTED", true) || value.contains("ACTIVE", true) -> StatusSuccess
      else -> MaterialTheme.colorScheme.onSurface
    }
    Text(value, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = valueColor)
  }
}
