/*
Copyright 2022 BarD Software s.r.o

This file is part of GanttProject, an open-source project management tool.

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
package biz.ganttproject.app

import biz.ganttproject.core.chart.render.Style
import biz.ganttproject.core.option.*
import biz.ganttproject.lib.fx.AutoCompletionTextFieldBinding
import com.github.michaelbull.result.onFailure
import javafx.beans.property.BooleanProperty
import javafx.beans.property.SimpleBooleanProperty
import javafx.collections.FXCollections
import javafx.collections.ObservableMap
import javafx.event.EventHandler
import javafx.geometry.HPos
import javafx.geometry.VPos
import javafx.scene.Node
import javafx.scene.control.*
import javafx.scene.control.Spinner
import javafx.scene.effect.InnerShadow
import javafx.scene.layout.*
import javafx.scene.paint.Color
import net.sourceforge.ganttproject.action.GPAction
import net.sourceforge.ganttproject.gui.GPColorChooser
import net.sourceforge.ganttproject.util.BrowserControl
import org.controlsfx.control.textfield.CustomTextField
import java.awt.event.ActionEvent
import java.math.BigDecimal
import java.text.DecimalFormat
import java.text.NumberFormat
import java.text.ParseException
import java.text.ParsePosition
import java.time.LocalDate
import net.sourceforge.ganttproject.GPLogger
import javafx.util.StringConverter
import kotlin.math.roundToInt

internal interface RowBuilder {
  fun build(grid: GridPane, rowNum: Int): Int
}

private val MIN_COLUMN_WIDTH = 100.0

class PropertySheet(
  val node: Pane,
  val validationErrors: ObservableMap<ObservableProperty<*>, String>,
  val isEscCloseEnabled: BooleanProperty
) {
  fun requestFocus() {
    node.requestFocus()
  }

  var isDisable: Boolean
    get() = node.isDisable
    set(value) { node.isDisable = value }
}

class PropertyPaneBuilderImpl(private val localizer: Localizer, private val gridPane: PropertyPane): PropertyPaneBuilder {
  internal val validationErrors = FXCollections.observableMap(mutableMapOf<ObservableProperty<*>, String>())
  internal val isEscCloseEnabled = SimpleBooleanProperty(true)
  internal val rowBuilders = mutableListOf<RowBuilder>()
  internal var onRequestFocus: (()->Unit)? = null
  private val disposer = Disposer()

  override fun onDispose(disposer: Runnable) {
    this.disposer.add(disposer)
  }

  /**
   * Runs the code registered with [onDispose]. Call it on the thread where the option listeners fire, that is,
   * where the option values change.
   */
  fun dispose() = disposer.dispose()

  fun stylesheet(stylesheet: String) {
    gridPane.stylesheets.add(stylesheet)
  }

  fun title(title: LocalizedString) {
    // The title is shown in a box that spans the whole pane width.
    rowBuilders.add(LabelRowBuilder(title.value, "title", isFillWidth = true))
  }

  override fun title(title: String) = title(localizer.create(title))

  override fun skip(rowNum: Int) {
    rowBuilders.add(LabelRowBuilder("\n".repeat(rowNum), "skip"))
  }

  override fun label(text: String) {
    rowBuilders.add(LabelRowBuilder(text, "label"))
  }

  override fun label(text: ObservableString) {
    rowBuilders.add(ObservableLabelRowBuilder(text))
  }

  override fun custom(node: Node, labelText: String?) {
    rowBuilders.add(CustomRowBuilder(node, labelText))
  }

  override fun text(property: ObservableString, optionValues: (TextDisplayOptions.()->Unit)?) {
    rowBuilders.add(run {
      val options = optionValues?.let { TextDisplayOptions().apply(it) }
      createOptionItem(property, createStringOptionEditor(property, options), options)
    })
  }

  override fun file(property: ObservableFile, optionValues: (FileDisplayOptions.()->Unit)?) {
    rowBuilders.add(run {
      val options = optionValues?.let { FileDisplayOptions().apply(it) } ?: FileDisplayOptions()
      createOptionItem(property, createFileOptionEditor(property, options), options)
    })
  }

  override fun files(property: ObservableFiles, optionValues: (FileDisplayOptions.() -> Unit)?) {
    rowBuilders.add(run {
      val options = optionValues?.let { FileDisplayOptions().apply(it) } ?: FileDisplayOptions()
      createOptionItem(property, createFilesOptionEditor(property, options), options)
    })
  }

  override fun checkbox(property: ObservableBoolean, options: (BooleanDisplayOptions.() -> Unit)?) {
    val displayOptions = options?.let { BooleanDisplayOptions().apply(it) }
    rowBuilders.add(createOptionItem(property, createBooleanOptionEditor(property), displayOptions))
  }

  override fun radio(property: ObservableBoolean, options: (BooleanDisplayOptions.() -> Unit)?) {
    val displayOptions = options?.let { BooleanDisplayOptions().apply(it) }
    rowBuilders.add(run {
      createOptionItem(property, createRadioButtonOptionEditor(property, displayOptions).component, displayOptions)
    })
  }

  override fun date(property: ObservableDate, options: (DateDisplayOptions.()->Unit)?) {
    rowBuilders.add(run {
      val optionValues = options?.let { DateDisplayOptions(createDateConverter()).apply(it) } ?: DateDisplayOptions(createDateConverter())
      createOptionItem(property, createDateOptionEditor(property, optionValues), optionValues)
    })
  }

  override fun numeric(property: ObservableInt, optionValues: (IntDisplayOptions.()->Unit)?) {
    rowBuilders.add(run {
      val options = optionValues?.let { IntDisplayOptions().apply(it) } ?: IntDisplayOptions()
      createOptionItem(property, createIntOptionEditor(property, options))
    })
  }

  override fun numeric(property: ObservableDouble) {
    rowBuilders.add(run {
      createOptionItem(property, createDoubleOptionEditor(property))
    })
  }
  fun money(property: ObservableMoney) {
    rowBuilders.add(run {
      createOptionItem(property, createMoneyOptionEditor(property))
    })
  }

  override fun <E: Enum<E>> dropdown(property: ObservableEnum<E>, optionValues: (DropdownDisplayOptions<E>.()->Unit)?) {
    rowBuilders.add(run {
      val options = optionValues?.let { DropdownDisplayOptions<E>().apply(it) }
      createOptionItem(property, createEnumerationOptionEditor(property, displayOptions = options), options)
    })
  }

  override fun <E: Enum<E>> radioGroup(property: ObservableEnum<E>, optionValues: (RadioGroupDisplayOptions<E>.() -> Unit)?) {
    rowBuilders.add(run {
      val options = optionValues?.let { RadioGroupDisplayOptions<E>().apply(it) }
      createOptionItem(property, createEnumerationRadioGroup(property, options), options)
    })
  }

  override fun <T> dropdown(property: ObservableChoice<T>, displayOptions: (DropdownDisplayOptions<T>.()->Unit)?) {
    rowBuilders.add(run {
      val options = displayOptions?.let { DropdownDisplayOptions<T>().apply(it) }
      createOptionItem(property, createChoiceOptionEditor(property, options), options)
    })
  }
  override fun font(property: ObservableFont, options: (FontDisplayOptions.() -> Unit)?) {
    val displayOptions = options?.let { FontDisplayOptions().apply(it) }
    rowBuilders.add(createOptionItem(property, createFontOptionEditor(property, displayOptions), displayOptions))
  }

  override fun color(property: ObservableColor, options: (ColorDisplayOptions.() -> Unit)?) {
    val displayOptions = options?.let { ColorDisplayOptions().apply(it) }
    rowBuilders.add(createOptionItem(property, createColorOptionEditor(property), displayOptions))
  }

  fun custom(property: ObservableProperty<*>, node: Node) {
    rowBuilders.add(createOptionItem(property, node))
  }

  private fun createOptionItem(property: ObservableProperty<*>, editor: Node, displayOptions: PropertyDisplayOptions<*>? = null): OptionRowBuilder {
    property.isWritable.addWatcher { evt -> editor.isDisable = !evt.newValue }
    editor.isDisable = !property.isWritable.value
    if (onRequestFocus == null) {
      onRequestFocus = { editor.requestFocus() }
    }
    return OptionRowBuilder(property, editor, getOptionLabel(property, displayOptions), displayOptions)
  }

  fun <T> add(property: ObservableProperty<T>, displayOptions: PropertyDisplayOptions<T>? = null) {
    rowBuilders.add(run {
      createOptionEditorAndLabel(property, displayOptions)
    })
  }

  private fun createOptionEditorAndLabel(option: ObservableProperty<*>, displayOptions: PropertyDisplayOptions<*>?): OptionRowBuilder {
    val editor = when (option) {
      is ObservableBoolean -> createBooleanOptionEditor(option)
      is ObservableString -> createStringOptionEditor(option)
      is ObservableEnum -> createEnumerationOptionEditor(option)
      is ObservableChoice -> createChoiceOptionEditor(option)
      is ObservableFile -> createFileOptionEditor(option)
      is ObservableFiles -> createFilesOptionEditor(option)
      is ObservableDate -> createDateOptionEditor(option)
      is ObservableInt -> createIntOptionEditor(option)
      is ObservableDouble -> createDoubleOptionEditor(option)
      is ObservableColor -> createColorOptionEditor(option)
      is ObservableFont -> createFontOptionEditor(option)
      is ObservableMoney -> createMoneyOptionEditor(option)
      is ObservableNumeric<*> -> error("Can't create editor for ObservableNumeric=${option.id}")
      is ObservableObject<*> -> error("Can't create editor for ObservableObject=${option.id}")
    }
    option.isWritable.addWatcher { evt -> editor.isDisable = !evt.newValue }
    editor.isDisable = option.isWritable.value.not()

    return OptionRowBuilder(option, editor, getOptionLabel(option, displayOptions), null)
  }

  fun createBooleanOptionEditor(option: ObservableBoolean): Node {
    return CheckBox().also {checkBox ->
      checkBox.isSelected = option.value
      checkBox.onAction = EventHandler {
        option.set(checkBox.isSelected, checkBox)
      }
      option.addWatcher { evt ->
        if (evt.trigger != checkBox) {
          checkBox.isSelected = option.value
        }
      }
    }

  }

  fun createRadioButtonOptionEditor(option: ObservableBoolean, displayOptions: BooleanDisplayOptions?): BooleanOptionRadioUi {
    return BooleanOptionRadioUi(option, displayOptions, localizer)
  }

  private fun <E: Enum<E>> createEnumerationOptionEditor(
    option: ObservableEnum<E>, displayOptions: DropdownDisplayOptions<E>? = null): Node {

    val value2string = displayOptions?.value2string ?: {
      localizer.formatText("${option.id}.value.${it.name.lowercase()}")
    }
    val key2i18n: List<Pair<E, String>> = option.allValues.map { it to value2string(it) } .toList()
    return createDropdownEditor(option, key2i18n, displayOptions)
  }

  private fun <E: Enum<E>> createEnumerationRadioGroup(
    option: ObservableEnum<E>, displayOptions: RadioGroupDisplayOptions<E>? = null
  ): Node {
    val value2string = displayOptions?.value2string ?: {
      localizer.formatText("${option.id}.value.${it.name.lowercase()}")
    }
    val buttons = option.allValues.map { value ->
      RadioButton(value2string(value)).also { button ->
        button.isSelected = option.value == value
        button.setOnAction { option.set(value, button) }
        option.addWatcher { event ->
          if (event.trigger != button) {
            button.isSelected = event.newValue == value
          }
        }
        option.isWritable.addWatcher { event -> button.isDisable = !event.newValue }
        button.isDisable = !option.isWritable.value
      }
    }
    return VBox(5.0, *buttons.toTypedArray())
  }


  fun createStringOptionEditor(property: ObservableString, displayOptions: TextDisplayOptions? = null): Node {
    val textField = when {
      property.isScreened -> PasswordField()
      displayOptions?.isMultiline == true -> TextArea().also {
        it.prefColumnCount = displayOptions.columnCount
        it.prefWidth = displayOptions.columnCount * 10.0
      }
      else -> CustomTextField().also {
        AutoCompletionTextFieldBinding(textField = it, suggestionProvider = { req ->
          property.completions(req.userText, it.caretPosition)
        }, converter = { it.displayText }).also {
          isEscCloseEnabled.bind(it.autoCompletionPopup.showingProperty().not())
        }
        displayOptions?.rightNode?.let { rightNode -> it.right = rightNode }
      }
    }

    val validatedText = textField.textProperty().validated(property.validator)
    property.isWritable.addWatcher {
      textField.isDisable = !it.newValue
      if (it.newValue) {
        validatedText.validate(textField.text ?: "", null)
      }
    }
    validatedText.addWatcher { evt ->
      property.set(evt.newValue, textField)
    }

    validatedText.validationMessage.addWatcher {
      if (it.newValue == null) {
        displayOptions?.isValid?.value = true
        textField.markValid()
        validationErrors.remove(property)
      } else {
        displayOptions?.isValid?.value = false
        textField.markInvalid()
        validationErrors[property] = it.newValue
      }
    }
    property.addWatcher {
      if (it.trigger != textField) {
        textField.text = property.value
      }
    }
    textField.text = property.value
    displayOptions?.editorStyles?.let(textField.styleClass::addAll)
    return textField
  }


  private fun createFileOptionEditor(option: ObservableFile, displayOptions: FileDisplayOptions = FileDisplayOptions()): Node {
    return SingleFileOptionEditor(option, displayOptions).node
  }

  private fun createFilesOptionEditor(option: ObservableFiles, displayOptions: FileDisplayOptions = FileDisplayOptions()): Node {
    return MultipleFilesOptionEditor(option, displayOptions).node
  }

  fun createDateOptionEditor(option: ObservableDate, displayOptions: DateDisplayOptions = DateDisplayOptions(createDateConverter())): DatePicker {
    return DatePicker(option.value).also { picker ->
      option.addWatcher { evt ->
        if (evt.trigger != picker) picker.value = evt.newValue
      }

      val textEditor = picker.editor
      val composedValidator = ValueValidator<LocalDate?> { unvalidatedValue ->
        if (unvalidatedValue.isNullOrBlank()) {
          throw ValidationException("Empty date value")
        }
        try {
          val parsedDate = displayOptions.stringConverter.fromString(unvalidatedValue)
            ?: throw ValidationException("The date $unvalidatedValue can't be parsed using the current date format")
          option.validator.invoke(ObservableEvent(option.value, parsedDate, textEditor)).onFailure { msg ->
            throw ValidationException(msg)
          }
          parsedDate
        } catch (ex: ParseException) {
          throw ValidationException("The date $unvalidatedValue can't be parsed using the current date format", ex)
        }
      }
      val validatedText = textEditor.textProperty().validated(composedValidator)
      setupValidation(option, textEditor, validatedText)

      val converter = displayOptions.stringConverter
      option.addWatcher {
        if (it.trigger != textEditor) {
          textEditor.text = converter.toString(option.value)
        }
      }

      option.isWritable.addWatcher {
        if (it.newValue) {
          validatedText.validate(textEditor.text, null)
        }
      }

      picker.valueProperty().subscribe { oldValue, newValue ->
        try {
          option.set(newValue, picker)
        } catch (ex: ValidationException) {
          validatedText.validationMessage.value = ex.message
        }
      }
      setupDisabled(option, picker.disableProperty())
      picker.converter = converter
    }
  }

  private fun createIntOptionEditor(option: ObservableInt, displayOptions: IntDisplayOptions = IntDisplayOptions()): Node {
    return Spinner<Int>().also { spinner ->
      spinner.isEditable = true
      val valueFactory = SpinnerValueFactory.IntegerSpinnerValueFactory(displayOptions.minValue, displayOptions.maxValue, option.value)
      spinner.valueFactory = valueFactory
      spinner.valueProperty().subscribe { oldValue, newValue ->
        option.set(newValue, spinner)
      }
      option.addWatcher {
        if (it.trigger != spinner) {
          valueFactory.value = it.newValue
        }
      }
    }
  }

  private fun <T> setupDisabled(property: ObservableProperty<T>, editorDisabled: BooleanProperty) {
    editorDisabled.set(property.isWritable.value.not())
    property.isWritable.addWatcher { evt -> editorDisabled.set(!evt.newValue) }
  }

  private fun <T> setupValidation(property: ObservableProperty<T>, textField: TextField, validatedText: ValidatedObservable<T>) {
    validatedText.validationMessage.addWatcher {
      if (it.newValue == null) {
        textField.markValid()
        validationErrors.remove(property)
      } else {
        textField.markInvalid()
        validationErrors[property] = it.newValue
      }
    }
    validatedText.addWatcher { evt ->
      evt.newValue?.let {
        property.set(it, textField)
      }
    }
  }

  private fun createDoubleOptionEditor(property: ObservableDouble): Node {
    return TextField().also { textField ->
      val validatedText = textField.textProperty().validated(DoubleValidator)
      setupValidation(property, textField, validatedText)
      property.addWatcher {
        if (it.trigger != textField) {
          textField.text = it.newValue.toString()
        }
      }

      setupDisabled(property, textField.disableProperty())
      textField.text = property.value.toString()
    }
  }

  fun createMoneyOptionEditor(property: ObservableMoney): Node {
    return TextField().also { textField ->
      val validatedText = textField.textProperty().validated(MoneyValidator)
      setupValidation(property, textField, validatedText)
      property.addWatcher {
        if (it.trigger != textField) {
          textField.text = it.newValue.toString()
        }
      }
      setupDisabled(property, textField.disableProperty())
      textField.text = property.value.toString()
    }
  }

  private fun _createIntOptionEditor(option: ObservableInt): Node {
    return TextField().also { textField ->
      val validatedText = textField.textProperty().validated(option.validator)
      option.isWritable.addWatcher {
        if (it.newValue) {
          validatedText.validate(textField.text, null)
        }
      }
      validatedText.addWatcher { evt ->
        evt.newValue?.let {option.set(it, textField)}
      }
      validatedText.validationMessage.addWatcher {
        if (it.newValue == null) {
          textField.markValid()
        } else {
          textField.markInvalid()
        }
      }
      option.addWatcher {
        if (it.trigger != textField) {
          textField.text = option.value.toString()
        }
      }
      textField.text = option.value.toString()
    }
  }

  fun createColorOptionEditor(option: ObservableColor): Node {
    return ColorPicker(option.value?.javaFXColor ?: Color.WHITE).also { picker ->
      picker.customColors.addAll(GPColorChooser.getRecentColorsOption().values.map { ColorOption.Util.awtColorToFxColor(it) }.toList())
      option.addWatcher { evt ->
        if (evt.trigger != picker) picker.value = evt.newValue?.javaFXColor
      }
      picker.valueProperty().subscribe { _, newValue ->
        option.set(Style.Color.parse(ColorOption.Util.getColor(newValue)), picker)
        GPColorChooser.addRecentColor(ColorOption.Util.fxColorToAwtColor(newValue))
      }
    }
  }
  /**
   * Creates a font editor: a dropdown with the font families and a slider with the font sizes.
   */
  private fun createFontOptionEditor(property: ObservableFont, displayOptions: FontDisplayOptions? = null): Node {
    val sizes = FontSpec.Size.entries

    // The current family may be missing from the list of the available families, e.g. the default "Dialog" is
    // a logical font that JavaFX does not know. We add it, so that it is shown and can be chosen again.
    // An empty family means the default font, and the dropdown shows it as the prompt text.
    val familyList = FXCollections.observableArrayList(property.families)
    property.value?.family?.takeIf { it.isNotBlank() && it !in familyList }?.let { familyList.add(0, it) }
    val families = ComboBox(familyList).apply {
      value = property.value?.family?.takeIf { it.isNotBlank() }
      promptText = displayOptions?.defaultFamilyText ?: RootLocalizer.formatText("default")
      maxWidth = Double.MAX_VALUE
    }
    val slider = Slider(0.0, sizes.lastIndex.toDouble(), (property.value?.size ?: FontSpec.Size.NORMAL).ordinal.toDouble()).apply {
      majorTickUnit = 1.0
      minorTickCount = 0
      isSnapToTicks = true
      isShowTickMarks = true
      isShowTickLabels = true
      labelFormatter = object : StringConverter<Double>() {
        override fun toString(value: Double) =
          sizes.getOrNull(value.roundToInt())?.let { property.sizeLabels[it] ?: it.name } ?: ""
        override fun fromString(string: String) = 0.0
      }
    }
    val editor = VBox(5.0, families, slider)

    var isUpdatingEditors = false
    val updateProperty = {
      if (!isUpdatingEditors) {
        // The slider value changes continuously while it is dragged, but the property gets only the snapped sizes,
        // and the property ignores the values that are equal to the current one.
        property.set(FontSpec(families.value ?: "", sizes[slider.value.roundToInt()]), editor)
      }
    }
    families.valueProperty().addListener { _, _, _ -> updateProperty() }
    slider.valueProperty().addListener { _, _, _ -> updateProperty() }
    property.addWatcher { event ->
      if (event.trigger != editor) {
        isUpdatingEditors = true
        try {
          families.value = event.newValue?.family?.takeIf { it.isNotBlank() }
          slider.value = (event.newValue?.size ?: FontSpec.Size.NORMAL).ordinal.toDouble()
        } finally {
          isUpdatingEditors = false
        }
      }
    }
    setupDisabled(property, editor.disableProperty())
    return editor
  }

  private fun createNoEditor(option: GPOption<*>) = Label(option.value?.toString())


  private fun getOptionLabel(option: ObservableProperty<*>, displayOptions: PropertyDisplayOptions<*>?) = displayOptions?.labelText ?: localizer.formatText("${option.id}.label")

  inner class OptionRowBuilder(
    val option: ObservableProperty<*>,
    val editor: Node,
    val label: String?,
    val options: PropertyDisplayOptions<*>?
  ): RowBuilder {
    private fun createLabel(item: OptionRowBuilder): Label {
      return Label(item.label).also {
        it.styleClass.add("label")
      }
    }

    override fun build(grid: GridPane, idx: Int): Int {
      var resultRow = idx
      if (label != null) {
        val label = createLabel(this)
        when (options?.labelPosition ?: LabelPosition.LEFT) {
          LabelPosition.LEFT -> {
            grid.add(label, 0, idx)
            GridPane.setHgrow(label, Priority.NEVER)
            GridPane.setHalignment(label, options?.labelHAlignment ?: HPos.RIGHT)
          }
          LabelPosition.ABOVE -> {
            grid.add(label, 0, idx, grid.columnCount, 1)
            GridPane.setHgrow(label, Priority.NEVER)
            GridPane.setHalignment(label, options?.labelHAlignment ?: HPos.LEFT)
            resultRow++
          }
        }

        if (editor is Region) {
          editor.minWidth = MIN_COLUMN_WIDTH
          editor.maxWidth = Double.MAX_VALUE
        }
        val valign = options?.labelVAlignment ?: run {
          if (editor is TextArea) {
            VPos.TOP
          } else VPos.CENTER
        }
        GridPane.setValignment(label, valign)
        label.labelFor = editor
        HBox(editor).also {hbox ->
          HBox.setHgrow(editor, Priority.ALWAYS)

          getOptionHelpUrl(option)?.let { url ->
            hbox.children.add(createButton(OpenUrlAction(url), onlyIcon = true)?.also {
              it.styleClass.add("btn-help-url")
            })
          }
          when (options?.labelPosition ?: LabelPosition.LEFT) {
            LabelPosition.LEFT -> {
              grid.add(hbox, 1, idx)
              GridPane.setHgrow(hbox, Priority.SOMETIMES)
            }
            LabelPosition.ABOVE -> {
              grid.add(hbox, 0, resultRow, grid.columnCount, 1)
              GridPane.setHgrow(hbox, Priority.ALWAYS)
            }
          }
        }

        if (idx == 0) {
          grid.focusedProperty().addListener { _, oldValue, newValue ->
            if (!oldValue && newValue) {
              editor.requestFocus()
            }
          }
        }
      }
      return resultRow
    }
  }

  inner class LabelRowBuilder(val text: String, val styleClass: String, val isFillWidth: Boolean = false): RowBuilder {
    override fun build(grid: GridPane, rowNum: Int): Int {
      val label = Label(text).also {
        it.styleClass.add(styleClass)
        if (isFillWidth) {
          it.maxWidth = Double.MAX_VALUE
        }
        if (rowBuilders.firstOrNull() === this) {
          it.styleClass.add("first")
        }
      }
      gridPane.add(label, 0, rowNum, 2, 1)
      return rowNum
    }
  }

  inner class ObservableLabelRowBuilder(private val text: ObservableString): RowBuilder {
    override fun build(grid: GridPane, rowNum: Int): Int {
      val label = Label(text.value).also { it.styleClass.add("label") }
      text.addWatcher { label.text = it.newValue }
      gridPane.add(label, 0, rowNum, 2, 1)
      return rowNum
    }
  }

  inner class CustomRowBuilder(private val node: Node, private val labelText: String?): RowBuilder {
    override fun build(grid: GridPane, rowNum: Int): Int {
      if (labelText == null) {
        grid.add(node, 0, rowNum, 2, 1)
      } else {
        val label = Label(labelText).also { it.styleClass.add("label") }
        grid.add(label, 0, rowNum)
        GridPane.setHalignment(label, HPos.RIGHT)
        GridPane.setValignment(label, VPos.TOP)
        grid.add(node, 1, rowNum)
        GridPane.setHgrow(node, Priority.ALWAYS)
      }
      if (node is Region) {
        node.minWidth = MIN_COLUMN_WIDTH
        node.maxWidth = Double.MAX_VALUE
      }
      return rowNum
    }
  }

  private fun getOptionHelpUrl(option: ObservableProperty<*>) = localizer.formatTextOrNull("${option.id}.helpUrl")

}

