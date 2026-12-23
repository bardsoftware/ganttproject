/*
 * Copyright (C) 2022 Dmitry Barashev, BarD Software s.r.o.
 *
 * This file is part of GanttProject, an open-source project management tool.
 *
 * GanttProject is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 * GanttProject is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with GanttProject.  If not, see <http://www.gnu.org/licenses/>.
 */
package net.sourceforge.ganttproject.task

import biz.ganttproject.core.chart.render.ShapePaint
import biz.ganttproject.core.time.CalendarFactory
import biz.ganttproject.core.time.GanttCalendar
import biz.ganttproject.core.time.TimeDuration
import biz.ganttproject.customproperty.CustomPropertyHolder
import net.sourceforge.ganttproject.GPLogger
import net.sourceforge.ganttproject.storage.ProjectDatabase
import net.sourceforge.ganttproject.storage.ProjectDatabaseException
import net.sourceforge.ganttproject.task.algorithm.ShiftTaskTreeAlgorithm
import net.sourceforge.ganttproject.task.algorithm.effortDrivenDurationDays
import net.sourceforge.ganttproject.task.algorithm.isDurationDerivable
import java.awt.Color
import java.math.BigDecimal
import kotlin.concurrent.withLock

class CostStub(private val value: BigDecimal, private val isCalculated: Boolean): Task.Cost {
  override fun getValue() = value

  override fun getManualValue() = value

  override fun getCalculatedValue() = value

  override fun setValue(copy: Task.Cost) {
    TODO("Not yet implemented")
  }

  override fun isCalculated() = this.isCalculated
}

internal open class EventSender(private val taskImpl: TaskImpl, private val notify: (TaskImpl)->Unit) {
  private var enabled = false
  fun enable() {
    enabled = true
  }
  fun fireEvent() {
    if (enabled) {
      enabled = false
      notify(taskImpl)
    }
    enabled = false
  }
}

internal class ProgressEventSender(taskManager: TaskManagerImpl, taskImpl: TaskImpl)
  : EventSender(taskImpl, taskManager::fireTaskProgressChanged)

internal class PropertiesEventSender(taskManager: TaskManagerImpl, taskImpl: TaskImpl)
  : EventSender(taskImpl, taskManager::fireTaskPropertiesChanged)

internal class FieldChange<T>(private val eventSender: EventSender, val oldValue: T) {
  var myFieldValue: T? = null
  fun setValue(newValue: T): Boolean {
    if (newValue == myFieldValue) {
      return false
    }
    myFieldValue = newValue
    return if (hasChange()) {
      eventSender.enable()
      true
    } else {
      false
    }
  }

  fun hasChange(): Boolean {
    return myFieldValue != null && oldValue != myFieldValue
  }

  fun newValueOrElse(supplier: ()->T): T =
    if (hasChange()) {
      myFieldValue!!
    } else {
      supplier()
    }

  fun clear() {
    myFieldValue = null
  }

}

private fun <T> (FieldChange<T>?).ifChanged(consumer: (T)->Unit) {
  if (this != null && this.hasChange()) {
    this.myFieldValue?.let { consumer(it) }
  }
}

internal fun createMutatorFixingDuration(myManager: TaskManagerImpl, task: TaskImpl, taskUpdateBuilder: ProjectDatabase.TaskUpdateBuilder?): MutatorImpl {
  return object : MutatorImpl(myManager, task, taskUpdateBuilder) {
    override fun setStart(start: GanttCalendar) {
      super.setStart(start)
      task.myDatesLock.withLock { task.myEnd = null }
    }


  }
}

internal abstract class MutatorBase(internal val taskImpl: TaskImpl): TaskMutator {

  var myIsolationLevel = 0
  abstract fun reentrance(): MutatorBase
  override fun setIsolationLevel(level: Int) {
    myIsolationLevel = level
  }


  abstract fun getStart(): GanttCalendar
  abstract fun getEnd(): GanttCalendar?
  abstract fun getThird(): GanttCalendar?
  abstract fun getDuration(): TimeDuration
  abstract fun getActivities(): List<TaskActivity>?
}

