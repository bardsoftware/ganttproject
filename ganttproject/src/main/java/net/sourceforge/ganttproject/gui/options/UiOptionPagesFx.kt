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

import biz.ganttproject.app.PropertyPaneBuilderImpl
import biz.ganttproject.app.RootLocalizer
import biz.ganttproject.app.i18n
import biz.ganttproject.core.option.*
import javafx.scene.control.Label
import net.sourceforge.ganttproject.language.ShortDateFormatOption
import java.text.SimpleDateFormat

/**
 * Settings page "Application UI" with the look and feel options: look and feel, application and chart fonts,
 * table row padding, screen DPI and the logo.
 */
class AppearanceOptionPageProvider : OptionGroupsPageProvider("ui.general") {
  override fun getOptionGroups(): Array<GPOptionGroup> = arrayOf(uiFacade.appearanceOptions, uiFacade.logoOptions)

  override fun createPage() = OptionGroupsPageFx(optionGroups.toList(), uiOptionsLocalizer)
}

/**
 * Settings page with the localization options: language and short date format.
 */
class LocalizationOptionPageProvider : OptionGroupsPageProvider("ui.localization") {
  override fun getOptionGroups(): Array<GPOptionGroup> = arrayOf(uiFacade.localizationOptions)

  override fun createPage() = OptionGroupsPageFx(optionGroups.toList(), uiOptionsLocalizer) { option, label ->
    when {
      option is ShortDateFormatOption -> {
        createDateFormatEditor(option)
        true
      }
      option is BooleanOption && option.id == DATE_FORMAT_SWITCH_ID -> {
        // The switch chooses between the default date format of the selected language and a custom one.
        radio(asObservable(option)) {
          yesLabel = RootLocalizer.formatText("option.$DATE_FORMAT_SWITCH_ID.label.yes")
          noLabel = RootLocalizer.formatText("option.$DATE_FORMAT_SWITCH_ID.label.no")
        }
        true
      }
      option.id == DATE_SAMPLE_ID -> {
        // The sample is read-only, it shows today's date in the selected format.
        custom(createLiveLabel(option), label)
        true
      }
      else -> false
    }
  }
}

/**
 * Settings page "Storage & Cloud" with the storage options: the default folder of the local documents and reopening
 * the last document at startup. It also shows the application options that have no page of their own, such as
 * the GanttProject news and updates.
 */
class StorageOptionPageProvider : OptionGroupsPageProvider("storage.main") {
  override fun getOptionGroups(): Array<GPOptionGroup> {
    val shownElsewhere = setOf(uiFacade.appearanceOptions, uiFacade.localizationOptions, uiFacade.logoOptions)
    return arrayOf(project.documentManager.localStorageOptions) + uiFacade.options.filter { it !in shownElsewhere }
  }

  override fun createPage() = OptionGroupsPageFx(optionGroups.toList(), storageOptionsLocalizer)
}

// The ids of the date format options, see UIFacadeImpl.
private const val DATE_FORMAT_SWITCH_ID = "ui.dateFormat.switch"
private const val DATE_SAMPLE_ID = "ui.dateFormat.sample"

/**
 * Localizes the application UI options. The labels have keys option.ui.<optionId>.label, and the group label
 * localizer of [OptionGroupsPageFx] finds them, except for the date format options which ids start with "ui."
 * themselves, and which labels are searched here, with option.<optionId>.label keys.
 */
private val uiOptionsLocalizer = i18n {
  default()
  prefix("option") {
    default()
  }
}

/**
 * The checkbox of the news and updates option is labeled with the text that the Swing settings page showed next to
 * the checkbox, and which is translated with the key option.rss.checkUpdates.label.trailing. The key of the label
 * itself is empty.
 */
private val storageOptionsLocalizer = i18n {
  default()
  map(mapOf("rss.checkUpdates.label" to "option.rss.checkUpdates.label.trailing")) {
    currentLocalizer = uiOptionsLocalizer
  }
}

/**
 * Adds a text editor of the short date format. The editor accepts only the valid non-empty date format patterns,
 * and it is disabled while the default date format of the selected language is used.
 */
private fun PropertyPaneBuilderImpl.createDateFormatEditor(option: ShortDateFormatOption) {
  val validator = ValueValidator { text ->
    if (text.isBlank()) {
      // An empty pattern is valid, but the dates formatted with it are empty strings.
      throw ValidationException(RootLocalizer.formatText("option.ui.dateFormat.short.validation.empty"))
    }
    try {
      SimpleDateFormat(text)
      text
    } catch (ex: IllegalArgumentException) {
      throw ValidationException(ex.message)
    }
  }
  val observable = ObservableString(option.id, option.value, validator)
  observable.addWatcher { event ->
    if (event.newValue != null && event.newValue != option.value) {
      option.setValue(event.newValue, observable)
    }
  }
  onDispose(option.addChangeValueListener { event ->
    if (event.triggerID != observable && observable.value != event.newValue) {
      observable.set(event.newValue as String?, event.triggerID)
    }
  })
  text(observable)
  // The editor watches the writable state of the observable property, so we set it once the editor is created.
  syncWritable(observable, option)
}

/**
 * Creates a label that shows the current option value.
 */
private fun PropertyPaneBuilderImpl.createLiveLabel(option: GPOption<*>) =
  Label(option.value?.toString() ?: "").also { label ->
    onDispose(option.addChangeValueListener { event -> label.text = event.newValue?.toString() ?: "" })
  }

private fun PropertyPaneBuilderImpl.asObservable(option: BooleanOption) =
  ObservableBoolean(option.id, option.value == true).also { observable ->
    observable.addWatcher { event ->
      if (event.newValue != option.value) {
        option.setValue(event.newValue, observable)
      }
    }
    onDispose(option.addChangeValueListener { event ->
      if (event.triggerID != observable) {
        observable.set(event.newValue == true, event.triggerID)
      }
    })
  }

private fun PropertyPaneBuilderImpl.syncWritable(observable: ObservableProperty<*>, option: GPOption<*>) {
  observable.setWritable(option.isWritable)
  onDispose(option.isWritableProperty.registerWatcher { event -> observable.setWritable(event.newValue) })
}
