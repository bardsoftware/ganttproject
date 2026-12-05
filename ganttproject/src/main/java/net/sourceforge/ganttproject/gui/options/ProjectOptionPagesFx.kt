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
package net.sourceforge.ganttproject.gui.options

import biz.ganttproject.app.RootLocalizer
import biz.ganttproject.app.properties
import biz.ganttproject.core.calendar.AlwaysWorkingTimeCalendarImpl
import biz.ganttproject.core.calendar.CalendarEvent
import biz.ganttproject.core.calendar.GPCalendar
import biz.ganttproject.core.calendar.WeekendCalendarImpl
import biz.ganttproject.core.option.ObservableChoice
import biz.ganttproject.core.option.ObservableDate
import biz.ganttproject.core.option.ObservableEnum
import biz.ganttproject.core.option.ObservableProperty
import biz.ganttproject.core.option.ObservableString
import javafx.collections.FXCollections
import javafx.geometry.Insets
import javafx.scene.Node
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.scene.control.ListCell
import javafx.scene.control.ListView
import javafx.scene.control.TextField
import javafx.scene.control.TextInputDialog
import javafx.scene.layout.BorderPane
import javafx.scene.layout.FlowPane
import javafx.scene.layout.HBox
import javafx.scene.layout.VBox
import javafx.scene.control.CheckBox
import javafx.scene.control.Tooltip
import javafx.util.StringConverter
import net.sourceforge.ganttproject.GPLogger
import net.sourceforge.ganttproject.IGanttProject
import net.sourceforge.ganttproject.calendar.CalendarEditorFx
import net.sourceforge.ganttproject.calendar.GPCalendarProvider
import net.sourceforge.ganttproject.gui.UIFacade
import net.sourceforge.ganttproject.language.GanttLanguage
import net.sourceforge.ganttproject.roles.Role
import net.sourceforge.ganttproject.task.algorithm.AlgorithmException
import net.sourceforge.ganttproject.task.algorithm.ShiftTaskTreeAlgorithm
import net.sourceforge.ganttproject.task.dependency.TaskDependencyException
import net.sourceforge.ganttproject.util.BrowserControl
import java.text.MessageFormat
import java.time.LocalDate
import java.time.ZoneId
import java.util.Calendar
import java.util.Date
import javax.swing.SwingUtilities

class ProjectBasicOptionPageFx(private val project: IGanttProject) {
  private val name = ObservableString("project.name", project.projectName)
  private val organization = ObservableString("project.organization", project.organization)
  private val webLink = ObservableString("project.webLink", project.webLink)
  private val description = ObservableString("project.description", project.description)

  val node: Node = properties {
    text(name) { labelText = RootLocalizer.formatText("name") }
    text(organization) { labelText = RootLocalizer.formatText("organization") }
    text(webLink) {
      labelText = RootLocalizer.formatText("webLink")
      rightNode = Button(RootLocalizer.formatText("openWebLink")).apply {
        editorStyles.add("weblink")
        tooltip = Tooltip(RootLocalizer.formatText("webLink"))
        setOnAction { webLink.value?.takeIf { it.isNotBlank() }?.let { url ->
          SwingUtilities::invokeLater {
            BrowserControl.displayURL(url)
          }
        }}
      }
    }
    text(description) {
      labelText = RootLocalizer.formatText("shortDescription")
      isMultiline = true
      columnCount = 50
    }
  }

  fun commit() {
    ObservableProperty.whenAnyChanged(name, organization, webLink, description) {
      project.projectName = name.value ?: ""
      project.organization = organization.value ?: ""
      project.webLink = webLink.value ?: ""
      project.description = description.value ?: ""
    }
  }
}

class ProjectRolesOptionPageFx(private val project: IGanttProject) {
  private data class RoleDraft(val role: Role?, var name: String)

