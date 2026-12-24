/*
 * Copyright 2026 BarD Software s.r.o., Dmitry Barashev.
 *
 * This file is part of GanttProject, an opensource project management tool.
 *
 * GanttProject is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 * GanttProject is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with GanttProject.  If not, see <http://www.gnu.org/licenses/>.
 */
package biz.ganttproject.impex.csv

import biz.ganttproject.customproperty.CustomColumnsManager
import net.sourceforge.ganttproject.ResourceDefaultColumn
import net.sourceforge.ganttproject.TestSetupHelper
import net.sourceforge.ganttproject.io.CSVOptions
import net.sourceforge.ganttproject.resource.HumanResourceManager
import net.sourceforge.ganttproject.roles.RoleManagerImpl
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigDecimal

class FixedWidthCsvTest {
  @Test fun `fixed width writer pads cells and writes no delimiters`() {
    val out = ByteArrayOutputStream()
    FixedWidthWriterImpl(out).use { writer ->
      writer.print("a")
      writer.print("bb")
      writer.println()
      writer.print("ccc")
      writer.print(null as String?)
      writer.println()
      writer.println()
      writer.print(1)
      writer.print("d")
      writer.println()
    }
    assertEquals("  a bb\nccc   \n\n  1  d\n", out.toString(Charsets.UTF_8))
  }

  @Test fun `fixed width writer writes BOM when asked`() {
    val out = ByteArrayOutputStream()
    FixedWidthWriterImpl(out, addBom = true).use { writer ->
      writer.print("a")
      writer.println()
    }
    assertEquals("\uFEFFa\n", out.toString(Charsets.UTF_8))
  }

  @Test fun `fixed width reader infers width and maps headers`() {
    val taskHeader = listOf(
      TaskRecords.TaskFields.ID, TaskRecords.TaskFields.NAME,
      TaskRecords.TaskFields.BEGIN_DATE, TaskRecords.TaskFields.END_DATE
    ).map { it.toString() }
    val taskRow = listOf("1", "Task one", "01/01/26", "05/01/26")
    val resourceHeader = listOf(ResourceDefaultColumn.ID.toString(), ResourceDefaultColumn.NAME.toString())
    val resourceRow = listOf("7", "Joe")
    val width = (taskHeader + taskRow + resourceHeader + resourceRow).maxOf { it.length }
    // The task section has 4 columns and the resource section has 2, so the greatest
    // common divisor of the line lengths is twice the real column width.
    val content = listOf(taskHeader, taskRow, emptyList(), resourceHeader, resourceRow)
      .joinToString("\n") { row -> row.joinToString("") { it.padStart(width) } } + "\n"
    val knownFields = TaskRecords.TaskFields.values().map { it.toString() }.toSet() +
      ResourceDefaultColumn.values().map { it.toString() }

    val records = FixedWidthReaderImpl(ByteArrayInputStream(content.toByteArray()), null, knownFields)
      .iterator().asSequence().toList()
    assertEquals(taskHeader, records[0].iterator().asSequence().toList())
    assertEquals(taskRow, records[1].iterator().asSequence().toList())
    assertTrue(records[2].isEmpty())
    assertEquals(resourceHeader, records[3].iterator().asSequence().toList())
    assertEquals(resourceRow, records[4].iterator().asSequence().toList())

    val mapped = FixedWidthReaderImpl(ByteArrayInputStream(content.toByteArray()), taskHeader, knownFields)
      .iterator().asSequence().toList()
    assertEquals("Task one", mapped[1][TaskRecords.TaskFields.NAME.toString()])
    assertEquals("1", mapped[1][TaskRecords.TaskFields.ID.toString()])
  }

  @Test fun `export with fixed width option writes no delimiters`() {
    val taskManager = TestSetupHelper.newTaskManagerBuilder().build()
    taskManager.newTaskBuilder().withName("Short").withStartDate(TestSetupHelper.newMonday().time).build()
    taskManager.newTaskBuilder().withName("A much longer task name").withStartDate(TestSetupHelper.newMonday().time).build()
    val options = CSVOptions().also { it.bFixedSize = true }
    val out = ByteArrayOutputStream()
    val export = GanttCSVExport(taskManager, newResourceManager(), RoleManagerImpl(), options)
    export.createWriter(out, SpreadsheetFormat.CSV).use { export.save(it) }

    val text = out.toString(Charsets.UTF_8)
    assertFalse(text.contains(","))
    assertFalse(text.contains("\""))
    val lines = text.trimEnd('\n').split("\n")
    assertEquals(3, lines.size)
    // All cells are padded to the same width, so all lines of the single section are equally long.
    assertEquals(1, lines.map { it.length }.distinct().size)
    // The task rows have one cell per exported column plus the Assignments cell.
    val columnCount = options.taskOptions.size + 1
    assertTrue(lines.all { it.length % columnCount == 0 })
    val width = lines[0].length / columnCount
    assertTrue(width >= "A much longer task name".length)
    assertTrue(lines[2].chunked(width).map { it.trim() }.contains("A much longer task name"))
  }

