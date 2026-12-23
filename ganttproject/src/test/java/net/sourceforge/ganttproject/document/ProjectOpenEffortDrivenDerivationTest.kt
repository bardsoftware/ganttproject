/*
Copyright 2026 BarD Software s.r.o., GanttProject Team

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
package net.sourceforge.ganttproject.document

import biz.ganttproject.core.option.DefaultStringOption
import biz.ganttproject.core.option.GPOptionGroup
import biz.ganttproject.core.table.ColumnList
import biz.ganttproject.lib.fx.TreeCollapseView
import biz.ganttproject.core.time.CalendarFactory
import biz.ganttproject.core.time.CalendarFactory.LocaleApi
import biz.ganttproject.core.time.CalendarFactory.setLocaleApi
import biz.ganttproject.core.time.impl.GPTimeUnitStack
import net.sourceforge.ganttproject.GanttProjectImpl
import net.sourceforge.ganttproject.PrjInfos
import net.sourceforge.ganttproject.chart.GanttChart
import net.sourceforge.ganttproject.gui.ProjectOpenStrategy
import net.sourceforge.ganttproject.gui.UIFacade
import net.sourceforge.ganttproject.gui.view.ViewProvider
import net.sourceforge.ganttproject.gui.zoom.ZoomManager
import net.sourceforge.ganttproject.io.GanttXMLOpen
import net.sourceforge.ganttproject.io.GanttXMLSaver
import net.sourceforge.ganttproject.parser.ParserFactory
import net.sourceforge.ganttproject.ProjectOpenStateMachine
import org.easymock.EasyMock.createNiceMock
import org.easymock.EasyMock.expect
import org.easymock.EasyMock.replay
import net.sourceforge.ganttproject.task.Task
import net.sourceforge.ganttproject.task.TaskView
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.text.DateFormat
import java.util.Locale
import kotlin.math.roundToLong
import kotlinx.coroutines.GlobalScope

/**
 * Where the durations of effort driven tasks are derived when a project comes in.
 *
 * Until now the derivation sat at the end of [ProxyDocument.read], so it ran for every read of a
 * document, including the reads into a buffer project which never become the open project. It now
 * sits where the project is opened, [ProjectOpenStrategy.openFileAsIs], and where the project is
 * restored, [net.sourceforge.ganttproject.restoreProject]. These tests separate the three paths:
 * a bare read leaves the stored duration alone, an open derives it, a restore derives it.
 */
class ProjectOpenEffortDrivenDerivationTest {
  private lateinit var project: ReadingProject

  /**
   * A project whose [open] does what the application's `GanttProject.open` does, minus the interface:
   * read the document, then tell the listeners that the project is open. [GanttProjectImpl] itself has
   * an empty `open` -- the real one sits in the frame class, which needs a JavaFX stage -- so a test of
   * the opening path has to supply this much. The single line which matters for this test is the read;
   * what the strategy does with the project afterwards is what is measured.
   */
  private class ReadingProject : GanttProjectImpl() {
    // GanttProjectImpl answers both of these with TODO(); the frame class carries the real ones. A restore
    // reads the current document to put it back afterwards, so a test of that path has to supply one.
    private var myDocument: Document? = null
    override var document: Document
      get() = myDocument ?: error("No document has been opened yet")
      set(value) {
        myDocument = value
      }

