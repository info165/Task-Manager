package com.example.ui.screens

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.Team
import com.example.model.UserProfile
import com.example.model.UserRole
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.SearchFieldBar

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TeamsScreen(
  teams: List<Team>,
  users: List<UserProfile>,
  departments: List<String>,
  effectiveRole: UserRole,
  isBusy: Boolean,
  onSaveTeam: (
    existingId: String?,
    name: String,
    department: String,
    leader: UserProfile,
    members: List<UserProfile>,
    onDone: () -> Unit,
  ) -> Unit,
  modifier: Modifier = Modifier,
) {
  var searchQuery by remember { mutableStateOf("") }
  var editingTeam by remember { mutableStateOf<Team?>(null) }
  var showEditor by remember { mutableStateOf(false) }

  val filteredTeams = remember(teams, searchQuery) {
    val q = searchQuery.trim().lowercase()
    if (q.isEmpty()) teams
    else teams.filter {
      it.name.lowercase().contains(q) ||
        it.department.lowercase().contains(q) ||
        it.leaderName.lowercase().contains(q)
    }
  }

  Scaffold(
    containerColor = MaterialTheme.colorScheme.background,
    floatingActionButton = {
      if (effectiveRole == UserRole.ADMIN || effectiveRole == UserRole.MANAGER) {
        FloatingActionButton(
          onClick = {
            editingTeam = null
            showEditor = true
          },
          containerColor = MaterialTheme.colorScheme.primary,
          contentColor = MaterialTheme.colorScheme.onPrimary,
          modifier = Modifier.testTag("teams_fab_create"),
        ) {
          Icon(Icons.Default.Add, contentDescription = "Create Team")
        }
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
        modifier = Modifier
          .widthIn(max = 760.dp)
          .fillMaxWidth()
          .padding(horizontal = 16.dp, vertical = 12.dp),
      ) {
        Text("Teams (${filteredTeams.size})", style = MaterialTheme.typography.headlineSmall)
        SearchFieldBar(
          query = searchQuery,
          onQueryChange = { searchQuery = it },
          placeholder = "Search teams, departments, leaders...",
          testTag = "teams_search_field",
        )
      }

      LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 92.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxSize(),
      ) {
        if (filteredTeams.isEmpty()) {
          item {
            Box(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
              EmptyStateCard(
                title = "No teams created yet",
                subtitle = "Group employees under a team leader for quick team-wide task assignments.",
              )
            }
          }
        } else {
          items(filteredTeams, key = { it.id }) { team ->
            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
              shape = MaterialTheme.shapes.medium,
              modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
            ) {
              Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(team.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                      text = "${team.department} • Leader: ${team.leaderName.ifBlank { "Unassigned" }}",
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.primary,
                    )
                  }
                  if (effectiveRole == UserRole.ADMIN || effectiveRole == UserRole.MANAGER) {
                    IconButton(
                      onClick = {
                        editingTeam = team
                        showEditor = true
                      },
                    ) {
                      Icon(Icons.Default.Edit, contentDescription = "Edit Team")
                    }
                  }
                }

                Text(
                  text = "Members (${team.memberNames.size})",
                  style = MaterialTheme.typography.labelLarge,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (team.memberNames.isEmpty()) {
                  Text("No members assigned yet", style = MaterialTheme.typography.bodySmall)
                } else {
                  FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    team.memberNames.forEach { memberName ->
                      AssistChip(onClick = {}, label = { Text(memberName) })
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

  if (showEditor) {
    TeamEditorDialog(
      initial = editingTeam,
      users = users.filter { it.active },
      departments = departments,
      isBusy = isBusy,
      onDismiss = { showEditor = false },
      onSave = { name, dept, leader, members ->
        onSaveTeam(editingTeam?.id, name, dept, leader, members) {
          showEditor = false
        }
      },
    )
  }
}

@Composable
private fun TeamEditorDialog(
  initial: Team?,
  users: List<UserProfile>,
  departments: List<String>,
  isBusy: Boolean,
  onDismiss: () -> Unit,
  onSave: (String, String, UserProfile, List<UserProfile>) -> Unit,
) {
  var name by remember { mutableStateOf(initial?.name ?: "") }
  var dept by remember { mutableStateOf(initial?.department?.ifBlank { null } ?: (departments.firstOrNull() ?: "Operations")) }
  var deptMenuOpen by remember { mutableStateOf(false) }

  val leaderCandidates = remember(users) {
    users.filter { it.roleEnum == UserRole.ADMIN || it.roleEnum == UserRole.MANAGER }.ifEmpty { users }
  }
  var selectedLeader by remember {
    mutableStateOf(
      leaderCandidates.firstOrNull { (it.userId.ifBlank { it.id }) == initial?.leaderId }
        ?: leaderCandidates.firstOrNull()
    )
  }
  var leaderMenuOpen by remember { mutableStateOf(false) }

  val selectedMemberIds = remember {
    mutableStateListOf<String>().apply { addAll(initial?.memberIds ?: emptyList()) }
  }
  var errorText by remember { mutableStateOf<String?>(null) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(if (initial == null) "Create Team" else "Edit Team") },
    text = {
      Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.verticalScroll(rememberScrollState()),
      ) {
        OutlinedTextField(
          value = name,
          onValueChange = { name = it },
          label = { Text("Team Name *") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("team_name_input"),
        )

        Box(modifier = Modifier.fillMaxWidth()) {
          OutlinedTextField(
            value = dept,
            onValueChange = {},
            readOnly = true,
            label = { Text("Department") },
            trailingIcon = { TextButton(onClick = { deptMenuOpen = true }) { Text("Pick") } },
            modifier = Modifier.fillMaxWidth(),
          )
          DropdownMenu(expanded = deptMenuOpen, onDismissRequest = { deptMenuOpen = false }) {
            departments.forEach { d ->
              DropdownMenuItem(
                text = { Text(d) },
                onClick = {
                  dept = d
                  deptMenuOpen = false
                },
              )
            }
          }
        }

        Box(modifier = Modifier.fillMaxWidth()) {
          OutlinedTextField(
            value = selectedLeader?.name ?: "Select Team Leader",
            onValueChange = {},
            readOnly = true,
            label = { Text("Team Leader *") },
            trailingIcon = { TextButton(onClick = { leaderMenuOpen = true }) { Text("Pick") } },
            modifier = Modifier.fillMaxWidth(),
          )
          DropdownMenu(expanded = leaderMenuOpen, onDismissRequest = { leaderMenuOpen = false }) {
            leaderCandidates.forEach { leader ->
              DropdownMenuItem(
                text = { Text("${leader.name} (${leader.roleEnum.label})") },
                onClick = {
                  selectedLeader = leader
                  leaderMenuOpen = false
                },
              )
            }
          }
        }

        Text("Team Members (${selectedMemberIds.size} selected)", style = MaterialTheme.typography.titleSmall)
        users.forEach { u ->
          val uid = u.userId.ifBlank { u.id }
          val checked = selectedMemberIds.contains(uid)
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
              .fillMaxWidth()
              .clickable {
                if (checked) selectedMemberIds.remove(uid) else selectedMemberIds.add(uid)
              },
          ) {
            Checkbox(
              checked = checked,
              onCheckedChange = { isChecked ->
                if (isChecked) {
                  if (!selectedMemberIds.contains(uid)) selectedMemberIds.add(uid)
                } else {
                  selectedMemberIds.remove(uid)
                }
              },
            )
            Column(modifier = Modifier.weight(1f)) {
              Text(u.name, style = MaterialTheme.typography.bodyMedium)
              Text(u.department, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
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
          val leader = selectedLeader
          when {
            name.isBlank() -> errorText = "Team name is required."
            leader == null -> errorText = "Select a team leader."
            else -> {
              val members = users.filter { selectedMemberIds.contains(it.userId.ifBlank { it.id }) }
              onSave(name, dept, leader, members)
            }
          }
        },
        enabled = !isBusy,
        modifier = Modifier.testTag("save_team_button"),
      ) { Text(if (isBusy) "Saving..." else "Save Team") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    },
  )
}
