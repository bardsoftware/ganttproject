/*
Copyright 2021 BarD Software s.r.o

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
package biz.ganttproject.ganttview

import biz.ganttproject.app.*
import biz.ganttproject.core.model.task.TaskDefaultColumn
import biz.ganttproject.core.option.*
import biz.ganttproject.core.table.BuiltinColumn
import biz.ganttproject.core.table.ColumnList
import biz.ganttproject.customproperty.*
import javafx.beans.property.BooleanProperty
import javafx.beans.property.SimpleBooleanProperty
import javafx.collections.FXCollections
import net.sourceforge.ganttproject.ResourceDefaultColumn
import net.sourceforge.ganttproject.language.GanttLanguage
import net.sourceforge.ganttproject.storage.ProjectDatabase
import net.sourceforge.ganttproject.undo.GPUndoManager
import javax.swing.SwingUtilities

/**
 * @author dbarashev@bardsoftware.com
 */
class ColumnManager(
  // The list of columns shown in the task table
  private val currentTableColumns: ColumnList,
  private val customColumnsManager: CustomPropertyManager,
  calculationMethodValidator: CalculationMethodValidator,
  expressionAutoCompletion: (String, Int) -> List<Completion>,
  private val applyExecutor: ApplyExecutorType,
  hasCalculatedProperties: Boolean,
  builtinColumns: List<BuiltinColumn>,
  // The i18n key of the dialog header title
  titleKey: String
) {

  internal val escCloseEnabled = SimpleBooleanProperty(true)

  private val listItems = FXCollections.observableArrayList<ColumnAsListItem>()
  private val selectedItem = ObservableObject<ColumnAsListItem?>("", null)

  internal val dialogModel: ItemListDialogModel<ColumnAsListItem> = ItemListDialogModel<ColumnAsListItem>(
    listItems,
    newItemFactory = {
      ColumnAsListItem(null, isVisible = true, isCustom = true, customColumnsManager, builtinColumns)
    },
    ourLocalizer
  )

  private val customPropertyEditor: CustomPropertyEditor = CustomPropertyEditor(
    selectedItemProperty = selectedItem,
    btnDeleteController = dialogModel.btnDeleteController,
    escCloseEnabled = escCloseEnabled,
    model = EditorModel(
      calculationMethodValidator = calculationMethodValidator,
      expressionAutoCompletion = expressionAutoCompletion,
      nameClash = { tryName ->
        listItems.find { it.title == tryName && it != selectedItem.value } != null
      },
      localizer = ourEditorLocalizer,
      hasCalculatedProperties
    ),
    dialogModel = dialogModel
  )

  private val mergedColumns: MutableList<ColumnList.Column> = mutableListOf()

  init {
    mergedColumns.addAll(currentTableColumns.exportData())
    // First go columns which are shown in the table now
    // and they are ordered the same way are shown in the table.
    listItems.setAll(mergedColumns.sortedWith { col1, col2 -> columnsOrder(col1, col2) }.map { col ->
      val isCustom = customColumnsManager.definitions.find { it.id == col.id } != null
      ColumnAsListItem(col, col.isVisible, isCustom, customColumnsManager, builtinColumns)
    })
    customColumnsManager.definitions.forEach { def ->
      if (mergedColumns.find { it.id == def.id } == null) {
        val columnStub = ColumnList.ColumnStub(def.id, def.name, false, -1, -1)
        mergedColumns.add(columnStub)
        listItems.add(ColumnAsListItem(columnStub, columnStub.isVisible, true, customColumnsManager, builtinColumns))
      }
    }
  }

  internal val dialogPane = ItemListDialogPane<ColumnAsListItem>(
    listItems = listItems,
    selectedItem = selectedItem,
    listItemConverter = { ShowHideListItem( {it.title}, {it.isEnabledProperty.value}, {it.isEnabledProperty.set(!it.isEnabledProperty.value)}) },
    dialogModel = dialogModel,
    editor = customPropertyEditor,
    localizer = MappingLocalizer(mapOf("title" to { RootLocalizer.create(titleKey) })) { key ->
      ourEditorLocalizer.formatTextOrNull(key)?.let { ourEditorLocalizer.create(key) }
    }
  )

  internal fun onApply() {
    when (applyExecutor) {
      ApplyExecutorType.DIRECT -> applyChanges()
      ApplyExecutorType.SWING -> SwingUtilities.invokeLater { applyChanges() }
    }
  }

  fun applyChanges() {
    // First we remove custom columns which were removed from the list.
    mergedColumns.forEach { existing ->
      listItems.find { it.column?.id == existing.id } ?: run {
        customColumnsManager.definitions.find { def -> def.id == existing.id }?.let(customColumnsManager::deleteDefinition)
      }
    }

    listItems.forEach { columnItem ->
      columnItem.column?.let {
        // Apply changes made in the columns which has existed before.
        it.isVisible = columnItem.isEnabledProperty.value
        if (columnItem.isCustom) {
          customColumnsManager.definitions.find { def -> def.id == it.id }?.importColumnItem(columnItem)
        }
      } ?: run {
        // Create custom columns which were added in the dialog
        val def = customColumnsManager.createDefinition(columnItem.type, columnItem.title, columnItem.defaultValue)
        if (columnItem.isEnabledProperty.value) {
          mergedColumns.add(ColumnList.ColumnStub(def.id, def.name, true, mergedColumns.size, 50))
        }
        if (columnItem.isCalculated) {
          def.calculationMethod = SimpleSelect(propertyId = def.id, selectExpression = columnItem.expression, resultClass = def.propertyClass.javaClass)
        }
      }
    }
    mergedColumns.filter { it.isVisible }.sortedWith{col1, col2 -> columnsOrder(col1, col2) }
      .forEachIndexed { index, column -> column.order = index }
    currentTableColumns.importData(ColumnList.Immutable.fromList(mergedColumns), false)
  }
}

