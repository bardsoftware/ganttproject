/*
 * Copyright 2024 BarD Software s.r.o., Dmitry Barashev.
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
package biz.ganttproject.platform

import biz.ganttproject.FXUtil.launchFx
import biz.ganttproject.app.ErrorPane
import biz.ganttproject.app.Localizer
import biz.ganttproject.app.PropertySheetBuilder
import biz.ganttproject.app.RootLocalizer
import biz.ganttproject.core.option.FileExtensionFilter
import biz.ganttproject.core.option.ObservableFile
import biz.ganttproject.core.option.ObservableString
import biz.ganttproject.core.option.ValidationException
import biz.ganttproject.createLogger
import biz.ganttproject.lib.fx.openInBrowser
import biz.ganttproject.lib.fx.vbox
import biz.ganttproject.platform.PgpUtil.verifyFile
import com.github.michaelbull.result.onFailure
import com.github.michaelbull.result.onSuccess
import com.github.michaelbull.result.runCatching
import javafx.beans.property.ReadOnlyObjectProperty
import javafx.beans.property.SimpleObjectProperty
import javafx.beans.property.SimpleStringProperty
import javafx.event.EventHandler
import javafx.scene.control.Label
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.controlsfx.control.HyperlinkLabel
import java.io.File
import kotlin.time.Duration.Companion.milliseconds
import org.eclipse.core.runtime.Platform as Eclipsito

/**
 * Encapsulates UI of installing a minor update from a ZIP file.
 * This requires downloading a ZIP file and a PGP signature that is available from the download site.
 * The file must match the signature.
 * This class provides a text area and a file path input. The state of the inputs and the logic of validating and
 * installing the update are in UpdateFromZipModel.
 */
class UpdateFromZip(private val model: UpdateDialogModel, private val localizer: Localizer) {
  private val zipModel = UpdateFromZipModel(localizer)
  private val paneTitle = localizer.formatText("zip.title")

  // Shown in the editor column of the property sheet, below the signature field.
  private val errorPane = ErrorPane().also {
    it.boxStyleClass = "alert-embedded-box"
    it.labelStyleClass = "alert-error"
  }

  val propertySheet = PropertySheetBuilder(localizer).pane {
    file(zipModel.fileOption) {
      editorStyles.add("zip-file-chooser")
      extensionFilters.add(FileExtensionFilter(localizer.formatText("filterzip"), listOf("*.zip")))
    }
    text(zipModel.signatureOption) {
      isMultiline = true
      editorStyles.add("zip-signature")
    }
    // An empty label puts the message into the editor column, left-aligned with the fields.
    custom(errorPane.fxNode, "")
  }

  val title = Label(paneTitle).apply {
    styleClass.add("title")
  }
  val subtitle = HyperlinkLabel(localizer.formatText("zip.title.helpline")).also {
    it.styleClass.add("helpline")
    it.onAction = EventHandler { openInBrowser(MINOR_UPDATES_URL) }
  }
  // Shown in the dialog button pane while the update is being installed.
  internal val progressLabel = Label().also {
    it.styleClass.add("progress")
    it.isVisible = false
  }

  private fun setupValidation() {
    propertySheet.validationErrors.subscribe {
      zipModel.setValidationErrors(propertySheet.validationErrors.values.toList())
    }
    zipModel.message.subscribe { msg ->
      errorPane.clear()
      msg?.let { errorPane.message(it.text, it.type) }
    }
    zipModel.progressText.subscribe { text ->
      progressLabel.text = text ?: ""
      progressLabel.isVisible = text?.isNotBlank() ?: false
    }
    zipModel.stateProperty.subscribe { _, newState ->
      if (newState == UpdateFromZipState.DONE) {
        model.state = ApplyAction.RESTART
      }
      syncDialogButtons()
    }
    model.stateProperty.subscribe { _ -> syncDialogButtons() }
    // The editors already exist, so the initial state is reflected in their enabled/disabled status.
    zipModel.start()
    syncDialogButtons()
  }

  // The dialog buttons are shared with the other update source, so we drive them only while this one is shown.
  private fun syncDialogButtons() {
    if (model.state == ApplyAction.INSTALL_FROM_ZIP) {
      model.btnApplyDisabled.set(zipModel.isApplyDisabled)
      model.btnToggleSourceDisabled.set(zipModel.isToggleSourceDisabled)
    }
  }

  /**
   * Installs the update from the chosen ZIP file in the background.
   */
  internal fun installUpdate() = zipModel.installUpdate()

  val node by lazy {
    vbox {
      addClasses("update-from-zip")
      addStylesheets("/biz/ganttproject/platform/Update.css")
      add(title)
      add(subtitle)
      add(this@UpdateFromZip.propertySheet.node)
      setupValidation()
    }
  }
}

internal enum class UpdateFromZipState {
  // No file is chosen, or the chosen file does not exist. Only the file input is enabled.
  AWAIT_FILE,
  // A file is chosen, but the signature is empty or doesn't match the file. Both inputs are enabled, applying is not.
  AWAIT_SIGNATURE,
  // The file and the matching signature are provided: the update can be installed.
  READY,
  // The update is being installed. Everything is disabled and the progress is shown.
  UPDATING,
  // The update has been installed, and the application needs to be restarted. Everything is disabled.
  DONE
}