  private val originalRoles = project.roleManager.projectLevelRoles.toList()
  private val roleItems = FXCollections.observableArrayList(originalRoles.map { RoleDraft(it, it.name) })
  private val rolesList = ListView(roleItems).apply {
    isEditable = true
    setCellFactory {
      object : ListCell<RoleDraft>() {
        private val editor = TextField()

        init {
          editor.setOnAction { commitEdit(item.copy(name = editor.text)) }
          editor.focusedProperty().addListener { _, _, focused ->
            if (!focused && isEditing) commitEdit(item.copy(name = editor.text))
          }
        }

        override fun startEdit() {
          if (isEmpty || !listView.isEditable) return
          super.startEdit()
          editor.text = item.name
          text = null
          graphic = editor
          editor.requestFocus()
          editor.selectAll()
        }

        override fun cancelEdit() {
          super.cancelEdit()
          text = item?.name
          graphic = null
        }

        override fun updateItem(value: RoleDraft?, empty: Boolean) {
          super.updateItem(value, empty)
          if (empty || value == null) {
            text = null
            graphic = null
          } else if (isEditing) {
            editor.text = value.name
            text = null
            graphic = editor
          } else {
            text = value.name
            graphic = null
          }
        }

        override fun commitEdit(value: RoleDraft) {
          super.commitEdit(value)
          if (index >= 0 && index < roleItems.size) roleItems[index] = value
        }
      }
    }
    prefHeight = 250.0
  }

  val node: Node = properties {
    custom(BorderPane().apply {
      top = VBox(5.0,
        Label(RootLocalizer.formatText("resourceRole")),
        Label(RootLocalizer.formatText("settingsRoles")).apply { isWrapText = true })
      center = rolesList
      val add = Button(RootLocalizer.formatText("add")).apply {
        setOnAction {
          val dialog = TextInputDialog("")
          dialog.title = RootLocalizer.formatText("resourceRole")
          dialog.headerText = null
          dialog.contentText = RootLocalizer.formatText("optionPage.project.roles.undefinedValueLabel")
          dialog.showAndWait().ifPresent { value -> roleItems.add(RoleDraft(null, value)) }
        }
      }
      val delete = Button(RootLocalizer.formatText("delete")).apply {
        setOnAction { rolesList.selectionModel.selectedItem?.let(roleItems::remove) }
      }
      bottom = HBox(6.0, add, delete).apply { padding = Insets(6.0, 0.0, 0.0, 0.0) }
      padding = Insets(6.0)
    })
  }

  fun commit() {
    val roleSet = project.roleManager.projectRoleSet
    val retained = roleItems.mapNotNull { it.role }.toSet()
    SwingUtilities.invokeLater {
      originalRoles.filterNot { it in retained }.forEach(roleSet::deleteRole)
      roleItems.forEach { draft ->
        if (draft.role != null) {
          if (draft.role.name != draft.name) draft.role.name = draft.name
        } else {
          roleSet.createRole(draft.name)
        }
      }
    }
  }
}

private enum class WeekendScheduling { SCHEDULE_NONE, SCHEDULE_ALL }
private enum class MoveStrategy { ALL_TASKS, STARTING_TASKS }

class ProjectCalendarOptionPageFx(private val project: IGanttProject, private val uiFacade: UIFacade) {
  private val calendar = project.activeCalendar.copy()
  private val customCalendar = WeekendCalendarImpl().apply {
    name = RootLocalizer.formatText("calendar.editor.custom.name")
  }
  private val emptyCalendar = AlwaysWorkingTimeCalendarImpl().apply { name = RootLocalizer.formatText("none") }
  private val allCalendars = mutableListOf<GPCalendar>().apply {
    addAll(GPCalendarProvider.getInstance().calendars)
    add(emptyCalendar)
    add(customCalendar)
    if (!calendar.name.isNullOrEmpty()) add(calendar)
  }

  private val selectedCalendar = initialCalendarSelection()
  private val calendarOption = ObservableChoice(
    "project.calendar",
    selectedCalendar,
    allCalendars,
    object : StringConverter<GPCalendar>() {
      override fun toString(value: GPCalendar?): String = value?.name?.takeIf { it.isNotBlank() } ?: RootLocalizer.formatText("none")
      override fun fromString(value: String?): GPCalendar? = allCalendars.firstOrNull { it.name == value }
    }
  )
  private val weekendScheduling = ObservableEnum(
    "project.weekendScheduling",
    if (calendar.onlyShowWeekends) WeekendScheduling.SCHEDULE_ALL else WeekendScheduling.SCHEDULE_NONE,
    WeekendScheduling.values()
  )
  private val basedOnText = ObservableString("project.calendar.basedOn", basedOnLabel())
  private val startDateValue = project.taskManager.projectStart.toLocalDate()
  private val startDate = ObservableDate("project.startDate", startDateValue)
  private val moveStrategy = ObservableEnum("project.calendar.moveStrategy", MoveStrategy.ALL_TASKS, MoveStrategy.values())
  private val moveDurationText = ObservableString("project.calendar.moveDuration", "")
  private val calendarEditor = CalendarEditorFx(calendar.publicHolidays) { onHolidayEventsChanged() }

