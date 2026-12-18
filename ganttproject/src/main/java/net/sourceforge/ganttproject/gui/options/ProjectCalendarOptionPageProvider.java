/*
GanttProject is an opensource project management tool. License: GPL3
Copyright (C) 2011 Dmitry Barashev

This program is free software; you can redistribute it and/or
modify it under the terms of the GNU General Public License
as published by the Free Software Foundation; either version 3
of the License, or (at your option) any later version.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU General Public License for more details.

You should have received a copy of the GNU General Public License
along with this program; if not, write to the Free Software
Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301, USA.
 */
package net.sourceforge.ganttproject.gui.options;

import biz.ganttproject.FxUiComponent;
import biz.ganttproject.core.option.GPOptionGroup;
import javafx.scene.Node;

/**
 * Provides project calendar settings page in the settings dialog.
 *
 * @author Dmitry Barashev
 */
public class ProjectCalendarOptionPageProvider extends OptionPageProviderBase implements FxUiComponent {
  private ProjectCalendarOptionPageFx myFxPage;

  public ProjectCalendarOptionPageProvider() {
    super("project.calendar");
  }

  @Override
  public GPOptionGroup[] getOptionGroups() {
    return new GPOptionGroup[0];
  }

  @Override
  public Node buildNode() {
    myFxPage = new ProjectCalendarOptionPageFx(getProject(), getUiFacade());
    return myFxPage.getNode();
  }

  @Override
  public void commit() {
    if (myFxPage != null) {
      myFxPage.commit();
    }
  }
}
