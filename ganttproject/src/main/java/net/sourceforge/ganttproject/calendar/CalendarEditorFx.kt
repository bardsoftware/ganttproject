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
import biz.ganttproject.app.FXThread
import biz.ganttproject.app.FrameStyle
import biz.ganttproject.app.RootLocalizer
import biz.ganttproject.app.dialog
import biz.ganttproject.core.calendar.CalendarEvent
import biz.ganttproject.createButton
import javafx.beans.property.ReadOnlyObjectWrapper
import javafx.collections.FXCollections
import javafx.collections.ListChangeListener
import javafx.collections.ObservableList
import javafx.geometry.Insets
import javafx.scene.control.ButtonType
import javafx.scene.control.ColorPicker
import javafx.scene.control.ContentDisplay
import javafx.scene.control.SelectionMode
import javafx.scene.control.Tab
import javafx.scene.control.TabPane
import javafx.scene.control.TableCell
import javafx.scene.control.TableColumn
import javafx.scene.control.TableView
import javafx.scene.control.cell.ComboBoxTableCell
import javafx.scene.control.cell.TextFieldTableCell
import javafx.scene.layout.BorderPane
import javafx.scene.layout.HBox
import javafx.scene.paint.Color as FxColor
import javafx.util.StringConverter
import net.sourceforge.ganttproject.action.GPAction
import net.sourceforge.ganttproject.language.GanttLanguage
import java.awt.Color as AwtColor
import java.text.ParseException
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date

/** JavaFX editor for the one-off and recurring calendar events. */
class CalendarEditorFx(initialEvents: Collection<CalendarEvent>, private val onChange: () -> Unit = {}) : TabPane() {
  private val oneOffEvents = FXCollections.observableArrayList(initialEvents.filterNot { it.isRecurring })
  private val recurringEvents = FXCollections.observableArrayList(initialEvents.filter { it.isRecurring })
  private var isUpdatingEvents = false

  init {
    stylesheets.addAll("/biz/ganttproject/app/tables.css", "/biz/ganttproject/app/buttons.css")
    minHeight = 250.0
    oneOffEvents.addListener(ListChangeListener { if (!isUpdatingEvents) onChange() })
    recurringEvents.addListener(ListChangeListener { if (!isUpdatingEvents) onChange() })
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
    val table = TableView<CalendarEvent>(events).apply {
      isEditable = true
      selectionModel.selectionMode = SelectionMode.MULTIPLE
      columnResizePolicy = TableView.CONSTRAINED_RESIZE_POLICY
      prefHeight = 250.0
      minHeight = 150.0
      columns.addAll(dateColumn(recurring), summaryColumn(), typeColumn(), colorColumn())
    }
    // GPAction handlers run on the Swing thread, so we switch back to the FX thread.
    val addAction = GPAction.create("add") {
      FXThread.runLater { showDatePicker(recurring, events) }
    }.also { it.putValue(GPAction.TEXT_DISPLAY, ContentDisplay.TEXT_ONLY) }

    val deleteAction = GPAction.create("delete") {
      FXThread.runLater { events.removeAll(table.selectionModel.selectedItems.toList()) }
    }.also { it.putValue(GPAction.TEXT_DISPLAY, ContentDisplay.TEXT_ONLY) }

    val add = createButton(addAction, onlyIcon = false).apply { styleClass.add("btn-regular") }
    val delete = createButton(deleteAction, onlyIcon = false).apply { styleClass.add("btn-regular") }
    val actions = HBox(6.0, add, delete).apply { padding = Insets(5.0, 0.0, 0.0, 0.0) }
    val content = BorderPane(table).apply { bottom = actions; padding = Insets(5.0) }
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

  private fun colorColumn(): TableColumn<CalendarEvent, AwtColor?> =
    TableColumn<CalendarEvent, AwtColor?>(RootLocalizer.formatText("calendar.editor.column.color.title")).apply {
      prefWidth = 80.0
      setCellValueFactory { ReadOnlyObjectWrapper(it.value.color) }
      setCellFactory {
        object : TableCell<CalendarEvent, AwtColor?>() {
          private val picker = ColorPicker()
          // ColorPicker fires onAction on programmatic value changes too, so we ignore the ones made in updateItem.
          private var isUpdatingPicker = false

          init {
            picker.maxWidth = Double.MAX_VALUE
            picker.setOnAction {
              if (!isUpdatingPicker && index >= 0 && index < tableView.items.size) {
                val old = tableView.items[index]
                tableView.items[index] = old.withColor(picker.value.toAwtColor())
              }
            }
          }

          override fun updateItem(item: AwtColor?, empty: Boolean) {
            super.updateItem(item, empty)
            graphic = if (empty) null else picker.also {
              isUpdatingPicker = true
              try {
                // A null colour is only displayed as gray; it stays null until the user picks a colour.
                it.value = item?.toFxColor() ?: FxColor.GRAY
              } finally {
                isUpdatingPicker = false
              }
            }
          }
        }
      }
    }

  private fun replace(row: Int, event: CalendarEvent, date: Date? = event.date, title: String? = event.title,
                      type: CalendarEvent.Type = event.type, color: AwtColor? = event.color) {
    val items = if (event.isRecurring) recurringEvents else oneOffEvents
    if (row in items.indices) {
      items[row] = CalendarEvent.newEvent(date, event.isRecurring, type, title, color)
    }
  }

  private fun showDatePicker(recurring: Boolean, events: ObservableList<CalendarEvent>) {
    val picker = MultiDatePicker().apply { value = LocalDate.now() }
    dialog(RootLocalizer.formatText("calendar.editor.datePickerDialog.title"), "calendar.event.add") { controller: DialogController ->
      controller.frameStyle = FrameStyle.NO_FRAME
      controller.addStyleSheet("/biz/ganttproject/app/Dialog.css")
      controller.addStyleSheet("/biz/ganttproject/lib/MultiDatePicker.css")
      controller.addStyleClass("dlg")
      controller.setContent(picker.popupContent)
      controller.setupButton(ButtonType.APPLY) { button ->
        button.styleClass.add("btn-attention")
        button.text = RootLocalizer.formatText("add")
        button.setOnAction {
          picker.selectedDates.forEach { selected ->
            val date = Date.from(selected.atStartOfDay(ZoneId.systemDefault()).toInstant())
            if (events.none { it.date?.toInstant()?.atZone(ZoneId.systemDefault())?.toLocalDate() == selected }) {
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

  private fun CalendarEvent.withColor(color: AwtColor?) = CalendarEvent.newEvent(date, isRecurring, type, title, color)

  private fun AwtColor.toFxColor() = FxColor.rgb(red, green, blue, alpha / 255.0)
  private fun FxColor.toAwtColor() = AwtColor(red.toFloat(), green.toFloat(), blue.toFloat(), opacity.toFloat())
}