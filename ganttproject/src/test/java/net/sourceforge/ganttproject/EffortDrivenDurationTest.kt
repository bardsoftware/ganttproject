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
package net.sourceforge.ganttproject

import biz.ganttproject.core.io.XmlProjectImporter
import biz.ganttproject.core.model.task.ConstraintType
import biz.ganttproject.core.time.CalendarFactory
import biz.ganttproject.core.time.CalendarFactory.LocaleApi
import biz.ganttproject.core.time.CalendarFactory.setLocaleApi
import biz.ganttproject.core.time.impl.GPTimeUnitStack
import net.sourceforge.ganttproject.action.resource.removeAssignment
import net.sourceforge.ganttproject.io.GanttXMLSaver
import net.sourceforge.ganttproject.resource.HumanResource
import net.sourceforge.ganttproject.task.Task
import net.sourceforge.ganttproject.resource.ResourceEvent
import net.sourceforge.ganttproject.resource.ResourceView
import net.sourceforge.ganttproject.task.algorithm.EffortDrivenTrigger
import net.sourceforge.ganttproject.task.event.TaskListenerAdapter
import net.sourceforge.ganttproject.task.event.TaskScheduleEvent
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import net.sourceforge.ganttproject.task.createEffort
import net.sourceforge.ganttproject.task.toDays
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import kotlin.math.roundToLong
import java.text.DateFormat
import java.time.Duration
import java.util.Locale

