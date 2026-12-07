package com.example.data

import com.example.model.BulkEmployeeImportRow
import com.example.model.DepartmentMetricBreakdown
import com.example.model.OperationalReportSummary
import com.example.model.PhoneFormatUtils
import com.example.model.TaskItem
import com.example.model.TenantRole
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

/**
 * Pure Kotlin / Android OOXML (.xlsx) and CSV reader & exporter.
 * Handles employee bulk import templates, spreadsheet parsing, and operational report exports
 * with zero external heavyweight Excel dependencies.
 */
object BulkImportExportHelper {

  private val DISALLOWED_ADMIN_ROLES = setOf(
    "PLATFORM_SUPER_ADMIN",
    "SUPER_ADMIN",
    "ORGANIZATION_OWNER",
    "OWNER",
    "ORGANIZATION_ADMIN",
    "ADMIN",
    "ZONE_ADMIN",
    "DIVISION_ADMIN",
    "DRM",
  )

  fun isPrivilegedRoleAttempt(rawRole: String?): Boolean {
    val norm = rawRole?.trim()?.uppercase(Locale.US) ?: return false
    return norm.isNotEmpty() && norm in DISALLOWED_ADMIN_ROLES
  }

  /**
   * Security invariant: Spreadsheet uploads can NEVER assign privileged admin or owner roles.
   * Only EMPLOYEE / MANAGER / DEPARTMENT_HEAD / UNIT_IN_CHARGE are permitted if valid; privileged strings clamp to EMPLOYEE.
   */
  fun sanitizeBulkImportRole(rawRole: String?): TenantRole {
    val norm = rawRole?.trim()?.uppercase(Locale.US) ?: return TenantRole.EMPLOYEE
    if (norm.isEmpty() || norm in DISALLOWED_ADMIN_ROLES) return TenantRole.EMPLOYEE
    return when (norm) {
      "MANAGER", "DEPARTMENT_HEAD", "UNIT_IN_CHARGE", "EMPLOYEE" -> TenantRole.fromRaw(norm)
      else -> TenantRole.EMPLOYEE
    }
  }

  fun parseEmployeeRows(bytes: ByteArray, fileName: String = ""): List<BulkEmployeeImportRow> {
    val lower = fileName.trim().lowercase(Locale.US)
    val looksLikeZip = bytes.size >= 4 &&
      bytes[0] == 0x50.toByte() &&
      bytes[1] == 0x4B.toByte()
    return if (lower.endsWith(".xlsx") || looksLikeZip) {
      parseXlsxEmployeeRows(bytes)
    } else {
      parseCsvEmployeeRows(bytes.toString(Charsets.UTF_8))
    }
  }

  fun parseCsvEmployeeRows(csvText: String): List<BulkEmployeeImportRow> {
    val lines = csvText
      .replace("\uFEFF", "")
      .split(Regex("\\r?\\n"))
      .map { it.trim() }
      .filter { it.isNotEmpty() }
    if (lines.size < 2) return emptyList()
    val matrix = lines.map(::splitCsvLine)
    return mapTableToEmployeeRows(matrix)
  }

  fun parseXlsxEmployeeRows(xlsxBytes: ByteArray): List<BulkEmployeeImportRow> {
    val sharedStrings = mutableListOf<String>()
    var sheetXml: ByteArray? = null

    ZipInputStream(ByteArrayInputStream(xlsxBytes)).use { zis ->
      var entry = zis.nextEntry
      while (entry != null) {
        val name = entry.name.lowercase(Locale.US)
        if (name == "xl/sharedstrings.xml") {
          val bytes = zis.readBytes()
          sharedStrings.addAll(parseSharedStringsXml(bytes))
        } else if (sheetXml == null && name.startsWith("xl/worksheets/sheet") && name.endsWith(".xml")) {
          sheetXml = zis.readBytes()
        }
        zis.closeEntry()
        entry = zis.nextEntry
      }
    }

    val xmlBytes = sheetXml ?: return emptyList()
    val table = parseWorksheetXml(xmlBytes, sharedStrings)
    return mapTableToEmployeeRows(table)
  }