  private val dayNumbers = listOf(Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY,
    Calendar.FRIDAY, Calendar.SATURDAY, Calendar.SUNDAY)
  private val weekendChecks = mutableListOf<Pair<Int, CheckBox>>()

  init {
    buildWeekendChecks()
    calendarOption.addWatcher { event -> onBaseCalendarSelected(event.newValue) }
    weekendScheduling.addWatcher {
      calendar.setOnlyShowWeekends(it.newValue == WeekendScheduling.SCHEDULE_ALL)
    }
    startDate.addWatcher { updateMoveDuration(it.newValue) }
    updateMoveDuration(startDate.value)
    moveStrategy.setWritable(false)
  }

  val node: Node = properties {
    label(RootLocalizer.formatText("chooseWeekend"))
    custom(createWeekendPane())
    dropdown(weekendScheduling) {
      labelText = RootLocalizer.formatText("project.weekendScheduling.label")
      value2string = { RootLocalizer.formatText("project.weekendScheduling.${it.name.lowercase()}") }
    }
    dropdown(calendarOption) {
      labelText = RootLocalizer.formatText("project.calendar.label")
    }
    label(basedOnText)
    custom(calendarEditor)
    title("project.calendar.move.title")
    date(startDate) { labelText = RootLocalizer.formatText("project.startDate.label") }
    label(moveDurationText)
    radioGroup(moveStrategy) {
      labelText = " "
      value2string = {
        when (it) {
          MoveStrategy.ALL_TASKS -> RootLocalizer.formatText("project.calendar.moveAll.label")
          MoveStrategy.STARTING_TASKS -> MessageFormat.format(
            RootLocalizer.formatText("project.calendar.moveSome.label"),
            GanttLanguage.getInstance().shortDateFormat.format(project.taskManager.projectStart)
          )
        }
      }
    }
  }

  fun commit() {
    val taskManager = project.taskManager
    val activeCalendar = project.activeCalendar
    val selected = calendarOption.value
    val baseCalendarId = if (selected === customCalendar) customCalendar.baseCalendarID else selected.id
    val holidayEvents = calendarEditor.events
    val calendarChanged = (1..7).any { calendar.getWeekDayType(it) != activeCalendar.getWeekDayType(it) } ||
      calendar.onlyShowWeekends != activeCalendar.onlyShowWeekends || activeCalendar.baseCalendarID != baseCalendarId ||
      !sameEvents(activeCalendar.publicHolidays, holidayEvents)

    val newStart = startDate.value?.toDate() ?: return
    val dateChanged = startDate.value != taskManager.projectStart.toLocalDate()
    val moveDuration = taskManager.createLength(project.timeUnitStack.defaultTimeUnit, taskManager.projectStart, newStart)
    val moveAllTasks = moveStrategy.value == MoveStrategy.ALL_TASKS
    val originalStart = taskManager.projectStart

    if (!calendarChanged && !dateChanged) return
    SwingUtilities.invokeLater {
      if (calendarChanged) {
        for (day in 1..7) activeCalendar.setWeekDayType(day, calendar.getWeekDayType(day))
        activeCalendar.setBaseCalendarID(baseCalendarId)
        activeCalendar.setPublicHolidays(holidayEvents)
        activeCalendar.setOnlyShowWeekends(calendar.onlyShowWeekends)
        try {
          taskManager.algorithmCollection.recalculateTaskScheduleAlgorithm.run()
          taskManager.algorithmCollection.adjustTaskBoundsAlgorithm.adjustNestedTasks(taskManager.rootTask)
        } catch (e: TaskDependencyException) {
          GPLogger.log(e)
        }
      }
      if (dateChanged) {
        try {
          val scope = if (moveAllTasks) listOf(taskManager.rootTask) else taskManager.tasks.filter { task ->
            task.start.time == originalStart && !taskManager.taskHierarchy.hasNestedTasks(task)
          }
          ShiftTaskTreeAlgorithm(taskManager, scope, moveAllTasks).also {
            it.run(moveDuration)
            it.commit()
          }
        } catch (e: AlgorithmException) {
          uiFacade.showErrorDialog(e)
        }
      }
    }
  }