class EffortDrivenDurationTest {
  private lateinit var project: GanttProjectImpl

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
    project = GanttProjectImpl()
  }

  private fun resource(name: String): HumanResource =
    project.humanResourceManager.create(name, project.humanResourceManager.resources.size)

  private fun task(effort: String? = null, effortDriven: Boolean = true): Task =
    project.taskManager.newTaskBuilder().withName("t").build().also { task ->
      task.createMutator().also {
        it.setEffort(effort?.let { days -> createEffort(BigDecimal(days)) })
        it.setEffortDriven(effortDriven)
        it.commit()
      }
    }

  private fun Task.assign(resource: HumanResource, load: Float) {
    assignmentCollection.addAssignment(resource).load = load
  }

  // Read in days and not through length, which cuts a fractional duration down to int.
  private fun Task.days(): Long = duration.getLength(GPTimeUnitStack.DAY).roundToLong()

  @Test
  fun `duration is effort divided by the load of one resource, rounded up`() {
    val task = task("5")
    task.assign(resource("a"), 100f)
    assertEquals(5, task.days())

    task.createMutator().also { it.setEffort(createEffort(BigDecimal("6"))); it.commit() }
    assertEquals(6, task.days())

    task.assignmentCollection.getAssignment(task.assignments.single().resource).load = 40f
    // 6 / 0.4 = 15 days, 5 / 0.4 = 12.5 days
    assertEquals(15, task.days())
    task.createMutator().also { it.setEffort(createEffort(BigDecimal("5"))); it.commit() }
    assertEquals(13, task.days())
  }

  @Test
  fun `loads of several resources are added up`() {
    val task = task("5")
    task.assign(resource("a"), 100f)
    task.assign(resource("b"), 100f)
    // 1 + 1 = 2 days of effort a day, 2.5 days
    assertEquals(3, task.days())
  }

  @Test
  fun `a load which is not a binary fraction does not push the result over a whole number`() {
    val task = task("333")
    task.assign(resource("a"), 33.3f)
    // 333 / 0.333, exactly 1000 days
    assertEquals(1000, task.days())
  }

  @Test
  fun `without the flag the duration stays as it is`() {
    val task = task("5", effortDriven = false)
    task.assign(resource("a"), 100f)
    assertEquals(1, task.days())
  }

  @Test
  fun `turning the flag on derives the duration`() {
    val task = task("5", effortDriven = false)
    task.assign(resource("a"), 100f)
    task.createMutator().also { it.setEffortDriven(true); it.commit() }
    assertEquals(5, task.days())
  }

  @Test
  fun `adding and removing an assignment follows`() {
    val task = task("10")
    val a = resource("a")
    val b = resource("b")
    task.assign(a, 100f)
    assertEquals(10, task.days())
    task.assign(b, 100f)
    assertEquals(5, task.days())
    task.assignmentCollection.getAssignment(b).delete()
    assertEquals(10, task.days())
  }

  @Test
  fun `removing an assignment from the resource side, as the resource table does, follows`() {
    val task = task("10")
    val a = resource("a")
    val b = resource("b")
    task.assign(a, 100f)
    task.assign(b, 100f)
    assertEquals(5, task.days())
    val assignment = b.assignments.single()
    removeAssignment(assignment)
    assertEquals(10, task.days(), "the removal has to derive the duration")
    assertEquals(0, task.assignments.count { it.resource == b }, "the task side is gone")
    assertEquals(0, b.assignments.count { it.task == task }, "the resource side is gone")
  }

  @Test
  fun `removing an assignment reports the change only after both sides let go`() {
    // Whoever listens to resourceAssignmentsChanged must not see the task still holding the assignment.
    val task = task("10")
    val a = resource("a")
    task.assign(a, 100f)
    assertTrue(task.days() > 0)
    val assignment = a.assignments.single()
    val seen = mutableListOf<Int>()
    project.humanResourceManager.addView(object : ResourceView {
      override fun resourceAdded(event: ResourceEvent?) {}
      override fun resourcesRemoved(event: ResourceEvent?) {}
      override fun resourceChanged(e: ResourceEvent?) {}
      override fun resourceAssignmentsChanged(e: ResourceEvent?) {
        seen.add(task.assignments.count { it.resource == a })
      }
      override fun resourceStructureChanged() {}
      override fun resourceModelReset() {}
    })
    removeAssignment(assignment)
    assertEquals(listOf(0), seen, "the change is reported once, with the task side already removed")
  }

  @Test
  fun `changing the load of an assignment follows`() {
    val task = task("5")
    val a = resource("a")
    task.assign(a, 100f)
    assertEquals(5, task.days())
    task.assignmentCollection.getAssignment(a).load = 50f
    assertEquals(10, task.days())
  }

  @Test
  fun `deleting an assigned resource follows`() {
    val task = task("10")
    val a = resource("a")
    val b = resource("b")
    task.assign(a, 100f)
    task.assign(b, 100f)
    assertEquals(5, task.days())
    b.delete()
    assertEquals(10, task.days())
  }

  @Test
  fun `a task without assignments keeps its duration`() {
    val task = task("5")
    assertEquals(1, task.days())
  }

  /**
   * A task whose stored duration is not the derived one, so that every recalculation which happens is visible.
   * Built with the events off: the assignment is there, but nothing derived the duration yet.
   */
  private fun taskWithStaleDuration(effort: String): Task {
    project.taskManager.setEventsEnabled(false)
    project.humanResourceManager.setEventsEnabled(false)
    val task = task(effort)
    task.assign(resource("a"), 100f)
    project.taskManager.setEventsEnabled(true)
    project.humanResourceManager.setEventsEnabled(true)
    return task
  }

  @Test
  fun `the trigger derives the durations when the assignments of a resource change`() {
    val task = taskWithStaleDuration("5")
    assertEquals(1, task.days())
    EffortDrivenTrigger(project.taskManager).resourceAssignmentsChanged(null)
    assertEquals(5, task.days(), "resourceAssignmentsChanged has to derive")
  }

  @Test
  fun `the trigger leaves a removed resource alone, the assignments go first`() {
    // A removed resource is unassigned before it is removed, and that is resourceAssignmentsChanged, not this.
    val task = taskWithStaleDuration("5")
    EffortDrivenTrigger(project.taskManager).resourcesRemoved(null)
    assertEquals(1, task.days(), "resourcesRemoved has to be a no-op")
  }

  @Test
  fun `the trigger leaves a changed resource alone`() {
    // A renamed resource or another pay rate changes no load, so it cannot change the days available.
    val task = taskWithStaleDuration("5")
    EffortDrivenTrigger(project.taskManager).resourceChanged(null)
    assertEquals(1, task.days(), "resourceChanged has to be a no-op")
  }

  @Test
  fun `nothing available keeps the duration`() {
    val task = task("5")
    task.assign(resource("zero load"), 0f)
    assertEquals(1, task.days())
  }

  @Test
  fun `no effort keeps the duration`() {
    // A task without an effort is a bug, there is nothing to derive from, so it keeps what it has.
    val none = task(null)
    none.assign(resource("a"), 100f)
    assertEquals(1, none.days())
  }

  @Test
  fun `zero effort gives zero duration`() {
    val zero = task("0")
    zero.assign(resource("a"), 100f)
    assertEquals(0, zero.days(), "a zero effort is zero days of work, not a duration to keep")
  }

  @Test
  fun `the derived duration is in days even when the project counts in hours`() {
    // Five days of effort must not become five hours. The derived length is built in the unit of the effort.
    val task = task("5")
    task.assign(resource("a"), 100f)
    assertEquals(5f, task.duration.getLength(GPTimeUnitStack.DAY), "the derived duration is five working days")
  }

  private fun scheduleChangesOf(task: Task, action: () -> Unit): Int {
    var count = 0
    project.taskManager.addTaskListener(object : TaskListenerAdapter() {
      override fun taskScheduleChanged(e: TaskScheduleEvent) {
        if (e.task == task) count++
      }
    })
    action()
    return count
  }

  @Test
  fun `a milestone keeps its duration`() {
    val task = task("5")
    task.createMutator().also { it.setMilestone(true); it.commit() }
    val before = task.days()
    val changes = scheduleChangesOf(task) { task.assign(resource("a"), 100f) }
    assertEquals(0, changes, "the milestone must not be touched")
    assertEquals(before, task.days())
  }

  @Test
  fun `a supertask keeps the duration derived from its children`() {
    val parent = task("100")
    val child = project.taskManager.newTaskBuilder().withName("c").withParent(parent).build()
    child.createMutator().also { it.setDuration(project.taskManager.createLength(3)); it.commit() }
    val changes = scheduleChangesOf(parent) { parent.assign(resource("a"), 100f) }
    assertEquals(0, changes, "the supertask must not be touched")
    assertEquals(3, parent.days())
  }

  @Test
  fun `a duration set by hand stays while the flag is off`() {
    val task = task("5", effortDriven = false)
    task.assign(resource("a"), 100f)
    task.createMutator().also { it.setDuration(project.taskManager.createLength(9)); it.commit() }
    assertEquals(9, task.days())
  }

  @Test
  fun `a duration set by a caller is refused, not replaced at commit time`() {
    // The difference is only visible where the derivation does not step in: a task without assignments has no
    // duration to derive. A refusal leaves the stored one, a silent replacement by the commit would let 9 through
    // because the commit has nothing to replace it with.
    val task = task("5")
    assertEquals(1, task.days())
    task.createMutator().also { it.setDuration(project.taskManager.createLength(9)); it.commit() }
    assertEquals(1, task.days(), "an effort driven task does not take a duration from a caller")
  }

  @Test
  fun `a duration set by a caller is refused while the derived one is kept`() {
    val task = task("5")
    task.assign(resource("a"), 100f)
    assertEquals(5, task.days())
    task.createMutator().also { it.setDuration(project.taskManager.createLength(9)); it.commit() }
    assertEquals(5, task.days(), "an effort driven task takes its duration from its effort")
  }

  @Test
  fun `a refused duration does not move the end`() {
    // The end follows start and duration; a refused duration must not shift it, not even for a moment.
    val task = task("5")
    val end = task.end.time
    task.createMutator().also { it.setDuration(project.taskManager.createLength(9)); it.commit() }
    assertEquals(end, task.end.time)
  }

  @Test
  fun `a duration set by a caller moves neither the end nor the start`() {
    val task = task("5")
    task.assign(resource("a"), 100f)
    task.moveStartTo(9)
    val start = task.start.time
    val end = task.end.time
    task.createMutator().also { it.setDuration(project.taskManager.createLength(9)); it.commit() }
    assertEquals(start, task.start.time)
    assertEquals(end, task.end.time, "a refused duration must not shift the end either")
    assertEquals(5, task.days())
  }

  @Test
  fun `setting the duration of an effort driven milestone is not refused`() {
    // Dmitry's rule names milestones and supertasks as the tasks which keep their own duration.
    val milestone = project.taskManager.newTaskBuilder().withName("m").build()
    milestone.createMutator().also { it.setMilestone(true); it.commit() }
    val before = milestone.days()
    milestone.createMutator().also { it.setDuration(project.taskManager.createLength(3)); it.commit() }
    assertEquals(before, milestone.days(), "master keeps the duration of a milestone")
  }

  @Test
  fun `loading a file with the flag on gives the derived duration`() {
    val loaded = XmlProjectImporter().import("""
      <project name="p">
        <tasks>
          <task id="1" uid="u1" name="T" start="2026-11-09" duration="1" effort="5" effort-driven="true"/>
        </tasks>
        <resources>
          <resource id="0" name="R" function="Default:0" contacts="" phone=""/>
        </resources>
        <allocations>
          <allocation task-id="1" resource-id="0" function="Default:0" responsible="true" load="100.0"/>
        </allocations>
      </project>""".trimIndent())
    assertEquals(5, loaded.taskManager.getTask(1).days())
  }

  @Test
  fun `after a load with events off the algorithm derives the durations`() {
    project.taskManager.setEventsEnabled(false)
    project.humanResourceManager.setEventsEnabled(false)
    val task = task("5")
    task.assign(resource("a"), 100f)
    assertEquals(1, task.days())
    project.taskManager.setEventsEnabled(true)
    project.humanResourceManager.setEventsEnabled(true)
    project.taskManager.algorithmCollection.effortDrivenDurationAlgorithm.run()
    assertEquals(5, task.days())
  }

  @Test
  fun `the file saved before an edit holds the effort and the duration of that moment`() {
    // Undo restores the project from such a file, so effort and the duration derived from it have to be in it together.
    val task = task("5")
    task.assign(resource("a"), 100f)
    val before = save()

    task.createMutator().also { it.setEffort(createEffort(BigDecimal("10"))); it.commit() }
    assertEquals(10, task.days())

    val restored = XmlProjectImporter().import(before).taskManager.getTask(task.taskID)
    assertEquals(BigDecimal("5"), restored.effort?.toDays())
    assertEquals(5, restored.days())
  }

  @Test
  fun `a milestone made effort driven in one commit keeps its duration and its dates`() {
    // The control is a milestone which is not effort driven: whatever master does to a milestone, this one must match.
    // This pins the behaviour, it does not tell the milestone checks in the algorithm and in the mutator apart:
    // measured with both removed, the test stays green because master keeps the duration of a milestone anyway.
    val control = project.taskManager.newTaskBuilder().withName("c").build()
    control.createMutator().also { it.setMilestone(true); it.commit() }

    val milestone = project.taskManager.newTaskBuilder().withName("m").build()
    milestone.createMutator().also {
      it.setMilestone(true)
      it.setEffort(createEffort(BigDecimal("5")))
      it.setEffortDriven(true)
      it.commit()
    }
    milestone.assign(resource("a"), 100f)
    assertEquals(control.days(), milestone.days())
    assertEquals(milestone.start.time, milestone.end.time)
  }

  private fun Task.moveStartTo(day: Int) {
    createMutator().also {
      it.setStart(CalendarFactory.createGanttCalendar(2026, 10, day))
      it.commit()
    }
  }

  @Test
  fun `moving the start of an effort driven task derives the duration from the new start`() {
    // Dragging the start of the bar sets only the start, which leaves the end where it was.
    val task = task("5")
    task.assign(resource("a"), 100f)
    task.moveStartTo(9)
    val end = task.end.time
    task.moveStartTo(11)
    assertEquals(5, task.days())
    assertEquals(false, task.end.time == end, "the end has to move along with the start")
  }

  @Test
  fun `moving the start of a task without the flag leaves the end where it was`() {
    val task = task("5", effortDriven = false)
    task.assign(resource("a"), 100f)
    task.moveStartTo(9)
    task.createMutator().also { it.setDuration(project.taskManager.createLength(9)); it.commit() }
    val end = task.end.time
    task.moveStartTo(11)
    assertEquals(end, task.end.time)
    assertEquals(true, task.days() < 9, "the duration shrinks as in master, it was ${task.days()}")
  }

  private fun Task.setEndTo(day: Int) {
    createMutator().also {
      it.setEnd(CalendarFactory.createGanttCalendar(2026, 10, day))
      it.commit()
    }
  }

  @Test
  fun `setting only the end of an effort driven task gives the derived duration and takes the end back`() {
    val task = task("5")
    task.assign(resource("a"), 100f)
    // A fixed start keeps the end set below after the start, whatever day the test runs on.
    task.moveStartTo(9)
    val end = task.end.time
    task.setEndTo(27)
    assertEquals(5, task.days())
    assertEquals(end, task.end.time, "the end has to follow from the start and the derived duration")
  }

  @Test
  fun `setting only the end of a task without the flag keeps the end`() {
    val task = task("5", effortDriven = false)
    task.assign(resource("a"), 100f)
    task.moveStartTo(9)
    val end = task.end.time
    task.setEndTo(27)
    assertEquals(false, end == task.end.time, "the end has to stay where it was set")
    assertEquals(true, task.days() > 5, "the duration follows the end as in master, it was ${task.days()}")
  }

  @Test
  fun `moving the start of an effort driven task moves the end along also when the derived duration is the stored one`() {
    val task = task("5")
    task.assign(resource("a"), 100f)
    assertEquals(5, task.days())
    task.moveStartTo(9)
    assertEquals(5, task.days(), "the duration stays the derived one")
    assertEquals(project.taskManager.calendar.shiftDate(task.start.time, task.duration), task.end.time,
      "the end follows from the start and the derived duration")
  }

  private fun dependency(dependant: Task, dependee: Task, type: ConstraintType) {
    project.taskManager.dependencyCollection.createDependency(dependant, dependee, project.taskManager.createConstraint(type))
  }

  private fun plainTask(startDay: Int, days: Long): Task =
    project.taskManager.newTaskBuilder().withName("p").withStartDate(CalendarFactory.createGanttCalendar(2026, 10, startDay).time)
      .withDuration(project.taskManager.createLength(days)).build()

  private fun effortTask(startDay: Int): Task = task("5").also {
    it.assign(resource("r${project.humanResourceManager.resources.size}"), 100f)
    it.moveStartTo(startDay)
  }

  @Test
  fun `a finish-finish dependency moves the whole effort driven task and keeps its derived duration`() {
    val predecessor = plainTask(9, 10)
    val task = effortTask(9)
    dependency(task, predecessor, ConstraintType.finishfinish)
    project.taskManager.algorithmCollection.scheduler.run()
    assertEquals(5, task.days())
    assertEquals(predecessor.end.time, task.end.time, "the dependency is fulfilled")
    assertEquals(project.taskManager.calendar.shiftDate(task.start.time, task.duration), task.end.time)
  }

  @Test
  fun `a finish-start dependency moves the whole effort driven task and keeps its derived duration`() {
    val predecessor = plainTask(9, 10)
    val task = effortTask(9)
    dependency(task, predecessor, ConstraintType.finishstart)
    project.taskManager.algorithmCollection.scheduler.run()
    assertEquals(5, task.days())
    assertEquals(true, task.start.time >= predecessor.end.time, "the dependency is fulfilled")
    assertEquals(project.taskManager.calendar.shiftDate(task.start.time, task.duration), task.end.time)
  }

  @Test
  fun `a chain of two effort driven tasks is scheduled and ends`() {
    val predecessor = plainTask(9, 10)
    val first = effortTask(9)
    val second = effortTask(9)
    dependency(first, predecessor, ConstraintType.finishfinish)
    dependency(second, first, ConstraintType.finishfinish)
    assertTimeoutPreemptively(Duration.ofSeconds(30)) { project.taskManager.algorithmCollection.scheduler.run() }
    assertEquals(predecessor.end.time, first.end.time)
    assertEquals(first.end.time, second.end.time)
    assertEquals(5, first.days())
    assertEquals(5, second.days())
  }

  private fun save(): String {
    val out = ByteArrayOutputStream()
    GanttXMLSaver(project).save(out)
    return out.toString(Charsets.UTF_8)
  }

  @Test
  fun `a stored duration which differs from the derived one is replaced, an equal one is left alone`() {
    // The comparison in front of the commit has two directions. The equal one is the one a mutation can break:
    // a duration with a fraction cannot be stored (measured, see the comment in the algorithm), so the two
    // comparisons agree on every stored value -- but an equal duration must produce no schedule change at all.
    val task = taskWithStaleDuration("5")
    assertEquals(1, task.days(), "the stored duration is not the derived one yet")
    assertEquals(1, scheduleChangesOf(task) {
      project.taskManager.algorithmCollection.effortDrivenDurationAlgorithm.run()
    }, "the replacement is one schedule change")
    assertEquals(5, task.days(), "the derived duration replaces the stale one")
    assertEquals(0, scheduleChangesOf(task) {
      project.taskManager.algorithmCollection.effortDrivenDurationAlgorithm.run()
    }, "an equal duration is left alone")
  }
  @Test
  fun `a task which becomes a milestone loses the effort driven flag`() {
    // Dmitry's invariant, resolved rather than refused: effort driven and a milestone cannot both hold, because
    // a milestone has no duration to derive. Whoever becomes a milestone keeps that, and the flag falls.
    val task = task("5")
    task.assign(resource("a"), 100f)
    assertEquals(5, task.days())
    task.createMutator().also { it.setMilestone(true); it.commit() }
    assertTrue(task.isMilestone, "the milestone holds")
    assertFalse(task.isEffortDriven, "the effort driven flag falls with it")
    assertEquals(0, task.days(), "a milestone has no duration")
  }

  @Test
  fun `a task which becomes a supertask loses the effort driven flag`() {
    // A supertask takes its duration from its children, so it cannot take one from its effort as well.
    val parent = task("5")
    parent.assign(resource("a"), 100f)
    assertEquals(5, parent.days())
    val child = task("1")
    child.move(parent)
    assertTrue(parent.isSupertask, "the child makes it a supertask")
    assertFalse(parent.isEffortDriven, "the effort driven flag falls with it")
  }

  @Test
  fun `an effort driven task which is set again keeps the flag`() {
    // The resolution must not turn the flag off for a task which has no conflict at all.
    val task = task("5")
    task.assign(resource("a"), 100f)
    task.createMutator().also { it.setEffortDriven(true); it.commit() }
    assertTrue(task.isEffortDriven, "no milestone, no child: the flag holds")
    assertEquals(5, task.days())
  }

  @Test
  fun `a milestone cannot become effort driven`() {
    val task = plainTask(9, 1)
    task.createMutator().also { it.setMilestone(true); it.commit() }
    task.createMutator().also { it.setEffortDriven(true); it.commit() }
    assertFalse(task.isEffortDriven, "a milestone has no duration to derive, so it is not effort driven")
    assertTrue(task.isMilestone, "and it is still a milestone")
  }

}