internal fun CustomPropertyClass.createValidator(): ValueValidator<*> = when (this) {
  CustomPropertyClass.INTEGER -> integerValidator
  CustomPropertyClass.DOUBLE -> doubleValidator
  CustomPropertyClass.DATE -> createStringDateValidator {
    listOf(GanttLanguage.getInstance().shortDateFormat, GanttLanguage.getInstance().mediumDateFormat)
  }
  else -> voidValidator
}

internal fun CustomPropertyDefinition.importColumnItem(item: ColumnAsListItem) {
  this.name = item.title
  this.propertyClass = item.type
  this.defaultValueAsString = item.defaultValue.trim().ifBlank { null }
  if (item.isCalculated) {
    this.calculationMethod = SimpleSelect(propertyId = this.id, selectExpression = item.expression, resultClass = this.propertyClass.javaClass)
  } else {
    this.calculationMethod = null
  }
}

/**
 * This the model of the property editor. It encapsulates the values that are being edited and their validators.
 */
internal class EditorModel(
  private val calculationMethodValidator: CalculationMethodValidator,
  private val expressionAutoCompletion: (String, Int) -> List<Completion>,
  private val nameClash: (String) -> Boolean,
  private val localizer: Localizer,
  hasCalculatedProperties: Boolean,
) {
  val nameOption = ObservableString(id = "name", validator = { value ->
    if (nameClash(value)) {
      throw ValidationException(localizer.formatText("columnExists", value))
    }
    if (value.isBlank()) {
      throw ValidationException(localizer.formatText("name.validation.empty"))
    }
    value
  })
  val typeOption = ObservableEnum(id = "type", initValue = CustomPropertyClass.TEXT, allValues = CustomPropertyClass.entries.toTypedArray())
  val defaultValueOption = ObservableString(
    id = "defaultValue",
    initValue = "",
    validator = {
      if (it.isNotBlank()) {
        (typeOption.value.createValidator().parse(it) ?: it).toString()
      } else it
    })

  val isCalculatedOption: ObservableBoolean = ObservableBoolean(id = "isCalculated").also {
    it.addWatcher { evt -> expressionOption.setWritable(evt.newValue) }
  }

  val expressionOption = ObservableString(id ="expression", initValue = "",
    validator = {
      if (!isCalculatedOption.value) {
        ""
      } else {
        if (it.isNotBlank()) {
          calculationMethodValidator.validate(
            // Incomplete instance just for validation purposes
            SimpleSelect(propertyId = "", selectExpression = it, resultClass = typeOption.value.javaClass)
          )
          it
        } else {
          throw ValidationException(localizer.formatText("expression.validation.empty"))
        }
      }
    }
  ).also {
    it.completions = expressionAutoCompletion
  }

  val allOptions = if (hasCalculatedProperties) listOf(nameOption, typeOption, defaultValueOption, isCalculatedOption, expressionOption)
  else listOf(nameOption, typeOption, defaultValueOption)
}
/**
 * Editor component shown to the right of the property list.
 */
