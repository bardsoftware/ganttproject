/*
Copyright 2022-2026 Dmitry Barashev, BarD Software s.r.o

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
package biz.ganttproject.core.option

import javafx.geometry.HPos
import javafx.geometry.VPos
import javafx.scene.Node
import javafx.scene.control.ListCell
import javafx.util.StringConverter
import java.io.File
import java.time.LocalDate

/**
 * Interface of a property pane builder. It adds UI elements for editing properties one by one, one
 * row per element.
 */
interface PropertyPaneBuilder {
  /**
   * Adds an empty vertical gap that spans the whole pane width.
   *
   * @param rowNum the height of the gap, measured in text lines.
   */
  fun skip(rowNum: Int = 1)

  /**
   * Adds a row with static text that spans the whole pane width.
   *
   * @param text the text to show. It is shown exactly as given, so pass already localized text.
   */
  fun label(text: String)

  /**
   * Adds a row with text that spans the whole pane width and updates when the property value changes.
   *
   * @param text the property with the text to show.
   */
  fun label(text: ObservableString)

  /**
   * Adds a row with an arbitrary node. Use it when none of the standard editors fits.
   *
   * @param node the node to add.
   * @param labelText the label text, shown as given. If it is null, the node spans the whole pane width.
   *   Otherwise, the label goes in the label column and the node goes in the editor column.
   */
  fun custom(node: Node, labelText: String? = null)

  /**
   * Adds a checkbox editor for the given boolean property.
   *
   * @param options the display options, such as label text and position. `editorStyle`, `yesLabel` and `noLabel`
   *   have no effect on this editor.
   */
  fun checkbox(property: ObservableBoolean, options: (BooleanDisplayOptions.() -> Unit)? = null)

  /**
   * Adds a dropdown editor for the given property with enum values.
   */
  fun <E: Enum<E>> dropdown(property: ObservableEnum<E>, optionValues: (DropdownDisplayOptions<E>.()->Unit)? = null)

  /**
   * Adds a group of radio buttons for the given property with enum values. The group has one button for each value,
   * stacked vertically. Selecting a button sets the property value. The buttons are disabled when the property
   * is not writable.
   *
   * @param optionValues the display options. `value2string` sets the button labels. If it is not set, labels are
   *   localized with the `<property id>.value.<lowercase value name>` keys.
   */
  fun <E: Enum<E>> radioGroup(property: ObservableEnum<E>, optionValues: (RadioGroupDisplayOptions<E>.() -> Unit)? = null)

  /**
   * Adds a dropdown editor for the given property with the list values.
   */
  fun <T> dropdown(property: ObservableChoice<T>, displayOptions: (DropdownDisplayOptions<T>.() -> Unit)? = null)

  /**
   * Adds an editor for the given property with a single file: a text field with the path and a button that opens
   * a file chooser, or a directory chooser if [FileDisplayOptions.isDirectory] is set.
   */
  fun file(property: ObservableFile, optionValues: (FileDisplayOptions.() -> Unit)? = null)

  /**
   * Adds an editor for the given property with the list of files.
   */
  fun files(property: ObservableFiles, optionValues: (FileDisplayOptions.() -> Unit)? = null)

  /**
   * Adds a pair of yes/no radio buttons for the given boolean property.
   *
   * @param options the display options. `yesLabel` and `noLabel` replace the default button labels.
   *   `editorStyle` has no effect on this editor.
   */
  fun radio(property: ObservableBoolean, options: (BooleanDisplayOptions.() -> Unit)? = null)

  /**
   * Adds a color editor for the given property.
   */
  fun color(property: ObservableColor, options: (ColorDisplayOptions.() -> Unit)? = null)

  fun text(property: ObservableString, optionValues: (TextDisplayOptions.() -> Unit)? = null)

  /**
   * Adds a font editor for the given property: a dropdown with the font families and a slider with the font sizes.
   */
  fun font(property: ObservableFont, options: (FontDisplayOptions.() -> Unit)? = null)

