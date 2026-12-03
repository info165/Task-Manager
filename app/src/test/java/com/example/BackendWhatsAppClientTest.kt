package com.example

import com.example.data.BackendHttpException
import com.example.data.BackendWhatsAppClient
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BackendWhatsAppClientTest {

  private lateinit var server: HttpServer
  private lateinit var baseUrl: String
  private var lastAuthHeader: String? = null
  private var lastRequestPath: String? = null
  private var nextStatusCode: Int = 200
  private var nextResponseJson: String = "{}"

  private val client = BackendWhatsAppClient()

  @Before
  fun setUp() {
    server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    server.createContext("/") { exchange ->
      lastAuthHeader = exchange.requestHeaders.getFirst("Authorization")
      lastRequestPath = exchange.requestURI.path
      val bytes = nextResponseJson.toByteArray(Charsets.UTF_8)
      exchange.responseHeaders.add("Content-Type", "application/json")
      exchange.sendResponseHeaders(nextStatusCode, bytes.size.toLong())
      exchange.responseBody.use { it.write(bytes) }
    }
    server.start()
    baseUrl = "http://127.0.0.1:${server.address.port}"
  }

  @After
  fun tearDown() {
    server.stop(0)
  }

  @Test
  fun checkHealthAttachesBearerTokenAndParsesReport() = runTest {
    nextStatusCode = 200
    nextResponseJson = """
      {
        "providerMode": "LIVE",
        "connected": true,
        "status": "CONNECTED",
        "details": "Meta Cloud API connected",
        "businessPhoneDisplay": "+91 98765 43210"
      }
    """.trimIndent()

    val res = client.checkHealth(baseUrl, "firebase_jwt_123")
    assertTrue(res.isSuccess)
    assertEquals("Bearer firebase_jwt_123", lastAuthHeader)
    assertEquals("/api/integrations/whatsapp/health", lastRequestPath)
    val report = res.getOrThrow()
    assertEquals("LIVE", report.providerMode)
    assertTrue(report.connected)
  }

  @Test
  fun notifyAndReviewReturnReadableResultOnSuccess() = runTest {
    nextStatusCode = 200
    nextResponseJson = """{"ok":true,"results":[{"assignmentId":"FS-2026-00001_emp_1"}]}"""
    val notifyRes = client.notifyTaskAssignments(baseUrl, "tok_abc", "FS-2026-00001", listOf("FS-2026-00001_emp_1"))
    assertTrue(notifyRes.isSuccess)
    assertTrue(notifyRes.getOrThrow().contains("1 assignee(s)"))

    nextResponseJson = """{"ok":true,"decision":"APPROVED","dispatch":{"mode":"LIVE","deliveryStatus":"SENT"}}"""
    val reviewRes = client.reviewAssignment(baseUrl, "tok_abc", "FS-2026-00001", "FS-2026-00001_emp_1", "APPROVED", "Great work")
    assertTrue(reviewRes.isSuccess)
    assertTrue(reviewRes.getOrThrow().contains("LIVE"))
  }

  @Test
  fun rejectsInsecureNonLocalHttpUrl() = runTest {
    val res = client.checkHealth("http://example.com", "tok")
    assertTrue(res.isFailure)
    assertTrue(res.exceptionOrNull() is IllegalArgumentException)
  }

  @Test
  fun surfacesBackendHttpStatusAndHandlesUnavailableServerGracefully() = runTest {
    nextStatusCode = 403
    nextResponseJson = """{"error":"Managers cannot self-approve their own assignment."}"""
    val forbiddenRes = client.reviewAssignment(baseUrl, "tok", "FS-2026-00001", "a1", "APPROVED", "")
    assertTrue(forbiddenRes.isFailure)
    val ex = forbiddenRes.exceptionOrNull() as? BackendHttpException
    assertEquals(403, ex?.statusCode)

    nextStatusCode = 500
    nextResponseJson = """{"error":"WhatsApp API temporarily unavailable"}"""
    val serverErrRes = client.sendReminder(baseUrl, "tok", "FS-2026-00001", "a1")
    assertTrue(serverErrRes.isFailure)
    val errEx = serverErrRes.exceptionOrNull() as? BackendHttpException
    assertEquals(500, errEx?.statusCode)
  }

  @Test
  fun processVoiceTaskMultipartConfirmCancelAndFetchFullHealthWorkCleanly() = runTest {
    nextStatusCode = 200
    nextResponseJson = """
      {
        "draftId": "draft_abc123",
        "languageCode": "hi-IN",
        "transcript": "Kal robotics kits inspect karna hai",
        "asrMode": "MOCK",
        "geminiMode": "MOCK",
        "extraction": {
          "taskTitle": "Inspect Robotics Kits",
          "taskDescription": "Verify 25 kits",
          "department": "Operations",
          "requiredDesignation": "Technician",
          "requiredSkills": ["robotics"],
          "employeeNameMentioned": "",
          "priority": "HIGH",
          "deadlineIso": "2026-04-02T11:30:00.000Z",
          "deadlineDisplay": "Tomorrow 5 PM IST",
          "location": "Lab 1",
          "completionEvidenceRequired": true,
          "missingInformation": [],
          "clarificationRequired": false,
          "clarificationQuestion": ""
        },
        "routing": {
          "candidates": [{
            "employeeId": "emp_1",
            "userId": "emp_1",
            "employeeCode": "EMP-101",
            "fullName": "Rohan Das",
            "department": "Operations",
            "designation": "Technician",
            "skills": ["robotics"],
            "whatsappNumber": "+919876543210",
            "availabilityStatus": "AVAILABLE",
            "currentOpenTaskCount": 1,
            "score": 95,
            "matchReasons": ["Skills: robotics"],
            "warnings": []
          }],
          "recommendedEmployeeIds": ["emp_1"],
          "autoAssignEligible": true,
          "autoAssignReason": "Single top match",
          "needsClarification": false,
          "clarificationReason": "",
          "matchedRuleId": "rule_1",
          "matchedRuleName": "Ops Rule"
        }
      }
    """.trimIndent()

    val tempAudio = java.io.File.createTempFile("voice_test", ".m4a").apply {
      writeBytes(byteArrayOf(1, 2, 3, 4))
    }
    try {
      val draftRes = client.processVoiceTask(
        backendUrl = baseUrl,
        idToken = "tok_admin",
        audioFile = tempAudio,
        audioMimeType = "audio/mp4",
        languageCode = "hi-IN",
      )
      assertTrue(draftRes.isSuccess)
      assertEquals("/api/voice-tasks/process", lastRequestPath)
      val draft = draftRes.getOrThrow()
      assertEquals("draft_abc123", draft.draftId)
      assertEquals("Inspect Robotics Kits", draft.extraction.taskTitle)
      assertEquals(1, draft.routing.candidates.size)
      assertTrue(draft.routing.autoAssignEligible)

      nextResponseJson = """{"ok":true,"taskCode":"FS-2026-00099","whatsappDispatchResults":[{"employeeId":"emp_1"}]}"""
      val confirmRes = client.confirmVoiceTask(
        backendUrl = baseUrl,
        idToken = "tok_admin",
        draftId = "draft_abc123",
        title = "Inspect Robotics Kits",
        description = "Verify 25 kits",
        additionalInstructions = "",
        department = "Operations",
        requiredDesignation = "Technician",
        requiredSkills = listOf("robotics"),
        location = "Lab 1",
        completionEvidenceRequired = true,
        priority = com.example.model.TaskPriority.HIGH,
        deadlineIso = "2026-04-02T11:30:00.000Z",
        assignedEmployeeIds = listOf("emp_1"),
        teamId = "",
        teamName = "",
        transcript = draft.transcript,
        autoSendWhatsapp = true,
      )
      assertTrue(confirmRes.isSuccess)
      assertEquals("/api/voice-tasks/draft_abc123/confirm", lastRequestPath)
      assertEquals("FS-2026-00099", confirmRes.getOrThrow().first)

      nextResponseJson = """
        {
          "providerMode": "MOCK",
          "connected": false,
          "status": "MOCK_MODE_ACTIVE",
          "details": "Ready",
          "firebaseStatus": "CONNECTED",
          "whatsappConnectionStatus": "MOCK_MODE_ACTIVE",
          "webhookStatus": "ACTIVE_RECEIVING",
          "lastWebhookReceivedAt": "2026-04-01T10:00:00.000Z",
          "lastSuccessfulMessageAt": "2026-04-01T10:01:00.000Z",
          "failedMessageCount": 2,
          "asrHealth": {"configured": true, "mode": "LIVE", "status": "CONFIGURED", "details": "STT V2 ready"},
          "geminiHealth": {"configured": true, "mode": "LIVE", "status": "CONFIGURED", "details": "Gemini ready", "model": "gemini-2.5-flash"}
        }
      """.trimIndent()
      val healthRes = client.fetchFullIntegrationHealth(baseUrl, "tok_admin")
      assertTrue(healthRes.isSuccess)
      assertEquals("/api/integrations/health", lastRequestPath)
      val health = healthRes.getOrThrow()
      assertEquals("CONNECTED", health.firebaseStatus)
      assertEquals(2, health.failedMessageCount)
      assertEquals("CONFIGURED", health.asrHealth?.status)
      assertEquals("CONFIGURED", health.geminiHealth?.status)
    } finally {
      tempAudio.delete()
    }
  }
}
