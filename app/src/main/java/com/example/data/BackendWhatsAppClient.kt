package com.example.data

import com.example.model.AvailabilityStatus
import com.example.model.IntegrationHealthReport
import com.example.model.RoutingCandidate
import com.example.model.RoutingRecommendation
import com.example.model.ServiceHealthNode
import com.example.model.TaskPriority
import com.example.model.VoiceTaskDraftResult
import com.example.model.VoiceTaskExtraction
import com.example.model.WhatsappTestDispatchResult
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

class BackendHttpException(
  val statusCode: Int,
  message: String,
) : IllegalStateException(message)

data class BackendHealthReport(
  val providerMode: String,
  val connected: Boolean,
  val status: String,
  val details: String,
  val businessPhoneDisplay: String = "",
  val fullHealth: IntegrationHealthReport? = null,
)

class BackendWhatsAppClient(
  private val httpClient: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(45, TimeUnit.SECONDS)
    .writeTimeout(30, TimeUnit.SECONDS)
    .build(),
) {
  private val jsonMedia = "application/json; charset=utf-8".toMediaType()

  private fun normalizeBaseUrl(rawUrl: String): String {
    val trimmed = rawUrl.trim().trimEnd('/')
    require(
      trimmed.startsWith("https://") ||
        trimmed.startsWith("http://10.0.2.2") ||
        trimmed.startsWith("http://127.0.0.1")
    ) {
      "Backend Service URL must use HTTPS (or local emulator 10.0.2.2 for development)."
    }
    return trimmed
  }

  suspend fun checkHealth(backendUrl: String, idToken: String): Result<BackendHealthReport> =
    withContext(Dispatchers.IO) {
      runCatching {
        val base = normalizeBaseUrl(backendUrl)
        val req = Request.Builder()
          .url("$base/api/integrations/whatsapp/health")
          .get()
          .header("Authorization", "Bearer $idToken")
          .build()
        httpClient.newCall(req).execute().use { resp ->
          val rawBody = resp.body?.string().orEmpty()
          if (!resp.isSuccessful) {
            throw BackendHttpException(resp.code, extractError(rawBody, resp.code))
          }
          val json = JSONObject(rawBody)
          val full = parseFullHealth(json)
          BackendHealthReport(
            providerMode = full.providerMode,
            connected = full.connected,
            status = full.status,
            details = full.details,
            businessPhoneDisplay = full.businessPhoneDisplay,
            fullHealth = full,
          )
        }
      }
    }

  suspend fun checkWhatsappHealth(
    backendUrl: String,
    idToken: String,
  ): Result<IntegrationHealthReport> = withContext(Dispatchers.IO) {
    runCatching {
      val base = normalizeBaseUrl(backendUrl)
      val req = Request.Builder()
        .url("$base/api/whatsapp/health")
        .get()
        .header("Authorization", "Bearer $idToken")
        .build()
      httpClient.newCall(req).execute().use { resp ->
        val rawBody = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) {
          throw BackendHttpException(resp.code, extractError(rawBody, resp.code))
        }
        parseFullHealth(JSONObject(rawBody))
      }
    }
  }

  suspend fun fetchFullIntegrationHealth(
    backendUrl: String,
    idToken: String,
  ): Result<IntegrationHealthReport> = withContext(Dispatchers.IO) {
    runCatching {
      val base = normalizeBaseUrl(backendUrl)
      val req = Request.Builder()
        .url("$base/api/integrations/health")
        .get()
        .header("Authorization", "Bearer $idToken")
        .build()
      httpClient.newCall(req).execute().use { resp ->
        val rawBody = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) {
          throw BackendHttpException(resp.code, extractError(rawBody, resp.code))
        }
        parseFullHealth(JSONObject(rawBody))
      }
    }
  }

  suspend fun processVoiceTask(
    backendUrl: String,
    idToken: String,
    audioFile: File?,
    audioMimeType: String = "audio/mp4",
    transcriptOverride: String = "",
    languageCode: String = "en-IN",
  ): Result<VoiceTaskDraftResult> = withContext(Dispatchers.IO) {
    runCatching {
      val base = normalizeBaseUrl(backendUrl)
      val body = if (audioFile != null) {
        MultipartBody.Builder()
          .setType(MultipartBody.FORM)
          .addFormDataPart("languageCode", languageCode)
          .apply {
            if (transcriptOverride.isNotBlank()) {
              addFormDataPart("transcript", transcriptOverride)
            }
          }
          .addFormDataPart(
            "audio",
            audioFile.name,
            audioFile.asRequestBody(audioMimeType.toMediaType()),
          )
          .build()
      } else {
        JSONObject().apply {
          put("languageCode", languageCode)
          put("transcript", transcriptOverride)
        }.toString().toRequestBody(jsonMedia)
      }

      val req = Request.Builder()
        .url("$base/api/voice-tasks/process")
        .post(body)
        .header("Authorization", "Bearer $idToken")
        .build()

      httpClient.newCall(req).execute().use { resp ->
        val rawBody = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) {
          throw BackendHttpException(resp.code, extractError(rawBody, resp.code))
        }
        val json = JSONObject(rawBody)
        VoiceTaskDraftResult(
          draftId = json.optString("draftId", ""),
          languageCode = json.optString("languageCode", languageCode),
          transcript = json.optString("transcript", transcriptOverride),
          asrMode = json.optString("asrMode", "TEXT_INPUT"),
          geminiMode = json.optString("geminiMode", "LIVE"),
          extraction = parseExtraction(json.optJSONObject("extraction")),
          routing = parseRouting(json.optJSONObject("routing")),
        )
      }
    }
  }

  suspend fun recommendRouting(
    backendUrl: String,
    idToken: String,
    extraction: VoiceTaskExtraction,
  ): Result<RoutingRecommendation> = withContext(Dispatchers.IO) {
    runCatching {
      val base = normalizeBaseUrl(backendUrl)
      val extJson = JSONObject().apply {
        put("taskTitle", extraction.taskTitle)
        put("taskDescription", extraction.taskDescription)
        put("department", extraction.department)
        put("requiredDesignation", extraction.requiredDesignation)
        put("requiredSkills", JSONArray(extraction.requiredSkills))
        put("employeeNameMentioned", extraction.employeeNameMentioned)
        put("priority", extraction.priority.name)
        put("deadlineIso", extraction.deadlineIso ?: JSONObject.NULL)
        put("deadlineDisplay", extraction.deadlineDisplay ?: JSONObject.NULL)
        put("location", extraction.location)
        put("completionEvidenceRequired", extraction.completionEvidenceRequired)
        put("missingInformation", JSONArray(extraction.missingInformation))
        put("clarificationRequired", extraction.clarificationRequired)
        put("clarificationQuestion", extraction.clarificationQuestion)
      }
      val payload = JSONObject().apply { put("extraction", extJson) }

      val req = Request.Builder()
        .url("$base/api/routing/recommend")
        .post(payload.toString().toRequestBody(jsonMedia))
        .header("Authorization", "Bearer $idToken")
        .build()

      httpClient.newCall(req).execute().use { resp ->
        val rawBody = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) {
          throw BackendHttpException(resp.code, extractError(rawBody, resp.code))
        }
        parseRouting(JSONObject(rawBody))
      }
    }
  }

  suspend fun confirmVoiceTask(
    backendUrl: String,
    idToken: String,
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
  ): Result<Pair<String, String>> = withContext(Dispatchers.IO) {
    runCatching {
      val base = normalizeBaseUrl(backendUrl)
      val payload = JSONObject().apply {
        put("title", title)
        put("description", description)
        put("additionalInstructions", additionalInstructions)
        put("department", department)
        put("requiredDesignation", requiredDesignation)
        put("requiredSkills", JSONArray(requiredSkills))
        put("location", location)
        put("completionEvidenceRequired", completionEvidenceRequired)
        put("priority", priority.name)
        put("deadlineIso", deadlineIso)
        put("assignedEmployeeIds", JSONArray(assignedEmployeeIds))
        put("teamId", teamId)
        put("teamName", teamName)
        put("transcript", transcript)
        put("autoSendWhatsapp", autoSendWhatsapp)
      }
      val req = Request.Builder()
        .url("$base/api/voice-tasks/$draftId/confirm")
        .post(payload.toString().toRequestBody(jsonMedia))
        .header("Authorization", "Bearer $idToken")
        .build()

      httpClient.newCall(req).execute().use { resp ->
        val rawBody = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) {
          throw BackendHttpException(resp.code, extractError(rawBody, resp.code))
        }
        val json = JSONObject(rawBody)
        val taskCode = json.optString("taskCode", json.optString("taskId", ""))
        val count = json.optJSONArray("whatsappDispatchResults")?.length() ?: 0
        val summary = if (count > 0) {
          "Task $taskCode assigned & WhatsApp sent to $count employee(s)."
        } else {
          "Task $taskCode created & assigned."
        }
        taskCode to summary
      }
    }
  }

  suspend fun cancelVoiceTaskDraft(
    backendUrl: String,
    idToken: String,
    draftId: String,
  ): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      val base = normalizeBaseUrl(backendUrl)
      val req = Request.Builder()
        .url("$base/api/voice-tasks/$draftId/cancel")
        .post("{}".toRequestBody(jsonMedia))
        .header("Authorization", "Bearer $idToken")
        .build()
      httpClient.newCall(req).execute().use { resp ->
        val rawBody = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) {
          throw BackendHttpException(resp.code, extractError(rawBody, resp.code))
        }
      }
    }
  }

  suspend fun notifyTaskAssignments(
    backendUrl: String,
    idToken: String,
    taskId: String,
    assignmentIds: List<String>? = null,
  ): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
      val base = normalizeBaseUrl(backendUrl)
      val payload = JSONObject().apply {
        put("taskId", taskId)
        if (!assignmentIds.isNullOrEmpty()) {
          put("assignmentIds", JSONArray(assignmentIds))
        }
      }
      val req = Request.Builder()
        .url("$base/api/whatsapp/send-task")
        .post(payload.toString().toRequestBody(jsonMedia))
        .header("Authorization", "Bearer $idToken")
        .build()
      httpClient.newCall(req).execute().use { resp ->
        val rawBody = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) {
          throw BackendHttpException(resp.code, extractError(rawBody, resp.code))
        }
        val json = JSONObject(rawBody)
        val count = json.optJSONArray("results")?.length() ?: 0
        "Backend processed WhatsApp notifications for $count assignee(s)."
      }
    }
  }

  suspend fun sendReminder(
    backendUrl: String,
    idToken: String,
    taskId: String,
    assignmentId: String,
  ): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
      val base = normalizeBaseUrl(backendUrl)
      val req = Request.Builder()
        .url("$base/api/tasks/$taskId/assignments/$assignmentId/remind")
        .post("{}".toRequestBody(jsonMedia))
        .header("Authorization", "Bearer $idToken")
        .build()
      httpClient.newCall(req).execute().use { resp ->
        val rawBody = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) {
          throw BackendHttpException(resp.code, extractError(rawBody, resp.code))
        }
        val json = JSONObject(rawBody)
        val resultObj = json.optJSONObject("result")
        val mode = resultObj?.optString("mode", "MOCK") ?: "MOCK"
        val status = resultObj?.optString("deliveryStatus", "QUEUED") ?: "QUEUED"
        "Reminder dispatched via backend ($mode • $status)."
      }
    }
  }

  suspend fun reviewAssignment(
    backendUrl: String,
    idToken: String,
    taskId: String,
    assignmentId: String,
    decision: String,
    reviewRemarks: String,
  ): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
      val base = normalizeBaseUrl(backendUrl)
      val payload = JSONObject().apply {
        put("decision", decision)
        put("reviewRemarks", reviewRemarks)
      }
      val req = Request.Builder()
        .url("$base/api/tasks/$taskId/assignments/$assignmentId/review")
        .post(payload.toString().toRequestBody(jsonMedia))
        .header("Authorization", "Bearer $idToken")
        .build()
      httpClient.newCall(req).execute().use { resp ->
        val rawBody = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) {
          throw BackendHttpException(resp.code, extractError(rawBody, resp.code))
        }
        val json = JSONObject(rawBody)
        val dispatch = json.optJSONObject("dispatch")
        val mode = dispatch?.optString("mode", "MOCK") ?: "MOCK"
        val status = dispatch?.optString("deliveryStatus", "QUEUED") ?: "QUEUED"
        "Decision saved & WhatsApp notice processed ($mode • $status)."
      }
    }
  }

  suspend fun sendTestMessage(
    backendUrl: String,
    idToken: String,
    toPhoneE164: String,
  ): Result<WhatsappTestDispatchResult> = withContext(Dispatchers.IO) {
    runCatching {
      val base = normalizeBaseUrl(backendUrl)
      val payload = JSONObject().apply {
        put("toPhoneE164", toPhoneE164)
        put("templateName", "hello_world")
        put("languageCode", "en_US")
      }
      val req = Request.Builder()
        .url("$base/api/whatsapp/test-send")
        .post(payload.toString().toRequestBody(jsonMedia))
        .header("Authorization", "Bearer $idToken")
        .build()
      httpClient.newCall(req).execute().use { resp ->
        val rawBody = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) {
          throw BackendHttpException(resp.code, extractError(rawBody, resp.code))
        }
        val json = JSONObject(rawBody)
        val msgId = json.optString("messageId", json.optString("externalMessageId", ""))
        WhatsappTestDispatchResult(
          ok = json.optBoolean("ok", msgId.isNotBlank()),
          mode = json.optString("mode", "LIVE"),
          deliveryStatus = json.optString("deliveryStatus", "SENT"),
          messageId = msgId,
          recipientPhoneE164 = json.optString("toPhoneE164", toPhoneE164),
          templateName = json.optString("templateName", "hello_world"),
          errorMessage = json.optString("errorMessage", ""),
        )
      }
    }
  }

  private fun parseFullHealth(json: JSONObject): IntegrationHealthReport {
    fun parseNode(obj: JSONObject?): ServiceHealthNode? {
      if (obj == null) return null
      return ServiceHealthNode(
        configured = obj.optBoolean("configured", false),
        mode = obj.optString("mode", "UNCONFIGURED"),
        status = obj.optString("status", "NOT_CONFIGURED"),
        details = obj.optString("details", ""),
        model = obj.optString("model", ""),
      )
    }

    val credentialsObj = json.optJSONObject("credentials")
      ?: json.optJSONObject("credentialsConfigured")
    val hasPhoneNumberId = credentialsObj?.optBoolean("hasPhoneNumberId", false) ?: false
    val connStatus = json.optString(
      "whatsappConnectionStatus",
      json.optString("connectionStatus", json.optString("status", "UNKNOWN")),
    )
    val backendStatus = json.optString(
      "backendStatus",
      if (json.optBoolean("ok", true)) "OK" else "ERROR",
    )
    val graphVersion = json.optString("graphApiVersion", "")

    return IntegrationHealthReport(
      backendStatus = backendStatus,
      providerMode = json.optString("providerMode", "MOCK"),
      connected = json.optBoolean("connected", false),
      status = json.optString("status", connStatus),
      details = json.optString("details", ""),
      businessPhoneDisplay = json.optString("businessPhoneDisplay", ""),
      phoneNumberIdConfigured = hasPhoneNumberId,
      graphApiVersion = graphVersion,
      firebaseStatus = json.optString("firebaseStatus", "CONNECTED"),
      whatsappConnectionStatus = connStatus,
      webhookStatus = json.optString("webhookStatus", "NOT_CONFIGURED"),
      webhookVerified = json.optBoolean("webhookVerified", false),
      lastWebhookReceivedAt = json.optNullableString("lastWebhookReceivedAt"),
      lastSuccessfulMessageAt = json.optNullableString("lastSuccessfulMessageAt"),
      lastTestMessageId = json.optNullableString("lastTestMessageId"),
      lastTestDeliveryStatus = json.optNullableString("lastTestDeliveryStatus"),
      lastTestRecipient = json.optNullableString("lastTestRecipient"),
      lastTestError = json.optNullableString("lastTestError"),
      failedMessageCount = json.optInt("failedMessageCount", 0),
      asrHealth = parseNode(json.optJSONObject("asrHealth")),
      geminiHealth = parseNode(json.optJSONObject("geminiHealth")),
    )
  }

  private fun parseExtraction(obj: JSONObject?): VoiceTaskExtraction {
    if (obj == null) return VoiceTaskExtraction()
    return VoiceTaskExtraction(
      taskTitle = obj.optString("taskTitle", ""),
      taskDescription = obj.optString("taskDescription", ""),
      department = obj.optString("department", ""),
      requiredDesignation = obj.optString("requiredDesignation", ""),
      requiredSkills = obj.optJSONArray("requiredSkills").toStringList(),
      employeeNameMentioned = obj.optString("employeeNameMentioned", ""),
      priority = TaskPriority.fromRaw(obj.optString("priority", "MEDIUM")),
      deadlineIso = obj.optNullableString("deadlineIso"),
      deadlineDisplay = obj.optNullableString("deadlineDisplay"),
      location = obj.optString("location", ""),
      completionEvidenceRequired = obj.optBoolean("completionEvidenceRequired", false),
      missingInformation = obj.optJSONArray("missingInformation").toStringList(),
      clarificationRequired = obj.optBoolean("clarificationRequired", false),
      clarificationQuestion = obj.optString("clarificationQuestion", ""),
    )
  }

  private fun parseRouting(obj: JSONObject?): RoutingRecommendation {
    if (obj == null) return RoutingRecommendation()
    val candArr = obj.optJSONArray("candidates") ?: JSONArray()
    val candidates = buildList {
      for (i in 0 until candArr.length()) {
        val c = candArr.optJSONObject(i) ?: continue
        add(
          RoutingCandidate(
            employeeId = c.optString("employeeId", ""),
            userId = c.optString("userId", ""),
            employeeCode = c.optString("employeeCode", ""),
            fullName = c.optString("fullName", ""),
            department = c.optString("department", ""),
            designation = c.optString("designation", ""),
            skills = c.optJSONArray("skills").toStringList(),
            whatsappNumber = c.optString("whatsappNumber", ""),
            availabilityStatus = AvailabilityStatus.fromRaw(c.optString("availabilityStatus", "AVAILABLE")),
            currentOpenTaskCount = c.optInt("currentOpenTaskCount", 0),
            score = c.optInt("score", 0),
            matchReasons = c.optJSONArray("matchReasons").toStringList(),
            warnings = c.optJSONArray("warnings").toStringList(),
          )
        )
      }
    }
    return RoutingRecommendation(
      candidates = candidates,
      recommendedEmployeeIds = obj.optJSONArray("recommendedEmployeeIds").toStringList(),
      autoAssignEligible = obj.optBoolean("autoAssignEligible", false),
      autoAssignReason = obj.optString("autoAssignReason", ""),
      needsClarification = obj.optBoolean("needsClarification", false),
      clarificationReason = obj.optString("clarificationReason", ""),
      matchedRuleId = obj.optNullableString("matchedRuleId"),
      matchedRuleName = obj.optNullableString("matchedRuleName"),
    )
  }

  private fun JSONArray?.toStringList(): List<String> {
    if (this == null) return emptyList()
    return buildList {
      for (i in 0 until length()) {
        val s = optString(i, "").trim()
        if (s.isNotEmpty()) add(s)
      }
    }
  }

  private fun JSONObject.optNullableString(key: String): String? {
    if (!has(key) || isNull(key)) return null
    val v = optString(key, "").trim()
    return v.ifEmpty { null }
  }

  private fun extractError(rawBody: String, statusCode: Int): String {
    return try {
      val msg = JSONObject(rawBody).optString("error", "")
      if (msg.isNotBlank()) msg else "Backend returned HTTP $statusCode"
    } catch (_: Exception) {
      "Backend returned HTTP $statusCode"
    }
  }
}
