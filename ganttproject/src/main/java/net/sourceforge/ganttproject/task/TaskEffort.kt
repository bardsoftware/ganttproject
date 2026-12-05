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
package net.sourceforge.ganttproject.task

import biz.ganttproject.core.time.TimeDuration
import biz.ganttproject.core.time.TimeDurationImpl
import biz.ganttproject.core.time.impl.GPTimeUnitStack
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Creates a task effort of the given number of days, rounded half up to whole days, e.g. 1.5 days become 2.
 * Values typed into the task table and values read from a project file both come through here.
 */
fun createEffort(days: BigDecimal): TimeDuration =
  TimeDurationImpl(GPTimeUnitStack.DAY, days.setScale(0, RoundingMode.HALF_UP).toFloat())

/**
 * Converts this duration to a decimal number of days, e.g. 2 or 1.5. This is how the effort is written
 * to the project file and shown in the task table.
 */
fun TimeDuration.toDays(): BigDecimal =
  BigDecimal(getLength(GPTimeUnitStack.DAY).toString()).stripTrailingZeros().let {
    // stripTrailingZeros turns 20 into 2E+1
    if (it.scale() < 0) it.setScale(0) else it
  }
