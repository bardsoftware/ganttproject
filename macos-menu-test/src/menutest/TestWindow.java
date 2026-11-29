package menutest;

import java.awt.Desktop;
import java.awt.desktop.AboutHandler;
import java.awt.desktop.OpenFilesHandler;
import java.awt.desktop.QuitHandler;
import java.util.stream.Collectors;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Group;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextArea;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.stage.Stage;

/**
 * A window with a single menu which requests the macOS screen menu bar. It reports what happened in the window
 * and on stdout:
 * - whether JavaFX agreed to use the system menu bar (if it did not, the menu stays in the window);
 * - whether java.awt.Desktop handlers (About, Quit, Open Files) are delivered.
 */
public class TestWindow {
  private static TextArea log;

  /** Must be called on the JavaFX Application Thread. */
  public static void show(String title) {
    var textArea = new TextArea();
    textArea.setEditable(false);
    synchronized (pending) {
      textArea.appendText(pending.toString());
      pending.setLength(0);
      log = textArea;
    }

    var plainItem = new MenuItem("Plain item");
    plainItem.setOnAction(e -> log("Menu: plain item clicked"));
    var iconItem = new MenuItem("Item with icon", new ImageView(createIcon()));
    iconItem.setOnAction(e -> log("Menu: item with icon clicked"));
    var checkItem = new CheckMenuItem("Check item");
    checkItem.setOnAction(e -> log("Menu: check item is now " + checkItem.isSelected()));
    var menu = new Menu("Test Menu");
    menu.getItems().addAll(plainItem, iconItem, checkItem);

    var menuBar = new MenuBar(menu);
    menuBar.setUseSystemMenuBar(true);

    var root = new BorderPane();
    root.setTop(menuBar);
    root.setCenter(log);
    BorderPane.setMargin(log, new Insets(8));

    var stage = new Stage();
    stage.setTitle(title);
    stage.setScene(new Scene(root, 640, 400));
    stage.setOnShown(e -> Platform.runLater(() -> {
      log("os.name=" + System.getProperty("os.name") + ", java.version=" + System.getProperty("java.version")
          + ", javafx.version=" + System.getProperty("javafx.version"));
      // MenuBar.isUseSystemMenuBar() is reset to false when the skin rejects it; the in-window bar height
      // is 0 when the menu went to the screen menu bar.
      log("MenuBar.useSystemMenuBar=" + menuBar.isUseSystemMenuBar() + ", in-window menu bar height="
          + menuBar.getHeight());
      log(menuBar.getHeight() == 0
          ? "RESULT: the menu is in the macOS screen menu bar"
          : "RESULT: the menu is in the application window");
      log("Try: About and Quit in the application menu, Cmd+Q, Dock > Quit, dropping a file on the Dock icon");
    }));
    stage.setOnCloseRequest(e -> Platform.exit());
    stage.show();
  }

  /** Installs java.awt.Desktop handlers, the same ones GanttProject's DesktopAdapter uses. */
  public static void installDesktopHandlers() {
    if (!Desktop.isDesktopSupported()) {
      log("Desktop: not supported");
      return;
    }
    var desktop = Desktop.getDesktop();
    for (var action : new Desktop.Action[] {Desktop.Action.APP_ABOUT, Desktop.Action.APP_QUIT_HANDLER,
        Desktop.Action.APP_OPEN_FILE}) {
      log("Desktop: " + action + " supported=" + desktop.isSupported(action));
    }
    try {
      desktop.setAboutHandler((AboutHandler) e -> log("Desktop: About handler called"));
      desktop.setQuitHandler((QuitHandler) (e, response) -> {
        log("Desktop: Quit handler called, cancelling the quit (close the window to exit)");
        response.cancelQuit();
      });
      desktop.setOpenFileHandler((OpenFilesHandler) e -> log("Desktop: Open files handler called: "
          + e.getFiles().stream().map(Object::toString).collect(Collectors.joining(", "))));
      log("Desktop: handlers installed");
    } catch (Exception ex) {
      log("Desktop: failed to install handlers: " + ex);
    }
  }

  /**
   * Thread-safe: may be called from any thread, including before JavaFX is started. Messages logged before
   * the window is created are kept and shown when it appears.
   */
  public static void log(String message) {
    System.out.println("[" + Thread.currentThread().getName() + "] " + message);
    synchronized (pending) {
      if (log == null) {
        pending.append(message).append("\n");
        return;
      }
    }
    Platform.runLater(() -> log.appendText(message + "\n"));
  }

  private static final StringBuilder pending = new StringBuilder();

  private static javafx.scene.image.Image createIcon() {
    var circle = new Circle(7, Color.GRAY);
    new Scene(new Group(circle));
    var params = new SnapshotParameters();
    params.setFill(Color.TRANSPARENT);
    return circle.snapshot(params, null);
  }
}
