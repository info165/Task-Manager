package com.example.data

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.R
import com.example.model.AvailabilityStatus
import com.example.model.BulkEmployeeImportResult
import com.example.model.BulkEmployeeImportRow
import com.example.model.BulkEmployeeRowResult
import com.example.model.DepartmentMetricBreakdown
import com.example.model.DepartmentRecord
import com.example.model.EmployeeMetricBreakdown
import com.example.model.HierarchyAccessHelper
import com.example.model.IntegrationHealthReport
import com.example.model.IntegrationSettingsDoc
import com.example.model.OperationalReportSummary
import com.example.model.OrgUnit
import com.example.model.OrgUnitType
import com.example.model.PhoneFormatUtils
import com.example.model.RoutingRecommendation
import com.example.model.RoutingRule
import com.example.model.SpeechLanguageOption
import com.example.model.SyncStatus
import com.example.model.TaskAssignment
import com.example.model.TaskCreationOutcome
import com.example.model.TaskEvent
import com.example.model.TaskIdFormatter
import com.example.model.TaskItem
import com.example.model.TaskPriority
import com.example.model.TaskSorting
import com.example.model.TaskStatus
import com.example.model.Team
import com.example.model.TenantRole
import com.example.model.UnitMetricBreakdown
import com.example.model.UserProfile
import com.example.model.UserRole
import com.example.model.VoiceTaskDraftResult
import com.example.model.VoiceTaskExtraction
import com.example.model.WhatsappConfig
import com.example.model.WhatsappMessageLog
import com.example.model.WhatsappTestDispatchResult
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.snapshots
import com.google.firebase.storage.FirebaseStorage
import java.io.File
import java.util.Calendar
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class UnauthorizedAccountException(message: String) : Exception(message)

