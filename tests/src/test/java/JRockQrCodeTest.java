import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Window;
import java.awt.event.KeyEvent;

import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JTextPane;

import org.assertj.swing.edt.GuiActionRunner;
import org.assertj.swing.edt.GuiQuery;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * <em>Show URL as QR code</em> (Ctrl+Shift+Q) and <em>Show selection as barcode</em>
 * (Ctrl+Shift+B): the encoders JRock carries itself, and the full screen window it draws
 * either code in.
 * <p>
 * The fixed matrix below was read back by zxing-cpp when it was taken, as were codes of
 * every mask from version 1 to 40; this keeps the encoder from drifting since. The
 * barcodes were read back by it too: document numbers, EAN/GTIN, ISBN with hyphens.
 */
class JRockQrCodeTest extends JRockGuiFixture {

    private static final String[] EXAMPLE = {
            "1111111010011011101111111",
            "1000001001110000101000001",
            "1011101001000010101011101",
            "1011101011101111101011101",
            "1011101010010011101011101",
            "1000001011000100001000001",
            "1111111010101010101111111",
            "0000000011001010000000000",
            "1000101111010011011111001",
            "1001010011010011010011010",
            "1001011011011111011101100",
            "1010010100110011010100110",
            "1110101010000110011101111",
            "1100000011101011100010010",
            "0000101101011111110111100",
            "0010100100110101000110110",
            "1111001011101101111111100",
            "0000000010000110100010000",
            "1111111010100000101010000",
            "1000001001001010100011110",
            "1011101011110110111111111",
            "1011101000101000011100111",
            "1011101001111111111001010",
            "1000001000010100001111110",
            "1111111011101101011000111",
    };

    @Test
    @DisplayName("an address is encoded as the same QR code it was when a reader checked it")
    void encodesTheCheckedCode() {
        boolean[][] code = JRock.qrCode("https://example.com/", -1);
        assertThat(code.length).isEqualTo(EXAMPLE.length);
        for (int y = 0; y < code.length; y++) {
            StringBuilder row = new StringBuilder();
            for (boolean dark : code[y]) row.append(dark ? '1' : '0');
            assertThat(row.toString()).describedAs("row " + y).isEqualTo(EXAMPLE[y]);
        }
    }

    @Test
    @DisplayName("the version grows with the address, and one too long for any gives no code")
    void sizesTheCode() {
        assertThat(JRock.qrCode("HELLO", -1).length).isEqualTo(21);               // version 1
        assertThat(JRock.qrCode(repeat('x', 2331), -1).length).isEqualTo(177);    // version 40
        assertThat(JRock.qrCode(repeat('x', 2332), -1)).isNull();
    }

    @Test
    @DisplayName("a run of digits goes in code set C, two to a symbol, with the checksum")
    void encodesDigitsCompactly() {
        // A 10-digit document number: Start C, five pairs, checksum 1115 mod 103.
        assertThat(JRock.code128Values("1234567890"))
                .containsExactly(105, 12, 34, 56, 78, 90, 85);
        // An EAN-13 / ISBN-13: six pairs in C, the odd last digit in B.
        assertThat(JRock.code128Values("5901234123457"))
                .containsExactly(105, 59, 1, 23, 41, 23, 45, 100, 23, 20);
        // Hyphens and all, in B - and nothing Code 128 cannot carry.
        assertThat(JRock.code128("978-0-306-40615-7")).isNotNull();
        assertThat(JRock.code128("caf\u00e9")).isNull();
        assertThat(JRock.code128("two\nlines")).isNull();
    }

    @Test
    @DisplayName("Ctrl+Shift+B shows the selection as a barcode, full screen, and Esc closes it")
    void showsAndClosesTheBarcode() throws Exception {
        showAndClose("Document 1234567890 is filed.", "1234567890", KeyEvent.VK_B, "barcode");
    }