    override fun open(document: Document) {
      document.read()
      myDocument = document
      fireProjectOpened()
    }
  }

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
    project = ReadingProject()
  }

  // Read in days and not through length, which cuts a fractional duration down to int.
  private fun Task.days(): Long = duration.getLength(GPTimeUnitStack.DAY).roundToLong()

  @Test
  fun `a plain read of a document leaves the stored duration of an effort driven task alone`() {
    // 5 days of effort at a load of 100% are 5 days, the file says 1. Nothing derives it here: reading
    // a document is what a buffer project does, and the derivation belongs to opening a project.
    read(projectXml(effortDriven = true))
    assertEquals(1, project.taskManager.getTask(1).days(), "a read is not an open")
  }

  @Test
  fun `opening a project derives the duration of an effort driven task`() {
    open(projectXml(effortDriven = true))
    assertEquals(5, project.taskManager.getTask(1).days(), "opening a project has to derive")
  }

  @Test
  fun `opening a project keeps the stored duration of a task without the flag`() {
    open(projectXml(effortDriven = false))
    assertEquals(1, project.taskManager.getTask(1).days(), "without the flag nothing is derived")
  }

  @Test
  fun `restoring a project, as undo does, derives the duration of an effort driven task`() {
    // Undo does not go through openFileAsIs: UndoManagerImpl restores the document GanttProjectImpl.restore()
    // saved before the change. Since a read no longer derives, that path needs its own derivation.
    project.restore(restoredDocument(projectXml(effortDriven = true)))
    assertEquals(5, project.taskManager.getTask(1).days(), "a restore has to derive")
  }

  @Test
  fun `restoring a project keeps the stored duration of a task without the flag`() {
    project.restore(restoredDocument(projectXml(effortDriven = false)))
    assertEquals(1, project.taskManager.getTask(1).days(), "without the flag nothing is derived")
  }

  /**
   * The document a restore puts back, and the one the project carries while it does so: a project which is
   * restored has a document already, and restoreProject reads it to restore it afterwards. It is a
   * [ProxyDocument], because that is what the project's document is in the application -- a bare
   * [FileDocument] has no `read()` of its own.
   */
  private fun restoredDocument(xml: String): Document {
    val document = proxyDocument(xml, uiFacade())
    project.document = document
    return document
  }

  private fun projectXml(effortDriven: Boolean) = """
    <project name="p">
      <tasks>
        <task id="1" uid="u1" name="T" start="2026-11-09" duration="1" effort="5" effort-driven="$effortDriven"/>
      </tasks>
      <resources>
        <resource id="0" name="R" function="Default:0" contacts="" phone=""/>
      </resources>
      <allocations>
        <allocation task-id="1" resource-id="0" function="Default:0" responsible="true" load="100.0"/>
      </allocations>
    </project>""".trimIndent()

  /** A real document, because restore() reads it twice: once for the restore, once for its own copy. */
  private fun fileDocument(xml: String): Document {
    val file = java.io.File.createTempFile("effort-driven-restore", ".gan")
    file.deleteOnExit()
    file.writeText(xml)
    return FileDocument(file)
  }

  /** Opens a project the way the application does, through [ProjectOpenStrategy.openFileAsIs]. */
  private fun open(xml: String) {
    val facade = uiFacade()
    val strategy = ProjectOpenStrategy(
      project = project,
      uiFacade = facade,
      signin = {},
      stateMachine = ProjectOpenStateMachine(project, GlobalScope)
    )
    strategy.use { it.openFileAsIs(proxyDocument(xml, facade)) }
  }

  private fun read(xml: String) {
    proxyDocument(xml, uiFacade()).read()
  }

  private fun proxyDocument(xml: String, facade: UIFacade): ProxyDocument {
    val parserFactory = object : ParserFactory {
      override fun newParser() = GanttXMLOpen(PrjInfos(), project.taskManager, facade)
      override fun newSaver() = GanttXMLSaver(project)
    }
    val physical = createNiceMock<Document>(Document::class.java)
    expect(physical.inputStream).andStubAnswer { ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)) }
    replay(physical)
    return ProxyDocument(null, physical, project, facade, emptyColumns(), emptyColumns(), parserFactory)
  }

  private fun uiFacade(): UIFacade {
    val zoomState = createNiceMock<ZoomManager.ZoomState>(ZoomManager.ZoomState::class.java)
    expect(zoomState.persistentName).andStubReturn("default:8")
    val zoomManager = createNiceMock<ZoomManager>(ZoomManager::class.java)
    expect(zoomManager.zoomState).andStubReturn(zoomState)
    val ganttChart = createNiceMock<GanttChart>(GanttChart::class.java)
    expect(ganttChart.taskLabelOptions).andStubReturn(
      GPOptionGroup(
        "taskLabels",
        DefaultStringOption("taskLabelUp", "name"),
        DefaultStringOption("taskLabelDown", "duration")
      )
    )
    val provider = createNiceMock<ViewProvider>(ViewProvider::class.java)
    expect(provider.options).andStubReturn(listOf(DefaultStringOption("divider", "0.5")))
    val facade = createNiceMock<UIFacade>(UIFacade::class.java)
    expect(facade.zoomManager).andStubReturn(zoomManager)
    expect(facade.ganttChart).andStubReturn(ganttChart)
    expect(facade.currentTaskView).andStubReturn(TaskView())
    expect(facade.ganttViewProvider).andStubReturn(provider)
    @Suppress("UNCHECKED_CAST")
    val collapse = createNiceMock<TreeCollapseView<*>>(TreeCollapseView::class.java) as TreeCollapseView<Task>
    expect(facade.taskCollapseView).andStubReturn(collapse)
    replay(zoomState, zoomManager, ganttChart, provider, collapse, facade)
    return facade
  }

  private fun emptyColumns(): ColumnList {
    val columns = createNiceMock<ColumnList>(ColumnList::class.java)
    expect(columns.exportData()).andStubReturn(emptyList())
    replay(columns)
    return columns
  }
}
