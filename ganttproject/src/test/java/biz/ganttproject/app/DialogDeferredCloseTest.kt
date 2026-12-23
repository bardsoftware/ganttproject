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
package biz.ganttproject.app

import javafx.application.Platform
import javafx.event.ActionEvent
import javafx.event.EventHandler
import javafx.scene.control.Button
import javafx.scene.control.ButtonType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.javafx.JavaFx
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test

/**
 * A dialog button must not close the dialog window synchronously inside the dispatch of the
 * event that fired it. When the default button is fired with the Enter key, the JavaFX GTK
 * port may free the native window context while it is still delivering key events to it
 * (JDK-8301219), which crashes the JVM. DialogControllerFx therefore re-posts button actions
 * to the next pulse, and these tests pin that behavior down.
 */
class DialogDeferredCloseTest {
  companion object {
    @BeforeAll
    @JvmStatic
    fun startJavaFx() {
      try {
        Platform.startup {}
      } catch (ex: IllegalStateException) {
        // Already started by another test.
      }
      // These tests show and close windows; keep the toolkit alive when the last one closes.
      Platform.setImplicitExit(false)
    }
  }

  @Test
  fun `firing a button runs its action and closes the dialog only on the next pulse`() = runBlocking {
    var actionCount = 0
    val dialog = withContext(Dispatchers.JavaFx) {
      dialogFxBuild { controller ->
        controller.setupButton(ButtonType.OK) { btn ->
          btn.onAction = EventHandler { actionCount++ }
        }
      }.also { it.show() }
    }
    withContext(Dispatchers.JavaFx) {
      val button = dialog.dialogPane.lookupButton(ButtonType.OK) as Button
      button.fire()
      assertEquals(0, actionCount,
        "the action must not run inside the event dispatch that fired the button")
      assertTrue(dialog.isShowing,
        "the dialog must not be closed inside the event dispatch that fired the button")
    }
    // The next task on the FX thread runs after the re-posted action.
    withContext(Dispatchers.JavaFx) {
      assertEquals(1, actionCount, "the re-posted action should have run exactly once")
      assertFalse(dialog.isShowing, "the dialog should be closed by the OK button")
    }
  }

  @Test
  fun `two fires before the next pulse run the action only once`() = runBlocking {
    var actionCount = 0
    val dialog = withContext(Dispatchers.JavaFx) {
      dialogFxBuild { controller ->
        controller.setupButton(ButtonType.OK) { btn ->
          btn.onAction = EventHandler { actionCount++ }
        }
      }.also { it.show() }
    }
    withContext(Dispatchers.JavaFx) {
      val button = dialog.dialogPane.lookupButton(ButtonType.OK) as Button
      button.fire()
      button.fire()
    }
    withContext(Dispatchers.JavaFx) {
      assertEquals(1, actionCount,
        "the second fire is stale once the first one has closed the dialog")
      assertFalse(dialog.isShowing)
    }
  }

  @Test
  fun `a filter that consumes the action event keeps its synchronous behavior`() = runBlocking {
    var filterCount = 0
    var actionCount = 0
    val dialog = withContext(Dispatchers.JavaFx) {
      dialogFxBuild { controller ->
        controller.setupButton(ButtonType.OK) { btn ->
          btn.onAction = EventHandler { actionCount++ }
          btn.addEventFilter(ActionEvent.ACTION) { evt ->
            evt.consume()
            filterCount++
          }
        }
      }.also { it.show() }
    }
    withContext(Dispatchers.JavaFx) {
      (dialog.dialogPane.lookupButton(ButtonType.OK) as Button).fire()
      assertEquals(1, filterCount, "the consuming filter should run synchronously")
      assertEquals(0, actionCount, "the consumed event should not reach the action handler")
    }
    withContext(Dispatchers.JavaFx) {
      assertEquals(1, filterCount, "the consumed event should not be re-posted")
      assertEquals(0, actionCount)
      assertTrue(dialog.isShowing, "a consumed event does not close the dialog")
      dialog.hide()
    }
  }
}
