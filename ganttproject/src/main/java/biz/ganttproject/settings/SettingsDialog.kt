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
package biz.ganttproject.settings

import biz.ganttproject.FXUtil
import biz.ganttproject.FxUiComponent
import biz.ganttproject.app.DialogPaneExt
import biz.ganttproject.app.DialogPlacement
import biz.ganttproject.app.RootLocalizer
import biz.ganttproject.app.dialog
import biz.ganttproject.core.option.ObservableObject
import biz.ganttproject.ganttview.*
import biz.ganttproject.setSwingBackground
import javafx.application.Platform
import javafx.beans.property.BooleanProperty
import javafx.beans.property.SimpleBooleanProperty
import javafx.collections.FXCollections
import javafx.embed.swing.SwingNode
import javafx.geometry.Rectangle2D
import javafx.scene.Node
import javafx.scene.control.DialogPane
import javafx.scene.control.Label
import javafx.scene.layout.BorderPane
import javafx.scene.layout.Region
import javafx.stage.Screen
import net.sourceforge.ganttproject.IGanttProject
import net.sourceforge.ganttproject.action.CancelAction
import net.sourceforge.ganttproject.gui.UIFacade
import net.sourceforge.ganttproject.gui.options.OptionPageProviderPanel
import net.sourceforge.ganttproject.gui.options.model.OptionPageProvider
import net.sourceforge.ganttproject.plugins.PluginManager
import javax.swing.SwingUtilities
import kotlin.math.max
import kotlin.math.min

data class OptionPageItem(
  override var title: String,
  override val isEnabledProperty: BooleanProperty = SimpleBooleanProperty(true),
  val provider: OptionPageProvider?,
  val project: IGanttProject,
  val uiFacade: UIFacade,
  val isHeader: Boolean = provider == null
): Item<OptionPageItem> {

  /**
   * Called on the JavaFX thread when the contents of a Swing page have been set, after the page node is created.
   * The preferred size of the page is not known until then.
   */
  var onSwingContentReady: () -> Unit = {}

  val fxNode by lazy {
    provider?.let {
      if (it is FxUiComponent) {
        it.init(project, uiFacade)
        it.buildNode()
      } else {
        SwingNode().also {
          SwingUtilities.invokeLater {
            it.content = OptionPageProviderPanel(provider, project, uiFacade).component
            Platform.runLater { onSwingContentReady() }
          }
        }
      }
    } ?: Label(title)
  }
}

/**
 * Shows the selected option page. When [isFitToPage] is true, the dialog window is resized to fit the contents
 * of every page that gets selected. Otherwise, the dialog is resized only once, when the first page is shown.
 */
class OptionPageUi(
  editItem: ObservableObject<OptionPageItem?>,
  var resize: ()->Unit,
  private val isFitToPage: Boolean = false
): ItemEditorPane {
  private val borderPane = BorderPane()
  override val node: Node
    get() = borderPane

  init {
    editItem.addWatcher { event ->
      event.newValue?.let {
        if (it != event.oldValue) {
          if (isFitToPage) {
            showPageAndFit(it)
            it.provider?.setActive(true)
            return@addWatcher
          }
          FXUtil.transitionCenterPane(borderPane, it.fxNode) {
            FXUtil.runLater(500) {
              resize()
              it.fxNode.requestFocus()
              if (borderPane.width != 0.0) {
                resize = {}
              }
            }
          }
          it.provider?.setActive(true)
        }
      }
    }
  }
  override fun focus() {
  }

  private fun showPageAndFit(item: OptionPageItem) {
    // A Swing page gets its preferred size when its contents are set, which may happen after it is shown.
    item.onSwingContentReady = {
      if (borderPane.center === item.fxNode) {
        fitWindowToContent()
      }
    }
    val page = item.fxNode
    val replacePage = {
      borderPane.center = page
      fitWindowToContent()
    }
    val onShown = {
      // Fit again, in case the page layout changed while it was fading in.
      fitWindowToContent()
      page.requestFocus()
    }
    if (borderPane.center == null) {
      replacePage()
      onShown()
    } else {
      // The window is resized while the old page is faded out, so that the new page fades in already fitted.
      FXUtil.transitionNode(borderPane, replacePage, onShown)
    }
  }

  /**
   * Grows the dialog window to the preferred size of its contents, keeping it within the screen.
   * The window is never made smaller than it currently is, so switching to a shorter page does not
   * shrink it and does not discard the size that the user has set.
   *
   * @param requestedBounds the bounds that have been requested for the window and may be not applied yet.
   *   The window position and size properties are updated only when the window has actually moved or resized,
   *   so right after the dialog restores its bounds they still have the old values.
   */
  fun fitWindowToContent(requestedBounds: Rectangle2D? = null) {
    val window = borderPane.scene?.window ?: return
    val dialogPane = generateSequence(borderPane.parent) { it.parent }.filterIsInstance<DialogPane>().firstOrNull()
      ?: return
    // These may be pinned by the dialog controller or by the restored window bounds, and they would prevent
    // the window from growing.
    dialogPane.minWidth = Region.USE_COMPUTED_SIZE
    dialogPane.prefWidth = Region.USE_COMPUTED_SIZE
    dialogPane.prefHeight = Region.USE_COMPUTED_SIZE
    (dialogPane as? DialogPaneExt)?.buttonBar?.minWidth = Region.USE_PREF_SIZE
    dialogPane.applyCss()
    dialogPane.layout()
    var x = requestedBounds?.minX ?: window.x
    var y = requestedBounds?.minY ?: window.y
    val previousWidth = requestedBounds?.width ?: window.width
    val previousHeight = requestedBounds?.height ?: window.height
    window.sizeToScene()
    var width = max(previousWidth, window.width)
    var height = max(previousHeight, window.height)

    val screen = Screen.getScreensForRectangle(x, y, width, height).firstOrNull() ?: Screen.getPrimary()
    val bounds = screen.visualBounds
    width = min(width, bounds.width)
    height = min(height, bounds.height)
    if (x + width > bounds.maxX) x = max(bounds.minX, bounds.maxX - width)
    if (y + height > bounds.maxY) y = max(bounds.minY, bounds.maxY - height)
    window.x = x
    window.y = y
    window.width = width
    window.height = height
  }
}

