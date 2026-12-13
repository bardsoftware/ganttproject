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

import biz.ganttproject.core.option.GPOptionGroup;

import java.awt.Component;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The "Application UI" page with the application options that have no page of their own: the local storage
 * options. The look and feel options, including the logo, and the localization options are shown on JavaFX pages,
 * see {@link AppearanceOptionPageProvider} and {@link LocalizationOptionPageProvider}.
 */
public class InterfaceOptionPageProvider extends OptionPageProviderBase {
  public static final String ID = "ui.general";

  public InterfaceOptionPageProvider() {
    super(ID);
  }

  @Override
  public GPOptionGroup[] getOptionGroups() {
    var uiFacade = getUiFacade();
    List<GPOptionGroup> groups = new ArrayList<>(Arrays.stream(uiFacade.getOptions())
        .filter(group -> group != uiFacade.getAppearanceOptions()
            && group != uiFacade.getLocalizationOptions()
            && group != uiFacade.getLogoOptions())
        .toList());
    groups.add(getProject().getDocumentManager().getLocalStorageOptions());
    return groups.toArray(new GPOptionGroup[0]);
  }

  @Override
  public boolean hasCustomComponent() {
    return true;
  }

  @Override
  public Component buildPageComponent() {
    OptionsPageBuilder builder = new OptionsPageBuilder();
    builder.setUiFacade(getUiFacade());
    return builder.buildPage(getOptionGroups(), getPageID());
  }
}
