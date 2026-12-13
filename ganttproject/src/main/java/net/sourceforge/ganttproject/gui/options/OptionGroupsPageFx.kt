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

import biz.ganttproject.app.LocalizedString
import biz.ganttproject.app.Localizer
import biz.ganttproject.app.RootLocalizer
import biz.ganttproject.app.properties
import biz.ganttproject.core.option.EnumerationOption
import biz.ganttproject.core.option.GPOption
import biz.ganttproject.core.option.GPOptionGroup
import javafx.scene.layout.Pane

/**
 * JavaFX replacement of the Swing page that [OptionsPageBuilder] builds from option groups.
 *
 * Each group with at least one visible option becomes a section, titled if the group is titled, and each option
 * gets an editor that matches its type. Labels are localized the same way as in the Swing page: the custom keys
 * that the groups register with [GPOptionGroup.setI18Nkey] and the group-qualified keys option.<groupId>.<optionId>.label
 * take precedence over the given localizer. Enumeration values without a value localizer are localized as in the
 * Swing combo box, see [EnumerationOptionComboBoxModel.createGroupValueLocalizer].
 *
 * The editors write the values into the options immediately, as the Swing page does, and the owner of the page
 * is expected to commit the option groups. Since GPOptionGroup.rollback does nothing, the page remembers the option
 * values it was created with, and the owner calls [restore] if the user cancels.
 */
class OptionGroupsPageFx(groups: List<GPOptionGroup>, i18n: Localizer) {
  @Suppress("UNCHECKED_CAST")
  private val initialValues: List<Pair<GPOption<Any?>, Any?>> =
    groups.flatMap { it.options.filter { option -> option.hasUi() } }.distinct().map { (it as GPOption<Any?>) to it.value }

  /**
   * Writes the values the options had when this page was created back into the options. This fires the option
   * change listeners, so the owner should call it on the Swing thread.
   *
   * @return true if any option value has actually changed, that is, if the owner needs to commit the groups.
   */
  fun restore(): Boolean {
    var isChanged = false
    initialValues.forEach { (option, value) ->
      if (option.value != value) {
        option.value = value
        isChanged = true
      }
    }
    return isChanged
  }

  val node: Pane = properties(GroupLabelLocalizer(groups, i18n)) {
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
        // Same key resolution as OptionsPageBuilder.I18N.getOptionGroupLabel, but we pass the key rather than the
        // translated text, because title(String) treats its argument as a localization key.
        val canonicalKey = OptionsPageBuilder.I18N.getCanonicalOptionGroupLabelKey(group)
        title(RootLocalizer.create(group.getI18Nkey(canonicalKey) ?: canonicalKey))
      }
      options.forEach {
        if (it is EnumerationOption && it.valueLocalizer == null) {
          // The editor reads the value localizer from the option, so we install the same localizer that the
          // Swing combo box would use.
          it.valueLocalizer = EnumerationOptionComboBoxModel.createGroupValueLocalizer(group)
        }
        it.visitPropertyPaneBuilder(this)
      }
    }
  }
}

/**
 * The property sheet searches for option labels by key <optionId>.label. This localizer resolves such keys
 * the same way as [OptionsPageBuilder.I18N.getOptionLabel] does: first the group-qualified key
 * option.<groupId>.<optionId>.label, then the custom key that the group registers for the canonical key
 * option.<optionId>.label. If neither is found, or the key is not an option label, it delegates to [delegate].
 */
private class GroupLabelLocalizer(groups: List<GPOptionGroup>, private val delegate: Localizer) : Localizer {
  private val labelKey2option: Map<String, Pair<GPOptionGroup, GPOption<*>>> =
    groups.flatMap { group -> group.options.map { option -> "${option.id}.label" to (group to option) } }.toMap()

  override fun create(key: String) = LocalizedString(key, this)

  override fun formatTextOrNull(key: String, vararg args: Any): String? {
    val groupLabel = labelKey2option[key]?.let { (group, option) ->
      val keyWithGroup = "option.${group.id}.${option.id}.label"
      RootLocalizer.formatTextOrNull(group.getI18Nkey(keyWithGroup) ?: keyWithGroup)
        ?: group.getI18Nkey(OptionsPageBuilder.I18N.getCanonicalOptionLabelKey(option))?.let {
          RootLocalizer.formatTextOrNull(it)
        }
    }
    return groupLabel ?: delegate.formatTextOrNull(key, *args)
  }
}
