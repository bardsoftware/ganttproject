/*
Copyright 2012-2026 GanttProject Team, BarD Software s.r.o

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

import java.io.File

/**
 * Simple implementation of a file option which is actually just a string option with the file path.
 * An empty path means no file.
 *
 * @author dbarashev (Dmitry Barashev)
 */
open class DefaultFileOption(id: String) : DefaultStringOption(id), FileOption {
  /**
   * The display options of the file editor, e.g. whether it chooses a directory, the file extension filters
   * or the localized chooser texts. The owner of a page may set them before the editor is built.
   */
  var displayOptions: (FileDisplayOptions.() -> Unit)? = null

  /**
   * Returns the file that the application uses while the path is empty. The editor shows it in place of
   * the empty path, and it doesn't change the option value unless the user edits it.
   */
  var defaultFile: (() -> File?)? = null

  private fun String?.toDisplayedFile() = toFile() ?: defaultFile?.invoke()

  override fun visitPropertyPaneBuilder(builder: PropertyPaneBuilder) {
    val observableFile = ObservableFile(id, value.toDisplayedFile())

    // Sync changes from the observable property to the option.
    observableFile.addWatcher { event ->
      // The editor shows the default file when the path is reset to empty, and this must not set the path.
      if (event.trigger == observableFile) {
        return@addWatcher
      }
      val path = event.newValue?.path ?: ""
      if (path != (value ?: "")) {
        setValue(path, observableFile)
      }
    }

    // Sync changes from the option to the observable property.
    builder.onDispose(addChangeValueListener { event ->
      if (event.triggerID != observableFile) {
        observableFile.set((event.newValue as String?).toDisplayedFile(), observableFile)
      }
    })

    builder.file(observableFile, displayOptions)

    // The editor watches the writable state of the observable property, so we set it once the editor is created.
    observableFile.setWritable(isWritable)
    builder.onDispose(isWritableProperty.registerWatcher { event -> observableFile.setWritable(event.newValue) })
  }
}

private fun String?.toFile() = this?.takeIf { it.isNotBlank() }?.let { File(it) }
