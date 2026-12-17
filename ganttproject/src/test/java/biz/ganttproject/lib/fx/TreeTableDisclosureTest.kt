/*
Copyright 2026 BarD Software s.r.o

This file is part of GanttProject, an open-source project management tool.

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
package biz.ganttproject.lib.fx

import biz.ganttproject.app.MenuBuilder
import biz.ganttproject.core.table.BaseTreeTableComponent
import biz.ganttproject.core.table.BuiltinColumn
import biz.ganttproject.core.table.ColumnList
import biz.ganttproject.core.table.SelectionKeeper
import biz.ganttproject.core.table.TableModel
import biz.ganttproject.customproperty.CustomColumnsManager
import biz.ganttproject.customproperty.CustomPropertyClass
import biz.ganttproject.customproperty.CustomPropertyDefinition
import biz.ganttproject.customproperty.CustomPropertyHolder
import javafx.event.Event
import javafx.geometry.Point2D
import javafx.scene.Node
import javafx.scene.Parent
import javafx.scene.Scene
import javafx.scene.control.TreeItem
import javafx.scene.control.TreeTableColumn
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.input.PickResult
import javafx.scene.layout.StackPane
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.javafx.JavaFx
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import net.sourceforge.ganttproject.GPLogger
import net.sourceforge.ganttproject.IGanttProject
import net.sourceforge.ganttproject.ProjectOpenActivityFactory
import net.sourceforge.ganttproject.undo.GPUndoManager
import org.easymock.EasyMock
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Regression test for issue #2917: clicking the expand chevron of a task row did not expand
 * the task when the first column of the task table was not the Name column.
 *
 * When TreeTableView.treeColumn is not set, JavaFX paints the chevron in the first visible
 * column and expects clicks on it to be handled by the cells of that column. Cells of
 * non-editable columns (such as ID) are disabled, and disabled nodes are skipped by mouse
 * picking, so the click fell through to the row, which only expands on double-click.
 *
 * The fix makes BaseTreeTableComponent.setColumns mark the Name column as the tree column,
 * so the chevron is painted in it and stays clickable regardless of the column order.
 */
class TreeTableDisclosureTest {
  private fun onFx(body: () -> Unit) = runBlocking {
    withTimeout(15_000) {
      withContext(Dispatchers.JavaFx) { body() }
    }
  }

  private class TestBuiltinColumn(
    override val stub: ColumnList.Column,
    private val editable: Boolean
  ) : BuiltinColumn {
    override val valueClass: Class<*> = String::class.java
    override val columnClass = CustomPropertyClass.TEXT
    override fun getName(): String = stub.name ?: stub.id
    override val isIconified = false
    override fun <NodeType> isEditable(node: NodeType): Boolean = editable
  }

  /**
   * Minimal tree table component which only exercises the column installation code.
   */
  private class TestComponent(
    treeTable: GPTreeTableView<String>,
    builtinColumns: BuiltinColumns
  ) : BaseTreeTableComponent<String, BuiltinColumn>(
    treeTable,
    EasyMock.niceMock(IGanttProject::class.java),
    EasyMock.niceMock(GPUndoManager::class.java),
    CustomColumnsManager(),
    builtinColumns,
    ProjectOpenActivityFactory
  ) {
    override fun isTreeColumn(column: BuiltinColumn): Boolean = column.stub.id == "name"
    override fun getCustomValues(node: String): CustomPropertyHolder = CustomPropertyHolder.EMPTY
    override fun loadDefaultColumns() {}
    override fun sync(keepFocus: Boolean) {}
    override fun onProperties() {}
    override fun contextMenuActions(builder: MenuBuilder) {}
    override val tableModel = object : TableModel<String, BuiltinColumn> {
      override fun getValueAt(t: String, defaultColumn: BuiltinColumn): Any? = null
      override fun getValue(t: String, customProperty: CustomPropertyDefinition): Any? = null
      override fun setValue(value: Any?, node: String, property: BuiltinColumn) {}
      override fun setValue(value: Any, node: String, column: CustomPropertyDefinition) {}
    }
    override val selectionKeeper = SelectionKeeper(
      treeTable = treeTable, node2treeItem = { null }, logger = GPLogger.create("TreeTableDisclosureTest")
    )

    fun installColumns(columns: List<TreeTableColumn<String, out Any>>) = setColumns(columns)
  }

