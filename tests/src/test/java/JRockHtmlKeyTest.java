import static org.assertj.core.api.Assertions.assertThat;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;

import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.KeyStroke;

import org.assertj.swing.edt.GuiActionRunner;
import org.assertj.swing.edt.GuiQuery;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Ctrl+Shift+H exports the selection as HTML, beside Ctrl+Shift+D's DOCX. */
class JRockHtmlKeyTest extends JRockGuiFixture {

    @Test
    @DisplayName("Ctrl+Shift+H is the HTML export, and no text box takes it first")
    void bindsTheHtmlExport() throws Exception {
        awaitReadyCount(1);
        final JFrame frame = (JFrame) window.target();
        final KeyStroke key = KeyStroke.getKeyStroke(KeyEvent.VK_H,
                InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK);
        Object[] bound = GuiActionRunner.execute(new GuiQuery<Object[]>() {
            @Override protected Object[] executeInEDT() {
                Object name = frame.getRootPane()
                        .getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(key);
                return new Object[] { name, frame.getRootPane().getActionMap().get(name),
                        ((JComponent) promptArea().target()).getInputMap().get(key),
                        ((JComponent) logPane().target()).getInputMap().get(key) };
            }
        });
        assertThat(bound[0]).isEqualTo("jrock-export-html");
        assertThat(bound[1]).isNotNull();
        assertThat(bound[2]).describedAs("the prompt's own binding").isNull();
        assertThat(bound[3]).describedAs("the log's own binding").isNull();
    }
}
