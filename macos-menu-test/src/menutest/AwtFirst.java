package menutest;

import javafx.application.Platform;
import javafx.embed.swing.JFXPanel;
import javax.swing.SwingUtilities;

/**
 * Mimics the current GanttProject startup: AWT is initialized first (AppBuilder.withLogging() calls
 * SwingUtilities.invokeLater), then JavaFX is started through JFXPanel (Splash.showAsync()).
 *
 * Expected if the guess is right: the menu stays in the window, Desktop handlers work.
 */
public class AwtFirst {
  public static void main(String[] args) throws Exception {
    SwingUtilities.invokeAndWait(() -> System.out.println("AWT event thread is running"));
    TestWindow.installDesktopHandlers();
    new JFXPanel();
    Platform.runLater(() -> TestWindow.show("AWT first"));
  }
}