/**
 * The root DSL element for building a property pane:
 *
 * properties {
 * ...
 * }
 */
fun properties(i18n: Localizer = RootLocalizer, code: PropertyPaneBuilderImpl.()->Unit): Pane = PropertySheetBuilder(i18n).pane(code).node

/**
 * Builds a property pane, as [properties] does, and adds the code that disposes the pane, see
 * [PropertyPaneBuilderImpl.dispose], to [disposer]. The owner of the pane calls [Disposer.dispose] when the pane is
 * not needed anymore, so that the options remove the listeners they added to update the pane editors.
 */
fun properties(i18n: Localizer = RootLocalizer, disposer: Disposer, code: PropertyPaneBuilderImpl.()->Unit): Pane =
  properties(i18n) {
    disposer.add { this.dispose() }
    code()
  }

/**
 * Collects the code that releases the resources bound to the lifetime of some UI, e.g. the property panes built with
 * [properties], and runs it when the UI is not needed anymore.
 */
class Disposer {
  private val disposers = mutableListOf<Runnable>()

  fun add(disposer: Runnable) {
    disposers.add(disposer)
  }

  /**
   * Runs the collected code and forgets it, so the disposer can collect the code of the next UI. If some code
   * throws an exception, the exception is logged and the rest of the code still runs.
   */
  fun dispose() {
    val disposers = this.disposers.toList()
    this.disposers.clear()
    disposers.forEach {
      try {
        it.run()
      } catch (ex: Exception) {
        DISPOSER_LOGGER.error("Failed to dispose", exception = ex)
      }
    }
  }
}

