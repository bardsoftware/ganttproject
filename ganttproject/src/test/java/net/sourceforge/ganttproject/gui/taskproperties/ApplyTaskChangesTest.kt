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
package net.sourceforge.ganttproject.gui.taskproperties

import biz.ganttproject.core.calendar.WeekendCalendarImpl
import net.sourceforge.ganttproject.TestSetupHelper
import net.sourceforge.ganttproject.task.Task
import net.sourceforge.ganttproject.task.TaskManager
import net.sourceforge.ganttproject.task.TaskMutator
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * Tests the order in which the task properties dialog applies its changes, see issue #2922.
 */
class ApplyTaskChangesTest {
  private val taskManager: TaskManager =
    TestSetupHelper.newTaskManagerBuilder().withCalendar(WeekendCalendarImpl()).build()

  private fun newFridayTask(name: String): Task =
    taskManager.newTaskBuilder().withName(name).withStartDate(TestSetupHelper.newFriday().time).build()

  // Applies the dialog changes to the dependant task: the given property changes plus a new dependency on the dependee.
  private fun applyChanges(dependant: Task, dependee: Task, updateTask: (TaskMutator) -> Unit = {}) {
    val dependencies = DependencyTableModel(dependant)
    dependencies.setValueAt(DependencyTableModel.TaskComboItem(dependee), 0, 1)
    applyTaskChanges(dependant, updateTask, dependencies::commit)
  }

  @Test
  fun `new predecessor moves a Friday task to Monday`() {
    val task1 = newFridayTask("task1")
    val task2 = newFridayTask("task2")

    applyChanges(task2, task1)

    assertEquals(1, task2.dependenciesAsDependant.toArray().size)
    assertEquals(TestSetupHelper.newMonday(), task2.start)
    assertEquals(TestSetupHelper.newTuesday(), task2.end)
  }

  @Test
  fun `new predecessor keeps the duration changed in the same dialog`() {
    val task1 = newFridayTask("task1")
    val task2 = newFridayTask("task2")

    applyChanges(task2, task1) { mutator ->
      mutator.setDuration(taskManager.createLength(2))
    }

    assertEquals(TestSetupHelper.newMonday(), task2.start)
    assertEquals(TestSetupHelper.newWendesday(), task2.end)
  }
}