  /**
   * Adds a date editor for the given property.
   */
  fun date(property: ObservableDate, options: (DateDisplayOptions.() -> Unit)? = null)

  /**
   * Adds an integer editor for the given property.
   */
  fun numeric(property: ObservableInt, options: (IntDisplayOptions.() -> Unit)? = null)

  /**
   * Adds an editor of decimal numbers for the given property.
   */
  fun numeric(property: ObservableDouble)

  fun title(title: String)

  /**
   * Registers code that releases resources bound to the lifetime of the pane being built, e.g. removes
   * the listeners that an option adds to itself to update its editor. The owner of the pane runs it when
   * the pane is not needed anymore.
   */
  fun onDispose(disposer: Runnable)
}

enum class LabelPosition {
  LEFT, ABOVE
}

/**
 * A family of options for displaying properties in a property pane.
 */
sealed class PropertyDisplayOptions<P> {
  var labelText: String? = null
  var labelPosition: LabelPosition = LabelPosition.LEFT
  var labelHAlignment: HPos = HPos.RIGHT
  var labelVAlignment: VPos = VPos.CENTER
  val editorStyles = mutableListOf<String>()
}

enum class BooleanEditorStyle {
  CHECKBOX, RADIO, TOGGLE
}

data class BooleanDisplayOptions(
  var editorStyle: BooleanEditorStyle = BooleanEditorStyle.CHECKBOX,
  var yesLabel: String? = null,
  var noLabel: String? = null,
) : PropertyDisplayOptions<Boolean>()
/**
 * Options for displaying text fields in a property pane.
 */
data class TextDisplayOptions(
  var isMultiline: Boolean = false,
  var isScreened: Boolean = false,
  var columnCount: Int = 40,
  var rightNode: Node? = null,
  val isValid: ObservableBoolean = ObservableBoolean("",true),
) : PropertyDisplayOptions<String?>()

data class FileExtensionFilter(val description: String, val extensions: List<String>)

/**
 * Options for displaying file chooser fields in a property pane.
 */
data class FileDisplayOptions(
  var isSaveNotOpen: Boolean = false,
  // If true, the editor chooses a directory rather than a file. Extension filters are ignored then.
  var isDirectory: Boolean = false,
  var allowMultipleSelection: Boolean = false,
  var browseButtonText: String = "Browse...",
  // If blank, the editor shows a generic title, which depends on whether it chooses a file or a directory.
  var chooserTitle: String = "",
  val extensionFilters: MutableList<FileExtensionFilter> = mutableListOf())
  : PropertyDisplayOptions<File>()

/**
 * Options for displaying integer fields in a property pane.
 */
data class IntDisplayOptions(
  var minValue: Int = 0,
  var maxValue: Int = Int.MAX_VALUE,
) : PropertyDisplayOptions<Int>()

/**
 * Options for displaying date chooser fields in a property pane.
 */
data class DateDisplayOptions(
  var stringConverter: StringConverter<LocalDate>// = createDateConverter()
) : PropertyDisplayOptions<LocalDate>()

/**
 * Options for displaying dropdown fields in a property pane.
 */
data class DropdownDisplayOptions<E>(
  var cellFactory: ((ListCell<Pair<E, String>>, Pair<E, String>) -> Node)? = null,
  var value2string: ((E) -> String)? = null
) : PropertyDisplayOptions<E>()

/**
 * Options for displaying color pickers in a property pane.
 */
class ColorDisplayOptions : PropertyDisplayOptions<biz.ganttproject.core.chart.render.Style.Color?>()

/**
 * Options for displaying font editors in a property pane.
 *
 * @param defaultFamilyText the text shown in the family dropdown when the family is empty, which means the default
 *   font. If it is null, the localized "default" text is shown.
 */
data class FontDisplayOptions(
  var defaultFamilyText: String? = null
) : PropertyDisplayOptions<FontSpec?>()

/**
 * Options for displaying radio button groups in a property pane.
 */
data class RadioGroupDisplayOptions<E>(
  var value2string: ((E) -> String)? = null
) : PropertyDisplayOptions<E>()
