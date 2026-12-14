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
package biz.ganttproject.app

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DisposerTest {
  @Test
  fun `runs the collected code in the order it was added`() {
    val calls = mutableListOf<String>()
    val disposer = Disposer()
    disposer.add { calls.add("A") }
    disposer.add { calls.add("B") }

    disposer.dispose()

    assertEquals(listOf("A", "B"), calls)
  }

  @Test
  fun `forgets the code after running it and collects new code`() {
    val calls = mutableListOf<String>()
    val disposer = Disposer()
    disposer.add { calls.add("A") }
    disposer.dispose()
    disposer.dispose()

    disposer.add { calls.add("B") }
    disposer.dispose()

    assertEquals(listOf("A", "B"), calls)
  }

  @Test
  fun `runs the rest of the code if some code throws an exception`() {
    val calls = mutableListOf<String>()
    val disposer = Disposer()
    disposer.add { calls.add("A") }
    disposer.add { throw IllegalStateException("Failure in a disposer, expected in this test") }
    disposer.add { calls.add("C") }

    disposer.dispose()
    disposer.dispose()

    assertEquals(listOf("A", "C"), calls)
  }

  @Test
  fun `code added while disposing runs on the next dispose`() {
    val calls = mutableListOf<String>()
    val disposer = Disposer()
    disposer.add {
      calls.add("A")
      disposer.add { calls.add("B") }
    }

    disposer.dispose()
    assertEquals(listOf("A"), calls)

    disposer.dispose()
    assertEquals(listOf("A", "B"), calls)
  }

  @Test
  fun `property pane builder runs the code registered with onDispose`() {
    val calls = mutableListOf<String>()
    val paneBuilder = PropertyPaneBuilderImpl(DummyLocalizer, PropertyPane())
    paneBuilder.onDispose { calls.add("A") }
    paneBuilder.onDispose { throw IllegalStateException("Failure in a disposer, expected in this test") }
    paneBuilder.onDispose { calls.add("C") }

    paneBuilder.dispose()
    paneBuilder.dispose()

    assertEquals(listOf("A", "C"), calls)
  }
}