private val DISPOSER_LOGGER = GPLogger.create("App.Disposer")
/**
 * Provides a small DSL for building a property sheet.
 */
class PropertySheetBuilder(private val localizer: Localizer) {

  fun pane(code: PropertyPaneBuilderImpl.()->Unit): PropertySheet {
    val gridPane = PropertyPane().also {
      it.styleClass.add("property-pane")
      it.stylesheets.add("/biz/ganttproject/app/PropertySheet.css")
    }
    gridPane.columnConstraints.add(ColumnConstraints().also {
      it.isFillWidth = true
    })
    val paneBuilder = PropertyPaneBuilderImpl(localizer, gridPane).apply(code)
    var rowNum = 1
    paneBuilder.rowBuilders.forEachIndexed { _, builder ->
      rowNum = builder.build(gridPane, rowNum) + 1
    }
    gridPane.focusedProperty().addListener { _, _, newValue ->
      if (newValue) {
        paneBuilder.onRequestFocus?.invoke()
      }
    }
    return PropertySheet(gridPane, paneBuilder.validationErrors, paneBuilder.isEscCloseEnabled)
  }


  fun createPropertySheet(options: List<ObservableProperty<*>>): PropertySheet {
    return pane {
      options.forEach {
        add(it)
      }
    }
  }
}


