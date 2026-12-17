import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.swing.timing.Pause.pause;
import static org.assertj.swing.timing.Timeout.timeout;

import java.awt.event.KeyEvent;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.TimeUnit;

import javax.swing.JTextPane;

import org.assertj.swing.edt.GuiActionRunner;
import org.assertj.swing.edt.GuiQuery;
import org.assertj.swing.timing.Condition;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Ctrl+Shift+A: the previous MESSAGE selected whole - a message being either side, the
 * operator's request or the assistant's answer - and nothing of the transcript around it.
 * At the end of a log that ends in an answer, that answer.
 * <p>
 * The step before an export - ask for a letter to be drafted, select the answer, press
 * Ctrl+Shift+D - and the one step of that which used to need the mouse. A draft is longer
 * than the window, so by hand it is click at the top, scroll, shift-click at the bottom,
 * with the teal "[OPERATOR'S ASSISTANT]" line one row above the first word and the next
 * gray line one row below the last: a selection that is nearly right most times it is
 * made, and a heading nobody wrote in the document that comes out of it.
 * <p>
 * So what is asserted here is what the key takes: the body of the LAST assistant message,
 * byte for byte, with no header, no gray line and nothing of the question that prompted it.
 *
 * @see JRockGuiFixture for how the application is started and stopped
 */
class JRockSelectAnswerTest extends JRockGuiFixture {

    /** Long enough for a line queued with invokeLater to be rendered. */
    private static final long LINE_TIMEOUT_SECONDS = 10;

    /** The key's action is queued the same way, so the selection arrives the same way. */
    private static final long SELECTION_TIMEOUT_SECONDS = 10;

    /** An earlier answer, to prove the LAST one is the one taken. */
    private static final String EARLIER = "Theodor-Heuss-Ring 12 is the address on the lease.";

    /**
     * The answer under test, with what a draft really arrives with: a heading, blank
     * lines, a list and a sign-off. The blank lines matter - they are what a selection
     * dragged by hand is most likely to stop one short of.
     */
    private static final String DRAFT = "# Heating in flat 3\n"
            + "\n"
            + "Dear Mrs Baumgartner,\n"
            + "\n"
            + "the heating in flat 3 has been off since Monday. I am asking for:\n"
            + "\n"
            + "- an engineer this week,\n"
            + "- the radiators bled on the second floor.\n"
            + "\n"
            + "Yours sincerely";

    @Test
    @DisplayName("Ctrl+Shift+A selects the last answer whole, without its header or the lines around it")
    void selectsTheLastAnswerWhole() throws Exception {
        awaitReadyCount(1);

        // A conversation with two answers in it, a question between them, and a gray
        // line underneath - which is the shape of every log this key is pressed in.
        answer(EARLIER);
        awaitLogLine(EARLIER, LINE_TIMEOUT_SECONDS);
        ask("draft a letter about the heating");
        answer(DRAFT);
        awaitLogLine("Yours sincerely", LINE_TIMEOUT_SECONDS);
        gray("a line JRock wrote after the answer");
        awaitLogLine("a line JRock wrote after the answer", LINE_TIMEOUT_SECONDS);

        pressCtrlShift(KeyEvent.VK_A);
        awaitSelection();

        assertThat(selected()).describedAs("what Ctrl+Shift+A selected").isEqualTo(DRAFT);
    }

    @Test
    @DisplayName("pressed again, Ctrl+Shift+A goes up a message at a time - requests and answers - and stays on the first")
    void rollsUpToTheFirstMessageAndStaysThere() throws Exception {
        awaitReadyCount(1);

        // Three answers, two of them the same words, so each has to be told apart by
        // where it is rather than by what it says.
        final String same = "Yes.";
        answer(EARLIER);
        ask("is it on the lease?");
        answer(same);
        ask("and the deposit?");
        answer(same);
        awaitLogLine("and the deposit?", LINE_TIMEOUT_SECONDS);
        pause(new Condition("the third answer to be in the log") {
            @Override public boolean test() {
                return countOccurrences(logPane().text(), same) == 2;
            }
        }, timeout(LINE_TIMEOUT_SECONDS, TimeUnit.SECONDS));

        pressCtrlShift(KeyEvent.VK_A);
        awaitSelection();
        int last = selectionStart();
        assertThat(selected()).describedAs("the first press: the last answer").isEqualTo(same);

        // Up through the requests as well as the answers: each press is the message
        // above, whichever side it is.
        String[] above = { "and the deposit?", same, "is it on the lease?", EARLIER };
        int at = last;
        for (String expected : above) {
            pressCtrlShift(KeyEvent.VK_A);
            awaitSelectionStartBelow(at);
            at = selectionStart();
            assertThat(selected()).describedAs("the message above").isEqualTo(expected);
        }
        int first = at;

        pressCtrlShift(KeyEvent.VK_A);
        robot.waitForIdle();
        assertThat(selected()).describedAs("pressed on the first: it stays").isEqualTo(EARLIER);
        assertThat(selectionStart()).isEqualTo(first);
    }

