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
package net.sourceforge.ganttproject.gui.options

import javafx.application.Platform
import net.sourceforge.ganttproject.io.CSVOptions
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

class ExportCsvOptionPageFxTest {
  companion object {
    @BeforeAll
    @JvmStatic
    fun startJavaFx() {
      try {
        Platform.startup {}
      } catch (ex: IllegalStateException) {
        // Already started by another test.
      }
      Platform.setImplicitExit(false)
    }
  }

  private fun runFx(code: () -> Unit) {
    val result = CompletableFuture<Unit>()
    Platform.runLater {
      try {
        code()
        result.complete(Unit)
      } catch (ex: Throwable) {
        result.completeExceptionally(ex)
      }
    }
    result.get(30, TimeUnit.SECONDS)
  }

  @Test fun `edits are written on commit only`() = runFx {
    val options = CSVOptions()
    val page = ExportCsvOptionPageFx(options)
    page.taskFields[0].toggle()
    page.resourceFields[1].toggle()
    page.quote.value = "'"
    page.delimiter.value = page.delimiter.allValues.first { it.value == ";" }

    assertTrue(options.taskOptions.values.all { it.value })
    assertTrue(options.resourceOptions.values.all { it.value })
    assertEquals("\"", options.sSeparatedTextChar)
    assertEquals(",", options.sSeparatedChar)

    page.commit()
    assertEquals(listOf(options.taskOptions.values.first()), options.taskOptions.values.filter { !it.value })
    assertEquals(listOf(options.resourceOptions.values.elementAt(1)), options.resourceOptions.values.filter { !it.value })
    assertEquals("'", options.sSeparatedTextChar)
    assertEquals(";", options.sSeparatedChar)
    assertFalse(options.bFixedSize)
  }

  @Test fun `fixed width keeps a valid delimiter`() = runFx {
    val options = CSVOptions()
    ExportCsvOptionPageFx(options).let { page ->
      page.delimiter.value = page.delimiter.allValues.first { it.value == null }
      page.commit()
    }
    assertTrue(options.bFixedSize)
    assertEquals(",", options.sSeparatedChar)
    assertEquals(null, ExportCsvOptionPageFx(options).delimiter.value.value)
  }

  @Test fun `unknown delimiter is preserved`() = runFx {
    val options = CSVOptions().also { it.sSeparatedChar = "|" }
    ExportCsvOptionPageFx(options).commit()
    assertEquals("|", options.sSeparatedChar)
    assertFalse(options.bFixedSize)
  }
}