class PropertyPane : GridPane() {
  init {
    vgap = 5.0
    hgap = 10.0
    //padding = Insets(5.0, 15.0, 5.0, 15.0)
    styleClass.add("property-pane")
  }
}

private fun Node.markValid() {
  this.styleClass.remove("validation-error")
  this.effect = null
}

private fun Node.markInvalid() {
  if (!this.styleClass.contains("validation-error")) {
    this.styleClass.add("validation-error")
    this.effect = InnerShadow(10.0, Color.RED)
  }
}

private class OpenUrlAction(private val url: String): GPAction("help.openUrl") {
  override fun actionPerformed(e: ActionEvent?) {
    BrowserControl.displayURL(url)
  }
}


/**
 * Validator that checks if the text input can be parsed as a monetary value, using the currently chosen locale settings.
 */
object MoneyValidator: ValueValidator<BigDecimal> {
  private val format: NumberFormat = NumberFormat.getNumberInstance(getCurrentLocale()).also {
    (it as DecimalFormat).isParseBigDecimal = true
  }

  override fun parse(text: String): BigDecimal =
    try {
      if (text.isBlank()) BigDecimal.ZERO
      else {
        val trimmed = text.trim()
        val pos = ParsePosition(0)
        val num = format.parse(trimmed, pos)
        if (pos.index != trimmed.length || pos.errorIndex != -1) {
          throw ValidationException("Failed to parse $text using current currency format")
        }
        num as BigDecimal
      }
    } catch (ex: ParseException) {
      ex.printStackTrace()
      throw ValidationException(ex)
    }
}