class FunscholarRepository(
  private val db: FirebaseFirestore,
  private val storage: FirebaseStorage = FirebaseStorage.getInstance(),
  private val auth: FirebaseAuth = Firebase.auth,
  private val whatsAppService: WhatsAppIntegrationService = MockWhatsAppService(),
  private val backendClient: BackendWhatsAppClient = BackendWhatsAppClient(),
  private val backendPreferencesStore: BackendPreferencesStore? = null,
) {
  constructor(context: Context) : this(
    db = FirebaseFirestore.getInstance(
      context.applicationContext.getString(R.string.firestore_database_id),
    ),
    backendPreferencesStore = BackendPreferencesStore(context.applicationContext),
  )

  private val _syncStatus = MutableStateFlow(SyncStatus.IDLE)
  val syncStatus: StateFlow<SyncStatus> = _syncStatus.asStateFlow()

  private val _lastPersistenceError = MutableStateFlow<String?>(null)
  val lastPersistenceError: StateFlow<String?> = _lastPersistenceError.asStateFlow()

  fun clearPersistenceError() {
    _lastPersistenceError.value = null
    if (_syncStatus.value == SyncStatus.FAILED) {
      _syncStatus.value = SyncStatus.IDLE
    }
  }

  private fun markSaving() {
    _syncStatus.value = SyncStatus.SAVING
    _lastPersistenceError.value = null
  }

  private fun markSaved() {
    _syncStatus.value = SyncStatus.SAVED
    _lastPersistenceError.value = null
  }

  private fun markFailed(error: Throwable) {
    _lastPersistenceError.value = error.localizedMessage ?: "Firestore save failed."
    _syncStatus.value = SyncStatus.FAILED
  }

  private fun onSnapshotMetadata(hasPendingWrites: Boolean) {
    if (hasPendingWrites) {
      _syncStatus.value = SyncStatus.PENDING_SYNCHRONISATION
    } else if (_syncStatus.value == SyncStatus.PENDING_SYNCHRONISATION) {
      _syncStatus.value = SyncStatus.SAVED
    }
  }

  fun observeDarkModeEnabled(): Flow<Boolean> =
    backendPreferencesStore?.configFlow?.map { it.darkModeEnabled } ?: flowOf(false)

  suspend fun setDarkModeEnabled(enabled: Boolean) {
    backendPreferencesStore?.setDarkModeEnabled(enabled)
  }

  val workspace: TenantWorkspaceRepository = TenantWorkspaceRepository(
    db = db,
    auth = auth,
    backendClient = backendClient,
    resolveBackendUrl = { overrideUrl -> resolveBackendUrl(backendUrlOverride = overrideUrl) },
    onPendingWrites = { hasPending -> onSnapshotMetadata(hasPending) },
  )

  private fun orgDoc(orgId: String) = db.collection(COL_ORGANIZATIONS).document(orgId)
  private fun orgCol(orgId: String, subcollection: String) = orgDoc(orgId).collection(subcollection)

  private data class BackendRuntimeConfig(
    val backendUrl: String,
    val idToken: String,
    val autoSendOnTaskAssign: Boolean,
  )

  private suspend fun resolveBackendUrl(
    backendUrlOverride: String? = null,
    remoteSnapshot: DocumentSnapshot? = null,
    organizationId: String? = null,
  ): String {
    val explicit = backendUrlOverride?.trim()?.trimEnd('/').orEmpty()
    if (explicit.isNotBlank()) return explicit
    val localPrefs = backendPreferencesStore?.getPreferences()
    if (!localPrefs?.storedBackendServiceUrl.isNullOrBlank()) {
      return localPrefs!!.storedBackendServiceUrl!!
    }
    val snap = remoteSnapshot ?: run {
      val orgSnap = if (!organizationId.isNullOrBlank()) {
        runCatching {
          orgCol(organizationId, SUB_WHATSAPP_CONNECTIONS).document(DOC_WHATSAPP_CONN_DEFAULT).get().await()
        }.getOrNull()
      } else {
        null
      }
      if (orgSnap != null && orgSnap.exists()) {
        orgSnap
      } else {
        runCatching {
          db.collection(COL_SYSTEM_SETTINGS).document(DOC_WHATSAPP_CONFIG).get().await()
        }.getOrNull()
      }
    }
    val remoteUrl = (snap?.getString("backendServiceUrl") ?: "").trim().trimEnd('/')
    if (remoteUrl.isNotBlank()) return remoteUrl
    return if (backendPreferencesStore != null) {
      BackendPreferencesStore.DEFAULT_CLOUD_RUN_BACKEND_URL
    } else {
      ""
    }
  }

  private suspend fun getBackendRuntimeConfig(organizationId: String? = null): BackendRuntimeConfig? {
    val user = auth.currentUser ?: return null
    val cfgSnap = if (!organizationId.isNullOrBlank()) {
      runCatching {
        orgCol(organizationId, SUB_WHATSAPP_CONNECTIONS).document(DOC_WHATSAPP_CONN_DEFAULT).get().await()
      }.getOrNull()?.takeIf { it.exists() }
        ?: runCatching {
          orgCol(organizationId, SUB_SETTINGS).document(DOC_WHATSAPP_CONFIG).get().await()
        }.getOrNull()?.takeIf { it.exists() }
    } else {
      runCatching {
        db.collection(COL_SYSTEM_SETTINGS).document(DOC_WHATSAPP_CONFIG).get().await()
      }.getOrNull()
    }
    val url = resolveBackendUrl(remoteSnapshot = cfgSnap, organizationId = organizationId)
    val localAuto = backendPreferencesStore?.getPreferences()?.autoSendOnTaskAssign
    val autoSend = localAuto ?: cfgSnap?.getBoolean("autoSendOnTaskAssign") ?: true
    if (url.isBlank()) {
      return BackendRuntimeConfig(backendUrl = "", idToken = "", autoSendOnTaskAssign = autoSend)
    }
    val token = user.getIdToken(false).await()?.token.orEmpty()
    return BackendRuntimeConfig(
      backendUrl = if (token.isNotBlank()) url else "",
      idToken = token,
      autoSendOnTaskAssign = autoSend,
    )
  }

  private fun requireUserId(): String {
    return auth.currentUser?.uid
      ?: throw IllegalStateException("User must be signed in before accessing Firestore.")
  }

  private fun isBootstrappedAdminUser(user: FirebaseUser? = auth.currentUser): Boolean {
    return user != null &&
      user.isEmailVerified &&
      user.email?.trim()?.equals(BOOTSTRAPPED_ADMIN_EMAIL, ignoreCase = true) == true
  }

  // --- PROFILE & AUTH INITIALIZATION ---

  fun observeCurrentUser(uid: String): Flow<UserProfile?> = flow {
    if (uid.isBlank()) {
      emit(null)
      return@flow
    }
    val docRef = db.collection(COL_USERS).document(uid)
    emitAll(
      docRef.snapshots(MetadataChanges.INCLUDE)
        .map { snapshot ->
          onSnapshotMetadata(snapshot.metadata.hasPendingWrites())
          if (!snapshot.exists()) null
          else snapshot.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        }
        .catch { error ->
          unwrapAndLog(error, OperationType.GET, docRef.path, uid)
          throw error
        },
    )
  }

  suspend fun ensureCurrentUserProfile(firebaseUser: FirebaseUser): Result<UserProfile> {
    val uid = firebaseUser.uid
    val email = (firebaseUser.email ?: "").trim().take(150)
    if (email.isBlank()) {
      return Result.failure(
        UnauthorizedAccountException("Account not authorised: Signed-in account has no email address."),
      )
    }
    val path = "$COL_USERS/$uid"
    return try {
      val docRef = db.collection(COL_USERS).document(uid)
      val snap = docRef.get().await()
      val isBootAdmin = isBootstrappedAdminUser(firebaseUser)

      if (snap.exists()) {
        val existing = snap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        if (existing != null) {
          if (!existing.active && !isBootAdmin) {
            return Result.failure(
              UnauthorizedAccountException(
                "Account not authorised: $email has been deactivated. Contact your administrator.",
              ),
            )
          }
          if (isBootAdmin) {
            if (existing.roleEnum != UserRole.ADMIN ||
              existing.tenantRoleEnum != TenantRole.ORGANIZATION_OWNER ||
              !existing.active ||
              existing.activeOrganizationId.isBlank()
            ) {
              val nextOrgId = existing.activeOrganizationId.ifBlank { DEFAULT_ORGANIZATION_ID }
              docRef.update(
                mapOf(
                  "role" to UserRole.ADMIN.name,
                  "tenantRole" to TenantRole.ORGANIZATION_OWNER.name,
                  "activeOrganizationId" to nextOrgId,
                  "organizationIds" to FieldValue.arrayUnion(DEFAULT_ORGANIZATION_ID),
                  "active" to true,
                  "updatedAt" to FieldValue.serverTimestamp(),
                ),
              ).await()
            }
            seedInitialSettingsIfMissing(uid)
            workspace.bootstrapFunscholarIfNeeded(firebaseUser)
            val refreshed = docRef.get().await()
              .toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
              ?: existing.copy(
                role = UserRole.ADMIN.name,
                tenantRole = TenantRole.ORGANIZATION_OWNER.name,
                activeOrganizationId = existing.activeOrganizationId.ifBlank { DEFAULT_ORGANIZATION_ID },
                active = true,
              )
            return Result.success(refreshed)
          }
          return Result.success(existing)
        }
      }

      if (isBootAdmin) {
        val displayName = (firebaseUser.displayName ?: "").ifBlank {
          email.substringBefore("@").replaceFirstChar { it.uppercase() }.ifBlank { "Administrator" }
        }.take(100)

        val payload = mapOf(
          "userId" to uid,
          "employeeCode" to "FS-${uid.take(6).uppercase()}",
          "name" to displayName,
          "email" to email.lowercase(),
          "mobileNumber" to "",
          "whatsappNumber" to "",
          "activeOrganizationId" to "",
          "organizationIds" to emptyList<String>(),
          "departmentId" to "dept_management",
          "department" to "Management",
          "designation" to "Administrator",
          "skills" to emptyList<String>(),
          "role" to UserRole.ADMIN.name,
          "tenantRole" to TenantRole.ORGANIZATION_OWNER.name,
          "reportingManagerId" to "",
          "reportingManagerName" to "",
          "managerUids" to emptyList<String>(),
          "teamIds" to emptyList<String>(),
          "active" to true,
          "availabilityStatus" to AvailabilityStatus.AVAILABLE.name,
          "currentOpenTaskCount" to 0,
          "preferredLanguage" to SpeechLanguageOption.EN_IN.code,
          "whatsappNotificationConsent" to true,
          "notificationsEnabled" to true,
          "createdBy" to uid,
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        )
        docRef.set(payload).await()
        seedInitialSettingsIfMissing(uid)
        workspace.bootstrapFunscholarIfNeeded(firebaseUser)

        val created = docRef.get().await()
          .toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
          ?: UserProfile(
            id = uid,
            userId = uid,
            name = displayName,
            email = email.lowercase(),
            activeOrganizationId = DEFAULT_ORGANIZATION_ID,
            organizationIds = listOf(DEFAULT_ORGANIZATION_ID),
            role = UserRole.ADMIN.name,
            tenantRole = TenantRole.ORGANIZATION_OWNER.name,
          )
        return Result.success(created)
      }

      if (email.equals(BOOTSTRAPPED_ADMIN_EMAIL, ignoreCase = true) && !firebaseUser.isEmailVerified) {
        return Result.failure(
          UnauthorizedAccountException(
            "Account not authorised: $email requires email verification in Firebase Authentication (or an existing users/$uid ADMIN document in Firestore).",
          ),
        )
      }

      // Check for an existing verified legacy pre-provisioned employee record
      val preProvisioned = if (firebaseUser.isEmailVerified) {
        runCatching {
          db.collection(COL_USERS)
            .whereEqualTo("email", email.lowercase())
            .limit(1)
            .get()
            .await()
        }.getOrNull()?.documents?.firstOrNull()
          ?.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
      } else {
        null
      }

      if (preProvisioned != null && !preProvisioned.active) {
        return Result.failure(
          UnauthorizedAccountException(
            "Account not authorised: $email has been deactivated. Contact your administrator.",
          ),
        )
      }

      // Self-create a compliant multi-tenant user record (EMPLOYEE baseline with empty orgs so
      // SaaS users can onboard cleanly by creating their own organization or accepting an invite).
      val displayName = (preProvisioned?.name ?: "").ifBlank {
        (firebaseUser.displayName ?: "").ifBlank {
          email.substringBefore("@").replaceFirstChar { it.uppercase() }.ifBlank { "Team Member" }
        }
      }.take(100)

      val payload = mapOf(
        "userId" to uid,
        "employeeCode" to (preProvisioned?.employeeCode?.ifBlank { null } ?: "FS-${uid.take(6).uppercase()}"),
        "name" to displayName,
        "email" to email.lowercase(),
        "mobileNumber" to (preProvisioned?.mobileNumber ?: ""),
        "whatsappNumber" to (preProvisioned?.whatsappNumber ?: ""),
        "activeOrganizationId" to "",
        "organizationIds" to emptyList<String>(),
        "departmentId" to (preProvisioned?.departmentId?.ifBlank { null } ?: "dept_operations"),
        "department" to (preProvisioned?.department?.ifBlank { null } ?: "Operations"),
        "designation" to (preProvisioned?.designation?.ifBlank { null } ?: "Team Member"),
        "skills" to (preProvisioned?.skills ?: emptyList<String>()),
        "role" to UserRole.EMPLOYEE.name,
        "tenantRole" to TenantRole.EMPLOYEE.name,
        "reportingManagerId" to (preProvisioned?.reportingManagerId ?: ""),
        "reportingManagerName" to (preProvisioned?.reportingManagerName ?: ""),
        "managerUids" to (preProvisioned?.managerUids ?: emptyList<String>()),
        "teamIds" to (preProvisioned?.teamIds ?: emptyList<String>()),
        "active" to true,
        "availabilityStatus" to (preProvisioned?.availabilityStatus ?: AvailabilityStatus.AVAILABLE.name),
        "currentOpenTaskCount" to (preProvisioned?.currentOpenTaskCount ?: 0),
        "preferredLanguage" to (preProvisioned?.preferredLanguage ?: SpeechLanguageOption.EN_IN.code),
        "whatsappNotificationConsent" to (preProvisioned?.whatsappNotificationConsent ?: true),
        "notificationsEnabled" to (preProvisioned?.notificationsEnabled ?: true),
        "createdBy" to uid,
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp(),
      )
      docRef.set(payload).await()

      val created = docRef.get().await()
        .toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        ?: UserProfile(
          id = uid,
          userId = uid,
          name = displayName,
          email = email.lowercase(),
          role = UserRole.EMPLOYEE.name,
          tenantRole = TenantRole.EMPLOYEE.name,
        )
      Result.success(created)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, path)
      Result.failure(e)
    }
  }

  private suspend fun seedInitialSettingsIfMissing(adminUid: String) {
    val deptRef = db.collection(COL_SYSTEM_SETTINGS).document(DOC_DEPARTMENTS)
    val deptSnap = runCatching { deptRef.get().await() }.getOrNull()
    if (deptSnap != null && !deptSnap.exists()) {
      runCatching {
        deptRef.set(
          mapOf(
            "settingType" to "DEPARTMENTS",
            "departments" to DEFAULT_DEPARTMENTS,
            "updatedBy" to adminUid,
            "updatedAt" to FieldValue.serverTimestamp(),
          ),
        ).await()
      }
    }

    val waRef = db.collection(COL_SYSTEM_SETTINGS).document(DOC_WHATSAPP_CONFIG)
    val waSnap = runCatching { waRef.get().await() }.getOrNull()
    if (waSnap != null && !waSnap.exists()) {
      runCatching {
        waRef.set(
          mapOf(
            "settingType" to "WHATSAPP_CONFIG",
            "mode" to "MOCK_MODE",
            "connectionStatus" to "MOCK_MODE_DISCONNECTED",
            "businessPhoneNumber" to "+919000000000",
            "backendServiceUrl" to "",
            "webhookEndpoint" to "",
            "healthCheckSummary" to "Backend service URL not configured yet.",
            "templateTaskAssignedStatus" to "PENDING_WEBHOOK_SETUP",
            "templateReminderStatus" to "PENDING_WEBHOOK_SETUP",
            "templateOverdueTaskStatus" to "PENDING_WEBHOOK_SETUP",
            "templateCompletionStatus" to "PENDING_WEBHOOK_SETUP",
            "autoSendOnTaskAssign" to true,
            "updatedBy" to adminUid,
            "updatedAt" to FieldValue.serverTimestamp(),
          ),
        ).await()
      }
    }
  }

  // --- REALTIME STREAMS (TENANT-SCOPED) ---

  private fun DocumentSnapshot.toOrgEmployeeProfile(): UserProfile? {
    val raw = toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return null
    val fullName = getString("fullName").orEmpty().ifBlank { raw.name }
    val empId = getString("employeeId").orEmpty().ifBlank { raw.id }
    val tRole = getString("tenantRole").orEmpty().ifBlank { raw.tenantRole }
    val legRole = getString("role").orEmpty().ifBlank {
      if (tRole.isNotBlank()) TenantRole.fromRaw(tRole).toLegacyRole().name else raw.role
    }
    val orgId = raw.activeOrganizationId.ifBlank { getString("organizationId").orEmpty() }
    return raw.copy(
      id = empId,
      userId = raw.userId.ifBlank { empId },
      name = fullName,
      role = legRole,
      tenantRole = tRole,
      activeOrganizationId = orgId,
    )
  }

  fun observeUsers(
    uid: String,
    organizationId: String,
    tenantRole: TenantRole,
    authorizedUnitIds: List<String> = emptyList(),
  ): Flow<List<UserProfile>> = flow {
    if (uid.isBlank() || organizationId.isBlank()) {
      emit(emptyList())
      return@flow
    }
    val orgEmployeesFlow = orgCol(organizationId, COL_EMPLOYEES)
      .snapshots(MetadataChanges.INCLUDE)
      .map { snap ->
        onSnapshotMetadata(snap.metadata.hasPendingWrites())
        snap.documents.mapNotNull { it.toOrgEmployeeProfile() }
          .let { list ->
            when {
              tenantRole.isOrgAdmin -> list
              tenantRole.isBranchAdmin -> list.filter { emp ->
                val empUid = emp.userId.ifBlank { emp.id }
                empUid == uid ||
                  emp.reportingManagerId == uid ||
                  uid in emp.managerUids ||
                  HierarchyAccessHelper.hasInheritedUnitAccess(
                    role = tenantRole,
                    authorizedUnitIds = authorizedUnitIds,
                    targetUnitId = emp.primaryUnitId,
                    targetUnitHierarchyIds = emp.unitHierarchyIds,
                    targetUnitPath = emp.unitPath,
                  )
              }
              tenantRole.isManagerOrAbove -> list.filter { emp ->
                val empUid = emp.userId.ifBlank { emp.id }
                empUid == uid ||
                  emp.reportingManagerId == uid ||
                  uid in emp.managerUids ||
                  (authorizedUnitIds.isNotEmpty() && HierarchyAccessHelper.hasInheritedUnitAccess(
                    role = tenantRole,
                    authorizedUnitIds = authorizedUnitIds,
                    targetUnitId = emp.primaryUnitId,
                    targetUnitHierarchyIds = emp.unitHierarchyIds,
                    targetUnitPath = emp.unitPath,
                  ))
              }
              else -> list.filter { emp -> (emp.userId.ifBlank { emp.id }) == uid }
            }
          }
          .sortedBy { it.name.lowercase() }
      }
      .catch { error ->
        unwrapAndLog(error, OperationType.LIST, "organizations/$organizationId/$COL_EMPLOYEES", uid)
        throw error
      }

    if (organizationId == DEFAULT_ORGANIZATION_ID && isBootstrappedAdminUser()) {
      val legacyUsersFlow = db.collection(COL_USERS)
        .snapshots(MetadataChanges.INCLUDE)
        .map { snap ->
          snap.toObjects(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        }
        .catch { emit(emptyList()) }
      emitAll(
        combine(orgEmployeesFlow, legacyUsersFlow) { orgList, legacyList ->
          val merged = linkedMapOf<String, UserProfile>()
          legacyList.forEach { merged[it.userId.ifBlank { it.id }] = it }
          orgList.forEach { merged[it.userId.ifBlank { it.id }] = it }
          merged.values.sortedBy { it.name.lowercase() }
        },
      )
    } else {
      emitAll(orgEmployeesFlow)
    }
  }

  fun observeTeams(uid: String, organizationId: String): Flow<List<Team>> = flow {
    if (uid.isBlank() || organizationId.isBlank()) {
      emit(emptyList())
      return@flow
    }
    val query = orgCol(organizationId, COL_TEAMS)
    emitAll(
      query.snapshots(MetadataChanges.INCLUDE)
        .map { snap ->
          onSnapshotMetadata(snap.metadata.hasPendingWrites())
          snap.toObjects(Team::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            .sortedBy { it.name.lowercase() }
        }
        .catch { error ->
          unwrapAndLog(error, OperationType.LIST, "organizations/$organizationId/$COL_TEAMS", uid)
          throw error
        },
    )
  }

  fun observeTasks(
    uid: String,
    organizationId: String,
    tenantRole: TenantRole,
    primaryUnitId: String = "",
  ): Flow<List<TaskItem>> = flow {
    if (uid.isBlank() || organizationId.isBlank()) {
      emit(emptyList())
      return@flow
    }
    val col = orgCol(organizationId, COL_TASKS)
    if (tenantRole.isOrgAdmin) {
      emitAll(
        col.snapshots(MetadataChanges.INCLUDE)
          .map { snap ->
            onSnapshotMetadata(snap.metadata.hasPendingWrites())
            TaskSorting.sortTasksOverdueFirst(
              snap.toObjects(TaskItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
            )
          }
          .catch { error ->
            unwrapAndLog(error, OperationType.LIST, "organizations/$organizationId/$COL_TASKS", uid)
            throw error
          },
      )
      return@flow
    }

    val viewerFlow = col.whereArrayContains("viewerUids", uid)
      .snapshots(MetadataChanges.INCLUDE)
      .map { snap ->
        onSnapshotMetadata(snap.metadata.hasPendingWrites())
        snap.toObjects(TaskItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
      }
      .catch { error ->
        unwrapAndLog(error, OperationType.LIST, "organizations/$organizationId/$COL_TASKS", uid)
        throw error
      }

    if (primaryUnitId.isNotBlank() && (tenantRole.isBranchAdmin || tenantRole == TenantRole.DEPARTMENT_HEAD)) {
      val unitFlow = col.whereArrayContains("unitHierarchyIds", primaryUnitId)
        .snapshots(MetadataChanges.INCLUDE)
        .map { snap ->
          snap.toObjects(TaskItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        }
        .catch { emit(emptyList()) }
      emitAll(
        combine(viewerFlow, unitFlow) { a, b ->
          val merged = linkedMapOf<String, TaskItem>()
          a.forEach { merged[it.id.ifBlank { it.taskCode }] = it }
          b.forEach { merged[it.id.ifBlank { it.taskCode }] = it }
          TaskSorting.sortTasksOverdueFirst(merged.values.toList())
        },
      )
    } else {
      emitAll(viewerFlow.map { TaskSorting.sortTasksOverdueFirst(it) })
    }
  }

  fun observeAssignments(
    uid: String,
    organizationId: String,
    tenantRole: TenantRole,
    primaryUnitId: String = "",
  ): Flow<List<TaskAssignment>> = flow {
    if (uid.isBlank() || organizationId.isBlank()) {
      emit(emptyList())
      return@flow
    }
    val col = orgCol(organizationId, COL_TASK_ASSIGNMENTS)
    if (tenantRole.isOrgAdmin) {
      emitAll(
        col.snapshots(MetadataChanges.INCLUDE)
          .map { snap ->
            onSnapshotMetadata(snap.metadata.hasPendingWrites())
            TaskSorting.sortAssignmentsOverdueFirst(
              snap.toObjects(TaskAssignment::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
            )
          }
          .catch { error ->
            unwrapAndLog(error, OperationType.LIST, "organizations/$organizationId/$COL_TASK_ASSIGNMENTS", uid)
            throw error
          },
      )
      return@flow
    }

    val viewerFlow = col.whereArrayContains("viewerUids", uid)
      .snapshots(MetadataChanges.INCLUDE)
      .map { snap ->
        onSnapshotMetadata(snap.metadata.hasPendingWrites())
        snap.toObjects(TaskAssignment::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
      }
      .catch { error ->
        unwrapAndLog(error, OperationType.LIST, "organizations/$organizationId/$COL_TASK_ASSIGNMENTS", uid)
        throw error
      }

    if (primaryUnitId.isNotBlank() && (tenantRole.isBranchAdmin || tenantRole == TenantRole.DEPARTMENT_HEAD)) {
      val unitFlow = col.whereArrayContains("unitHierarchyIds", primaryUnitId)
        .snapshots(MetadataChanges.INCLUDE)
        .map { snap ->
          snap.toObjects(TaskAssignment::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        }
        .catch { emit(emptyList()) }
      emitAll(
        combine(viewerFlow, unitFlow) { a, b ->
          val merged = linkedMapOf<String, TaskAssignment>()
          a.forEach { merged[it.id] = it }
          b.forEach { merged[it.id] = it }
          TaskSorting.sortAssignmentsOverdueFirst(merged.values.toList())
        },
      )
    } else {
      emitAll(viewerFlow.map { TaskSorting.sortAssignmentsOverdueFirst(it) })
    }
  }

  fun observeAllTaskEvents(
    uid: String,
    organizationId: String,
    tenantRole: TenantRole,
  ): Flow<List<TaskEvent>> = flow {
    if (uid.isBlank() || organizationId.isBlank()) {
      emit(emptyList())
      return@flow
    }
    val col = orgCol(organizationId, COL_TASK_EVENTS)
    val query = if (tenantRole.isOrgAdmin) {
      col
    } else {
      col.whereArrayContains("viewerUids", uid)
    }
    emitAll(
      query.snapshots(MetadataChanges.INCLUDE)
        .map { snap ->
          onSnapshotMetadata(snap.metadata.hasPendingWrites())
          snap.toObjects(TaskEvent::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
        }
        .catch { error ->
          unwrapAndLog(error, OperationType.LIST, "organizations/$organizationId/$COL_TASK_EVENTS", uid)
          throw error
        },
    )
  }

  fun observeWhatsappMessages(
    uid: String,
    organizationId: String,
    isPlatformSuperAdmin: Boolean = false,
  ): Flow<List<WhatsappMessageLog>> = flow {
    if (uid.isBlank() || organizationId.isBlank()) {
      emit(emptyList())
      return@flow
    }
    val base = db.collection(COL_WHATSAPP_MESSAGES)
      .whereEqualTo("organizationId", organizationId)
    val query = if (isBootstrappedAdminUser() || isPlatformSuperAdmin) {
      base
    } else {
      base.whereArrayContains("viewerUids", uid)
    }
    emitAll(
      query.snapshots(MetadataChanges.INCLUDE)
        .map { snap ->
          onSnapshotMetadata(snap.metadata.hasPendingWrites())
          snap.toObjects(WhatsappMessageLog::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
        }
        .catch { error ->
          unwrapAndLog(error, OperationType.LIST, COL_WHATSAPP_MESSAGES, uid)
          throw error
        },
    )
  }

  fun observeWhatsappConfig(
    uid: String,
    organizationId: String,
    tenantRole: TenantRole,
  ): Flow<WhatsappConfig> = flow {
    val prefsFlow = backendPreferencesStore?.configFlow ?: flowOf(LocalBackendPreferences())
    if (uid.isBlank() || organizationId.isBlank() || !tenantRole.isManagerOrAbove) {
      emitAll(
        prefsFlow.map { local ->
          WhatsappConfig(
            organizationId = organizationId,
            backendServiceUrl = local.storedBackendServiceUrl
              ?: if (backendPreferencesStore != null) BackendPreferencesStore.DEFAULT_CLOUD_RUN_BACKEND_URL else "",
            webhookEndpoint = local.webhookEndpoint,
            businessPhoneNumber = local.businessPhoneNumber.ifBlank { "+919000000000" },
            autoSendOnTaskAssign = local.autoSendOnTaskAssign ?: true,
          )
        },
      )
      return@flow
    }

    val connRef = orgCol(organizationId, SUB_WHATSAPP_CONNECTIONS).document(DOC_WHATSAPP_CONN_DEFAULT)
    val remoteFlow = connRef.snapshots(MetadataChanges.INCLUDE)
      .map { snap ->
        onSnapshotMetadata(snap.metadata.hasPendingWrites())
        if (!snap.exists()) WhatsappConfig(organizationId = organizationId)
        else snap.toObject(WhatsappConfig::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
          ?.copy(organizationId = organizationId)
          ?: WhatsappConfig(organizationId = organizationId)
      }
      .catch { error ->
        unwrapAndLog(error, OperationType.GET, connRef.path, uid)
        emit(WhatsappConfig(organizationId = organizationId))
      }

    emitAll(
      combine(remoteFlow, prefsFlow) { remote, local ->
        val resolvedUrl = when {
          !local.storedBackendServiceUrl.isNullOrBlank() -> local.storedBackendServiceUrl
          remote.backendServiceUrl.isNotBlank() -> remote.backendServiceUrl.trim().trimEnd('/')
          backendPreferencesStore != null -> BackendPreferencesStore.DEFAULT_CLOUD_RUN_BACKEND_URL
          else -> ""
        }
        remote.copy(
          organizationId = organizationId,
          backendServiceUrl = resolvedUrl,
          webhookEndpoint = local.webhookEndpoint.ifBlank { remote.webhookEndpoint },
          businessPhoneNumber = local.businessPhoneNumber.ifBlank { remote.businessPhoneNumber },
          autoSendOnTaskAssign = local.autoSendOnTaskAssign ?: remote.autoSendOnTaskAssign,
        )
      },
    )
  }

  fun observeDepartments(uid: String, organizationId: String): Flow<List<String>> = flow {
    if (uid.isBlank() || organizationId.isBlank()) {
      emit(DEFAULT_DEPARTMENTS)
      return@flow
    }
    val docsFlow = orgCol(organizationId, COL_DEPARTMENTS)
      .snapshots(MetadataChanges.INCLUDE)
      .map { snap ->
        onSnapshotMetadata(snap.metadata.hasPendingWrites())
        snap.documents
          .filter { it.getBoolean("active") != false }
          .mapNotNull { it.getString("name")?.trim()?.takeIf { n -> n.isNotBlank() } }
      }
      .catch { error ->
        unwrapAndLog(error, OperationType.LIST, "organizations/$organizationId/$COL_DEPARTMENTS", uid)
        emit(emptyList())
      }

    val settingFlow = orgCol(organizationId, SUB_SETTINGS).document(DOC_DEPARTMENTS)
      .snapshots(MetadataChanges.INCLUDE)
      .map { snap ->
        val raw = snap.get("departments") as? List<*>
        raw?.mapNotNull { (it as? String)?.trim()?.takeIf { s -> s.isNotBlank() } } ?: emptyList()
      }
      .catch { error ->
        unwrapAndLog(error, OperationType.GET, "organizations/$organizationId/$SUB_SETTINGS/$DOC_DEPARTMENTS", uid)
        emit(emptyList())
      }

    emitAll(
      combine(settingFlow, docsFlow) { settingList, colList ->
        val combined = linkedSetOf<String>()
        settingList.forEach { combined.add(it) }
        colList.forEach { combined.add(it) }
        if (combined.isEmpty()) DEFAULT_DEPARTMENTS else combined.toList()
      },
    )
  }

  fun observeDepartmentRecords(uid: String, organizationId: String): Flow<List<DepartmentRecord>> = flow {
    if (uid.isBlank() || organizationId.isBlank()) {
      emit(emptyList())
      return@flow
    }
    val col = orgCol(organizationId, COL_DEPARTMENTS)
    emitAll(
      col.snapshots(MetadataChanges.INCLUDE)
        .map { snap ->
          onSnapshotMetadata(snap.metadata.hasPendingWrites())
          snap.toObjects(DepartmentRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            .filter { it.active }
            .sortedBy { it.name.lowercase() }
        }
        .catch { error ->
          unwrapAndLog(error, OperationType.LIST, "organizations/$organizationId/$COL_DEPARTMENTS", uid)
          emit(emptyList())
        },
    )
  }

  fun observeRoutingRules(
    uid: String,
    organizationId: String,
    tenantRole: TenantRole,
  ): Flow<List<RoutingRule>> = flow {
    if (uid.isBlank() || organizationId.isBlank() || !tenantRole.isManagerOrAbove) {
      emit(emptyList())
      return@flow
    }
    val query = orgCol(organizationId, COL_ROUTING_RULES)
    emitAll(
      query.snapshots(MetadataChanges.INCLUDE)
        .map { snap ->
          onSnapshotMetadata(snap.metadata.hasPendingWrites())
          snap.toObjects(RoutingRule::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            .sortedByDescending { it.priority }
        }
        .catch { error ->
          unwrapAndLog(error, OperationType.LIST, "organizations/$organizationId/$COL_ROUTING_RULES", uid)
          throw error
        },
    )
  }

  fun observeIntegrationSettings(
    uid: String,
    organizationId: String,
    tenantRole: TenantRole,
  ): Flow<IntegrationSettingsDoc> = flow {
    if (uid.isBlank() || organizationId.isBlank() || !tenantRole.isManagerOrAbove) {
      emit(IntegrationSettingsDoc(organizationId = organizationId))
      return@flow
    }
    val docRef = orgCol(organizationId, SUB_SETTINGS).document(DOC_GLOBAL_INTEGRATION)
    emitAll(
      docRef.snapshots(MetadataChanges.INCLUDE)
        .map { snap ->
          onSnapshotMetadata(snap.metadata.hasPendingWrites())
          if (!snap.exists()) IntegrationSettingsDoc(organizationId = organizationId)
          else snap.toObject(IntegrationSettingsDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            ?.copy(organizationId = organizationId)
            ?: IntegrationSettingsDoc(organizationId = organizationId)
        }
        .catch { error ->
          unwrapAndLog(error, OperationType.GET, docRef.path, uid)
          throw error
        },
    )
  }

  // --- EMPLOYEE MANAGEMENT ---

  suspend fun saveEmployee(
    organizationId: String,
    existingId: String?,
    name: String,
    email: String,
    mobileRaw: String,
    whatsappRaw: String,
    department: String,
    role: UserRole,
    reportingManagerId: String,
    reportingManagerName: String,
    active: Boolean,
    teamIds: List<String>,
    employeeCode: String = "",
    designation: String = "",
    skills: List<String> = emptyList(),
    availabilityStatus: AvailabilityStatus = AvailabilityStatus.AVAILABLE,
    preferredLanguage: SpeechLanguageOption = SpeechLanguageOption.EN_IN,
    whatsappNotificationConsent: Boolean = true,
    tenantRoleOverride: TenantRole? = null,
    primaryUnit: OrgUnit? = null,
    additionalDepartmentIds: List<String> = emptyList(),
    operationalLocation: String = "",
  ): Result<Unit> {
    require(organizationId.isNotBlank()) { "Select or create an organization first." }
    val trimmedName = name.trim().take(100)
    require(trimmedName.isNotEmpty()) { "Employee name is required." }
    val cleanEmail = email.trim().lowercase().take(150)
    val normalizedWhatsapp = PhoneFormatUtils.normalizeToE164(whatsappRaw)
    require(PhoneFormatUtils.isValidE164OrEmpty(normalizedWhatsapp)) {
      "WhatsApp number must be valid E.164 format (e.g., +919876543210)."
    }

    val targetId = existingId?.takeIf { it.isNotBlank() } ?: "emp_${UUID.randomUUID().toString().replace("-", "").take(12)}"
    val cleanDept = department.trim().ifBlank { "Operations" }.take(80)
    val deptId = "dept_${cleanDept.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "ops" }}"
    val cleanDeptIds = (listOf(deptId) + additionalDepartmentIds).distinct().take(30)
    val cleanSkills = skills.map { it.trim().take(60) }.filter { it.isNotEmpty() }.distinct().take(30)
    val cleanCode = employeeCode.trim().ifBlank { "FS-${targetId.takeLast(5).uppercase()}" }.take(60)
    val cleanDesignation = designation.trim().take(80)
    val mappedTenantRole = tenantRoleOverride ?: when (role) {
      UserRole.ADMIN -> TenantRole.ORGANIZATION_ADMIN
      UserRole.MANAGER -> TenantRole.MANAGER
      UserRole.EMPLOYEE -> TenantRole.EMPLOYEE
    }
    val legacyRole = mappedTenantRole.toLegacyRole()
    val unitId = primaryUnit?.unitId?.ifBlank { primaryUnit.id }.orEmpty()
    val unitName = primaryUnit?.unitName.orEmpty()
    val unitPath = primaryUnit?.unitPath.orEmpty()
    val unitHierarchyIds = primaryUnit?.unitHierarchyIds.orEmpty().ifEmpty {
      if (unitId.isNotBlank()) listOf(unitId) else emptyList()
    }
    val unitIds = if (unitId.isNotBlank()) listOf(unitId) else emptyList()
    val cleanLocation = operationalLocation.trim().ifBlank { unitName }.take(150)

    val path = "organizations/$organizationId/$COL_EMPLOYEES/$targetId"
    return try {
      val actorUid = requireUserId()
      markSaving()

      val empCol = orgCol(organizationId, COL_EMPLOYEES)
      if (existingId.isNullOrBlank()) {
        val existingDocs = empCol.get().await().documents
        if (cleanEmail.isNotBlank() && existingDocs.any { it.getString("email")?.trim()?.equals(cleanEmail, ignoreCase = true) == true }) {
          throw IllegalArgumentException("An employee with email $cleanEmail already exists in this organization.")
        }
        if (normalizedWhatsapp.isNotBlank() && existingDocs.any { it.getString("whatsappNumber")?.trim() == normalizedWhatsapp }) {
          throw IllegalArgumentException("An employee with WhatsApp number $normalizedWhatsapp already exists in this organization.")
        }
      }

      val managerUids = buildList {
        if (reportingManagerId.isNotBlank()) add(reportingManagerId)
      }.distinct().take(20)

      val empRef = empCol.document(targetId)
      val existingEmpSnap = empRef.get().await()

      if (existingId.isNullOrBlank() || !existingEmpSnap.exists()) {
        val empPayload = mutableMapOf<String, Any>(
          "employeeId" to targetId,
          "organizationId" to organizationId,
          "userId" to targetId,
          "employeeCode" to cleanCode,
          "fullName" to trimmedName,
          "email" to cleanEmail,
          "mobileNumber" to mobileRaw.trim().take(25),
          "whatsappNumber" to normalizedWhatsapp,
          "departmentId" to deptId,
          "department" to cleanDept,
          "departmentIds" to cleanDeptIds,
          "primaryUnitId" to unitId,
          "primaryUnitName" to unitName.take(120),
          "unitPath" to unitPath.take(500),
          "unitIds" to unitIds,
          "unitHierarchyIds" to unitHierarchyIds,
          "operationalLocation" to cleanLocation,
          "designation" to cleanDesignation,
          "skills" to cleanSkills,
          "role" to legacyRole.name,
          "tenantRole" to mappedTenantRole.name,
          "reportingManagerId" to reportingManagerId,
          "reportingManagerName" to reportingManagerName.take(100),
          "managerUids" to managerUids,
          "teamIds" to teamIds.take(20),
          "active" to active,
          "availabilityStatus" to availabilityStatus.name,
          "currentOpenTaskCount" to 0,
          "preferredLanguage" to preferredLanguage.code,
          "whatsappNotificationConsent" to whatsappNotificationConsent,
          "createdBy" to actorUid,
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        )
        empRef.set(empPayload).await()
      } else {
        empRef.update(
          mapOf(
            "employeeCode" to cleanCode,
            "fullName" to trimmedName,
            "email" to cleanEmail,
            "mobileNumber" to mobileRaw.trim().take(25),
            "whatsappNumber" to normalizedWhatsapp,
            "departmentId" to deptId,
            "department" to cleanDept,
            "departmentIds" to cleanDeptIds,
            "primaryUnitId" to unitId,
            "primaryUnitName" to unitName.take(120),
            "unitPath" to unitPath.take(500),
            "unitIds" to unitIds,
            "unitHierarchyIds" to unitHierarchyIds,
            "operationalLocation" to cleanLocation,
            "designation" to cleanDesignation,
            "skills" to cleanSkills,
            "role" to legacyRole.name,
            "tenantRole" to mappedTenantRole.name,
            "reportingManagerId" to reportingManagerId,
            "reportingManagerName" to reportingManagerName.take(100),
            "managerUids" to managerUids,
            "teamIds" to teamIds.take(20),
            "active" to active,
            "availabilityStatus" to availabilityStatus.name,
            "preferredLanguage" to preferredLanguage.code,
            "whatsappNotificationConsent" to whatsappNotificationConsent,
            "updatedAt" to FieldValue.serverTimestamp(),
          ),
        ).await()
      }

      // Sync membership & org member record if this employee corresponds to an active Firebase user
      val memRef = db.collection(COL_ORG_MEMBERSHIPS).document("${organizationId}_$targetId")
      val memSnap = runCatching { memRef.get().await() }.getOrNull()
      if (memSnap != null && memSnap.exists()) {
        val currentTenantRole = memSnap.getString("role") ?: TenantRole.EMPLOYEE.name
        val preservedRole = if (currentTenantRole == TenantRole.ORGANIZATION_OWNER.name) {
          TenantRole.ORGANIZATION_OWNER.name
        } else {
          mappedTenantRole.name
        }
        memRef.update(
          mapOf(
            "displayName" to trimmedName,
            "role" to preservedRole,
            "departmentId" to deptId,
            "department" to cleanDept,
            "departmentIds" to cleanDeptIds,
            "primaryUnitId" to unitId,
            "primaryUnitName" to unitName.take(120),
            "unitPath" to unitPath.take(500),
            "authorizedUnitIds" to unitIds,
            "reportingManagerId" to reportingManagerId,
            "reportingManagerName" to reportingManagerName.take(100),
            "managerUids" to managerUids,
            "active" to active,
            "updatedAt" to FieldValue.serverTimestamp(),
          ),
        ).await()
        val orgMemberRef = orgCol(organizationId, SUB_MEMBERS).document(targetId)
        if (runCatching { orgMemberRef.get().await().exists() }.getOrDefault(false)) {
          orgMemberRef.update(
            mapOf(
              "displayName" to trimmedName,
              "role" to preservedRole,
              "departmentId" to deptId,
              "department" to cleanDept,
              "departmentIds" to cleanDeptIds,
              "primaryUnitId" to unitId,
              "primaryUnitName" to unitName.take(120),
              "unitPath" to unitPath.take(500),
              "authorizedUnitIds" to unitIds,
              "reportingManagerId" to reportingManagerId,
              "reportingManagerName" to reportingManagerName.take(100),
              "managerUids" to managerUids,
              "active" to active,
              "updatedAt" to FieldValue.serverTimestamp(),
            ),
          ).await()
        }
      }

      markSaved()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      markFailed(e)
      handleFirestoreError(e, OperationType.WRITE, path)
      Result.failure(e)
    }
  }

  suspend fun transferEmployeeUnit(
    organizationId: String,
    employee: UserProfile,
    newUnit: OrgUnit,
    newDepartment: String,
    newReportingManager: UserProfile?,
  ): Result<Unit> {
    val empId = employee.userId.ifBlank { employee.id }
    val unitId = newUnit.unitId.ifBlank { newUnit.id }
    val unitHierarchyIds = newUnit.unitHierarchyIds.ifEmpty { listOf(unitId) }
    val cleanDept = newDepartment.trim().ifBlank { employee.department.ifBlank { "Operations" } }.take(80)
    val deptId = "dept_${cleanDept.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "ops" }}"
    val mgrId = newReportingManager?.let { it.userId.ifBlank { it.id } } ?: employee.reportingManagerId
    val mgrName = newReportingManager?.name ?: employee.reportingManagerName
    val mgrUids = if (mgrId.isNotBlank()) listOf(mgrId) else emptyList()

    return try {
      requireUserId()
      markSaving()
      orgCol(organizationId, COL_EMPLOYEES).document(empId).update(
        mapOf(
          "primaryUnitId" to unitId,
          "primaryUnitName" to newUnit.unitName.take(120),
          "unitPath" to newUnit.unitPath.take(500),
          "unitIds" to listOf(unitId),
          "unitHierarchyIds" to unitHierarchyIds,
          "operationalLocation" to newUnit.unitName.take(150),
          "departmentId" to deptId,
          "department" to cleanDept,
          "departmentIds" to listOf(deptId),
          "reportingManagerId" to mgrId,
          "reportingManagerName" to mgrName.take(100),
          "managerUids" to mgrUids,
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      ).await()

      val memRef = db.collection(COL_ORG_MEMBERSHIPS).document("${organizationId}_$empId")
      if (runCatching { memRef.get().await().exists() }.getOrDefault(false)) {
        memRef.update(
          mapOf(
            "primaryUnitId" to unitId,
            "primaryUnitName" to newUnit.unitName.take(120),
            "unitPath" to newUnit.unitPath.take(500),
            "authorizedUnitIds" to listOf(unitId),
            "departmentId" to deptId,
            "department" to cleanDept,
            "reportingManagerId" to mgrId,
            "reportingManagerName" to mgrName.take(100),
            "managerUids" to mgrUids,
            "updatedAt" to FieldValue.serverTimestamp(),
          ),
        ).await()
      }
      markSaved()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      markFailed(e)
      Result.failure(e)
    }
  }

  suspend fun bulkImportEmployees(
    organizationId: String,
    rows: List<BulkEmployeeImportRow>,
    autoCreateMissingUnitsAndDepartments: Boolean = true,
  ): Result<BulkEmployeeImportResult> {
    require(organizationId.isNotBlank()) { "Select or create an organization first." }
    require(rows.isNotEmpty()) { "No rows found in uploaded CSV/Excel file." }

    val user = auth.currentUser ?: return Result.failure(IllegalStateException("Not signed in."))
    val waRuntime = runCatching { getBackendRuntimeConfig(organizationId) }.getOrNull()
    if (waRuntime != null && waRuntime.backendUrl.isNotBlank() && waRuntime.idToken.isNotBlank()) {
      val backendRes = backendClient.bulkImportEmployees(
        backendUrl = waRuntime.backendUrl,
        idToken = waRuntime.idToken,
        orgId = organizationId,
        rows = rows,
        autoCreateMissingUnitsAndDepartments = autoCreateMissingUnitsAndDepartments,
      )
      if (backendRes.isSuccess) return backendRes
      val err = backendRes.exceptionOrNull()
      if (err is BackendHttpException && err.statusCode in 400..499) {
        return Result.failure(err)
      }
    }

    // Direct Firestore fallback with strict privilege escalation prevention
    return try {
      val actorUid = user.uid
      markSaving()
      val unitsCol = orgCol(organizationId, COL_ORG_UNITS)
      val deptsCol = orgCol(organizationId, COL_DEPARTMENTS)
      val empsCol = orgCol(organizationId, COL_EMPLOYEES)

      val unitDocs = unitsCol.get().await().toObjects(OrgUnit::class.java)
      val unitsById = unitDocs.associateBy { it.unitId.ifBlank { it.id } }.toMutableMap()
      val unitsByName = mutableMapOf<String, OrgUnit>().apply {
        unitDocs.forEach { u ->
          put(u.unitName.trim().lowercase(), u)
          if (u.unitCode.isNotBlank()) put(u.unitCode.trim().lowercase(), u)
        }
      }
      val existingDepts = deptsCol.get().await().documents
        .mapNotNull { it.getString("name")?.trim()?.lowercase() }.toMutableSet()
      val existingEmps = empsCol.get().await().documents.mapNotNull { it.toOrgEmployeeProfile() }
      val empByNameOrCode = mutableMapOf<String, UserProfile>().apply {
        existingEmps.forEach { e ->
          put(e.name.trim().lowercase(), e)
          if (e.employeeCode.isNotBlank()) put(e.employeeCode.trim().lowercase(), e)
        }
      }

      val createdUnits = mutableListOf<String>()
      val createdDepts = mutableListOf<String>()
      val results = mutableListOf<BulkEmployeeRowResult>()
      var importedCount = 0
      var errorCount = 0

      rows.forEachIndexed { idx, row ->
        val rowNum = idx + 1
        val warnings = mutableListOf<String>()
        val name = row.name.trim()
        val desig = row.designation.trim()
        val dept = row.department.trim()
        val wa = PhoneFormatUtils.normalizeToE164(row.whatsappNumber)
        if (name.isBlank() || desig.isBlank() || dept.isBlank() || wa.isBlank() || !PhoneFormatUtils.isValidE164OrEmpty(wa)) {
          errorCount++
          results += BulkEmployeeRowResult(
            rowIndex = rowNum,
            name = name.ifBlank { "Row $rowNum" },
            status = "ERROR",
            error = "Mandatory fields missing or invalid WhatsApp E.164 number (Name, Designation, Department, WhatsApp Number).",
          )
          return@forEachIndexed
        }

        if (BulkImportExportHelper.isPrivilegedRoleAttempt(row.requestedRole)) {
          warnings += "Disallowed privileged role '${row.requestedRole}' blocked; defaulted to EMPLOYEE."
        }
        val assignedRole = BulkImportExportHelper.sanitizeBulkImportRole(row.requestedRole)

        val deptSlug = "dept_${dept.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "dept" }}"
        if (dept.lowercase() !in existingDepts && autoCreateMissingUnitsAndDepartments) {
          deptsCol.document(deptSlug).set(
            mapOf(
              "departmentId" to deptSlug,
              "organizationId" to organizationId,
              "name" to dept.take(80),
              "departmentCode" to dept.take(6).uppercase().replace(Regex("[^A-Z0-9]"), ""),
              "description" to "$dept department",
              "headUserId" to "",
              "active" to true,
              "createdBy" to actorUid,
              "createdAt" to FieldValue.serverTimestamp(),
              "updatedAt" to FieldValue.serverTimestamp(),
            ),
          ).await()
          existingDepts += dept.lowercase()
          createdDepts += dept.take(80)
        }

        val divName = row.division.trim()
        var divisionUnit = if (divName.isNotBlank()) unitsByName[divName.lowercase()] else null
        if (divName.isNotBlank() && divisionUnit == null && autoCreateMissingUnitsAndDepartments) {
          val divId = "unit_${divName.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(40)}"
          val rootId = unitsById.values.firstOrNull { it.parentUnitId.isBlank() }?.unitId.orEmpty()
          val (pPath, pIds, pDepth) = HierarchyAccessHelper.computeAncestry(divId, rootId, unitsById)
          val newDiv = OrgUnit(
            id = divId,
            unitId = divId,
            organizationId = organizationId,
            parentUnitId = rootId,
            unitType = OrgUnitType.DIVISION.name,
            unitName = divName.take(120),
            unitCode = divName.take(6).uppercase(),
            unitPath = pPath,
            unitHierarchyIds = pIds,
            hierarchyDepth = pDepth,
          )
          unitsCol.document(divId).set(
            mapOf(
              "unitId" to divId,
              "organizationId" to organizationId,
              "parentUnitId" to rootId,
              "parentUnitName" to unitsById[rootId]?.unitName.orEmpty(),
              "unitType" to OrgUnitType.DIVISION.name,
              "unitName" to divName.take(120),
              "unitCode" to divName.take(6).uppercase(),
              "unitPath" to pPath,
              "unitHierarchyIds" to pIds,
              "hierarchyDepth" to pDepth,
              "hierarchyOrder" to unitsById.size + 1,
              "active" to true,
              "createdBy" to actorUid,
              "createdAt" to FieldValue.serverTimestamp(),
              "updatedAt" to FieldValue.serverTimestamp(),
            ),
          ).await()
          unitsById[divId] = newDiv
          unitsByName[divName.lowercase()] = newDiv
          createdUnits += newDiv.unitName
          divisionUnit = newDiv
        }

        val unitName = row.unit.trim()
        var unitObj = if (unitName.isNotBlank()) unitsByName[unitName.lowercase()] else divisionUnit
        if (unitName.isNotBlank() && unitObj == null && autoCreateMissingUnitsAndDepartments) {
          val uId = "unit_${unitName.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(40)}"
          val pId = divisionUnit?.unitId.orEmpty()
          val (uPath, uIds, uDepth) = HierarchyAccessHelper.computeAncestry(uId, pId, unitsById)
          val newUnit = OrgUnit(
            id = uId,
            unitId = uId,
            organizationId = organizationId,
            parentUnitId = pId,
            unitType = OrgUnitType.OPERATIONAL_UNIT.name,
            unitName = unitName.take(120),
            unitCode = unitName.take(6).uppercase(),
            unitPath = uPath,
            unitHierarchyIds = uIds,
            hierarchyDepth = uDepth,
          )
          unitsCol.document(uId).set(
            mapOf(
              "unitId" to uId,
              "organizationId" to organizationId,
              "parentUnitId" to pId,
              "parentUnitName" to divisionUnit?.unitName.orEmpty(),
              "unitType" to OrgUnitType.OPERATIONAL_UNIT.name,
              "unitName" to unitName.take(120),
              "unitCode" to unitName.take(6).uppercase(),
              "unitPath" to uPath,
              "unitHierarchyIds" to uIds,
              "hierarchyDepth" to uDepth,
              "hierarchyOrder" to unitsById.size + 1,
              "active" to true,
              "createdBy" to actorUid,
              "createdAt" to FieldValue.serverTimestamp(),
              "updatedAt" to FieldValue.serverTimestamp(),
            ),
          ).await()
          unitsById[uId] = newUnit
          unitsByName[unitName.lowercase()] = newUnit
          createdUnits += newUnit.unitName
          unitObj = newUnit
        }

        val mgrProfile = row.reportingManager.trim().takeIf { it.isNotBlank() }?.let { empByNameOrCode[it.lowercase()] }
        val empCode = row.employeeCode.trim().ifBlank { "EMP-${UUID.randomUUID().toString().take(6).uppercase()}" }.take(60)
        val empId = "emp_${(row.employeeCode.ifBlank { "${name}_${wa.takeLast(4)}" }).lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(48)}"

        empsCol.document(empId).set(
          mapOf(
            "employeeId" to empId,
            "organizationId" to organizationId,
            "userId" to empId,
            "employeeCode" to empCode,
            "fullName" to name.take(100),
            "email" to row.email.trim().lowercase().take(150),
            "mobileNumber" to wa,
            "whatsappNumber" to wa,
            "departmentId" to deptSlug,
            "department" to dept.take(80),
            "departmentIds" to listOf(deptSlug),
            "primaryUnitId" to unitObj?.unitId.orEmpty(),
            "primaryUnitName" to unitObj?.unitName.orEmpty(),
            "unitPath" to unitObj?.unitPath.orEmpty(),
            "unitIds" to listOfNotNull(unitObj?.unitId?.takeIf { it.isNotBlank() }),
            "unitHierarchyIds" to unitObj?.unitHierarchyIds.orEmpty(),
            "operationalLocation" to (unitObj?.unitName ?: divName),
            "designation" to desig.take(80),
            "skills" to emptyList<String>(),
            "role" to assignedRole.toLegacyRole().name,
            "tenantRole" to assignedRole.name,
            "reportingManagerId" to (mgrProfile?.userId.orEmpty()),
            "reportingManagerName" to (mgrProfile?.name ?: row.reportingManager.trim()).take(100),
            "managerUids" to listOfNotNull(mgrProfile?.userId?.takeIf { it.isNotBlank() }),
            "teamIds" to emptyList<String>(),
            "active" to true,
            "availabilityStatus" to AvailabilityStatus.AVAILABLE.name,
            "currentOpenTaskCount" to 0,
            "preferredLanguage" to SpeechLanguageOption.EN_IN.code,
            "whatsappNotificationConsent" to true,
            "createdBy" to actorUid,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp(),
          ),
        ).await()

        empByNameOrCode[name.lowercase()] = UserProfile(id = empId, userId = empId, name = name, employeeCode = empCode)
        empByNameOrCode[empCode.lowercase()] = UserProfile(id = empId, userId = empId, name = name, employeeCode = empCode)
        importedCount++
        results += BulkEmployeeRowResult(
          rowIndex = rowNum,
          name = name,
          status = "IMPORTED",
          assignedRole = assignedRole.name,
          warnings = warnings,
        )
      }

      markSaved()
      Result.success(
        BulkEmployeeImportResult(
          totalRows = rows.size,
          importedCount = importedCount,
          errorCount = errorCount,
          createdDepartments = createdDepts.distinct(),
          createdUnits = createdUnits.distinct(),
          results = results,
        ),
      )
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      markFailed(e)
      Result.failure(e)
    }
  }

  suspend fun toggleEmployeeActive(
    organizationId: String,
    employeeId: String,
    active: Boolean,
  ): Result<Unit> {
    require(organizationId.isNotBlank()) { "Select or create an organization first." }
    val path = "organizations/$organizationId/$COL_EMPLOYEES/$employeeId"
    return try {
      requireUserId()
      markSaving()
      orgCol(organizationId, COL_EMPLOYEES).document(employeeId).update(
        mapOf(
          "active" to active,
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      ).await()

      val memRef = db.collection(COL_ORG_MEMBERSHIPS).document("${organizationId}_$employeeId")
      if (runCatching { memRef.get().await().exists() }.getOrDefault(false)) {
        memRef.update(mapOf("active" to active, "updatedAt" to FieldValue.serverTimestamp())).await()
      }
      val memberRef = orgCol(organizationId, SUB_MEMBERS).document(employeeId)
      if (runCatching { memberRef.get().await().exists() }.getOrDefault(false)) {
        memberRef.update(mapOf("active" to active, "updatedAt" to FieldValue.serverTimestamp())).await()
      }

      markSaved()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      markFailed(e)
      handleFirestoreError(e, OperationType.UPDATE, path)
      Result.failure(e)
    }
  }

  suspend fun updateOwnContactAndNotifications(
    organizationId: String,
    name: String,
    mobileRaw: String,
    whatsappRaw: String,
    notificationsEnabled: Boolean,
    fcmToken: String? = null,
  ): Result<Unit> {
    val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
    val path = "$COL_USERS/$uid"
    return try {
      val normalizedWhatsapp = PhoneFormatUtils.normalizeToE164(whatsappRaw)
      require(PhoneFormatUtils.isValidE164OrEmpty(normalizedWhatsapp)) {
        "WhatsApp number must be valid E.164 format (e.g., +919876543210)."
      }
      markSaving()
      val updates = mutableMapOf<String, Any>(
        "name" to name.trim().ifBlank { "User" }.take(100),
        "mobileNumber" to mobileRaw.trim().take(25),
        "whatsappNumber" to normalizedWhatsapp,
        "notificationsEnabled" to notificationsEnabled,
        "updatedAt" to FieldValue.serverTimestamp(),
      )
      if (!fcmToken.isNullOrBlank()) {
        updates["fcmToken"] = fcmToken.take(500)
      }
      db.collection(COL_USERS).document(uid).update(updates).await()

      if (organizationId.isNotBlank()) {
        val empRef = orgCol(organizationId, COL_EMPLOYEES).document(uid)
        if (runCatching { empRef.get().await().exists() }.getOrDefault(false)) {
          empRef.update(
            mapOf(
              "mobileNumber" to mobileRaw.trim().take(25),
              "whatsappNumber" to normalizedWhatsapp,
              "updatedAt" to FieldValue.serverTimestamp(),
            ),
          ).await()
        }
      }

      markSaved()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      markFailed(e)
      handleFirestoreError(e, OperationType.UPDATE, path)
      Result.failure(e)
    }
  }

  // --- TEAM MANAGEMENT ---

  suspend fun saveTeam(
    organizationId: String,
    existingId: String?,
    name: String,
    department: String,
    leader: UserProfile,
    members: List<UserProfile>,
  ): Result<Unit> {
    require(organizationId.isNotBlank()) { "Select or create an organization first." }
    val trimmedName = name.trim().take(80)
    require(trimmedName.isNotEmpty()) { "Team name is required." }
    val teamId = existingId?.takeIf { it.isNotBlank() } ?: "team_${UUID.randomUUID().toString().replace("-", "").take(12)}"
    val path = "organizations/$organizationId/$COL_TEAMS/$teamId"
    return try {
      val actorUid = requireUserId()
      markSaving()
      val memberIds = members.map { it.userId.ifBlank { it.id } }.distinct().take(50)
      val memberNames = members.map { it.name.take(100) }.take(50)
      val leaderUid = leader.userId.ifBlank { leader.id }
      val viewerUids = (memberIds + leaderUid + actorUid).distinct().take(60)

      val docRef = orgCol(organizationId, COL_TEAMS).document(teamId)
      if (existingId.isNullOrBlank()) {
        docRef.set(
          mapOf(
            "organizationId" to organizationId,
            "name" to trimmedName,
            "department" to department.trim().ifBlank { "Operations" }.take(80),
            "leaderId" to leaderUid,
            "leaderName" to leader.name.take(100),
            "memberIds" to memberIds,
            "memberNames" to memberNames,
            "viewerUids" to viewerUids,
            "active" to true,
            "createdBy" to actorUid,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp(),
          ),
        ).await()
      } else {
        docRef.update(
          mapOf(
            "name" to trimmedName,
            "department" to department.trim().ifBlank { "Operations" }.take(80),
            "leaderId" to leaderUid,
            "leaderName" to leader.name.take(100),
            "memberIds" to memberIds,
            "memberNames" to memberNames,
            "viewerUids" to viewerUids,
            "updatedAt" to FieldValue.serverTimestamp(),
          ),
        ).await()
      }
      markSaved()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      markFailed(e)
      handleFirestoreError(e, OperationType.WRITE, path)
      Result.failure(e)
    }
  }

  // --- TASK CREATION & READABLE ID GENERATION (FS-2026-00001) ---

  private suspend fun allocateNextTaskCode(organizationId: String, actorUid: String): String {
    val currentYear = Calendar.getInstance().get(Calendar.YEAR).toLong()
    val counterRef = orgCol(organizationId, SUB_SETTINGS).document(DOC_TASK_COUNTER)
    val nextSequence = db.runTransaction { transaction ->
      val snap = transaction.get(counterRef)
      val storedYear = snap.getLong("year") ?: currentYear
      val prevSeq = if (storedYear == currentYear) (snap.getLong("lastSequence") ?: 0L) else 0L
      val next = prevSeq + 1L
      transaction.set(
        counterRef,
        mapOf(
          "settingType" to "TASK_COUNTER",
          "organizationId" to organizationId,
          "year" to currentYear,
          "lastSequence" to next,
          "updatedBy" to actorUid,
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
      next
    }.await()
    return TaskIdFormatter.formatTaskCode(currentYear, nextSequence)
  }

  suspend fun createTaskWithAssignments(
    organizationId: String,
    actorProfile: UserProfile,
    title: String,
    description: String,
    additionalInstructions: String,
    department: String,
    priority: TaskPriority,
    deadlineAtMillis: Long,
    assignees: List<UserProfile>,
    team: Team?,
    attachmentLinks: List<String>,
    selectedUnit: OrgUnit? = null,
    scheduledStartAtMillis: Long? = null,
    estimatedDurationMinutes: Int = 0,
  ): Result<String> = createTaskWithOutcome(
    organizationId = organizationId,
    actorProfile = actorProfile,
    title = title,
    description = description,
    additionalInstructions = additionalInstructions,
    department = department,
    priority = priority,
    deadlineAtMillis = deadlineAtMillis,
    assignees = assignees,
    team = team,
    attachmentLinks = attachmentLinks,
    selectedUnit = selectedUnit,
    scheduledStartAtMillis = scheduledStartAtMillis,
    estimatedDurationMinutes = estimatedDurationMinutes,
  ).map { it.taskCode }

  suspend fun createTaskWithOutcome(
    organizationId: String,
    actorProfile: UserProfile,
    title: String,
    description: String,
    additionalInstructions: String,
    department: String,
    priority: TaskPriority,
    deadlineAtMillis: Long,
    assignees: List<UserProfile>,
    team: Team?,
    attachmentLinks: List<String>,
    selectedUnit: OrgUnit? = null,
    scheduledStartAtMillis: Long? = null,
    estimatedDurationMinutes: Int = 0,
  ): Result<TaskCreationOutcome> {
    require(organizationId.isNotBlank()) { "Select or create an organization first." }
    val cleanTitle = title.trim().take(150)
    require(cleanTitle.isNotEmpty()) { "Task title is required." }
    require(assignees.isNotEmpty() || team != null) { "Select at least one employee or team." }

    var path = "organizations/$organizationId/$COL_TASKS"
    return try {
      val actorUid = requireUserId()
      markSaving()
      val taskCode = allocateNextTaskCode(organizationId, actorUid)
      val taskId = taskCode
      path = "organizations/$organizationId/$COL_TASKS/$taskId"

      val distinctAssignees = assignees.distinctBy { it.userId.ifBlank { it.id } }.take(50)
      val assignedIds = distinctAssignees.map { it.userId.ifBlank { it.id } }
      val assignedNames = distinctAssignees.map { it.name.take(100) }
      val managerUids = buildList {
        add(actorUid)
        if (team != null && team.leaderId.isNotBlank()) add(team.leaderId)
        distinctAssignees.forEach { if (it.reportingManagerId.isNotBlank()) add(it.reportingManagerId) }
      }.distinct().take(20)
      val viewerUids = (assignedIds + managerUids + actorUid).distinct().take(80)
      val deadlineTs = Timestamp(deadlineAtMillis / 1000, ((deadlineAtMillis % 1000) * 1_000_000).toInt())
      val scheduledStartTs = scheduledStartAtMillis?.let {
        Timestamp(it / 1000, ((it % 1000) * 1_000_000).toInt())
      }
      val unitId = selectedUnit?.unitId?.ifBlank { selectedUnit.id }.orEmpty()
      val unitName = selectedUnit?.unitName.orEmpty()
      val unitPath = selectedUnit?.unitPath.orEmpty()
      val unitHierarchyIds = selectedUnit?.unitHierarchyIds.orEmpty().ifEmpty {
        if (unitId.isNotBlank()) listOf(unitId) else emptyList()
      }
      val cleanDept = department.trim().ifBlank { "Operations" }.take(80)
      val deptId = "dept_${cleanDept.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "ops" }}"

      val taskRef = orgCol(organizationId, COL_TASKS).document(taskId)
      val taskPayload = mutableMapOf<String, Any>(
        "organizationId" to organizationId,
        "taskCode" to taskCode,
        "title" to cleanTitle,
        "description" to description.trim().take(4000),
        "additionalInstructions" to additionalInstructions.trim().take(2000),
        "unitId" to unitId,
        "unitName" to unitName.take(120),
        "unitPath" to unitPath.take(500),
        "unitHierarchyIds" to unitHierarchyIds,
        "departmentId" to deptId,
        "createdBy" to actorUid,
        "createdByName" to actorProfile.name.ifBlank { "Manager" }.take(100),
        "assignedEmployeeIds" to assignedIds,
        "assignedEmployeeNames" to assignedNames,
        "teamId" to (team?.id ?: ""),
        "teamName" to (team?.name ?: "").take(80),
        "department" to cleanDept,
        "priority" to priority.name,
        "status" to TaskStatus.ASSIGNED.name,
        "deadlineAt" to deadlineTs,
        "estimatedDurationMinutes" to estimatedDurationMinutes.coerceAtLeast(0),
        "completionRemarks" to "",
        "attachmentLinks" to attachmentLinks.take(20),
        "evidenceLinks" to emptyList<String>(),
        "managerUids" to managerUids,
        "viewerUids" to viewerUids,
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp(),
      )
      if (scheduledStartTs != null) {
        taskPayload["scheduledStartAt"] = scheduledStartTs
      }

      val batch = db.batch()
      batch.set(taskRef, taskPayload)

      val taskModelForMsg = TaskItem(
        id = taskId,
        organizationId = organizationId,
        taskCode = taskCode,
        title = cleanTitle,
        department = cleanDept,
        unitId = unitId,
        unitName = unitName,
        priority = priority.name,
      )

      distinctAssignees.forEach { emp ->
        val empUid = emp.userId.ifBlank { emp.id }
        val assignmentId = "${taskCode}_$empUid".take(128)
        val assignmentRef = orgCol(organizationId, COL_TASK_ASSIGNMENTS).document(assignmentId)
        val mgrId = emp.reportingManagerId.ifBlank { team?.leaderId ?: actorUid }
        val assignViewerUids = (listOf(actorUid, empUid, mgrId) + managerUids).distinct().take(80)
        val assignUnitId = unitId.ifBlank { emp.primaryUnitId }
        val assignUnitName = unitName.ifBlank { emp.primaryUnitName }
        val assignHierarchy = unitHierarchyIds.ifEmpty { emp.unitHierarchyIds }

        val assignPayload = mutableMapOf<String, Any>(
          "organizationId" to organizationId,
          "taskId" to taskId,
          "taskCode" to taskCode,
          "taskTitle" to cleanTitle,
          "department" to cleanDept,
          "unitId" to assignUnitId,
          "unitName" to assignUnitName.take(120),
          "unitHierarchyIds" to assignHierarchy,
          "priority" to priority.name,
          "employeeId" to empUid,
          "employeeName" to emp.name.take(100),
          "employeeWhatsapp" to emp.whatsappNumber,
          "managerId" to mgrId,
          "createdBy" to actorUid,
          "status" to TaskStatus.ASSIGNED.name,
          "employeeRemarks" to "",
          "reviewRemarks" to "",
          "evidenceLinks" to emptyList<String>(),
          "viewerUids" to assignViewerUids,
          "deadlineAt" to deadlineTs,
          "estimatedDurationMinutes" to estimatedDurationMinutes.coerceAtLeast(0),
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        )
        if (scheduledStartTs != null) {
          assignPayload["scheduledStartAt"] = scheduledStartTs
        }
        batch.set(assignmentRef, assignPayload)
      }

      val eventRef = orgCol(organizationId, COL_TASK_EVENTS).document("evt_${UUID.randomUUID().toString().replace("-", "").take(12)}")
      batch.set(
        eventRef,
        mapOf(
          "organizationId" to organizationId,
          "taskId" to taskId,
          "taskCode" to taskCode,
          "assignmentId" to "",
          "actorId" to actorUid,
          "actorName" to actorProfile.name.ifBlank { "Manager" }.take(100),
          "actorRole" to actorProfile.tenantRoleEnum.toLegacyRole().name,
          "eventType" to "TASK_CREATED",
          "message" to "Created task $taskCode and assigned to ${assignedNames.joinToString(", ")}.".take(1000),
          "viewerUids" to viewerUids,
          "createdAt" to FieldValue.serverTimestamp(),
        ),
      )

      val waRuntime = runCatching { getBackendRuntimeConfig(organizationId) }.getOrNull()
      val shouldAutoSend = waRuntime?.autoSendOnTaskAssign ?: true
      val assigneeSummary = assignedNames.firstOrNull()?.let { first ->
        if (assignedNames.size > 1) "$first +${assignedNames.size - 1} others" else first
      } ?: team?.name ?: "Unassigned"
      var waSent = false
      var waLabel: String
      var waDetails: String

      if (!shouldAutoSend) {
        batch.commit().await()
        waLabel = "WhatsApp Auto-Send Disabled"
        waDetails = "Task saved. WhatsApp notification was skipped based on your settings."
      } else if (waRuntime != null && waRuntime.backendUrl.isNotBlank()) {
        batch.commit().await()
        val notifyRes = backendClient.notifyTaskAssignmentsDetailed(
          backendUrl = waRuntime.backendUrl,
          idToken = waRuntime.idToken,
          taskId = taskId,
          organizationId = organizationId,
        )
        if (notifyRes.isSuccess) {
          val nr = notifyRes.getOrThrow()
          waSent = nr.ok && nr.sentCount > 0 && nr.mode.equals("LIVE", ignoreCase = true)
          waLabel = when {
            waSent && nr.failedCount == 0 -> "WhatsApp Notification Sent"
            nr.sentCount > 0 && nr.failedCount > 0 -> "Partially Sent (${nr.sentCount} sent, ${nr.failedCount} failed)"
            nr.mode.equals("LIVE", ignoreCase = true) -> "WhatsApp Status: ${nr.deliveryStatus}"
            else -> "Logged in Mock Mode"
          }
          waDetails = nr.summary
        } else {
          val reason = notifyRes.exceptionOrNull()?.localizedMessage ?: "Backend unreachable"
          logLocalFallbackNotifications(
            organizationId = organizationId,
            distinctAssignees = distinctAssignees,
            taskModelForMsg = taskModelForMsg,
            taskId = taskId,
            taskCode = taskCode,
            actorUid = actorUid,
            managerUids = managerUids,
            teamLeaderId = team?.leaderId,
            overrideError = "Backend notify failed ($reason); fallback mock logged.",
          )
          waSent = false
          waLabel = "WhatsApp Not Sent"
          waDetails = "Task saved. WhatsApp dispatch could not complete ($reason)."
        }
      } else {
        distinctAssignees.forEach { emp ->
          val empUid = emp.userId.ifBlank { emp.id }
          val mgrId = emp.reportingManagerId.ifBlank { team?.leaderId ?: actorUid }
          val assignViewerUids = (listOf(actorUid, empUid, mgrId) + managerUids).distinct().take(80)
          val body = whatsAppService.buildTaskAssignedBody(taskModelForMsg, emp.name)
          val dispatchRes = whatsAppService.prepareDispatch(
            WhatsAppDispatchRequest(
              taskId = taskId,
              taskCode = taskCode,
              recipient = emp,
              templateName = "task_assignment",
              messageBody = body,
              createdBy = actorUid,
              viewerUids = assignViewerUids,
            ),
          )
          val msgRef = db.collection(COL_WHATSAPP_MESSAGES).document("wa_${UUID.randomUUID().toString().replace("-", "").take(12)}")
          batch.set(
            msgRef,
            mapOf(
              "organizationId" to organizationId,
              "taskId" to taskId,
              "taskCode" to taskCode,
              "recipientUserId" to empUid,
              "recipientName" to emp.name.take(100),
              "recipientPhoneE164" to emp.whatsappNumber,
              "direction" to "OUTBOUND",
              "templateName" to "task_assignment",
              "messageBody" to body.take(2000),
              "deliveryStatus" to dispatchRes.deliveryStatus,
              "mode" to dispatchRes.mode,
              "errorMessage" to dispatchRes.errorMessage.take(500),
              "createdBy" to actorUid,
              "viewerUids" to assignViewerUids,
              "createdAt" to FieldValue.serverTimestamp(),
            ),
          )
        }
        batch.commit().await()
        waSent = false
        waLabel = "WhatsApp Mock Mode"
        waDetails = "Task saved and logged locally. Connect Cloud Run WhatsApp backend in Settings for live delivery."
      }
      markSaved()
      Result.success(
        TaskCreationOutcome(
          taskCode = taskCode,
          taskTitle = cleanTitle,
          assigneeSummary = assigneeSummary,
          whatsappSent = waSent,
          whatsappStatusLabel = waLabel,
          whatsappDetails = waDetails,
        ),
      )
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      markFailed(e)
      handleFirestoreError(e, OperationType.CREATE, path)
      Result.failure(e)
    }
  }

  private suspend fun logLocalFallbackNotifications(
    organizationId: String,
    distinctAssignees: List<UserProfile>,
    taskModelForMsg: TaskItem,
    taskId: String,
    taskCode: String,
    actorUid: String,
    managerUids: List<String>,
    teamLeaderId: String?,
    overrideError: String,
  ) {
    val fallbackBatch = db.batch()
    distinctAssignees.forEach { emp ->
      val empUid = emp.userId.ifBlank { emp.id }
      val mgrId = emp.reportingManagerId.ifBlank { teamLeaderId ?: actorUid }
      val assignViewerUids = (listOf(actorUid, empUid, mgrId) + managerUids).distinct().take(80)
      val body = whatsAppService.buildTaskAssignedBody(taskModelForMsg, emp.name)
      val msgRef = db.collection(COL_WHATSAPP_MESSAGES).document("wa_${UUID.randomUUID().toString().replace("-", "").take(12)}")
      fallbackBatch.set(
        msgRef,
        mapOf(
          "organizationId" to organizationId,
          "taskId" to taskId,
          "taskCode" to taskCode,
          "recipientUserId" to empUid,
          "recipientName" to emp.name.take(100),
          "recipientPhoneE164" to emp.whatsappNumber,
          "direction" to "OUTBOUND",
          "templateName" to "task_assignment",
          "messageBody" to body.take(2000),
          "deliveryStatus" to "FAILED_BACKEND_CALL",
          "mode" to "MOCK_MODE",
          "errorMessage" to overrideError.take(500),
          "createdBy" to actorUid,
          "viewerUids" to assignViewerUids,
          "createdAt" to FieldValue.serverTimestamp(),
        ),
      )
    }
    runCatching { fallbackBatch.commit().await() }
  }

  // --- EMPLOYEE ASSIGNMENT PROGRESS & COMPLETION ---

  suspend fun updateAssignmentByEmployee(
    organizationId: String,
    actorProfile: UserProfile,
    assignment: TaskAssignment,
    newStatus: TaskStatus,
    remarks: String,
    evidenceLinks: List<String>,
    totalAssigneesCount: Int,
  ): Result<Unit> {
    require(organizationId.isNotBlank()) { "Select or create an organization first." }
    require(newStatus in setOf(TaskStatus.ACCEPTED, TaskStatus.IN_PROGRESS, TaskStatus.BLOCKED, TaskStatus.COMPLETION_SUBMITTED)) {
      "Employees cannot directly set status to ${newStatus.label}."
    }
    val path = "organizations/$organizationId/$COL_TASK_ASSIGNMENTS/${assignment.id}"
    return try {
      val actorUid = requireUserId()
      markSaving()
      val batch = db.batch()
      val assignRef = orgCol(organizationId, COL_TASK_ASSIGNMENTS).document(assignment.id)

      val updates = mutableMapOf<String, Any>(
        "status" to newStatus.name,
        "employeeRemarks" to remarks.trim().take(2000),
        "evidenceLinks" to evidenceLinks.take(20),
        "updatedAt" to FieldValue.serverTimestamp(),
      )
      if (newStatus == TaskStatus.ACCEPTED && assignment.acceptedAt == null) {
        updates["acceptedAt"] = FieldValue.serverTimestamp()
      }
      if (newStatus == TaskStatus.COMPLETION_SUBMITTED) {
        updates["submittedAt"] = FieldValue.serverTimestamp()
      }
      batch.update(assignRef, updates)

      if (totalAssigneesCount <= 1) {
        val taskRef = orgCol(organizationId, COL_TASKS).document(assignment.taskId)
        batch.update(
          taskRef,
          mapOf(
            "status" to newStatus.name,
            "completionRemarks" to remarks.trim().take(2000),
            "evidenceLinks" to evidenceLinks.take(20),
            "updatedAt" to FieldValue.serverTimestamp(),
          ),
        )
      }

      val eventRef = orgCol(organizationId, COL_TASK_EVENTS).document("evt_${UUID.randomUUID().toString().replace("-", "").take(12)}")
      val noteSuffix = if (remarks.isNotBlank()) " — \"${remarks.trim().take(200)}\"" else ""
      batch.set(
        eventRef,
        mapOf(
          "organizationId" to organizationId,
          "taskId" to assignment.taskId,
          "taskCode" to assignment.taskCode,
          "assignmentId" to assignment.id,
          "actorId" to actorUid,
          "actorName" to actorProfile.name.ifBlank { assignment.employeeName }.take(100),
          "actorRole" to actorProfile.tenantRoleEnum.toLegacyRole().name,
          "eventType" to "STATUS_${newStatus.name}",
          "message" to "${assignment.employeeName} updated status to ${newStatus.label}$noteSuffix".take(1000),
          "viewerUids" to assignment.viewerUids.take(80),
          "createdAt" to FieldValue.serverTimestamp(),
        ),
      )

      batch.commit().await()
      markSaved()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      markFailed(e)
      handleFirestoreError(e, OperationType.UPDATE, path)
      Result.failure(e)
    }
  }

  // --- MANAGER / ADMIN VERIFICATION (APPROVE / REJECT / CANCEL) ---

  suspend fun reviewAssignmentByManagerOrAdmin(
    organizationId: String,
    actorProfile: UserProfile,
    task: TaskItem,
    assignment: TaskAssignment,
    allAssignmentsForTask: List<TaskAssignment>,
    decision: TaskStatus,
    reviewRemarks: String,
  ): Result<Unit> {
    require(organizationId.isNotBlank()) { "Select or create an organization first." }
    require(decision in setOf(TaskStatus.APPROVED, TaskStatus.REJECTED, TaskStatus.CANCELLED)) {
      "Invalid verification status: ${decision.label}"
    }
    val path = "organizations/$organizationId/$COL_TASK_ASSIGNMENTS/${assignment.id}"
    return try {
      val actorUid = requireUserId()
      markSaving()
      var backendFailureNote: String? = null
      if (decision == TaskStatus.APPROVED || decision == TaskStatus.REJECTED) {
        val waRuntime = runCatching { getBackendRuntimeConfig(organizationId) }.getOrNull()
        if (waRuntime != null && waRuntime.backendUrl.isNotBlank()) {
          val backendRes = backendClient.reviewAssignment(
            backendUrl = waRuntime.backendUrl,
            idToken = waRuntime.idToken,
            taskId = task.id,
            assignmentId = assignment.id,
            decision = decision.name,
            reviewRemarks = reviewRemarks.trim(),
            organizationId = organizationId,
          )
          if (backendRes.isSuccess) {
            markSaved()
            return Result.success(Unit)
          }
          val err = backendRes.exceptionOrNull()
          if (err is BackendHttpException && err.statusCode in 400..499) {
            markFailed(err)
            return Result.failure(err)
          }
          backendFailureNote = "Backend unavailable (${err?.localizedMessage ?: "network error"}); decision saved locally without live WhatsApp notice."
        }
      }

      val batch = db.batch()
      val assignRef = orgCol(organizationId, COL_TASK_ASSIGNMENTS).document(assignment.id)

      val assignUpdates = mutableMapOf<String, Any>(
        "status" to decision.name,
        "reviewRemarks" to reviewRemarks.trim().take(2000),
        "updatedAt" to FieldValue.serverTimestamp(),
      )
      if (decision == TaskStatus.APPROVED) {
        assignUpdates["completedAt"] = FieldValue.serverTimestamp()
      }
      batch.update(assignRef, assignUpdates)

      val simulatedOthers = allAssignmentsForTask.filter { it.id != assignment.id }
      val allApproved = decision == TaskStatus.APPROVED &&
        simulatedOthers.all { it.statusEnum == TaskStatus.APPROVED }
      val taskUpdates = mutableMapOf<String, Any>(
        "updatedAt" to FieldValue.serverTimestamp(),
      )
      when {
        allApproved -> {
          taskUpdates["status"] = TaskStatus.APPROVED.name
          taskUpdates["completedAt"] = FieldValue.serverTimestamp()
          taskUpdates["completionRemarks"] = reviewRemarks.trim().take(2000)
        }
        decision == TaskStatus.REJECTED && allAssignmentsForTask.size <= 1 -> {
          taskUpdates["status"] = TaskStatus.REJECTED.name
        }
        decision == TaskStatus.CANCELLED && allAssignmentsForTask.size <= 1 -> {
          taskUpdates["status"] = TaskStatus.CANCELLED.name
        }
      }
      batch.update(orgCol(organizationId, COL_TASKS).document(task.id), taskUpdates)

      val eventRef = orgCol(organizationId, COL_TASK_EVENTS).document("evt_${UUID.randomUUID().toString().replace("-", "").take(12)}")
      batch.set(
        eventRef,
        mapOf(
          "organizationId" to organizationId,
          "taskId" to task.id,
          "taskCode" to task.taskCode,
          "assignmentId" to assignment.id,
          "actorId" to actorUid,
          "actorName" to actorProfile.name.ifBlank { "Reviewer" }.take(100),
          "actorRole" to actorProfile.tenantRoleEnum.toLegacyRole().name,
          "eventType" to "REVIEW_${decision.name}",
          "message" to "${actorProfile.name} marked ${assignment.employeeName}'s assignment as ${decision.label}. ${reviewRemarks.trim()}".trim().take(1000),
          "viewerUids" to task.viewerUids.take(80),
          "createdAt" to FieldValue.serverTimestamp(),
        ),
      )

      val body = whatsAppService.buildDecisionBody(
        taskCode = task.taskCode,
        taskTitle = task.title,
        approved = decision == TaskStatus.APPROVED,
        remarks = reviewRemarks.trim(),
      )
      val recipientStub = UserProfile(
        id = assignment.employeeId,
        userId = assignment.employeeId,
        name = assignment.employeeName,
        whatsappNumber = assignment.employeeWhatsapp,
      )
      val dispatch = whatsAppService.prepareDispatch(
        WhatsAppDispatchRequest(
          taskId = task.id,
          taskCode = task.taskCode,
          recipient = recipientStub,
          templateName = if (decision == TaskStatus.APPROVED) "task_approved" else "task_rejected",
          messageBody = body,
          createdBy = actorUid,
          viewerUids = assignment.viewerUids,
        ),
      )
      batch.set(
        db.collection(COL_WHATSAPP_MESSAGES).document("wa_${UUID.randomUUID().toString().replace("-", "").take(12)}"),
        mapOf(
          "organizationId" to organizationId,
          "taskId" to task.id,
          "taskCode" to task.taskCode,
          "recipientUserId" to assignment.employeeId,
          "recipientName" to assignment.employeeName.take(100),
          "recipientPhoneE164" to assignment.employeeWhatsapp,
          "direction" to "OUTBOUND",
          "templateName" to if (decision == TaskStatus.APPROVED) "task_approved" else "task_rejected",
          "messageBody" to body.take(2000),
          "deliveryStatus" to if (backendFailureNote != null) "FAILED_BACKEND_CALL" else dispatch.deliveryStatus,
          "mode" to dispatch.mode,
          "errorMessage" to (backendFailureNote ?: dispatch.errorMessage).take(500),
          "createdBy" to actorUid,
          "viewerUids" to assignment.viewerUids.take(80),
          "createdAt" to FieldValue.serverTimestamp(),
        ),
      )

      batch.commit().await()
      markSaved()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      markFailed(e)
      handleFirestoreError(e, OperationType.UPDATE, path)
      Result.failure(e)
    }
  }

  // --- DEADLINE, PRIORITY, REASSIGNMENT, COMMENTS, REMINDERS ---

  suspend fun updateTaskPriorityAndDeadline(
    organizationId: String,
    actorProfile: UserProfile,
    task: TaskItem,
    assignments: List<TaskAssignment>,
    newPriority: TaskPriority,
    newDeadlineMillis: Long,
  ): Result<Unit> {
    require(organizationId.isNotBlank()) { "Select or create an organization first." }
    val path = "organizations/$organizationId/$COL_TASKS/${task.id}"
    return try {
      val actorUid = requireUserId()
      markSaving()
      val deadlineTs = Timestamp(newDeadlineMillis / 1000, ((newDeadlineMillis % 1000) * 1_000_000).toInt())
      val batch = db.batch()
      batch.update(
        orgCol(organizationId, COL_TASKS).document(task.id),
        mapOf(
          "priority" to newPriority.name,
          "deadlineAt" to deadlineTs,
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
      assignments.forEach { a ->
        batch.update(
          orgCol(organizationId, COL_TASK_ASSIGNMENTS).document(a.id),
          mapOf(
            "priority" to newPriority.name,
            "deadlineAt" to deadlineTs,
            "updatedAt" to FieldValue.serverTimestamp(),
          ),
        )
      }
      batch.set(
        orgCol(organizationId, COL_TASK_EVENTS).document("evt_${UUID.randomUUID().toString().replace("-", "").take(12)}"),
        mapOf(
          "organizationId" to organizationId,
          "taskId" to task.id,
          "taskCode" to task.taskCode,
          "assignmentId" to "",
          "actorId" to actorUid,
          "actorName" to actorProfile.name.ifBlank { "Manager" }.take(100),
          "actorRole" to actorProfile.tenantRoleEnum.toLegacyRole().name,
          "eventType" to "TASK_UPDATED",
          "message" to "Updated priority to ${newPriority.label} and deadline.".take(1000),
          "viewerUids" to task.viewerUids.take(80),
          "createdAt" to FieldValue.serverTimestamp(),
        ),
      )
      batch.commit().await()
      markSaved()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      markFailed(e)
      handleFirestoreError(e, OperationType.UPDATE, path)
      Result.failure(e)
    }
  }

  suspend fun reassignTaskToEmployee(
    organizationId: String,
    actorProfile: UserProfile,
    task: TaskItem,
    newEmployee: UserProfile,
  ): Result<Unit> {
    require(organizationId.isNotBlank()) { "Select or create an organization first." }
    val path = "organizations/$organizationId/$COL_TASKS/${task.id}"
    return try {
      val actorUid = requireUserId()
      markSaving()
      val empUid = newEmployee.userId.ifBlank { newEmployee.id }
      val updatedEmpIds = (task.assignedEmployeeIds + empUid).distinct().take(50)
      val updatedEmpNames = if (task.assignedEmployeeIds.contains(empUid)) {
        task.assignedEmployeeNames
      } else {
        (task.assignedEmployeeNames + newEmployee.name.take(100)).take(50)
      }
      val updatedViewers = (task.viewerUids + empUid).distinct().take(80)

      val batch = db.batch()
      batch.update(
        orgCol(organizationId, COL_TASKS).document(task.id),
        mapOf(
          "assignedEmployeeIds" to updatedEmpIds,
          "assignedEmployeeNames" to updatedEmpNames,
          "viewerUids" to updatedViewers,
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )

      val assignmentId = "${task.taskCode}_$empUid".take(128)
      val mgrId = newEmployee.reportingManagerId.ifBlank { actorUid }
      val assignViewers = (listOf(actorUid, empUid, mgrId) + task.managerUids).distinct().take(80)
      batch.set(
        orgCol(organizationId, COL_TASK_ASSIGNMENTS).document(assignmentId),
        mapOf(
          "organizationId" to organizationId,
          "taskId" to task.id,
          "taskCode" to task.taskCode,
          "taskTitle" to task.title,
          "department" to task.department,
          "priority" to task.priority,
          "employeeId" to empUid,
          "employeeName" to newEmployee.name.take(100),
          "employeeWhatsapp" to newEmployee.whatsappNumber,
          "managerId" to mgrId,
          "createdBy" to actorUid,
          "status" to TaskStatus.ASSIGNED.name,
          "employeeRemarks" to "",
          "reviewRemarks" to "",
          "evidenceLinks" to emptyList<String>(),
          "viewerUids" to assignViewers,
          "deadlineAt" to (task.deadlineAt ?: Timestamp.now()),
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )

      batch.set(
        orgCol(organizationId, COL_TASK_EVENTS).document("evt_${UUID.randomUUID().toString().replace("-", "").take(12)}"),
        mapOf(
          "organizationId" to organizationId,
          "taskId" to task.id,
          "taskCode" to task.taskCode,
          "assignmentId" to assignmentId,
          "actorId" to actorUid,
          "actorName" to actorProfile.name.ifBlank { "Manager" }.take(100),
          "actorRole" to actorProfile.tenantRoleEnum.toLegacyRole().name,
          "eventType" to "REASSIGNED",
          "message" to "Assigned ${newEmployee.name} to task ${task.taskCode}.".take(1000),
          "viewerUids" to updatedViewers,
          "createdAt" to FieldValue.serverTimestamp(),
        ),
      )

      batch.commit().await()
      val waRuntime = runCatching { getBackendRuntimeConfig(organizationId) }.getOrNull()
      if (waRuntime != null && waRuntime.autoSendOnTaskAssign && waRuntime.backendUrl.isNotBlank()) {
        backendClient.notifyTaskAssignments(
          backendUrl = waRuntime.backendUrl,
          idToken = waRuntime.idToken,
          taskId = task.id,
          assignmentIds = listOf(assignmentId),
          organizationId = organizationId,
        )
      }
      markSaved()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      markFailed(e)
      handleFirestoreError(e, OperationType.UPDATE, path)
      Result.failure(e)
    }
  }

  suspend fun addTaskComment(
    organizationId: String,
    actorProfile: UserProfile,
    task: TaskItem,
    comment: String,
  ): Result<Unit> {
    require(organizationId.isNotBlank()) { "Select or create an organization first." }
    val clean = comment.trim().take(1000)
    require(clean.isNotEmpty()) { "Comment cannot be empty." }
    val eventId = "evt_${UUID.randomUUID().toString().replace("-", "").take(12)}"
    val path = "organizations/$organizationId/$COL_TASK_EVENTS/$eventId"
    return try {
      val actorUid = requireUserId()
      markSaving()
      orgCol(organizationId, COL_TASK_EVENTS).document(eventId).set(
        mapOf(
          "organizationId" to organizationId,
          "taskId" to task.id,
          "taskCode" to task.taskCode,
          "assignmentId" to "",
          "actorId" to actorUid,
          "actorName" to actorProfile.name.ifBlank { "Team Member" }.take(100),
          "actorRole" to actorProfile.tenantRoleEnum.toLegacyRole().name,
          "eventType" to "COMMENT_ADDED",
          "message" to clean,
          "viewerUids" to task.viewerUids.take(80),
          "createdAt" to FieldValue.serverTimestamp(),
        ),
      ).await()
      markSaved()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      markFailed(e)
      handleFirestoreError(e, OperationType.CREATE, path)
      Result.failure(e)
    }
  }

  suspend fun sendReminderMock(
    organizationId: String,
    actorProfile: UserProfile,
    task: TaskItem,
    assignment: TaskAssignment,
  ): Result<String> {
    require(organizationId.isNotBlank()) { "Select or create an organization first." }
    val msgId = "wa_${UUID.randomUUID().toString().replace("-", "").take(12)}"
    val path = "$COL_WHATSAPP_MESSAGES/$msgId"
    return try {
      val actorUid = requireUserId()
      markSaving()
      val waRuntime = runCatching { getBackendRuntimeConfig(organizationId) }.getOrNull()
      var backendFailureMessage: String? = null
      if (waRuntime != null && waRuntime.backendUrl.isNotBlank()) {
        val backendRes = backendClient.sendReminder(
          backendUrl = waRuntime.backendUrl,
          idToken = waRuntime.idToken,
          taskId = task.id,
          assignmentId = assignment.id,
          organizationId = organizationId,
        )
        if (backendRes.isSuccess) {
          markSaved()
          return backendRes
        }
        val err = backendRes.exceptionOrNull()
        if (err is BackendHttpException && err.statusCode in 400..499) {
          markFailed(err)
          return Result.failure(err)
        }
        backendFailureMessage = "Backend unavailable (${err?.localizedMessage ?: "network error"})."
      }

      val recipient = UserProfile(
        id = assignment.employeeId,
        userId = assignment.employeeId,
        name = assignment.employeeName,
        whatsappNumber = assignment.employeeWhatsapp,
      )
      val body = whatsAppService.buildReminderBody(task, assignment.employeeName)
      val dispatch = whatsAppService.prepareDispatch(
        WhatsAppDispatchRequest(
          taskId = task.id,
          taskCode = task.taskCode,
          recipient = recipient,
          templateName = "task_reminder",
          messageBody = body,
          createdBy = actorUid,
          viewerUids = assignment.viewerUids,
        ),
      )

      val batch = db.batch()
      batch.set(
        db.collection(COL_WHATSAPP_MESSAGES).document(msgId),
        mapOf(
          "organizationId" to organizationId,
          "taskId" to task.id,
          "taskCode" to task.taskCode,
          "recipientUserId" to assignment.employeeId,
          "recipientName" to assignment.employeeName.take(100),
          "recipientPhoneE164" to assignment.employeeWhatsapp,
          "direction" to "OUTBOUND",
          "templateName" to "task_reminder",
          "messageBody" to body.take(2000),
          "deliveryStatus" to if (backendFailureMessage != null) "FAILED_BACKEND_CALL" else dispatch.deliveryStatus,
          "mode" to dispatch.mode,
          "errorMessage" to (backendFailureMessage ?: dispatch.errorMessage).take(500),
          "createdBy" to actorUid,
          "viewerUids" to assignment.viewerUids.take(80),
          "createdAt" to FieldValue.serverTimestamp(),
        ),
      )
      batch.set(
        orgCol(organizationId, COL_TASK_EVENTS).document("evt_${UUID.randomUUID().toString().replace("-", "").take(12)}"),
        mapOf(
          "organizationId" to organizationId,
          "taskId" to task.id,
          "taskCode" to task.taskCode,
          "assignmentId" to assignment.id,
          "actorId" to actorUid,
          "actorName" to actorProfile.name.ifBlank { "Manager" }.take(100),
          "actorRole" to actorProfile.tenantRoleEnum.toLegacyRole().name,
          "eventType" to "REMINDER_SENT",
          "message" to (
            if (backendFailureMessage != null) {
              "WhatsApp reminder failed for ${assignment.employeeName}: $backendFailureMessage"
            } else {
              "Logged WhatsApp reminder (MOCK MODE) for ${assignment.employeeName}."
            }
          ).take(1000),
          "viewerUids" to task.viewerUids.take(80),
          "createdAt" to FieldValue.serverTimestamp(),
        ),
      )
      batch.commit().await()
      if (backendFailureMessage != null) {
        val err = IllegalStateException(backendFailureMessage)
        markFailed(err)
        Result.failure(err)
      } else {
        markSaved()
        Result.success(dispatch.errorMessage)
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      markFailed(e)
      handleFirestoreError(e, OperationType.CREATE, path)
      Result.failure(e)
    }
  }

  // --- SYSTEM SETTINGS & WHATSAPP CONFIG ---

  suspend fun saveWhatsappConfig(
    organizationId: String,
    businessPhoneRaw: String,
    backendServiceUrl: String,
    webhookEndpoint: String,
    autoSendOnAssign: Boolean,
  ): Result<String> {
    require(organizationId.isNotBlank()) { "Select or create an organization first." }
    val normalizedPhone = PhoneFormatUtils.normalizeToE164(businessPhoneRaw)
    require(PhoneFormatUtils.isValidE164OrEmpty(normalizedPhone)) {
      "Business phone must be valid E.164 format (e.g., +919876543210)."
    }
    val cleanBackend = backendServiceUrl.trim().trimEnd('/').take(300)
    if (cleanBackend.isNotEmpty()) {
      require(
        cleanBackend.startsWith("https://") ||
          cleanBackend.startsWith("http://10.0.2.2") ||
          cleanBackend.startsWith("http://127.0.0.1"),
      ) {
        "Backend Service URL must start with https://"
      }
    }
    val cleanWebhook = webhookEndpoint.trim().take(300)

    val path = "organizations/$organizationId/$SUB_WHATSAPP_CONNECTIONS/$DOC_WHATSAPP_CONN_DEFAULT"
    return try {
      val actorUid = requireUserId()
      markSaving()

      val batch = db.batch()
      batch.set(
        orgCol(organizationId, SUB_WHATSAPP_CONNECTIONS).document(DOC_WHATSAPP_CONN_DEFAULT),
        mapOf(
          "connectionId" to DOC_WHATSAPP_CONN_DEFAULT,
          "organizationId" to organizationId,
          "businessPhoneNumber" to normalizedPhone,
          "backendServiceUrl" to cleanBackend,
          "webhookEndpoint" to cleanWebhook,
          "autoSendOnTaskAssign" to autoSendOnAssign,
          "updatedBy" to actorUid,
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
        SetOptions.merge(),
      )
      batch.set(
        orgCol(organizationId, SUB_SETTINGS).document(DOC_WHATSAPP_CONFIG),
        mapOf(
          "settingType" to "WHATSAPP_CONFIG",
          "organizationId" to organizationId,
          "businessPhoneNumber" to normalizedPhone,
          "backendServiceUrl" to cleanBackend,
          "webhookEndpoint" to cleanWebhook,
          "autoSendOnTaskAssign" to autoSendOnAssign,
          "updatedBy" to actorUid,
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
        SetOptions.merge(),
      )
      batch.commit().await()

      backendPreferencesStore?.saveSettings(
        backendServiceUrl = cleanBackend,
        webhookEndpoint = cleanWebhook,
        businessPhoneNumber = normalizedPhone,
        autoSendOnTaskAssign = autoSendOnAssign,
      )
      markSaved()
      Result.success("WhatsApp backend settings saved to Firestore & DataStore.")
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      markFailed(e)
      handleFirestoreError(e, OperationType.WRITE, path)
      Result.failure(e)
    }
  }

  suspend fun checkBackendHealth(
    organizationId: String? = null,
    backendUrlOverride: String? = null,
  ): Result<BackendHealthReport> {
    return try {
      val user = auth.currentUser ?: throw IllegalStateException("Not signed in")
      val url = resolveBackendUrl(backendUrlOverride, organizationId = organizationId)
      require(url.isNotBlank()) { "Enter and save your Cloud Run Backend Service URL first." }
      val token = user.getIdToken(false).await()?.token
        ?: throw IllegalStateException("Unable to fetch Firebase ID token.")
      backendClient.checkHealth(url, token, organizationId)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  suspend fun fetchIntegrationHealth(
    organizationId: String? = null,
    backendUrlOverride: String? = null,
  ): Result<IntegrationHealthReport> {
    return try {
      val user = auth.currentUser ?: throw IllegalStateException("Not signed in")
      val url = resolveBackendUrl(backendUrlOverride, organizationId = organizationId)
      require(url.isNotBlank()) { "Enter and save your Cloud Run Backend Service URL first." }
      val token = user.getIdToken(false).await()?.token
        ?: throw IllegalStateException("Unable to fetch Firebase ID token.")
      val waRes = backendClient.checkWhatsappHealth(url, token, organizationId)
      val fullRes = backendClient.fetchFullIntegrationHealth(url, token, organizationId)
      val waHealth = waRes.getOrNull()
      val fullHealth = fullRes.getOrNull()
      when {
        fullHealth != null && waHealth != null -> Result.success(
          fullHealth.copy(
            backendStatus = waHealth.backendStatus.ifBlank { fullHealth.backendStatus },
            phoneNumberIdConfigured = fullHealth.phoneNumberIdConfigured || waHealth.phoneNumberIdConfigured,
            graphApiVersion = fullHealth.graphApiVersion.ifBlank { waHealth.graphApiVersion },
            lastTestMessageId = waHealth.lastTestMessageId ?: fullHealth.lastTestMessageId,
            lastTestDeliveryStatus = waHealth.lastTestDeliveryStatus ?: fullHealth.lastTestDeliveryStatus,
            lastTestRecipient = waHealth.lastTestRecipient ?: fullHealth.lastTestRecipient,
            lastTestError = waHealth.lastTestError ?: fullHealth.lastTestError,
          ),
        )
        fullHealth != null -> Result.success(fullHealth)
        waHealth != null -> {
          val fullErr = fullRes.exceptionOrNull()?.localizedMessage.orEmpty()
          val mergedDetails = if (fullErr.isNotBlank()) {
            "Cloud Run reachable (${waHealth.providerMode}). Full AI/ASR diagnostics unavailable: $fullErr"
          } else {
            waHealth.details
          }
          Result.success(waHealth.copy(details = mergedDetails))
        }
        else -> Result.failure(
          fullRes.exceptionOrNull()
            ?: waRes.exceptionOrNull()
            ?: IllegalStateException("Backend health check failed."),
        )
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  // --- ROUTING RULES & VOICE AI TASK APIS ---

  suspend fun saveRoutingRule(
    organizationId: String,
    existingId: String?,
    name: String,
    department: String,
    requiredDesignation: String,
    requiredSkills: List<String>,
    preferredEmployeeIds: List<String>,
    priority: Int,
    autoAssignEnabled: Boolean,
    maxOpenTasksThreshold: Int,
    preferSameDepartment: Boolean,
    preferAvailableOnly: Boolean,
    active: Boolean,
  ): Result<Unit> {
    require(organizationId.isNotBlank()) { "Select or create an organization first." }
    val cleanName = name.trim().take(100)
    require(cleanName.isNotEmpty()) { "Rule name is required." }
    val ruleId = existingId?.takeIf { it.isNotBlank() } ?: "rule_${UUID.randomUUID().toString().replace("-", "").take(12)}"
    val path = "organizations/$organizationId/$COL_ROUTING_RULES/$ruleId"
    return try {
      val actorUid = requireUserId()
      markSaving()
      val docRef = orgCol(organizationId, COL_ROUTING_RULES).document(ruleId)
      val cleanSkills = requiredSkills.map { it.trim().take(60) }.filter { it.isNotEmpty() }.distinct().take(20)
      val cleanPrefs = preferredEmployeeIds.distinct().take(30)
      val boundedPriority = priority.coerceIn(0, 1000)
      val boundedMax = maxOpenTasksThreshold.coerceIn(1, 100)

      if (existingId.isNullOrBlank()) {
        docRef.set(
          mapOf(
            "ruleId" to ruleId,
            "organizationId" to organizationId,
            "name" to cleanName,
            "department" to department.trim().take(80),
            "requiredDesignation" to requiredDesignation.trim().take(80),
            "requiredSkills" to cleanSkills,
            "preferredEmployeeIds" to cleanPrefs,
            "priority" to boundedPriority,
            "autoAssignEnabled" to autoAssignEnabled,
            "maxOpenTasksThreshold" to boundedMax,
            "preferSameDepartment" to preferSameDepartment,
            "preferAvailableOnly" to preferAvailableOnly,
            "active" to active,
            "createdBy" to actorUid,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp(),
          ),
        ).await()
      } else {
        docRef.update(
          mapOf(
            "name" to cleanName,
            "department" to department.trim().take(80),
            "requiredDesignation" to requiredDesignation.trim().take(80),
            "requiredSkills" to cleanSkills,
            "preferredEmployeeIds" to cleanPrefs,
            "priority" to boundedPriority,
            "autoAssignEnabled" to autoAssignEnabled,
            "maxOpenTasksThreshold" to boundedMax,
            "preferSameDepartment" to preferSameDepartment,
            "preferAvailableOnly" to preferAvailableOnly,
            "active" to active,
            "updatedAt" to FieldValue.serverTimestamp(),
          ),
        ).await()
      }
      markSaved()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      markFailed(e)
      handleFirestoreError(e, OperationType.WRITE, path)
      Result.failure(e)
    }
  }

  suspend fun deleteRoutingRule(organizationId: String, ruleId: String): Result<Unit> {
    require(organizationId.isNotBlank()) { "Select or create an organization first." }
    val path = "organizations/$organizationId/$COL_ROUTING_RULES/$ruleId"
    return try {
      requireUserId()
      markSaving()
      orgCol(organizationId, COL_ROUTING_RULES).document(ruleId).delete().await()
      markSaved()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      markFailed(e)
      handleFirestoreError(e, OperationType.DELETE, path)
      Result.failure(e)
    }
  }

  suspend fun saveAutomationSettings(
    organizationId: String,
    autoAssignMode: Boolean,
    requireManagerVerification: Boolean,
  ): Result<Unit> {
    require(organizationId.isNotBlank()) { "Select or create an organization first." }
    val path = "organizations/$organizationId/$SUB_SETTINGS/$DOC_GLOBAL_INTEGRATION"
    return try {
      val actorUid = requireUserId()
      markSaving()
      orgCol(organizationId, SUB_SETTINGS).document(DOC_GLOBAL_INTEGRATION).set(
        mapOf(
          "settingType" to "INTEGRATION_HEALTH",
          "organizationId" to organizationId,
          "autoAssignMode" to autoAssignMode,
          "requireManagerVerificationForCompletion" to requireManagerVerification,
          "updatedBy" to actorUid,
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
        SetOptions.merge(),
      ).await()
      markSaved()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      markFailed(e)
      handleFirestoreError(e, OperationType.WRITE, path)
      Result.failure(e)
    }
  }

  suspend fun processVoiceTask(
    organizationId: String,
    audioFile: File?,
    transcriptOverride: String,
    languageCode: String,
  ): Result<VoiceTaskDraftResult> {
    return try {
      val runtime = getBackendRuntimeConfig(organizationId)
        ?: throw IllegalStateException("Please sign in first.")
      require(runtime.backendUrl.isNotBlank()) {
        "Configure your Cloud Run Backend Service URL in WhatsApp Settings before using AI Voice Task Creation."
      }
      backendClient.processVoiceTask(
        backendUrl = runtime.backendUrl,
        idToken = runtime.idToken,
        audioFile = audioFile,
        transcriptOverride = transcriptOverride,
        languageCode = languageCode,
        organizationId = organizationId,
      )
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  suspend fun recomputeRouting(
    organizationId: String,
    extraction: VoiceTaskExtraction,
  ): Result<RoutingRecommendation> {
    return try {
      val runtime = getBackendRuntimeConfig(organizationId)
        ?: throw IllegalStateException("Please sign in first.")
      require(runtime.backendUrl.isNotBlank()) {
        "Backend Service URL is not configured."
      }
      backendClient.recommendRouting(
        backendUrl = runtime.backendUrl,
        idToken = runtime.idToken,
        extraction = extraction,
        organizationId = organizationId,
      )
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  suspend fun confirmVoiceTaskDraft(
    organizationId: String,
    draftId: String,
    title: String,
    description: String,
    additionalInstructions: String,
    department: String,
    requiredDesignation: String,
    requiredSkills: List<String>,
    location: String,
    completionEvidenceRequired: Boolean,
    priority: TaskPriority,
    deadlineIso: String,
    assignedEmployeeIds: List<String>,
    teamId: String,
    teamName: String,
    transcript: String,
    autoSendWhatsapp: Boolean,
  ): Result<Pair<String, String>> {
    return try {
      val runtime = getBackendRuntimeConfig(organizationId)
        ?: throw IllegalStateException("Please sign in first.")
      require(runtime.backendUrl.isNotBlank()) {
        "Backend Service URL is not configured."
      }
      markSaving()
      val res = backendClient.confirmVoiceTask(
        backendUrl = runtime.backendUrl,
        idToken = runtime.idToken,
        draftId = draftId,
        title = title,
        description = description,
        additionalInstructions = additionalInstructions,
        department = department,
        requiredDesignation = requiredDesignation,
        requiredSkills = requiredSkills,
        location = location,
        completionEvidenceRequired = completionEvidenceRequired,
        priority = priority,
        deadlineIso = deadlineIso,
        assignedEmployeeIds = assignedEmployeeIds,
        teamId = teamId,
        teamName = teamName,
        transcript = transcript,
        autoSendWhatsapp = autoSendWhatsapp,
        organizationId = organizationId,
      )
      res.onSuccess { markSaved() }.onFailure { markFailed(it) }
      res
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      markFailed(e)
      Result.failure(e)
    }
  }

  suspend fun cancelVoiceTaskDraft(organizationId: String, draftId: String): Result<Unit> {
    return try {
      if (draftId.isBlank()) return Result.success(Unit)
      val runtime = getBackendRuntimeConfig(organizationId) ?: return Result.success(Unit)
      if (runtime.backendUrl.isBlank()) return Result.success(Unit)
      backendClient.cancelVoiceTaskDraft(runtime.backendUrl, runtime.idToken, draftId, organizationId)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  suspend fun sendBackendTestMessage(
    organizationId: String?,
    backendUrlOverride: String?,
    toPhoneRaw: String,
  ): Result<WhatsappTestDispatchResult> {
    return try {
      val user = auth.currentUser ?: throw IllegalStateException("Not signed in")
      val normalized = PhoneFormatUtils.normalizeToE164(toPhoneRaw)
      require(normalized.isNotBlank() && PhoneFormatUtils.isValidE164OrEmpty(normalized)) {
        "Enter a valid E.164 recipient WhatsApp number (e.g., +919876543210)."
      }
      val url = resolveBackendUrl(backendUrlOverride, organizationId = organizationId)
      require(url.isNotBlank()) { "Enter and save your Cloud Run Backend Service URL first." }
      val token = user.getIdToken(false).await()?.token
        ?: throw IllegalStateException("Unable to fetch Firebase ID token.")
      backendClient.sendTestMessage(url, token, normalized, organizationId)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  suspend fun addDepartment(
    organizationId: String,
    existingDepartments: List<String>,
    newDepartment: String,
    departmentCode: String = "",
    unitId: String = "",
    unitName: String = "",
  ): Result<Unit> {
    require(organizationId.isNotBlank()) { "Select or create an organization first." }
    val clean = newDepartment.trim().take(80)
    require(clean.isNotEmpty()) { "Department name cannot be empty." }
    require(existingDepartments.none { it.equals(clean, ignoreCase = true) }) {
      "Department '$clean' already exists in this organization."
    }
    val path = "organizations/$organizationId/$COL_DEPARTMENTS"
    return try {
      val actorUid = requireUserId()
      markSaving()
      val updated = (existingDepartments + clean).distinct().take(40)
      val deptSlug = "dept_${clean.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "dept" }}"
      val cleanCode = departmentCode.trim().ifBlank {
        clean.take(6).uppercase().replace(Regex("[^A-Z0-9]"), "")
      }.take(40)

      val batch = db.batch()
      batch.set(
        orgCol(organizationId, SUB_SETTINGS).document(DOC_DEPARTMENTS),
        mapOf(
          "settingType" to "DEPARTMENTS",
          "organizationId" to organizationId,
          "departments" to updated,
          "updatedBy" to actorUid,
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
      batch.set(
        orgCol(organizationId, COL_DEPARTMENTS).document(deptSlug),
        buildMap<String, Any> {
          put("departmentId", deptSlug)
          put("organizationId", organizationId)
          put("name", clean)
          put("departmentCode", cleanCode)
          if (unitId.isNotBlank()) put("unitId", unitId.trim())
          if (unitName.isNotBlank()) put("unitName", unitName.trim().take(120))
          put("active", true)
          put("createdBy", actorUid)
          put("createdAt", FieldValue.serverTimestamp())
          put("updatedAt", FieldValue.serverTimestamp())
        },
      )
      batch.commit().await()
      markSaved()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      markFailed(e)
      handleFirestoreError(e, OperationType.WRITE, path)
      Result.failure(e)
    }
  }

  suspend fun fetchOperationalReportSummary(
    organizationId: String,
    tasks: List<TaskItem>,
    users: List<UserProfile>,
    waMessages: List<WhatsappMessageLog>,
    unitIdFilter: String = "",
    departmentFilter: String = "",
  ): OperationalReportSummary {
    val runtime = runCatching { getBackendRuntimeConfig(organizationId) }.getOrNull()
    if (runtime != null && runtime.backendUrl.isNotBlank() && runtime.idToken.isNotBlank()) {
      val res = backendClient.getOperationalReportSummary(
        backendUrl = runtime.backendUrl,
        idToken = runtime.idToken,
        orgId = organizationId,
        unitIdFilter = unitIdFilter,
        departmentFilter = departmentFilter,
      )
      if (res.isSuccess) return res.getOrThrow()
    }

    val filteredTasks = tasks.filter { t ->
      val unitMatch = unitIdFilter.isBlank() ||
        t.unitId == unitIdFilter ||
        unitIdFilter in t.unitHierarchyIds
      val deptMatch = departmentFilter.isBlank() ||
        t.department.equals(departmentFilter, ignoreCase = true)
      unitMatch && deptMatch
    }
    var assigned = 0
    var accepted = 0
    var inProgress = 0
    var blocked = 0
    var completed = 0
    var overdue = 0
    var pendingApproval = 0
    var totalDurationMins = 0L
    var durationCount = 0

    val byDept = linkedMapOf<String, Triple<Int, Int, Int>>()
    val byUnit = linkedMapOf<String, Pair<String, Triple<Int, Int, Int>>>()
    val byEmp = linkedMapOf<String, Pair<String, Triple<Int, Int, Int>>>()

    filteredTasks.forEach { t ->
      when (t.statusEnum) {
        TaskStatus.ASSIGNED -> assigned++
        TaskStatus.ACCEPTED -> accepted++
        TaskStatus.IN_PROGRESS -> inProgress++
        TaskStatus.BLOCKED -> blocked++
        TaskStatus.COMPLETION_SUBMITTED -> pendingApproval++
        TaskStatus.COMPLETED, TaskStatus.APPROVED -> {
          completed++
          val cAt = t.createdAt?.toDate()?.time ?: 0L
          val dAt = t.completedAt?.toDate()?.time ?: 0L
          if (cAt > 0L && dAt > cAt) {
            totalDurationMins += (dAt - cAt) / 60000L
            durationCount++
          }
        }
        else -> Unit
      }
      val isOver = t.isOverdue()
      if (isOver) overdue++
      val isDone = t.statusEnum == TaskStatus.COMPLETED || t.statusEnum == TaskStatus.APPROVED

      val dKey = t.department.ifBlank { "General" }
      val prevD = byDept[dKey] ?: Triple(0, 0, 0)
      byDept[dKey] = Triple(prevD.first + 1, prevD.second + if (isDone) 1 else 0, prevD.third + if (isOver) 1 else 0)

      val uKey = t.unitId.ifBlank { "org_root" }
      val prevU = byUnit[uKey] ?: (t.unitName.ifBlank { "Organisation Root" } to Triple(0, 0, 0))
      val prevUC = prevU.second
      byUnit[uKey] = prevU.first to Triple(prevUC.first + 1, prevUC.second + if (isDone) 1 else 0, prevUC.third + if (isOver) 1 else 0)

      t.assignedEmployeeIds.forEachIndexed { idx, eid ->
        val eName = t.assignedEmployeeNames.getOrNull(idx) ?: eid
        val prevE = byEmp[eid] ?: (eName to Triple(0, 0, 0))
        val prevEC = prevE.second
        byEmp[eid] = prevE.first to Triple(prevEC.first + 1, prevEC.second + if (isDone) 1 else 0, prevEC.third + if (isOver) 1 else 0)
      }
    }

    val scopedEmployees = users.count { u ->
      unitIdFilter.isBlank() || u.primaryUnitId == unitIdFilter || unitIdFilter in u.unitHierarchyIds
    }

    return OperationalReportSummary(
      organizationId = organizationId,
      employeeCount = scopedEmployees,
      totalTasks = filteredTasks.size,
      assignedCount = assigned,
      acceptedCount = accepted,
      inProgressCount = inProgress,
      blockedCount = blocked,
      completedCount = completed,
      overdueCount = overdue,
      pendingApprovalCount = pendingApproval,
      averageCompletionMinutes = if (durationCount > 0) (totalDurationMins / durationCount).toInt() else 0,
      whatsappDeliveryFailures = waMessages.count { it.deliveryStatus.startsWith("FAILED") },
      byDepartment = byDept.map { (k, v) -> DepartmentMetricBreakdown(k, v.first, v.second, v.third) },
      byUnit = byUnit.map { (k, v) -> UnitMetricBreakdown(k, v.first, v.second.first, v.second.second, v.second.third) },
      byEmployee = byEmp.map { (k, v) -> EmployeeMetricBreakdown(k, v.first, v.second.first, v.second.second, v.second.third) },
    )
  }

  // --- FIREBASE STORAGE UPLOAD ---

  suspend fun uploadAttachmentOrEvidence(
    uri: Uri,
    folder: String,
    contentResolver: ContentResolver,
  ): Result<String> {
    return try {
      val uid = requireUserId()
      val fileName = resolveFileName(contentResolver, uri)
      val ref = storage.reference.child("$folder/$uid/${UUID.randomUUID()}_$fileName")
      ref.putFile(uri).await()
      val downloadUrl = ref.downloadUrl.await().toString()
      Result.success(downloadUrl)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Result.failure(
        IllegalStateException(
          "Firebase Storage upload failed (${e.localizedMessage ?: "check Storage rules/bucket in Firebase Console"}).",
        ),
      )
    }
  }

  private fun resolveFileName(contentResolver: ContentResolver, uri: Uri): String {
    var name = "file_${System.currentTimeMillis()}"
    contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
      if (cursor.moveToFirst()) {
        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (idx >= 0) {
          val found = cursor.getString(idx)
          if (!found.isNullOrBlank()) name = found.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        }
      }
    }
    return name
  }

  private fun unwrapAndLog(
    error: Throwable,
    op: OperationType,
    path: String,
    expectedUid: String?,
  ) {
    val firestoreError = generateSequence(error) { it.cause }
      .filterIsInstance<FirebaseFirestoreException>()
      .firstOrNull()
    if (firestoreError == null && error is CancellationException) throw error
    val exceptionToLog = firestoreError ?: (error as? Exception)
    if (exceptionToLog != null && auth.currentUser?.uid == expectedUid) {
      handleFirestoreError(exceptionToLog, op, path)
    }
  }

  companion object {
    const val BOOTSTRAPPED_ADMIN_EMAIL = "info@funscholar.com"
    const val DEFAULT_ORGANIZATION_ID = "org_funscholar"
    const val DEFAULT_ORGANIZATION_NAME = "Funscholar Innovations Pvt Ltd"

    const val COL_USERS = "users"
    const val COL_ORGANIZATIONS = "organizations"
    const val COL_ORG_MEMBERSHIPS = "organizationMemberships"
    const val COL_INVITATIONS = "invitations"
    const val COL_SUBSCRIPTIONS = "subscriptions"
    const val COL_EMPLOYEES = "employees"
    const val COL_ORG_UNITS = "orgUnits"
    const val COL_DEPARTMENTS = "departments"
    const val COL_ROUTING_RULES = "routingRules"
    const val COL_INTEGRATION_SETTINGS = "integrationSettings"
    const val COL_TEAMS = "teams"
    const val COL_TASKS = "tasks"
    const val COL_TASK_ASSIGNMENTS = "taskAssignments"
    const val COL_TASK_EVENTS = "taskEvents"
    const val COL_WHATSAPP_MESSAGES = "whatsappMessages"
    const val COL_SYSTEM_SETTINGS = "systemSettings"

    const val SUB_MEMBERS = "members"
    const val SUB_WHATSAPP_CONNECTIONS = "whatsappConnections"
    const val SUB_SETTINGS = "settings"

    const val DOC_WHATSAPP_CONFIG = "whatsappConfig"
    const val DOC_WHATSAPP_CONN_DEFAULT = "default"
    const val DOC_TASK_COUNTER = "taskCounter"
    const val DOC_DEPARTMENTS = "departments"
    const val DOC_GLOBAL_INTEGRATION = "global"

    val DEFAULT_DEPARTMENTS = listOf(
      "Management",
      "Operations",
      "Academics",
      "Engineering",
      "Sales",
      "Human Resources",
    )
  }
}
