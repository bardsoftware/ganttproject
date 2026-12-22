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
package net.sourceforge.ganttproject.task.algorithm

import net.sourceforge.ganttproject.resource.ResourceEvent
import net.sourceforge.ganttproject.resource.ResourceView
import net.sourceforge.ganttproject.task.TaskManager

/**
 * Derives the durations of effort driven tasks when the assignments of a resource change: one added, removed or
 * given another load. That is the change which alters the days available to a task; changes of the task itself are
 * handled when its mutator is committed.
 *
 * The other handlers have nothing to do. A resource which is added matters once it is assigned, and that is an
 * assignment change. A resource which is deleted is unassigned before it goes, which is an assignment change too.
 * A resource which is removed from the manager without being unassigned keeps its assignments and the days it makes
 * available, so there is nothing to derive; only renaming it or giving it another pay rate reaches [resourceChanged],
 * and neither touches a load.
 */
class EffortDrivenTrigger(private val taskManager: TaskManager) : ResourceView {
  override fun resourceAdded(event: ResourceEvent?) {}
  override fun resourcesRemoved(event: ResourceEvent?) {}
  override fun resourceChanged(e: ResourceEvent?) {}
  override fun resourceAssignmentsChanged(e: ResourceEvent?) = recalculate()
  override fun resourceStructureChanged() {}
  override fun resourceModelReset() {}

  private fun recalculate() {
    taskManager.algorithmCollection.effortDrivenDurationAlgorithm.run()
  }
}