    @Test
    @DisplayName("the log menu's Select previous message walks up the messages as the key does")
    void theMenuItemGoesUpAMessageEachTime() throws Exception {
        awaitReadyCount(1);

        answer(EARLIER);
        ask("draft a letter about the heating");
        answer(DRAFT);
        awaitLogLine("Yours sincerely", LINE_TIMEOUT_SECONDS);

        chooseInTheLogMenu("Select previous message");
        awaitSelection();
        int last = selectionStart();
        assertThat(selected()).describedAs("chosen once: the last answer").isEqualTo(DRAFT);

        chooseInTheLogMenu("Select previous message");
        awaitSelectionStartBelow(last);
        int request = selectionStart();
        assertThat(selected()).describedAs("chosen again: the request it answered")
                .isEqualTo("draft a letter about the heating");

        chooseInTheLogMenu("Select previous message");
        awaitSelectionStartBelow(request);
        assertThat(selected()).describedAs("and again: the answer before that")
                .isEqualTo(EARLIER);
    }

    @Test
    @DisplayName("Select previous file / URL walks up the names the log wrote, each in its quotes, underlined")
    void selectsTheFilesAndAddressesTheLogNames() throws Exception {
        awaitReadyCount(1);

        gray("Saved to " + shown(java.nio.file.Paths.get("/work/first file.txt")));
        gray("Fetching URL: " + shownUrl("https://example.org/page"));
        gray("Copied for the include: " + shown(java.nio.file.Paths.get("/work/it's.png")) + " -> x");
        awaitLogLine("Copied for the include: ", LINE_TIMEOUT_SECONDS);

        chooseInTheLogMenu("Select previous file / URL");
        awaitSelection();
        int last = selectionStart();
        assertThat(selected()).describedAs("the last name, in its quotes")
                .isEqualTo("'/work/it'\\''s.png'");
        // Underlined in the pane, the quotes not.
        assertThat(underlined(last + 1)).describedAs("the name between the quotes").isTrue();
        assertThat(underlined(last)).describedAs("the opening quote").isFalse();

        chooseInTheLogMenu("Select previous file / URL");
        awaitSelectionStartBelow(last);
        int middle = selectionStart();
        assertThat(selected()).describedAs("the one before it").isEqualTo("'https://example.org/page'");

        chooseInTheLogMenu("Select previous file / URL");
        awaitSelectionStartBelow(middle);
        assertThat(selected()).describedAs("the first").isEqualTo("'/work/first file.txt'");
    }

    @Test
    @DisplayName("from the cursor: Ctrl+Shift+K and Ctrl+Shift+A take the nearest one above it")
    void startsAboveTheCursor() throws Exception {
        awaitReadyCount(1);

        gray("Saved to " + shown(java.nio.file.Paths.get("/work/above.txt")));
        answer(EARLIER);
        gray("Saved to " + shown(java.nio.file.Paths.get("/work/below.txt")));
        answer(DRAFT);
        pause(new Condition("both answers in the log") {
            @Override public boolean test() { return logPane().text().contains(DRAFT); }
        }, timeout(LINE_TIMEOUT_SECONDS, TimeUnit.SECONDS));

        // The cursor just before "/work/below.txt", nothing selected: what is above it is
        // the first file and the first answer, not the last of either.
        final int at = logPane().text().indexOf("/work/below.txt") - 2;
        org.assertj.swing.edt.GuiActionRunner.execute(new org.assertj.swing.edt.GuiQuery<Void>() {
            @Override protected Void executeInEDT() {
                pane().setCaretPosition(at);
                return null;
            }
        });
        pressCtrlShift(KeyEvent.VK_K);
        awaitSelection();
        assertThat(selected()).describedAs("the file above the cursor").isEqualTo("'/work/above.txt'");

        org.assertj.swing.edt.GuiActionRunner.execute(new org.assertj.swing.edt.GuiQuery<Void>() {
            @Override protected Void executeInEDT() {
                pane().setCaretPosition(at);
                return null;
            }
        });
        pressCtrlShift(KeyEvent.VK_A);
        pause(new Condition("an answer selected") {
            @Override public boolean test() { return EARLIER.equals(selected()); }
        }, timeout(LINE_TIMEOUT_SECONDS, TimeUnit.SECONDS));
    }