  fun generateEmployeeCsvTemplate(): String {
    val rows = listOf(
      listOf(
        "Name",
        "Designation",
        "Department",
        "WhatsApp Number",
        "Unit",
        "Division",
        "Employee Code",
        "Reporting Manager",
        "Email",
      ),
      listOf(
        "Subhajit Sen",
        "Station Master",
        "Operating",
        "+919830011223",
        "Howrah Junction Station",
        "Howrah Division",
        "ER-HWH-101",
        "DRM Howrah",
        "subhajit.sen@railway-ops.example",
      ),
      listOf(
        "Priya Chatterjee",
        "Section Engineer",
        "Signal and Telecom",
        "+919830044556",
        "Liluah Workshop & Yard",
        "Howrah Division",
        "ER-LLH-204",
        "Subhajit Sen",
        "priya.c@railway-ops.example",
      ),
    )
    return rows.joinToString("\n") { cols -> cols.joinToString(",") { csvEscape(it) } }
  }

  fun generateEmployeeXlsxTemplateBytes(): ByteArray {
    val rows = listOf(
      listOf(
        "Name",
        "Designation",
        "Department",
        "WhatsApp Number",
        "Unit",
        "Division",
        "Employee Code",
        "Reporting Manager",
        "Email",
      ),
      listOf(
        "Subhajit Sen",
        "Station Master",
        "Operating",
        "+919830011223",
        "Howrah Junction Station",
        "Howrah Division",
        "ER-HWH-101",
        "DRM Howrah",
        "subhajit.sen@railway-ops.example",
      ),
      listOf(
        "Priya Chatterjee",
        "Section Engineer",
        "Signal and Telecom",
        "+919830044556",
        "Liluah Workshop & Yard",
        "Howrah Division",
        "ER-LLH-204",
        "Subhajit Sen",
        "priya.c@railway-ops.example",
      ),
    )
    return writeSimpleXlsx("Employees", rows)
  }

  fun generateOperationalReportCsv(
    organizationName: String,
    scopeLabel: String,
    summary: OperationalReportSummary,
    tasks: List<TaskItem>,
  ): String {
    val sb = StringBuilder()
    sb.appendLine("${csvEscape("Organisation")},${csvEscape(organizationName)}")
    sb.appendLine("${csvEscape("Hierarchy Scope")},${csvEscape(scopeLabel)}")
    sb.appendLine("Total Tasks,${summary.totalTasks}")
    sb.appendLine("Completed,${summary.completedCount}")
    sb.appendLine("Overdue,${summary.overdueCount}")
    sb.appendLine("Pending Approval,${summary.pendingApprovalCount}")
    sb.appendLine("Blocked,${summary.blockedCount}")
    sb.appendLine("Avg Completion (mins),${summary.averageCompletionMinutes}")
    sb.appendLine("WhatsApp Delivery Failures,${summary.whatsappDeliveryFailures}")
    sb.appendLine()
    sb.appendLine("Department,Total,Completed,Overdue")
    summary.byDepartment.forEach { d ->
      sb.appendLine("${csvEscape(d.department)},${d.total},${d.completed},${d.overdue}")
    }
    sb.appendLine()
    sb.appendLine("Task Code,Title,Unit,Department,Assignees,Priority,Status,Overdue")
    tasks.forEach { t ->
      sb.appendLine(
        listOf(
          t.taskCode,
          t.title,
          t.unitName.ifBlank { "Organisation Root" },
          t.department,
          t.assignedEmployeeNames.joinToString("; "),
          t.priority,
          t.status,
          if (t.isOverdue()) "YES" else "NO",
        ).joinToString(",") { csvEscape(it) }
      )
    }
    return sb.toString()
  }

  fun generateOperationalReportXlsxBytes(
    organizationName: String,
    scopeLabel: String,
    summary: OperationalReportSummary,
    tasks: List<TaskItem>,
  ): ByteArray {
    val rows = mutableListOf<List<String>>()
    rows += listOf("Organisation", organizationName, "Scope", scopeLabel)
    rows += listOf("Metric", "Count", "Metric", "Count")
    rows += listOf("Total Tasks", summary.totalTasks.toString(), "Completed", summary.completedCount.toString())
    rows += listOf("Overdue", summary.overdueCount.toString(), "Pending Approval", summary.pendingApprovalCount.toString())
    rows += listOf("Blocked", summary.blockedCount.toString(), "Avg Completion (min)", summary.averageCompletionMinutes.toString())
    rows += listOf("WhatsApp Failures", summary.whatsappDeliveryFailures.toString(), "Employees in Scope", summary.employeeCount.toString())
    rows += listOf("")
    rows += listOf("Task Code", "Title", "Unit", "Department", "Assignees", "Priority", "Status", "Overdue")
    tasks.forEach { t ->
      rows += listOf(
        t.taskCode,
        t.title,
        t.unitName.ifBlank { "Organisation Root" },
        t.department,
        t.assignedEmployeeNames.joinToString("; "),
        t.priority,
        t.status,
        if (t.isOverdue()) "YES" else "NO",
      )
    }
    return writeSimpleXlsx("Operational Report", rows)
  }

