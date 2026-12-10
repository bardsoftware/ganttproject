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
import biz.ganttproject.app.RootLocalizer
import biz.ganttproject.app.i18n
import biz.ganttproject.core.option.GPOptionGroup
import javafx.scene.Node
import java.util.*
import javax.swing.SwingUtilities

class GanttChartOptionPageProvider : OptionPageProviderBase("ganttChart"), FxUiComponent {
  override fun getOptionGroups(): Array<GPOptionGroup> {
    return uiFacade.getGanttChart().getOptionGroups()
  }

  override fun buildNode(): Node {
    return OptionGroupsPageFx(optionGroups.toList(), chartOptionsLocalizer).node
  }

  override fun commit() {
    // The page writes the option values on the Swing thread, and committing the groups repaints the chart,
    // so the groups are committed on the Swing thread after the values are written.
    SwingUtilities.invokeLater(Runnable { super.commit() })
  }
}

/**
 * Localizes the chart options, both in the settings dialog and in the chart options dialog.
 */
val chartOptionsLocalizer = i18n {
  default()
  map(mapOf(
    "dependencyDefaultHardness.label" to "hardness"
  ), fallbackBuilder = {
    default()
    prefix("option")
  }
  )
}