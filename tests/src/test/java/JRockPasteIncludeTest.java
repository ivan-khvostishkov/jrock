import static org.assertj.core.api.Assertions.assertThat;

import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;

import javax.imageio.ImageIO;
import javax.swing.JTextArea;

import org.assertj.swing.edt.GuiActionRunner;
import org.assertj.swing.edt.GuiTask;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Ctrl+V in the prompt with a file or a picture on the clipboard rather than text: the
 * file is included as a drop includes it, and a picture alone - a screenshot - is saved
 * under __JRock/includes/ and included from there. Text is still pasted as text, even
 * when a picture of it comes along on the clipboard.
 *
 * @see JRockGuiFixture for how the application is started and stopped
 */
class JRockPasteIncludeTest extends JRockGuiFixture {

    private static final long INCLUDE_TIMEOUT_SECONDS = 30;

    @Test
    @DisplayName("a screenshot pasted into the prompt is saved under __JRock/includes/ and included")
    void pastesAScreenshotAsAnInclude() throws Exception {
        awaitReadyCount(1);
        field("includeMarkdownRefs").set(null, false);
        BufferedImage shot = new BufferedImage(90, 60, BufferedImage.TYPE_INT_RGB);
        paste(new Pictures(shot, null));
        awaitLogLine("Included @img ", INCLUDE_TIMEOUT_SECONDS);

        Path includes = workingDirectory().resolve("__JRock").resolve("includes");
        Path saved;
        try (java.util.stream.Stream<Path> in = Files.list(includes)) {
            saved = in.filter(p -> p.getFileName().toString().matches("pasted-\\d{8}-\\d{6}\\.png"))
                    .findFirst().orElse(null);
        }
        assertThat(saved).describedAs("pasted-<date>-<time>.png under __JRock/includes/").isNotNull();
        BufferedImage back = ImageIO.read(saved.toFile());
        assertThat(back.getWidth()).isEqualTo(90);
        assertThat(back.getHeight()).isEqualTo(60);
        assertThat(logPane().text()).describedAs("the log pane's text")
                .contains("Pasted picture saved: _'__JRock/includes/" + saved.getFileName() + "'_ (90 x 60)")
                .contains("from _'__JRock/includes/" + saved.getFileName() + "'_");
        assertThat(countOccurrences(promptArea().text(), "@img "))
                .describedAs("@img tokens in the prompt").isEqualTo(1);
    }

    @Test
    @DisplayName("a file copied in a file manager and pasted into the prompt is included")
    void pastesACopiedFileAsAnInclude() throws Exception {
        awaitReadyCount(1);
        field("includeMarkdownRefs").set(null, false);
        Path note = workingDirectory().resolve("copied note.txt");
        Files.write(note, "A copied note.".getBytes(StandardCharsets.UTF_8));
        paste(new Files1(note));
        awaitLogLine("Included @txt ", INCLUDE_TIMEOUT_SECONDS);
        assertThat(promptArea().text()).doesNotContain(note.toString());
        assertThat(countOccurrences(promptArea().text(), "@txt "))
                .describedAs("@txt tokens in the prompt").isEqualTo(1);
    }

    @Test
    @DisplayName("text with a picture of it beside, as Word copies it, is pasted as text")
    void pastesTextAsTextEvenWithAPicture() throws Exception {
        awaitReadyCount(1);
        paste(new Pictures(new BufferedImage(10, 10, BufferedImage.TYPE_INT_RGB), "Just words."));
        assertThat(promptArea().text()).contains("Just words.");
        assertThat(promptArea().text()).doesNotContain("@img ");
        Path includes = workingDirectory().resolve("__JRock").resolve("includes");
        if (Files.isDirectory(includes)) {
            try (java.util.stream.Stream<Path> in = Files.list(includes)) {
                assertThat(in.map(p -> p.getFileName().toString()))
                        .noneMatch(n -> n.startsWith("pasted-"));
            }
        }
    }

    /** Puts t on the system clipboard and pastes it into the prompt, as Ctrl+V does. */
    private void paste(Transferable t) {
        final JTextArea input = (JTextArea) promptArea().target();
        GuiActionRunner.execute(new GuiTask() {
            @Override
            protected void executeInEDT() {
                java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(t, null);
                input.setText("");
                input.requestFocusInWindow();
                input.getActionMap().get(javax.swing.text.DefaultEditorKit.pasteAction)
                        .actionPerformed(new java.awt.event.ActionEvent(input, 0, "paste"));
            }
        });
    }

    /** A picture, and text beside it when text is given. */
    private static final class Pictures implements Transferable {
        private final BufferedImage image;
        private final String text;

        Pictures(BufferedImage image, String text) {
            this.image = image;
            this.text = text;
        }

        @Override public DataFlavor[] getTransferDataFlavors() {
            return text == null ? new DataFlavor[] { DataFlavor.imageFlavor }
                    : new DataFlavor[] { DataFlavor.stringFlavor, DataFlavor.imageFlavor };
        }

        @Override public boolean isDataFlavorSupported(DataFlavor flavor) {
            for (DataFlavor f : getTransferDataFlavors()) if (f.equals(flavor)) return true;
            return false;
        }

        @Override public Object getTransferData(DataFlavor flavor)
                throws java.awt.datatransfer.UnsupportedFlavorException {
            if (DataFlavor.imageFlavor.equals(flavor)) return image;
            if (text != null && DataFlavor.stringFlavor.equals(flavor)) return text;
            throw new java.awt.datatransfer.UnsupportedFlavorException(flavor);
        }
    }

    /** One file, as a file manager's copy offers it. */
    private static final class Files1 implements Transferable {
        private final List<java.io.File> files;

        Files1(Path file) {
            files = Collections.singletonList(file.toFile());
        }

        @Override public DataFlavor[] getTransferDataFlavors() {
            return new DataFlavor[] { DataFlavor.javaFileListFlavor };
        }

        @Override public boolean isDataFlavorSupported(DataFlavor flavor) {
            return DataFlavor.javaFileListFlavor.equals(flavor);
        }

        @Override public Object getTransferData(DataFlavor flavor) {
            return files;
        }
    }

}
