import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Rectangle;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * An agent's window comes back where it was left: JRock.automationRememberWindow reads
 * the "window=" line of the agent's settings file, and writes it again whenever the
 * window has been moved or resized - leaving the agent's own lines as they were.
 */
class JRockAgentWindowTest {

    @TempDir Path dir;

    @Test
    @DisplayName("restored from the settings file, and remembered there after a move, other lines kept")
    void restoresAndRemembers() throws Exception {
        Path settings = dir.resolve("jrock-agent.txt");
        Files.write(settings, "' an agent\nspeaker=Headset\nwindow=40,50,300,200\n"
                .getBytes(StandardCharsets.UTF_8));

        JFrame[] frame = new JFrame[1];
        boolean[] restored = new boolean[1];
        SwingUtilities.invokeAndWait(() -> {
            frame[0] = new JFrame("agent");
            frame[0].setSize(120, 90);
            restored[0] = JRock.automationRememberWindow(frame[0], settings);
            frame[0].setVisible(true);
        });
        try {
            assertThat(restored[0]).isTrue();
            Rectangle at = onEdt(() -> frame[0].getBounds());
            assertThat(at.getSize()).isEqualTo(new java.awt.Dimension(300, 200));

            SwingUtilities.invokeAndWait(() -> frame[0].setBounds(70, 80, 320, 240));
            long until = System.currentTimeMillis() + 10_000;
            String line = "";
            while (System.currentTimeMillis() < until) {
                line = JRock.automationWindowLine(settings).trim();
                if (line.startsWith("window=") && line.endsWith(",320,240")) break;
                Thread.sleep(100);
            }
            assertThat(line).describedAs("the remembered place").endsWith(",320,240");
            String all = new String(Files.readAllBytes(settings), StandardCharsets.UTF_8);
            assertThat(all).describedAs("the agent's own settings, kept")
                    .contains("' an agent\n").contains("speaker=Headset\n");
            assertThat(all.split("window=", -1)).describedAs("one window line").hasSize(2);
        } finally {
            SwingUtilities.invokeAndWait(() -> frame[0].dispose());
        }
    }

    @Test
    @DisplayName("nothing remembered, or a place off every screen: not restored")
    void notRestored() throws Exception {
        Path none = dir.resolve("none.txt");
        Path off = dir.resolve("off.txt");
        Files.write(off, "window=-90000,-90000,300,200\n".getBytes(StandardCharsets.UTF_8));
        boolean[] r = new boolean[2];
        SwingUtilities.invokeAndWait(() -> {
            JFrame f = new JFrame();
            r[0] = JRock.automationRememberWindow(f, none);
            r[1] = JRock.automationRememberWindow(f, off);
            f.dispose();
        });
        assertThat(r[0]).isFalse();
        assertThat(r[1]).isFalse();
    }

    private static <T> T onEdt(java.util.concurrent.Callable<T> what) throws Exception {
        Object[] out = new Object[1];
        Exception[] failed = new Exception[1];
        SwingUtilities.invokeAndWait(() -> {
            try { out[0] = what.call(); } catch (Exception ex) { failed[0] = ex; }
        });
        if (failed[0] != null) throw failed[0];
        @SuppressWarnings("unchecked") T t = (T) out[0];
        return t;
    }
}
