/*
Copyright 2022 BarD Software s.r.o, Alexander Popov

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

import biz.ganttproject.app.RootLocalizer
import biz.ganttproject.colorFromUiManager
import biz.ganttproject.lib.fx.vbox
import com.sun.javafx.scene.control.DatePickerContent
import javafx.event.EventHandler
import javafx.geometry.Insets
import javafx.scene.Node
import javafx.scene.control.DateCell
import javafx.scene.control.DatePicker
import javafx.scene.control.Label
import javafx.scene.control.skin.DatePickerSkin
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.layout.Background
import javafx.scene.layout.BackgroundFill
import javafx.scene.layout.CornerRadii
import javafx.util.Callback
import java.time.LocalDate


class MultiDatePicker : DatePicker() {
  private val selectedDatesList = mutableListOf<LocalDate>()
  private var lastSelectedDate: LocalDate? = null

  val datePickerPopupContent get() = (skin as DatePickerSkin).popupContent as DatePickerContent
  val selectedDates: List<LocalDate> get() = selectedDatesList.toList()
  val popupContent: Node
    get() = vbox {
      addClasses("gp-multi-date-picker")
      addStylesheets("/biz/ganttproject/lib/MultiDatePicker.css")
      add(datePickerPopupContent)
      add(Label(RootLocalizer.formatText("calendar.editor.datePickerDialog.hint")).also {
        it.styleClass.add("helpline")
      })
    }.also {
      it.background = Background(
        BackgroundFill(
          "Panel.background".colorFromUiManager(), CornerRadii.EMPTY, Insets.EMPTY
        )
      )
    }

  fun initialize(initDate: LocalDate) {
    value = initDate
    selectedDatesList.add(initDate)
    lastSelectedDate = initDate
  }

  init {
    skin = DatePickerSkin(this)
    val mouseClickedEventHandler = EventHandler { clickEvent: MouseEvent ->
      if (clickEvent.button == MouseButton.PRIMARY) {
        val anchor = lastSelectedDate
        selectedDatesList.clear()
        if (clickEvent.isShiftDown && anchor != null) {
          // Shift+click: select the range between the anchor date and the clicked date.
          // The anchor stays where it was, so that subsequent Shift+clicks adjust the range.
          var startDate = minOf(anchor, value)
          val endDate = maxOf(anchor, value)
          while (!startDate.isAfter(endDate)) {
            selectedDatesList.add(startDate)
            startDate = startDate.plusDays(1)
          }
        } else {
          // Plain click: select a single date and make it the new range anchor.
          selectedDatesList.add(value)
          lastSelectedDate = value
        }
      }
      datePickerPopupContent.updateDayCells()
      clickEvent.consume()
    }
    dayCellFactory = Callback {
      object : DateCell() {
        override fun updateItem(item: LocalDate?, empty: Boolean) {
          super.updateItem(item, empty)
          if (item != null && !empty) {
            addEventHandler(MouseEvent.MOUSE_CLICKED, mouseClickedEventHandler)
          } else {
            removeEventHandler(MouseEvent.MOUSE_CLICKED, mouseClickedEventHandler)
          }
          styleClass.removeAll(EDGE_OF_RANGE, ITEM_OF_RANGE)
          if (item != null && !empty && selectedDatesList.contains(item)) {
            styleClass.add(
              if (item == selectedDatesList.first() || item == selectedDatesList.last()) EDGE_OF_RANGE else ITEM_OF_RANGE
            )
          }
        }
      }
    }
  }

  companion object {
    private const val EDGE_OF_RANGE = "edge-of-range"
    private const val ITEM_OF_RANGE = "item-of-range"
  }
}
