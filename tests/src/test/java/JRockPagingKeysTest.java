import static org.assertj.core.api.Assertions.assertThat;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;

import javax.swing.KeyStroke;
import javax.swing.text.JTextComponent;

import org.assertj.swing.edt.GuiActionRunner;
import org.assertj.swing.edt.GuiQuery;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Ctrl+Up and Ctrl+Down page the prompt as they page the log. */
class JRockPagingKeysTest extends JRockGuiFixture {

    @Test
    @DisplayName("Ctrl+Up and Ctrl+Down are page up and page down in the log and the prompt")
    void pageBothPanes() throws Exception {
        awaitReadyCount(1);
        for (final JTextComponent pane : new JTextComponent[] {
                (JTextComponent) logPane().target(), (JTextComponent) promptArea().target() }) {
            Object[] bound = GuiActionRunner.execute(new GuiQuery<Object[]>() {
                @Override protected Object[] executeInEDT() {
                    Object up = pane.getInputMap().get(
                            KeyStroke.getKeyStroke(KeyEvent.VK_UP, InputEvent.CTRL_DOWN_MASK));
                    Object down = pane.getInputMap().get(
                            KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, InputEvent.CTRL_DOWN_MASK));
                    return new Object[] { up, down,
                            pane.getActionMap().get(up), pane.getActionMap().get(down) };
                }
            });
            assertThat(bound[0]).describedAs(pane.getClass().getSimpleName() + " Ctrl+Up")
                    .isEqualTo("page-up");
            assertThat(bound[1]).describedAs(pane.getClass().getSimpleName() + " Ctrl+Down")
                    .isEqualTo("page-down");
            assertThat(bound[2]).isNotNull();
            assertThat(bound[3]).isNotNull();
        }
    }
}
