import static org.assertj.core.api.Assertions.assertThat;

import javax.swing.JTextPane;

import org.assertj.swing.edt.GuiActionRunner;
import org.assertj.swing.edt.GuiQuery;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A message header never sits directly under a gray line: an empty line is drawn above
 * it when the log has none there - as the message arrives, and when the log is drawn
 * again from disk.
 */
class JRockHeaderGapTest extends JRockGuiFixture {

    @Test
    @DisplayName("a header under a gray line gets an empty line above it, now and after a restart")
    void separatesTheHeaderFromAGrayLine() throws Exception {
        awaitReadyCount(1);
        String gray = "Saved the prompt (10,742 bytes) somewhere";
        call("gray", gray);
        call("human", "A request right after it");
        awaitLogLine("A request right after it", 10);
        assertThat(paneText()).contains(gray + "\n\n[HUMAN OPERATOR]");

        restartTheApplication();
        awaitLogLine("A request right after it", 30);
        assertThat(paneText()).contains(gray + "\n\n[HUMAN OPERATOR]")
                .doesNotContain(gray + "\n\n\n[HUMAN OPERATOR]");
    }

    private static void call(String method, String text) throws Exception {
        Object ui = field("ui").get(null);
        java.lang.reflect.Field logField = ui.getClass().getDeclaredField("log");
        logField.setAccessible(true);
        Object log = logField.get(ui);
        if (method.equals("gray")) {
            java.lang.reflect.Method m = log.getClass().getDeclaredMethod("gray", String.class);
            m.setAccessible(true);
            m.invoke(log, text);
        } else {
            java.lang.reflect.Method m = log.getClass().getDeclaredMethod("human", String.class, boolean.class);
            m.setAccessible(true);
            m.invoke(log, text, false);
        }
    }

    private String paneText() {
        final JTextPane pane = (JTextPane) logPane().target();
        return GuiActionRunner.execute(new GuiQuery<String>() {
            @Override protected String executeInEDT() throws Exception {
                return pane.getDocument().getText(0, pane.getDocument().getLength());
            }
        });
    }
}
