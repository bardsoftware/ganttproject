/*
 * Copyright 2026 BarD Software s.r.o., Dmitry Barashev.
 *
 * This file is part of GanttProject, an opensource project management tool.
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
package biz.ganttproject.core.option

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.lang.reflect.Proxy

/**
 * Tests adding and removing the option listeners and watchers, and removing the listeners that the option editors
 * add to the options when the property pane is disposed.
 */
class OptionListenersTest {
  @Test
  fun `removed listener is not called`() {
    val option = DefaultStringOption("option")
    val calls = mutableListOf<String?>()
    val remover = option.addChangeValueListener { calls.add(it.newValue as String?) }

    option.value = "foo"
    remover.run()
    option.value = "bar"

    assertEquals(listOf("foo"), calls)
  }

  @Test
  fun `listener added after removing another one is called`() {
    // The listeners are ordered by their ordinal numbers. A new listener used to get an ordinal equal to the number
    // of listeners, which after a removal was the ordinal of an existing listener, and the new one was dropped.
    val option = DefaultStringOption("option")
    val calls = mutableListOf<String>()
    val removeA = option.addChangeValueListener { calls.add("A") }
    option.addChangeValueListener { calls.add("B") }
    removeA.run()
    option.addChangeValueListener { calls.add("C") }

    option.value = "foo"

    assertEquals(listOf("B", "C"), calls)
  }

  @Test
  fun `listener can remove itself while it is being fired`() {
    val option = DefaultStringOption("option")
    val calls = mutableListOf<String>()
    lateinit var removeA: Runnable
    removeA = option.addChangeValueListener {
      calls.add("A")
      removeA.run()
    }
    option.addChangeValueListener { calls.add("B") }

    option.value = "foo"
    option.value = "bar"

    assertEquals(listOf("A", "B", "B"), calls)
  }

  @Test
  fun `removed watcher is not called`() {
    val observable = ObservableString("observable", "")
    val calls = mutableListOf<String?>()
    val remover = observable.registerWatcher { calls.add(it.newValue) }

    observable.value = "foo"
    remover.run()
    observable.value = "bar"

    assertEquals(listOf<String?>("foo"), calls)
  }

  @Test
  fun `watcher can remove itself while it is being fired`() {
    val observable = ObservableString("observable", "")
    val calls = mutableListOf<String>()
    lateinit var removeA: Runnable
    removeA = observable.registerWatcher {
      calls.add("A")
      removeA.run()
    }
    observable.addWatcher { calls.add("B") }

    observable.value = "foo"
    observable.value = "bar"

    assertEquals(listOf("A", "B", "B"), calls)
  }

  @Test
  fun `string option editor stops following the option when the pane is disposed`() {
    val option = DefaultStringOption("option", "")
    val pane = RecordingPaneBuilder()
    option.visitPropertyPaneBuilder(pane.builder)
    val editorProperty = pane.properties.single() as ObservableString

    option.value = "foo"
    assertEquals("foo", editorProperty.value)

    pane.dispose()
    option.value = "bar"
    assertEquals("foo", editorProperty.value)
  }

  @Test
  fun `file option editor stops following the option writable state when the pane is disposed`() {
    val option = DefaultFileOption("option")
    val pane = RecordingPaneBuilder()
    option.visitPropertyPaneBuilder(pane.builder)
    val editorProperty = pane.properties.single() as ObservableFile

    option.setWritable(false)
    assertFalse(editorProperty.isWritable.value)

    pane.dispose()
    option.setWritable(true)
    option.value = File("foo").path
    assertFalse(editorProperty.isWritable.value)
    assertEquals(null, editorProperty.value)
  }

  @Test
  fun `editor still follows the option if another pane is disposed`() {
    val option = DefaultStringOption("option", "")
    val pane1 = RecordingPaneBuilder()
    val pane2 = RecordingPaneBuilder()
    option.visitPropertyPaneBuilder(pane1.builder)
    option.visitPropertyPaneBuilder(pane2.builder)

    pane1.dispose()
    option.value = "foo"

    assertEquals("", (pane1.properties.single() as ObservableString).value)
    assertEquals("foo", (pane2.properties.single() as ObservableString).value)
    assertTrue(pane1.disposers.isEmpty())
  }
}

/**
 * Property pane builder that records the observable properties it is asked to edit and the code registered with
 * [PropertyPaneBuilder.onDispose].
 */
private class RecordingPaneBuilder {
  val properties = mutableListOf<ObservableProperty<*>>()
  val disposers = mutableListOf<Runnable>()

  val builder = Proxy.newProxyInstance(
    PropertyPaneBuilder::class.java.classLoader, arrayOf(PropertyPaneBuilder::class.java)
  ) { _, method, args ->
    when (method.name) {
      "onDispose" -> disposers.add(args[0] as Runnable)
      else -> args?.filterIsInstance<ObservableProperty<*>>()?.let(properties::addAll)
    }
    null
  } as PropertyPaneBuilder

  fun dispose() {
    disposers.forEach { it.run() }
    disposers.clear()
  }
}
