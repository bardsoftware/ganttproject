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
import javafx.collections.FXCollections
import javafx.scene.Node
import javafx.scene.control.ComboBox
import javafx.scene.control.Label
import javafx.scene.control.Slider
import javafx.scene.layout.VBox
import javafx.util.StringConverter
import net.sourceforge.ganttproject.language.ShortDateFormatOption
import java.io.File
import java.text.SimpleDateFormat
import kotlin.math.roundToInt

/**
 * Settings page with the look and feel options: look and feel, application and chart fonts, table row padding,
 * screen DPI and the logo.
 */
class AppearanceOptionPageProvider : OptionGroupsPageProvider("ui.appearance") {
  override fun getOptionGroups(): Array<GPOptionGroup> = arrayOf(uiFacade.appearanceOptions, uiFacade.logoOptions)

  override fun createPage() = OptionGroupsPageFx(optionGroups.toList(), uiOptionsLocalizer) { option, label ->
    when (option) {
      is FontOption -> {
        custom(createFontEditor(option), label)
        true
      }
      is DoubleOption -> {
        numeric(option.asObservable())
        true
      }
      is FileOption -> {
        file(option.asObservable()) {
          chooserTitle = label
          browseButtonText = RootLocalizer.formatText("fileChooser.browse")
          // The image formats that UIFacade.getLogo can read.
          extensionFilters.add(FileExtensionFilter(RootLocalizer.formatText("filterpng"), listOf("*.png")))
          extensionFilters.add(FileExtensionFilter(RootLocalizer.formatText("filterjpg"), listOf("*.jpg", "*.jpeg")))
        }
        true
      }
      else -> false
    }
  }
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
        radio(option.asObservable()) {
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
 * The editor of a font option: a dropdown with the font families and a slider with the font sizes.
 */
private fun createFontEditor(option: FontOption): Node {
  val clientId = Any()
  val sizes = FontSpec.Size.entries
  val sizeLabels = option.sizeLabels

  // The current family may be missing from the list of the available families, e.g. the default "Dialog" is
  // a logical font that JavaFX does not know. We add it, so that it is shown and can be chosen again.
  // An empty family means the default font of the look and feel, and the dropdown shows it as the prompt text.
  val familyList = FXCollections.observableArrayList(option.fontFamilies)
  option.value?.family?.takeIf { it.isNotBlank() && it !in familyList }?.let { familyList.add(0, it) }
  val families = ComboBox(familyList).apply {
    value = option.value?.family?.takeIf { it.isNotBlank() }
    promptText = RootLocalizer.formatText("default")
    maxWidth = Double.MAX_VALUE
  }
  val slider = Slider(0.0, sizes.lastIndex.toDouble(), (option.value?.size ?: FontSpec.Size.NORMAL).ordinal.toDouble()).apply {
    majorTickUnit = 1.0
    minorTickCount = 0
    isSnapToTicks = true
    isShowTickMarks = true
    isShowTickLabels = true
    labelFormatter = object : StringConverter<Double>() {
      override fun toString(value: Double) = sizes.getOrNull(value.roundToInt())?.let { sizeLabels[it] ?: it.name } ?: ""
      override fun fromString(string: String) = 0.0
    }
  }

  var isUpdatingEditors = false
  val updateOption = {
    if (!isUpdatingEditors) {
      // The slider value changes continuously while it is dragged, but the option gets only the snapped sizes,
      // and the option ignores the values that are equal to the current one.
      option.setValue(FontSpec(families.value ?: "", sizes[slider.value.roundToInt()]), clientId)
    }
  }
  families.valueProperty().addListener { _, _, _ -> updateOption() }
  slider.valueProperty().addListener { _, _, _ -> updateOption() }

  // TODO(dbarashev): this listener is never removed, same as in the option editors created by the options.
  option.addChangeValueListener { event ->
    if (event.triggerID != clientId) {
      isUpdatingEditors = true
      try {
        families.value = option.value?.family?.takeIf { it.isNotBlank() }
        slider.value = (option.value?.size ?: FontSpec.Size.NORMAL).ordinal.toDouble()
      } finally {
        isUpdatingEditors = false
      }
    }
  }
  return VBox(5.0, families, slider)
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
  option.addChangeValueListener { event ->
    if (event.triggerID != observable && observable.value != event.newValue) {
      observable.set(event.newValue as String?, event.triggerID)
    }
  }
  text(observable)
  // The editor watches the writable state of the observable property, so we set it once the editor is created.
  observable.syncWritable(option)
}

/**
 * Creates a label that shows the current option value.
 */
private fun createLiveLabel(option: GPOption<*>) = Label(option.value?.toString() ?: "").also { label ->
  option.addChangeValueListener { event -> label.text = event.newValue?.toString() ?: "" }
}

private fun DoubleOption.asObservable() = ObservableDouble(id, value ?: 0.0).also { observable ->
  observable.addWatcher { event ->
    if (event.newValue != value) {
      setValue(event.newValue, observable)
    }
  }
  addChangeValueListener { event ->
    if (event.triggerID != observable) {
      observable.set((event.newValue as Double?) ?: 0.0, event.triggerID)
    }
  }
}

/**
 * The file option keeps the path as a string, and an empty string means no file.
 */
private fun FileOption.asObservable() = ObservableFile(id, value.toFile()).also { observable ->
  observable.addWatcher { event ->
    val path = event.newValue?.path ?: ""
    if (path != (value ?: "")) {
      setValue(path, observable)
    }
  }
  addChangeValueListener { event ->
    if (event.triggerID != observable) {
      observable.set((event.newValue as String?).toFile(), event.triggerID)
    }
  }
}

private fun String?.toFile() = this?.takeIf { it.isNotBlank() }?.let { File(it) }

private fun BooleanOption.asObservable() = ObservableBoolean(id, value == true).also { observable ->
  observable.addWatcher { event ->
    if (event.newValue != value) {
      setValue(event.newValue, observable)
    }
  }
  addChangeValueListener { event ->
    if (event.triggerID != observable) {
      observable.set(event.newValue == true, event.triggerID)
    }
  }
}

private fun ObservableProperty<*>.syncWritable(option: GPOption<*>) {
  setWritable(option.isWritable)
  option.isWritableProperty.addWatcher { event -> setWritable(event.newValue) }
}
