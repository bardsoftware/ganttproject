/*
GanttProject is an opensource project management tool.
Copyright (C) 2022 Dmitry Barashev, GanttProject Team

This program is free software; you can redistribute it and/or
modify it under the terms of the GNU General Public License
as published by the Free Software Foundation; either version 3
of the License, or (at your option) any later version.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU General Public License for more details.

You should have received a copy of the GNU General Public License
along with this program; if not, write to the Free Software
Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301, USA.
 */

package biz.ganttproject.core.option

import biz.ganttproject.core.chart.render.Style
import biz.ganttproject.core.chart.render.Style.Color
import com.github.michaelbull.result.Ok
import com.github.michaelbull.result.Result
import com.github.michaelbull.result.map
import com.github.michaelbull.result.mapError
import javafx.util.StringConverter
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList

data class Completion(val posStart: Int, val posEnd: Int, val text: String, val displayText: String = text)

interface GPObservable<T> {
  var value: T

  /**
   * Adds the watcher and returns the code that removes it.
   */
  fun registerWatcher(watcher: ObservableWatcher<T>): Runnable

  /**
   * Left for compatibility.
   */
  fun addWatcher(watcher: ObservableWatcher<T>) { registerWatcher(watcher) }
}

typealias ObservableWatcher<T> = (ObservableEvent<T>) -> Unit
typealias ObservablePropertyValidator<T> = (ObservableEvent<T>)-> Result<T, String>
data class ObservableEvent<T>(val oldValue: T, val newValue: T, val trigger: Any?)

class ObservableImpl<T>(initValue: T): GPObservable<T> {
  // Watchers may be added and removed on one thread while the changes are fired on another one, and a watcher may
  // remove itself while it is being fired, so we iterate over a snapshot of the list.
  private val watchers = CopyOnWriteArrayList<ObservableWatcher<T>>()
  var mutableValue: T = initValue
  fun set(newValue: T, trigger: Any? = null) {
    val oldValue = mutableValue
    mutableValue = newValue
    if (oldValue != newValue) {
      firePropertyChanged(oldValue, newValue, trigger)
    }
  }

  override var value: T
    get() = mutableValue
    set(value) {set(value, null)}

  override fun registerWatcher(watcher: ObservableWatcher<T>): Runnable {
    watchers.add(watcher)
    return Runnable { watchers.remove(watcher) }
  }

  private fun firePropertyChanged(oldValue: T, newValue: T, trigger: Any?) {
    val evt = ObservableEvent(oldValue, newValue, trigger)
    watchers.forEach { it(evt) }
  }

}

sealed class ObservableProperty<T>(
  val id: String,
  val initValue: T,
  private val delegate: ObservableImpl<T> = ObservableImpl(initValue))
  : GPObservable<T> by delegate {
  private val _isWritable = ObservableImpl( true)
  val isWritable: GPObservable<Boolean> get() = _isWritable

  open fun set(newValue: T, trigger: Any? = null) {
    this.delegate.set(newValue, trigger)
  }
  fun setWritable(value: Boolean) {
    _isWritable.set(value)
  }

  fun ifChanged(code: (T)->Unit) {
    if (initValue != value) {
      code(value)
    }
  }

  companion object {
    fun whenAnyChanged(vararg options: ObservableProperty<*>, code: ()->Unit) {
      var anyChanges = false
      options.takeWhile {
        it.ifChanged { anyChanges = true }
        !anyChanges
      }
      if (anyChanges) {
        code()
      }
    }
  }
}

class ObservableString(
  id: String, initValue: String? = null,
  val validator: ValueValidator<String> = voidValidator,
  val isScreened: Boolean = false)
  : ObservableProperty<String?>(id, initValue) {

    var completions: (String, Int) -> List<Completion> = { _, _ -> emptyList() }
}

class ObservableBoolean(id: String, initValue: Boolean = false)
  : ObservableProperty<Boolean>(id,initValue)

class ObservableEnum<E : Enum<E>>(id: String, initValue: E, val allValues: List<E>)
  : ObservableProperty<E>(id,initValue) {
  constructor(id: String, initValue: E, allValues: Array<E>) : this(id, initValue, allValues.toList())
}

class ObservableChoice<T>(id: String, initValue: T, val allValues: List<T>, val converter: StringConverter<T>)
  : ObservableProperty<T>(id, initValue)

class ObservableFile(id: String, initValue: File? = null)
  : ObservableProperty<File?>(id, initValue)

class ObservableFiles(id: String, initValue: List<File> = emptyList())
  : ObservableProperty<List<File>>(id, initValue)

class ObservableObject<T>(id: String = "", initValue: T?)
  : ObservableProperty<T?>(id, initValue)

class ObservableDate(id: String, initValue: LocalDate? = null,
                     val validator: ObservablePropertyValidator<LocalDate?> = { evt -> Ok(evt.newValue) })
  : ObservableProperty<LocalDate?>(id, initValue) {
  override fun set(newValue: LocalDate?, trigger: Any?) {
    val evt = ObservableEvent(this.value, newValue, trigger)
    validator.invoke(evt).map {
      super.set(newValue, trigger)
    }.mapError {
      throw ValidationException(it)
    }
  }
}

/**
 * Property with a font, that is, a font family and a font size.
 *
 * @param families the font families available for choosing.
 * @param sizeLabels the localized labels of the font sizes.
 */
class ObservableFont(
  id: String, initValue: FontSpec?,
  val families: List<String>,
  val sizeLabels: Map<FontSpec.Size, String> = emptyMap()
) : ObservableProperty<FontSpec?>(id, initValue)

class ObservableColor(id: String, initValue: Style.Color? = null) : ObservableProperty<Color?>(id, initValue)

open class ObservableNumeric<T: Number>(id: String, initValue: T, val validator: ValueValidator<T>) : ObservableProperty<T>(id, initValue)
class ObservableInt(id: String, initValue: Int) : ObservableNumeric<Int>(id, initValue, integerValidator)
class ObservableMoney(id: String, initValue: BigDecimal) : ObservableProperty<BigDecimal>(id, initValue)
class ObservableDouble(id: String, initValue: Double) : ObservableProperty<Double>(id, initValue)
