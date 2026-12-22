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
import biz.ganttproject.app.RootLocalizer
import biz.ganttproject.app.properties
import biz.ganttproject.core.model.task.TaskDefaultColumn
import biz.ganttproject.core.option.BooleanOption
import biz.ganttproject.core.option.GPOptionGroup
import biz.ganttproject.core.option.ObservableChoice
import biz.ganttproject.ganttview.ShowHideListCell
import biz.ganttproject.ganttview.ShowHideListItem
import javafx.collections.FXCollections
import javafx.scene.Node
import javafx.scene.control.CheckBox
import javafx.scene.control.Label
import javafx.scene.control.ListView
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.layout.HBox
import javafx.scene.layout.Pane
import javafx.scene.layout.Priority
import javafx.scene.layout.VBox
import javafx.util.StringConverter
import net.sourceforge.ganttproject.GanttProject
import net.sourceforge.ganttproject.ResourceDefaultColumn
import net.sourceforge.ganttproject.io.CSVOptions

/**
 * Settings page "Spreadsheets" with the CSV format options and the lists of the exported task and resource fields.
 */
class ExportCsvOptionPageProvider : OptionPageProviderBase("impex.csv"), FxUiComponent {
  // The page built in the currently open settings dialog, if the user opened this page there.
  private var page: ExportCsvOptionPageFx? = null

  override fun getOptionGroups(): Array<GPOptionGroup> = emptyArray()

  override fun buildNode(): Node {
    val csvOptions = (project as? GanttProject)?.ganttOptions?.csvOptions ?: return Pane()
    return ExportCsvOptionPageFx(csvOptions).also { page = it }.node
  }

  override fun commit() {
    page?.commit()
    page = null
  }

  override fun rollback() {
    page = null
  }
}

/**
 * The page edits a draft of the options, and [commit] writes the draft into [csvOptions].
 */
class ExportCsvOptionPageFx(private val csvOptions: CSVOptions) {
  // The fixed width choice has no delimiter character.
  internal data class Delimiter(val value: String?, val label: String)

  /**
   * A task or resource field that may be exported.
   */
  internal class ExportField(private val option: BooleanOption, val title: String) {
    var isExported: Boolean = option.value == true

    fun toggle() {
      isExported = !isExported
    }

    fun commit() {
      if (option.value != isExported) {
        option.value = isExported
      }
    }
  }

  internal val delimiter: ObservableChoice<Delimiter>
  internal val quote = createChoice("csv.quote", listOf("'", "\""),
    if (csvOptions.sSeparatedTextChar == "\"") "\"" else "'") { it }

  internal val taskFields = csvOptions.taskOptions.values.map {
    ExportField(it, TaskDefaultColumn.find(it.id)?.getName() ?: RootLocalizer.formatText(it.id))
  }
  internal val resourceFields = csvOptions.resourceOptions.values.map {
    ExportField(it, ResourceDefaultColumn.find(it.id)?.getName() ?: RootLocalizer.formatText(it.id))
  }

  init {
    val fixedWidth = Delimiter(null, RootLocalizer.formatText("fixedWidth"))
    val delimiters = mutableListOf(
      fixedWidth,
      Delimiter(":", RootLocalizer.formatText("doubledot")),
      Delimiter(";", RootLocalizer.formatText("dotComa")),
      Delimiter(",", RootLocalizer.formatText("coma"))
    )
    val selected = if (csvOptions.bFixedSize) fixedWidth else {
      // The options file may specify some other delimiter. We show it as is, so that it is not lost on commit.
      delimiters.find { it.value == csvOptions.sSeparatedChar }
        ?: Delimiter(csvOptions.sSeparatedChar, csvOptions.sSeparatedChar).also { delimiters.add(it) }
    }
    delimiter = createChoice("csv.delimiter", delimiters, selected) { it.label }
  }

  val node: Pane = properties {
    title("optionPage.impex.csv.group.csv.label")
    dropdown(quote) { labelText = RootLocalizer.formatText("textSeparator") }
    dropdown(delimiter) { labelText = RootLocalizer.formatText("separatedFields") }
    custom(HBox(20.0,
      createFieldsPane("taskFields", taskFields),
      createFieldsPane("resFields", resourceFields)
    ))
  }

  fun commit() {
    csvOptions.sSeparatedTextChar = quote.value
    csvOptions.bFixedSize = delimiter.value.value == null
    // The import and export code needs a delimiter character even if the width is fixed.
    csvOptions.sSeparatedChar = delimiter.value.value ?: ","
    (taskFields + resourceFields).forEach { it.commit() }
  }

  private fun createFieldsPane(titleKey: String, fields: List<ExportField>): Node {
    val title = Label(RootLocalizer.formatText(titleKey)).apply {
      styleClass.add("title")
      maxWidth = Double.MAX_VALUE
    }
    val list = createFieldsList(fields)
    return VBox(5.0, title, list).also {
      VBox.setVgrow(list, Priority.ALWAYS)
      HBox.setHgrow(it, Priority.ALWAYS)
    }
  }

  private fun createFieldsList(fields: List<ExportField>) = ListView(FXCollections.observableArrayList(fields)).apply {
    styleClass.add("export-fields")
    prefHeight = 350.0
    setCellFactory {
      ShowHideListCell(
        converter = { field: ExportField ->
          ShowHideListItem({ field.title }, { field.isExported }, { field.toggle() })
        },
        iconVisible = createCheckBoxIcon(true),
        iconHidden = createCheckBoxIcon(false)
      )
    }
    // Space toggles the selected field, the same as clicking its checkbox.
    addEventHandler(KeyEvent.KEY_PRESSED) { evt ->
      if (evt.code == KeyCode.SPACE) {
        selectionModel.selectedItem?.let {
          it.toggle()
          refresh()
        }
        evt.consume()
      }
    }
  }
}

// The checkbox only shows the state. The list cell handles the clicks and replaces the checkbox.
private fun createCheckBoxIcon(isChecked: Boolean) = CheckBox().apply {
  isSelected = isChecked
  isMouseTransparent = true
  isFocusTraversable = false
}

private fun <T> createChoice(id: String, values: List<T>, selected: T, label: (T) -> String) =
  ObservableChoice(id, selected, values, object : StringConverter<T>() {
    override fun toString(value: T?): String = value?.let(label) ?: ""
    override fun fromString(text: String?): T? = values.firstOrNull { label(it) == text }
  })
