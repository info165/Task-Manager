package com.example.data

import com.example.model.FirestoreDiagnosticsInfo
import com.example.model.HierarchyAccessHelper
import com.example.model.HierarchyLevelConfig
import com.example.model.HierarchyTemplateSummary
import com.example.model.OnboardingProgress
import com.example.model.OrgType
import com.example.model.OrgUnit
import com.example.model.OrgUnitType
import com.example.model.Organization
import com.example.model.OrganizationInvitation
import com.example.model.OrganizationMembership
import com.example.model.OrganizationsMeResponse
import com.example.model.PlatformOrganizationSummary
import com.example.model.TenantRole
import com.example.model.UserProfile
import com.example.model.UserRole
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.snapshots
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class TenantWorkspaceRepository(
  private val db: FirebaseFirestore,
  private val auth: FirebaseAuth,
  private val backendClient: BackendWhatsAppClient,
  private val resolveBackendUrl: suspend (String?) -> String,
  private val onPendingWrites: (Boolean) -> Unit,
) {
  fun observeMemberships(uid: String): Flow<List<OrganizationMembership>> = flow {
    if (uid.isBlank()) {
      emit(emptyList())
      return@flow
    }
    val query = db.collection(FunscholarRepository.COL_ORG_MEMBERSHIPS)
      .whereEqualTo("userId", uid)
    emitAll(
      query.snapshots(MetadataChanges.INCLUDE)
        .map { snap ->
          onPendingWrites(snap.metadata.hasPendingWrites())
          snap.toObjects(
            OrganizationMembership::class.java,
            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
          ).filter { it.active }
        }
        .catch { err ->
          handleFirestoreError(err, OperationType.LIST, FunscholarRepository.COL_ORG_MEMBERSHIPS)
          throw err
        },
    )
  }

  suspend fun fetchOrganizationsForMemberships(
    memberships: List<OrganizationMembership>,
  ): List<Organization> {
    val orgIds = memberships.map { it.organizationId }.filter { it.isNotBlank() }.distinct()
    if (orgIds.isEmpty()) return emptyList()
    return orgIds.mapNotNull { orgId ->
      runCatching {
        val snap = db.collection(FunscholarRepository.COL_ORGANIZATIONS).document(orgId).get().await()
        if (snap.exists()) {
          snap.toObject(Organization::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        } else {
          Organization(
            id = orgId,
            organizationId = orgId,
            name = memberships.firstOrNull { it.organizationId == orgId }?.organizationName
              ?.ifBlank { orgId } ?: orgId,
          )
        }
      }.getOrElse {
        Organization(
          id = orgId,
          organizationId = orgId,
          name = memberships.firstOrNull { it.organizationId == orgId }?.organizationName
            ?.ifBlank { orgId } ?: orgId,
        )
      }
    }
  }

  suspend fun fetchWorkspaceState(
    firebaseUser: FirebaseUser,
  ): OrganizationsMeResponse {
    val backendUrl = runCatching { resolveBackendUrl(null) }.getOrDefault("")
    val idToken = runCatching { firebaseUser.getIdToken(false).await()?.token.orEmpty() }.getOrDefault("")
    if (backendUrl.isNotBlank() && idToken.isNotBlank()) {
      val backendRes = backendClient.getMyOrganizations(backendUrl, idToken)
      if (backendRes.isSuccess) {
        return backendRes.getOrThrow()
      }
    }

    val uid = firebaseUser.uid
    val email = firebaseUser.email.orEmpty().trim().lowercase()
    val memSnap = runCatching {
      db.collection(FunscholarRepository.COL_ORG_MEMBERSHIPS)
        .whereEqualTo("userId", uid)
        .get()
        .await()
    }.getOrNull()

    val memberships = memSnap?.toObjects(
      OrganizationMembership::class.java,
      DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
    )?.filter { it.active } ?: emptyList()

    val orgs = fetchOrganizationsForMemberships(memberships)

    val invitations = if (firebaseUser.isEmailVerified && email.isNotBlank()) {
      runCatching {
        db.collection(FunscholarRepository.COL_INVITATIONS)
          .whereEqualTo("email", email)
          .whereEqualTo("status", "PENDING")
          .get()
          .await()
          .toObjects(OrganizationInvitation::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
      }.getOrDefault(emptyList())
    } else {
      emptyList()
    }

    return OrganizationsMeResponse(
      uid = uid,
      email = email,
      activeOrganizationId = memberships.firstOrNull()?.organizationId,
      tenantRole = memberships.firstOrNull()?.tenantRoleEnum ?: TenantRole.EMPLOYEE,
      memberships = memberships,
      organizations = orgs,
      pendingInvitations = invitations,
    )
  }

  suspend fun bootstrapFunscholarIfNeeded(firebaseUser: FirebaseUser): Result<String> {
    val uid = firebaseUser.uid
    val email = (firebaseUser.email ?: "").trim().lowercase()
    val displayName = (firebaseUser.displayName ?: "").ifBlank { "Funscholar Admin" }.take(100)

    val backendUrl = runCatching { resolveBackendUrl(null) }.getOrDefault("")
    val idToken = runCatching { firebaseUser.getIdToken(false).await()?.token.orEmpty() }.getOrDefault("")
    if (backendUrl.isNotBlank() && idToken.isNotBlank()) {
      val res = backendClient.bootstrapFunscholar(backendUrl, idToken)
      if (res.isSuccess) return res
    }

    return try {
      val orgId = FunscholarRepository.DEFAULT_ORGANIZATION_ID
      val orgName = FunscholarRepository.DEFAULT_ORGANIZATION_NAME
      val memId = "${orgId}_$uid"

      val orgRef = db.collection(FunscholarRepository.COL_ORGANIZATIONS).document(orgId)
      val memRef = db.collection(FunscholarRepository.COL_ORG_MEMBERSHIPS).document(memId)
      val userRef = db.collection(FunscholarRepository.COL_USERS).document(uid)

      val orgExists = orgRef.get().await().exists()
      val memExists = memRef.get().await().exists()

      if (!orgExists || !memExists) {
        val coreBatch = db.batch()
        if (!orgExists) {
          coreBatch.set(
            orgRef,
            mapOf(
              "organizationId" to orgId,
              "name" to orgName,
              "slug" to "funscholar",
              "planTier" to "PRO",
              "status" to "ACTIVE",
              "ownerUserId" to uid,
              "bootstrapped" to true,
              "defaultDepartments" to FunscholarRepository.DEFAULT_DEPARTMENTS,
              "createdBy" to uid,
              "createdAt" to FieldValue.serverTimestamp(),
              "updatedAt" to FieldValue.serverTimestamp(),
            ),
          )
        }
        if (!memExists) {
          coreBatch.set(
            memRef,
            mapOf(
              "membershipId" to memId,
              "organizationId" to orgId,
              "organizationName" to orgName,
              "userId" to uid,
              "email" to email,
              "displayName" to displayName,
              "role" to TenantRole.ORGANIZATION_OWNER.name,
              "departmentId" to "dept_management",
              "department" to "Management",
              "reportingManagerId" to "",
              "reportingManagerName" to "",
              "managerUids" to emptyList<String>(),
              "active" to true,
              "invitedBy" to uid,
              "joinedAt" to FieldValue.serverTimestamp(),
              "createdAt" to FieldValue.serverTimestamp(),
              "updatedAt" to FieldValue.serverTimestamp(),
            ),
          )
        }
        coreBatch.set(
          userRef,
          mapOf(
            "userId" to uid,
            "activeOrganizationId" to orgId,
            "organizationIds" to FieldValue.arrayUnion(orgId),
            "role" to UserRole.ADMIN.name,
            "tenantRole" to TenantRole.ORGANIZATION_OWNER.name,
            "active" to true,
            "updatedAt" to FieldValue.serverTimestamp(),
          ),
          SetOptions.merge(),
        )
        coreBatch.commit().await()
      }

      seedWorkspaceDefaults(orgId = orgId, ownerUid = uid, ownerEmail = email, ownerName = displayName, whatsappNumber = "")
      Result.success("Funscholar workspace verified.")
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, "organizations/${FunscholarRepository.DEFAULT_ORGANIZATION_ID}")
      Result.failure(e)
    }
  }

  suspend fun createOrganization(
    organizationName: String,
    ownerName: String,
    whatsappNumber: String,
  ): Result<Organization> {
    val cleanName = organizationName.trim().take(100)
    require(cleanName.length >= 2) { "Organization name must be at least 2 characters." }
    val user = auth.currentUser ?: return Result.failure(IllegalStateException("Not signed in."))
    val uid = user.uid
    val email = (user.email ?: "").trim().lowercase()
    val cleanOwnerName = ownerName.trim().ifBlank { user.displayName ?: email.substringBefore("@") }.ifBlank { "Owner" }.take(100)

    // Try backend first if configured
    val backendUrl = runCatching { resolveBackendUrl(null) }.getOrDefault("")
    val idToken = runCatching { user.getIdToken(false).await()?.token.orEmpty() }.getOrDefault("")
    if (backendUrl.isNotBlank() && idToken.isNotBlank()) {
      val backendRes = backendClient.createOrganization(
        backendUrl = backendUrl,
        idToken = idToken,
        organizationName = cleanName,
        ownerName = cleanOwnerName,
        whatsappNumber = whatsappNumber,
      )
      if (backendRes.isSuccess) {
        return Result.success(backendRes.getOrThrow().first)
      }
      val err = backendRes.exceptionOrNull()
      if (err is BackendHttpException && err.statusCode in 400..499) {
        return Result.failure(err)
      }
    }

    // Direct 2-step atomic Firestore creation (passes strict firestore.rules batch limits)
    val slug = cleanName.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "org" }.take(40)
    val orgId = "org_${slug}_${UUID.randomUUID().toString().replace("-", "").take(6)}"
    val memId = "${orgId}_$uid"
    return try {
      val coreBatch = db.batch()
      coreBatch.set(
        db.collection(FunscholarRepository.COL_ORGANIZATIONS).document(orgId),
        mapOf(
          "organizationId" to orgId,
          "name" to cleanName,
          "slug" to slug,
          "planTier" to "FREE",
          "status" to "ACTIVE",
          "ownerUserId" to uid,
          "bootstrapped" to false,
          "defaultDepartments" to FunscholarRepository.DEFAULT_DEPARTMENTS,
          "createdBy" to uid,
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
      coreBatch.set(
        db.collection(FunscholarRepository.COL_ORG_MEMBERSHIPS).document(memId),
        mapOf(
          "membershipId" to memId,
          "organizationId" to orgId,
          "organizationName" to cleanName,
          "userId" to uid,
          "email" to email,
          "displayName" to cleanOwnerName,
          "role" to TenantRole.ORGANIZATION_OWNER.name,
          "departmentId" to "dept_management",
          "department" to "Management",
          "reportingManagerId" to "",
          "reportingManagerName" to "",
          "managerUids" to emptyList<String>(),
          "active" to true,
          "invitedBy" to uid,
          "joinedAt" to FieldValue.serverTimestamp(),
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
      coreBatch.update(
        db.collection(FunscholarRepository.COL_USERS).document(uid),
        mapOf(
          "activeOrganizationId" to orgId,
          "organizationIds" to FieldValue.arrayUnion(orgId),
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
      coreBatch.commit().await()

      seedWorkspaceDefaults(
        orgId = orgId,
        ownerUid = uid,
        ownerEmail = email,
        ownerName = cleanOwnerName,
        whatsappNumber = whatsappNumber,
      )

      Result.success(
        Organization(
          id = orgId,
          organizationId = orgId,
          name = cleanName,
          slug = slug,
          planTier = "FREE",
          status = "ACTIVE",
          ownerUserId = uid,
          defaultDepartments = FunscholarRepository.DEFAULT_DEPARTMENTS,
          createdBy = uid,
        ),
      )
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.CREATE, "organizations/$orgId")
      Result.failure(e)
    }
  }

  private suspend fun seedWorkspaceDefaults(
    orgId: String,
    ownerUid: String,
    ownerEmail: String,
    ownerName: String,
    whatsappNumber: String,
  ) {
    val orgDoc = db.collection(FunscholarRepository.COL_ORGANIZATIONS).document(orgId)
    val workspaceBatch = db.batch()

    val memberRef = orgDoc.collection(FunscholarRepository.SUB_MEMBERS).document(ownerUid)
    if (!memberRef.get().await().exists()) {
      workspaceBatch.set(
        memberRef,
        mapOf(
          "userId" to ownerUid,
          "organizationId" to orgId,
          "email" to ownerEmail,
          "displayName" to ownerName,
          "role" to TenantRole.ORGANIZATION_OWNER.name,
          "departmentId" to "dept_management",
          "department" to "Management",
          "reportingManagerId" to "",
          "reportingManagerName" to "",
          "managerUids" to emptyList<String>(),
          "active" to true,
          "createdBy" to ownerUid,
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
    }

    val empRef = orgDoc.collection(FunscholarRepository.COL_EMPLOYEES).document(ownerUid)
    if (!empRef.get().await().exists()) {
      workspaceBatch.set(
        empRef,
        mapOf(
          "employeeId" to ownerUid,
          "organizationId" to orgId,
          "userId" to ownerUid,
          "employeeCode" to "FS-${ownerUid.take(6).uppercase()}",
          "fullName" to ownerName,
          "email" to ownerEmail,
          "mobileNumber" to whatsappNumber,
          "whatsappNumber" to whatsappNumber,
          "departmentId" to "dept_management",
          "department" to "Management",
          "designation" to "Organization Owner",
          "skills" to emptyList<String>(),
          "role" to UserRole.ADMIN.name,
          "tenantRole" to TenantRole.ORGANIZATION_OWNER.name,
          "reportingManagerId" to "",
          "reportingManagerName" to "",
          "managerUids" to emptyList<String>(),
          "teamIds" to emptyList<String>(),
          "active" to true,
          "availabilityStatus" to "AVAILABLE",
          "currentOpenTaskCount" to 0,
          "preferredLanguage" to "en-IN",
          "whatsappNotificationConsent" to true,
          "createdBy" to ownerUid,
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
    }

    val subRef = db.collection(FunscholarRepository.COL_SUBSCRIPTIONS).document(orgId)
    if (!subRef.get().await().exists()) {
      workspaceBatch.set(
        subRef,
        mapOf(
          "subscriptionId" to orgId,
          "organizationId" to orgId,
          "planTier" to "FREE",
          "status" to "ACTIVE",
          "maxEmployees" to 50,
          "whatsappEnabled" to true,
          "voiceAiEnabled" to true,
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
    }

    val waConnRef = orgDoc.collection(FunscholarRepository.SUB_WHATSAPP_CONNECTIONS).document(FunscholarRepository.DOC_WHATSAPP_CONN_DEFAULT)
    if (!waConnRef.get().await().exists()) {
      workspaceBatch.set(
        waConnRef,
        mapOf(
          "connectionId" to FunscholarRepository.DOC_WHATSAPP_CONN_DEFAULT,
          "organizationId" to orgId,
          "mode" to "MOCK_MODE",
          "connectionStatus" to "MOCK_MODE_DISCONNECTED",
          "autoSendOnTaskAssign" to true,
          "updatedBy" to ownerUid,
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
    }

    val deptSettingRef = orgDoc.collection(FunscholarRepository.SUB_SETTINGS).document(FunscholarRepository.DOC_DEPARTMENTS)
    if (!deptSettingRef.get().await().exists()) {
      workspaceBatch.set(
        deptSettingRef,
        mapOf(
          "settingType" to "DEPARTMENTS",
          "organizationId" to orgId,
          "departments" to FunscholarRepository.DEFAULT_DEPARTMENTS,
          "updatedBy" to ownerUid,
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
    }

    val deptOpsRef = orgDoc.collection(FunscholarRepository.COL_DEPARTMENTS).document("dept_operations")
    if (!deptOpsRef.get().await().exists()) {
      workspaceBatch.set(
        deptOpsRef,
        mapOf(
          "departmentId" to "dept_operations",
          "organizationId" to orgId,
          "name" to "Operations",
          "active" to true,
          "createdBy" to ownerUid,
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
    }

    workspaceBatch.commit().await()
  }

  suspend fun switchActiveOrganization(orgId: String): Result<Unit> {
    val user = auth.currentUser ?: return Result.failure(IllegalStateException("Not signed in."))
    val backendUrl = runCatching { resolveBackendUrl(null) }.getOrDefault("")
    val idToken = runCatching { user.getIdToken(false).await()?.token.orEmpty() }.getOrDefault("")
    if (backendUrl.isNotBlank() && idToken.isNotBlank()) {
      val backendRes = backendClient.switchOrganization(backendUrl, idToken, orgId)
      if (backendRes.isSuccess) return backendRes
    }
    return try {
      db.collection(FunscholarRepository.COL_USERS).document(user.uid).update(
        mapOf(
          "activeOrganizationId" to orgId,
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      ).await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, "users/${user.uid}")
      Result.failure(e)
    }
  }

  suspend fun createInvitation(
    orgId: String,
    orgName: String,
    actorProfile: UserProfile,
    inviteEmail: String,
    inviteName: String,
    whatsappNumber: String,
    role: TenantRole,
    department: String,
    primaryUnitId: String = "",
    primaryUnitName: String = "",
  ): Result<String> {
    val user = auth.currentUser ?: return Result.failure(IllegalStateException("Not signed in."))
    val cleanEmail = inviteEmail.trim().lowercase()
    require(cleanEmail.contains("@")) { "Enter a valid email address to invite." }
    val cleanName = inviteName.trim().take(100)
    require(cleanName.isNotEmpty()) { "Invitee name is required." }

    val backendUrl = runCatching { resolveBackendUrl(null) }.getOrDefault("")
    val idToken = runCatching { user.getIdToken(false).await()?.token.orEmpty() }.getOrDefault("")
    if (backendUrl.isNotBlank() && idToken.isNotBlank()) {
      val backendRes = backendClient.createInvitation(
        backendUrl = backendUrl,
        idToken = idToken,
        orgId = orgId,
        email = cleanEmail,
        name = cleanName,
        whatsappNumber = whatsappNumber,
        role = role,
        department = department,
        primaryUnitId = primaryUnitId,
        primaryUnitName = primaryUnitName,
      )
      if (backendRes.isSuccess) return backendRes
      val err = backendRes.exceptionOrNull()
      if (err is BackendHttpException && err.statusCode in 400..499) {
        return Result.failure(err)
      }
    }

    val invId = "inv_${UUID.randomUUID().toString().replace("-", "").take(12)}"
    return try {
      val cleanDept = department.trim().ifBlank { "Operations" }.take(80)
      val deptId = "dept_${cleanDept.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "ops" }}"
      db.collection(FunscholarRepository.COL_INVITATIONS).document(invId).set(
        buildMap<String, Any> {
          put("invitationId", invId)
          put("organizationId", orgId)
          put("organizationName", orgName.ifBlank { orgId }.take(120))
          put("email", cleanEmail)
          put("name", cleanName)
          put("whatsappNumber", whatsappNumber)
          put("role", role.name)
          put("departmentId", deptId)
          put("department", cleanDept)
          if (primaryUnitId.isNotBlank()) put("primaryUnitId", primaryUnitId.trim())
          if (primaryUnitName.isNotBlank()) put("primaryUnitName", primaryUnitName.trim())
          put("status", "PENDING")
          put("invitedBy", user.uid)
          put("invitedByName", actorProfile.name.ifBlank { "Admin" }.take(100))
          put("createdAt", FieldValue.serverTimestamp())
          put("updatedAt", FieldValue.serverTimestamp())
        },
      ).await()
      Result.success(invId)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.CREATE, "invitations/$invId")
      Result.failure(e)
    }
  }

  // --- ENTERPRISE HIERARCHY, TEMPLATES, ONBOARDING & PLATFORM CONSOLE ---

  fun observeOrgUnits(uid: String, organizationId: String): Flow<List<OrgUnit>> = flow {
    if (uid.isBlank() || organizationId.isBlank()) {
      emit(emptyList())
      return@flow
    }
    val col = db.collection(FunscholarRepository.COL_ORGANIZATIONS)
      .document(organizationId)
      .collection(FunscholarRepository.COL_ORG_UNITS)
    emitAll(
      col.snapshots(MetadataChanges.INCLUDE)
        .map { snap ->
          onPendingWrites(snap.metadata.hasPendingWrites())
          snap.toObjects(OrgUnit::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            .filter { it.active }
            .sortedWith(compareBy<OrgUnit> { it.hierarchyDepth }.thenBy { it.hierarchyOrder }.thenBy { it.unitName.lowercase() })
        }
        .catch { err ->
          handleFirestoreError(err, OperationType.LIST, "organizations/$organizationId/${FunscholarRepository.COL_ORG_UNITS}")
          emit(emptyList())
        },
    )
  }

  suspend fun fetchHierarchyTemplates(): List<HierarchyTemplateSummary> {
    val user = auth.currentUser
    val backendUrl = runCatching { resolveBackendUrl(null) }.getOrDefault("")
    val idToken = runCatching { user?.getIdToken(false)?.await()?.token.orEmpty() }.getOrDefault("")
    if (backendUrl.isNotBlank() && idToken.isNotBlank()) {
      val res = backendClient.getHierarchyTemplates(backendUrl, idToken)
      if (res.isSuccess && res.getOrNull()?.isNotEmpty() == true) {
        return res.getOrThrow()
      }
    }
    return BUILTIN_TEMPLATES
  }

  suspend fun createOrgUnit(
    organizationId: String,
    parentUnitId: String,
    parentUnitName: String,
    unitType: OrgUnitType,
    unitName: String,
    unitCode: String,
    existingUnits: List<OrgUnit>,
    headUserId: String = "",
  ): Result<OrgUnit> {
    val user = auth.currentUser ?: return Result.failure(IllegalStateException("Not signed in."))
    val cleanName = unitName.trim().take(120)
    require(cleanName.isNotEmpty()) { "Unit name is required." }

    val backendUrl = runCatching { resolveBackendUrl(null) }.getOrDefault("")
    val idToken = runCatching { user.getIdToken(false).await()?.token.orEmpty() }.getOrDefault("")
    if (backendUrl.isNotBlank() && idToken.isNotBlank()) {
      val res = backendClient.createOrgUnit(
        backendUrl = backendUrl,
        idToken = idToken,
        orgId = organizationId,
        parentUnitId = parentUnitId,
        unitType = unitType,
        unitName = cleanName,
        unitCode = unitCode,
        headUserId = headUserId,
        hierarchyOrder = existingUnits.size,
      )
      if (res.isSuccess) return res
      val err = res.exceptionOrNull()
      if (err is BackendHttpException && err.statusCode in 400..499) return Result.failure(err)
    }

    val slug = cleanName.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "unit" }.take(36)
    val unitId = "unit_${slug}_${UUID.randomUUID().toString().replace("-", "").take(4)}"
    val unitMap = existingUnits.associateBy { it.unitId.ifBlank { it.id } }
    val (path, hierarchyIds, depth) = HierarchyAccessHelper.computeAncestry(unitId, parentUnitId, unitMap)
    val cleanCode = unitCode.trim().ifBlank { cleanName.take(6).uppercase() }.take(40)

    return try {
      db.collection(FunscholarRepository.COL_ORGANIZATIONS)
        .document(organizationId)
        .collection(FunscholarRepository.COL_ORG_UNITS)
        .document(unitId)
        .set(
          mapOf(
            "unitId" to unitId,
            "organizationId" to organizationId,
            "parentUnitId" to parentUnitId,
            "parentUnitName" to parentUnitName.take(120),
            "unitType" to unitType.name,
            "unitName" to cleanName,
            "unitCode" to cleanCode,
            "unitPath" to path,
            "unitHierarchyIds" to hierarchyIds,
            "hierarchyDepth" to depth,
            "hierarchyOrder" to existingUnits.size,
            "headUserId" to headUserId,
            "active" to true,
            "createdBy" to user.uid,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp(),
          ),
        )
        .await()

      Result.success(
        OrgUnit(
          id = unitId,
          unitId = unitId,
          organizationId = organizationId,
          parentUnitId = parentUnitId,
          parentUnitName = parentUnitName,
          unitType = unitType.name,
          unitName = cleanName,
          unitCode = cleanCode,
          unitPath = path,
          unitHierarchyIds = hierarchyIds,
          hierarchyDepth = depth,
          hierarchyOrder = existingUnits.size,
          headUserId = headUserId,
          active = true,
          createdBy = user.uid,
        ),
      )
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.CREATE, "organizations/$organizationId/orgUnits/$unitId")
      Result.failure(e)
    }
  }

  suspend fun saveHierarchyLevels(
    organizationId: String,
    levels: List<HierarchyLevelConfig>,
  ): Result<Unit> {
    val user = auth.currentUser ?: return Result.failure(IllegalStateException("Not signed in."))
    val sorted = levels.sortedBy { it.order }
    val backendUrl = runCatching { resolveBackendUrl(null) }.getOrDefault("")
    val idToken = runCatching { user.getIdToken(false).await()?.token.orEmpty() }.getOrDefault("")
    if (backendUrl.isNotBlank() && idToken.isNotBlank()) {
      val res = backendClient.saveHierarchyLevels(backendUrl, idToken, organizationId, sorted)
      if (res.isSuccess) return res
    }
    return try {
      db.collection(FunscholarRepository.COL_ORGANIZATIONS).document(organizationId).update(
        mapOf(
          "hierarchyLevels" to sorted.map {
            mapOf(
              "levelId" to it.levelId,
              "unitType" to it.unitType,
              "label" to it.label,
              "order" to it.order,
              "active" to it.active,
            )
          },
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      ).await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  suspend fun applyHierarchyTemplate(
    organizationId: String,
    templateId: String,
  ): Result<String> {
    val user = auth.currentUser ?: return Result.failure(IllegalStateException("Not signed in."))
    val backendUrl = runCatching { resolveBackendUrl(null) }.getOrDefault("")
    val idToken = runCatching { user.getIdToken(false).await()?.token.orEmpty() }.getOrDefault("")
    if (backendUrl.isNotBlank() && idToken.isNotBlank()) {
      val res = backendClient.applyHierarchyTemplate(backendUrl, idToken, organizationId, templateId)
      if (res.isSuccess) return res
    }

    // Direct Firestore fallback for Railway Zonal / Corporate / Manufacturing / Education / Services presets
    val preset = BUILTIN_TEMPLATES.firstOrNull { it.templateId == templateId } ?: BUILTIN_TEMPLATES.first()
    val seedUnits = BUILTIN_TEMPLATE_UNITS[preset.templateId].orEmpty()
    return try {
      val orgRef = db.collection(FunscholarRepository.COL_ORGANIZATIONS).document(organizationId)
      val existingUnitsSnap = orgRef.collection(FunscholarRepository.COL_ORG_UNITS).get().await()
      val unitMap = existingUnitsSnap.documents.mapNotNull {
        it.toObject(OrgUnit::class.java)
      }.associateBy { it.unitId }.toMutableMap()

      val keyToId = mutableMapOf<String, String>()
      var createdUnits = 0
      seedUnits.forEachIndexed { idx, def ->
        val uId = "unit_${def.key}"
        keyToId[def.key] = uId
        if (!unitMap.containsKey(uId)) {
          val pId = if (def.parentKey.isBlank()) "" else keyToId[def.parentKey] ?: "unit_${def.parentKey}"
          val pName = unitMap[pId]?.unitName.orEmpty()
          val (path, ids, depth) = HierarchyAccessHelper.computeAncestry(uId, pId, unitMap)
          orgRef.collection(FunscholarRepository.COL_ORG_UNITS).document(uId).set(
            mapOf(
              "unitId" to uId,
              "organizationId" to organizationId,
              "parentUnitId" to pId,
              "parentUnitName" to pName,
              "unitType" to def.unitType.name,
              "unitName" to def.unitName,
              "unitCode" to def.unitCode,
              "unitPath" to path,
              "unitHierarchyIds" to ids,
              "hierarchyDepth" to depth,
              "hierarchyOrder" to idx,
              "headUserId" to "",
              "active" to true,
              "createdBy" to user.uid,
              "createdAt" to FieldValue.serverTimestamp(),
              "updatedAt" to FieldValue.serverTimestamp(),
            ),
          ).await()
          unitMap[uId] = OrgUnit(
            id = uId,
            unitId = uId,
            organizationId = organizationId,
            parentUnitId = pId,
            parentUnitName = pName,
            unitType = def.unitType.name,
            unitName = def.unitName,
            unitCode = def.unitCode,
            unitPath = path,
            unitHierarchyIds = ids,
            hierarchyDepth = depth,
          )
          createdUnits++
        }
      }

      val existingDepts = orgRef.collection(FunscholarRepository.COL_DEPARTMENTS).get().await()
        .documents.mapNotNull { it.getString("name")?.lowercase() }.toSet()
      var createdDepts = 0
      preset.departments.forEach { deptName ->
        if (deptName.lowercase() !in existingDepts) {
          val deptId = "dept_${deptName.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')}"
          orgRef.collection(FunscholarRepository.COL_DEPARTMENTS).document(deptId).set(
            mapOf(
              "departmentId" to deptId,
              "organizationId" to organizationId,
              "name" to deptName,
              "departmentCode" to deptName.take(6).uppercase().replace(Regex("[^A-Z0-9]"), ""),
              "description" to "$deptName department",
              "headUserId" to "",
              "active" to true,
              "createdBy" to user.uid,
              "createdAt" to FieldValue.serverTimestamp(),
              "updatedAt" to FieldValue.serverTimestamp(),
            ),
          ).await()
          createdDepts++
        }
      }

      orgRef.update(
        mapOf(
          "orgType" to preset.orgType,
          "hierarchyTemplate" to preset.templateId,
          "defaultDepartments" to preset.departments,
          "hierarchyLevels" to preset.levels.map {
            mapOf(
              "levelId" to it.levelId,
              "unitType" to it.unitType,
              "label" to it.label,
              "order" to it.order,
              "active" to it.active,
            )
          },
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      ).await()

      orgRef.collection(FunscholarRepository.SUB_SETTINGS).document(FunscholarRepository.DOC_DEPARTMENTS).set(
        mapOf(
          "settingType" to "DEPARTMENTS",
          "organizationId" to organizationId,
          "departments" to preset.departments,
          "updatedBy" to user.uid,
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
        SetOptions.merge(),
      ).await()

      Result.success("Applied ${preset.name} ($createdUnits units, $createdDepts departments added).")
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  suspend fun updateOnboardingProgress(
    organizationId: String,
    progress: OnboardingProgress,
    orgType: OrgType? = null,
    logoUrl: String? = null,
    name: String? = null,
  ): Result<Unit> {
    val user = auth.currentUser ?: return Result.failure(IllegalStateException("Not signed in."))
    val backendUrl = runCatching { resolveBackendUrl(null) }.getOrDefault("")
    val idToken = runCatching { user.getIdToken(false).await()?.token.orEmpty() }.getOrDefault("")
    if (backendUrl.isNotBlank() && idToken.isNotBlank()) {
      val res = backendClient.updateOnboarding(backendUrl, idToken, organizationId, progress, orgType, logoUrl, name)
      if (res.isSuccess) return res
    }
    return try {
      val updates = mutableMapOf<String, Any>(
        "onboardingProgress" to mapOf(
          "currentStep" to progress.currentStep,
          "completedSteps" to progress.completedSteps.distinct().sorted(),
          "skippedSteps" to progress.skippedSteps.distinct().sorted(),
          "isCompleted" to progress.isCompleted,
          "updatedAtIso" to java.time.Instant.now().toString(),
        ),
        "updatedAt" to FieldValue.serverTimestamp(),
      )
      if (orgType != null) updates["orgType"] = orgType.name
      if (logoUrl != null) updates["logoUrl"] = logoUrl.take(500)
      if (!name.isNullOrBlank()) updates["name"] = name.trim().take(100)
      db.collection(FunscholarRepository.COL_ORGANIZATIONS).document(organizationId).update(updates).await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  suspend fun fetchPlatformOrganizations(): Result<List<PlatformOrganizationSummary>> {
    val user = auth.currentUser ?: return Result.failure(IllegalStateException("Not signed in."))
    val backendUrl = runCatching { resolveBackendUrl(null) }.getOrDefault("")
    val idToken = runCatching { user.getIdToken(false).await()?.token.orEmpty() }.getOrDefault("")
    if (backendUrl.isNotBlank() && idToken.isNotBlank()) {
      val res = backendClient.getPlatformOrganizations(backendUrl, idToken)
      if (res.isSuccess) return res
    }
    return try {
      val orgs = db.collection(FunscholarRepository.COL_ORGANIZATIONS).get().await()
        .toObjects(Organization::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
      val subs = db.collection(FunscholarRepository.COL_SUBSCRIPTIONS).get().await()
        .documents.associateBy { it.id }
      val summaries = orgs.map { o ->
        val oid = o.organizationId.ifBlank { o.id }
        val sub = subs[oid]
        PlatformOrganizationSummary(
          organizationId = oid,
          name = o.name,
          orgType = o.orgType,
          logoUrl = o.logoUrl,
          hierarchyTemplate = o.hierarchyTemplate,
          planTier = sub?.getString("planTier") ?: o.planTier,
          status = o.status,
          employeeCount = 0,
          maxEmployees = sub?.getLong("maxEmployees")?.toInt() ?: o.maxEmployees,
          subscriptionStatus = sub?.getString("status") ?: "ACTIVE",
          whatsappEnabled = sub?.getBoolean("whatsappEnabled") ?: o.whatsappEnabled,
          voiceAiEnabled = sub?.getBoolean("voiceAiEnabled") ?: o.voiceAiEnabled,
          whatsappConnectionStatus = "CHECK_SETTINGS",
          onboardingCompleted = o.onboardingProgress.isCompleted,
          onboardingStep = o.onboardingProgress.currentStep,
        )
      }
      Result.success(summaries)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  suspend fun createPlatformOrganization(
    organizationName: String,
    orgType: OrgType,
    hierarchyTemplate: String,
    logoUrl: String,
    initialAdminEmail: String,
    initialAdminName: String,
    planTier: String,
    maxEmployees: Int,
    whatsappEnabled: Boolean,
    voiceAiEnabled: Boolean,
  ): Result<String> {
    val user = auth.currentUser ?: return Result.failure(IllegalStateException("Not signed in."))
    val backendUrl = runCatching { resolveBackendUrl(null) }.getOrDefault("")
    val idToken = runCatching { user.getIdToken(false).await()?.token.orEmpty() }.getOrDefault("")
    if (backendUrl.isNotBlank() && idToken.isNotBlank()) {
      val res = backendClient.createPlatformOrganization(
        backendUrl = backendUrl,
        idToken = idToken,
        organizationName = organizationName,
        orgType = orgType,
        hierarchyTemplate = hierarchyTemplate,
        logoUrl = logoUrl,
        initialAdminEmail = initialAdminEmail,
        initialAdminName = initialAdminName,
        planTier = planTier,
        maxEmployees = maxEmployees,
        whatsappEnabled = whatsappEnabled,
        voiceAiEnabled = voiceAiEnabled,
      )
      if (res.isSuccess) return res
    }
    return createOrganization(organizationName, initialAdminName, "").map { org ->
      val oid = org.organizationId.ifBlank { org.id }
      applyHierarchyTemplate(oid, hierarchyTemplate)
      oid
    }
  }

  suspend fun updatePlatformOrganization(
    orgId: String,
    status: String? = null,
    planTier: String? = null,
    maxEmployees: Int? = null,
    whatsappEnabled: Boolean? = null,
    voiceAiEnabled: Boolean? = null,
  ): Result<Unit> {
    val user = auth.currentUser ?: return Result.failure(IllegalStateException("Not signed in."))
    val backendUrl = runCatching { resolveBackendUrl(null) }.getOrDefault("")
    val idToken = runCatching { user.getIdToken(false).await()?.token.orEmpty() }.getOrDefault("")
    if (backendUrl.isNotBlank() && idToken.isNotBlank()) {
      val res = backendClient.updatePlatformOrganization(
        backendUrl, idToken, orgId, status, planTier, maxEmployees, whatsappEnabled, voiceAiEnabled
      )
      if (res.isSuccess) return res
    }
    return try {
      val orgUpdates = mutableMapOf<String, Any>("updatedAt" to FieldValue.serverTimestamp())
      if (status != null) orgUpdates["status"] = status
      if (planTier != null) orgUpdates["planTier"] = planTier
      if (maxEmployees != null) orgUpdates["maxEmployees"] = maxEmployees
      if (whatsappEnabled != null) orgUpdates["whatsappEnabled"] = whatsappEnabled
      if (voiceAiEnabled != null) orgUpdates["voiceAiEnabled"] = voiceAiEnabled
      db.collection(FunscholarRepository.COL_ORGANIZATIONS).document(orgId).update(orgUpdates).await()
      Result.success(Unit)
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  suspend fun acceptInvitation(invitation: OrganizationInvitation): Result<String> {
    val user = auth.currentUser ?: return Result.failure(IllegalStateException("Not signed in."))
    val backendUrl = runCatching { resolveBackendUrl(null) }.getOrDefault("")
    val idToken = runCatching { user.getIdToken(false).await()?.token.orEmpty() }.getOrDefault("")
    if (backendUrl.isNotBlank() && idToken.isNotBlank()) {
      val backendRes = backendClient.acceptInvitation(backendUrl, idToken, invitation.invitationId)
      if (backendRes.isSuccess) return backendRes
      val err = backendRes.exceptionOrNull()
      if (err is BackendHttpException && err.statusCode in 400..499) {
        return Result.failure(err)
      }
    }

    val uid = user.uid
    val orgId = invitation.organizationId
    val memId = "${orgId}_$uid"
    return try {
      val batch = db.batch()
      batch.update(
        db.collection(FunscholarRepository.COL_INVITATIONS).document(invitation.invitationId),
        mapOf(
          "status" to "ACCEPTED",
          "acceptedByUserId" to uid,
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
      batch.set(
        db.collection(FunscholarRepository.COL_ORG_MEMBERSHIPS).document(memId),
        mapOf(
          "membershipId" to memId,
          "organizationId" to orgId,
          "organizationName" to invitation.organizationName,
          "userId" to uid,
          "email" to (user.email ?: invitation.email).trim().lowercase(),
          "displayName" to invitation.name.ifBlank { user.displayName ?: "Member" },
          "role" to invitation.role,
          "departmentId" to invitation.departmentId.ifBlank { "dept_operations" },
          "department" to invitation.department.ifBlank { "Operations" },
          "reportingManagerId" to "",
          "reportingManagerName" to "",
          "managerUids" to emptyList<String>(),
          "active" to true,
          "invitedBy" to invitation.invitedBy,
          "invitationId" to invitation.invitationId,
          "joinedAt" to FieldValue.serverTimestamp(),
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
      val orgDoc = db.collection(FunscholarRepository.COL_ORGANIZATIONS).document(orgId)
      batch.set(
        orgDoc.collection(FunscholarRepository.SUB_MEMBERS).document(uid),
        mapOf(
          "userId" to uid,
          "organizationId" to orgId,
          "email" to (user.email ?: invitation.email).trim().lowercase(),
          "displayName" to invitation.name.ifBlank { user.displayName ?: "Member" },
          "role" to invitation.role,
          "departmentId" to invitation.departmentId.ifBlank { "dept_operations" },
          "department" to invitation.department.ifBlank { "Operations" },
          "active" to true,
          "createdBy" to uid,
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
      batch.set(
        orgDoc.collection(FunscholarRepository.COL_EMPLOYEES).document(uid),
        mapOf(
          "employeeId" to uid,
          "organizationId" to orgId,
          "userId" to uid,
          "fullName" to invitation.name.ifBlank { user.displayName ?: "Member" },
          "email" to (user.email ?: invitation.email).trim().lowercase(),
          "mobileNumber" to invitation.whatsappNumber,
          "whatsappNumber" to invitation.whatsappNumber,
          "departmentId" to invitation.departmentId.ifBlank { "dept_operations" },
          "department" to invitation.department.ifBlank { "Operations" },
          "role" to invitation.tenantRoleEnum.toLegacyRole().name,
          "tenantRole" to invitation.role,
          "active" to true,
          "availabilityStatus" to "AVAILABLE",
          "currentOpenTaskCount" to 0,
          "preferredLanguage" to "en-IN",
          "whatsappNotificationConsent" to true,
          "createdBy" to uid,
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
      batch.update(
        db.collection(FunscholarRepository.COL_USERS).document(uid),
        mapOf(
          "activeOrganizationId" to orgId,
          "organizationIds" to FieldValue.arrayUnion(orgId),
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
      batch.commit().await()
      Result.success(orgId)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, "invitations/${invitation.invitationId}")
      Result.failure(e)
    }
  }

  suspend fun migrateLegacyData(orgId: String): Result<String> {
    val user = auth.currentUser ?: return Result.failure(IllegalStateException("Not signed in."))
    val backendUrl = runCatching { resolveBackendUrl(null) }.getOrDefault("")
    val idToken = runCatching { user.getIdToken(false).await()?.token.orEmpty() }.getOrDefault("")
    require(backendUrl.isNotBlank() && idToken.isNotBlank()) {
      "Configure Cloud Run Backend URL in WhatsApp Settings to run legacy migration."
    }
    return backendClient.migrateLegacyData(backendUrl, idToken, orgId)
  }

  suspend fun runFirestoreDiagnostics(
    expectedDatabaseId: String,
    organizationId: String?,
  ): Result<FirestoreDiagnosticsInfo> {
    val user = auth.currentUser ?: return Result.failure(IllegalStateException("Not signed in."))
    val backendUrl = runCatching { resolveBackendUrl(null) }.getOrDefault("")
    val idToken = runCatching { user.getIdToken(false).await()?.token.orEmpty() }.getOrDefault("")
    if (backendUrl.isNotBlank() && idToken.isNotBlank()) {
      val backendRes = backendClient.getFirestoreDiagnostics(backendUrl, idToken, organizationId)
      if (backendRes.isSuccess) return backendRes
    }
    return try {
      val userSnap = db.collection(FunscholarRepository.COL_USERS).document(user.uid).get().await()
      val activeOrg = organizationId?.takeIf { it.isNotBlank() }
        ?: userSnap.getString("activeOrganizationId").orEmpty()
      Result.success(
        FirestoreDiagnosticsInfo(
          projectId = db.app.options.projectId.orEmpty(),
          firestoreDatabaseId = expectedDatabaseId,
          connected = userSnap.exists(),
          activeOrganizationId = activeOrg,
          activeOrganizationName = activeOrg,
          tenantRole = userSnap.getString("tenantRole") ?: userSnap.getString("role") ?: "EMPLOYEE",
          legacyRole = userSnap.getString("role") ?: "EMPLOYEE",
          membershipVerified = activeOrg.isNotBlank(),
          message = "Direct Firestore verification succeeded against $expectedDatabaseId.",
        ),
      )
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  private data class SeedUnitDef(
    val key: String,
    val parentKey: String,
    val unitType: OrgUnitType,
    val unitName: String,
    val unitCode: String,
  )

  private companion object {
    val BUILTIN_TEMPLATES: List<HierarchyTemplateSummary> = listOf(
      HierarchyTemplateSummary(
        templateId = "RAILWAY_ZONAL",
        name = "Indian Railways — Zonal & Divisional Matrix",
        orgType = OrgType.RAILWAY_GOVERNMENT.name,
        description = "Zonal Railway -> Zonal HQ & Divisions (DRM) -> Stations, Yards, Workshops & Depots crossed with 11 Railway departments.",
        levels = listOf(
          HierarchyLevelConfig("lvl_zone", OrgUnitType.ZONE.name, "Zonal Railway", 0, true),
          HierarchyLevelConfig("lvl_hq", OrgUnitType.HEADQUARTERS.name, "Zonal Headquarters", 1, true),
          HierarchyLevelConfig("lvl_division", OrgUnitType.DIVISION.name, "Division (DRM Office)", 2, true),
          HierarchyLevelConfig("lvl_branch", OrgUnitType.BRANCH.name, "Branch / Sub-Division", 3, true),
          HierarchyLevelConfig("lvl_station", OrgUnitType.STATION.name, "Station / Yard / Depot / Workshop", 4, true),
        ),
        departments = listOf(
          "Operating", "Engineering", "Electrical", "Mechanical", "Commercial",
          "Signal and Telecom", "Accounts", "Personnel", "Stores", "Security / RPF", "Medical",
        ),
        unitCount = 12,
      ),
      HierarchyTemplateSummary(
        templateId = "CORPORATE_MULTI_BRANCH",
        name = "Corporate Enterprise — HQ, Regions & Branches",
        orgType = OrgType.CORPORATE.name,
        description = "Headquarters -> Regional Offices -> Branches & Operational Teams.",
        levels = listOf(
          HierarchyLevelConfig("lvl_hq", OrgUnitType.HEADQUARTERS.name, "Headquarters", 0, true),
          HierarchyLevelConfig("lvl_region", OrgUnitType.REGION.name, "Region", 1, true),
          HierarchyLevelConfig("lvl_branch", OrgUnitType.BRANCH.name, "Branch Office", 2, true),
          HierarchyLevelConfig("lvl_team", OrgUnitType.TEAM.name, "Operational Team", 3, true),
        ),
        departments = listOf("Operations", "Engineering", "Sales", "Finance", "HR", "Support", "Content", "Design"),
        unitCount = 4,
      ),
      HierarchyTemplateSummary(
        templateId = "MANUFACTURING_PLANTS",
        name = "Manufacturing — Plants, Workshops & Lines",
        orgType = OrgType.MANUFACTURING.name,
        description = "Central HQ -> Manufacturing Plants -> Workshops & Production Sections.",
        levels = listOf(
          HierarchyLevelConfig("lvl_hq", OrgUnitType.HEADQUARTERS.name, "Headquarters", 0, true),
          HierarchyLevelConfig("lvl_plant", OrgUnitType.PLANT.name, "Plant", 1, true),
          HierarchyLevelConfig("lvl_workshop", OrgUnitType.WORKSHOP.name, "Workshop / Line", 2, true),
          HierarchyLevelConfig("lvl_section", OrgUnitType.SECTION.name, "Section", 3, true),
        ),
        departments = listOf("Production", "Quality Assurance", "Maintenance", "Safety & EHS", "Stores & Supply Chain", "HR"),
        unitCount = 3,
      ),
      HierarchyTemplateSummary(
        templateId = "EDUCATION_GROUP",
        name = "Education Group — Campuses & Departments",
        orgType = OrgType.EDUCATION.name,
        description = "Group HQ -> Campuses -> Academic & Operational Units.",
        levels = listOf(
          HierarchyLevelConfig("lvl_hq", OrgUnitType.HEADQUARTERS.name, "Group Headquarters", 0, true),
          HierarchyLevelConfig("lvl_campus", OrgUnitType.CAMPUS.name, "Campus", 1, true),
          HierarchyLevelConfig("lvl_unit", OrgUnitType.OPERATIONAL_UNIT.name, "Faculty / Admin Unit", 2, true),
        ),
        departments = listOf("Academics", "Administration", "Admissions", "Examinations", "Accounts", "Transport"),
        unitCount = 2,
      ),
      HierarchyTemplateSummary(
        templateId = "SERVICES_NETWORK",
        name = "Services & Field Operations",
        orgType = OrgType.SERVICES.name,
        description = "Central HQ -> City Clusters -> Field Service Depots.",
        levels = listOf(
          HierarchyLevelConfig("lvl_hq", OrgUnitType.HEADQUARTERS.name, "Central HQ", 0, true),
          HierarchyLevelConfig("lvl_region", OrgUnitType.REGION.name, "City Cluster", 1, true),
          HierarchyLevelConfig("lvl_depot", OrgUnitType.DEPOT.name, "Service Depot", 2, true),
        ),
        departments = listOf("Operations", "Field Service", "Customer Support", "Dispatch", "Billing"),
        unitCount = 2,
      ),
    )

    val BUILTIN_TEMPLATE_UNITS: Map<String, List<SeedUnitDef>> = mapOf(
      "RAILWAY_ZONAL" to listOf(
        SeedUnitDef("er", "", OrgUnitType.ZONE, "Eastern Railway", "ER"),
        SeedUnitDef("er_hq", "er", OrgUnitType.HEADQUARTERS, "Zonal Headquarters", "ER-HQ"),
        SeedUnitDef("div_hwh", "er", OrgUnitType.DIVISION, "Howrah Division", "HWH"),
        SeedUnitDef("div_slda", "er", OrgUnitType.DIVISION, "Sealdah Division", "SLDA"),
        SeedUnitDef("div_asn", "er", OrgUnitType.DIVISION, "Asansol Division", "ASN"),
        SeedUnitDef("div_mldt", "er", OrgUnitType.DIVISION, "Malda Division", "MLDT"),
        SeedUnitDef("drm_hwh", "div_hwh", OrgUnitType.BRANCH, "Howrah DRM Office", "HWH-DRM"),
        SeedUnitDef("stn_hwh", "div_hwh", OrgUnitType.STATION, "Howrah Junction Station", "HWH-STN"),
        SeedUnitDef("wk_llh", "div_hwh", OrgUnitType.WORKSHOP, "Liluah Workshop & Yard", "LLH-WK"),
        SeedUnitDef("drm_slda", "div_slda", OrgUnitType.BRANCH, "Sealdah DRM Office", "SLDA-DRM"),
        SeedUnitDef("stn_sdah", "div_slda", OrgUnitType.STATION, "Sealdah Terminal Station", "SDAH-STN"),
        SeedUnitDef("dep_kpa", "div_slda", OrgUnitType.DEPOT, "Kanchrapara Loco Depot", "KPA-DEP"),
      ),
      "CORPORATE_MULTI_BRANCH" to listOf(
        SeedUnitDef("hq", "", OrgUnitType.HEADQUARTERS, "Corporate Headquarters", "CORP-HQ"),
        SeedUnitDef("reg_east", "hq", OrgUnitType.REGION, "East Region", "REG-E"),
        SeedUnitDef("reg_west", "hq", OrgUnitType.REGION, "West Region", "REG-W"),
        SeedUnitDef("br_kol", "reg_east", OrgUnitType.BRANCH, "Kolkata Branch", "BR-KOL"),
      ),
      "MANUFACTURING_PLANTS" to listOf(
        SeedUnitDef("hq", "", OrgUnitType.HEADQUARTERS, "Central Operations HQ", "MFG-HQ"),
        SeedUnitDef("plt_1", "hq", OrgUnitType.PLANT, "Primary Assembly Plant", "PLT-01"),
        SeedUnitDef("wk_1", "plt_1", OrgUnitType.WORKSHOP, "Fabrication Workshop", "WK-FAB"),
      ),
      "EDUCATION_GROUP" to listOf(
        SeedUnitDef("hq", "", OrgUnitType.HEADQUARTERS, "Academic Group HQ", "EDU-HQ"),
        SeedUnitDef("cmp_main", "hq", OrgUnitType.CAMPUS, "Main Campus", "CMP-01"),
      ),
      "SERVICES_NETWORK" to listOf(
        SeedUnitDef("hq", "", OrgUnitType.HEADQUARTERS, "Service Operations HQ", "SRV-HQ"),
        SeedUnitDef("hub_1", "hq", OrgUnitType.REGION, "Metro Service Cluster", "HUB-01"),
      ),
    )
  }
}
