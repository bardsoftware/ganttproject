/*
GanttProject is an opensource project management tool.
Copyright (C) 2005-2026 GanttProject Team

This program is free software; you can redistribute it and/or
modify it under the terms of the GNU General Public License
as published by the Free Software Foundation; either version 3
of the License, or (at your option) any later version.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU General Public License for more details.

You should have received a copy of the GNU General Public License
along with this program; if not, write to the Free Software
Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301, USA.
 */
package net.sourceforge.ganttproject.action.view

import biz.ganttproject.app.dialog
import biz.ganttproject.setSwingBackground
import javafx.application.Platform
import net.sourceforge.ganttproject.ChartComponentBase
import net.sourceforge.ganttproject.action.CancelAction
import net.sourceforge.ganttproject.action.GPAction
import net.sourceforge.ganttproject.action.OkAction
import net.sourceforge.ganttproject.gui.UIFacade
import net.sourceforge.ganttproject.gui.options.OptionGroupsPageFx
import net.sourceforge.ganttproject.gui.options.chartOptionsLocalizer
import java.awt.event.ActionEvent
import javax.swing.SwingUtilities

/**
 * Action to show the options dialog for [chart].
 */
class ViewChartOptionsDialogAction(
  private val chart: ChartComponentBase,
  @Suppress("unused") private val uiFacade: UIFacade
) : GPAction("chart.options") {

  override fun actionPerformed(e: ActionEvent?) {
    val optionGroups = chart.optionGroups
    optionGroups.forEach { it.lock() }
    dialog(title = localizedDescription, id = "chart.options") { dlg ->
      val page = OptionGroupsPageFx(optionGroups.toList(), chartOptionsLocalizer)
      dlg.addStyleClass("dlg-settings")
      dlg.addStyleSheet(
        "/biz/ganttproject/app/Dialog.css",
        "/biz/ganttproject/app/Util.css",
        "/biz/ganttproject/settings/SettingsDialog.css"
      )
      page.node.setSwingBackground()
      dlg.setContent(page.node)
      // Committing the groups repaints the chart, which must happen on the Swing thread.
      var isCommitted = false
      dlg.setupButton(OkAction.create("ok") {
        isCommitted = true
        SwingUtilities.invokeLater { optionGroups.forEach { it.commit() } }
      })
      dlg.setupButton(CancelAction.create("cancel") {})
      // The dialog may be closed with Cancel, Escape or the window close button. In all these cases
      // we restore the option values and, if any of them has changed, repaint the chart with them. The dialog button closes the dialog before
      // its own action handler runs, so we check whether OK was clicked after the click is processed.
      dlg.onClosed = {
        Platform.runLater {
          val isCancelled = !isCommitted
          // The option listeners are fired on the Swing thread, so we remove the page's listeners there too.
          SwingUtilities.invokeLater {
            page.dispose()
            if (isCancelled && page.restore()) {
              optionGroups.forEach { it.commit() }
            }
          }
        }
      }
    }
  }

  override fun getIconFilePrefix() = "chartOptions_"
}
