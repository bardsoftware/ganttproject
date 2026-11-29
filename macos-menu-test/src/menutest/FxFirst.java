package menutest;

import java.util.concurrent.CountDownLatch;
import javafx.application.Platform;
import javax.swing.SwingUtilities;

/**
 * Initializes JavaFX before anything touches AWT, then uses AWT the way GanttProject does
 * (Swing event thread and java.awt.Desktop handlers).
 *
 * Expected if the guess is right: the menu is in the macOS screen menu bar; Desktop handlers may not be delivered.
 */
public class FxFirst {
  public static void main(String[] args) throws Exception {
    var started = new CountDownLatch(1);
    Platform.startup(() -> {
      TestWindow.show("JavaFX first");
      started.countDown();
    });
    started.await();
    SwingUtilities.invokeAndWait(() -> TestWindow.log("AWT event thread is running"));
    TestWindow.installDesktopHandlers();
  }
}