  @Test fun `export with a delimiter option still uses the delimiter`() {
    val taskManager = TestSetupHelper.newTaskManagerBuilder().build()
    taskManager.newTaskBuilder().withName("Task").withStartDate(TestSetupHelper.newMonday().time).build()
    val options = CSVOptions().also {
      it.bFixedSize = false
      it.sSeparatedChar = ";"
    }
    val out = ByteArrayOutputStream()
    val export = GanttCSVExport(taskManager, newResourceManager(), RoleManagerImpl(), options)
    export.createWriter(out, SpreadsheetFormat.CSV).use { export.save(it) }

    val text = out.toString(Charsets.UTF_8)
    assertTrue(text.contains(";"))
    assertFalse(text.contains(","))
  }

  @Test fun `fixed width export-import round trip`() {
    val roleManager = RoleManagerImpl()
    val resourceManager = HumanResourceManager(roleManager.defaultRole, CustomColumnsManager(), roleManager)
    val taskManager = TestSetupHelper.newTaskManagerBuilder().build()
    taskManager.newTaskBuilder().withName("Task, with comma").withStartDate(TestSetupHelper.newMonday().time).build()
    taskManager.newTaskBuilder().withName("Another task").withStartDate(TestSetupHelper.newTuesday().time).build()
    resourceManager.newResourceBuilder().withName("Joe").withID(1).build()

    val options = CSVOptions().also { it.bFixedSize = true }
    val out = ByteArrayOutputStream()
    val export = GanttCSVExport(taskManager, resourceManager, roleManager, options)
    export.createWriter(out, SpreadsheetFormat.CSV).use { export.save(it) }

    val importedBuilder = TestSetupHelper.newTaskManagerBuilder()
    val importedTaskManager = importedBuilder.build()
    val importedRoleManager = RoleManagerImpl()
    val importedResourceManager = HumanResourceManager(
      importedRoleManager.defaultRole, CustomColumnsManager(), importedRoleManager)
    val opener = GanttCSVOpen({ ByteArrayInputStream(out.toByteArray()) }, SpreadsheetFormat.CSV,
      importedTaskManager, importedResourceManager, importedRoleManager, importedBuilder.timeUnitStack)
    opener.setOptions(options)
    val errors = opener.load()

    assertTrue(errors.isEmpty()) { "Import errors: $errors" }
    assertEquals(listOf("Task, with comma", "Another task"), importedTaskManager.tasks.map { it.name })
    assertEquals(listOf("Joe"), importedResourceManager.resources.map { it.name })
  }

  @Test fun `fixed width cells keep delimiter and quote characters`() {
    val out = ByteArrayOutputStream()
    FixedWidthWriterImpl(out).use { writer ->
      writer.print("Name")
      writer.print("Notes")
      writer.println()
      writer.print("a,b;c\"d")
      writer.print("e\"f,g;h")
      writer.println()
    }
    val text = out.toString(Charsets.UTF_8)
    // The values are written verbatim, without quoting or escaping.
    assertTrue(text.contains("a,b;c\"d"))
    assertTrue(text.contains("e\"f,g;h"))
    val lines = text.trimEnd('\n').split("\n")
    val width = lines[0].length / 2
    assertEquals(listOf("Name", "Notes"), lines[0].chunked(width).map { it.trim() })
    assertEquals(listOf("a,b;c\"d", "e\"f,g;h"), lines[1].chunked(width).map { it.trim() })
  }

