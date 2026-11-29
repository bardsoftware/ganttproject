// Copyright (C) 2018 BarD Software
package net.sourceforge.ganttproject;

import biz.ganttproject.app.AboutKt;
import biz.ganttproject.desktop.DesktopAdapter;
import biz.ganttproject.desktop.GanttProjectApi;
import biz.ganttproject.desktop.QuitResponse;
import kotlin.Unit;
import kotlin.jvm.functions.Function1;
import net.sourceforge.ganttproject.action.edit.SettingsDialogAction;
import net.sourceforge.ganttproject.document.Document;
import net.sourceforge.ganttproject.gui.ProjectUIFacade;
import net.sourceforge.ganttproject.gui.UIFacade;
import net.sourceforge.ganttproject.gui.projectopen.ErrorHandlingKt;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * @author dbarashev@bardsoftware.com
 */
public class DesktopIntegration {
  private static final AtomicBoolean ourOpenFileRequested = new AtomicBoolean(false);

  /**
   * @return true if the operating system asked us to open a file, e.g. because the user launched GanttProject
   * by double-clicking a project file on macOS. In this case the file does not come as a command-line argument.
   */
  public static boolean isOpenFileRequested() {
    return ourOpenFileRequested.get();
  }

  public static boolean isMacOs() {
    return System.getProperty("os.name").toLowerCase().startsWith("mac os x");
  }

  static void setup(final GanttProject app) {
    final IGanttProject project = app.getProject();
    final UIFacade uiFacade = app.getUIFacade();
    final ProjectUIFacade projectUiFacade = app.getProjectUIFacade();

    try {
      DesktopAdapter.install(new GanttProjectApi() {
        @Override
        public void showAboutDialog() {
          AboutKt.showAboutDialog();
        }

        @Override
        public void showPreferencesDialog() {
          new SettingsDialogAction(project, uiFacade).actionPerformed(null);
        }

        @Override
        public void maybeQuit(QuitResponse quitResponse) {
          app.quitApplication(true).await((Function1<Boolean, Unit>) result -> {
            if (result) {
              quitResponse.performQuit();
          } else {
              quitResponse.cancelQuit();
            }
            return Unit.INSTANCE;
          });
        }

        @Override
        public void openFile(final File file) {
          // On macOS, the "open document" event which comes when the user double-clicks a project file may be delivered
          // as soon as this handler is installed, that is, before the main window is shown and the views are created.
          // We defer opening until the window is open, the same way as we do for files passed as command-line arguments.
          ourOpenFileRequested.set(true);
          uiFacade.onWindowOpened(() -> doOpenFile(file));
        }

        private void doOpenFile(final File file) {
          var barrier = projectUiFacade.ensureProjectSaved(project);
          barrier.await(result -> {
            if (result) {
              Document myDocument = project.getDocumentManager().getDocument(file.getAbsolutePath());
              try {
                var sm = projectUiFacade.openProject(myDocument, project, null);
                sm.getStateFailed().await(error -> {
                  ErrorHandlingKt.showProjectOpenErrorDialog(error, myDocument, uiFacade.getNotificationManager());
                  return Unit.INSTANCE;
                });
              } catch (Document.DocumentException | IOException ex) {
                uiFacade.showErrorDialog(ex);
              }
            }
            return Unit.INSTANCE;
          });
        }
      });
    } catch (UnsupportedOperationException e) {
      // Intentionally empty
    }
  }
}
