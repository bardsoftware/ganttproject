/*
 * Created on 25.04.2005
 */
package net.sourceforge.ganttproject.application;

import biz.ganttproject.LoggerApi;
import biz.ganttproject.app.InternationalizationCoreKt;
import biz.ganttproject.storage.AutoSaveKt;
import kotlin.Unit;
import net.sourceforge.ganttproject.AppBuilder;
import net.sourceforge.ganttproject.GPLogger;
import net.sourceforge.ganttproject.GPVersion;
import net.sourceforge.ganttproject.GanttProject;
import net.sourceforge.ganttproject.export.CommandLineExportApplication;
import org.eclipse.core.runtime.IPlatformRunnable;

import javax.swing.*;
import java.awt.*;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * @author bard
 */
public class MainApplication implements IPlatformRunnable {
  private final AtomicBoolean myLock = new AtomicBoolean(true);
  private final LoggerApi<?> logger = GPLogger.create("Window");

  @Override
  public Object run(Object args) throws Exception {
    Thread.currentThread().setContextClassLoader(getClass().getClassLoader());
    String[] cmdLine = (String[]) args;

    var appBuilder = new AppBuilder(cmdLine);
    if (appBuilder.getMainArgs().help) {
      appBuilder.getCliParser().usage();
      System.exit(0);
    }
    if (appBuilder.getMainArgs().version) {
      System.out.println(GPVersion.getCurrentVersionNumber());
      System.exit(0);
    }

    appBuilder.withLogging();
    try {
      Class.forName("javafx.application.Platform");
    } catch (Exception e) {
      var msg = String.format(
          "GanttProject requires Java Runtime with JavaFX. You are using %s %s %s. " +
              "JavaFX is available in BellSoft Liberica or Azul Zulu Java Runtime.",
          System.getProperty("java.vm.vendor"),
          System.getProperty("java.vm.name"),
          System.getProperty("java.vm.version"));
      System.err.println(msg);
      JOptionPane.showMessageDialog(null, msg, "Inappropriate Java Runtime", JOptionPane.ERROR_MESSAGE);
      System.exit(1);
    }
    if (!appBuilder.isCli()) {
      appBuilder.withSplash();
      appBuilder.withWindowVisible();
      appBuilder.whenWindowOpened((ganttProject) -> {
        AutoSaveKt.createAutosaveCleanup().run();
        return Unit.INSTANCE;
      });
      if (appBuilder.getMainArgs().fixMenuBarTitle) {
        appBuilder.runBeforeUi(() -> {
          try {
            var toolkit = Toolkit.getDefaultToolkit();
            var awtAppClassNameField = toolkit.getClass().getDeclaredField("awtAppClassName");
            awtAppClassNameField.setAccessible(true);
            awtAppClassNameField.set(toolkit, InternationalizationCoreKt.getRootLocalizer().formatText("appliTitle"));
          } catch (NoSuchFieldException | IllegalAccessException ex) {
            System.err.println("Can't set awtAppClassName (needed on Linux to show app name in the top panel)");
          }
          return Unit.INSTANCE;
        });
      }
    } else {
      appBuilder.whenDocumentReady(project -> {
        var executor = Executors.newSingleThreadExecutor();
        executor.submit(() -> {
          var cliApp = new CommandLineExportApplication();
          cliApp.export(appBuilder.getCliArgs(), project, ((GanttProject) project).getUIFacade());
          GanttProject.doQuitApplication(true);
          // There is no window to close in the command line mode, so we terminate JavaFX explicitly.
          javafx.application.Platform.exit();
        });
        return Unit.INSTANCE;
      });
    }
    var files = appBuilder.getMainArgs().file;
    if (files != null && !files.isEmpty()) {
      appBuilder.withDocument(files.get(0));
    } else {
      appBuilder.withDocument(null);
    }


    Consumer<Boolean> onApplicationQuit = myLock::set;
    GanttProject.setApplicationQuitCallback(onApplicationQuit);
    appBuilder.launch();

    logger.debug("Program terminated");
    GPLogger.close();
    if (myLock.get()) {
      System.exit(0);
    }
    return null;
  }

}
