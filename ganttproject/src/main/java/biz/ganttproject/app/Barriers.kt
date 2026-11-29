/*
 * Copyright (c) 2021 Dmitry Barashev, BarD Software s.r.o.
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
package biz.ganttproject.app

import net.sourceforge.ganttproject.GPLogger
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

typealias BarrierExit<T> = (T)->Unit
typealias OnBarrierReached = ()->Unit

/**
 * Interface for registration of a barrier entrance activity. The activity
 * receives OnBarrierReached callback which it must call once it is completed.
 */
interface BarrierEntrance {
  fun register(activity: String): OnBarrierReached
}

/**
 * This is an interface of a synchronization primitive which allows for
 * starting a number of activities, called "barrier exits", once the barrier
 * entrance condition becomes true.
 *
 * In GanttProject code, the exit opens once a few entrance activities complete and
 * reach the barrier.
 */
fun interface Barrier<T> {
  /**
   * Registers barrier exit code which will start running when the exit opens.
   */
  fun await(code: BarrierExit<T>)
}

/**
 * A barrier that opens when resolve() is called. Exits registered before that run when the barrier is resolved,
 * exits registered after that run immediately with the resolved value.
 *
 * It is safe to call await() and resolve() from different threads: every registered exit runs, whatever the order
 * of the calls. Exit code runs outside the internal lock, in the thread that called resolve() or await().
 */
class SimpleBarrier<T> : Barrier<T> {
  private val lock = Any()
  private var value: T? = null
  private val subscribers = mutableListOf<BarrierExit<T>>()

  override fun await(code: BarrierExit<T>) {
    val resolvedValue = synchronized(lock) {
      value ?: run {
        subscribers.add(code)
        null
      }
    }
    resolvedValue?.let { code(it) }
  }

  fun resolve(value: T) {
    val exits = synchronized(lock) {
      this.value = value
      subscribers.toList()
    }
    exits.forEach { it(value) }
  }
}

/**
 * This barrier implementation has two phases. In the first phase entrance activities
 * register themselves in the barrier entrance. This phase is supposed to be synchronous,
 * that is, it runs in the same thread/coroutine where the barrier was created.
 * In the second phase the registered entrance activities complete (most likely asynchronously)
 * and notify about the completion using OnBarrierReached callback which they obtain
 * at the registration moment.
 * Once all registered entrance activities reach the barrier, it opens it's exit and
 * starts the exit activities.
 */
class TwoPhaseBarrierImpl<T>(private val name: String) : Barrier<T>, BarrierEntrance {
  constructor(name: String, value: T): this(name) {
    activate(value)
  }
  private var value: T? = null
  private val counter = AtomicInteger(0)
  private val exits = mutableListOf<BarrierExit<T>>()
  private val activities = mutableMapOf<String, OnBarrierReached>()

  val isActive: Boolean get() = value != null

  fun activate(exitValue: T) {
    if (value != null) {
      error("You can't activate the barrier twice. There is an existing value: $value")
    }
    value = exitValue
    if (counter.get() == 0) {
      callExits()
    }
  }

  override fun await(code: BarrierExit<T>) {
    if (isActive && counter.get() == 0) {
      code(value!!)
      return
    }
    exits.add(code)
  }

  override fun register(activity: String): OnBarrierReached {
    assert(!isActive) {
      "You need to register barrier activities before it is activated"
    }
    val onActivityCompleted = {
      if (counter.get() > 0) {
        BARRIER_LOGGER.debug("Barrier $name: activity completed=$activity")
        //println("Barrier reached: $activity")
        activities.remove(activity)
        tick()
      }
    }
    BARRIER_LOGGER.debug("Barrier $name: waiting for activity=$activity")
    //println("Barrier waiting: $activity")
    activities[activity] = onActivityCompleted
    counter.incrementAndGet()
    return onActivityCompleted
  }

  private fun tick() {
    if (counter.decrementAndGet() == 0) {
      callExits()
    }
  }

  private fun callExits() {
    BARRIER_LOGGER.debug("Barrier $name: reached.")
    val exitValue = value ?: error("No value was set for the barrier $name")
    exits.forEach { it(exitValue) }
  }
}

/**
 * TimeBarrier opens the exit and calls exit activities once per specified time interval, provided that there have been
 * any entrance activities in that interval.
 */
class TimerBarrier(intervalMillis: Long) : Barrier<Unit> {
  private val exits = mutableListOf<BarrierExit<Unit>>()
  private val timer = Executors.newSingleThreadScheduledExecutor().scheduleAtFixedRate(
    this::tick, intervalMillis, intervalMillis, TimeUnit.MILLISECONDS
  )
  private val counter = AtomicInteger(0)

  var isPaused: Boolean = false
    get() = field
    set(value) {
      field = value
      if (!value) {
        counter.set(0)
      }
    }

  override fun await(code: BarrierExit<Unit>) {
    exits.add(code)
  }

  fun inc() {
    counter.incrementAndGet()
  }

  private fun tick() {
    if (isPaused) {
      return
    }
    val value = counter.get()
    if (value > 0) {
      exits.forEach { it(Unit) }
      counter.compareAndSet(value, 0)
    }
  }
}

class ResolvedBarrier<T>(private val value: T) : Barrier<T> {
  override fun await(code: BarrierExit<T>) {
    code(value)
  }
}

private val BARRIER_LOGGER = GPLogger.create("App.Barrier")