  /**
   * @param columnOrder ids of the columns, in the order they are installed: "name", "id" and "begin" are
   *   builtin columns ("id" is not editable), "custom" is a column which is not builtin.
   * @param hidden ids of the columns which are installed hidden.
   */
  private class Fixture(private val columnOrder: List<String>, hidden: Set<String> = emptySet()) {
    val rootItem = TreeItem("root")
    val taskItem = TreeItem("task_0")
    val table: GPTreeTableView<String>
    val scene: Scene
    val columnsById: Map<String, TreeTableColumn<String, out Any>>
    private val component: TestComponent

    init {
      taskItem.children.add(TreeItem("child"))
      taskItem.isExpanded = false
      rootItem.children.add(taskItem)
      rootItem.isExpanded = true

      table = GPTreeTableView(rootItem)
      table.isShowRoot = false

      val nameStub = ColumnList.ColumnStub("name", "Name", true, 1, 187)
      val idStub = ColumnList.ColumnStub("id", "ID", true, 0, 20)
      val beginStub = ColumnList.ColumnStub("begin", "Begin", true, 2, 80)
      val customStub = ColumnList.ColumnStub("custom", "Custom", true, 3, 80)
      val nameBuiltin = TestBuiltinColumn(nameStub, editable = true)
      val idBuiltin = TestBuiltinColumn(idStub, editable = false)
      val beginBuiltin = TestBuiltinColumn(beginStub, editable = true)

      columnsById = mapOf(
        "name" to createTextColumn<String>("Name", { it }, { _, _ -> }).also {
          it.prefWidth = 187.0
          it.userData = nameStub
        },
        "id" to createIntegerColumn<String>("ID", { 1 }, { _, _ -> }).also {
          it.prefWidth = 20.0
          it.isEditable = false
          it.userData = idStub
        },
        "begin" to createTextColumn<String>("Begin", { it }, { _, _ -> }).also {
          it.prefWidth = 80.0
          it.userData = beginStub
        },
        "custom" to createTextColumn<String>("Custom", { it }, { _, _ -> }).also {
          it.prefWidth = 80.0
          it.userData = customStub
        }
      )
      component = TestComponent(table, BuiltinColumns(
        isZeroWidth = { false },
        allColumns = { listOf(nameBuiltin, idBuiltin, beginBuiltin) }
      ))
      val columns = reinstall(hidden)

      table.prefWidth = columns.filter { it.isVisible }.sumOf { it.prefWidth }
      table.prefHeight = 200.0
      val root = StackPane(table)
      scene = Scene(root, 400.0, 250.0)
      root.resize(400.0, 250.0)
      root.applyCss()
      root.layout()
      root.applyCss()
      root.layout()
    }

    /**
     * Installs the columns again, in the same order, with the given columns hidden.
     */
    fun reinstall(hidden: Set<String>): List<TreeTableColumn<String, out Any>> =
      columnOrder.map { id ->
        columnsById.getValue(id).also { it.isVisible = id !in hidden }
      }.also { component.installColumns(it) }

