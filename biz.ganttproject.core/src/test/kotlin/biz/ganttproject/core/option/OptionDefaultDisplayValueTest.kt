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
package biz.ganttproject.core.option

import com.nhaarman.mockitokotlin2.any
import com.nhaarman.mockitokotlin2.anyOrNull
import com.nhaarman.mockitokotlin2.doAnswer
import com.nhaarman.mockitokotlin2.mock
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Tests that the editors of the enumeration and file options show the value that the application uses while
 * the option has no value, and that showing it doesn't set the option value.
 */
class OptionDefaultDisplayValueTest {
  /**
   * Property pane builder that remembers the editor properties that the options create and the code that
   * the options register to run when the pane is disposed.
   */
  private class CapturingBuilder {
    var choice: ObservableChoice<*>? = null
    var file: ObservableFile? = null
    val disposers = mutableListOf<Runnable>()

    val builder: PropertyPaneBuilder = mock {
      on { dropdown<Any>(any(), anyOrNull()) } doAnswer { choice = it.getArgument(0); Unit }
      on { file(any(), anyOrNull()) } doAnswer { file = it.getArgument(0); Unit }
      on { onDispose(any()) } doAnswer { disposers.add(it.getArgument(0)); Unit }
    }

    fun dispose() = disposers.forEach { it.run() }
  }

  private fun enumOption(defaultDisplayValue: String? = null) =
    object : DefaultEnumerationOption<String>("enum", listOf("a", "b", "c")) {
      override fun getDefaultDisplayValue(): String? = defaultDisplayValue ?: super.getDefaultDisplayValue()
    }

  @Test
  fun `enumeration editor shows the first value by default when the option has no value`() {
    val option = enumOption()
    val pane = CapturingBuilder()
    option.visitPropertyPaneBuilder(pane.builder)

    assertEquals("a", pane.choice!!.value)
    assertNull(option.value)
  }

  @Test
  fun `enumeration editor shows the default display value when the option has no value`() {
    val option = enumOption(defaultDisplayValue = "b")
    val pane = CapturingBuilder()
    option.visitPropertyPaneBuilder(pane.builder)

    assertEquals("b", pane.choice!!.value)
    assertNull(option.value)
  }

  @Test
  fun `resetting the enumeration option to null shows the default and keeps the value null`() {
    val option = enumOption(defaultDisplayValue = "b")
    val pane = CapturingBuilder()
    option.visitPropertyPaneBuilder(pane.builder)

    option.value = "c"
    assertEquals("c", pane.choice!!.value)

    option.value = null
    assertEquals("b", pane.choice!!.value)
    // The editor shows the default, but it must not write it back into the option.
    assertNull(option.value)
  }

  @Test
  fun `choosing a value in the enumeration editor sets the option value`() {
    val option = enumOption(defaultDisplayValue = "b")
    val pane = CapturingBuilder()
    option.visitPropertyPaneBuilder(pane.builder)

    @Suppress("UNCHECKED_CAST")
    (pane.choice as ObservableChoice<String>).set("c", this)
    assertEquals("c", option.value)
  }

  @Test
  fun `enumeration editor is not updated after the pane is disposed`() {
    val option = enumOption(defaultDisplayValue = "b")
    val pane = CapturingBuilder()
    option.visitPropertyPaneBuilder(pane.builder)
    pane.dispose()

    option.value = "c"
    assertEquals("b", pane.choice!!.value)
  }

  private fun fileOption(defaultFile: File?) = DefaultFileOption("file").also { option ->
    defaultFile?.let { option.defaultFile = { it } }
  }

  @Test
  fun `file editor shows the default file when the option has no value`() {
    val defaultFile = File("/home/user/Documents")
    val option = fileOption(defaultFile)
    val pane = CapturingBuilder()
    option.visitPropertyPaneBuilder(pane.builder)

    assertEquals(defaultFile, pane.file!!.value)
    assertNull(option.value)
  }

  @Test
  fun `file editor is empty when the option has neither value nor default`() {
    val option = fileOption(null)
    val pane = CapturingBuilder()
    option.visitPropertyPaneBuilder(pane.builder)

    assertNull(pane.file!!.value)
    assertNull(option.value)
  }

  @Test
  fun `resetting the file option to an empty path shows the default and keeps the path empty`() {
    val defaultFile = File("/home/user/Documents")
    val option = fileOption(defaultFile)
    val pane = CapturingBuilder()
    option.visitPropertyPaneBuilder(pane.builder)

    option.value = "/tmp/projects"
    assertEquals(File("/tmp/projects"), pane.file!!.value)

    option.value = ""
    assertEquals(defaultFile, pane.file!!.value)
    // The editor shows the default, but it must not write it back into the option.
    assertEquals("", option.value)

    option.value = "/tmp/projects"
    option.value = null
    assertEquals(defaultFile, pane.file!!.value)
    assertNull(option.value)
  }

  @Test
  fun `choosing a file in the file editor sets the option value`() {
    val option = fileOption(File("/home/user/Documents"))
    val pane = CapturingBuilder()
    option.visitPropertyPaneBuilder(pane.builder)

    pane.file!!.set(File("/tmp/projects"), this)
    assertEquals(File("/tmp/projects").path, option.value)
  }
}
