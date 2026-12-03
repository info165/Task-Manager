package com.example

import com.example.data.MockWhatsAppService
import com.example.data.WhatsAppDispatchRequest
import com.example.model.PhoneFormatUtils
import com.example.model.TaskAssignment
import com.example.model.TaskIdFormatter
import com.example.model.TaskItem
import com.example.model.TaskPriority
import com.example.model.TaskStatus
import com.example.model.UserProfile
import com.example.model.UserRole
import kotlinx.coroutines.test.runTest
import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FunscholarDomainTest {

  @Test
  fun indianPhoneNormalizesToE164() {
    assertEquals("+919876543210", PhoneFormatUtils.normalizeToE164("9876543210"))
    assertEquals("+919876543210", PhoneFormatUtils.normalizeToE164("09876543210"))
    assertEquals("+919876543210", PhoneFormatUtils.normalizeToE164("91 98765-43210"))
    assertEquals("+919876543210", PhoneFormatUtils.normalizeToE164("+91 98765 43210"))
    assertTrue(PhoneFormatUtils.isValidE164OrEmpty("+919876543210"))
    assertTrue(PhoneFormatUtils.isValidE164OrEmpty(""))
    assertFalse(PhoneFormatUtils.isValidE164OrEmpty("+0123"))
  }

  @Test
  fun taskCodeFormattingMatchesReadableFormat() {
    assertEquals("FS-2026-00001", TaskIdFormatter.formatTaskCode(2026L, 1L))
    assertEquals("FS-2026-00142", TaskIdFormatter.formatTaskCode(2026L, 142L))
  }

  @Test
  fun overdueCalculationRespectsDeadlineAndTerminalStatus() {
    val now = System.currentTimeMillis()
    val pastTs = Timestamp((now - 600_000L) / 1000L, 0)
    val futureTs = Timestamp((now + 600_000L) / 1000L, 0)

    assertTrue(TaskItem(status = TaskStatus.IN_PROGRESS.name, deadlineAt = pastTs).isOverdue(now))
    assertFalse(TaskItem(status = TaskStatus.APPROVED.name, deadlineAt = pastTs).isOverdue(now))
    assertFalse(TaskItem(status = TaskStatus.CANCELLED.name, deadlineAt = pastTs).isOverdue(now))
    assertFalse(TaskItem(status = TaskStatus.COMPLETION_SUBMITTED.name, deadlineAt = pastTs).isOverdue(now))
    assertFalse(TaskItem(status = TaskStatus.ASSIGNED.name, deadlineAt = futureTs).isOverdue(now))

    assertTrue(TaskAssignment(status = TaskStatus.ASSIGNED.name, deadlineAt = pastTs).isOverdue(now))
    assertFalse(TaskAssignment(status = TaskStatus.APPROVED.name, deadlineAt = pastTs).isOverdue(now))
  }

  @Test
  fun safeEnumParsingFallsBackGracefully() {
    assertEquals(UserRole.EMPLOYEE, UserRole.fromRaw("UNKNOWN_ROLE"))
    assertEquals(UserRole.ADMIN, UserRole.fromRaw("admin"))
    assertEquals(TaskPriority.MEDIUM, TaskPriority.fromRaw(null))
    assertEquals(TaskPriority.CRITICAL, TaskPriority.fromRaw("CRITICAL"))
    assertEquals(TaskStatus.ASSIGNED, TaskStatus.fromRaw("INVALID"))
  }

  @Test
  fun mockWhatsAppServiceNeverSimulatesRealDeliveryAndFlagsMissingPhone() = runTest {
    val service = MockWhatsAppService()
    val task = TaskItem(id = "FS-2026-00001", taskCode = "FS-2026-00001", title = "Audit Kits", priority = "HIGH")
    val withPhone = UserProfile(userId = "e1", name = "Aarav", whatsappNumber = "+919876543210")
    val noPhone = UserProfile(userId = "e2", name = "Neha", whatsappNumber = "")

    val queued = service.prepareDispatch(
      WhatsAppDispatchRequest("FS-2026-00001", "FS-2026-00001", withPhone, "task_assignment", "hi", "mgr_1", listOf("e1"))
    )
    assertEquals("MOCK_MODE", queued.mode)
    assertEquals("MOCK_QUEUED", queued.deliveryStatus)

    val failed = service.prepareDispatch(
      WhatsAppDispatchRequest("FS-2026-00001", "FS-2026-00001", noPhone, "task_assignment", "hi", "mgr_1", listOf("e2"))
    )
    assertEquals("FAILED_MISSING_WHATSAPP", failed.deliveryStatus)
    assertTrue(service.buildTaskAssignedBody(task, "Aarav").contains("FS-2026-00001"))
  }

  @Test
  fun completedAndDeclinedStatusesBehaveProperlyForOverdueAndTerminalRules() {
    val now = System.currentTimeMillis()
    val pastTs = Timestamp((now - 600_000L) / 1000L, 0)

    assertTrue(TaskStatus.COMPLETED.isTerminal)
    assertFalse(TaskStatus.COMPLETED.isPendingWork)
    assertFalse(TaskItem(status = TaskStatus.COMPLETED.name, deadlineAt = pastTs).isOverdue(now))
    assertFalse(TaskAssignment(status = TaskStatus.COMPLETED.name, deadlineAt = pastTs).isOverdue(now))

    assertFalse(TaskStatus.DECLINED.isTerminal)
    assertTrue(TaskStatus.DECLINED.isPendingWork)
    assertTrue(TaskItem(status = TaskStatus.DECLINED.name, deadlineAt = pastTs).isOverdue(now))

    assertEquals(com.example.model.AvailabilityStatus.ON_LEAVE, com.example.model.AvailabilityStatus.fromRaw("on_leave"))
    assertEquals(com.example.model.AvailabilityStatus.AVAILABLE, com.example.model.AvailabilityStatus.fromRaw("bad"))
    assertEquals(com.example.model.SpeechLanguageOption.HI_IN, com.example.model.SpeechLanguageOption.fromCode("hi-IN"))
    assertEquals(com.example.model.SpeechLanguageOption.BN_IN, com.example.model.SpeechLanguageOption.fromCode("bn-IN"))
    assertEquals(com.example.model.SpeechLanguageOption.EN_IN, com.example.model.SpeechLanguageOption.fromCode("unknown"))
  }
}
