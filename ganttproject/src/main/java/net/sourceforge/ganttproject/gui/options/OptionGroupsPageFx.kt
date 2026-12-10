/*
 * Copyright 2026 BarD Software s.r.o., Dmitry Barashev.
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
package net.sourceforge.ganttproject.gui.options

import biz.ganttproject.FXUtil
import biz.ganttproject.app.Localizer
import biz.ganttproject.app.PropertyPaneBuilderImpl
import biz.ganttproject.app.RootLocalizer
import biz.ganttproject.app.properties
import biz.ganttproject.core.chart.render.Style
import biz.ganttproject.core.option.*
import javafx.application.Platform
import javafx.scene.control.Label
import javafx.scene.layout.Pane
import net.sourceforge.ganttproject.GPLogger
import net.sourceforge.ganttproject.language.GanttLanguage
import javax.swing.SwingUtilities
import java.awt.Color as AwtColor

/**
 * JavaFX replacement of the Swing page that [OptionsPageBuilder] builds from option groups.
 *
 * Each group with at least one visible option becomes a titled section, and each option gets an editor that
 * matches its type. Labels are localized the same way as in the Swing page, including the custom keys
 * registered in the groups.
 *
 * The editors write the values into the options immediately, as the Swing page does, and the owner of the page
 * is expected to commit the option groups. The values are written on the Swing thread, because the option
 * listeners update the charts.
 */
class OptionGroupsPageFx(private val groups: List<GPOptionGroup>, i18n: Localizer) {

  val node: Pane = properties(i18n) {
    var isFirstGroup = true
    groups.forEach { group ->
      val options = group.options.filter { it.hasUi() }
      if (options.isEmpty()) {
        return@forEach
      }
      if (!isFirstGroup) {
        skip()
      }
      isFirstGroup = false
      if (group.isTitled) {
        title(OptionsPageBuilder.I18N.getOptionGroupLabel(group))
      }
      options.forEach {
        it.visitPropertyPaneBuilder(this)
      }
    }
  }
}
