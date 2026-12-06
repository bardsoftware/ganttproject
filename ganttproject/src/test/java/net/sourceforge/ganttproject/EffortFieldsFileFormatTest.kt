/*
Copyright 2026 BarD Software s.r.o.

This file is part of GanttProject, an opensource project management tool.

GanttProject is free software: you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation, either version 3 of the License, or
(at your option) any later version.

GanttProject is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU General Public License for more details.

You should have received a copy of the GNU General Public License
along with GanttProject.  If not, see <http://www.gnu.org/licenses/>.
*/
package net.sourceforge.ganttproject

import net.sourceforge.ganttproject.task.createEffort
import net.sourceforge.ganttproject.task.toDays
import biz.ganttproject.core.io.XmlProjectImporter
import biz.ganttproject.core.io.parseXmlProject
import biz.ganttproject.core.time.CalendarFactory
import biz.ganttproject.core.time.CalendarFactory.LocaleApi
import biz.ganttproject.core.time.CalendarFactory.setLocaleApi
import biz.ganttproject.lib.fx.SimpleTreeCollapseView
import net.sourceforge.ganttproject.document.Document
import net.sourceforge.ganttproject.document.FileDocument
import net.sourceforge.ganttproject.io.GanttXMLSaver
import net.sourceforge.ganttproject.parser.ResourceLoader
import net.sourceforge.ganttproject.parser.TaskTagHandler
import net.sourceforge.ganttproject.task.TaskManagerImpl
import net.sourceforge.ganttproject.undo.UndoableEditImpl
import net.sourceforge.ganttproject.undo.UndoableEditTxn
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigDecimal
import java.text.DateFormat
import java.util.Locale

class EffortFieldsFileFormatTest {
  @BeforeEach
  fun setUp() {
    object : CalendarFactory() {
      init {
        setLocaleApi(object : LocaleApi {
          override fun getLocale(): Locale = Locale.US
          override fun getShortDateFormat(): DateFormat = DateFormat.getDateInstance(DateFormat.SHORT, Locale.US)
        })
      }
    }
  }

  private fun projectXml(taskAttrs: String = "") = """
    <project name="p">
      <tasks>
        <task id="1" uid="u1" name="T" start="2026-11-09" duration="1" $taskAttrs/>
      </tasks>
      <resources>
        <resource id="0" name="R" function="Default:0" contacts="" phone=""/>
      </resources>
    </project>
  """.trimIndent()

  private fun save(project: IGanttProject): String {
    val out = ByteArrayOutputStream()
    GanttXMLSaver(project).save(out)
    return out.toString(Charsets.UTF_8)
  }

  /**
   * An autosave document like the one the undo manager writes before and after each edit. Reading it
   * replaces the tasks and resources of the project with the saved ones, using the same loaders
   * as ProxyDocument does when undo restores a project.
   */
  private fun autosaveDocument(project: IGanttProject): Document {
    val file = File.createTempFile("effort-undo", ".gan").also { it.deleteOnExit() }
    return object : Document by FileDocument(file) {
      override fun write() {
        file.writeText(save(project))
      }

      override fun read() {
        val xmlProject = parseXmlProject(file.readText())
        (project.taskManager as TaskManagerImpl).projectListener.projectClosed()
        project.humanResourceManager.clear()
        ResourceLoader(project.humanResourceManager, project.roleManager, project.resourceCustomPropertyManager)
          .loadResources(xmlProject)
        TaskTagHandler(project.taskManager, SimpleTreeCollapseView()).process(xmlProject)
      }
    }
  }

  private val noTxn = object : UndoableEditTxn {
    override fun start(displayName: String) {}
    override fun commit() {}
    override fun rollback(ex: Throwable) {}
    override fun undo() {}
    override fun redo() {}
  }