  private fun mapTableToEmployeeRows(table: List<List<String>>): List<BulkEmployeeImportRow> {
    if (table.size < 2) return emptyList()
    val headers = table.first().map { it.lowercase(Locale.US).replace(Regex("[^a-z0-9]"), "") }
    fun findIdx(vararg candidates: String): Int =
      headers.indexOfFirst { h -> candidates.any { c -> h == c || h.contains(c) } }

    val idxName = findIdx("name", "fullname", "employeename")
    val idxDesig = findIdx("designation", "title", "position")
    val idxDept = findIdx("department", "dept")
    val idxWa = findIdx("whatsappnumber", "whatsapp", "phone", "mobile")
    val idxUnit = findIdx("unit", "station", "branch", "workshop", "depot")
    val idxDiv = findIdx("division", "region", "zone")
    val idxCode = findIdx("employeecode", "code", "empcode")
    val idxMgr = findIdx("reportingmanager", "manager")
    val idxEmail = findIdx("email", "mail")
    val idxRole = findIdx("role", "tenantrole")

    return table.drop(1).mapNotNull { cols ->
      if (cols.all { it.isBlank() }) return@mapNotNull null
      val rawWa = cols.getOrNull(if (idxWa >= 0) idxWa else 3).orEmpty().trim()
      val normalizedWa = if (rawWa.isBlank()) "" else PhoneFormatUtils.normalizeToE164(rawWa)
      BulkEmployeeImportRow(
        name = cols.getOrNull(if (idxName >= 0) idxName else 0).orEmpty().trim(),
        designation = cols.getOrNull(if (idxDesig >= 0) idxDesig else 1).orEmpty().trim(),
        department = cols.getOrNull(if (idxDept >= 0) idxDept else 2).orEmpty().trim(),
        whatsappNumber = normalizedWa,
        unit = if (idxUnit >= 0) cols.getOrNull(idxUnit).orEmpty().trim() else "",
        division = if (idxDiv >= 0) cols.getOrNull(idxDiv).orEmpty().trim() else "",
        employeeCode = if (idxCode >= 0) cols.getOrNull(idxCode).orEmpty().trim() else "",
        reportingManager = if (idxMgr >= 0) cols.getOrNull(idxMgr).orEmpty().trim() else "",
        email = if (idxEmail >= 0) cols.getOrNull(idxEmail).orEmpty().trim() else "",
        requestedRole = if (idxRole >= 0) cols.getOrNull(idxRole).orEmpty().trim() else "",
      )
    }
  }

