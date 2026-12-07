package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Apartment
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DeveloperMode
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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

enum class SettingsSection(val title: String) {
  MAIN("Settings"),
  MY_PROFILE("My Profile"),
  ORGANISATION("Organisation"),
  WHATSAPP_INTEGRATION("WhatsApp Integration"),
  SUBSCRIPTION("Subscription & Billing"),
  SECURITY("Security"),
  DEVELOPER_MODE("Developer Mode (Funscholar Platform)"),
}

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
  darkModeEnabled: Boolean = false,
  onToggleDarkMode: (Boolean) -> Unit = {},
  onOpenPeople: () -> Unit = {},
  onOpenHierarchy: () -> Unit = {},
  onOpenOnboardingWizard: () -> Unit = {},
  onOpenRoutingRules: () -> Unit = {},
  onOpenPlatformAdmin: () -> Unit = {},
  employeeCount: Int = 0,
  initialSection: SettingsSection = SettingsSection.MAIN,
  modifier: Modifier = Modifier,
) {
  val effectiveTenantIsAdmin = activeTenantRole.isOrgAdmin || profile.roleEnum == UserRole.ADMIN
  val isPreviewingEmployee = previewRoleOverride == UserRole.EMPLOYEE
  val showAdminControls = effectiveTenantIsAdmin && !isPreviewingEmployee
  val showManagerControls = (effectiveTenantIsAdmin || activeTenantRole.isManagerOrAbove || profile.roleEnum == UserRole.MANAGER) && !isPreviewingEmployee
  val showDeveloperMode = profile.isPlatformSuperAdmin && !isPreviewingEmployee

  var currentSection by remember(initialSection) { mutableStateOf(initialSection) }

  BackHandler(enabled = currentSection != SettingsSection.MAIN) {
    currentSection = SettingsSection.MAIN
  }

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

  var autoCheckedUrl by remember { mutableStateOf<String?>(null) }
  LaunchedEffect(showAdminControls, currentSection, config.backendServiceUrl) {
    val saved = config.backendServiceUrl.trim()
    if (showAdminControls &&
      currentSection == SettingsSection.WHATSAPP_INTEGRATION &&
      saved.isNotBlank() &&
      integrationHealth == null &&
      !isBusy &&
      autoCheckedUrl != saved
    ) {
      autoCheckedUrl = saved
      onCheckBackendHealth(saved)
    }
  }

  LazyColumn(
    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    modifier = modifier.fillMaxSize(),
  ) {
    if (currentSection != SettingsSection.MAIN) {
      item {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
        ) {
          IconButton(
            onClick = { currentSection = SettingsSection.MAIN },
            modifier = Modifier.testTag("settings_back_button"),
          ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to Settings")
          }
          Spacer(Modifier.width(4.dp))
          Text(
            text = currentSection.title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
          )
        }
      }
    }

    when (currentSection) {
      SettingsSection.MAIN -> {
        item {
          Text(
            text = "Settings",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
          )
        }

        if (effectiveTenantIsAdmin && previewRoleOverride != null) {
          item {
            Surface(
              color = MaterialTheme.colorScheme.primaryContainer,
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
              ) {
                Text(
                  text = "Previewing ${previewRoleOverride.label} view",
                  style = MaterialTheme.typography.labelLarge,
                  color = MaterialTheme.colorScheme.primary,
                )
                TextButton(onClick = { onSetPreviewRole(null) }) {
                  Text("Exit Preview")
                }
              }
            }
          }
        }

        // Profile Summary Header Card
        item {
          Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
              .widthIn(max = 680.dp)
              .fillMaxWidth()
              .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
              .clickable { currentSection = SettingsSection.MY_PROFILE },
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
              modifier = Modifier.padding(16.dp).fillMaxWidth(),
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = profile.name.ifBlank { "Task Manager User" },
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.SemiBold,
                )
                Text(
                  text = profile.email.ifBlank { profile.whatsappNumber },
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (activeOrganization?.name?.isNotBlank() == true) {
                  Text(
                    text = activeOrganization.name,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                  )
                }
              }
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RoleBadge(role = profile.roleEnum, tenantRole = if (showAdminControls) activeTenantRole else null)
                Icon(
                  Icons.AutoMirrored.Filled.KeyboardArrowRight,
                  contentDescription = "Open Profile",
                  tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        }

        // Account & App Group
        item {
          SettingsGroupCard(title = "Account & Preferences") {
            SettingsMenuRow(
              icon = Icons.Default.Person,
              title = "My Profile",
              subtitle = "Name, mobile, WhatsApp E.164 & account contact",
              onClick = { currentSection = SettingsSection.MY_PROFILE },
              testTag = "settings_item_profile",
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
              modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
              Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.DarkMode, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(14.dp))
                Column {
                  Text("Dark Mode", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                  Text("Use dark appearance across app", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
              }
              Switch(
                checked = darkModeEnabled,
                onCheckedChange = onToggleDarkMode,
                modifier = Modifier.testTag("settings_dark_mode_switch"),
              )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
              modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
              Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.Notifications, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(14.dp))
                Column {
                  Text("Notifications", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                  Text("Task & deadline alerts", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
              }
              Switch(
                checked = notifEnabled,
                onCheckedChange = { checked ->
                  notifEnabled = checked
                  if (checked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                  } else {
                    onSaveOwnProfile(myName, myMobile, myWhatsapp, checked, null)
                  }
                },
                modifier = Modifier.testTag("settings_notifications_switch"),
              )
            }
          }
        }

        // Organisation & Management Group (Hidden completely for Employees)
        if (showManagerControls || showAdminControls) {
          item {
            SettingsGroupCard(title = "Workspace & Operations") {
              if (showAdminControls) {
                SettingsMenuRow(
                  icon = Icons.Default.Apartment,
                  title = "Organisation",
                  subtitle = activeOrganization?.name?.ifBlank { activeOrganizationId } ?: "Switch, create, or invite members",
                  onClick = { currentSection = SettingsSection.ORGANISATION },
                  testTag = "settings_item_organisation",
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                SettingsMenuRow(
                  icon = Icons.Default.AccountTree,
                  title = "Organisation Structure",
                  subtitle = "Units, divisions, hierarchy & setup wizard",
                  onClick = onOpenHierarchy,
                  testTag = "settings_item_structure",
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
              }
              SettingsMenuRow(
                icon = Icons.Default.People,
                title = "People and Access",
                subtitle = "Employees, departments, teams & bulk Excel import",
                onClick = onOpenPeople,
                testTag = "settings_item_people",
              )
              if (showAdminControls) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                SettingsMenuRow(
                  icon = Icons.Default.Chat,
                  title = "WhatsApp Integration",
                  subtitle = if (config.mode == "LIVE" && config.connectionStatus == "CONNECTED") "Connected • Live Cloud API" else "Backend URL, health check & message logs",
                  onClick = { currentSection = SettingsSection.WHATSAPP_INTEGRATION },
                  testTag = "settings_item_whatsapp",
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                SettingsMenuRow(
                  icon = Icons.Default.AutoFixHigh,
                  title = "Task Automation",
                  subtitle = "Routing rules & completion verification policy",
                  onClick = onOpenRoutingRules,
                  testTag = "settings_item_automation",
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                SettingsMenuRow(
                  icon = Icons.Default.CreditCard,
                  title = "Subscription and Billing",
                  subtitle = "${activeOrganization?.planTier ?: "STANDARD"} plan • $employeeCount staff",
                  onClick = { currentSection = SettingsSection.SUBSCRIPTION },
                  testTag = "settings_item_subscription",
                )
              }
            }
          }
        }

        // Security Group
        item {
          SettingsGroupCard(title = "Security") {
            SettingsMenuRow(
              icon = Icons.Default.Security,
              title = "Security",
              subtitle = "Account verification & session controls",
              onClick = { currentSection = SettingsSection.SECURITY },
              testTag = "settings_item_security",
            )
          }
        }

        // Separate Developer Mode (Funscholar Platform) — strictly gated to Platform Super Admins
        if (showDeveloperMode) {
          item {
            SettingsGroupCard(title = "Platform Administration") {
              SettingsMenuRow(
                icon = Icons.Default.DeveloperMode,
                title = "Developer Mode (Funscholar Platform)",
                subtitle = "Customer organisations console & Firestore diagnostics",
                onClick = { currentSection = SettingsSection.DEVELOPER_MODE },
                testTag = "settings_item_developer_mode",
              )
            }
          }
        }

        // Sign Out
        item {
          OutlinedButton(
            onClick = onSignOut,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusDanger),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
              .widthIn(max = 680.dp)
              .fillMaxWidth()
              .height(48.dp)
              .testTag("sign_out_button"),
          ) {
            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Sign Out")
            Spacer(Modifier.width(8.dp))
            Text("Sign Out", fontWeight = FontWeight.SemiBold)
          }
        }
      }

      SettingsSection.MY_PROFILE -> {
        item {
          Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
              .widthIn(max = 680.dp)
              .fillMaxWidth()
              .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
          ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
              Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(profile.name.ifBlank { "My Profile" }, style = MaterialTheme.typography.titleMedium)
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

              if (profileError != null) {
                Text(profileError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
              }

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
                modifier = Modifier.fillMaxWidth().height(48.dp),
              ) { Text("Save Profile") }
            }
          }
        }
      }

      SettingsSection.ORGANISATION -> {
        item {
          Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
              .widthIn(max = 680.dp)
              .fillMaxWidth()
              .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
          ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
              StatusRow(
                label = "Active Organisation",
                value = activeOrganization?.name?.ifBlank { activeOrganizationId } ?: activeOrganizationId.ifBlank { "Not Selected" },
                modifier = Modifier.testTag("settings_active_org_name"),
              )
              StatusRow("Organisation ID", activeOrganizationId.ifBlank { "—" })
              StatusRow("Your Role", activeTenantRole.label)
              StatusRow("Workspaces Joined", organizationCount.toString())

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
                if (showAdminControls && activeOrganizationId.isNotBlank()) {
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
                if (showAdminControls) {
                  OutlinedButton(
                    onClick = onOpenOnboardingWizard,
                    modifier = Modifier.height(48.dp),
                  ) {
                    Text("Setup Wizard")
                  }
                }
              }

              if (activeTenantRole.isOrgAdmin) {
                HorizontalDivider()
                Text("Role Preview Mode", style = MaterialTheme.typography.titleSmall)
                Text(
                  text = "Preview how Manager or Employee views appear without changing permissions.",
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
      }

      SettingsSection.WHATSAPP_INTEGRATION -> {
        if (showAdminControls) {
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
          val matchedTestLog = if (activeTestMessageId.isBlank()) {
            null
          } else {
            messages.firstOrNull { it.externalMessageId == activeTestMessageId }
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

          item {
            Box(modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth()) {
              MockModeBanner(config = config)
            }
          }

          item {
            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
              shape = RoundedCornerShape(14.dp),
              modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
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

                HorizontalDivider()
                Text("Meta Approved Templates", style = MaterialTheme.typography.titleSmall)
                StatusRow("hello_world (Initial Test)", "PRE_APPROVED")
                StatusRow("task_assignment", config.templateTaskAssignedStatus)
                StatusRow("task_reminder", config.templateReminderStatus)
                StatusRow("overdue_task", config.templateOverdueTaskStatus)
                StatusRow("completion_acknowledgement", config.templateCompletionStatus)
              }
            }
          }

          item {
            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
              shape = RoundedCornerShape(14.dp),
              modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
            ) {
              Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
              }
            }
          }

          item {
            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
              shape = RoundedCornerShape(14.dp),
              modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
            ) {
              Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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

          item {
            Text(
              text = "WhatsApp Dispatch & Webhook Logs (${messages.size})",
              style = MaterialTheme.typography.titleMedium,
              modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
            )
          }

          if (messages.isEmpty()) {
            item {
              Box(modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth()) {
                EmptyStateCard(
                  title = "No WhatsApp message logs yet",
                  subtitle = "Sending a test message, assigning tasks, or receiving replies logs entries here.",
                  showIllustration = false,
                )
              }
            }
          } else {
            items(messages.take(25), key = { it.id }) { log ->
              val isFailed = log.deliveryStatus.startsWith("FAILED") || log.deliveryStatus.startsWith("REJECTED")
              Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                  .widthIn(max = 680.dp)
                  .fillMaxWidth()
                  .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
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
                  Text(log.messageBody, style = MaterialTheme.typography.bodySmall)
                  if (log.errorMessage.isNotBlank()) {
                    Text(log.errorMessage, style = MaterialTheme.typography.bodySmall, color = StatusDanger)
                  }
                }
              }
            }
          }
        }
      }

      SettingsSection.SUBSCRIPTION -> {
        item {
          Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
              .widthIn(max = 680.dp)
              .fillMaxWidth()
              .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
          ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
              Text("Workspace Subscription", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
              StatusRow("Plan Tier", activeOrganization?.planTier ?: "STANDARD")
              StatusRow("Account Status", activeOrganization?.status ?: "ACTIVE")
              StatusRow("Staff Usage", "$employeeCount / ${activeOrganization?.maxEmployees ?: 100}")
              StatusRow("WhatsApp Feature", if (activeOrganization?.whatsappEnabled != false) "ENABLED" else "DISABLED")
              StatusRow("Voice AI Feature", if (activeOrganization?.voiceAiEnabled != false) "ENABLED" else "DISABLED")
            }
          }
        }
      }

      SettingsSection.SECURITY -> {
        item {
          Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
              .widthIn(max = 680.dp)
              .fillMaxWidth()
              .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
          ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
              Text("Account & Session Security", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
              StatusRow("Signed-In Email", profile.email.ifBlank { "—" })
              StatusRow("Account Status", profile.accountStatus)
              StatusRow("Organisation Role", activeTenantRole.label)
              HorizontalDivider()
              Button(
                onClick = onSignOut,
                colors = ButtonDefaults.buttonColors(containerColor = StatusDanger),
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("security_sign_out_button"),
              ) {
                Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Sign Out")
              }
            }
          }
        }
      }

      SettingsSection.DEVELOPER_MODE -> {
        if (showDeveloperMode) {
          item {
            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
              shape = RoundedCornerShape(14.dp),
              modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
            ) {
              Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Text("Platform & Firestore Diagnostics", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                  SyncStatusPill(syncStatus = syncStatus)
                }
                if (firestoreDatabaseId.isNotBlank()) {
                  StatusRow("Firestore Database", firestoreDatabaseId)
                }
                if (diagnosticsInfo != null) {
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
                    Text(diagnosticsInfo.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                  }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                  Button(
                    onClick = onOpenPlatformAdmin,
                    modifier = Modifier.height(48.dp).testTag("dev_open_platform_admin_btn"),
                  ) {
                    Icon(Icons.Default.DeveloperMode, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Customer Organisations")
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
        }
      }
    }
  }
}

@Composable
private fun SettingsGroupCard(
  title: String,
  content: @Composable () -> Unit,
) {
  Column(
    verticalArrangement = Arrangement.spacedBy(6.dp),
    modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
  ) {
    Text(
      text = title.uppercase(),
      style = MaterialTheme.typography.labelSmall,
      fontWeight = FontWeight.Bold,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.padding(horizontal = 4.dp),
    )
    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
      shape = RoundedCornerShape(14.dp),
      modifier = Modifier
        .fillMaxWidth()
        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
    ) {
      Column(modifier = Modifier.fillMaxWidth()) {
        content()
      }
    }
  }
}

@Composable
private fun SettingsMenuRow(
  icon: ImageVector,
  title: String,
  subtitle: String,
  onClick: () -> Unit,
  testTag: String = "",
) {
  Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
    modifier = Modifier
      .fillMaxWidth()
      .clickable(onClick = onClick)
      .padding(horizontal = 16.dp, vertical = 14.dp)
      .let { if (testTag.isNotBlank()) it.testTag(testTag) else it },
  ) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
      Icon(
        imageVector = icon,
        contentDescription = title,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(22.dp),
      )
      Spacer(Modifier.width(14.dp))
      Column {
        Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
        )
      }
    }
    Icon(
      imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
      contentDescription = null,
      tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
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
