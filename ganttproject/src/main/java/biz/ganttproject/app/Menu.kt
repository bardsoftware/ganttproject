/*
Copyright 2020 BarD Software s.r.o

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
package biz.ganttproject.app

import biz.ganttproject.FXUtil
import biz.ganttproject.lib.fx.vbox
import de.jensd.fx.glyphs.GlyphIcon
import de.jensd.fx.glyphs.fontawesome.FontAwesomeIcon
import de.jensd.fx.glyphs.fontawesome.FontAwesomeIconView
import de.jensd.fx.glyphs.materialicons.MaterialIcon
import de.jensd.fx.glyphs.materialicons.MaterialIconView
import javafx.event.EventHandler
import javafx.geometry.Pos
import javafx.scene.Group
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.SnapshotParameters
import javafx.scene.control.*
import javafx.scene.image.Image
import javafx.scene.image.ImageView
import javafx.scene.input.KeyCombination
import javafx.scene.layout.HBox
import javafx.scene.layout.Priority
import javafx.scene.paint.Color
import javafx.scene.text.Text
import net.sourceforge.ganttproject.DesktopIntegration
import net.sourceforge.ganttproject.action.GPAction
import net.sourceforge.ganttproject.gui.UIUtil
import java.beans.PropertyChangeListener
import java.util.*
import javax.swing.*

/**
 * @author dbarashev@bardsoftware.com
 */
class MenuBarBuilder {
  // On macOS the main menu is expected in the screen menu bar at the top of the desktop. The JVM options
  // like apple.laf.useScreenMenuBar affect only Swing menus, JavaFX menu bar needs to request it explicitly.
  private val useSystemMenuBar = DesktopIntegration.isMacOs()

  val menuBar = MenuBar().also {
    it.isUseSystemMenuBar = useSystemMenuBar
  }

  fun addMenu(title: String, actions: List<GPAction?>) {
    Menu(title).also {menu ->
      menuBar.menus.add(menu)

      actions.forEach {
        // JavaFX silently ignores useSystemMenuBar if any menu contains a CustomMenuItem, so in the system menu bar
        // we use the native-friendly items.
        val menuItem = (if (useSystemMenuBar) it?.asSystemMenuItem() else it?.asMenuItem()) ?: SeparatorMenuItem()
        menu.items.add(menuItem)
      }
    }
  }
  fun build(): MenuBar {
    return menuBar
  }
}

interface MenuBuilder {
  fun items(vararg actions: GPAction)
  fun items(actions: Collection<GPAction>)
  fun separator()
  fun submenu(title: String, code: (MenuBuilder)->Unit)
  val clickPosition: Pair<Double, Double>?
}

class MenuBuilderFx(private val contextMenu: ContextMenu, override val clickPosition: Pair<Double, Double>? = null) : MenuBuilder {
  private val stack = Stack<Function1<MenuItem, Unit>>()
  init {
    stack.push {
      contextMenu.items.add(it)
    }
  }
  private fun add(item: MenuItem) = stack.peek().invoke(item)

  override fun items(vararg actions: GPAction) {
    actions.forEach { add(it.asMenuItem()) }
  }
  override fun items(actions: Collection<GPAction>) {
    actions.forEach { add(it.asMenuItem()) }
  }
  override fun separator() { add(SeparatorMenuItem()) }
  override fun submenu(title: String, code: (MenuBuilder)->Unit) {
    val label = Label(title).also { label ->
      label.styleClass.add("custom-label-menu-item")
      label.graphic = MaterialIconView(MaterialIcon.SPACE_BAR).also {
        it.styleClass.add("box")
      }
      label.styleClass.add("blank_icon")
    }
    Menu("", label).also { menu ->
      add(menu)
      stack.push {
        menu.items.add(it)
      }
      code(this)
      stack.pop()
    }
  }
  fun build() {}
}

private data class MenuWrapper(
  val separator: () -> Unit,
  val action: (action: GPAction) -> Unit,
  val item: (item: JMenuItem) -> Unit
)

private fun JMenu.wrapper(): MenuWrapper = MenuWrapper(
  separator = { this.addSeparator() },
  action = { this.add(it) },
  item = { this.add(it) }
)

private fun JPopupMenu.wrapper(): MenuWrapper = MenuWrapper(
  separator = { this.addSeparator() },
  action = { this.add(it) },
  item = { this.add(it) }
)

class MenuBuilderSwing(override val clickPosition: Pair<Double, Double>? = null) : MenuBuilder {
  private val stack = Stack<MenuWrapper>()

  constructor(rootMenu: JPopupMenu) : this() {
    stack.push(rootMenu.wrapper())
  }
  constructor(rootMenu: JMenu) : this() {
    stack.push(rootMenu.wrapper())
  }

