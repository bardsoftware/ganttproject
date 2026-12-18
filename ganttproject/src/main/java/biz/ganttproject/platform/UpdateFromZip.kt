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
import biz.ganttproject.app.Localizer
import biz.ganttproject.app.PropertySheetBuilder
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
import javafx.beans.property.SimpleBooleanProperty
import javafx.event.EventHandler
import javafx.scene.control.Label
import javafx.scene.layout.HBox
import javafx.scene.text.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.controlsfx.control.HyperlinkLabel
import kotlin.time.Duration.Companion.milliseconds
import org.eclipse.core.runtime.Platform as Eclipsito

/**
 * Encapsulates UI and logic of installing a minor update from a ZIP file.
 * This requires downloading a ZIP file and a PGP signature that is available from the download site.
 * The file must match the signature.
 * This class provides a text area and a file path input, and provides validation that checks the signature.
 */
class UpdateFromZip(private val model: UpdateDialogModel, private val localizer: Localizer) {
  private val paneTitle = localizer.formatText("zip.title")
  private val fileOption = ObservableFile("zip.file")
  private val signatureOption = ObservableString("zip.signature", validator = {sigValue ->
    fileOption.value?.let {file ->
      if (sigValue.isBlank()) throw ValidationException(localizer.formatText("zip.validation.signature.empty"))
      try {
        verifyFile(file, sigValue.byteInputStream())
        sigValue
      } catch (ex: Exception) {
        throw ValidationException(localizer.formatText("zip.validation.signature.mismatch"), ex)
      }
    } ?: ""// ?: throw ValidationException(localizer.formatText("zip.validation.file.empty"))
  })

  val propertySheet = PropertySheetBuilder(localizer).pane {
    file(fileOption) {
      editorStyles.add("zip-file-chooser")
      extensionFilters.add(FileExtensionFilter(localizer.formatText("filterzip"), listOf("*.zip")))
    }
    text(signatureOption) {
      isMultiline = true
      editorStyles.add("zip-signature")
    }
  }

  val title = Label(paneTitle).apply {
    styleClass.add("title")
  }
  val subtitle = HyperlinkLabel(localizer.formatText("zip.title.helpline")).also {
    it.styleClass.add("helpline")
    it.onAction = EventHandler { openInBrowser(MINOR_UPDATES_URL) }
  }
  private val errorLabel = Text().also {
    it.styleClass.addAll("alert-error")
    it.wrappingWidth = 400.0
  }
  private val errorPane = HBox().also {
    it.styleClass.addAll("alert-embedded-box")
    it.children.add(errorLabel)
  }

  private fun onError(it: String?) {
    if (it == null) {
      errorPane.isVisible = false
      if (!errorPane.styleClass.contains("noerror")) {
        errorPane.styleClass.add("noerror")
      }
      errorLabel.text = ""
    }
    else {
      errorLabel.text = it
      errorPane.isVisible = true
      errorPane.styleClass.remove("noerror")
    }
  }

  private fun setupValidation() {
    val updateDisable = {
      val disable = signatureOption.value.isNullOrEmpty() || false == fileOption.value?.exists() || propertySheet.validationErrors.isNotEmpty()
      disableApply.value = disable
      if (!disable) {
        model.state = ApplyAction.VALID_ZIP_SELECTED
      }
      if (propertySheet.validationErrors.isEmpty()) {
        onError(null)
      } else {
        onError(propertySheet.validationErrors.values.joinToString(separator = "\n"))
      }
      signatureOption.isWritable.value = fileOption.value?.exists() ?: false
    }
    signatureOption.addWatcher { updateDisable() }
    fileOption.addWatcher {
      signatureOption.value = ""
      updateDisable()
    }
    propertySheet.validationErrors.subscribe { updateDisable() }
    updateDisable()
  }

  // Shown in the dialog button pane while the update is being installed.
  internal val progressLabel = Label().also {
    it.styleClass.add("progress")
    it.isVisible = false
  }

  /**
   * Installs the update from the chosen ZIP file in the background, showing a progress label meanwhile.
   * On success, clears the input fields and switches the model to RESTART state.
   */
  internal fun installUpdate() {
    if (UpdateOptions.isUpdateForbidden) {
      onError("Installing updates is forbidden by the settings")
      return
    }
    val file = fileOption.value ?: run {
      onError(localizer.formatText("zip.validation.file.empty"))
      return
    }
    model.btnApplyDisabled.set(true)
    onError(null)
    progressLabel.text = localizer.formatText("zip.installProgress", file.name)
    progressLabel.isVisible = true
    launchFx {
      val result = withContext(Dispatchers.IO) {
        // An artificial delay, to let the user notice the progress label.
        delay(1000.milliseconds)
        runCatching {
          Eclipsito.getUpdater().installUpdate(file)?.join()
        }
      }
      progressLabel.isVisible = false
      result.onSuccess {
        fileOption.value = null
        signatureOption.value = ""
        model.state = ApplyAction.RESTART
      }.onFailure { ex ->
        LOG.error("Failed to install update from {}", file, exception = ex)
        onError(ex.getMeaningfulMessage())
        model.btnApplyDisabled.set(false)
      }
    }
  }

  val disableApply = SimpleBooleanProperty(false)

  val node by lazy {
    vbox {
      addClasses("update-from-zip")
      addStylesheets("/biz/ganttproject/platform/Update.css")
      add(title)
      add(subtitle)
      add(this@UpdateFromZip.propertySheet.node)
      add(errorPane)
      setupValidation()
    }
  }
}

private val LOG = createLogger("App.Update.Zip")
