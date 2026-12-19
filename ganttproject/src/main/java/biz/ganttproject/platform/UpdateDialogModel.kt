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
import biz.ganttproject.app.RootLocalizer
import biz.ganttproject.core.option.DefaultBooleanOption
import biz.ganttproject.core.option.DefaultStringOption
import biz.ganttproject.core.option.GPOptionGroup
import biz.ganttproject.core.option.ObservableString
import biz.ganttproject.createLogger
import biz.ganttproject.lib.fx.openInBrowser
import biz.ganttproject.platform.PgpUtil.verifyFile
import com.bardsoftware.eclipsito.update.UpdateMetadata
import com.github.michaelbull.result.Result
import com.github.michaelbull.result.mapEither
import com.google.common.base.Strings
import javafx.beans.property.SimpleBooleanProperty
import javafx.beans.property.SimpleObjectProperty
import javafx.beans.property.SimpleStringProperty
import javafx.event.ActionEvent
import javafx.scene.control.Button
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.javafx.JavaFx
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.*
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException
import java.util.concurrent.Executors
import javax.swing.SwingUtilities
import kotlin.coroutines.EmptyCoroutineContext
import biz.ganttproject.platform.UpdateDialogLocalizationKeys as Keys
import org.eclipse.core.runtime.Platform as Eclipsito

internal enum class ApplyAction {
  UP_TO_DATE, INSTALL_FROM_CHANNEL, INSTALL_FROM_ZIP, DOWNLOAD_MAJOR, RESTART
}

typealias InstallProgressMonitor = (Int)->Unit

internal fun createModel(allUpdates: List<UpdateMetadata>, showSkipped: Boolean, quitFunction: ()->Unit): UpdateDialogModel? {
  val runningVersion = Eclipsito.getUpdater().installedUpdateVersions.maxOrNull() ?: "2900"
  val cutoffVersion = listOf(UpdateOptions.latestShownVersion.value ?: runningVersion, runningVersion).maxOrNull()
  val latestShownUpdateMetadata = UpdateMetadata(
    cutoffVersion,
    null, null, null, 0, "", false
  )
  val visibleUpdates = allUpdates
    .filter {
      showSkipped || Strings.nullToEmpty(latestShownUpdateMetadata.version).isEmpty() || it > latestShownUpdateMetadata
    }
  return if (visibleUpdates.isNotEmpty()) {
    val runningUpdateMetadata = UpdateMetadata(
      runningVersion,
      null, null, null, 0, "", false
    )
    val applyUpdates = allUpdates.filter { it > runningUpdateMetadata }
    UpdateDialogModel(applyUpdates, visibleUpdates) {
      SwingUtilities.invokeLater {
        quitFunction()
        Executors.newSingleThreadExecutor().run {  Eclipsito.restart() }
      }
    }
  } else null
}

