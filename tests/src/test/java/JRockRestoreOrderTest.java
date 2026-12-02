import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JTextPane;
import javax.swing.SwingUtilities;

import org.assertj.swing.edt.GuiActionRunner;
import org.assertj.swing.edt.GuiQuery;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A long log is put back last chunk first, each chunk in above the one before - so this
 * checks the two things that could go wrong with that: the lines come out in the order
 * the file has them, and the pane ends where a transcript is read from, at the bottom.
 *
 * @see JRockGuiFixture for how the application is started and stopped
 */
class JRockRestoreOrderTest extends JRockGuiFixture {

    private static final int LINES = 2000;

    @Test
    @DisplayName("a long log restored last-first reads in file order and ends at the bottom")
    void restoresInOrderAndEndsAtTheBottom() throws Exception {
        awaitReadyCount(1);

        StringBuilder log = new StringBuilder();
        for (int i = 1; i <= LINES; i++) log.append(String.format("line %05d%n", i).trim()).append('\n');
        Path file = workingDirectory().resolve("__JRock").resolve("jrock-log.txt");
        Files.write(file, log.toString().getBytes(StandardCharsets.UTF_8));

        restartTheApplication();
        // While it is being put back: whatever is on screen is the end of the log, and
        // the view sits at the bottom of what is there - never at the top of it.
        java.util.List<int[]> samples = new java.util.ArrayList<>();
        java.util.List<Boolean> endShown = new java.util.ArrayList<>();
        long until = System.currentTimeMillis() + 30_000;
        while (readyCount() < 1 && System.currentTimeMillis() < until) {
            final JTextPane during = (JTextPane) logPane().target();
            Object[] sample = GuiActionRunner.execute(new GuiQuery<Object[]>() {
                @Override protected Object[] executeInEDT() {
                    JScrollPane scroll = (JScrollPane)
                            SwingUtilities.getAncestorOfClass(JScrollPane.class, during);
                    JScrollBar v = scroll.getVerticalScrollBar();
                    return new Object[] { new int[] { v.getValue() + v.getVisibleAmount(),
                            v.getMaximum() }, during.getText() };
                }
            });
            String shown = (String) sample[1];
            if (shown.contains("line ") && !shown.contains("Ready.")) {
                samples.add((int[]) sample[0]);
                endShown.add(shown.contains(String.format("line %05d", LINES)));
            }
        }
        awaitReadyCount(1);
        assertThat(endShown).describedAs("the last line, on screen from the first chunk on")
                .doesNotContain(false);
        for (int[] sample : samples) {
            assertThat(sample[1] - sample[0]).describedAs("the view's distance from the bottom "
                    + "while restoring").isLessThanOrEqualTo(20);
        }

        String text = logPane().text();
        int previous = -1;
        for (int i = 1; i <= LINES; i++) {
            int at = text.indexOf(String.format("line %05d", i));
            assertThat(at).describedAs("line " + i + " after line " + (i - 1)).isGreaterThan(previous);
            previous = at;
        }

        final JTextPane pane = (JTextPane) logPane().target();
        robot.waitForIdle();
        int[] bar = GuiActionRunner.execute(new GuiQuery<int[]>() {
            @Override protected int[] executeInEDT() {
                JScrollPane scroll = (JScrollPane)
                        SwingUtilities.getAncestorOfClass(JScrollPane.class, pane);
                JScrollBar v = scroll.getVerticalScrollBar();
                return new int[] { v.getValue() + v.getVisibleAmount(), v.getMaximum() };
            }
        });
        // Within a line: the caret's own empty last line is the one thing below the text.
        assertThat(bar[1] - bar[0]).describedAs("the view's distance from the end of the log")
                .isLessThanOrEqualTo(20);
    }
}
