import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Rectangle;

import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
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

    @Test
    @DisplayName("a dialog as big as its window keeps a margin, and a long message wraps")
    void marginAndWrappedMessage() throws Exception {
        JFrame[] frame = new JFrame[1];
        JDialog[] dialog = new JDialog[1];
        Rectangle[] screen = new Rectangle[1];
        StringBuilder words = new StringBuilder("Overwrite everything? The __JRock folder");
        while (new JLabel(words.toString()).getPreferredSize().width < 1600) {
            words.append(" there will be deleted and replaced by the backup's");
        }
        String warning = words.append(", gone for good.").toString();
        SwingUtilities.invokeAndWait(() -> {
            frame[0] = new JFrame("parent");
            frame[0].setVisible(true);
            screen[0] = JRock.usableScreen(frame[0]);
            // As on a phone: the window is the whole screen, and the message's one line
            // is wider than that.
            frame[0].setBounds(screen[0]);
            dialog[0] = new JOptionPane(warning, JOptionPane.WARNING_MESSAGE,
                    JOptionPane.OK_CANCEL_OPTION).createDialog(frame[0], "Overwrite everything?");
            dialog[0].setModal(false);
            dialog[0].setLocation(screen[0].x, screen[0].y + 100);
            dialog[0].setVisible(true);
        });
        try {
            Rectangle[] at = new Rectangle[1];
            String[] shown = new String[1];
            SwingUtilities.invokeAndWait(() -> {
                JRock.fitInsideParent(dialog[0]);
                at[0] = dialog[0].getBounds();
                shown[0] = findText(dialog[0], "Overwrite everything?");
            });
            Rectangle window = screen[0];
            assertThat(at[0].x).isGreaterThanOrEqualTo(window.x + JRock.DIALOG_MARGIN);
            assertThat(at[0].x + at[0].width)
                    .isLessThanOrEqualTo(window.x + window.width - JRock.DIALOG_MARGIN);
            assertThat(shown[0]).startsWith("<html>").contains("gone for good");
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                dialog[0].dispose();
                frame[0].dispose();
            });
        }
    }

    private static String findText(java.awt.Container c, String start) {
        for (java.awt.Component k : c.getComponents()) {
            if (k instanceof JLabel && ((JLabel) k).getText() != null
                    && ((JLabel) k).getText().contains(start)) return ((JLabel) k).getText();
            if (k instanceof java.awt.Container) {
                String t = findText((java.awt.Container) k, start);
                if (t != null) return t;
            }
        }
        return null;
    }
}
