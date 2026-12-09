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

import biz.ganttproject.app.FXThread
import biz.ganttproject.app.RootLocalizer
import biz.ganttproject.app.triggeredBy
import biz.ganttproject.createButton
import biz.ganttproject.app.properties
import biz.ganttproject.core.calendar.AlwaysWorkingTimeCalendarImpl
import biz.ganttproject.core.calendar.CalendarEvent
import biz.ganttproject.core.calendar.GPCalendar
import biz.ganttproject.core.calendar.WeekendCalendarImpl
import biz.ganttproject.core.option.*
import biz.ganttproject.lib.fx.vbox
import javafx.application.Platform
import javafx.collections.FXCollections
import javafx.geometry.Insets
import javafx.scene.Node
import javafx.scene.control.*
import javafx.scene.control.cell.TextFieldListCell
import javafx.scene.input.KeyEvent
import javafx.scene.layout.FlowPane
import javafx.scene.layout.HBox
import javafx.scene.layout.Pane
import javafx.scene.layout.StackPane
import javafx.util.StringConverter
import net.sourceforge.ganttproject.GPLogger
import net.sourceforge.ganttproject.IGanttProject
import net.sourceforge.ganttproject.action.GPAction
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
import java.util.*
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
  private data class RoleDraft(val role: Role?, var name: String, val isPlaceholder: Boolean = false)

  private val originalRoles = project.roleManager.projectLevelRoles.toList()
  // The placeholder row is always the last item. Committing a name in it creates a new role.
  private val placeholder = RoleDraft(null, "", isPlaceholder = true)
  private val roleItems = FXCollections.observableArrayList(originalRoles.map { RoleDraft(it, it.name) } + placeholder)
  // Text typed on the selected placeholder row before its editor opened.
  private var pendingEditText: String? = null

  private val rolesList: ListView<RoleDraft> = ListView(roleItems).apply {
    isEditable = true
    setCellFactory { RoleNameCell() }
    setOnEditCommit { evt ->
      val current = roleItems.getOrNull(evt.index) ?: return@setOnEditCommit
      if (current.isPlaceholder) {
        val name = evt.newValue.name
        if (name.isNotBlank()) {
          // Deferred: ListCell.commitEdit still updates this cell after the event is handled.
          Platform.runLater {
            val index = roleItems.lastIndex
            roleItems.add(index, RoleDraft(null, name))
            selectionModel.clearAndSelect(index)
          }
        }
      } else {
        roleItems[evt.index] = evt.newValue
        // Replacing the item resets the selection and the focused row, so we restore them.
        selectionModel.clearAndSelect(evt.index)
      }
    }
    // Typing on the selected placeholder row starts editing it with the typed text.
    addEventFilter(KeyEvent.KEY_TYPED) { evt ->
      val index = selectionModel.selectedIndex
      val ch = evt.character
      if (editingIndex < 0 && roleItems.getOrNull(index)?.isPlaceholder == true
        && ch.isNotEmpty() && !ch[0].isISOControl() && !evt.isShortcutDown) {
        pendingEditText = ch
        edit(index)
        evt.consume()
      }
    }
    // The keyboard shortcut of the generic "delete" action (Delete key) deletes the selected role.
    addEventHandler(KeyEvent.KEY_PRESSED) { evt ->
      if (editingIndex < 0 && GPAction.getAllKeyStrokes("artefact.delete").any { evt.triggeredBy(it) }) {
        deleteAction.actionPerformed(null)
        evt.consume()
      }
    }
    prefHeight = 250.0
    minHeight = 150.0
  }

  /**
   * Edits the role name in place. The edit is committed with Enter or when the text field loses focus,
   * and cancelled with Esc. An empty name keeps the existing role name.
   */
  private inner class RoleNameCell : TextFieldListCell<RoleDraft>() {
    private var isFocusListenerInstalled = false

    init {
      converter = object : StringConverter<RoleDraft>() {
        override fun toString(value: RoleDraft?): String = when {
          value == null -> ""
          value.isPlaceholder -> RootLocalizer.formatText("optionPage.project.roles.undefinedValueLabel")
          else -> value.name
        }
        override fun fromString(text: String?): RoleDraft {
          val draft = item
          val name = text?.trim().orEmpty()
          return if (name.isEmpty() && draft.role != null) draft else draft.copy(name = name)
        }
      }
    }

    override fun updateItem(item: RoleDraft?, empty: Boolean) {
      super.updateItem(item, empty)
      updatePlaceholderStyle()
    }

    override fun startEdit() {
      super.startEdit()
      val editor = graphic as? TextField ?: return
      updatePlaceholderStyle()
      editor.promptText = RootLocalizer.formatText("optionPage.project.roles.undefinedValueLabel")
      if (item?.isPlaceholder == true) {
        editor.text = pendingEditText ?: ""
        editor.positionCaret(editor.text.length)
      }
      pendingEditText = null
      if (!isFocusListenerInstalled) {
        editor.focusedProperty().addListener { _, _, focused ->
          if (!focused && isEditing) commitEdit(converter.fromString(editor.text))
        }
        isFocusListenerInstalled = true
      }
    }

    override fun commitEdit(newValue: RoleDraft?) {
      val restoreFocus = isEditorFocused()
      val list = listView
      super.commitEdit(newValue)
      if (restoreFocus) restoreListFocus(list)
    }

    override fun cancelEdit() {
      val restoreFocus = isEditorFocused()
      val list = listView
      super.cancelEdit()
      updatePlaceholderStyle()
      if (restoreFocus) restoreListFocus(list)
    }

    // The editor is focused when the edit ends with Enter or Esc. If it ends because the user clicked
    // somewhere else, we don't steal the focus back.
    private fun isEditorFocused() = (graphic as? TextField)?.isFocused == true

    // When the editor is removed from the scene, the keyboard focus gets lost, so we return it to the list.
    // Deferred, so that it runs after the edit commit handler has updated the items and the selection.
    private fun restoreListFocus(list: ListView<RoleDraft>?) {
      list ?: return
      Platform.runLater {
        list.requestFocus()
        list.selectionModel.selectedIndex.takeIf { it >= 0 }?.let(list.focusModel::focus)
      }
    }

    private fun updatePlaceholderStyle() {
      style = if (!isEmpty && item?.isPlaceholder == true && !isEditing) {
        "-fx-font-style: italic; -fx-text-fill: -fx-mid-text-color;"
      } else ""
    }
  }

  private val addAction = GPAction.create("add") {
    FXThread.runLater {
      val index = roleItems.lastIndex
      rolesList.selectionModel.clearAndSelect(index)
      rolesList.scrollTo(index)
      // Make sure that the cell for the placeholder row exists before we start editing it.
      rolesList.layout()
      rolesList.edit(index)
    }
  }.also {
    it.putValue(GPAction.TEXT_DISPLAY, ContentDisplay.TEXT_ONLY)
  }

  private val deleteAction = GPAction.create("delete") {
    FXThread.runLater {
      val index = rolesList.selectionModel.selectedIndex
      if (roleItems.getOrNull(index)?.isPlaceholder == false) {
        roleItems.removeAt(index)
        // The row that took the place of the deleted one gets selected. The placeholder row is always
        // the last one, so this index is valid.
        rolesList.selectionModel.clearAndSelect(index)
      }
      // Clicking the button moves the keyboard focus to it, so we return it to the list.
      rolesList.requestFocus()
    }
  }.also {
    it.putValue(GPAction.TEXT_DISPLAY, ContentDisplay.TEXT_ONLY)
  }

  init {
    // Only a real role can be deleted: neither the placeholder row nor an empty selection.
    // The Delete button follows the enabled state of the action.
    val updateDeleteEnabled = {
      deleteAction.isEnabled = rolesList.selectionModel.selectedItem?.isPlaceholder == false
    }
    rolesList.selectionModel.selectedItemProperty().addListener { _, _, _ -> updateDeleteEnabled() }
    updateDeleteEnabled()
  }

  val node: Node = StackPane().apply {
      styleClass.add("property-pane")
      val add = createButton(addAction, onlyIcon = false).also {
        it.styleClass.add("btn-regular")
      }
      val delete = createButton(deleteAction).apply {
        styleClass.add("btn-regular")
      }
      padding = Insets(6.0)
      children.add(vbox {
        addTitle("resourceRole")
        add(rolesList)
        add(HBox(6.0, add, delete).apply { padding = Insets(6.0, 0.0, 0.0, 0.0) })
      })
    }


  fun commit() {
    val roleSet = project.roleManager.projectRoleSet
    val drafts = roleItems.filterNot { it.isPlaceholder }
    val retained = drafts.mapNotNull { it.role }.toSet()
    SwingUtilities.invokeLater {
      originalRoles.filterNot { it in retained }.forEach(roleSet::deleteRole)
      drafts.forEach { draft ->
        if (draft.role != null) {
          if (draft.role.name != draft.name) draft.role.name = draft.name
        } else if (draft.name.isNotBlank()) {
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

  val node: Pane = properties {
    title("chooseWeekend")
    custom(createWeekendPane())
    skip(2)
    dropdown(weekendScheduling) {
      labelText = RootLocalizer.formatText("option.project.weekendScheduling.label")
      value2string = { RootLocalizer.formatText("optionValue.project.weekendScheduling.${it.name.lowercase()}.label") }
    }
    dropdown(calendarOption) {
      labelText = RootLocalizer.formatText("option.project.calendar.label")
    }
    label(basedOnText)
    custom(calendarEditor)
    skip(2)
    title("project.calendar.move.title")
    date(startDate) { labelText = RootLocalizer.formatText("option.project.startDate.label") }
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

  /**
   * Reads the edited values and applies them to the project. The changes are applied in the Runnable passed to
   * [applyChanges], which by default runs it on the Swing thread.
   */
  @JvmOverloads
  fun commit(applyChanges: (Runnable) -> Unit = SwingUtilities::invokeLater) {
    val taskManager = project.taskManager
    val activeCalendar = project.activeCalendar
    val selected = calendarOption.value
    val baseCalendarId = if (selected === customCalendar) customCalendar.baseCalendarID else selected.id
    val holidayEvents = calendarEditor.events
    val calendarChanged = (1..7).any { calendar.getWeekDayType(it) != activeCalendar.getWeekDayType(it) } ||
      calendar.onlyShowWeekends != activeCalendar.onlyShowWeekends || activeCalendar.baseCalendarID != baseCalendarId ||
      !sameEvents(activeCalendar.publicHolidays, holidayEvents)

    // An empty or invalid start date only cancels moving the tasks; calendar changes are still applied.
    val newStart = startDate.value?.toDate()
    val dateChanged = newStart != null && startDate.value != taskManager.projectStart.toLocalDate()
    val moveDuration = newStart?.let {
      taskManager.createLength(project.timeUnitStack.defaultTimeUnit, taskManager.projectStart, it)
    }
    val moveAllTasks = moveStrategy.value == MoveStrategy.ALL_TASKS
    val originalStart = taskManager.projectStart

    if (!calendarChanged && !dateChanged) return
    applyChanges(Runnable {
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
      if (dateChanged && moveDuration != null) {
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
    })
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
      // When the editor itself switched us to Custom, it already shows these events, and resetting its list
      // from inside the list's own change notification would break the table.
      if (!isSwitchingToCustomFromEditor) calendarEditor.setEvents(customCalendar.publicHolidays)
      updateBasedOnText()
    } else {
      calendar.setBaseCalendarID(selected.id)
      calendarEditor.setEvents(selected.publicHolidays)
      basedOnText.value = ""
    }
  }

  private var isSwitchingToCustomFromEditor = false

  private fun onHolidayEventsChanged() {
    val selected = calendarOption.value
    if (selected !== customCalendar) customCalendar.baseCalendarID = selected.id
    customCalendar.setPublicHolidays(calendarEditor.events)
    calendar.setBaseCalendarID(customCalendar.baseCalendarID)
    calendar.setPublicHolidays(calendarEditor.events)
    if (selected !== customCalendar) {
      isSwitchingToCustomFromEditor = true
      try {
        calendarOption.value = customCalendar
      } finally {
        isSwitchingToCustomFromEditor = false
      }
    }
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