    /**
     * Emulates a primary mouse click at the center of the row's chevron. The click target is
     * chosen the same way JavaFX picks it: the topmost node containing the point, skipping
     * invisible, disabled and mouse-transparent nodes (see javafx.scene.Node.pickNode).
     */
    fun clickChevron() {
      val disclosure = table.lookupAll(".tree-disclosure-node").firstOrNull { it.isVisible }
      checkNotNull(disclosure) { "no visible disclosure node found" }
      val center = disclosure.localToScene(disclosure.boundsInLocal.let {
        Point2D(it.minX + it.width / 2, it.minY + it.height / 2)
      })
      val target = pick(scene.root, center)
      checkNotNull(target) { "no pickable node at the chevron position" }
      // Like Scene.MouseHandler, we pass scene coordinates and a pick result: the MouseEvent
      // constructor and the per-node copies made while the event bubbles recompute the local
      // coordinates from the pick result.
      val pickResult = PickResult(target, center.x, center.y)
      val pressed = MouseEvent(
        MouseEvent.MOUSE_PRESSED, center.x, center.y, center.x, center.y,
        MouseButton.PRIMARY, 1, false, false, false, false,
        true, false, false, false, false, false, false, false, pickResult
      )
      val released = MouseEvent(
        MouseEvent.MOUSE_RELEASED, center.x, center.y, center.x, center.y,
        MouseButton.PRIMARY, 1, false, false, false, false,
        false, false, false, false, false, false, false, false, pickResult
      )
      Event.fireEvent(target, pressed)
      Event.fireEvent(target, released)
    }

    private fun pick(node: Node, scenePoint: Point2D): Node? {
      if (!node.isVisible || node.isDisable || node.isMouseTransparent) {
        return null
      }
      val local = node.sceneToLocal(scenePoint)
      if (!node.contains(local)) {
        return null
      }
      if (node is Parent) {
        for (child in node.childrenUnmodifiable.reversed()) {
          val picked = pick(child, scenePoint)
          if (picked != null) {
            return picked
          }
        }
      }
      return node
    }
  }

  /**
   * @param expectedTreeColumn id of the expected tree column, or null if no tree column is expected.
   * @param clickChevron whether to check that clicking the chevron expands the task.
   */
  private fun runScenario(
    columnOrder: List<String>, hidden: Set<String> = emptySet(), expectedTreeColumn: String?,
    clickChevron: Boolean = true
  ) {
    lateinit var fixture: Fixture
    onFx { fixture = Fixture(columnOrder, hidden) }
    onFx {
      assertEquals(expectedTreeColumn?.let { fixture.columnsById.getValue(it) }, fixture.table.treeColumn,
        "unexpected tree column for columns=$columnOrder hidden=$hidden")
    }
    if (!clickChevron) {
      return
    }
    onFx { fixture.clickChevron() }
    onFx {
      assertTrue(fixture.taskItem.isExpanded, "task should be expanded after clicking the chevron")
    }
  }

  @Test
  fun `chevron expands task when Name is the first column`() {
    runScenario(listOf("name", "id"), expectedTreeColumn = "name")
  }

  @Test
  fun `chevron expands task when a non-editable column is first`() {
    runScenario(listOf("id", "name"), expectedTreeColumn = "name")
  }

  @Test
  fun `first visible builtin column becomes the tree column when Name is hidden`() {
    runScenario(listOf("custom", "begin", "id", "name"), hidden = setOf("name"), expectedTreeColumn = "begin")
  }

  @Test
  fun `non-editable builtin columns are skipped when Name is hidden`() {
    runScenario(listOf("id", "name", "begin"), hidden = setOf("name"), expectedTreeColumn = "begin")
  }

  @Test
  fun `no tree column when no editable builtin column is visible`() {
    // With no tree column, JavaFX puts the chevron in the first visible column. Here it is the
    // non-editable ID column, whose cells are disabled, so the chevron is not clicked.
    runScenario(listOf("id", "name", "begin"), hidden = setOf("name", "begin"),
      expectedTreeColumn = null, clickChevron = false)
  }

  @Test
  fun `tree column is reset when Name and other editable builtins get hidden`() {
    lateinit var fixture: Fixture
    onFx { fixture = Fixture(listOf("id", "name", "begin")) }
    onFx { assertEquals(fixture.columnsById.getValue("name"), fixture.table.treeColumn) }
    onFx { fixture.reinstall(hidden = setOf("name", "begin")) }
    onFx { assertNull(fixture.table.treeColumn, "the hidden Name column must not stay the tree column") }
  }
}