class UpdateDialogModel(
  internal val updates: List<UpdateMetadata>,
  private val visibleUpdates: List<UpdateMetadata>,
  internal val fetchError: Throwable? = null,
  internal val installedVersion: String = Eclipsito.getUpdater().installedUpdateVersions.maxOrNull() ?: "3.4.3401",
  private val restarter: AppRestarter
  ) {

  internal var localizer: Localizer = RootLocalizer
  internal var startProgressMonitor: (version: String)->InstallProgressMonitor? = {null}

  internal val hasUpdates: Boolean get() = this.visibleUpdates.isNotEmpty()
  internal val hasMajorUpdates get() = this.majorUpdate != null
  internal val hasMinorUpdates get() = this.minorUpdates.isNotEmpty()

  // Major update metadata, if found in the JSON
  internal val majorUpdate: UpdateMetadata? get() = this.updates.firstOrNull { it.isMajorUpdate }
  // The list of visible updates with major updates filtered out
  internal val minorUpdates get() = this.visibleUpdates.filter { !it.isMajorUpdate }


  val btnApplyText = SimpleStringProperty("")
  val btnApplyDisabled = SimpleBooleanProperty(false)

  val btnCloseText = SimpleStringProperty(localizer.formatText("close"))
  val btnToggleSourceText = SimpleStringProperty("")
  // The ZIP update source disables the toggle button while an update is being installed.
  val btnToggleSourceDisabled = SimpleBooleanProperty(false)
  // Set when some update has been installed. Nothing else can be installed until the application restarts.
  private var isRestartRequired = false

  val errorText = ObservableString("", "")
  private val coroutineScope = CoroutineScope(EmptyCoroutineContext)

  internal var state: ApplyAction = ApplyAction.INSTALL_FROM_CHANNEL
    set(value) {
      when (value) {
        ApplyAction.UP_TO_DATE -> {
          btnApplyText.value = localizer.formatText(Keys.BUTTON_OK)
          btnApplyDisabled.set(true)
          btnToggleSourceText.value = localizer.formatText(Keys.INSTALL_FROM_ZIP)
        }
        ApplyAction.INSTALL_FROM_CHANNEL -> {
          btnApplyText.value = localizer.formatText(Keys.BUTTON_OK)
          // The apply button may have been disabled by the ZIP update source.
          btnApplyDisabled.set(!hasMinorUpdates || isRestartRequired)
          btnToggleSourceDisabled.set(false)
          btnCloseText.value = localizer.formatText("button.close_skip")
          stateTitleProperty.value = "Maintenance Updates"
          btnToggleSourceText.value = localizer.formatText(Keys.INSTALL_FROM_ZIP)
        }
        ApplyAction.INSTALL_FROM_ZIP -> {
          // The apply button and the toggle button are driven by the ZIP update source UI.
          btnApplyText.value = localizer.formatText(Keys.BUTTON_OK)
          btnToggleSourceText.value = localizer.formatText(Keys.INSTALL_FROM_CHANNEL)
        }
        ApplyAction.RESTART -> {
          isRestartRequired = true
          btnApplyDisabled.set(true)
          btnToggleSourceDisabled.set(false)
          btnCloseText.value = localizer.formatText("close")
        }
        ApplyAction.DOWNLOAD_MAJOR -> {
          btnApplyText.value = localizer.formatText(Keys.MAJOR_UPDATE_DOWNLOAD)
          btnApplyDisabled.set(false)
          btnToggleSourceDisabled.set(false)
          btnToggleSourceText.value = localizer.formatText(Keys.INSTALL_FROM_ZIP)
          stateTitleProperty.value = ""
        }
      }
      field = value
      stateProperty.value = value
    }
  internal val stateProperty = SimpleObjectProperty<ApplyAction>(state)
  internal val stateTitleProperty = SimpleStringProperty("")

  var hideDialog: ()->Unit = {}
  var installFromZip: ()->Unit = {}

  internal fun initState() {
    if (UpdateOptions.isUpdateForbidden) {
      state = ApplyAction.UP_TO_DATE
    } else if (hasMajorUpdates) {
      state = ApplyAction.DOWNLOAD_MAJOR
    } else if (hasMinorUpdates) {
      state = ApplyAction.INSTALL_FROM_CHANNEL
    } else {
      state = ApplyAction.UP_TO_DATE
    }
  }

  // Starts installing the available updates one-by-one.
  internal fun onDownload(): Boolean {
    var installFuture: CompletableFuture<File>? = null
    for (update in updates.filter { !it.isMajorUpdate }.reversed()) {
      startProgressMonitor(update.version)?.let { progressMonitor ->
        installFuture =
          if (installFuture == null) update.install(progressMonitor)
          else installFuture.thenCompose { update.install(progressMonitor) }
      }
    }
    return try {
      installFuture?.join()
      true
    } catch (ex: CompletionException) {
      ourLogger.error("Failed to install updates", ex)
      throw ex.cause ?: ex
    }
  }

  internal fun setupApplyButton(applyButton: Button) {
    applyButton.textProperty().bind(btnApplyText)
    if (UpdateOptions.isUpdateForbidden) {
      applyButton.isDisable = true
    } else {
      applyButton.disableProperty().bind(btnApplyDisabled)
    }
    applyButton.addEventFilter(ActionEvent.ACTION) {
      it.consume()
      if (UpdateOptions.isUpdateForbidden) {
        return@addEventFilter
      }
      launchFx {
        onApplyPressed()
      }
    }
  }

  internal fun setupCloseButton(closeButton: Button) {
    closeButton.textProperty().bind(btnCloseText)
    closeButton.addEventFilter(ActionEvent.ACTION) {
      it.consume()
      onClosePressed()
    }
  }

  fun setupToggleSourceButton(button: Button) {
    button.textProperty().bind(btnToggleSourceText)
    if (UpdateOptions.isUpdateForbidden) {
      button.isDisable = true
    } else {
      button.disableProperty().bind(btnToggleSourceDisabled)
    }
    button.addEventFilter(ActionEvent.ACTION) {
      it.consume()
      if (UpdateOptions.isUpdateForbidden) {
        return@addEventFilter
      }
      if (state in transitionToInstallFromZip) {
        state = ApplyAction.INSTALL_FROM_ZIP
      } else if (state == ApplyAction.INSTALL_FROM_ZIP) {
        state = ApplyAction.INSTALL_FROM_CHANNEL
      }
    }
  }

  private fun onApplyPressed() {
    when (state) {
      ApplyAction.UP_TO_DATE -> {}
      ApplyAction.INSTALL_FROM_CHANNEL -> {
        applyMinorUpdates()
      }
      ApplyAction.INSTALL_FROM_ZIP -> {
        installFromZip()
      }
      ApplyAction.RESTART -> {
        // We are not handling restart action here for a while, since restarting a JavaFX app is tricky.
        // this.restarter()
      }
      ApplyAction.DOWNLOAD_MAJOR -> {
        openInBrowser(majorUpdate?.url?.takeIf { it.isNotBlank() } ?: UPGRADE_URL)
      }
    }
  }

  private fun onClosePressed() {
    UpdateOptions.latestShownVersion.value = updates.first().version
    hideDialog()
  }

  private fun applyMinorUpdates() {
    if (UpdateOptions.isUpdateForbidden) {
      return
    }
    coroutineScope.launch {
      withContext(Dispatchers.JavaFx) {
        btnApplyDisabled.set(true)
      }
      try {
        withContext(Dispatchers.IO) {
          onDownload()
        }
        withContext(Dispatchers.JavaFx) {
          state = ApplyAction.RESTART
        }
      } catch (ex: Exception) {
        withContext(Dispatchers.JavaFx) {
          errorText.set(ex.message ?: "Unknown error")
        }
      } finally {
        withContext(Dispatchers.JavaFx) {
          btnApplyDisabled.set(false)
        }
      }
    }
  }

  private fun (UpdateMetadata).install(monitor: InstallProgressMonitor): CompletableFuture<File> {
    return Eclipsito.getUpdater().installUpdate(this, monitor) { dataFile ->
      if (this.signatureBody.isNullOrBlank()) {
        true
      } else {
        verifyFile(dataFile, Base64.getDecoder().wrap(this.signatureBody.byteInputStream()))
        true
      }
    }
  }
}

