/*
Copyright 2014-2026 BarD Software s.r.o

This file is part of GanttProject, an opensource project management tool.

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
package net.sourceforge.ganttproject.chart

import biz.ganttproject.app.RootLocalizer
import biz.ganttproject.app.dialog
import biz.ganttproject.colorFromUiManager
import javafx.geometry.Insets
import javafx.scene.control.ButtonType
import javafx.scene.layout.Background
import javafx.scene.layout.BackgroundFill
import javafx.scene.layout.CornerRadii
import net.sourceforge.ganttproject.IGanttProject
import net.sourceforge.ganttproject.action.CancelAction
import net.sourceforge.ganttproject.action.GPAction
import net.sourceforge.ganttproject.gui.UIFacade
import net.sourceforge.ganttproject.gui.options.ProjectCalendarOptionPageFx
import java.awt.event.ActionEvent
import javax.swing.SwingUtilities

/**
 * This action shows the project calendar settings page, the same one as in the project properties dialog.
 *
 * @author dbarashev (Dmitry Barashev)
 */
class ProjectCalendarDialogAction(
  private val project: IGanttProject,
  private val uiFacade: UIFacade
) : GPAction("editPublicHolidays") {

  override fun actionPerformed(e: ActionEvent?) {
    val title = localizedDescription
    dialog(title = title, id = "project.calendar") { dlg ->
      val page = ProjectCalendarOptionPageFx(project, uiFacade)
      dlg.addStyleClass("dlg-project-calendar")
      dlg.addStyleClass("dlg-settings")
      dlg.addStyleSheet(
        "/biz/ganttproject/app/Dialog.css",
        "/biz/ganttproject/app/Util.css",
        "/biz/ganttproject/settings/SettingsDialog.css"

      )
      page.node.background = Background(BackgroundFill("Panel.background".colorFromUiManager(), CornerRadii.EMPTY, Insets.EMPTY))
      dlg.setContent(page.node)
      dlg.setupButton(ButtonType.APPLY) { btn ->
        btn.text = RootLocalizer.formatText("apply")
        btn.styleClass.add("btn-attention")
        btn.setOnAction {
          page.commit { changes ->
            SwingUtilities.invokeLater {
              uiFacade.undoManager.undoableEdit(title, changes)
              uiFacade.activeChart.reset()
            }
          }
          dlg.hide()
        }
      }
      dlg.setupButton(CancelAction.create("cancel") {})
    }
  }
}
