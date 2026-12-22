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
import biz.ganttproject.core.time.TimeDurationImpl
import biz.ganttproject.core.time.impl.GPTimeUnitStack
import net.sourceforge.ganttproject.task.MutatorBase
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
  // toBigDecimal() builds the decimal from Float.toString as well, so the load counts the way the user typed
  // it; BigDecimal(float) would add noise which could push the quotient over a whole number.
  assignment.load.toBigDecimal().divide(BigDecimal(100))

/**
 * Days of work the assignments make available to their task per day, i.e. the sum of their loads.
 * Zero means that nothing can be derived from them.
 */
private fun availableDays(assignments: Iterable<ResourceAssignment>): BigDecimal =
  assignments.fold(BigDecimal.ZERO) { sum, assignment -> sum.add(availableDaysPerDay(assignment)) }

/**
 * Whether a duration can be derived at all: the assignments make something available.
 * Asked by the callers before they call [effortDrivenDurationDays], which cannot answer that question. A task
 * without an effort is a separate case -- a bug -- which the callers recognise before they ask.
 */
fun isDurationDerivable(assignments: Iterable<ResourceAssignment>): Boolean =
  availableDays(assignments).signum() > 0

/**
 * Duration of a task with the given effort and assignments, at least one day, and zero for a zero effort.
 * The duration is a number of working days, which is why it is built in days and not in the default unit of the
 * project (a project whose default unit is an hour would otherwise derive five hours for five days of effort).
 *
 * The caller checks what this function cannot know: a task without an effort is a bug and is not derived at all,
 * and a task whose assignments make nothing available has no duration to derive and keeps the one it has.
 * [isDurationDerivable] answers the second question.
 */
fun effortDrivenDurationDays(effort: TimeDuration, assignments: Iterable<ResourceAssignment>): TimeDuration {
  val effortDays = effort.toDays()
  if (effortDays.signum() <= 0) {
    return TimeDurationImpl(GPTimeUnitStack.DAY, 0f)
  }
  val available = availableDays(assignments)
  require(available.signum() > 0) {
    "No duration can be derived without something available: ${assignments.count()} assignments, " +
      "effort ${effort.toDays()} days. The caller checks with isDurationDerivable."
  }
  val days = effortDays.divide(available, 6, RoundingMode.HALF_UP).setScale(0, RoundingMode.CEILING)
  return TimeDurationImpl(GPTimeUnitStack.DAY, maxOf(1L, days.toLong()).toFloat())
}

/**
 * Asks every task to bring its duration in line with its effort and assignments, each in its own commit.
 * Which tasks have one and what it is, is the task's own rule -- milestones and supertasks keep theirs, the
 * former have no duration, the latter get it from their children.
 */
class EffortDrivenDurationAlgorithm(private val taskManager: TaskManager) : AlgorithmBase() {
  override fun run() {
    if (!isEnabled) {
      return
    }
    for (task in taskManager.tasks) {
      if (!task.isEffortDriven) {
        continue
      }
      val mutator = task.createMutator()
      mutator.updateEffortDrivenDuration()
      // A commit which has nothing to change leaves the task alone, so this is not a schedule change per task.
      mutator.commit()
    }
  }
}