  private fun add(action: GPAction) {
    val menu = stack.peek()
    if (action == GPAction.SEPARATOR) {
      menu.separator()
      return
    }
    if (true == action.getValue(GPAction.IS_SUBMENU)) {
      addSubmenu(menu, action.name)
      return
    }
    if (action == GPAction.SUBMENU_END) {
      stack.pop()
      return
    }
    val isSelected = action.getValue(Action.SELECTED_KEY) as Boolean?
    if (isSelected == null) {
      menu.action(action)
    } else {
      menu.item(JCheckBoxMenuItem(action))
    }
  }

  override fun items(vararg actions: GPAction) {
    actions.forEach { add(it) }
  }
  override fun items(actions: Collection<GPAction>) {
    actions.forEach { add(it) }
  }
  override fun separator() { add(GPAction.SEPARATOR) }

  override fun submenu(title: String, code: (MenuBuilder)->Unit) {
    val menu = stack.peek()
    addSubmenu(menu, title)
    code(this)
  }

  private fun addSubmenu(menu: MenuWrapper, title: String) {
    JMenu(title).also {
      menu.item(it)
      stack.push(it.wrapper())
    }
  }

  fun build() {}
}

class MenuBuilderAsList : MenuBuilder {
  private val actionList = mutableListOf<GPAction>()
  override val clickPosition: Pair<Double, Double>? = null
  override fun items(vararg actions: GPAction) {
    actionList.addAll(actions)
  }

  override fun items(actions: Collection<GPAction>) {
    actionList.addAll(actions)
  }

  override fun separator() {
    actionList.add(GPAction.SEPARATOR)
  }

  override fun submenu(title: String, code: (MenuBuilder) -> Unit) {
    val submenuBuilder = MenuBuilderAsList()
    code(submenuBuilder)
    actionList.add(GPAction.createVoidAction(title).also { it.putValue(GPAction.IS_SUBMENU, true)})
    actionList.addAll(submenuBuilder.actionList)
    actionList.add(GPAction.SUBMENU_END)
  }

  fun actions() = actionList.toList()
}

fun (GPAction).getAccelerator(): KeyStroke? = this.getValue(Action.ACCELERATOR_KEY) as? KeyStroke
fun (GPAction).getGlyphIcon(): Text? =
    UIUtil.getFontawesomeLabel(this)?.let { iconLabel ->
      when (UIUtil.getFontawesomeIconset(this)) {
        "fontawesome" -> {
          val icon: FontAwesomeIcon? = FontAwesomeIcon.entries.firstOrNull { icon -> icon.unicode() == iconLabel }
          icon?.let { FontAwesomeIconView(it) }
        }
        "material" -> {
          val icon: MaterialIcon? = MaterialIcon.entries.firstOrNull { icon -> icon.unicode() == iconLabel }
          icon?.let { MaterialIconView(it) }
        }
        else -> null
      }
    }

fun GPAction.getHelpText(): String? = this.getValue(GPAction.HELP_TEXT)?.toString() ?: RootLocalizer.formatTextOrNull("${this.id}.help")

private class CheckBoxMenuItemNode(private val action: GPAction, initiallySelected: Boolean): Button() {
  private var isSelected: Boolean = initiallySelected
    set(value) {
      field = value
      iconView.setIcon(if (value) MaterialIcon.CHECK else MaterialIcon.CHECK_BOX_OUTLINE_BLANK)
    }

  private var iconView = MaterialIconView(
    if (isSelected) MaterialIcon.CHECK else MaterialIcon.CHECK_BOX_OUTLINE_BLANK
  ).also {
    it.styleClass.add("box")

  }

  init {
    this.contentDisplay = ContentDisplay.GRAPHIC_ONLY
    this.styleClass.add("check-box")
    this.graphic = HBox().also {hbox ->
      hbox.styleClass.add("box")
      hbox.alignment = Pos.CENTER_LEFT
      hbox.isFillHeight = false
      hbox.children.add(iconView)
      hbox.children.add(vbox {
        val helpText = action.getHelpText()
        addClasses("custom-checkbox-menu-item")
        add(Label(action.name).also {
          if (helpText != null) {
            it.styleClass.add("title")
          }
        })
        helpText?.let {
          add(Label(it).also {
            it.styleClass.add("help")
          })
        }
      }.also {
        HBox.setHgrow(it, Priority.NEVER)
      })
    }
    this.onAction = EventHandler { e ->
      isSelected = !isSelected
      action.putValue(Action.SELECTED_KEY, isSelected)

    }

    gpActionListener[action]?.let { action.removePropertyChangeListener(it) }
    PropertyChangeListener {
      isSelected = (action.getValue(Action.SELECTED_KEY) as? java.lang.Boolean)?.booleanValue() ?: false
    }.also {
      action.addPropertyChangeListener(it)
      gpActionListener[action] = it
    }
  }
}