internal class MutatorReentered(taskImpl: TaskImpl, private val delegate: MutatorBase): MutatorBase(taskImpl), TaskMutator by delegate {
  override fun reentrance(): MutatorBase = this
  override fun updateEffortDrivenDuration() = delegate.updateEffortDrivenDuration()
  override fun getStart() = delegate.getStart()

  override fun getEnd() = delegate.getEnd()

  override fun getThird() = delegate.getThird()

  override fun getDuration() = delegate.getDuration()

  override fun getActivities() = delegate.getActivities()

  override fun commit() {
    // do nothing
  }

  override fun setIsolationLevel(level: Int) {
    delegate.setIsolationLevel(level)
  }
}

// FieldChange treats null as "no change", so a nullable effort is wrapped to make clearing it a change.
private data class EffortValue(val effort: TimeDuration?)

data class EarliestStartValue(val startDate: GanttCalendar?, val isEnabled: Boolean)

internal open class MutatorImpl(
  private val myManager: TaskManagerImpl,
  taskImpl: TaskImpl,
  private val taskUpdateBuilder: ProjectDatabase.TaskUpdateBuilder?) : MutatorBase(taskImpl) {

  private val myPropertiesEventSender: EventSender = PropertiesEventSender(myManager, taskImpl)
  private val myProgressEventSender: EventSender = ProgressEventSender(myManager, taskImpl)

  private val colorChange: FieldChange<Color?> = FieldChange(myPropertiesEventSender, taskImpl.color)
  private val myCompletionPercentageChange = FieldChange(myProgressEventSender, taskImpl.completionPercentage)
  private val costChange = FieldChange(myPropertiesEventSender, taskImpl.cost)
  private val effortChange = FieldChange(myPropertiesEventSender, EffortValue(taskImpl.effort))
  private val effortDrivenChange = FieldChange(myPropertiesEventSender, taskImpl.isEffortDriven)
  private val criticalFlagChange = FieldChange(myPropertiesEventSender, taskImpl.isCritical)
  private val customPropertiesChange = FieldChange<CustomPropertyHolder>(myPropertiesEventSender, taskImpl.customValues.copyOf())
  private val expansionChange = FieldChange(myPropertiesEventSender, taskImpl.expand)
  private val milestoneChange = FieldChange(myPropertiesEventSender, taskImpl.isMilestone)
  private val myNameChange = FieldChange(myPropertiesEventSender, taskImpl.name)
  private val notesChange = FieldChange<String?>(myPropertiesEventSender, taskImpl.notes)
  private val priorityChange = FieldChange(myPropertiesEventSender, taskImpl.priority)
  private val projectTaskChange = FieldChange(myPropertiesEventSender, taskImpl.isProjectTask)
  private val shapeChange = FieldChange<ShapePaint?>(myPropertiesEventSender, taskImpl.shape)
  private val webLinkChange = FieldChange<String?>(myPropertiesEventSender, taskImpl.webLink)

  private val myStartChange = FieldChange(myPropertiesEventSender, taskImpl.start)
  private val myEndChange: FieldChange<GanttCalendar?> = FieldChange(myPropertiesEventSender, taskImpl.myEnd)
  private val myThirdChange: FieldChange<EarliestStartValue> = FieldChange(myPropertiesEventSender, EarliestStartValue(taskImpl.myThird, taskImpl.thirdDateConstraint == 1))
  private val myDurationChange = FieldChange(myPropertiesEventSender, taskImpl.duration)

  private val hasDateFieldsChange: Boolean get() = myStartChange.hasChange() || myDurationChange.hasChange() || myEndChange.hasChange() || myThirdChange.hasChange() || milestoneChange.hasChange()
  //private var myActivities: List<TaskActivity>? = null
  private var isCommitted = false


  override fun commit() {
    if (isCommitted) {
      throw IllegalStateException("Mutator for task ${taskImpl.taskID} is commiting twice")
    }
    var hasActualDatesChange = false
    deriveDurationFromEffort()
    try {
      // Readers in other threads wait while we are writing the dates. The lock is released before we notify the listeners
      // and update the database, because the listeners read and modify other tasks.
      taskImpl.myDatesLock.withLock {
        milestoneChange.ifChanged {
          taskImpl.isMilestone = it
          taskUpdateBuilder?.setMilestone(milestoneChange.oldValue, it)
        }
        myStartChange.ifChanged {
          taskImpl.start = it
        }
        myDurationChange.ifChanged {
          taskImpl.duration = it
          myEndChange.clear()
        }
        myEndChange.ifChanged {
          if (it!!.time > taskImpl.start.time) {
            taskImpl.end = it
          }
        }
        myThirdChange.ifChanged {
          if (it.isEnabled) {
            taskImpl.setThirdDate(it.startDate)
            taskImpl.thirdDateConstraint = 1
          } else {
            taskImpl.setThirdDate(null)
            taskImpl.thirdDateConstraint = 0
          }
        }
      }
      if (hasDateFieldsChange) {
        hasActualDatesChange = taskImpl.start != myStartChange.oldValue || taskImpl.duration != myDurationChange.oldValue || taskImpl.third != myThirdChange.oldValue.startDate
        if (hasActualDatesChange && taskUpdateBuilder != null) {
          if (taskImpl.start != myStartChange.oldValue) {
            taskUpdateBuilder.setStart(myStartChange.oldValue, taskImpl.start)
          }
          if (taskImpl.duration != myDurationChange.oldValue) {
            taskUpdateBuilder.setDuration(myDurationChange.oldValue, taskImpl.duration)
          }
          if (taskImpl.end != myEndChange.oldValue) {
            taskUpdateBuilder.setEnd(myEndChange.oldValue, taskImpl.end)
          }
          if (taskImpl.third != myThirdChange.oldValue.startDate) {
            taskUpdateBuilder.setEarliestStart(myThirdChange.oldValue.startDate, taskImpl.third)
          }
        }
      }

      colorChange.ifChanged {
        taskImpl.color = it
        taskUpdateBuilder?.setColor(colorChange.oldValue, it)
      }
      myCompletionPercentageChange.ifChanged {completion ->
        taskImpl.completionPercentage = completion
        taskUpdateBuilder?.setCompletionPercentage(myCompletionPercentageChange.oldValue, completion)
      }
      costChange.ifChanged { cost ->
        taskImpl.cost.setValue(cost)
        taskUpdateBuilder?.setCost(costChange.oldValue, cost)
      }
      effortChange.ifChanged {
        taskImpl.effort = it.effort
        taskUpdateBuilder?.setEffort(effortChange.oldValue.effort, it.effort)
      }
      effortDrivenChange.ifChanged {
        // Through the setter and not the field: the setter is where the flag gives way to a milestone or a
        // parent, and the database has to hear the value which really holds.
        taskImpl.setEffortDriven(it)
        taskUpdateBuilder?.setEffortDriven(effortDrivenChange.oldValue, taskImpl.isEffortDriven)
      }
      // The conflict "effort driven and a milestone or a supertask" is resolved, not refused: whoever is a
      // milestone or has a child keeps that, and the effort driven flag falls. Both flags are written above,
      // so the check sits after them -- a commit which sets only the milestone would otherwise leave the
      // other flag standing.
      if (taskImpl.isEffortDriven && (taskImpl.isMilestone || taskImpl.isSupertask)) {
        taskImpl.setEffortDriven(false)
        taskUpdateBuilder?.setEffortDriven(true, false)
      }
      criticalFlagChange.ifChanged {
        taskImpl.isCritical = it
        taskUpdateBuilder?.setCritical(criticalFlagChange.oldValue, it)
      }
      customPropertiesChange.ifChanged {
        taskImpl.customValues.importFrom(it)
        taskUpdateBuilder?.setCustomProperties(customPropertiesChange.oldValue, it)
      }
      expansionChange.ifChanged {
        taskImpl.expand = it
        // no call to the taskUpdateBuilder because we do not keep the expansion state in the DB
      }
      myNameChange.ifChanged {
        taskImpl.name = it
        taskUpdateBuilder?.setName(myNameChange.oldValue, it)
      }
      notesChange.ifChanged {
        taskImpl.notes = it
        taskUpdateBuilder?.setNotes(notesChange.oldValue, it)
      }
      priorityChange.ifChanged {
        taskImpl.priority = it
        taskUpdateBuilder?.setPriority(priorityChange.oldValue, it)
      }
      projectTaskChange.ifChanged {
        taskImpl.isProjectTask = it
        taskUpdateBuilder?.setProjectTask(projectTaskChange.oldValue, it)
      }
      shapeChange.ifChanged {
        taskImpl.shape = it
        taskUpdateBuilder?.setShape(shapeChange.oldValue, it)
      }
      webLinkChange.ifChanged {
        taskImpl.webLink = it
        taskUpdateBuilder?.setWebLink(webLinkChange.oldValue, it)
      }

      myPropertiesEventSender.fireEvent()
      myProgressEventSender.fireEvent()
      if (taskUpdateBuilder != null) {
        try {
          taskUpdateBuilder.commit()
        } catch (e: ProjectDatabaseException) {
          GPLogger.log(e)
        }
      }
    } finally {
      taskImpl.myMutator = null
      isCommitted = true
    }
    if (hasActualDatesChange && taskImpl.areEventsEnabled()) {
      val oldStart: GanttCalendar = myStartChange.oldValue
      val oldEnd: GanttCalendar = myEndChange.oldValue!!
      myManager.fireTaskScheduleChanged(taskImpl, oldStart, oldEnd)
    }
  }

  /**
   * The duration of an effort driven task follows from its effort and assignments, so it is set here, in the same
   * commit and thus in the same undo step as the change which asked for it. A duration set by hand is replaced, and
   * so is the duration which a moved start would leave behind, because it keeps the end where it was. An end set by
   * hand is taken back for the same reason: the end follows from the start and the derived duration.
   */
  private fun deriveDurationFromEffort() {
    if (!(effortChange.hasChange() || effortDrivenChange.hasChange() || myDurationChange.hasChange() || myStartChange.hasChange() || myEndChange.hasChange())) {
      return
    }
    val isMilestone = milestoneChange.newValueOrElse { taskImpl.isMilestone }
    if (!effortDrivenChange.newValueOrElse { taskImpl.isEffortDriven } || isMilestone || taskImpl.isSupertask) {
      return
    }
    val effort = effortChange.newValueOrElse { EffortValue(taskImpl.effort) }.effort
    // A task without an effort is a bug: there is nothing to derive from. One whose assignments make nothing
    // available keeps the duration it has. Both checks belong to the caller, not to the function.
    if (effort == null || !isDurationDerivable(taskImpl.assignments.asIterable())) {
      return
    }
    // Drop what was asked for, then derive: setDuration refuses a duration from a caller now, because a caller
    // must not set the duration of an effort driven task. Moving the end along is its job.
    myDurationChange.clear()
    myEndChange.clear()
    val length = derivedDuration() ?: return
    setDurationInternal(length)
    if (myStartChange.hasChange() && !myEndChange.hasChange()) {
      // The derived duration may be the stored one, which setDuration takes for no change and leaves the end alone.
      setEnd(CalendarFactory.createGanttCalendar(taskImpl.shiftDate(getStart().time, length)))
    }
  }

  override fun getThird(): GanttCalendar? = myThirdChange.newValueOrElse {
    EarliestStartValue(taskImpl.myThird, taskImpl.thirdDateConstraint == 1)
  }.startDate

  override fun getActivities(): List<TaskActivity>? {
      return if (myStartChange.hasChange() || myDurationChange.hasChange()) {
        mutableListOf<TaskActivity>().also {
          TaskImpl.recalculateActivities(myManager.config.calendar, taskImpl, it,
            getStart().time, taskImpl.end.time)
        }
      } else null
    }

  override fun setName(name: String) { myNameChange.setValue(name) }

  override fun setProjectTask(projectTask: Boolean) { projectTaskChange.setValue(projectTask) }

  override fun setMilestone(milestone: Boolean) { milestoneChange.setValue(milestone) }

  override fun setPriority(priority: Task.Priority) { priorityChange.setValue(priority) }

  override fun setStart(start: GanttCalendar) { myStartChange.setValue(start) }

  override fun setEnd(end: GanttCalendar) { myEndChange.setValue(end) }

  override fun setThird(third: GanttCalendar?, thirdDateConstraint: Int) {
    myThirdChange.setValue(if (thirdDateConstraint == 1) EarliestStartValue(third!!, true) else EarliestStartValue(null, false))
  }

  override fun setDuration(length: TimeDuration) {
    if (taskImpl.rejectsDurationChange()) {
      // An effort driven task takes its duration from its effort, so what a caller asks for would be replaced at
      // commit time anyway. Ignoring it here leaves the duration unchanged, as the request demands.
      return
    }
    // If duration of task was set to 0 or less do not change it
    if (length.length <= 0) {
      return
    }
    setDurationInternal(length)
  }

  /**
   * Sets the duration the effort driven task derives from its effort and assignments, in this commit and thus in
   * the same undo step as the change which asked for it. This is the only way in for an effort driven task.
   * A derived duration of zero is kept: a zero effort gives zero days of work.
   * A task which is not effort driven, is a milestone or a supertask, has no effort or whose assignments make
   * nothing available keeps the duration it has.
   */
  override fun updateEffortDrivenDuration() {
    val length = derivedDuration() ?: return
    require(length.length >= 0) { "A derived duration cannot be negative, it was $length" }
    setDurationInternal(length)
  }

  /**
   * The duration this task derives from its effort and assignments, or null when there is nothing to derive:
   * the task is not effort driven, is a milestone or a supertask, has no effort -- a bug -- or its assignments
   * make nothing available. One place for the rule, used by [updateEffortDrivenDuration] and by the commit.
   */
  private fun derivedDuration(): TimeDuration? {
    if (!effortDrivenChange.newValueOrElse { taskImpl.isEffortDriven }
        || milestoneChange.newValueOrElse { taskImpl.isMilestone } || taskImpl.isSupertask) {
      return null
    }
    val effort = effortChange.newValueOrElse { EffortValue(taskImpl.effort) }.effort ?: return null
    val assignments = taskImpl.assignments.asIterable()
    if (!isDurationDerivable(assignments)) {
      return null
    }
    return effortDrivenDurationDays(effort, assignments)
  }

  private fun setDurationInternal(length: TimeDuration) {
    if (myDurationChange.setValue(length)) {
      val newEnd = CalendarFactory.createGanttCalendar(taskImpl.shiftDate(getStart().time, length))
      setEnd(newEnd)
    }
  }

  override fun setExpand(expand: Boolean) { expansionChange.setValue(expand) }

  override fun setCompletionPercentage(percentage: Int) { myCompletionPercentageChange.setValue(percentage) }

  override fun setCritical(critical: Boolean) { criticalFlagChange.setValue(critical) }

  override fun setCost(cost: Task.Cost) { costChange.setValue(cost) }

  override fun setEffort(effort: TimeDuration?) { effortChange.setValue(EffortValue(effort)) }

  override fun setEffortDriven(effortDriven: Boolean) { effortDrivenChange.setValue(effortDriven) }

  override fun setShape(shape: ShapePaint) { shapeChange.setValue(shape) }

  override fun setColor(color: Color) { colorChange.setValue(color) }

  override fun setCustomProperties(customProperties: CustomPropertyHolder) {
    customPropertiesChange.setValue(customProperties)
  }

  override fun setWebLink(webLink: String) { webLinkChange.setValue(webLink) }

  override fun setNotes(notes: String) { notesChange.setValue(notes) }

  override fun getCompletionPercentage() = myCompletionPercentageChange.newValueOrElse { taskImpl.myCompletionPercentage }

  override fun getStart(): GanttCalendar = myStartChange.newValueOrElse { taskImpl.myStart }

  override fun getEnd(): GanttCalendar? = if (myEndChange.hasChange()) myEndChange.myFieldValue else null

  override fun getDuration(): TimeDuration = myDurationChange.newValueOrElse { taskImpl.myLength }

  override fun reentrance(): MutatorBase = MutatorReentered(this.taskImpl, this)
}

internal class ShiftMutatorImpl(taskImpl: TaskImpl): ShiftMutator {
  override val task: Task = taskImpl
  private val shiftAlgorithm = ShiftTaskTreeAlgorithm(taskImpl.myManager, listOf(taskImpl), true)

  override fun shift(interval: TimeDuration) {
    shiftAlgorithm.run(interval)
  }

  override fun commit() {
    shiftAlgorithm.commit()
  }
}