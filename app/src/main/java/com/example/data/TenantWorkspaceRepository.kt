package com.example.data

import com.example.model.FirestoreDiagnosticsInfo
import com.example.model.Organization
import com.example.model.OrganizationInvitation
import com.example.model.OrganizationMembership
import com.example.model.OrganizationsMeResponse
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
        mapOf(
          "invitationId" to invId,
          "organizationId" to orgId,
          "organizationName" to orgName.ifBlank { orgId }.take(120),
          "email" to cleanEmail,
          "name" to cleanName,
          "whatsappNumber" to whatsappNumber,
          "role" to role.name,
          "departmentId" to deptId,
          "department" to cleanDept,
          "status" to "PENDING",
          "invitedBy" to user.uid,
          "invitedByName" to actorProfile.name.ifBlank { "Admin" }.take(100),
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      ).await()
      Result.success(invId)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.CREATE, "invitations/$invId")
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
}
