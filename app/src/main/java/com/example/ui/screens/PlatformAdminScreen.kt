package com.example.ui.screens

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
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
import com.example.model.OrgType
import com.example.model.PlatformOrganizationSummary
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.SearchFieldBar
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusDangerContainer
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusSuccessContainer

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlatformAdminScreen(
  organizations: List<PlatformOrganizationSummary>,
  isBusy: Boolean,
  onNavigateBack: () -> Unit,
  onRefreshOrganizations: () -> Unit,
  onCreateOrganization: (
    name: String,
    orgType: OrgType,
    hierarchyTemplate: String,
    logoUrl: String,
    adminEmail: String,
    adminName: String,
    planTier: String,
    maxEmployees: Int,
    whatsappEnabled: Boolean,
    voiceAiEnabled: Boolean,
    onDone: () -> Unit,
  ) -> Unit,
  onUpdateOrganization: (
    orgId: String,
    status: String?,
    planTier: String?,
    maxEmployees: Int?,
    whatsappEnabled: Boolean?,
    voiceAiEnabled: Boolean?,
  ) -> Unit,
  modifier: Modifier = Modifier,
) {
  LaunchedEffect(Unit) {
    onRefreshOrganizations()
  }

  var searchQuery by remember { mutableStateOf("") }
  var showCreateDialog by remember { mutableStateOf(false) }

  val filteredOrgs = remember(organizations, searchQuery) {
    val q = searchQuery.trim().lowercase()
    if (q.isEmpty()) organizations
    else organizations.filter {
      it.name.lowercase().contains(q) ||
        it.organizationId.lowercase().contains(q) ||
        it.orgType.lowercase().contains(q) ||
        it.planTier.lowercase().contains(q)
    }
  }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text("Customer Organisations") },
        navigationIcon = {
          IconButton(onClick = onNavigateBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
          }
        },
        actions = {
          IconButton(onClick = onRefreshOrganizations) {
            Icon(Icons.Default.Refresh, contentDescription = "Refresh customer organisations")
          }
        },
      )
    },
    floatingActionButton = {
      FloatingActionButton(
        onClick = { showCreateDialog = true },
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        modifier = Modifier.testTag("platform_create_org_fab"),
      ) {
        Icon(Icons.Default.Add, contentDescription = "Create Customer Organisation")
      }
    },
    modifier = modifier.fillMaxSize(),
  ) { innerPadding ->
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      modifier = Modifier.fillMaxSize().padding(innerPadding),
    ) {
      Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.widthIn(max = 780.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
      ) {
        Text(
          text = "Platform Super Admin • ${filteredOrgs.size} Tenant(s)",
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.primary,
        )
        SearchFieldBar(
          query = searchQuery,
          onQueryChange = { searchQuery = it },
          placeholder = "Search organisation, tenant ID, sector, plan...",
          testTag = "platform_orgs_search",
        )
      }

      LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 92.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxSize(),
      ) {
        if (filteredOrgs.isEmpty()) {
          item {
            Box(modifier = Modifier.widthIn(max = 780.dp).fillMaxWidth()) {
              EmptyStateCard(
                title = "No customer organisations loaded",
                subtitle = "Create a new multi-tenant client or tap refresh.",
              )
            }
          }
        } else {
          items(filteredOrgs, key = { it.organizationId }) { org ->
            val isActive = org.status.equals("ACTIVE", ignoreCase = true)
            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
              shape = MaterialTheme.shapes.medium,
              modifier = Modifier.widthIn(max = 780.dp).fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
            ) {
              Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Business, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Column {
                      Text(org.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                      Text("${org.organizationId} • ${OrgType.fromRaw(org.orgType).label}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                  }
                  Surface(
                    color = if (isActive) StatusSuccessContainer else StatusDangerContainer,
                    shape = MaterialTheme.shapes.extraSmall,
                  ) {
                    Text(
                      text = org.status,
                      color = if (isActive) StatusSuccess else StatusDanger,
                      style = MaterialTheme.typography.labelSmall,
                      fontWeight = FontWeight.Bold,
                      modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                  }
                }

                Text(
                  text = "Plan: ${org.planTier} • Staff: ${org.employeeCount} / ${org.maxEmployees} • Onboarding: ${if (org.onboardingCompleted) "Completed" else "Step ${org.onboardingStep}/9"}",
                  style = MaterialTheme.typography.bodySmall,
                )
                Text(
                  text = "WhatsApp Status: ${org.whatsappConnectionStatus} • Template: ${org.hierarchyTemplate.ifBlank { "Custom" }}",
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                  FilterChip(
                    selected = org.whatsappEnabled,
                    onClick = { onUpdateOrganization(org.organizationId, null, null, null, !org.whatsappEnabled, null) },
                    label = { Text(if (org.whatsappEnabled) "WhatsApp ON" else "WhatsApp OFF") },
                  )
                  FilterChip(
                    selected = org.voiceAiEnabled,
                    onClick = { onUpdateOrganization(org.organizationId, null, null, null, null, !org.voiceAiEnabled) },
                    label = { Text(if (org.voiceAiEnabled) "Voice AI ON" else "Voice AI OFF") },
                  )
                  OutlinedButton(
                    onClick = {
                      onUpdateOrganization(
                        org.organizationId,
                        if (isActive) "SUSPENDED" else "ACTIVE",
                        null, null, null, null,
                      )
                    },
                    enabled = !isBusy,
                  ) { Text(if (isActive) "Suspend" else "Activate") }
                }
              }
            }
          }
        }
      }
    }
  }

  if (showCreateDialog) {
    var name by remember { mutableStateOf("") }
    var orgType by remember { mutableStateOf(OrgType.CORPORATE) }
    var templateId by remember { mutableStateOf("CORPORATE_MULTI_BRANCH") }
    var logoUrl by remember { mutableStateOf("") }
    var adminEmail by remember { mutableStateOf("") }
    var adminName by remember { mutableStateOf("") }
    var planTier by remember { mutableStateOf("ENTERPRISE") }
    var maxEmployeesText by remember { mutableStateOf("500") }
    var waEnabled by remember { mutableStateOf(true) }
    var voiceEnabled by remember { mutableStateOf(true) }
    var typeMenu by remember { mutableStateOf(false) }

    AlertDialog(
      onDismissRequest = { showCreateDialog = false },
      title = { Text("Create Customer Organisation") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
          OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Organisation Name *") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("platform_org_name_input"))
          Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
              value = orgType.label,
              onValueChange = {},
              readOnly = true,
              label = { Text("Sector / Type") },
              trailingIcon = { TextButton(onClick = { typeMenu = true }) { Text("Pick") } },
              modifier = Modifier.fillMaxWidth(),
            )
            DropdownMenu(expanded = typeMenu, onDismissRequest = { typeMenu = false }) {
              OrgType.entries.forEach { t ->
                DropdownMenuItem(
                  text = { Text(t.label) },
                  onClick = {
                    orgType = t
                    templateId = when (t) {
                      OrgType.RAILWAY_GOVERNMENT -> "RAILWAY_ZONAL"
                      OrgType.MANUFACTURING -> "MANUFACTURING_PLANTS"
                      OrgType.EDUCATION -> "EDUCATION_GROUP"
                      OrgType.SERVICES -> "SERVICES_NETWORK"
                      else -> "CORPORATE_MULTI_BRANCH"
                    }
                    typeMenu = false
                  },
                )
              }
            }
          }
          OutlinedTextField(value = adminName, onValueChange = { adminName = it }, label = { Text("Primary Admin Name *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
          OutlinedTextField(value = adminEmail, onValueChange = { adminEmail = it }, label = { Text("Primary Admin Email *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
          OutlinedTextField(value = logoUrl, onValueChange = { logoUrl = it }, label = { Text("Logo URL (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
          OutlinedTextField(value = planTier, onValueChange = { planTier = it }, label = { Text("Plan Tier") }, singleLine = true, modifier = Modifier.fillMaxWidth())
          OutlinedTextField(value = maxEmployeesText, onValueChange = { s -> maxEmployeesText = s.filter { it.isDigit() } }, label = { Text("Max Employees") }, singleLine = true, modifier = Modifier.fillMaxWidth())
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text("WhatsApp Feature Enabled", modifier = Modifier.weight(1f))
            Switch(checked = waEnabled, onCheckedChange = { waEnabled = it })
          }
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Voice AI Enabled", modifier = Modifier.weight(1f))
            Switch(checked = voiceEnabled, onCheckedChange = { voiceEnabled = it })
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            if (name.isNotBlank() && adminEmail.isNotBlank()) {
              onCreateOrganization(
                name.trim(),
                orgType,
                templateId,
                logoUrl.trim(),
                adminEmail.trim(),
                adminName.trim().ifBlank { "Admin" },
                planTier.trim().ifBlank { "ENTERPRISE" },
                maxEmployeesText.toIntOrNull() ?: 500,
                waEnabled,
                voiceEnabled,
              ) { showCreateDialog = false }
            }
          },
          enabled = !isBusy && name.isNotBlank() && adminEmail.isNotBlank(),
          modifier = Modifier.testTag("platform_confirm_create_org_btn"),
        ) { Text("Create Client") }
      },
      dismissButton = { TextButton(onClick = { showCreateDialog = false }) { Text("Cancel") } },
    )
  }
}
