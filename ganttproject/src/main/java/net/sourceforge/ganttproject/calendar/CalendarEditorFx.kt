/*
Copyright 2026 BarD Software s.r.o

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
package net.sourceforge.ganttproject.calendar

import biz.ganttproject.app.DialogController
import biz.ganttproject.app.FrameStyle
import biz.ganttproject.app.RootLocalizer
import biz.ganttproject.app.dialog
import biz.ganttproject.app.setSwingBackground
import biz.ganttproject.core.calendar.CalendarEvent
import javafx.beans.property.ReadOnlyObjectWrapper
import javafx.collections.FXCollections
import javafx.collections.ListChangeListener
import javafx.collections.ObservableList
import javafx.geometry.Insets
import javafx.geometry.Side
import javafx.scene.control.*
import javafx.scene.control.cell.ComboBoxTableCell
import javafx.scene.control.cell.TextFieldTableCell
import javafx.util.StringConverter
import net.sourceforge.ganttproject.gui.AbstractTableAndActionsComponentFx
import net.sourceforge.ganttproject.gui.TableView2TableActionsModel
import net.sourceforge.ganttproject.language.GanttLanguage
import org.controlsfx.control.tableview2.TableView2
import org.w3c.util.DateParser
import java.text.ParseException
import java.time.LocalDate
import java.util.*
import javafx.scene.paint.Color as FxColor
import java.awt.Color as AwtColor

/** JavaFX editor for the one-off and recurring calendar events. */
class CalendarEditorFx(initialEvents: Collection<CalendarEvent>, private val onChange: () -> Unit = {}) : TabPane() {
  private val oneOffEvents = FXCollections.observableArrayList(initialEvents.filterNot { it.isRecurring })
  private val recurringEvents = FXCollections.observableArrayList(initialEvents.filter { it.isRecurring })
  private var isUpdatingEvents = false

  init {
    stylesheets.addAll("/biz/ganttproject/app/tables.css", "/biz/ganttproject/app/buttons.css")
    minHeight = 250.0
    // Sorting a table column reorders the backing list in place and fires a permutation-only change,
    // which does not modify the calendar contents and must not be reported as an edit.
    val contentChangeListener = ListChangeListener<CalendarEvent> { change ->
      if (isUpdatingEvents) return@ListChangeListener
      var isContentChanged = false
      while (change.next()) {
        if (!change.wasPermutated()) {
          isContentChanged = true
        }
      }
      if (isContentChanged) onChange()
    }
    oneOffEvents.addListener(contentChangeListener)
    recurringEvents.addListener(contentChangeListener)
    tabs.addAll(
      createTab("calendar.editor.tab.oneoff.title", false, oneOffEvents),
      createTab("calendar.editor.tab.recurring.title", true, recurringEvents)
    )
  }

  val events: List<CalendarEvent>
    get() = oneOffEvents.toList() + recurringEvents.toList()

  fun setEvents(events: Collection<CalendarEvent>) {
    isUpdatingEvents = true
    try {
      oneOffEvents.setAll(events.filterNot { it.isRecurring })
      recurringEvents.setAll(events.filter { it.isRecurring })
    } finally {
      isUpdatingEvents = false
    }
  }

  private fun createTab(titleKey: String, recurring: Boolean, events: ObservableList<CalendarEvent>): Tab {
    val table = TableView2(events).apply {
      isEditable = true
      selectionModel.selectionMode = SelectionMode.MULTIPLE
      columnResizePolicy = TableView.CONSTRAINED_RESIZE_POLICY
      prefHeight = 250.0
      minHeight = 150.0
      columns.addAll(dateColumn(recurring), summaryColumn(), typeColumn(), colorColumn())
    }
    val model = object : TableView2TableActionsModel<CalendarEvent>(table) {
      override fun delete(indices: IntArray) {
        indices.sortedDescending().forEach { if (it in events.indices) events.removeAt(it) }
      }

      override fun onAdd() = showDatePicker(recurring, events)

      // The table is bound to the observable list of events, so it refreshes itself.
      override fun refreshTable() {}
    }
    val content = AbstractTableAndActionsComponentFx(table, model, hasNewItemRow = false).createDefaultLayout(Side.BOTTOM).apply {
      padding = Insets(5.0)
    }
    return Tab(RootLocalizer.formatText(titleKey), content).apply { isClosable = false }
  }

  private fun dateColumn(recurring: Boolean): TableColumn<CalendarEvent, Date> {
    val format = if (recurring) GanttLanguage.getInstance().recurringDateFormat else GanttLanguage.getInstance().shortDateFormat
    val converter = object : StringConverter<Date>() {
      override fun toString(value: Date?): String = value?.let { format.format(it) } ?: ""
      override fun fromString(value: String?): Date? = try {
        value?.takeIf { it.isNotBlank() }?.let { format.parse(it) }
      } catch (_: ParseException) {
        null
      }
    }
    return TableColumn<CalendarEvent, Date>(RootLocalizer.formatText("calendar.editor.column.dates.title")).apply {
      prefWidth = 120.0
      setCellValueFactory { ReadOnlyObjectWrapper(it.value.date) }
      cellFactory = TextFieldTableCell.forTableColumn(converter)
      setOnEditCommit { event ->
        event.newValue?.let { replace(event.tablePosition.row, event.rowValue, date = it) }
      }
    }
  }