/**
 * Validator that checks if the text input can be parsed as a decimal value, using the currently chosen locale settings.
 */
object DoubleValidator: ValueValidator<Double> {
  private val format: NumberFormat = NumberFormat.getNumberInstance(getCurrentLocale())

  override fun parse(text: String): Double =
    try {
      if (text.isBlank()) 0.0 else format.parse(text).toDouble()
    } catch (ex: ParseException) {
      ex.printStackTrace()
      throw ValidationException(ex)
    }
}

/**
 * A JavaFX UI component for boolean options represented as radio buttons.
 * Similar to OptionsPageBuilder.BooleanOptionRadioUi but for JavaFX.
 */
class BooleanOptionRadioUi(option: ObservableBoolean, displayOptions: BooleanDisplayOptions?, localizer: Localizer) {
  val yesButton = RadioButton(displayOptions?.yesLabel ?: localizer.formatText("${option.id}.yes")).also { radio ->
    radio.isSelected = option.value
    radio.onAction = EventHandler {
      if (!option.value) {
        option.set(true, radio)
      }
    }
  }

  val noButton = RadioButton(displayOptions?.noLabel ?: localizer.formatText("${option.id}.no")).also { radio ->
    radio.isSelected = !option.value
    radio.onAction = EventHandler {
      if (option.value) {
        option.set(false, radio)
      }
    }
  }

  val component: Node
    get() = VBox(5.0, yesButton, noButton)

  init {
    val toggleGroup = ToggleGroup()
    yesButton.toggleGroup = toggleGroup
    noButton.toggleGroup = toggleGroup

    option.addWatcher { evt ->
      if (evt.trigger != yesButton && evt.trigger != noButton) {
        yesButton.isSelected = evt.newValue
        noButton.isSelected = !evt.newValue
      }
    }
  }
}
