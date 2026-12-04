package com.example.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AddBusiness
import androidx.compose.material.icons.filled.Apartment
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.example.model.Organization
import com.example.model.OrganizationInvitation
import com.example.model.OrganizationMembership
import com.example.model.PhoneFormatUtils
import com.example.model.TenantRole
import com.example.model.UserProfile
import com.example.ui.theme.StatusInfoContainer
import com.example.ui.theme.StatusSuccess

@Composable
fun WorkspaceOnboardingScreen(
  profile: UserProfile,
  pendingInvitations: List<OrganizationInvitation>,
  isBusy: Boolean,
  onCreateOrganization: (orgName: String, ownerName: String, whatsappNumber: String) -> Unit,
  onAcceptInvitation: (OrganizationInvitation) -> Unit,
  onRefreshInvitations: () -> Unit,
  onSignOut: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var orgName by remember { mutableStateOf("") }
  var ownerName by remember(profile.name) { mutableStateOf(profile.name) }
  var whatsappNumber by remember(profile.whatsappNumber) { mutableStateOf(profile.whatsappNumber) }
  var formError by remember { mutableStateOf<String?>(null) }

  Scaffold(
    contentWindowInsets = WindowInsets.safeDrawing,
    containerColor = MaterialTheme.colorScheme.background,
    modifier = modifier.fillMaxSize(),
  ) { innerPadding ->
    LazyColumn(
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding),
    ) {
      item {
        Column(
          verticalArrangement = Arrangement.spacedBy(6.dp),
          modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth(),
        ) {
          Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Set Up Your Workspace",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
              )
              Text(
                text = "Signed in as ${profile.email}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            OutlinedButton(
              onClick = onSignOut,
              modifier = Modifier.height(48.dp).testTag("onboarding_sign_out_button"),
            ) {
              Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Sign Out")
              Spacer(Modifier.width(6.dp))
              Text("Sign Out")
            }
          }
        }
      }

      // Pending Invitations Card
      item {
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          shape = MaterialTheme.shapes.large,
          modifier = Modifier
            .widthIn(max = 640.dp)
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large),
        ) {
          Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(16.dp),
          ) {
            Row(
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.MarkEmailRead, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text("Pending Invitations (${pendingInvitations.size})", style = MaterialTheme.typography.titleMedium)
              }
              TextButton(
                onClick = onRefreshInvitations,
                enabled = !isBusy,
                modifier = Modifier.height(48.dp).testTag("refresh_workspace_button"),
              ) {
                Icon(Icons.Default.Refresh, contentDescription = "Refresh invitations")
                Spacer(Modifier.width(4.dp))
                Text("Refresh")
              }
            }
            if (pendingInvitations.isEmpty()) {
              Text(
                text = "No pending organization invitations found for ${profile.email}. Ask an organization admin to invite your email, or create your own organization below.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }

      items(pendingInvitations, key = { it.invitationId.ifBlank { it.id } }) { inv ->
        Card(
          colors = CardDefaults.cardColors(containerColor = StatusInfoContainer.copy(alpha = 0.4f)),
          shape = MaterialTheme.shapes.medium,
          modifier = Modifier
            .widthIn(max = 640.dp)
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), MaterialTheme.shapes.medium),
        ) {
          Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(16.dp),
          ) {
            Text(
              text = inv.organizationName.ifBlank { inv.organizationId },
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.SemiBold,
            )
            Text(
              text = "Role: ${inv.tenantRoleEnum.label} • Dept: ${inv.department.ifBlank { "Operations" }} • Invited by ${inv.invitedByName.ifBlank { "Admin" }}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
              onClick = { onAcceptInvitation(inv) },
              enabled = !isBusy,
              modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("accept_invite_${inv.invitationId.ifBlank { inv.id }}"),
            ) {
              Text("Accept & Join Organization")
            }
          }
        }
      }

      // Create New Organization Card
      item {
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          shape = MaterialTheme.shapes.large,
          modifier = Modifier
            .widthIn(max = 640.dp)
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large),
        ) {
          Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(16.dp),
          ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(Icons.Default.AddBusiness, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
              Spacer(Modifier.width(8.dp))
              Text("Create New Organization", style = MaterialTheme.typography.titleMedium)
            }
            Text(
              text = "Launch an isolated multi-tenant workspace for your company, departments, teams, and WhatsApp notifications.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
              value = orgName,
              onValueChange = { orgName = it },
              label = { Text("Organization / Company Name *") },
              placeholder = { Text("e.g., Acme Operations Pvt Ltd") },
              singleLine = true,
              enabled = !isBusy,
              modifier = Modifier.fillMaxWidth().testTag("onboarding_org_name_input"),
            )
            OutlinedTextField(
              value = ownerName,
              onValueChange = { ownerName = it },
              label = { Text("Your Full Name *") },
              singleLine = true,
              enabled = !isBusy,
              modifier = Modifier.fillMaxWidth().testTag("onboarding_owner_name_input"),
            )
            OutlinedTextField(
              value = whatsappNumber,
              onValueChange = { whatsappNumber = it },
              label = { Text("Your WhatsApp E.164 (optional)") },
              placeholder = { Text("+919876543210") },
              singleLine = true,
              enabled = !isBusy,
              modifier = Modifier.fillMaxWidth().testTag("onboarding_whatsapp_input"),
            )
            if (formError != null) {
              Text(
                text = formError!!,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
              )
            }
            Button(
              onClick = {
                val cleanOrg = orgName.trim()
                val normalizedWa = PhoneFormatUtils.normalizeToE164(whatsappNumber)
                when {
                  cleanOrg.length < 2 -> formError = "Organization name must be at least 2 characters."
                  ownerName.trim().isEmpty() -> formError = "Your full name is required."
                  !PhoneFormatUtils.isValidE164OrEmpty(normalizedWa) ->
                    formError = "Enter a valid E.164 WhatsApp number (e.g., +919876543210)."
                  else -> {
                    formError = null
                    onCreateOrganization(cleanOrg, ownerName.trim(), normalizedWa)
                  }
                }
              },
              enabled = !isBusy,
              modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("create_organization_button"),
            ) {
              if (isBusy) {
                CircularProgressIndicator(
                  modifier = Modifier.size(18.dp),
                  color = MaterialTheme.colorScheme.onPrimary,
                  strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(8.dp))
                Text("Creating Workspace...")
              } else {
                Text("Create Workspace")
              }
            }
          }
        }
      }
    }
  }
}