  private fun summaryColumn(): TableColumn<CalendarEvent, String> =
    TableColumn<CalendarEvent, String>(RootLocalizer.formatText("calendar.editor.column.summary.title")).apply {
      prefWidth = 180.0
      setCellValueFactory { ReadOnlyObjectWrapper(it.value.title ?: "") }
      cellFactory = TextFieldTableCell.forTableColumn()
      setOnEditCommit { event -> replace(event.tablePosition.row, event.rowValue, title = event.newValue) }
    }

  private fun typeColumn(): TableColumn<CalendarEvent, CalendarEvent.Type> =
    TableColumn<CalendarEvent, CalendarEvent.Type>(RootLocalizer.formatText("calendar.editor.column.type.title")).apply {
      prefWidth = 130.0
      setCellValueFactory { ReadOnlyObjectWrapper(it.value.type) }
      cellFactory = ComboBoxTableCell.forTableColumn(object : StringConverter<CalendarEvent.Type>() {
        override fun toString(value: CalendarEvent.Type?): String = value?.let(::eventTypeText) ?: ""
        override fun fromString(value: String?): CalendarEvent.Type? = CalendarEvent.Type.values().firstOrNull { eventTypeText(it) == value }
      }, *CalendarEvent.Type.values())
      setOnEditCommit { event -> replace(event.tablePosition.row, event.rowValue, type = event.newValue) }
    }

  // CalendarEvent stores an AWT colour; the table works with JavaFX colours and converts at the model boundary.
  private fun colorColumn(): TableColumn<CalendarEvent, FxColor?> =
    TableColumn<CalendarEvent, FxColor?>(RootLocalizer.formatText("calendar.editor.column.color.title")).apply {
      prefWidth = 80.0
      setCellValueFactory { ReadOnlyObjectWrapper(it.value.color?.toFxColor()) }
      setCellFactory {
        object : TableCell<CalendarEvent, FxColor?>() {
          private val picker = ColorPicker()
          // ColorPicker fires onAction on programmatic value changes too, so we ignore the ones made in updateItem.
          private var isUpdatingPicker = false

          init {
            picker.maxWidth = Double.MAX_VALUE
            picker.setOnAction {
              if (!isUpdatingPicker && index >= 0 && index < tableView.items.size) {
                val old = tableView.items[index]
                tableView.items[index] = old.withColor(picker.value)
              }
            }
          }

          override fun updateItem(item: FxColor?, empty: Boolean) {
            super.updateItem(item, empty)
            graphic = if (empty) null else picker.also {
              isUpdatingPicker = true
              try {
                // A null colour is only displayed as gray; it stays null until the user picks a colour.
                it.value = item ?: FxColor.GRAY
              } finally {
                isUpdatingPicker = false
              }
            }
          }
        }
      }
    }

  private fun replace(row: Int, event: CalendarEvent, date: Date? = event.date, title: String? = event.title,
                      type: CalendarEvent.Type = event.type) {
    val items = if (event.isRecurring) recurringEvents else oneOffEvents
    if (row in items.indices) {
      items[row] = CalendarEvent.newEvent(date, event.isRecurring, type, title, event.color)
    }
  }

  private fun showDatePicker(recurring: Boolean, events: ObservableList<CalendarEvent>) {
    val picker = MultiDatePicker().apply {
      initialize(LocalDate.now())
    }
    dialog(RootLocalizer.formatText("calendar.editor.datePickerDialog.title"), "calendar.event.add") { controller: DialogController ->
      controller.frameStyle = FrameStyle.NO_FRAME
      controller.addStyleSheet("/biz/ganttproject/app/Dialog.css")
      controller.addStyleClass("dlg")
      controller.setContent(picker.popupContent)
      controller.setSwingBackground()
      controller.setupButton(ButtonType.APPLY) { button ->
        button.styleClass.add("btn-attention")
        button.text = RootLocalizer.formatText("add")
        button.setOnAction {
          picker.selectedDates.forEach { selected ->
            val date = DateParser.toJavaDate(selected)
            if (events.none { it.date?.let(DateParser::toLocalDate) == selected }) {
              events.add(CalendarEvent.newEvent(date, recurring, CalendarEvent.Type.HOLIDAY, "", null))
            }
          }
          controller.hide()
        }
      }
    }
  }

  private fun eventTypeText(type: CalendarEvent.Type) =
    GanttLanguage.getInstance().getText("calendar.editor.column.type.value.${type.name.lowercase()}")

  private fun CalendarEvent.withColor(color: FxColor) = CalendarEvent.newEvent(date, isRecurring, type, title, color.toAwtColor())

  private fun AwtColor.toFxColor() = FxColor.rgb(red, green, blue, alpha / 255.0)
  private fun FxColor.toAwtColor() = AwtColor(red.toFloat(), green.toFloat(), blue.toFloat(), opacity.toFloat())
}
