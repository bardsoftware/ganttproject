/*
GanttProject is an opensource project management tool. License: GPL3
Copyright (C) 2011 Dmitry Barashev, GanttProject team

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
package net.sourceforge.ganttproject;

import biz.ganttproject.FXUtil;
import biz.ganttproject.app.AppearanceManager;
import biz.ganttproject.app.*;
import biz.ganttproject.core.option.*;
import biz.ganttproject.core.option.FontSpec.Size;
import biz.ganttproject.core.table.ColumnList;
import biz.ganttproject.lib.fx.TreeCollapseView;
import com.google.common.base.MoreObjects;
import com.google.common.base.Objects;
import com.google.common.base.Strings;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.sandec.mdfx.MarkdownView;
import com.vladsch.flexmark.html2md.converter.FlexmarkHtmlConverter;
import com.vladsch.flexmark.util.data.MutableDataSet;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.stage.Modality;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import kotlin.Unit;
import net.sourceforge.ganttproject.action.CancelAction;
import net.sourceforge.ganttproject.action.GPAction;
import net.sourceforge.ganttproject.action.zoom.ZoomActionSet;
import net.sourceforge.ganttproject.chart.Chart;
import net.sourceforge.ganttproject.chart.GanttChart;
import net.sourceforge.ganttproject.chart.TimelineChart;
import net.sourceforge.ganttproject.document.Document.DocumentException;
import net.sourceforge.ganttproject.gui.*;
import net.sourceforge.ganttproject.gui.options.OptionsPageBuilder;
import net.sourceforge.ganttproject.gui.options.OptionsPageBuilder.I18N;
import net.sourceforge.ganttproject.gui.options.model.GP1XOptionConverter;
import net.sourceforge.ganttproject.gui.scrolling.ScrollingManager;
import net.sourceforge.ganttproject.gui.scrolling.ScrollingManagerImpl;
import net.sourceforge.ganttproject.gui.view.GPViewManager;
import net.sourceforge.ganttproject.gui.view.ViewProvider;
import net.sourceforge.ganttproject.gui.zoom.ZoomManager;
import net.sourceforge.ganttproject.language.GanttLanguage;
import net.sourceforge.ganttproject.language.LanguageOption;
import net.sourceforge.ganttproject.language.ShortDateFormatOption;
import net.sourceforge.ganttproject.resource.ResourceSelectionManager;
import net.sourceforge.ganttproject.task.Task;
import net.sourceforge.ganttproject.task.TaskSelectionManager;
import net.sourceforge.ganttproject.task.TaskView;
import net.sourceforge.ganttproject.undo.GPUndoManager;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.core.runtime.jobs.ProgressProvider;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.event.HyperlinkEvent.EventType;
import javax.swing.plaf.FontUIResource;
import java.awt.*;
import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.List;
import java.util.*;
import java.util.logging.Level;

import static net.sourceforge.ganttproject.DialogBuilderKt.createDialogFx;

class UIFacadeImpl extends ProgressProvider implements UIFacade {
  private final ScrollingManager myScrollingManager;
  private final ZoomManager myZoomManager;
  private final UIFacade myFallbackDelegate;
  private final TaskSelectionManager myTaskSelectionManager;
  private final ResourceSelectionManager myResourceSelectionManager = new ResourceSelectionManager();

  private final List<GPOptionGroup> myOptionGroups = Lists.newArrayList();
  private final GPOptionGroup myAppearanceOptions;
  private final GPOptionGroup myLocalizationOptions;
  private final GPOptionGroup myLogoOptions;
  private final LafOption myLafOption;
  private final DefaultFileOption myLogoOption;
  private final NotificationManager myNotificationManager;
  private final TaskView myTaskView = new TaskView();
  private final Map<String, Font> myOriginalFonts = Maps.newHashMap();
  private final List<Runnable> myOnUpdateComponentTreeUiCallbacks = Lists.newArrayList();
  private final Stage myWindow;
  private float myLastScale = 0;

  private static Map<FontSpec.Size, String> getSizeLabels() {
    Map<FontSpec.Size, String> result = Maps.newHashMap();
    for (FontSpec.Size size : FontSpec.Size.values()) {
      result.put(size, GanttLanguage.getInstance().getText("optionValue.ui.appFontSpec." + size.toString() + ".label"));
    }
    return result;
  }

  private final DefaultFontOption myAppFontOption = new DefaultFontOption(
      "appFontSpec", new FontSpec("Dialog", FontSpec.Size.NORMAL), getFontFamilies()) {
    @Override
    public Map<FontSpec.Size, String> getSizeLabels() {
      return UIFacadeImpl.getSizeLabels();
    }
  };
  private final DefaultFontOption myChartFontOption = new DefaultFontOption(
      "chartFontSpec", new FontSpec("Dialog", FontSpec.Size.NORMAL), getFontFamilies()) {
    @Override
    public Map<Size, String> getSizeLabels() {
      return UIFacadeImpl.getSizeLabels();
    }
  };
  private final DefaultIntegerOption myDpiOption = new DefaultIntegerOption("screenDpi", DEFAULT_DPI);
  private final DefaultDoubleOption myRowPaddingOption = new DefaultDoubleOption("taskRowPadding", 20.0);
  @Override
  public IntegerOption getDpiOption() {
    return myDpiOption;
  }

  public GPOption<String> getLafOption() {
    return myLafOption;
  }


  private ChangeValueListener myAppFontValueListener;
  private final LanguageOption myLanguageOption;
  private final IGanttProject myProject;
  private FontSpec myLastFontSpec;
  private final AppearanceManager appearanceManager = new AppearanceManager(myAppFontOption);

  UIFacadeImpl(Stage stage, NotificationManagerImpl notificationManager,
               final IGanttProject project, UIFacade fallbackDelegate) {
    myWindow = stage;
    myProject = project;
    myScrollingManager = new ScrollingManagerImpl();
    myZoomManager = new ZoomManager(project.getTimeUnitStack());
    myFallbackDelegate = fallbackDelegate;
    Job.getJobManager().setProgressProvider(this);
    myTaskSelectionManager = new TaskSelectionManager(project::getTaskManager);
    myNotificationManager = notificationManager;

    myLafOption = new LafOption(this);
    final ShortDateFormatOption shortDateFormatOption = new ShortDateFormatOption();
    final DefaultStringOption dateSampleOption = new DefaultStringOption("ui.dateFormat.sample");
    dateSampleOption.setWritable(false);
    final DefaultBooleanOption dateFormatSwitchOption = new DefaultBooleanOption("ui.dateFormat.switch", true);

    myLanguageOption = new LanguageOption() {
      {
        GanttLanguage.getInstance().addListener(event -> {
          Locale selected = getSelectedValue();
          reloadValues(GanttLanguage.getInstance().getAvailableLocales());
          setSelectedValue(selected);
        });
      }

      @Override
      protected void applyLocale(Locale locale) {
        if (locale == null) {
          // Selected Locale was not available, so use default Locale
          locale = Locale.getDefault();
        }
        GanttLanguage.getInstance().setLocale(locale);
      }
    };
    myLanguageOption.addChangeValueListener(new ChangeValueListener() {
      @Override
      public void changeValue(ChangeValueEvent event) {
        // Language changed...
        if (dateFormatSwitchOption.isChecked()) {
          // ... update default date format option
          Locale selected = myLanguageOption.getSelectedValue();
          shortDateFormatOption.setSelectedLocale(selected);
        }
      }
    });
    dateFormatSwitchOption.addChangeValueListener(new ChangeValueListener() {
      private String customFormat;

      @Override
      public void changeValue(ChangeValueEvent event) {
        shortDateFormatOption.setWritable(!dateFormatSwitchOption.isChecked());
        if (dateFormatSwitchOption.isChecked()) {
          customFormat = shortDateFormatOption.getValue();
          // Update to default date format
          Locale selected = myLanguageOption.getSelectedValue();
          shortDateFormatOption.setSelectedLocale(selected);
          dateSampleOption.setValue(shortDateFormatOption.formatDate(new Date()));
        } else if (customFormat != null) {
          shortDateFormatOption.setValue(customFormat);
        }
      }
    });
    // The switch listener updates the writable state only when the switch value changes. If the default date format
    // is used, which is the initial value of the switch, it may never change, so we set the initial state here.
    shortDateFormatOption.setWritable(!dateFormatSwitchOption.isChecked());
    shortDateFormatOption.addChangeValueListener(new ChangeValueListener() {
      @Override
      public void changeValue(ChangeValueEvent event) {
        // Update date sample
        dateSampleOption.setValue(shortDateFormatOption.formatDate(new Date()));
      }
    });

    // The appearance and localization options are shown on separate settings pages, however, both groups have
    // the same id "ui". The options are persisted with keys <group id>.<option id>, so the shared id keeps
    // the keys that GanttProject has always used, e.g. ui.laf or ui.language, and the settings saved
    // by the previous versions are read as before. The option ids are unique across both groups.
    I18N i18n = new OptionsPageBuilder.I18N();
    myAppearanceOptions = new GPOptionGroup("ui",
        myLafOption, myAppFontOption, myChartFontOption, myRowPaddingOption, myDpiOption);
    myAppearanceOptions.setI18Nkey(i18n.getCanonicalOptionLabelKey(myLafOption), "looknfeel");
    myAppearanceOptions.setTitled(false);

    myLocalizationOptions = new GPOptionGroup("ui",
        myLanguageOption, dateFormatSwitchOption, shortDateFormatOption, dateSampleOption);
    myLocalizationOptions.setI18Nkey(i18n.getCanonicalOptionLabelKey(myLanguageOption), "language");
    myLocalizationOptions.setTitled(false);

    // The logo option is shown on the same page as the appearance options, but it stays in its own group,
    // to keep its persistent key ui2.ui.logo.
    myLogoOption = new DefaultFileOption("ui.logo");
    // Evaluated each time the editor is built, so the texts follow the current language.
    myLogoOption.setDisplayOptions(displayOptions -> {
      var localizer = InternationalizationCoreKt.getRootLocalizer();
      displayOptions.setChooserTitle(localizer.formatText("option.ui.logo.label"));
      displayOptions.setBrowseButtonText(localizer.formatText("fileChooser.browse"));
      // Applies the textfield-with-button style to the Browse button in the settings dialog.
      displayOptions.getEditorStyles().add("file-chooser");
      // The image formats that getLogo can read.
      displayOptions.getExtensionFilters().add(new FileExtensionFilter(localizer.formatText("filterpng"), List.of("*.png")));
      displayOptions.getExtensionFilters().add(new FileExtensionFilter(localizer.formatText("filterjpg"), List.of("*.jpg", "*.jpeg")));
      return Unit.INSTANCE;
    });
    myLogoOptions = new GPOptionGroup("ui2", myLogoOption);
    myLogoOptions.setTitled(false);
    addOptions(myAppearanceOptions);
    addOptions(myLocalizationOptions);
    addOptions(myLogoOptions);
  }

  private List<String> getFontFamilies() {
    return FontManager.INSTANCE.getFontFamilies();
  }

  @Override
  public ScrollingManager getScrollingManager() {
    return myScrollingManager;
  }

  @Override
  public ZoomManager getZoomManager() {
    return myZoomManager;
  }

  @Override
  public GPUndoManager getUndoManager() {
    return myFallbackDelegate.getUndoManager();
  }

  @Override
  public ZoomActionSet getZoomActionSet() {
    return myFallbackDelegate.getZoomActionSet();
  }

  @Override
  public void showPopupMenu(Component invoker, Action[] actions, int x, int y) {
    showPopupMenu(invoker, Arrays.asList(actions), x, y);
  }

  @Override
  public void showPopupMenu(Component invoker, Collection<Action> actions, int x, int y) {
    JPopupMenu menu = new JPopupMenu();
    var builder = new MenuBuilderSwing(menu);
    actions.forEach((action) -> {
      if (action instanceof GPAction) {
        builder.items((GPAction) action);
      }
    });
    menu.applyComponentOrientation(getLanguage().getComponentOrientation());
    menu.show(invoker, x, y);
  }

  @Override
  public Dialog createDialog(JComponent content, Action[] buttonActions, String title, String dialogId) {
    //return new DialogBuilder(null).createDialog(content, buttonActions, title);
    return createDialogFx(content, buttonActions, title, dialogId);
  }

  @Override
  public void showOptionDialog(int messageType, String message, Action[] actions) {
    var i18n = InternationalizationCoreKt.getRootLocalizer();
    FXUtil.INSTANCE.runLater(() -> {
      Alert alert = null;
      var alertType = messageType & ~(HTML_MESSAGE_FORMAT | MARKDOWN_MESSAGE_FORMAT);
      if (alertType == JOptionPane.INFORMATION_MESSAGE) {
        alert = new Alert(Alert.AlertType.INFORMATION);
        alert.initStyle(StageStyle.UNDECORATED);
        alert.setHeaderText("Information");
      } else if (alertType == JOptionPane.WARNING_MESSAGE) {
        alert = new Alert(Alert.AlertType.WARNING);
        alert.setHeaderText(i18n.formatText("warning"));
        alert.initStyle(StageStyle.UNDECORATED);
      } else if (alertType == JOptionPane.QUESTION_MESSAGE) {
        alert = new Alert(Alert.AlertType.CONFIRMATION);
        alert.setHeaderText(i18n.formatText("question"));
        alert.initStyle(StageStyle.UNDECORATED);
        alert.initModality(Modality.WINDOW_MODAL);
      } else if (alertType == JOptionPane.ERROR_MESSAGE) {
        alert = new Alert(Alert.AlertType.ERROR);
        alert.setHeaderText(i18n.formatText("error"));
        alert.initStyle(StageStyle.UNDECORATED);
      }
      assert alert != null;

      alert.initOwner(myWindow);
      Node content;
      if ((messageType & HTML_MESSAGE_FORMAT) != 0) {
        content = new MarkdownView("""
          %s
          """.formatted(FlexmarkHtmlConverter.builder(new MutableDataSet()).build().convert(message)));
      } else if ((messageType & MARKDOWN_MESSAGE_FORMAT) != 0) {
        content = new MarkdownView("""
          %s
          """.formatted(message));
      } else {
        var label = new Label(message);
        label.setWrapText(true);
        // modena.css pads the content label only while it is a direct child of the dialog pane.
        // Inside the scroll pane that rule no longer matches, so the padding is restored here, in
        // em so that it follows the font size.
        label.setStyle("-fx-padding: 1.333em 0.833em 0 0.833em;");
        content = label;
      }
      alert.getDialogPane().setContent(makeScrollable(content, myWindow));

      List<ButtonType> buttons = new ArrayList<>();
      for (Action action : actions) {
        buttons.add(new ButtonType(action.getValue(Action.NAME).toString()));
      }
      alert.getButtonTypes().setAll(buttons);
      Optional<ButtonType> result = alert.showAndWait();
      if (!result.isPresent()) {
        for (Action action : actions) {
          if (action instanceof CancelAction) {
            action.actionPerformed(null);
            return Unit.INSTANCE;
          }
        }
      } else {
        for (Action action : actions) {
          if (action.getValue(Action.NAME).equals(result.get().getText())) {
            action.actionPerformed(null);
            return Unit.INSTANCE;
          }
        }
      }
      return Unit.INSTANCE;
    });
  }

  /** The preferred content width that DialogPane.createContentLabel hard-codes. */
  private static final double CONTENT_WIDTH = 360;
  /** The share of the screen height a message may fill before it starts scrolling. */
  private static final double MAX_CONTENT_HEIGHT_RATIO = 0.6;

  /**
   * Wraps the message of an alert into a scroll pane.
   *
   * <p>The dialog pane never grows sideways: the content width is fixed, either by
   * {@code DialogPane.createContentLabel}, which does {@code label.setPrefWidth(360)}, or by us
   * below. A long message therefore only grows downwards, until the window manager clips it at the
   * bottom of the screen and pushes the buttons off with it. Capping the height and scrolling the
   * overflow keeps the whole message reachable.
   */
  private static Node makeScrollable(Node content, Stage owner) {
    // The dialog is centred on its owner, so cap the height against the owner's screen: on a
    // multi-monitor setup the primary screen may be taller than the one the main window sits on.
    var maxHeight = screenOf(owner).getVisualBounds().getHeight() * MAX_CONTENT_HEIGHT_RATIO;
    var scroll = new ScrollPane(content) {
      // DialogPane sizes itself from the preferred height of its content and pays no attention to
      // the content maximum, so a cap only bites when it is applied to the preferred height.
      @Override
      protected double computePrefHeight(double width) {
        return Math.min(super.computePrefHeight(width), maxHeight);
      }
    };
    // The same width createContentLabel would have asked for, so that a short plain-text message
    // keeps the size it has today.
    scroll.setPrefWidth(CONTENT_WIDTH);
    // Let the text wrap to the viewport width. Not fitToHeight, which would stretch the content to
    // the viewport and so defeat the scrolling.
    scroll.setFitToWidth(true);
    // A scroll pane is not focus-traversable by default, and focus goes to the default button, so
    // a keyboard-only user could not scroll a message that overflows. Once the pane is reachable
    // with Tab, the arrow and Page keys scroll it.
    scroll.setFocusTraversable(true);
    // A scroll pane brings a border, a background and padding of its own from modena.css. The
    // first two would draw a box around a message that never had one, and the padding would widen
    // the dialog past the width it has today. Clearing -fx-background-color takes the border and
    // the box with it, because modena paints both from that one property.
    // Do not reach for -fx-background here, tempting as it looks: modena derives the text colour
    // from it, with -fx-text-background-color: ladder(-fx-background, -fx-light-text-color 45%,
    // -fx-dark-text-color 46%, ...). Setting it to transparent puts the ladder at the dark end and
    // every label inside the scroll pane turns white on white. The viewport keeps painting the
    // untouched -fx-background, which is the colour the dialog pane itself uses, so leaving it
    // alone costs nothing.
    scroll.setStyle("-fx-background-color: transparent; -fx-padding: 0;");
    return scroll;
  }

  /** The screen that shows the given window, or the primary screen when that cannot be told. */
  private static Screen screenOf(Stage window) {
    return Screen.getScreensForRectangle(window.getX() + window.getWidth() / 2, window.getY() + window.getHeight() / 2, 1, 1)
      .stream().findFirst().orElse(Screen.getPrimary());
  }

  @Override
  public NotificationManager getNotificationManager() {
    return myNotificationManager;
  }

  @Override
  public ViewProvider getGanttViewProvider() {
    return myFallbackDelegate.getGanttViewProvider();
  }

  @Override
  public ViewProvider getResourceViewProvider() {
    return myFallbackDelegate.getResourceViewProvider();
  }

  /**
   * Show and log the exception
   */
  @Override
  public void showErrorDialog(Throwable e) {
    showNotificationDialog(NotificationChannel.ERROR, buildMessage(e));
  }

  private static String buildMessage(Throwable e) {
    StringBuilder result = new StringBuilder();
    String lastMessage = null;
    while (e != null) {
      if (e.getMessage() != null && !Objects.equal(lastMessage, e.getMessage())) {
        result.append(e.getMessage()).append("<br>");
        lastMessage = e.getMessage();
      }
      e = e.getCause();
    }
    return result.toString();
  }

  @Override
  public void showErrorDialog(String errorMessage) {
    GPLogger.log(errorMessage);
    showNotificationDialog(NotificationChannel.ERROR, errorMessage);
  }

  @Override
  public void showNotificationDialog(NotificationChannel channel, String message) {
    String i18nPrefix = channel.name().toLowerCase() + ".channel.";
    getNotificationManager().addNotifications(Collections.singletonList(getNotificationManager().createNotification(
      channel,
      i18n(i18nPrefix + "itemTitle"),
      InternationalizationCoreKt.getRootLocalizer().formatText(i18nPrefix + "itemBody", message),
      e -> {
        if (e.getEventType() != EventType.ACTIVATED) {
          return;
        }
        if ("localhost".equals(e.getURL().getHost()) && "/log".equals(e.getURL().getPath())) {
          onViewLog();
        } else {
          NotificationManager.DEFAULT_HYPERLINK_LISTENER.hyperlinkUpdate(e);
        }
      }
    )));
  }

  protected void onViewLog() {
    ViewLogDialog.show();
  }

  private static String i18n(String key) {
    return GanttLanguage.getInstance().getText(key);
  }

  void resetErrorLog() {
  }

  @Override
  public GanttChart getGanttChart() {
    return myFallbackDelegate.getGanttChart();
  }

  @Override
  public TimelineChart getResourceChart() {
    return myFallbackDelegate.getResourceChart();
  }

  @Override
  public Chart getActiveChart() {
    return myFallbackDelegate.getActiveChart();
  }

  @Override
  public GPViewManager getViewManager() {
    return myFallbackDelegate.getViewManager();
  }

  @Override
  public void refresh() {
    myFallbackDelegate.refresh();
  }

  private SimpleBarrier<Boolean> myWindowOpenedBarrier = new SimpleBarrier<>();


  @Override
  public void onWindowOpened(Runnable code) {
    myWindowOpenedBarrier.await(value -> {
      code.run();
      return Unit.INSTANCE;
    });
  }

  @Override
  public SimpleBarrier<Boolean> getWindowOpenedBarrier() {
    return myWindowOpenedBarrier;
  }

  public Barrier<Boolean> quitApplication(boolean withSystemExit) {
    return myFallbackDelegate.quitApplication(withSystemExit);
  }
  private static GanttLanguage getLanguage() {
    return GanttLanguage.getInstance();
  }

  static String getExceptionReport(Throwable e) {
    StringBuilder result = new StringBuilder();
    result.append(e.getMessage());
    if (!(e instanceof DocumentException)) {
      result.append("\n\n");
      StringWriter stringWriter = new StringWriter();
      PrintWriter writer = new PrintWriter(stringWriter);
      e.printStackTrace(writer);
      writer.close();
      result.append(stringWriter.getBuffer().toString());
    }
    return result.toString();
  }

  @Override
  public void setWorkbenchTitle(String title) {
    //++myMainFrame.setTitle(title);

  }

  @Override
  public IProgressMonitor createMonitor(Job job) {
    // TODO: implement progress monitor
    return null;
  }

  @Override
  public IProgressMonitor createProgressGroup() {
    // TODO: implement progress monitor
    return null;
  }

  @Override
  public IProgressMonitor createMonitor(Job job, IProgressMonitor group, int ticks) {
    return group;
  }

  @Override
  public IProgressMonitor getDefaultMonitor() {
    return null;
  }

  @Override
  public TaskView getCurrentTaskView() {
    return myTaskView;
  }

