import static org.assertj.core.api.Assertions.assertThat;

import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GraphicsEnvironment;

import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A Configure tab that is too wide for the screen wraps only what runs past the right
 * edge. A short checkbox on a row of its own stays on one line, however long the row
 * that made the tab too wide - it wrapped halfway across a wide browser window before.
 */
class JRockFitTabsTest {

    @Test
    @DisplayName("only the row past the right edge wraps; a short checkbox stays on one line")
    void onlyTheOverlongRowWraps() throws Exception {
        int screen = GraphicsEnvironment.getLocalGraphicsEnvironment()
                .getMaximumWindowBounds().width;
        StringBuilder words = new StringBuilder("Set in __JRock/model-prices.txt -");
        while (new JLabel(words.toString()).getPreferredSize().width < screen + 200) {
            words.append(" lines that win over the list in the jar");
        }
        JCheckBox shortBox = new JCheckBox("Autobackup log to __JRock.bak/");
        JLabel longHint = new JLabel(words.toString());
        JPanel tab = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.anchor = GridBagConstraints.WEST;
        c.gridx = 0; c.gridy = 0;
        tab.add(new JLabel("Prices:"), c);
        c.gridx = 1;
        tab.add(longHint, c);
        c.gridy = 1;
        tab.add(shortBox, c);
        JTabbedPane tabs = new JTabbedPane();
        SwingUtilities.invokeAndWait(() -> {
            tabs.addTab("General", tab);
            JRock.fitTabsToScreen(tabs);
        });

        assertThat(longHint.getText()).startsWith("<html>");
        assertThat(shortBox.getText()).isEqualTo("Autobackup log to __JRock.bak/");
        assertThat(tab.getPreferredSize().width).isLessThanOrEqualTo(screen);
    }
}