    private boolean underlined(final int offset) {
        return GuiActionRunner.execute(new GuiQuery<Boolean>() {
            @Override protected Boolean executeInEDT() {
                return javax.swing.text.StyleConstants.isUnderline(
                        pane().getStyledDocument().getCharacterElement(offset).getAttributes());
            }
        });
    }

    private static String shown(java.nio.file.Path file) throws Exception {
        Method m = JRock.class.getDeclaredMethod("shown", java.nio.file.Path.class);
        m.setAccessible(true);
        return (String) m.invoke(null, file);
    }

    private static String shownUrl(String address) throws Exception {
        Method m = JRock.class.getDeclaredMethod("shownUrl", String.class);
        m.setAccessible(true);
        return (String) m.invoke(null, address);
    }

    @Test
    @DisplayName("with no answer in the log, it says so instead of doing nothing")
    void saysSoWhenNothingHasBeenAnswered() throws Exception {
        awaitReadyCount(1);

        // A key cannot be greyed out the way the menu item is, so it reports instead:
        // a key that does nothing at all is one somebody presses twice and stops trusting.
        pressCtrlShift(KeyEvent.VK_A);
        awaitLogLine("Nothing to select", LINE_TIMEOUT_SECONDS);

        assertThat(selected()).describedAs("the selection in a log with no answer in it")
                .isNull();
    }

    // ---- the log pane, read on the EDT ----------------------------------------
    private JTextPane pane() {
        return (JTextPane) logPane().target();
    }

    /** The selection as the document holds it, with the line endings the document uses. */
    private String selected() {
        String text = GuiActionRunner.execute(new GuiQuery<String>() {
            @Override protected String executeInEDT() {
                return pane().getSelectedText();
            }
        });
        return text == null ? null : text.replace("\r\n", "\n");
    }

    private int selectionStart() {
        return GuiActionRunner.execute(new GuiQuery<Integer>() {
            @Override protected Integer executeInEDT() {
                return pane().getSelectionStart();
            }
        });
    }

    private void awaitSelectionStartBelow(final int start) {
        pause(new Condition("the selection to move up from " + start) {
            @Override public boolean test() {
                return selected() != null && selectionStart() < start;
            }
        }, timeout(SELECTION_TIMEOUT_SECONDS, TimeUnit.SECONDS));
    }

        private void awaitSelection() {
        pause(new Condition("the log to have a selection") {
            @Override public boolean test() {
                return selected() != null;
            }
        }, timeout(SELECTION_TIMEOUT_SECONDS, TimeUnit.SECONDS));
    }

    // ---- JRock's own log, as the application writes to it ---------------------
    private void answer(String text) throws Exception {
        message("assistant", text);
    }

    private void ask(String text) throws Exception {
        message("human", text);
    }

    private void gray(String line) throws Exception {
        Method m = logView().getClass().getDeclaredMethod("gray", String.class);
        m.setAccessible(true);
        m.invoke(logView(), line);
    }

    /** Logs a dialog message the way a send does, without a send. */
    private void message(String role, String text) throws Exception {
        Object log = logView();
        Method m = log.getClass().getDeclaredMethod(role, String.class, boolean.class);
        m.setAccessible(true);
        m.invoke(log, text, false);
    }

    /** The LogView the live window is using. */
    private Object logView() throws Exception {
        Object ui = field("ui").get(null);
        assertThat(ui).describedAs("JRock's live window").isNotNull();
        Field logField = ui.getClass().getDeclaredField("log");
        logField.setAccessible(true);
        return logField.get(ui);
    }
}