//  @Override
//  public TaskTreeUIFacade getTaskTree() {
//    return myFallbackDelegate.getTaskTree();
//  }

  @Override
  public TreeCollapseView<Task> getTaskCollapseView() {
    return myFallbackDelegate.getTaskCollapseView();
  }

  @Override
  public ColumnList getTaskColumnList() {
    return myFallbackDelegate.getTaskColumnList();
  }

  @Override
  public ColumnList getResourceColumnList() {
    return myFallbackDelegate.getResourceColumnList();
  }

  @Override
  public TaskSelectionContext getTaskSelectionContext() {
    return myTaskSelectionManager;
  }

  @Override
  public TaskSelectionManager getTaskSelectionManager() {
    return myTaskSelectionManager;
  }

  public ResourceSelectionManager getResourceSelectionManager() {
    return myResourceSelectionManager;
  }

  @Override
  public GanttLookAndFeelInfo getLookAndFeel() {
    return myLafOption.getLookAndFeel();
  }

  @Override
  public void setLookAndFeel(final GanttLookAndFeelInfo laf) {
    if (laf == null) {
      return;
    }
    SwingUtilities.invokeLater(new Runnable() {
      @Override
      public void run() {
        if (!doSetLookAndFeel(laf)) {
          doSetLookAndFeel(GanttLookAndFeels.getGanttLookAndFeels().getDefaultInfo());
        }
        if (myAppFontValueListener == null) {
          myAppFontValueListener = new ChangeValueListener() {
            @Override
            public void changeValue(ChangeValueEvent event) {
              SwingUtilities.invokeLater(new Runnable() {
                @Override
                public void run() {
                  updateFonts();
                  updateComponentTreeUI();
                }
              });
            }
          };
          myAppFontOption.addChangeValueListener(myAppFontValueListener);
          myDpiOption.addChangeValueListener(new ChangeValueListener() {
            @Override
            public void changeValue(ChangeValueEvent event) {
              if (myDpiOption.getValue() >= UIFacade.DEFAULT_DPI) {
                updateFonts();
              }
            }
          });
        }
      }
    });
  }

  private boolean doSetLookAndFeel(GanttLookAndFeelInfo laf) {
    try {
      UIManager.setLookAndFeel(laf.getClassName());
      updateFonts();
      updateComponentTreeUI();
      return true;
    } catch (Exception e) {
      GPLogger.getLogger(UIFacade.class).log(Level.SEVERE,
          "Can't find the LookAndFeel\n" + laf.getClassName() + "\n" + laf.getName(), e);
      return false;
    }
  }

  private void updateComponentTreeUI() {
    //++SwingUtilities.updateComponentTreeUI(myMainFrame);
    //myMainFrame.pack();
    SwingUtilities.invokeLater(new Runnable() {
      public void run() {
        for (Runnable r : myOnUpdateComponentTreeUiCallbacks) {
          r.run();
        }
        getGanttChart().reset();
        getResourceChart().reset();
      }
    });
  }

  private void updateFonts() {
    if (myOriginalFonts.isEmpty()) {
      UIDefaults defaults = UIManager.getDefaults();
      for (int i = 0; i < 3; i++) {
        try {
          for (Enumeration<Object> keys = defaults.keys(); keys.hasMoreElements(); ) {
            String key = String.valueOf(keys.nextElement());
            Object obj = UIManager.get(key);
            if (obj instanceof Font f) {
              myOriginalFonts.put(key, f);
            }
          }
          break;
        } catch (ConcurrentModificationException e) {
          continue;
        }
      }
    }
    FontSpec currentSpec = myAppFontOption.getValue();
    float dpiScale = myDpiOption.getValue().floatValue() / DEFAULT_DPI;
    if (currentSpec != null && (!currentSpec.equals(myLastFontSpec) || dpiScale != myLastScale)) {
      for (Map.Entry<String, Font> font : myOriginalFonts.entrySet()) {
        float newSize = (font.getValue().getSize() * currentSpec.getSize().getFactor() * dpiScale);
        Font newFont;
        if (Strings.isNullOrEmpty(currentSpec.getFamily())) {
          newFont = font.getValue().deriveFont(newSize);
        } else {
          newFont = new FontUIResource(currentSpec.getFamily(), font.getValue().getStyle(), (int) newSize);
        }
        UIManager.put(font.getKey(), newFont);
      }
      myLastFontSpec = currentSpec;
      myLastScale = dpiScale;
    }
  }

  static class LafOption extends DefaultEnumerationOption<GanttLookAndFeelInfo> implements GP1XOptionConverter {
    private final UIFacade myUiFacade;

    LafOption(UIFacade uiFacade) {
      super("laf", GanttLookAndFeels.getGanttLookAndFeels().getInstalledLookAndFeels());
      myUiFacade = uiFacade;
      if (!System.getProperty("os.name").toLowerCase().contains("os x")) {
        setValue("Plastic");
      }
    }

    public GanttLookAndFeelInfo getLookAndFeel() {
      return GanttLookAndFeels.getGanttLookAndFeels().getInfoByName(getValue());
    }

    @Override
    protected String objectToString(GanttLookAndFeelInfo laf) {
      return laf.getName();
    }

    @Override
    public void commit() {
      super.commit();
      myUiFacade.setLookAndFeel(GanttLookAndFeels.getGanttLookAndFeels().getInfoByName(getValue()));
    }

    @Override
    public String getTagName() {
      return "looknfeel";
    }

    @Override
    public String getAttributeName() {
      return "name";
    }

    @Override
    public void loadValue(String legacyValue) {
      resetValue(legacyValue, true);
      myUiFacade.setLookAndFeel(GanttLookAndFeels.getGanttLookAndFeels().getInfoByName(legacyValue));
    }
  }

  public DefaultEnumerationOption<Locale> getLanguageOption() {
    return myLanguageOption;
  }

  @Override
  public GPOptionGroup[] getOptions() {
    return myOptionGroups.toArray(new GPOptionGroup[0]);
  }

  @Override
  public GPOptionGroup getAppearanceOptions() {
    return myAppearanceOptions;
  }

  @Override
  public GPOptionGroup getLocalizationOptions() {
    return myLocalizationOptions;
  }

  @Override
  public GPOptionGroup getLogoOptions() {
    return myLogoOptions;
  }

  @Override
  public void addOnUpdateComponentTreeUi(Runnable callback) {
    myOnUpdateComponentTreeUiCallbacks.add(callback);
  }

  @Override
  public Image getLogo() {
    var optionValue = myLogoOption.getValue();
    if (optionValue == null || optionValue.trim().isEmpty()) {
      return DEFAULT_LOGO.getImage();
    }
    File imageFile = new File(optionValue);
    try {
      if (imageFile.exists() && !imageFile.isDirectory() && imageFile.canRead()) {
        return MoreObjects.firstNonNull(ImageIO.read(imageFile), DEFAULT_LOGO.getImage());
      }
      GPLogger.create("App.Logo").error(
        String.format("When reading logo file=%s: file does not exist or is not readable", optionValue), new Object[0], Collections.emptyMap(), null
      );
    } catch (Exception e) {
      GPLogger.create("App.Logo").error(
        String.format("Failed to create image from file %s", imageFile), new Object[0], Collections.emptyMap(), e
      );
    }
    return DEFAULT_LOGO.getImage();
  }

  void addOptions(GPOptionGroup options) {
    myOptionGroups.add(options);
  }

  FontOption getChartFontOption() {
    return myChartFontOption;
  }

  FontOption getAppFontOption() {
    return myAppFontOption;
  }

  DoubleOption getRowPaddingOption() {
    return myRowPaddingOption;
  }
}
