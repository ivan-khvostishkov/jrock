import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Rectangle;

import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A dialog is fitted to the part of its window that is on the screen: a JRock window
 * hanging off the bottom of the screen used to take Configure's OK and Cancel with it.
 */
class JRockDialogFitTest {

    @Test
    @DisplayName("over a window that hangs off the screen, the dialog stays on the screen")
    void staysOnTheScreen() throws Exception {
        JFrame[] frame = new JFrame[1];
        JDialog[] dialog = new JDialog[1];
        Rectangle[] screen = new Rectangle[1];
        SwingUtilities.invokeAndWait(() -> {
            frame[0] = new JFrame("parent");
            frame[0].setVisible(true);
            screen[0] = JRock.usableScreen(frame[0]);
            // Its top third on the screen, the rest below the bottom edge.
            frame[0].setBounds(screen[0].x + 100, screen[0].y + screen[0].height - 300, 700, 900);
            dialog[0] = new JDialog(frame[0], "tall");
            dialog[0].setBounds(screen[0].x + 110, screen[0].y + screen[0].height - 290, 600, 800);
            dialog[0].setVisible(true);
        });
        try {
            Rectangle[] at = new Rectangle[1];
            SwingUtilities.invokeAndWait(() -> {
                JRock.fitInsideParent(dialog[0]);
                at[0] = dialog[0].getBounds();
            });
            assertThat(screen[0].contains(at[0]))
                    .describedAs("dialog " + at[0] + " inside the screen " + screen[0]).isTrue();
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                dialog[0].dispose();
                frame[0].dispose();
            });
        }
    }
}
