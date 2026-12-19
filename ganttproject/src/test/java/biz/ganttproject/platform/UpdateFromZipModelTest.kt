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
package biz.ganttproject.platform

import biz.ganttproject.app.DummyLocalizer
import biz.ganttproject.app.ErrorPane
import biz.ganttproject.core.option.ValidationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.javafx.JavaFx
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.time.Duration.Companion.seconds

class UpdateFromZipModelTest {
  @TempDir
  lateinit var tempDir: File

  private val zipFile by lazy { File(tempDir, "update.zip").also { it.writeText("not really a zip") } }

  private fun createModel(installer: (File) -> Unit = {}) =
    UpdateFromZipModel(DummyLocalizer, installer).also { it.start() }

  // Runs the signature validator the way the property sheet does, and passes its result to the model.
  private fun UpdateFromZipModel.validateSignature() {
    val errors = try {
      signatureOption.validator.parse(signatureOption.value ?: "")
      emptyList()
    } catch (ex: ValidationException) {
      listOf(ex.message ?: "")
    }
    setValidationErrors(errors)
  }

  // Makes a model in READY state. The signature can't be verified in tests, so we pretend that it matches.
  private fun createReadyModel(installer: (File) -> Unit = {}) = createModel(installer).also {
    it.fileOption.value = zipFile
    it.signatureOption.value = "signature"
    it.setValidationErrors(emptyList())
    assertEquals(UpdateFromZipState.READY, it.state)
  }

  // Installs the update on the FX thread and waits until the model leaves the UPDATING state.
  private fun UpdateFromZipModel.installAndWait() = runBlocking {
    val finished = CompletableDeferred<UpdateFromZipState>()
    stateProperty.subscribe { _, newState ->
      if (newState != UpdateFromZipState.UPDATING) finished.complete(newState)
    }
    withContext(Dispatchers.JavaFx) {
      installUpdate()
      assertEquals(UpdateFromZipState.UPDATING, state)
      assertNotNull(progressText.value)
    }
    withTimeout(10.seconds) { finished.await() }
    // The state changes in the middle of the FX code that completes the install. Let that code finish.
    withContext(Dispatchers.JavaFx) {}
  }

  @Test
  fun `initially only the file input is enabled`() {
    val model = createModel()
    assertEquals(UpdateFromZipState.AWAIT_FILE, model.state)
    assertTrue(model.fileOption.isWritable.value)
    assertFalse(model.signatureOption.isWritable.value)
    assertTrue(model.isApplyDisabled)
    assertFalse(model.isToggleSourceDisabled)
    assertNull(model.message.value)
  }

  @Test
  fun `a file which does not exist is not accepted`() {
    val model = createModel()
    model.fileOption.value = File(tempDir, "missing.zip")
    assertEquals(UpdateFromZipState.AWAIT_FILE, model.state)
    assertFalse(model.signatureOption.isWritable.value)
  }

  @Test
  fun `choosing a file enables the signature input`() {
    val model = createModel()
    model.fileOption.value = zipFile
    assertEquals(UpdateFromZipState.AWAIT_SIGNATURE, model.state)
    assertTrue(model.signatureOption.isWritable.value)
    assertTrue(model.isApplyDisabled)
  }

  @Test
  fun `empty signature is reported as a warning`() {
    val model = createModel()
    model.fileOption.value = zipFile
    model.validateSignature()

    assertEquals(UpdateFromZipState.AWAIT_SIGNATURE, model.state)
    assertEquals(
      UpdateFromZipMessage(DummyLocalizer.formatText("zip.validation.signature.empty"), ErrorPane.MessageType.WARNING),
      model.message.value
    )
  }

  @Test
  fun `signature which does not match the file is reported as an error`() {
    val model = createModel()
    model.fileOption.value = zipFile
    model.signatureOption.value = "garbage"
    model.validateSignature()

    assertEquals(UpdateFromZipState.AWAIT_SIGNATURE, model.state)
    assertEquals(
      UpdateFromZipMessage(DummyLocalizer.formatText("zip.validation.signature.mismatch"), ErrorPane.MessageType.ERROR),
      model.message.value
    )
    assertTrue(model.isApplyDisabled)
  }

  @Test
  fun `file and valid signature make the update ready to install`() {
    val model = createReadyModel()
    assertFalse(model.isApplyDisabled)
    assertNull(model.message.value)
    assertTrue(model.fileOption.isWritable.value)
    assertTrue(model.signatureOption.isWritable.value)
  }

  @Test
  fun `choosing another file clears the signature`() {
    val model = createReadyModel()
    model.fileOption.value = File(tempDir, "another.zip").also { it.writeText("another") }
    assertEquals("", model.signatureOption.value)
    assertEquals(UpdateFromZipState.AWAIT_SIGNATURE, model.state)
  }

  @Test
  fun `install does nothing until the update is ready`() {
    var installed = false
    val model = createModel { installed = true }
    model.fileOption.value = zipFile
    model.installUpdate()

    assertEquals(UpdateFromZipState.AWAIT_SIGNATURE, model.state)
    assertFalse(installed)
  }

  @Test
  fun `successful install disables the inputs and clears them`() {
    var installedFile: File? = null
    val model = createReadyModel { installedFile = it }
    model.installAndWait()

    assertEquals(UpdateFromZipState.DONE, model.state)
    assertEquals(zipFile, installedFile)
    assertNull(model.fileOption.value)
    assertEquals("", model.signatureOption.value)
    assertFalse(model.fileOption.isWritable.value)
    assertFalse(model.signatureOption.isWritable.value)
    assertNull(model.progressText.value)
    assertNull(model.message.value)
    assertTrue(model.isApplyDisabled)
  }

  @Test
  fun `validation errors are ignored after the update is installed`() {
    val model = createReadyModel()
    model.installAndWait()
    model.setValidationErrors(listOf("some error"))

    assertEquals(UpdateFromZipState.DONE, model.state)
    assertNull(model.message.value)
  }

  @Test
  fun `failed install shows the error and lets the user retry`() {
    val model = createReadyModel { throw RuntimeException("disk is full") }
    model.installAndWait()

    assertEquals(UpdateFromZipState.READY, model.state)
    assertEquals(UpdateFromZipMessage("disk is full", ErrorPane.MessageType.ERROR), model.message.value)
    assertEquals(zipFile, model.fileOption.value)
    assertNull(model.progressText.value)
    assertTrue(model.fileOption.isWritable.value)
    assertTrue(model.signatureOption.isWritable.value)
  }

  @Test
  fun `install is refused when updates are forbidden`() {
    var installed = false
    val model = createReadyModel { installed = true }
    UpdateOptions.forbiddenOption.value = true
    try {
      model.installUpdate()
    } finally {
      UpdateOptions.forbiddenOption.value = false
    }

    assertFalse(installed)
    assertEquals(UpdateFromZipState.READY, model.state)
    assertEquals(ErrorPane.MessageType.ERROR, model.message.value?.type)
  }
}
