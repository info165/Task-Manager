package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.IntegrationSettingsDoc
import com.example.model.OnboardingProgress
import com.example.model.OrgType
import com.example.model.OrgUnit
import com.example.model.Organization
import com.example.model.WhatsappConfig

private val ONBOARDING_STEPS = listOf(
  1 to "Organisation Details",
  2 to "Organisation Type",
  3 to "Hierarchy Template",
  4 to "Departments & Units",
  5 to "Admin Invitation (Optional)",
  6 to "Bulk Employee Import (Optional)",
  7 to "WhatsApp Cloud API (Optional)",
  8 to "Assignment Rules (Optional)",
  9 to "Launch Workspace",
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun OnboardingWizardScreen(
  organization: Organization?,
  orgUnits: List<OrgUnit>,
  departments: List<String>,
  whatsappConfig: WhatsappConfig,
  integrationSettings: IntegrationSettingsDoc,
  isBusy: Boolean,
  onSaveOnboarding: (OnboardingProgress, OrgType?, String?, String?, () -> Unit) -> Unit,
  onApplyHierarchyTemplate: (String) -> Unit,
  onSaveAutomationSettings: (Boolean, Boolean) -> Unit,
  onOpenHierarchy: () -> Unit,
  onOpenEmployees: () -> Unit,
  onOpenInviteMember: () -> Unit,
  onOpenWhatsappSettings: () -> Unit,
  onNavigateBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val initial = organization?.onboardingProgress ?: OnboardingProgress()
  var currentStep by remember(initial.currentStep) {
    mutableIntStateOf(initial.currentStep.coerceIn(1, 9))
  }
  val completedSteps = remember(initial.completedSteps) {
    mutableStateListOf<Int>().apply { addAll(initial.completedSteps) }
  }
  val skippedSteps = remember(initial.skippedSteps) {
    mutableStateListOf<Int>().apply { addAll(initial.skippedSteps) }
  }

  var orgName by remember(organization?.name) { mutableStateOf(organization?.name.orEmpty()) }
  var logoUrl by remember(organization?.logoUrl) { mutableStateOf(organization?.logoUrl.orEmpty()) }
  var selectedOrgType by remember(organization?.orgType) {
    mutableStateOf(organization?.orgTypeEnum ?: OrgType.CORPORATE)
  }
  var selectedTemplateId by remember(organization?.hierarchyTemplate, selectedOrgType) {
    mutableStateOf(
      organization?.hierarchyTemplate?.takeIf { it.isNotBlank() } ?: when (selectedOrgType) {
        OrgType.RAILWAY_GOVERNMENT -> "RAILWAY_ZONAL"
        OrgType.MANUFACTURING -> "MANUFACTURING_PLANTS"
        OrgType.EDUCATION -> "EDUCATION_GROUP"
        OrgType.SERVICES -> "SERVICES_NETWORK"
        else -> "CORPORATE_MULTI_BRANCH"
      },
    )
  }
  var autoAssignMode by remember(integrationSettings.autoAssignMode) {
    mutableStateOf(integrationSettings.autoAssignMode)
  }
  var requireVerification by remember(integrationSettings.requireManagerVerificationForCompletion) {
    mutableStateOf(integrationSettings.requireManagerVerificationForCompletion)
  }

  BackHandler {
    if (currentStep > 1) currentStep -= 1 else onNavigateBack()
  }

  fun persistStep(nextStep: Int, markCompleted: Boolean, markSkipped: Boolean, isDone: Boolean = false) {
    if (markCompleted && !completedSteps.contains(currentStep)) completedSteps.add(currentStep)
    if (markSkipped && !skippedSteps.contains(currentStep)) skippedSteps.add(currentStep)
    val progress = OnboardingProgress(
      currentStep = nextStep.coerceIn(1, 9),
      completedSteps = completedSteps.toList().distinct().sorted(),
      skippedSteps = skippedSteps.toList().distinct().sorted(),
      isCompleted = isDone,
    )
    onSaveOnboarding(progress, selectedOrgType, logoUrl.trim(), orgName.trim()) {
      if (isDone) onNavigateBack()
      else currentStep = nextStep.coerceIn(1, 9)
    }
  }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text("Enterprise Setup Wizard ($currentStep / 9)") },
        navigationIcon = {
          IconButton(onClick = { if (currentStep > 1) currentStep -= 1 else onNavigateBack() }) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
          }
        },
      )
    },
    modifier = modifier.fillMaxSize(),
  ) { innerPadding ->
    Box(contentAlignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize().padding(innerPadding)) {
      Column(
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.widthIn(max = 760.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
      ) {
        LinearProgressIndicator(progress = { currentStep / 9f }, modifier = Modifier.fillMaxWidth().height(8.dp))
        Text(
          text = ONBOARDING_STEPS.firstOrNull { it.first == currentStep }?.second ?: "Setup",
          style = MaterialTheme.typography.headlineSmall,
        )

        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          shape = MaterialTheme.shapes.large,
          modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (currentStep) {
              1 -> {
                OutlinedTextField(
                  value = orgName,
                  onValueChange = { orgName = it },
                  label = { Text("Organisation Display Name *") },
                  singleLine = true,
                  modifier = Modifier.fillMaxWidth().testTag("wizard_org_name_input"),
                )
                OutlinedTextField(
                  value = logoUrl,
                  onValueChange = { logoUrl = it },
                  label = { Text("Organisation Logo URL (optional)") },
                  placeholder = { Text("https://example.com/logo.png") },
                  singleLine = true,
                  modifier = Modifier.fillMaxWidth(),
                )
              }

              2 -> {
                Text("Select the sector profile that matches your organisation:", style = MaterialTheme.typography.bodyMedium)
                OrgType.entries.forEach { type ->
                  Surface(
                    color = if (selectedOrgType == type) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth().clickable { selectedOrgType = type },
                  ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) {
                      RadioButton(selected = selectedOrgType == type, onClick = { selectedOrgType = type })
                      Text(type.label, style = MaterialTheme.typography.bodyMedium)
                    }
                  }
                }
              }

              3 -> {
                Text("Choose a hierarchy template to structure Zones, Divisions, Plants, Campuses, or Branches:", style = MaterialTheme.typography.bodyMedium)
                listOf(
                  "RAILWAY_ZONAL" to "Indian Railways (Zone -> Division -> Station / Workshop)",
                  "CORPORATE_MULTI_BRANCH" to "Corporate Multi-Branch (HQ -> Region -> Branch)",
                  "MANUFACTURING_PLANTS" to "Manufacturing (HQ -> Plant -> Workshop -> Section)",
                  "EDUCATION_GROUP" to "Education Group (Group HQ -> Campus -> Faculty)",
                  "SERVICES_NETWORK" to "Field & Services (HQ -> City Cluster -> Depot)",
                ).forEach { (id, desc) ->
                  FilterChip(
                    selected = selectedTemplateId == id,
                    onClick = { selectedTemplateId = id },
                    label = { Text(desc) },
                  )
                }
                Button(
                  onClick = { onApplyHierarchyTemplate(selectedTemplateId) },
                  enabled = !isBusy,
                  modifier = Modifier.testTag("wizard_apply_template_btn"),
                ) { Text("Provision Selected Template Units") }
              }

              4 -> {
                Text("Configured Units: ${orgUnits.size} • Departments: ${departments.size}", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                  departments.take(12).forEach { d ->
                    FilterChip(selected = true, onClick = {}, label = { Text(d) })
                  }
                }
                OutlinedButton(onClick = onOpenHierarchy, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                  Text("Open Organisational Hierarchy Tree")
                }
              }

              5 -> {
                Text("Invite Zone Admins, Division Admins (DRM), Department Heads, or Organisation Admins:", style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = onOpenInviteMember, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                  Text("Invite Admin / Unit Head")
                }
              }

              6 -> {
                Text("Download CSV / XLSX spreadsheet templates or upload staff lists in bulk with automatic department/unit mapping:", style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = onOpenEmployees, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                  Text("Open Employees & Bulk Import")
                }
              }

              7 -> {
                Text("WhatsApp Backend URL: ${whatsappConfig.backendServiceUrl.ifBlank { "Not configured yet" }}", style = MaterialTheme.typography.bodyMedium)
                Text("Mode: ${whatsappConfig.mode} • Webhook: ${whatsappConfig.webhookStatus}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = onOpenWhatsappSettings, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                  Text("Configure WhatsApp Cloud API")
                }
              }

              8 -> {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text("AI Auto-Assign Mode", style = MaterialTheme.typography.titleSmall)
                    Text("Automatically assign voice-captured tasks when routing confidence is high.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                  }
                  Switch(checked = autoAssignMode, onCheckedChange = { autoAssignMode = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text("Require Manager Verification", style = MaterialTheme.typography.titleSmall)
                    Text("Tasks submitted by employees require supervisor approval before closing.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                  }
                  Switch(checked = requireVerification, onCheckedChange = { requireVerification = it })
                }
                OutlinedButton(
                  onClick = { onSaveAutomationSettings(autoAssignMode, requireVerification) },
                  enabled = !isBusy,
                ) { Text("Save Verification Rules") }
              }

              9 -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                  Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                  Spacer(Modifier.width(8.dp))
                  Text("Ready to launch ${orgName.ifBlank { "your organisation" }}!", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                Text("Units: ${orgUnits.size} • Departments: ${departments.size} • Template: $selectedTemplateId", style = MaterialTheme.typography.bodyMedium)
                Text("Completed steps: ${completedSteps.size}/9 • Skipped optional steps: ${skippedSteps.size}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              }
            }
          }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
          if (currentStep in 5..8) {
            TextButton(
              onClick = { persistStep(currentStep + 1, markCompleted = false, markSkipped = true) },
              enabled = !isBusy,
              modifier = Modifier.height(48.dp).testTag("wizard_skip_step_btn"),
            ) { Text("Skip Optional Step") }
          }
          Spacer(Modifier.weight(1f))
          if (currentStep < 9) {
            Button(
              onClick = { persistStep(currentStep + 1, markCompleted = true, markSkipped = false) },
              enabled = !isBusy && (currentStep != 1 || orgName.isNotBlank()),
              modifier = Modifier.height(48.dp).testTag("wizard_save_continue_btn"),
            ) { Text("Save & Continue") }
          } else {
            Button(
              onClick = { persistStep(9, markCompleted = true, markSkipped = false, isDone = true) },
              enabled = !isBusy,
              modifier = Modifier.height(48.dp).testTag("wizard_finish_btn"),
            ) { Text("Complete Onboarding") }
          }
        }
      }
    }
  }
}
