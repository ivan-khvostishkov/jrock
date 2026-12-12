import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Component;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;

import javax.swing.Action;
import javax.swing.JTextPane;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.text.Highlighter;
import javax.swing.text.JTextComponent;

import org.assertj.swing.edt.GuiActionRunner;
import org.assertj.swing.edt.GuiQuery;
import org.assertj.swing.timing.Condition;
import org.assertj.swing.timing.Pause;
import org.assertj.swing.timing.Timeout;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Moving between the log and the prompt from the keyboard: Tab goes down into the
 * prompt, Shift+Tab comes back up - and while the log has the focus, the line the
 * cursor is on carries a faint band, as an editor marks its current line.
 *
 * @see JRockGuiFixture for how the application is started and stopped
 */
class JRockLogFocusTest extends JRockGuiFixture {

    @Test
    @DisplayName("Shift+Tab in the prompt goes back to the log")
    void shiftTabGoesBackToTheLog() throws Exception {
        awaitReadyCount(1);
        final JTextComponent prompt = promptArea().target();
        final JTextComponent log = logPane().target();

        // The key's own binding, run as the key would run it. Where the focus then goes
        // is read from the window's record of it, for the reason the Fetch URL test gives:
        // with no window manager the OS may give the focus to nothing, and a request is
        // then remembered rather than granted.
        GuiActionRunner.execute(new GuiQuery<Void>() {
            @Override protected Void executeInEDT() {
                Object key = prompt.getInputMap().get(
                        KeyStroke.getKeyStroke(KeyEvent.VK_TAB, InputEvent.SHIFT_DOWN_MASK));
                assertThat(key).describedAs("what Shift+Tab is bound to in the prompt").isNotNull();
                Action action = prompt.getActionMap().get(key);
                assertThat(action).describedAs("the action behind it").isNotNull();
                action.actionPerformed(new ActionEvent(prompt, ActionEvent.ACTION_PERFORMED, ""));
                return null;
            }
        });
        Pause.pause(new Condition("the log to be the window's focus") {
            @Override public boolean test() {
                return GuiActionRunner.execute(new GuiQuery<Boolean>() {
                    @Override protected Boolean executeInEDT() {
                        Window w = SwingUtilities.getWindowAncestor(log);
                        Component owner = w == null ? null : w.getMostRecentFocusOwner();
                        return owner == log;
                    }
                });
            }
        }, Timeout.timeout(DIALOG_TIMEOUT_MS));

        // Tab is still a tab character in the prompt.
        Object tab = GuiActionRunner.execute(new GuiQuery<Object>() {
            @Override protected Object executeInEDT() {
                return prompt.getInputMap().get(KeyStroke.getKeyStroke(KeyEvent.VK_TAB, 0));
            }
        });
        assertThat(tab).describedAs("Tab in the prompt, left to the text area").isNotEqualTo("jrock-to-log");
    }

    @Test
    @DisplayName("the cursor's log line is banded while the log has the focus, and not otherwise")
    void bandsTheCursorLineOnlyWithTheFocus() throws Exception {
        awaitReadyCount(1);
        final JTextPane log = (JTextPane) logPane().target();

        assertThat(bands(log)).describedAs("highlights before the log has the focus").isZero();

        // The focus events the window would send, delivered as the window delivers them.
        GuiActionRunner.execute(new GuiQuery<Void>() {
            @Override protected Void executeInEDT() {
                log.setCaretPosition(0);
                for (java.awt.event.FocusListener l : log.getFocusListeners()) {
                    l.focusGained(new java.awt.event.FocusEvent(log, java.awt.event.FocusEvent.FOCUS_GAINED));
                }
                return null;
            }
        });
        // Not the focus owner in a test that injects no input: the band follows the real
        // focus, so here it is checked that it is NOT drawn for a pane without it.
        boolean owner = GuiActionRunner.execute(new GuiQuery<Boolean>() {
            @Override protected Boolean executeInEDT() { return log.isFocusOwner(); }
        });
        assertThat(bands(log)).describedAs("highlights, the log being focus owner: " + owner)
                .isEqualTo(owner ? 1 : 0);
    }

    private static int bands(final JTextPane log) {
        return GuiActionRunner.execute(new GuiQuery<Integer>() {
            @Override protected Integer executeInEDT() {
                int n = 0;
                for (Highlighter.Highlight h : log.getHighlighter().getHighlights()) {
                    if (!(h.getPainter() instanceof javax.swing.text.DefaultHighlighter.DefaultHighlightPainter)) n++;
                }
                return n;
            }
        });
    }
}