internal class CustomPropertyEditor(
  private val model: EditorModel,
  private val dialogModel: ItemListDialogModel<ColumnAsListItem>,
  selectedItemProperty: ObservableProperty<ColumnAsListItem?>,
  private val btnDeleteController: BtnController<Unit>,
  escCloseEnabled: BooleanProperty,
) : ItemEditorPaneImpl<ColumnAsListItem>(model.allOptions, selectedItemProperty, dialogModel, ourEditorLocalizer) {

  init {
    escCloseEnabled.bind(propertySheet.isEscCloseEnabled)
  }

  override fun loadData(item: ColumnAsListItem?) {
    if (item != null) {
      model.nameOption.set(item.title)
      model.typeOption.set(item.type)
      model.defaultValueOption.set(item.defaultValue)
      visibilityToggle.isSelected = item.isEnabledProperty.value

      if (item.isCustom) {
        propertySheetLabel.text = ourLocalizer.formatText("propertyPane.title.custom")
        propertySheet.isDisable = false
        btnDeleteController.isDisabled.value = false
        model.isCalculatedOption.set(item.isCalculated)
        model.expressionOption.set(item.expression)
      } else {
        btnDeleteController.isDisabled.value = true
        propertySheetLabel.text = ourLocalizer.formatText("propertyPane.title.builtin")
        propertySheet.isDisable = true
        model.isCalculatedOption.set(false)
        model.expressionOption.set("")
      }
    }
  }

  override fun saveData(item: ColumnAsListItem) {
    item.isEnabledProperty.set(visibilityToggle.isSelected)
    item.title = model.nameOption.value ?: ""
    item.type = model.typeOption.value
    item.defaultValue = model.defaultValueOption.value ?: ""
    item.isCalculated = model.isCalculatedOption.value
    item.expression = model.expressionOption.value ?: ""
    dialogModel.requireRefresh.set(true)
  }

  init {
    model.allOptions.forEach { it.addWatcher { onEdit() } }
  }
}

/**
 * Objects stored in the list view on the left side.
 */
internal class ColumnAsListItem(
  val column: ColumnList.Column?,
  isVisible: Boolean,
  val isCustom: Boolean,
  customColumnsManager: CustomPropertyManager,
  builtinColumns: List<BuiltinColumn>
): Item<ColumnAsListItem> {

  override val isEnabledProperty: BooleanProperty = SimpleBooleanProperty(isVisible)

  override var title: String = ""

  var type: CustomPropertyClass = CustomPropertyClass.TEXT

  var defaultValue: String = ""

  var isCalculated: Boolean = false

  var expression: String = ""


  override fun toString(): String {
    return "ColumnAsListItem(title='$title')"
  }

  init {
    if (column != null) {
      title = column.name
      val customColumn = customColumnsManager.definitions.find { it.id == column.id }
      type = run {
        if (isCustom) {
          customColumn?.propertyClass
        } else {
          builtinColumns.find { it.stub.id == column?.id}?.columnClass
        }
      } ?: CustomPropertyClass.TEXT
      defaultValue =
        if (!isCustom) ""
        else customColumn?.defaultValueAsString ?: ""
      isCalculated = customColumn?.calculationMethod != null
      expression = customColumn?.calculationMethod?.let {
        when (it) {
          is SimpleSelect -> it.selectExpression
          else -> null
        }
      } ?: ""
    }
  }
}


