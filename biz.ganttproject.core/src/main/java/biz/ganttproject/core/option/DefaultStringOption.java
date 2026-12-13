/*
Copyright 2003-2012 Dmitry Barashev, GanttProject Team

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
package biz.ganttproject.core.option;

import kotlin.Unit;

import java.util.Objects;

public class DefaultStringOption extends GPAbstractOption<String> implements StringOption {
  public DefaultStringOption(String id) {
    super(id);
  }

  public DefaultStringOption(String id, String initialValue) {
    super(id, initialValue);
  }

  @Override
  public String getPersistentValue() {
    return getValue();
  }

  @Override
  public void loadPersistentValue(String value) {
    setValue(value);
  }

  @Override
  public void visitPropertyPaneBuilder(PropertyPaneBuilder builder) {
    ValueValidator<String> validator = getValidator();
    ObservableString observableString = new ObservableString(
      getID(), getValue(), validator == null ? ValidatorsKt.getVoidValidator() : validator, isScreened());

    // Sync changes from the observable property to the option.
    observableString.addWatcher(event -> {
      if (!Objects.equals(getValue(), event.getNewValue())) {
        setValue(event.getNewValue(), event.getTrigger());
      }
      return Unit.INSTANCE;
    });

    // Sync changes from the option to the observable property.
    // TODO(dbarashev): this listener is never removed, same as in DefaultColorOption.
    addChangeValueListener(event -> {
      String newValue = (String) event.getNewValue();
      if (!Objects.equals(observableString.getValue(), newValue)) {
        observableString.set(newValue, event.getTriggerID());
      }
    });

    builder.text(observableString, isScreened() ? options -> {
      options.setScreened(true);
      return Unit.INSTANCE;
    } : null);
  }
}