  @Test fun `fixed width columns are counted in characters, not bytes`() {
    val out = ByteArrayOutputStream()
    FixedWidthWriterImpl(out).use { writer ->
      writer.print("ID")
      writer.print("Name")
      writer.println()
      writer.print(1)
      writer.print("Задача")
      writer.println()
    }
    val lines = out.toString(Charsets.UTF_8).trimEnd('\n').split("\n")
    assertEquals(lines[0].length, lines[1].length)
    val width = lines[0].length / 2
    assertEquals("Задача", lines[1].chunked(width)[1].trim())
  }

  @Test fun `fixed width writer flushes an unfinished row on close`() {
    val out = ByteArrayOutputStream()
    FixedWidthWriterImpl(out).use { writer ->
      writer.print("x")
      writer.print("yy")
    }
    assertEquals(" xyy\n", out.toString(Charsets.UTF_8))
  }

  @Test fun `fixed width reader handles empty input`() {
    val records = FixedWidthReaderImpl(ByteArrayInputStream(ByteArray(0)), null, emptySet())
      .iterator().asSequence().toList()
    assertTrue(records.isEmpty())
  }

  @Test fun `fixed width reader strips BOM`() {
    val header = listOf(TaskRecords.TaskFields.ID.toString(), TaskRecords.TaskFields.NAME.toString())
    val content = "\uFEFF" + fixedWidthContent(listOf(header, listOf("1", "Task")))
    val records = FixedWidthReaderImpl(ByteArrayInputStream(content.toByteArray()), header, header.toSet())
      .iterator().asSequence().toList()
    assertEquals(header, records[0].iterator().asSequence().toList())
    assertEquals("Task", records[1][TaskRecords.TaskFields.NAME.toString()])
  }

  @Test fun `fixed width reader tolerates rows with missing trailing cells`() {
    val header = listOf(TaskRecords.TaskFields.ID.toString(), TaskRecords.TaskFields.NAME.toString())
    val content = fixedWidthContent(listOf(header, listOf("1")))
    val records = FixedWidthReaderImpl(ByteArrayInputStream(content.toByteArray()), header, header.toSet())
      .iterator().asSequence().toList()
    assertEquals("1", records[1][TaskRecords.TaskFields.ID.toString()])
    assertNull(records[1][TaskRecords.TaskFields.NAME.toString()])
    assertFalse(records[1].isSet(TaskRecords.TaskFields.NAME.toString()))
  }

  @Test fun `fixed width reader falls back to gcd when no headers are known`() {
    // The sections have 2 and 3 columns, so the gcd of the line lengths is the real width.
    val rows = listOf(listOf("Foo", "Bar"), listOf("1", "2"), listOf("A", "B", "C"))
    val content = fixedWidthContent(rows)
    val records = FixedWidthReaderImpl(ByteArrayInputStream(content.toByteArray()), null, emptySet())
      .iterator().asSequence().toList()
    assertEquals(listOf("Foo", "Bar"), records[0].iterator().asSequence().toList())
    assertEquals(listOf("1", "2"), records[1].iterator().asSequence().toList())
    assertEquals(listOf("A", "B", "C"), records[2].iterator().asSequence().toList())
  }

  @Test fun `fixed width record provides typed values and header mapping`() {
    val record = FixedWidthRecordImpl(
      listOf("1", "Task", "3.5", "true", ""),
      mapOf("ID" to 0, "Name" to 1, "Rate" to 2, "Done" to 3, "Notes" to 4)
    )
    assertEquals("Task", record["Name"])
    assertEquals("Task", record[1])
    assertEquals(1, record.getInt("ID"))
    assertEquals(3.5, record.getDouble("Rate"))
    assertEquals(BigDecimal("3.5"), record.getBigDecimal("Rate"))
    assertEquals(true, record.getBoolean("Done"))
    assertNull(record["Missing"])
    assertNull(record[5])
    assertFalse(record.isMapped("Missing"))
    assertTrue(record.isSet("Name"))
    assertFalse(record.isSet("Missing"))
    assertFalse(record.isEmpty())
    assertTrue(FixedWidthRecordImpl(listOf("", "  "), emptyMap()).isEmpty())
  }

  private fun fixedWidthContent(rows: List<List<String>>): String {
    val width = rows.flatten().maxOfOrNull { it.length } ?: 0
    return rows.joinToString("\n") { row -> row.joinToString("") { it.padStart(width) } } + "\n"
  }

  private fun newResourceManager(): HumanResourceManager {
    val roleManager = RoleManagerImpl()
    return HumanResourceManager(roleManager.defaultRole, CustomColumnsManager(), roleManager)
  }
}
