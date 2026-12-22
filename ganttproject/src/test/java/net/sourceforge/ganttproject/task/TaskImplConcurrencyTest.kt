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
package net.sourceforge.ganttproject.task

import biz.ganttproject.core.calendar.WeekendCalendarImpl
import net.sourceforge.ganttproject.TestSetupHelper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.concurrent.withLock

/**
 * Tests reading the task properties in one thread (e.g. in the task table) while another thread commits the changes.
 */
class TaskImplConcurrencyTest {
  private val taskManager: TaskManager =
    TestSetupHelper.newTaskManagerBuilder().withCalendar(WeekendCalendarImpl()).build()

  private fun newTask(name: String): Task =
    taskManager.newTaskBuilder().withName(name).withStartDate(TestSetupHelper.newMonday().time).build()

  @Test
  fun `getters do not fail while another thread commits a mutator`() {
    val task = newTask("task")
    val failure = AtomicReference<Throwable?>()
    val isDone = AtomicBoolean(false)
    val isStarted = CountDownLatch(1)
    val reader = thread {
      try {
        while (!isDone.get()) {
          task.start.time
          task.displayEnd.time
          task.third
          task.duration.length
          task.completionPercentage
          task.activities.size
          isStarted.countDown()
        }
      } catch (e: Throwable) {
        failure.set(e)
        isStarted.countDown()
      }
    }
    try {
      assertTrue(isStarted.await(10, TimeUnit.SECONDS))
      for (i in 1..20_000) {
        val days = 1 + i % 3
        task.createMutator().also {
          it.setDuration(taskManager.createLength(days.toLong()))
          it.setCompletionPercentage(i % 100)
          it.commit()
        }
        assertEquals(days, task.duration.length)
        assertEquals(task.start.time.time + days * 24 * 3600 * 1000L, task.end.time.time)
        if (failure.get() != null) break
      }
    } finally {
      isDone.set(true)
      reader.join(10_000)
    }
    assertNull(failure.get()) { failure.get()!!.stackTraceToString() }
    assertFalse(reader.isAlive)
  }

  @Test
  fun `getter waits while another thread is writing the dates`() {
    val task = newTask("task") as TaskImpl
    task.createMutator()
    val isRead = CountDownLatch(1)
    val reader: Thread
    task.myDatesLock.withLock {
      reader = thread {
        task.start
        isRead.countDown()
      }
      assertFalse(isRead.await(200, TimeUnit.MILLISECONDS))
    }
    assertTrue(isRead.await(10, TimeUnit.SECONDS))
    reader.join()
  }

  @Test
  fun `listeners are called without holding the dates lock`() {
    val task = newTask("task") as TaskImpl
    val lockStates = mutableListOf<Boolean>()
    taskManager.addTaskListener(net.sourceforge.ganttproject.task.event.TaskListenerAdapter {
      lockStates.add(task.myDatesLock.isLocked)
    })
    task.createMutator().also {
      it.setDuration(taskManager.createLength(3))
      it.setCompletionPercentage(50)
      it.commit()
    }
    assertTrue(lockStates.isNotEmpty())
    assertFalse(lockStates.any { it })
  }

  /**
   * A supertask commits its start change in the scheduler, after its nested tasks have moved. Neither its dates lock,
   * nor the dates lock of the nested task may be held while the listeners are called.
   */
  @Test
  fun `listeners are called without holding the dates lock when a supertask moves`() {
    val predecessor = newTask("predecessor")
    val parent = newTask("parent") as TaskImpl
    val child = taskManager.newTaskBuilder().withName("child").withParent(parent)
      .withStartDate(TestSetupHelper.newMonday().time).build() as TaskImpl
    taskManager.dependencyCollection.createDependency(parent, predecessor)
    // The predecessor lasts 1 day, so the parent and the child now start on Tuesday.
    assertEquals(TestSetupHelper.newTuesday(), parent.start)

    val lockStates = mutableListOf<Pair<Boolean, Boolean>>()
    val changedTasks = mutableSetOf<Task>()
    val recordLockStates: () -> Unit = { lockStates.add(parent.myDatesLock.isLocked to child.myDatesLock.isLocked) }
    taskManager.addTaskListener(net.sourceforge.ganttproject.task.event.TaskListenerAdapter(recordLockStates).also {
      it.taskScheduleChangedHandler = { e ->
        changedTasks.add(e.task)
        recordLockStates()
      }
    })
    predecessor.createMutator().also {
      it.setDuration(taskManager.createLength(2))
      it.commit()
    }
    assertEquals(TestSetupHelper.newWendesday(), child.start)
    assertEquals(TestSetupHelper.newWendesday(), parent.start)
    assertTrue(child in changedTasks)
    assertTrue(parent in changedTasks)
    assertFalse(lockStates.any { it.first }) { "parent dates lock is held in a listener: $lockStates" }
    assertFalse(lockStates.any { it.second }) { "child dates lock is held in a listener: $lockStates" }
  }
}