class SettingsDialogFx @JvmOverloads constructor(
  private val project: IGanttProject,
  private val uiFacade: UIFacade,
  private val pageOrderKey: String,
  private val titleKey: String,
  // If true, the dialog is resized to fit the contents of the selected page every time a page is selected.
  private val isFitToPage: Boolean = false
) {
  fun showSettingsDialog() {
    dialog(id = DIALOG_ID, title = ourLocalizer.formatText(titleKey)) { dialogApi ->
      val listItems = FXCollections.observableArrayList(getPageProviders())
      val editItem = ObservableObject<OptionPageItem?>("", null)
      val dialogModel = ItemListDialogModel<OptionPageItem>(
        listItems,
        newItemFactory = { null },
        ourLocalizer
      )
      var isApplied = false
      dialogModel.btnApplyController.onAction = {
        isApplied = true
        listItems.forEach { it.provider?.commit() }
      }
      // The dialog may be closed with Cancel, Escape or the window close button, and the providers
      // need to roll back the changes in all these cases. The dialog button closes the dialog before its own
      // action handler runs, so we check whether Apply was clicked after the click is processed.
      dialogApi.onClosed = {
        Platform.runLater {
          if (!isApplied) {
            listItems.forEach { it.provider?.rollback() }
          }
        }
      }


      val optionPageUi = OptionPageUi(editItem, dialogApi::resize, isFitToPage)
      val dialogPane = ItemListDialogPane<OptionPageItem>(
        listItems,
        editItem,
        { item -> ShowHideListItem(
          { item.title },
          { true },
          { },
          if (item.isHeader) "settings-item-header" else "settings-item-page",
          false
        )},
        dialogModel,
        optionPageUi,
        ourLocalizer
      )

      dialogApi.addStyleClass("dlg-settings")
      dialogApi.addStyleSheet(
        "/biz/ganttproject/app/Dialog.css",
        "/biz/ganttproject/app/Util.css",
        "/biz/ganttproject/settings/SettingsDialog.css"
      )

      dialogPane.isHeaderEnabled = false
      dialogPane.isAddRemoveEnabled = false
      dialogPane.contentNode.setSwingBackground()
      dialogPane.build(dialogApi)

      dialogApi.setupButton(CancelAction.create("cancel") {})
      if (isFitToPage) {
        // The first page is selected before the window is shown, so we fit it once the window is shown.
        // Deferred, so that it runs after the dialog requests the bounds that the window had when it was closed
        // last time. The window doesn't report these bounds until they are applied, so we pass them explicitly.
        dialogApi.onShown = {
          Platform.runLater { optionPageUi.fitWindowToContent(DialogPlacement.getBounds(DIALOG_ID)) }
        }
      }
    }
  }

  private fun getPageProviders() =
    ourLocalizer.formatText(pageOrderKey).split(",").map { pageId ->
      if (pageId.startsWith("pageGroup.")) {
        OptionPageItem(title = ourLocalizer.formatText(pageId), provider = null, project = project, uiFacade = uiFacade)
      } else {
        ourProviders.first { it.pageID == pageId }.let { provider ->
          OptionPageItem(provider.toString(), provider = provider, project = project, uiFacade = uiFacade)
        }
      }
    }.toList()
}


private val ourProviders = PluginManager.getExtensions("net.sourceforge.ganttproject.OptionPageProvider",
OptionPageProvider::class.java)

private val ourLocalizer = RootLocalizer
private const val DIALOG_ID = "settings"