  private fun splitCsvLine(line: String): List<String> {
    val out = mutableListOf<String>()
    val cur = StringBuilder()
    var inQuotes = false
    var i = 0
    while (i < line.length) {
      val ch = line[i]
      when {
        ch == '"' -> {
          if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
            cur.append('"')
            i++
          } else {
            inQuotes = !inQuotes
          }
        }
        ch == ',' && !inQuotes -> {
          out += cur.toString().trim()
          cur.setLength(0)
        }
        else -> cur.append(ch)
      }
      i++
    }
    out += cur.toString().trim()
    return out
  }

  private fun parseSharedStringsXml(xmlBytes: ByteArray): List<String> {
    val result = mutableListOf<String>()
    val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
    val parser = factory.newPullParser()
    parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")

    var insideSi = false
    var insideT = false
    val sb = StringBuilder()

    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      when (event) {
        XmlPullParser.START_TAG -> {
          val tag = parser.name?.substringAfter(':') ?: ""
          if (tag == "si") {
            insideSi = true
            sb.setLength(0)
          } else if (tag == "t" && insideSi) {
            insideT = true
          }
        }
        XmlPullParser.TEXT -> {
          if (insideSi && insideT) sb.append(parser.text.orEmpty())
        }
        XmlPullParser.END_TAG -> {
          val tag = parser.name?.substringAfter(':') ?: ""
          if (tag == "t") {
            insideT = false
          } else if (tag == "si") {
            result += sb.toString()
            insideSi = false
          }
        }
      }
      event = parser.next()
    }
    return result
  }

  private fun parseWorksheetXml(
    xmlBytes: ByteArray,
    sharedStrings: List<String>,
  ): List<List<String>> {
    val rows = mutableListOf<List<String>>()
    val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
    val parser = factory.newPullParser()
    parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")

    var currentRow = mutableMapOf<Int, String>()
    var currentColIndex = -1
    var cellType = ""
    var inValueTag = false
    var inInlineText = false
    val textBuf = StringBuilder()

    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      when (event) {
        XmlPullParser.START_TAG -> {
          val tag = parser.name?.substringAfter(':') ?: ""
          when (tag) {
            "row" -> currentRow = mutableMapOf()
            "c" -> {
              val ref = parser.getAttributeValue(null, "r").orEmpty()
              currentColIndex = columnRefToIndex(ref).takeIf { it >= 0 } ?: (currentRow.keys.maxOrNull()?.plus(1) ?: 0)
              cellType = parser.getAttributeValue(null, "t").orEmpty()
              textBuf.setLength(0)
            }
            "v" -> {
              inValueTag = true
              textBuf.setLength(0)
            }
            "t" -> {
              if (cellType == "inlineStr") {
                inInlineText = true
                textBuf.setLength(0)
              }
            }
          }
        }
        XmlPullParser.TEXT -> {
          if (inValueTag || inInlineText) {
            textBuf.append(parser.text.orEmpty())
          }
        }
        XmlPullParser.END_TAG -> {
          val tag = parser.name?.substringAfter(':') ?: ""
          when (tag) {
            "v" -> inValueTag = false
            "t" -> inInlineText = false
            "c" -> {
              val raw = textBuf.toString().trim()
              val resolved = when (cellType) {
                "s" -> raw.toIntOrNull()?.let { idx -> sharedStrings.getOrNull(idx) } ?: ""
                else -> raw
              }
              if (currentColIndex >= 0) currentRow[currentColIndex] = resolved
            }
            "row" -> {
              val maxCol = currentRow.keys.maxOrNull() ?: -1
              if (maxCol >= 0) {
                rows += (0..maxCol).map { idx -> currentRow[idx].orEmpty() }
              }
            }
          }
        }
      }
      event = parser.next()
    }
    return rows
  }

  private fun columnRefToIndex(ref: String): Int {
    val letters = ref.takeWhile { it.isLetter() }.uppercase(Locale.US)
    if (letters.isEmpty()) return -1
    var index = 0
    for (ch in letters) {
      index = index * 26 + (ch - 'A' + 1)
    }
    return index - 1
  }

  private fun indexToColLetters(index: Int): String {
    var n = index
    val sb = StringBuilder()
    while (n >= 0) {
      sb.insert(0, ('A' + (n % 26)))
      n = n / 26 - 1
    }
    return sb.toString()
  }

  private fun csvEscape(raw: String): String {
    val cleaned = raw.replace("\"", "\"\"")
    return if (cleaned.contains(",") || cleaned.contains("\n") || cleaned.contains("\"")) {
      "\"$cleaned\""
    } else {
      cleaned
    }
  }

  private fun xmlEscape(raw: String): String = raw
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")
    .replace("\"", "&quot;")

  private fun writeSimpleXlsx(sheetName: String, rows: List<List<String>>): ByteArray {
    val baos = ByteArrayOutputStream()
    ZipOutputStream(baos).use { zos ->
      fun putEntry(path: String, content: String) {
        zos.putNextEntry(ZipEntry(path))
        zos.write(content.toByteArray(Charsets.UTF_8))
        zos.closeEntry()
      }

      putEntry(
        "[Content_Types].xml",
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-officedocument.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
</Types>""".trimIndent(),
      )

      putEntry(
        "_rels/.rels",
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>""".trimIndent(),
      )

      putEntry(
        "xl/_rels/workbook.xml.rels",
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
</Relationships>""".trimIndent(),
      )

      putEntry(
        "xl/workbook.xml",
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>
    <sheet name="${xmlEscape(sheetName.take(31))}" sheetId="1" r:id="rId1"/>
  </sheets>
</workbook>""".trimIndent(),
      )

      val sheetXml = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
        rows.forEachIndexed { rIdx, cols ->
          val rowNum = rIdx + 1
          append("""<row r="$rowNum">""")
          cols.forEachIndexed { cIdx, value ->
            val ref = "${indexToColLetters(cIdx)}$rowNum"
            append("""<c r="$ref" t="inlineStr"><is><t>${xmlEscape(value)}</t></is></c>""")
          }
          append("""</row>""")
        }
        append("""</sheetData></worksheet>""")
      }
      putEntry("xl/worksheets/sheet1.xml", sheetXml)
    }
    return baos.toByteArray()
  }
}