internal data class UpdateFromZipMessage(
  val text: String, val type: ErrorPane.MessageType = ErrorPane.MessageType.ERROR
)

/**
 * Logic of installing a minor update from a ZIP file: the input values, their validation and the transitions between
 * the states of the process.
 */
internal class UpdateFromZipModel(
  private val localizer: Localizer,
  private val installer: (File) -> Unit = { file -> Eclipsito.getUpdater().installUpdate(file).join() }
) {
  val fileOption = ObservableFile("zip.file")
  val signatureOption = ObservableString("zip.signature", validator = {sigValue ->
    fileOption.value?.let {file ->
      if (sigValue.isBlank()) throw ValidationException(localizer.formatText("zip.validation.signature.empty"))
      try {
        verifyFile(file, sigValue.byteInputStream())
        sigValue
      } catch (ex: Exception) {
        throw ValidationException(localizer.formatText("zip.validation.signature.mismatch"), ex)
      }
    } ?: ""
  })

  private val _stateProperty = SimpleObjectProperty(UpdateFromZipState.AWAIT_FILE)
  val stateProperty: ReadOnlyObjectProperty<UpdateFromZipState> get() = _stateProperty
  val state: UpdateFromZipState get() = _stateProperty.value

  // Message to show, or null if there is nothing to show.
  val message = SimpleObjectProperty<UpdateFromZipMessage?>(null)
  // Text of the progress label, or null if the progress label must be hidden.
  val progressText = SimpleStringProperty(null)

  val isApplyDisabled get() = state != UpdateFromZipState.READY
  val isToggleSourceDisabled get() = state == UpdateFromZipState.UPDATING

  private var validationErrors: List<String> = emptyList()

  init {
    fileOption.addWatcher {
      signatureOption.value = ""
      onInputChanged()
    }
    signatureOption.addWatcher {
      onInputChanged()
    }
  }

  private fun onInputChanged() {
    if (state == UpdateFromZipState.UPDATING || state == UpdateFromZipState.DONE) {
      return
    }
    setState(stateFromInputs())
  }

  /**
   * Applies the initial state to the inputs. Call it when the editors of the inputs are created.
   */
  fun start() {
    setState(UpdateFromZipState.AWAIT_FILE)
  }

  internal fun setValidationErrors(errors: List<String>) {
    if (state == UpdateFromZipState.UPDATING || state == UpdateFromZipState.DONE) {
      return
    }
    validationErrors = errors
    setState(stateFromInputs())
  }

  private fun stateFromInputs() = when {
    fileOption.value?.exists() != true -> UpdateFromZipState.AWAIT_FILE
    signatureOption.value.isNullOrBlank() || validationErrors.isNotEmpty() -> UpdateFromZipState.AWAIT_SIGNATURE
    else -> UpdateFromZipState.READY
  }

  private fun setState(newState: UpdateFromZipState) {
    message.set(validationErrors.takeIf { it.isNotEmpty() }?.let { errors ->
      // An empty signature is not a mistake yet: the user just needs to paste it.
      val type = if (signatureOption.value.isNullOrBlank()) ErrorPane.MessageType.WARNING else ErrorPane.MessageType.ERROR
      UpdateFromZipMessage(errors.joinToString(separator = "\n"), type)
    })
    when (newState) {
      UpdateFromZipState.AWAIT_FILE -> {
        fileOption.setWritable(true)
        signatureOption.setWritable(false)
      }
      UpdateFromZipState.AWAIT_SIGNATURE, UpdateFromZipState.READY -> {
        fileOption.setWritable(true)
        signatureOption.setWritable(true)
      }
      UpdateFromZipState.UPDATING, UpdateFromZipState.DONE -> {
        fileOption.setWritable(false)
        signatureOption.setWritable(false)
      }
    }
    _stateProperty.value = newState
  }

  /**
   * Installs the update from the chosen ZIP file in the background, showing the progress meanwhile.
   * On success, clears the input fields and switches to DONE state. On failure, shows the error and returns to the
   * state defined by the inputs.
   */
  fun installUpdate() {
    if (UpdateOptions.isUpdateForbidden) {
      message.set(UpdateFromZipMessage(RootLocalizer.formatText("platform.update.forbidden")))
      return
    }
    if (state != UpdateFromZipState.READY) {
      return
    }
    val file = fileOption.value ?: run {
      message.set(UpdateFromZipMessage(localizer.formatText("zip.validation.file.empty")))
      return
    }
    message.set(null)
    progressText.set(localizer.formatText("zip.installProgress", file.name))
    setState(UpdateFromZipState.UPDATING)
    launchFx {
      val result = withContext(Dispatchers.IO) {
        // An artificial delay, to let the user notice the progress label.
        delay(1000.milliseconds)
        runCatching {
          installer(file)
        }
      }
      progressText.set(null)
      result.onSuccess {
        setState(UpdateFromZipState.DONE)
        LOG.debug("Installed update from {}", file)
        fileOption.value = null
        signatureOption.value = ""
      }.onFailure { ex ->
        LOG.error("Failed to install update from {}", file, exception = ex)
        setState(stateFromInputs())
        message.set(UpdateFromZipMessage(ex.getMeaningfulMessage()))
      }
    }
  }
}

private val LOG = createLogger("App.Update.Zip")
