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
package net.sourceforge.ganttproject.gui.taskproperties

import javafx.collections.FXCollections
import net.sourceforge.ganttproject.gui.UIFacade
import net.sourceforge.ganttproject.resource.HumanResourceManager
import net.sourceforge.ganttproject.roles.RoleManager
import net.sourceforge.ganttproject.storage.ProjectDatabase
import net.sourceforge.ganttproject.task.Task
import net.sourceforge.ganttproject.task.TaskMutator

class TaskPropertiesController(private val task: Task, roleManager: RoleManager, resourceManager: HumanResourceManager,
                               private val projectDatabase: ProjectDatabase, private val uiFacade: UIFacade) {

  val mainPropertiesPanel by lazy {
    MainPropertiesPanel(task, uiFacade.getCurrentTaskView()).also {
      it.defaultColor = uiFacade.ganttChart.taskDefaultColorOption
      it.validationErrors.subscribe {
        validationErrors.clear()
        validationErrors.addAll(it.validationErrors)
      }
    }
  }

  val predecessorsPanel by lazy {
    TaskDependenciesPanelFx(task)
  }

  val resourcesPanel by lazy {
    TaskResourcesPanel(task,  resourceManager, roleManager)
  }

  val customPropertiesPanel by lazy {
    CustomColumnsPanel(task.manager.customPropertyManager, projectDatabase, CustomColumnsPanel.Type.TASK,
      uiFacade.undoManager, task.customValues.copyOf(), uiFacade.taskColumnList)
  }


  val validationErrors = FXCollections.observableArrayList<String>()

  /**
   * Applies the changes made in the dialog to the task.
   */
  fun save() {
    applyTaskChanges(task,
      updateTask = { mutator ->
        mainPropertiesPanel.save(mutator)
        customPropertiesPanel.save {
          mutator.setCustomProperties(it)
        }
        resourcesPanel.commit(mutator)
      },
      commitDependencies = predecessorsPanel::commit
    )
  }

  fun cancel() {
    customPropertiesPanel.cancel()
  }

}

/**
 * Commits the task properties, including the dates, and then the dependencies. The order matters: a new dependency
 * may reschedule the task, and the task mutator must not be open at that moment. Otherwise, the scheduler works with
 * the stale task dates and fails, and the mutator then overwrites the rescheduled dates (see issue #2922).
 *
 * @param updateTask records the changes of the task properties in the mutator.
 * @param commitDependencies commits the changes of the task dependencies.
 */
internal fun applyTaskChanges(task: Task, updateTask: (TaskMutator) -> Unit, commitDependencies: () -> Unit) {
  task.createMutator().also { mutator ->
    updateTask(mutator)
    mutator.commit()
  }
  commitDependencies()
}