enum class ApplyExecutorType { DIRECT, SWING }

fun showResourceColumnManager(
  columnList: ColumnList, customColumnsManager: CustomPropertyManager, undoManager: GPUndoManager,
  projectDatabase: ProjectDatabase
) {
  showColumnManager(
    columnList, customColumnsManager, undoManager, projectDatabase, hasCalculatedProperties = false,
    builtinColumns = ResourceDefaultColumn.entries, titleKey = "resourceTable.columnManager.title"
  )
}

fun showTaskColumnManager(
  columnList: ColumnList, customColumnsManager: CustomPropertyManager, undoManager: GPUndoManager,
  projectDatabase: ProjectDatabase
) {
  showColumnManager(
    columnList, customColumnsManager, undoManager, projectDatabase, hasCalculatedProperties = true,
    builtinColumns = TaskDefaultColumn.entries, titleKey = "taskTable.columnManager.title"
  )
}

private fun showColumnManager(
  columnList: ColumnList, customColumnsManager: CustomPropertyManager,
  undoManager: GPUndoManager,
  projectDatabase: ProjectDatabase,
  hasCalculatedProperties: Boolean = true,
  builtinColumns: List<BuiltinColumn>,
  titleKey: String
) {
  dialog(title = RootLocalizer.formatText("customColumns"), id = "customColumns") { dlg ->
    val expressionCompletion = ExpressionAutoCompletion(customColumnsManager)
    val columnManager = ColumnManager(
      columnList, customColumnsManager, CalculationMethodValidator(projectDatabase), expressionCompletion::complete, ApplyExecutorType.DIRECT, hasCalculatedProperties, builtinColumns, titleKey
    )
    columnManager.escCloseEnabled.addListener { _, _, newValue -> dlg.setEscCloseEnabled(newValue) }
    columnManager.dialogPane.build(dlg)

    columnManager.dialogModel.btnApplyController.onAction = {
      undoManager.undoableEdit(ourLocalizer.formatText("undoableEdit.title")) {
        columnManager.onApply()
      }
    }

  }
}

private fun columnsOrder(col1: ColumnList.Column, col2: ColumnList.Column): Int =
  when {
    col1.isVisible && !col2.isVisible -> -1
    col2.isVisible && !col1.isVisible -> 1
    else -> col1.order - col2.order
  }
private val ourLocalizer = RootLocalizer.createWithRootKey(
  rootKey = "taskTable.columnManager", baseLocalizer = RootLocalizer)
internal val ourEditorLocalizer = run {
  val fallback1 = MappingLocalizer(mapOf()) {
    when {
      it.endsWith(".label") -> {
        val key = it.split('.', limit = 2)[0]
        RootLocalizer.create(key)
      }
      it.startsWith("type.value") -> {
        val key = it.split('.', limit = 3)[2]
        RootLocalizer.create(key)
      }
      it == "columnExists" -> RootLocalizer.create(it)
      else -> null
    }
  }
  val fallback2 = RootLocalizer.createWithRootKey("option.taskProperties.customColumn", fallback1)
  val fallback3 = RootLocalizer.createWithRootKey("option.customPropertyDialog", fallback2)
  val fallback4 = RootLocalizer.createWithRootKey("customPropertyDialog", fallback3)
  RootLocalizer.createWithRootKey("", fallback4)
}
