import static org.assertj.core.api.Assertions.assertThat;

import java.awt.event.KeyEvent;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The Log display limit in Configure: the window keeps the last N entries of the log on
 * screen, a whole message counting as one, and nothing else changes - the log file keeps
 * every line.
 */
class JRockDisplayLimitTest extends JRockGuiFixture {

    private static final long LINE_TIMEOUT_SECONDS = 10;

    @AfterEach
    void unlimited() throws Exception {
        field("displayLimit").set(null, 0);
    }

    @Test
    @DisplayName("the window shows the last N entries, a message whole, and the log file keeps them all")
    void showsTheLastEntriesOnly() throws Exception {
        awaitReadyCount(1);
        field("displayLimit").set(null, 3);

        for (int i = 1; i <= 5; i++) gray("gray line " + i);
        message("assistant", "First line of the answer.\nSecond line of the answer.");
        gray("the line after it");
        awaitLogLine("the line after it", LINE_TIMEOUT_SECONDS);

        assertShowsTheLastThree("as the lines arrive");

        // Everything is still in the log file: the limit is the window's only.
        Path logFile = workingDirectory().resolve("__JRock").resolve("jrock-log.txt");
        String saved = new String(Files.readAllBytes(logFile), StandardCharsets.UTF_8);
        assertThat(saved).contains("gray line 1").contains("gray line 4");

        // Read in again from disk - with room for the report a reload writes after it -
        // it draws only the last entries, and nothing from the top of the log.
        for (int i = 1; i <= 50; i++) gray("filler " + i);
        awaitLogLine("filler 50", LINE_TIMEOUT_SECONDS);
        // Saved as Configure saves it: Ctrl+R reads the settings again too.
        field("displayLimit").set(null, 40);
        Method save = JRock.class.getDeclaredMethod("saveConfigQuietly");
        save.setAccessible(true);
        save.invoke(null);
        pressCtrl(KeyEvent.VK_R);
        // Not two "Ready." lines: the first has gone from the top of the pane by now.
        org.assertj.swing.timing.Pause.pause(new org.assertj.swing.timing.Condition(
                "the reloaded log, ending in its report") {
            @Override public boolean test() {
                String t = logPane().text();
                return !t.contains("gray line 5\n") && t.trim().endsWith("Ready.");
            }
        }, org.assertj.swing.timing.Timeout.timeout(30_000));
        String text = logPane().text();
        assertThat(text).describedAs("the pane, reloaded")
                .doesNotContain("gray line 5\n")
                .doesNotContain("filler 1\n")
                .contains("filler 50\n");
        Method shown = logView().getClass().getDeclaredMethod("entriesOnScreen");
        shown.setAccessible(true);
        assertThat((Integer) org.assertj.swing.edt.GuiActionRunner.execute(
                new org.assertj.swing.edt.GuiQuery<Object>() {
                    @Override protected Object executeInEDT() throws Exception {
                        return shown.invoke(logView());
                    }
                })).describedAs("entries on screen").isEqualTo(40);
    }

    private void assertShowsTheLastThree(String when) throws Exception {
        String text = logPane().text();
        assertThat(text).describedAs("the pane, " + when)
                .doesNotContain("gray line 4")
                .startsWith("gray line 5\n")
                // The message is one entry, its header and both of its lines together.
                .contains("First line of the answer.\nSecond line of the answer.")
                .endsWith("the line after it\n");
    }

    private void gray(String line) throws Exception {
        Method m = logView().getClass().getDeclaredMethod("gray", String.class);
        m.setAccessible(true);
        m.invoke(logView(), line);
    }

    private void message(String role, String text) throws Exception {
        Object log = logView();
        Method m = log.getClass().getDeclaredMethod(role, String.class, boolean.class);
        m.setAccessible(true);
        m.invoke(log, text, false);
    }

    private Object logView() throws Exception {
        Object ui = field("ui").get(null);
        Field logField = ui.getClass().getDeclaredField("log");
        logField.setAccessible(true);
        return logField.get(ui);
    }
}
