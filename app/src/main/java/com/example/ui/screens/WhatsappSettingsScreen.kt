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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.filled.Apartment
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Sync
import com.example.data.FunscholarRepository
import com.example.model.DateFormatUtils
import com.example.model.FirestoreDiagnosticsInfo
import com.example.model.IntegrationHealthReport
import com.example.model.IntegrationSettingsDoc
import com.example.model.Organization
import com.example.model.PhoneFormatUtils
import com.example.model.SyncStatus
import com.example.model.TenantRole
import com.example.model.UserProfile
import com.example.model.UserRole
import com.example.model.WhatsappConfig
import com.example.model.WhatsappMessageLog
import com.example.model.WhatsappTestDispatchResult
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.MockModeBanner
import com.example.ui.components.RoleBadge
import com.example.ui.components.SyncStatusPill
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
  lastTestDispatch: WhatsappTestDispatchResult? = null,
  integrationError: String? = null,
  activeOrganization: Organization? = null,
  activeOrganizationId: String = "",
  activeTenantRole: TenantRole = TenantRole.EMPLOYEE,
  organizationCount: Int = 0,
  syncStatus: SyncStatus = SyncStatus.IDLE,
  firestoreDatabaseId: String = "",
  diagnosticsInfo: FirestoreDiagnosticsInfo? = null,
  onOpenOrgSwitcher: () -> Unit = {},
  onOpenInviteMember: () -> Unit = {},
  onRunFirestoreDiagnostics: () -> Unit = {},
  onMigrateLegacyData: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val isAdmin = activeTenantRole.isOrgAdmin || profile.roleEnum == UserRole.ADMIN
  var myName by remember(profile.name) { mutableStateOf(profile.name) }
  var myMobile by remember(profile.mobileNumber) { mutableStateOf(profile.mobileNumber) }
  var myWhatsapp by remember(profile.whatsappNumber) { mutableStateOf(profile.whatsappNumber) }
  var notifEnabled by remember(profile.notificationsEnabled) { mutableStateOf(profile.notificationsEnabled) }

  var bizPhone by remember(config.businessPhoneNumber) { mutableStateOf(config.businessPhoneNumber) }
  var backendUrl by remember(config.backendServiceUrl) { mutableStateOf(config.backendServiceUrl) }
  var webhookUrl by remember(config.webhookEndpoint) { mutableStateOf(config.webhookEndpoint) }
  var autoSend by remember(config.autoSendOnTaskAssign) { mutableStateOf(config.autoSendOnTaskAssign) }
  var testRecipientPhone by remember(profile.whatsappNumber, config.lastTestRecipient) {
    mutableStateOf(config.lastTestRecipient.ifBlank { profile.whatsappNumber })
  }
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

  val backendStatus = when {
    config.backendServiceUrl.isBlank() && backendUrl.isBlank() -> "NOT_CONFIGURED"
    integrationHealth != null ->
      if (integrationHealth.backendStatus.equals("OK", ignoreCase = true)) "CONNECTED (OK)"
      else integrationHealth.backendStatus
    !integrationError.isNullOrBlank() -> "CONNECTION_FAILED"
    else -> "NOT_CHECKED"
  }
  val firebaseStatus = integrationHealth?.firebaseStatus ?: integrationSettings.firebaseStatus
  val waConnStatus = integrationHealth?.whatsappConnectionStatus ?: config.connectionStatus
  val graphVersionSuffix = integrationHealth?.graphApiVersion?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
  val waGraphApiStatus = "${integrationHealth?.providerMode ?: config.mode} • $waConnStatus$graphVersionSuffix"
  val phoneNumberIdConfigStatus = when {
    config.backendServiceUrl.isBlank() && backendUrl.isBlank() -> "NOT_CONFIGURED"
    integrationHealth == null -> "NOT_CHECKED"
    integrationHealth.phoneNumberIdConfigured ->
      if (integrationHealth.businessPhoneDisplay.isNotBlank()) "CONFIGURED (${integrationHealth.businessPhoneDisplay})"
      else "CONFIGURED"
    else -> "MISSING"
  }
  val webhookStatus = integrationHealth?.webhookStatus ?: config.webhookStatus.ifBlank { integrationSettings.webhookStatus }
  val webhookVerified = integrationHealth?.webhookVerified ?: config.webhookVerified
  val asrStatus = integrationHealth?.asrHealth?.status ?: integrationSettings.asrStatus
  val geminiStatus = integrationHealth?.geminiHealth?.status ?: integrationSettings.geminiStatus
  val lastWebhookText = integrationHealth?.lastWebhookReceivedAt
    ?: if (config.lastWebhookReceivedAt != null) DateFormatUtils.formatDateTime(config.lastWebhookReceivedAt) else "Never received"
  val lastSuccessText = integrationHealth?.lastSuccessfulMessageAt
    ?: if (integrationSettings.lastSuccessfulMessageAt != null) DateFormatUtils.formatDateTime(integrationSettings.lastSuccessfulMessageAt) else "None yet"
  val failedCount = integrationHealth?.failedMessageCount ?: failedLogs.size

  val activeTestRecipient = lastTestDispatch?.recipientPhoneE164?.takeIf { it.isNotBlank() }
    ?: integrationHealth?.lastTestRecipient?.takeIf { it.isNotBlank() }
    ?: config.lastTestRecipient.takeIf { it.isNotBlank() }
    ?: testRecipientPhone.takeIf { it.isNotBlank() }
    ?: "None yet"
  val activeTestMessageId = lastTestDispatch?.messageId?.takeIf { it.isNotBlank() }
    ?: integrationHealth?.lastTestMessageId?.takeIf { it.isNotBlank() }
    ?: config.lastTestMessageId.takeIf { it.isNotBlank() }
    ?: messages.firstOrNull { it.direction == "OUTBOUND" && it.templateName == "hello_world" }?.externalMessageId.orEmpty()
  val matchedTestLog = remember(messages, activeTestMessageId) {
    if (activeTestMessageId.isBlank()) null
    else messages.firstOrNull { it.externalMessageId == activeTestMessageId }
  }
  val activeDeliveryStatus = matchedTestLog?.deliveryStatus?.takeIf { it.isNotBlank() }
    ?: lastTestDispatch?.deliveryStatus?.takeIf { it.isNotBlank() }
    ?: integrationHealth?.lastTestDeliveryStatus?.takeIf { it.isNotBlank() }
    ?: config.lastTestDeliveryStatus.takeIf { it.isNotBlank() }
    ?: "NOT_SENT"
  val activeTestError = integrationError?.takeIf { it.isNotBlank() }
    ?: matchedTestLog?.errorMessage?.takeIf { it.isNotBlank() }
    ?: lastTestDispatch?.errorMessage?.takeIf { it.isNotBlank() }
    ?: integrationHealth?.lastTestError?.takeIf { it.isNotBlank() }
    ?: config.lastTestError.takeIf { it.isNotBlank() }
    ?: ""
  val hasRealDeliveredOrSent = activeDeliveryStatus in setOf("SENT", "DELIVERED", "READ") || deliveredOrSent > 0
  val overallConnectionLabel = when {
    config.backendServiceUrl.isBlank() && backendUrl.isBlank() -> "BACKEND_URL_NOT_CONFIGURED"
    integrationHealth == null && !integrationError.isNullOrBlank() -> "BACKEND_UNREACHABLE"
    integrationHealth == null -> "HEALTH_NOT_CHECKED (Tap Refresh Health)"
    integrationHealth.providerMode != "LIVE" -> "MOCK_MODE (Configure Meta secrets in Cloud Run Secret Manager)"
    !webhookVerified && webhookStatus != "CONNECTED" -> "AWAITING_WEBHOOK_VERIFICATION"
    !hasRealDeliveredOrSent -> "WEBHOOK_VERIFIED • SEND TEST TO COMPLETE"
    else -> "CONNECTED"
  }

  var autoCheckedUrl by remember { mutableStateOf<String?>(null) }
  LaunchedEffect(isAdmin, config.backendServiceUrl) {
    val saved = config.backendServiceUrl.trim()
    if (isAdmin && saved.isNotBlank() && integrationHealth == null && !isBusy && autoCheckedUrl != saved) {
      autoCheckedUrl = saved
      onCheckBackendHealth(saved)
    }
  }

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
        Text(
          text = if (isAdmin) "WhatsApp Integration & Settings" else "My Profile & Settings",
          style = MaterialTheme.typography.headlineSmall,
        )
        if (isAdmin) {
          MockModeBanner(config = config)
        }
      }
    }

    // Workspace & Multi-Tenant Firestore Persistence Card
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
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
              Icon(Icons.Default.Apartment, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
              Spacer(Modifier.width(8.dp))
              Text("Organization & Firestore Persistence", style = MaterialTheme.typography.titleMedium)
            }
            SyncStatusPill(syncStatus = syncStatus)
          }

          StatusRow(
            label = "Active Organization",
            value = activeOrganization?.name?.ifBlank { activeOrganizationId }
              ?: activeOrganizationId.ifBlank { "Not Selected" },
            modifier = Modifier.testTag("settings_active_org_name"),
          )
          StatusRow("Organization ID", activeOrganizationId.ifBlank { "—" })
          StatusRow("Your Workspace Role", activeTenantRole.label)
          StatusRow("Workspaces Joined", organizationCount.toString())
          if (firestoreDatabaseId.isNotBlank()) {
            StatusRow("Firestore Database", firestoreDatabaseId)
          }

          if (diagnosticsInfo != null) {
            HorizontalDivider()
            StatusRow(
              label = "Firestore Connectivity",
              value = if (diagnosticsInfo.connected) "CONNECTED" else "DISCONNECTED",
              highlightDanger = !diagnosticsInfo.connected,
            )
            StatusRow(
              label = "Membership Check",
              value = if (diagnosticsInfo.membershipVerified) "VERIFIED (${diagnosticsInfo.tenantRole})" else "UNVERIFIED",
              highlightDanger = !diagnosticsInfo.membershipVerified,
            )
            if (diagnosticsInfo.message.isNotBlank()) {
              Text(
                text = diagnosticsInfo.message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }

          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            OutlinedButton(
              onClick = onOpenOrgSwitcher,
              enabled = !isBusy,
              modifier = Modifier.height(48.dp).testTag("open_org_switcher_button"),
            ) {
              Icon(Icons.Default.Apartment, contentDescription = null)
              Spacer(Modifier.width(6.dp))
              Text("Switch / Create Org")
            }
            if (isAdmin && activeOrganizationId.isNotBlank()) {
              Button(
                onClick = onOpenInviteMember,
                enabled = !isBusy,
                modifier = Modifier.height(48.dp).testTag("open_invite_member_button"),
              ) {
                Icon(Icons.Default.GroupAdd, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Invite Member")
              }
            }
            OutlinedButton(
              onClick = onRunFirestoreDiagnostics,
              enabled = !isBusy,
              modifier = Modifier.height(48.dp).testTag("run_firestore_diagnostics_button"),
            ) {
              Icon(Icons.Default.CloudDone, contentDescription = null)
              Spacer(Modifier.width(6.dp))
              Text("Verify Firestore")
            }
            if (activeOrganizationId == FunscholarRepository.DEFAULT_ORGANIZATION_ID &&
              activeTenantRole == TenantRole.ORGANIZATION_OWNER
            ) {
              OutlinedButton(
                onClick = onMigrateLegacyData,
                enabled = !isBusy,
                modifier = Modifier.height(48.dp).testTag("migrate_legacy_data_button"),
              ) {
                Icon(Icons.Default.Sync, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Sync Legacy Data")
              }
            }
          }
        }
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
    if (activeTenantRole.isOrgAdmin) {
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

    // Integration Health Dashboard & WhatsApp Cloud API Console (Admin-only)
    if (isAdmin) {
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
              Text("WhatsApp Cloud API Integration", style = MaterialTheme.typography.titleMedium)
            }

            StatusRow("Connection Status", overallConnectionLabel, modifier = Modifier.testTag("wa_connection_status"))
            StatusRow(
              "Backend Connection",
              backendStatus,
              highlightDanger = backendStatus == "CONNECTION_FAILED",
              modifier = Modifier.testTag("wa_backend_connection"),
            )
            StatusRow("Firebase Connection", firebaseStatus, modifier = Modifier.testTag("wa_firebase_connection"))
            StatusRow("WhatsApp Graph API Status", waGraphApiStatus, modifier = Modifier.testTag("wa_graph_api_status"))
            StatusRow(
              "Phone Number ID Config",
              phoneNumberIdConfigStatus,
              highlightDanger = phoneNumberIdConfigStatus == "MISSING",
              modifier = Modifier.testTag("wa_phone_number_id_status"),
            )
            StatusRow("Meta Webhook Status", webhookStatus)
            StatusRow("Last Webhook Received", lastWebhookText, modifier = Modifier.testTag("wa_last_webhook_received"))
            StatusRow("Test Recipient Number", activeTestRecipient, modifier = Modifier.testTag("wa_test_recipient"))
            StatusRow("WhatsApp Message ID", activeTestMessageId.ifBlank { "None yet" }, modifier = Modifier.testTag("wa_test_message_id"))
            StatusRow(
              "Delivery Status",
              activeDeliveryStatus,
              highlightDanger = activeDeliveryStatus.startsWith("FAILED"),
              modifier = Modifier.testTag("wa_test_delivery_status"),
            )
            StatusRow("ASR Service (Speech-to-Text V2)", asrStatus)
            StatusRow("Gemini AI Service", geminiStatus)
            StatusRow("Last Successful WhatsApp Msg", lastSuccessText)
            StatusRow("Failed Message Count", failedCount.toString(), highlightDanger = failedCount > 0)
            StatusRow(
              "Message Delivery Summary",
              "$totalLogs logged • $deliveredOrSent live • $mockQueued mock • ${failedLogs.size} failed",
            )

            if (activeTestError.isNotBlank()) {
              Surface(
                color = StatusDangerContainer,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth().testTag("wa_integration_error"),
              ) {
                Text(
                  text = "API Error Details: $activeTestError",
                  color = StatusDanger,
                  style = MaterialTheme.typography.bodySmall,
                  modifier = Modifier.padding(12.dp),
                )
              }
            }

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
            Text("Meta Approved Templates", style = MaterialTheme.typography.titleSmall)
            StatusRow("hello_world (Initial Test)", "PRE_APPROVED")
            StatusRow("task_assignment", config.templateTaskAssignedStatus)
            StatusRow("task_reminder", config.templateReminderStatus)
            StatusRow("overdue_task", config.templateOverdueTaskStatus)
            StatusRow("completion_acknowledgement", config.templateCompletionStatus)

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
              placeholder = { Text("https://funscholar-whatsapp-backend-yrxihegqaa-el.a.run.app") },
              supportingText = { Text("Saved persistently on device (DataStore) & synced to Firestore") },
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
            Text("Send Test WhatsApp Message (hello_world)", style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(
              value = testRecipientPhone,
              onValueChange = { testRecipientPhone = it },
              label = { Text("Test Recipient Number (+91...)") },
              supportingText = { Text("Must be added to Meta WhatsApp API Test Phone Recipients during sandbox testing") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth().testTag("test_recipient_input"),
            )
            Button(
              onClick = { onSendTestMessage(backendUrl, testRecipientPhone) },
              enabled = !isBusy && backendUrl.isNotBlank() && testRecipientPhone.isNotBlank(),
              modifier = Modifier.fillMaxWidth().height(48.dp).testTag("send_wa_test_button"),
            ) { Text("Send Test WhatsApp Message") }
          }
        }
      }

      // Message & Failed Message Logs (Admin-only)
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
              subtitle = "Sending a test message, assigning tasks, or receiving employee replies logs entries here.",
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
}

@Composable
private fun StatusRow(
  label: String,
  value: String,
  highlightDanger: Boolean = false,
  modifier: Modifier = Modifier,
) {
  Row(
    horizontalArrangement = Arrangement.SpaceBetween,
    modifier = modifier.fillMaxWidth(),
  ) {
    Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.width(12.dp))
    val valueColor = when {
      highlightDanger -> StatusDanger
      value == "OK" || value.startsWith("CONNECTED") || value.startsWith("CONFIGURED") || value.contains("ACTIVE", true) || value in setOf("SENT", "DELIVERED", "READ") -> StatusSuccess
      else -> MaterialTheme.colorScheme.onSurface
    }
    Text(value, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = valueColor)
  }
}
