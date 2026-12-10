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

import biz.ganttproject.core.time.TimeDuration
import net.sourceforge.ganttproject.task.ResourceAssignment
import net.sourceforge.ganttproject.task.Task
import net.sourceforge.ganttproject.task.TaskManager
import net.sourceforge.ganttproject.task.toDays
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Part of a working day which the assignment makes available to its task, i.e. its load: 1 at 100%,
 * 0.5 at 50%. Effort is a number of days, so every resource counts with one day of effort per working
 * day. This is the only place where the availability of one assignment is computed.
 */
fun availableDaysPerDay(assignment: ResourceAssignment): BigDecimal =
  // Float.toString gives the load as the user typed it, while BigDecimal(float) would add noise
  // which could push the quotient over a whole number.
  BigDecimal(assignment.load.toString()).divide(BigDecimal(100))

/**
 * Duration in working days of a task with the given effort and assignments, at least one day.
 * Returns null if nothing can be derived: no effort, or nothing available.
 */
fun effortDrivenDurationDays(effort: TimeDuration?, assignments: Array<ResourceAssignment>): Long? {
  val effortDays = effort?.toDays()
  if (effortDays == null || effortDays.signum() <= 0) {
    return null
  }
  val available = assignments.fold(BigDecimal.ZERO) { sum, assignment -> sum.add(availableDaysPerDay(assignment)) }
  if (available.signum() <= 0) {
    return null
  }
  val days = effortDays.divide(available, 6, RoundingMode.HALF_UP).setScale(0, RoundingMode.CEILING)
  return maxOf(1L, days.toLong())
}

/**
 * Sets the duration of every effort driven task from its effort and assignments.
 * Milestones and supertasks are left alone: the former have no duration, the latter get it from their children.
 */
class EffortDrivenDurationAlgorithm(private val taskManager: TaskManager) : AlgorithmBase() {
  override fun run() {
    if (!isEnabled) {
      return
    }
    for (task in taskManager.tasks) {
      if (!task.isEffortDriven || task.isMilestone || task.isSupertask) {
        continue
      }
      val days = effortDrivenDurationDays(task.effort, task.assignments) ?: continue
      val newDuration = taskManager.createLength(days)
      val current = task.duration
      if (current.timeUnit == newDuration.timeUnit && current.length == newDuration.length) {
        continue
      }
      task.createMutator().also {
        it.setDuration(newDuration)
        it.commit()
      }
    }
  }
}
