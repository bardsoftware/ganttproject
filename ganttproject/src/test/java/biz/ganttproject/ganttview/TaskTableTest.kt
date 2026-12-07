/*
Copyright 2025 Dmitry Barashev, BarD Software s.r.o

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
package biz.ganttproject.ganttview

import biz.ganttproject.core.model.task.TaskDefaultColumn
import biz.ganttproject.customproperty.CustomColumnsManager
import javafx.scene.control.TreeItem
import net.sourceforge.ganttproject.TestSetupHelper
import net.sourceforge.ganttproject.resource.HumanResourceManager
import net.sourceforge.ganttproject.roles.RoleManagerImpl
import net.sourceforge.ganttproject.task.Task
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertNotNull

class TaskTableTest {
  @Test
  fun `empty task table sync`() {
    val taskModel = TestSetupHelper.newTaskManagerBuilder().build()
    val task2treeItem = mutableMapOf<Task, TreeItem<Task>>()
    val filter: TaskFilterFxn = {_, _ -> false }
    val rootItem = TreeItem(taskModel.rootTask)

    val sync = SyncAlgorithm(taskModel.taskHierarchy, task2treeItem, rootItem, filter, {}, taskModel.taskCount)
    sync.sync()
    assertEquals(1, task2treeItem.size)
    assertEquals(taskModel.rootTask, task2treeItem.keys.first())
    assertEquals(0, sync.filteredCount)
  }

  @Test
  fun `add first task sync`() {
    val taskModel = TestSetupHelper.newTaskManagerBuilder().build()
    val task2treeItem = mutableMapOf<Task, TreeItem<Task>>()
    val filter: TaskFilterFxn = {_, _ -> true }
    val rootItem = TreeItem(taskModel.rootTask)

    task2treeItem.clear()
    taskModel.newTaskBuilder().withName("Task0").withParent(taskModel.rootTask).build()

    val sync = SyncAlgorithm(taskModel.taskHierarchy, task2treeItem, rootItem, filter, {}, taskModel.taskCount)
    sync.sync()
    assertEquals(2, task2treeItem.size)
    assertEquals(0, sync.filteredCount)
  }

  @Test
  fun `indent task sync`() {
    val taskModel = TestSetupHelper.newTaskManagerBuilder().build()
    val task2treeItem = mutableMapOf<Task, TreeItem<Task>>()
    val filter: TaskFilterFxn = {_, _ -> true }
    val rootItem = TreeItem(taskModel.rootTask)
    val task0 = taskModel.newTaskBuilder().withName("Task0").withParent(taskModel.rootTask).build()
    val task1 = taskModel.newTaskBuilder().withName("Task1").withParent(taskModel.rootTask).build()

    val sync = SyncAlgorithm(taskModel.taskHierarchy, task2treeItem, rootItem, filter, {}, taskModel.taskCount)
    sync.sync()

    task1.move(task0)
    sync.sync()
    assertEquals(3, task2treeItem.size)
    assertEquals(task2treeItem[task0]!!, task2treeItem[task1]!!.parent)
    assertEquals(1, rootItem.children.size)
    assertEquals(0, sync.filteredCount)
  }

  @Test
  fun `filtered task sync`() {
    val taskModel = TestSetupHelper.newTaskManagerBuilder().build()
    val task2treeItem = mutableMapOf<Task, TreeItem<Task>>()
    val voidFilter: TaskFilterFxn = {_, _ -> true}
    val rootItem = TreeItem(taskModel.rootTask)
    val task0 = taskModel.newTaskBuilder().withName("Task0").withParent(taskModel.rootTask).build()
    val task1 = taskModel.newTaskBuilder().withName("Task1").withParent(taskModel.rootTask).build()
    val task2 = taskModel.newTaskBuilder().withName("Task2").withParent(taskModel.rootTask).build()

    val sync = SyncAlgorithm(taskModel.taskHierarchy, task2treeItem, rootItem, voidFilter, {}, taskModel.taskCount)
    sync.sync()

    val filter: TaskFilterFxn = {_, child -> child == null || child.name == "Task0" }

    task2treeItem.clear()
    val sync2 = SyncAlgorithm(taskModel.taskHierarchy, task2treeItem, rootItem, filter, {}, taskModel.taskCount)
    sync2.sync()

    assertEquals(2, task2treeItem.size)
    assertNotNull(task2treeItem[task0])
    assertEquals(1, rootItem.children.size)
    assertEquals(2, sync2.filteredCount)
  }

  @Test
  fun `coordinator column shows only coordinators`() {
    val taskManager = TestSetupHelper.newTaskManagerBuilder().build()
    val roleManager = RoleManagerImpl()
    val resourceManager = HumanResourceManager(roleManager.defaultRole, CustomColumnsManager(), roleManager)
    val task = taskManager.newTaskBuilder().withName("Task0").build()
    val coordinator = resourceManager.newResourceBuilder().withName("Joe").withID(1).build()
    val worker = resourceManager.newResourceBuilder().withName("Jane").withID(2).build()
    task.assignmentCollection.addAssignment(coordinator).isCoordinator = true
    task.assignmentCollection.addAssignment(worker)

    val model = TaskTableModel(CustomColumnsManager())

    assertEquals("Joe", model.getValueAt(task, TaskDefaultColumn.COORDINATOR))
  }
}