object UpdateOptions {
  val isCheckEnabled = DefaultBooleanOption("checkEnabled", true)
  val latestShownVersion = DefaultStringOption("latestShownVersion")
  val updateUrl = DefaultStringOption("url", System.getProperty("platform.update.url", "https://www.ganttproject.biz/dl/updates/ganttproject-3.0.json"))
  val optionGroup: GPOptionGroup = GPOptionGroup("platform.update", isCheckEnabled, latestShownVersion, updateUrl)

  // This option has no UI and is supposed to be set by system administrators directly in the settings file,
  // as <option id="update.forbidden" value="true"/>
  // When it is true, GanttProject neither checks the RSS feed nor fetches the updates JSON,
  // and installing updates (both from the update channel and from ZIP files) is disabled.
  // It is written to the settings file only when it is true, so that regular users don't see it in their settings.
  val forbiddenOption = SaveIfTrueBooleanOption("forbidden")
  val forbiddenOptionGroup: GPOptionGroup = GPOptionGroup("update", forbiddenOption)
  val isUpdateForbidden: Boolean get() = forbiddenOption.value

}

private val ourLogger = createLogger("Update.Download")
const val UPGRADE_URL = "https://www.ganttproject.biz/download/upgrade"

object UpdateDialogLocalizationKeys {
  internal const val MAJOR_UPDATE_DOWNLOAD = "majorUpdate.download"
  internal const val BUTTON_OK = "button.ok"
  internal const val INSTALL_FROM_ZIP = "toggleSource.zip"
  internal const val INSTALL_FROM_CHANNEL = "toggleSource.channel"
}

internal val transitionToInstallFromZip = setOf(ApplyAction.INSTALL_FROM_CHANNEL, ApplyAction.DOWNLOAD_MAJOR,
  ApplyAction.UP_TO_DATE, ApplyAction.RESTART)
internal val transitionToInstallFromChannel = setOf(ApplyAction.INSTALL_FROM_ZIP, ApplyAction.RESTART)