@Composable
fun OrganizationSwitcherDialog(
  organizations: List<Organization>,
  memberships: List<OrganizationMembership>,
  activeOrganizationId: String,
  profile: UserProfile,
  isBusy: Boolean,
  onSelectOrganization: (String) -> Unit,
  onCreateOrganization: (orgName: String, ownerName: String, whatsappNumber: String) -> Unit,
  onDismiss: () -> Unit,
) {
  var showCreateForm by remember { mutableStateOf(false) }
  var newOrgName by remember { mutableStateOf("") }
  var ownerName by remember(profile.name) { mutableStateOf(profile.name) }
  var waNumber by remember(profile.whatsappNumber) { mutableStateOf(profile.whatsappNumber) }
  var errorText by remember { mutableStateOf<String?>(null) }

  AlertDialog(
    onDismissRequest = { if (!isBusy) onDismiss() },
    title = {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.Apartment, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Text(if (showCreateForm) "New Organization" else "Switch Organization")
      }
    },
    text = {
      Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.verticalScroll(rememberScrollState()),
      ) {
        if (!showCreateForm) {
          if (organizations.isEmpty()) {
            Text(
              text = "No active organization workspaces loaded yet.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          } else {
            organizations.forEach { org ->
              val orgId = org.organizationId.ifBlank { org.id }
              val mem = memberships.firstOrNull { it.organizationId == orgId }
              val isSelected = orgId == activeOrganizationId
              Surface(
                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                  .fillMaxWidth()
                  .border(
                    width = 1.dp,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    shape = MaterialTheme.shapes.medium,
                  )
                  .clickable(enabled = !isBusy) {
                    onSelectOrganization(orgId)
                    onDismiss()
                  }
                  .testTag("switch_org_item_$orgId"),
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                  modifier = Modifier.padding(12.dp),
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = org.name.ifBlank { orgId },
                      style = MaterialTheme.typography.titleSmall,
                      fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                      text = "${mem?.tenantRoleEnum?.label ?: "Member"} • ${org.planTier}",
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                  if (isSelected) {
                    Icon(Icons.Default.CheckCircle, contentDescription = "Active", tint = StatusSuccess)
                  }
                }
              }
            }
          }
          HorizontalDivider()
          OutlinedButton(
            onClick = { showCreateForm = true },
            enabled = !isBusy,
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("switcher_new_org_button"),
          ) {
            Icon(Icons.Default.AddBusiness, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Create Another Organization")
          }
        } else {
          OutlinedTextField(
            value = newOrgName,
            onValueChange = { newOrgName = it },
            label = { Text("Organization Name *") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("dialog_create_org_name"),
          )
          OutlinedTextField(
            value = ownerName,
            onValueChange = { ownerName = it },
            label = { Text("Owner Name *") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          OutlinedTextField(
            value = waNumber,
            onValueChange = { waNumber = it },
            label = { Text("WhatsApp E.164 (optional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          if (errorText != null) {
            Text(errorText!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
          }
        }
      }
    },
    confirmButton = {
      if (showCreateForm) {
        Button(
          onClick = {
            val cleanOrg = newOrgName.trim()
            val normalizedWa = PhoneFormatUtils.normalizeToE164(waNumber)
            when {
              cleanOrg.length < 2 -> errorText = "Organization name must be at least 2 characters."
              ownerName.trim().isEmpty() -> errorText = "Owner name is required."
              !PhoneFormatUtils.isValidE164OrEmpty(normalizedWa) ->
                errorText = "Enter valid E.164 WhatsApp number (e.g., +919876543210)."
              else -> {
                errorText = null
                onCreateOrganization(cleanOrg, ownerName.trim(), normalizedWa)
                onDismiss()
              }
            }
          },
          enabled = !isBusy,
          modifier = Modifier.testTag("dialog_create_org_confirm"),
        ) { Text("Create") }
      }
    },
    dismissButton = {
      TextButton(
        onClick = {
          if (showCreateForm) showCreateForm = false else onDismiss()
        },
        enabled = !isBusy,
      ) { Text(if (showCreateForm) "Back" else "Close") }
    },
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InviteMemberDialog(
  organizationName: String,
  departments: List<String>,
  isBusy: Boolean,
  onSendInvite: (email: String, name: String, whatsappNumber: String, role: TenantRole, department: String) -> Unit,
  onDismiss: () -> Unit,
) {
  var email by remember { mutableStateOf("") }
  var name by remember { mutableStateOf("") }
  var whatsapp by remember { mutableStateOf("+91") }
  var selectedRole by remember { mutableStateOf(TenantRole.EMPLOYEE) }
  var selectedDept by remember(departments) { mutableStateOf(departments.firstOrNull() ?: "Operations") }
  var errorText by remember { mutableStateOf<String?>(null) }

  val assignableRoles = remember {
    listOf(
      TenantRole.ORGANIZATION_ADMIN,
      TenantRole.DEPARTMENT_HEAD,
      TenantRole.MANAGER,
      TenantRole.EMPLOYEE,
    )
  }

  AlertDialog(
    onDismissRequest = { if (!isBusy) onDismiss() },
    title = {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.GroupAdd, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Text("Invite to $organizationName")
      }
    },
    text = {
      Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.verticalScroll(rememberScrollState()),
      ) {
        OutlinedTextField(
          value = name,
          onValueChange = { name = it },
          label = { Text("Member Full Name *") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("invite_name_input"),
        )
        OutlinedTextField(
          value = email,
          onValueChange = { email = it },
          label = { Text("Email Address *") },
          placeholder = { Text("colleague@company.com") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("invite_email_input"),
        )
        OutlinedTextField(
          value = whatsapp,
          onValueChange = { whatsapp = it },
          label = { Text("WhatsApp E.164 (optional)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("invite_whatsapp_input"),
        )

        Text("Role", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          assignableRoles.forEach { role ->
            FilterChip(
              selected = selectedRole == role,
              onClick = { selectedRole = role },
              label = { Text(role.label) },
            )
          }
        }

        Text("Department", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          departments.forEach { dept ->
            FilterChip(
              selected = selectedDept == dept,
              onClick = { selectedDept = dept },
              label = { Text(dept) },
            )
          }
        }

        if (errorText != null) {
          Text(errorText!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          val cleanEmail = email.trim().lowercase()
          val normalizedWa = PhoneFormatUtils.normalizeToE164(whatsapp)
          when {
            name.trim().isEmpty() -> errorText = "Name is required."
            !cleanEmail.contains("@") -> errorText = "Enter a valid email address."
            !PhoneFormatUtils.isValidE164OrEmpty(normalizedWa) ->
              errorText = "Enter valid E.164 WhatsApp number (e.g., +919876543210)."
            else -> {
              errorText = null
              onSendInvite(cleanEmail, name.trim(), normalizedWa, selectedRole, selectedDept)
            }
          }
        },
        enabled = !isBusy,
        modifier = Modifier.testTag("send_invitation_button"),
      ) { Text("Send Invite") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, enabled = !isBusy) { Text("Cancel") }
    },
  )
}