  @Test
  fun `effort and effort-driven flag survive a save and load`() {
    val loaded = XmlProjectImporter().import(projectXml("""effort="3" effort-driven="true""""))
    val saved = save(loaded)

    val reloaded = XmlProjectImporter().import(saved)
    val task = reloaded.taskManager.getTask(1)
    assertEquals(BigDecimal("3"), task.effort?.toDays(), "effort has to be read back from the saved file:\n$saved")
    assertTrue(task.isEffortDriven, "effort-driven flag has to be read back from the saved file:\n$saved")
  }

  @Test
  fun `effort of whole days is saved and loaded unchanged`() {
    val saved = save(XmlProjectImporter().import(projectXml("""effort="2"""")))
    assertTrue(saved.contains(""" effort="2""""), "effort has to be written as a number of days:\n$saved")

    val task = XmlProjectImporter().import(saved).taskManager.getTask(1)
    assertEquals(BigDecimal("2"), task.effort?.toDays(), "effort has to be read back from the saved file:\n$saved")
  }

  @Test
  fun `a fractional effort in the file is rounded to whole days`() {
    val saved = save(XmlProjectImporter().import(projectXml("""effort="1.5"""")))
    assertTrue(saved.contains(""" effort="2""""), "1.5 days have to be rounded up to 2:\n$saved")

    val task = XmlProjectImporter().import(saved).taskManager.getTask(1)
    assertEquals(BigDecimal("2"), task.effort?.toDays(), "effort has to be read back from the saved file:\n$saved")

    val roundedUp = XmlProjectImporter().import(projectXml("""effort="2.25"""")).taskManager.getTask(1)
    assertEquals(BigDecimal("3"), roundedUp.effort?.toDays(), "2.25 days have to be rounded up to 3")
  }

  /**
   * Loads the tasks of the given document with TaskLoader, the way an opened project file or a restored
   * autosave is read, rather than with XmlProjectImporter.
   */
  private fun loadWithTaskLoader(xml: String): IGanttProject {
    val project = XmlProjectImporter().import(projectXml())
    (project.taskManager as TaskManagerImpl).projectListener.projectClosed()
    TaskTagHandler(project.taskManager, SimpleTreeCollapseView()).process(parseXmlProject(xml))
    return project
  }

  @Test
  fun `a negative effort in the file is ignored`() {
    listOf("-1", "-0.4").forEach { value ->
      val imported = XmlProjectImporter().import(projectXml("""effort="$value"""")).taskManager.getTask(1)
      assertNull(imported.effort, "XmlProjectImporter has to ignore effort=\"$value\"")

      val loaded = loadWithTaskLoader(projectXml("""effort="$value"""")).taskManager.getTask(1)
      assertNull(loaded.effort, "TaskLoader has to ignore effort=\"$value\"")
    }
  }

  @Test
  fun `a zero effort in the file is loaded as zero`() {
    val imported = XmlProjectImporter().import(projectXml("""effort="0"""")).taskManager.getTask(1)
    assertEquals(BigDecimal("0"), imported.effort?.toDays(), "XmlProjectImporter has to keep effort=\"0\"")

    val loaded = loadWithTaskLoader(projectXml("""effort="0"""")).taskManager.getTask(1)
    assertEquals(BigDecimal("0"), loaded.effort?.toDays(), "TaskLoader has to keep effort=\"0\"")
  }

  @Test
  fun `undo of an edit brings the previous effort and flag back`() {
    val project = XmlProjectImporter().import(projectXml("""effort="3" effort-driven="true""""))
    val edit = UndoableEditImpl(UndoableEditImpl.Args(
      displayName = "Edit effort",
      newAutosave = { autosaveDocument(project) },
      restore = { it.read() },
      txn = noTxn
    )) {
      project.taskManager.getTask(1).createMutator().also {
        it.setEffort(createEffort(BigDecimal("2")))
        it.setEffortDriven(false)
        it.commit()
      }
    }
    assertEquals(BigDecimal("2"), project.taskManager.getTask(1).effort?.toDays())

    edit.undo()
    val restored = project.taskManager.getTask(1)
    assertEquals(BigDecimal("3"), restored.effort?.toDays())
    assertTrue(restored.isEffortDriven)

    edit.redo()
    val redone = project.taskManager.getTask(1)
    assertEquals(BigDecimal("2"), redone.effort?.toDays())
    assertFalse(redone.isEffortDriven)
  }

  @Test
  fun `a file without the effort attributes loads with empty values`() {
    val project = XmlProjectImporter().import(projectXml())
    val task = project.taskManager.getTask(1)
    assertNull(task.effort)
    assertFalse(task.isEffortDriven)
  }

  @Test
  fun `attributes are not written when the values are not set`() {
    val saved = save(XmlProjectImporter().import(projectXml()))
    assertFalse(saved.contains("effort="), "no effort was set, the document was:\n$saved")
    assertFalse(saved.contains("effort-driven"), "the flag was not set, the document was:\n$saved")
  }
}