private val gpActionListener = WeakHashMap<GPAction, PropertyChangeListener>()
fun GPAction.asMenuItem(): MenuItem =
  if (this == GPAction.SEPARATOR) {
    SeparatorMenuItem()
  } else {
    val node: Node = getValue(Action.SELECTED_KEY)?.let { isSelected ->
      CheckBoxMenuItemNode(this, isSelected as Boolean)
    } ?: Label(name).also {label ->
      label.styleClass.add("custom-label-menu-item")
      getGlyphIcon()?.let { icon ->
        label.graphic = icon
      } ?: run {
        label.graphic = MaterialIconView(MaterialIcon.SPACE_BAR).also {
          it.styleClass.add("box")
        }
        label.styleClass.add("blank_icon")
      }
    }
    val menuItem = CustomMenuItem(node)
    this.getAccelerator()?.let {
      menuItem.accelerator = KeyCombination.keyCombination(it.toString().replace("pressed", " ").trim()
        .split("""\s+""".toRegex()).joinToString(separator = "+"))
    }
    menuItem.onAction = EventHandler { _ ->
      SwingUtilities.invokeLater {
        this.actionPerformed(null)
      }
    }

    this.addPropertyChangeListener {
      menuItem.isDisable = !this.isEnabled
    }

    menuItem.also {
      it.isDisable = !isEnabled
    }
  }

fun convertMenu(menuBar: JMenuBar): MenuBar {
  val builder = MenuBarBuilder()
  for (i in 0 until menuBar.menuCount) {
    menuBar.getMenu(i).let {jmenu ->
      val actions = mutableListOf<GPAction?>()
      for (ii in 0 until jmenu.itemCount) {
        actions.add(jmenu.getItem(ii)?.action as? GPAction)
      }
      builder.addMenu(jmenu.text, actions)
    }
  }
  return builder.build()
}
/**
 * Creates a menu item which can be rendered in the macOS screen menu bar. Such items must be plain MenuItem or
 * CheckMenuItem instances (no CustomMenuItem), and the only graphic supported there is ImageView, so we render
 * the glyph icon into a bitmap.
 */
fun GPAction.asSystemMenuItem(): MenuItem {
  if (this == GPAction.SEPARATOR) {
    return SeparatorMenuItem()
  }
  val action = this
  val menuItem = when (val isSelected = getValue(Action.SELECTED_KEY)) {
    null -> MenuItem(name).also {
      it.onAction = EventHandler { _ ->
        SwingUtilities.invokeLater {
          action.actionPerformed(null)
        }
      }
    }
    else -> CheckMenuItem(name).also {
      it.isSelected = isSelected as Boolean
      it.onAction = EventHandler { _ ->
        action.putValue(Action.SELECTED_KEY, it.isSelected)
      }
    }
  }
  getGlyphIcon()?.let { icon ->
    menuItem.graphic = ImageView(icon.toMenuIconImage())
  }
  getAccelerator()?.let {
    menuItem.accelerator = KeyCombination.keyCombination(it.toString().replace("pressed", " ").trim()
      .split("""\s+""".toRegex()).joinToString(separator = "+"))
  }
  menuItem.isDisable = !isEnabled

  gpActionListener[action]?.let { action.removePropertyChangeListener(it) }
  PropertyChangeListener { evt ->
    FXUtil.runLater {
      when (evt.propertyName) {
        Action.NAME -> menuItem.text = action.name
        "enabled" -> menuItem.isDisable = !action.isEnabled
        Action.SELECTED_KEY -> (menuItem as? CheckMenuItem)?.isSelected =
          (action.getValue(Action.SELECTED_KEY) as? Boolean) ?: false
      }
    }
  }.also {
    action.addPropertyChangeListener(it)
    gpActionListener[action] = it
  }
  return menuItem
}

/**
 * Renders a glyph icon into a bitmap. The image is passed to the native menu as is, and macOS does not re-color it
 * when the appearance changes, so we use a neutral gray which is legible on both light and dark menu backgrounds.
 */
private fun Text.toMenuIconImage(): Image {
  if (this is GlyphIcon<*>) {
    glyphSize = MENU_ICON_SIZE
  }
  // A temporary scene ensures that the icon font set via CSS is applied before taking the snapshot.
  Scene(Group(this))
  applyCss()
  fill = MENU_ICON_COLOR
  return snapshot(SnapshotParameters().also { it.fill = Color.TRANSPARENT }, null)
}

private const val MENU_ICON_SIZE = 14
private val MENU_ICON_COLOR = Color.gray(0.5)
