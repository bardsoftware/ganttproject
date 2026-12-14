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

import biz.ganttproject.FxUiComponent
import biz.ganttproject.app.LocalizedString
import biz.ganttproject.app.PropertyPaneBuilderImpl
import biz.ganttproject.app.Localizer
import biz.ganttproject.app.RootLocalizer
import biz.ganttproject.app.Disposer
import biz.ganttproject.app.properties
import biz.ganttproject.core.option.EnumerationOption
import biz.ganttproject.core.option.GPOption
import biz.ganttproject.core.option.GPOptionGroup
import javafx.scene.Node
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
 *
 * The options add listeners to themselves to update the editors, so the owner must call [dispose] when the page
 * is closed. Otherwise the options keep the page alive and keep updating its editors.
 */
class OptionGroupsPageFx(
  groups: List<GPOptionGroup>,
  i18n: Localizer,
  /**
   * Builds the editor of an option that needs something other than the editor provided by
   * [GPOption.visitPropertyPaneBuilder]. It receives the option and its localized label, and returns false if the
   * option should get the default editor.
   */
  customEditor: PropertyPaneBuilderImpl.(option: GPOption<*>, label: String) -> Boolean = { _, _ -> false }
) {
  private val labelLocalizer = GroupLabelLocalizer(groups, i18n)

  @Suppress("UNCHECKED_CAST")
  private val initialValues: List<Pair<GPOption<Any?>, Any?>> =
    groups.flatMap { it.options.filter { option -> option.hasUi() } }.distinct().map { (it as GPOption<Any?>) to it.value }

  // Disposes the property pane, see [dispose]. It must be initialized before the pane is built.
  private val disposer = Disposer()

  /**
   * Writes the values the options had when this page was created back into the options. This fires the option
   * change listeners, so the owner should call it on the Swing thread.
   *
   * @return true if any option value has actually changed, that is, if the owner needs to commit the groups.
   */
  /**
   * @return true if any option value differs from the value it had when this page was created.
   */
  fun isChanged(): Boolean = initialValues.any { (option, value) -> option.value != value }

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

  val node: Pane = properties(labelLocalizer, disposer) {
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
        title(group.getI18Nkey(canonicalKey) ?: canonicalKey)
      }
      options.forEach {
        if (it is EnumerationOption && it.valueLocalizer == null) {
          // The editor reads the value localizer from the option, so we install the same localizer that the
          // Swing combo box would use.
          it.valueLocalizer = EnumerationOptionComboBoxModel.createGroupValueLocalizer(group)
        }
        if (!customEditor(it, labelLocalizer.formatText("${it.id}.label"))) {
          it.visitPropertyPaneBuilder(this)
        }
      }
    }
  }

  /**
   * Removes the listeners that the options added to themselves for this page. Call it on the Swing thread, where
   * the option listeners are fired, before [restore], so that restoring the values doesn't update the closed page.
   */
  fun dispose() = disposer.dispose()
}

/**
 * Option page provider that shows its option groups in [OptionGroupsPageFx]. The page editors write the values
 * into the options immediately, so the provider commits the groups when the settings dialog is applied and the page
 * has changed any value, and restores the values that the options had when the page was built when the dialog is cancelled.
 */
abstract class OptionGroupsPageProvider(pageId: String) : OptionPageProviderBase(pageId), FxUiComponent {
  // The page built in the currently open settings dialog, if the user opened this page there.
  private var page: OptionGroupsPageFx? = null

  protected abstract fun createPage(): OptionGroupsPageFx

  override fun buildNode(): Node = createPage().also { page = it }.node

  override fun commit() {
    // If the page has not been built, or if no option value has changed, there is nothing to commit.
    // Committing has side effects even if the values are the same, e.g. it applies the look and feel and
    // the language, and repaints the charts.
    val page = this.page ?: return
    this.page = null
    val isChanged = page.isChanged()
    // The option listeners are fired where the groups are committed, so we remove the page's listeners there too.
    runCommit {
      page.dispose()
      if (isChanged) {
        commitGroups()
      }
    }
  }

  override fun rollback() {
    val page = this.page ?: return
    this.page = null
    runCommit {
      page.dispose()
      if (page.restore()) {
        onRestored()
      }
    }
  }

  /**
   * Runs the code that commits or restores the option values. The default implementation runs it immediately.
   */
  protected open fun runCommit(code: () -> Unit) = code()

  /**
   * Called after rollback has written the initial values back into the options, if any value has changed.
   */
  protected open fun onRestored() {}

  protected fun commitGroups() = super.commit()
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
