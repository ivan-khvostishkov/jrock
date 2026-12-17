import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Dimension;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JScrollPane;
import javax.swing.JTextPane;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The log wraps a long address or path instead of growing a horizontal scroll bar, and
 * breaks it after a / or \ rather than anywhere.
 */
class JRockLogWrapTest {

    private static final String URL =
            "API endpoint: _'https://bedrock-mantle.us-east-1.api.aws/v1/chat/completions'_ (from x)";
    private static final String PATH =
            "Saved to C:\\Users\\operator\\Documents\\JRockAssistant\\Agents\\Browser\\jrock-browser-profile\\x.txt";

    // The characters each wrapped line of the first paragraph ends with.
    private static List<Character> lineEnds(String text, int width) throws Exception {
        List<Character> ends = new ArrayList<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                JTextPane pane = new JTextPane();
                pane.setEditorKit(new JRock.LogEditorKit());
                pane.setText(text);
                JScrollPane scroll = new JScrollPane(pane);
                scroll.setSize(new Dimension(width, 400));
                scroll.doLayout();
                scroll.getViewport().doLayout();
                pane.setSize(new Dimension(scroll.getViewport().getWidth(), 400));
                assertThat(pane.getScrollableTracksViewportWidth())
                        .describedAs("the pane keeps to the window's width").isTrue();
                assertThat(pane.getMinimumSize().width)
                        .describedAs("no word sets the pane's width").isLessThan(width);
                double y = -1;
                for (int i = 0; i < text.length(); i++) {
                    Rectangle2D r = pane.modelToView2D(i);
                    if (y >= 0 && r.getY() > y) ends.add(text.charAt(i - 1));
                    y = r.getY();
                }
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        });
        return ends;
    }

    @Test
    @DisplayName("an address too long for the line breaks after a /, and the pane does not scroll sideways")
    void breaksAnAddressAfterASlash() throws Exception {
        List<Character> ends = lineEnds(URL, 260);
        assertThat(ends).isNotEmpty();
        for (char c : ends) assertThat(c).describedAs("a line ends with").isIn(' ', '/', '-', '.', '_', '\'');
        assertThat(ends).contains('/');
    }

    @Test
    @DisplayName("a Windows path breaks after a backslash")
    void breaksAPathAfterABackslash() throws Exception {
        List<Character> ends = lineEnds(PATH, 260);
        assertThat(ends).contains('\\');
        for (char c : ends) assertThat(c).isIn(' ', '\\', '-', '.', '_');
    }

    @Test
    @DisplayName("where a word breaks: after the last / or \\ that fits, else punctuation, else anywhere")
    void picksTheBreak() {
        assertThat(JRock.wrapPoint("https://a.b/cc/dddd", 15)).isEqualTo(15);   // after "cc/"
        assertThat(JRock.wrapPoint("https://a.b/cc/dddd", 14)).isEqualTo(12);   // after "a.b/"
        assertThat(JRock.wrapPoint("aaaa_bbbbbbb", 8)).isEqualTo(5);             // after "_"
        assertThat(JRock.wrapPoint("abcdefgh", 5)).isEqualTo(5);                 // anywhere
    }
}