  private fun initialCalendarSelection(): GPCalendar {
    val baseId = calendar.baseCalendarID
    if (baseId == null) {
      customCalendar.setPublicHolidays(calendar.publicHolidays)
      return emptyCalendar
    }
    val base = allCalendars.firstOrNull { it.id != null && it.id == baseId }
    if (base == null) {
      customCalendar.baseCalendarID = baseId
      customCalendar.setPublicHolidays(calendar.publicHolidays)
      return customCalendar
    }
    if (sameEvents(base.publicHolidays, calendar.publicHolidays)) return base
    customCalendar.baseCalendarID = base.id
    customCalendar.setPublicHolidays(calendar.publicHolidays)
    return customCalendar
  }

  private fun onBaseCalendarSelected(selected: GPCalendar) {
    if (selected === customCalendar) {
      calendar.setBaseCalendarID(customCalendar.baseCalendarID)
      calendarEditor.setEvents(customCalendar.publicHolidays)
      updateBasedOnText()
    } else {
      calendar.setBaseCalendarID(selected.id)
      calendarEditor.setEvents(selected.publicHolidays)
      basedOnText.value = ""
    }
  }

  private fun onHolidayEventsChanged() {
    val selected = calendarOption.value
    if (selected !== customCalendar) customCalendar.baseCalendarID = selected.id
    customCalendar.setPublicHolidays(calendarEditor.events)
    calendar.setBaseCalendarID(customCalendar.baseCalendarID)
    calendar.setPublicHolidays(calendarEditor.events)
    if (selected !== customCalendar) calendarOption.value = customCalendar
    updateBasedOnText()
  }

  private fun updateBasedOnText() {
    val base = allCalendars.firstOrNull { it.id != null && it.id == customCalendar.baseCalendarID }
    basedOnText.value = base?.let { RootLocalizer.formatText("calendar.editor.basedOn", it.name ?: "") } ?: ""
  }

  private fun basedOnLabel(): String {
    val selected = allCalendars.firstOrNull { it.id != null && it.id == customCalendar.baseCalendarID }
    return selected?.let { RootLocalizer.formatText("calendar.editor.basedOn", it.name ?: "") } ?: ""
  }

  private fun buildWeekendChecks() {
    val names = Array(7) { GanttLanguage.getInstance().getDay(it) }
    dayNumbers.forEach { day ->
      val check = CheckBox(names[day - 1]).apply {
        isSelected = calendar.getWeekDayType(day) == GPCalendar.DayType.WEEKEND
        setOnAction {
          calendar.setWeekDayType(day, if (isSelected) GPCalendar.DayType.WEEKEND else GPCalendar.DayType.WORKING)
          updateWeekendCheckState()
        }
      }
      weekendChecks.add(day to check)
    }
    updateWeekendCheckState()
  }

  private fun createWeekendPane(): Node = FlowPane(10.0, 5.0).apply {
    children.addAll(weekendChecks.map { it.second })
  }

  private fun updateWeekendCheckState() {
    val selected = weekendChecks.count { it.second.isSelected }
    weekendChecks.forEach { (_, check) ->
      check.isDisable = selected == 6 && !check.isSelected
    }
  }

  private fun updateMoveDuration(newDate: LocalDate?) {
    val target = newDate?.toDate() ?: return
    val taskManager = project.taskManager
    val duration = taskManager.createLength(project.timeUnitStack.defaultTimeUnit, taskManager.projectStart, target)
    val changed = newDate != taskManager.projectStart.toLocalDate()
    moveStrategy.setWritable(changed)
    moveDurationText.value = if (changed) MessageFormat.format(
      RootLocalizer.formatText("project.calendar.moveDuration.label"),
      duration.length,
      project.timeUnitStack.encode(duration.timeUnit)
    ) else ""
  }

  private fun LocalDate.toDate(): Date = Date.from(atStartOfDay(ZoneId.systemDefault()).toInstant())
  private fun Date.toLocalDate(): LocalDate = toInstant().atZone(ZoneId.systemDefault()).toLocalDate()

  private fun sameEvents(first: Collection<CalendarEvent>, second: Collection<CalendarEvent>): Boolean {
    return first.size == second.size && first.all { event ->
      second.any { candidate ->
        event.date == candidate.date && event.isRecurring == candidate.isRecurring && event.type == candidate.type &&
          event.title == candidate.title && event.color == candidate.color
      }
    }
  }
}