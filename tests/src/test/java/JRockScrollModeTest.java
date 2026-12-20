import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Point;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.swing.JTextPane;
import javax.swing.JViewport;

import org.assertj.swing.core.MouseButton;
import org.assertj.swing.edt.GuiActionRunner;
import org.assertj.swing.edt.GuiQuery;
import org.assertj.swing.edt.GuiTask;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Scroll mode: in the log (and the prompt), a drag moves the text instead of selecting
 * it, with no caret - and the setting is kept in the folder's config.
 *
 * @see JRockGuiFixture for how the application is started and stopped
 */
class JRockScrollModeTest extends JRockGuiFixture {

    @Test
    @DisplayName("in scroll mode a drag scrolls the log and selects nothing; off, it selects")
    void dragScrollsInScrollMode() throws Exception {
        awaitReadyCount(1);
        StringBuilder text = new StringBuilder();
        for (int i = 1; i <= 400; i++) text.append("line ").append(i).append('\n');
        Path file = workingDirectory().resolve("__JRock").resolve("jrock-log.txt");
        Files.write(file, text.toString().getBytes(StandardCharsets.UTF_8));
        restartTheApplication();
        awaitReadyCount(1);

        final JTextPane pane = (JTextPane) logPane().target();
        field("logScrollMode").set(null, true);
        int before = viewY(pane);
        Point from = centreOnScreen(pane);
        drag(from, new Point(from.x, from.y + 150));
        int after = viewY(pane);
        assertThat(before - after).describedAs("the view moved down the text by the drag")
                .isBetween(100, 200);
        assertThat(selected(pane)).describedAs("nothing selected in scroll mode").isNull();

        field("logScrollMode").set(null, false);
        Point again = centreOnScreen(pane);
        drag(again, new Point(again.x, again.y - 60));
        assertThat(selected(pane)).describedAs("a drag selects with scroll mode off").isNotNull();

        // Kept in the folder's settings.
        field("logScrollMode").set(null, true);
        Method save = JRock.class.getDeclaredMethod("saveConfigQuietly");
        save.setAccessible(true);
        GuiActionRunner.execute(new GuiTask() {
            @Override protected void executeInEDT() throws Exception { save.invoke(null); }
        });
        String config = new String(Files.readAllBytes(workingDirectory().resolve("__JRock")
                .resolve("jrock-config.txt")), StandardCharsets.UTF_8);
        assertThat(config).contains("log-scroll$\ntrue").contains("prompt-scroll$");
    }

    private void drag(Point from, Point to) {
        robot.moveMouse(from);
        robot.pressMouse(MouseButton.LEFT_BUTTON);
        for (int step = 1; step <= 10; step++) {
            robot.moveMouse(new Point(from.x + (to.x - from.x) * step / 10,
                    from.y + (to.y - from.y) * step / 10));
        }
        robot.releaseMouse(MouseButton.LEFT_BUTTON);
        robot.waitForIdle();
    }

    private static int viewY(JTextPane pane) {
        return GuiActionRunner.execute(new GuiQuery<Integer>() {
            @Override protected Integer executeInEDT() {
                return ((JViewport) pane.getParent()).getViewPosition().y;
            }
        });
    }

    private static Point centreOnScreen(JTextPane pane) {
        return GuiActionRunner.execute(new GuiQuery<Point>() {
            @Override protected Point executeInEDT() {
                JViewport view = (JViewport) pane.getParent();
                Point at = view.getLocationOnScreen();
                return new Point(at.x + view.getWidth() / 2, at.y + view.getHeight() / 3);
            }
        });
    }

    private static String selected(JTextPane pane) {
        return GuiActionRunner.execute(new GuiQuery<String>() {
            @Override protected String executeInEDT() { return pane.getSelectedText(); }
        });
    }
}
