package com.example.data

import com.example.model.TaskItem
import com.example.model.UserProfile

data class WhatsAppDispatchRequest(
  val taskId: String,
  val taskCode: String,
  val recipient: UserProfile,
  val templateName: String,
  val messageBody: String,
  val createdBy: String,
  val viewerUids: List<String>,
)

data class WhatsAppDispatchResult(
  val mode: String,
  val deliveryStatus: String,
  val errorMessage: String,
)

/**
 * Clean integration contract for WhatsApp Business API dispatch.
 * Phase 1 uses [MockWhatsAppService], which explicitly logs MOCK_MODE entries
 * without faking real WhatsApp Cloud API delivery.
 */
interface WhatsAppIntegrationService {
  val isMockMode: Boolean
  suspend fun buildTaskAssignedBody(task: TaskItem, recipientName: String): String
  suspend fun buildReminderBody(task: TaskItem, recipientName: String): String
  suspend fun buildDecisionBody(taskCode: String, taskTitle: String, approved: Boolean, remarks: String): String
  suspend fun prepareDispatch(request: WhatsAppDispatchRequest): WhatsAppDispatchResult
}

class MockWhatsAppService : WhatsAppIntegrationService {
  override val isMockMode: Boolean = true

  override suspend fun buildTaskAssignedBody(task: TaskItem, recipientName: String): String {
    return "[Funscholar Task ${task.taskCode}] Hi $recipientName, you have been assigned '${task.title}' (Priority: ${task.priorityEnum.label}, Dept: ${task.department}). Reply ACCEPTED, IN_PROGRESS, BLOCKED, or DONE."
  }

  override suspend fun buildReminderBody(task: TaskItem, recipientName: String): String {
    return "[Reminder ${task.taskCode}] Hi $recipientName, please update progress on '${task.title}' (Status: ${task.statusEnum.label})."
  }

  override suspend fun buildDecisionBody(
    taskCode: String,
    taskTitle: String,
    approved: Boolean,
    remarks: String,
  ): String {
    val decision = if (approved) "APPROVED" else "REJECTED"
    val suffix = if (remarks.isNotBlank()) " Remarks: $remarks" else ""
    return "[Task $taskCode] '$taskTitle' has been marked $decision.$suffix"
  }

  override suspend fun prepareDispatch(request: WhatsAppDispatchRequest): WhatsAppDispatchResult {
    // Explicitly NEVER simulate real delivery when backend credentials & webhook are absent.
    return if (request.recipient.whatsappNumber.isBlank()) {
      WhatsAppDispatchResult(
        mode = "MOCK_MODE",
        deliveryStatus = "FAILED_MISSING_WHATSAPP",
        errorMessage = "Mock Mode: Employee has no E.164 WhatsApp number configured.",
      )
    } else {
      WhatsAppDispatchResult(
        mode = "MOCK_MODE",
        deliveryStatus = "MOCK_QUEUED",
        errorMessage = "MOCK MODE: Message logged in Firestore; real WhatsApp Cloud API backend not yet connected.",
      )
    }
  }
}