    @Test
    @DisplayName("Ctrl+Shift+Q shows the selected address full screen, and Esc closes it")
    void showsAndClosesTheCode() throws Exception {
        showAndClose("Read it at https://example.com/qr on a phone.", "example", KeyEvent.VK_Q,
                "qrCode");
    }

    private void showAndClose(String line, final String select, int key, final String name)
            throws Exception {
        awaitReadyCount(1);
        Object ui = field("ui").get(null);
        java.lang.reflect.Field logField = ui.getClass().getDeclaredField("log");
        logField.setAccessible(true);
        Object log = logField.get(ui);
        java.lang.reflect.Method gray = log.getClass().getDeclaredMethod("gray", String.class);
        gray.setAccessible(true);
        gray.invoke(log, line);
        awaitLogLine(line, 10);

        final JTextPane pane = (JTextPane) logPane().target();
        GuiActionRunner.execute(new GuiQuery<Void>() {
            @Override
            protected Void executeInEDT() throws Exception {
                String text = pane.getDocument().getText(0, pane.getDocument().getLength());
                int at = text.indexOf(select);
                pane.select(at, at + select.length());
                return null;
            }
        });
        pressCtrlShift(key);

        JDialog shown = null;
        for (int i = 0; i < 100 && shown == null; i++) {
            shown = codeWindow(name);
            if (shown == null) Thread.sleep(100);
        }
        assertThat(shown).describedAs("the " + name + " window").isNotNull();
        final JDialog d = shown;
        boolean covers = GuiActionRunner.execute(new GuiQuery<Boolean>() {
            @Override
            protected Boolean executeInEDT() {
                return d.getBounds().equals(d.getGraphicsConfiguration().getBounds())
                        && d.isUndecorated();
            }
        });
        assertThat(covers).describedAs("an undecorated window the size of the screen").isTrue();

        GuiActionRunner.execute(new GuiQuery<Void>() {
            @Override
            protected Void executeInEDT() {
                JComponent canvas = (JComponent) d.getContentPane();
                // Not any key: a letter, or the Shift of a screenshot's Win+Shift+S,
                // leaves it showing...
                canvas.dispatchEvent(new KeyEvent(canvas, KeyEvent.KEY_PRESSED,
                        System.currentTimeMillis(), 0, KeyEvent.VK_A, 'a'));
                canvas.dispatchEvent(new KeyEvent(canvas, KeyEvent.KEY_PRESSED,
                        System.currentTimeMillis(), KeyEvent.SHIFT_DOWN_MASK,
                        KeyEvent.VK_SHIFT, KeyEvent.CHAR_UNDEFINED));
                return null;
            }
        });
        Thread.sleep(300);
        assertThat(codeWindow(name)).describedAs("still showing after A and Shift").isNotNull();
        GuiActionRunner.execute(new GuiQuery<Void>() {
            @Override
            protected Void executeInEDT() {
                // ...and Esc closes it.
                JComponent canvas = (JComponent) d.getContentPane();
                canvas.dispatchEvent(new KeyEvent(canvas, KeyEvent.KEY_PRESSED,
                        System.currentTimeMillis(), 0, KeyEvent.VK_ESCAPE,
                        KeyEvent.CHAR_UNDEFINED));
                return null;
            }
        });
        boolean gone = false;
        for (int i = 0; i < 50 && !gone; i++) {
            gone = codeWindow(name) == null;
            if (!gone) Thread.sleep(100);
        }
        assertThat(gone).describedAs("closed by Esc").isTrue();
    }

    private static JDialog codeWindow(final String name) {
        return GuiActionRunner.execute(new GuiQuery<JDialog>() {
            @Override
            protected JDialog executeInEDT() {
                for (Window w : Window.getWindows()) {
                    if (w instanceof JDialog && name.equals(w.getName()) && w.isShowing()) {
                        return (JDialog) w;
                    }
                }
                return null;
            }
        });
    }

    private static String repeat(char c, int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) b.append(c);
        return b.toString();
    }
}
