/*
Copyright 2003-2012 Dmitry Barashev, GanttProject Team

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
package net.sourceforge.ganttproject.gui.options

import biz.ganttproject.FxUiComponent
import biz.ganttproject.app.i18n
import biz.ganttproject.core.option.GPOptionGroup
import javafx.scene.Node
import javax.swing.SwingUtilities

class GanttChartOptionPageProvider : OptionPageProviderBase("ganttChart"), FxUiComponent {
  // The page built in the currently open settings dialog, if the user opened this page there.
  private var page: OptionGroupsPageFx? = null

  override fun getOptionGroups(): Array<GPOptionGroup> {
    return uiFacade.getGanttChart().getOptionGroups()
  }

  override fun buildNode(): Node {
    return OptionGroupsPageFx(optionGroups.toList(), chartOptionsLocalizer).also { page = it }.node
  }

  override fun commit() {
    page = null
    // Committing the groups repaints the chart, which must happen on the Swing thread.
    SwingUtilities.invokeLater(Runnable { super.commit() })
  }

  override fun rollback() {
    val page = this.page ?: return
    this.page = null
    SwingUtilities.invokeLater(Runnable {
      if (page.restore()) {
        // Repaint the chart with the restored values.
        super.commit()
      }
    })
  }
}

/**
 * Localizes the chart options, both in the settings dialog and in the chart options dialog.
 */
val chartOptionsLocalizer = i18n {
  default()
  prefix("option") {
    fallback {
      default()
    }
  }
}
