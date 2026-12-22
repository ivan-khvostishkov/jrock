import static org.assertj.core.api.Assertions.assertThat;

import javax.swing.JButton;
import javax.swing.JTextPane;

import org.assertj.swing.core.GenericTypeMatcher;
import org.assertj.swing.edt.GuiActionRunner;
import org.assertj.swing.edt.GuiQuery;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Autoscroll log (Configure, History): on Send the log's cursor goes to the end and
 * follows every line until the answer is in, ending on the last line; off, the log stays
 * where the operator is reading. Sent in demo mode, so nothing leaves the machine.
 */
class JRockAutoscrollTest extends JRockGuiFixture {

    private static final long REPLY_TIMEOUT_SECONDS = 30;

    @AfterEach
    void leaveDemoMode() throws Exception {
        field("demoMode").set(null, false);
    }

    @Test
    @DisplayName("on: a selection gives way, and the cursor ends on the log's last line")
    void followsTheRequestToItsAnswer() throws Exception {
        int[] after = sendWithTheStartSelected(true, "What is due?");
        assertThat(after[0]).describedAs("no selection left").isEqualTo(after[1]);
        assertThat(after[1]).describedAs("the cursor at the end").isEqualTo(after[2]);
    }

    @Test
    @DisplayName("off: the selection being read is still there after the answer")
    void keepsTheReadersPlace() throws Exception {
        int[] after = sendWithTheStartSelected(false, "And when?");
        assertThat(after[0]).isEqualTo(0);
        assertThat(after[1]).isEqualTo(5);
    }

    /** Selects the log's first five characters, sends, and returns selection and length. */
    private int[] sendWithTheStartSelected(boolean autoscroll, String request) throws Exception {
        awaitReadyCount(1);
        field("apiKey").set(null, null);
        field("ENDPOINT").set(null, "http://127.0.0.1:9/v1/chat/completions");
        field("demoMode").set(null, true);
        field("autoscrollLog").set(null, autoscroll);

        final JTextPane pane = (JTextPane) logPane().target();
        GuiActionRunner.execute(new GuiQuery<Void>() {
            @Override protected Void executeInEDT() {
                pane.select(0, 5);
                return null;
            }
        });
        enterText(promptArea(), request);
        final JButton send = window.button(new GenericTypeMatcher<JButton>(JButton.class) {
            @Override protected boolean isMatching(JButton button) {
                return button.getText() != null && button.getText().startsWith("Send");
            }
        }).target();
        press(send);
        awaitLogLine("--- stats ---", REPLY_TIMEOUT_SECONDS);
        // Until Stop... is Send again: the request is over then.
        for (int i = 0; i < 100; i++) {
            String label = GuiActionRunner.execute(new GuiQuery<String>() {
                @Override protected String executeInEDT() { return send.getText(); }
            });
            if (label.startsWith("Send")) break;
            Thread.sleep(100);
        }
        Thread.sleep(300);
        return GuiActionRunner.execute(new GuiQuery<int[]>() {
            @Override protected int[] executeInEDT() {
                return new int[] { pane.getSelectionStart(), pane.getSelectionEnd(),
                                   pane.getDocument().getLength() };
            }
        });
    }
}
