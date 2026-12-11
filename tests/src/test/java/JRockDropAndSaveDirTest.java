import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import javax.swing.JFileChooser;
import javax.swing.JTextArea;
import javax.swing.JTextPane;
import javax.swing.TransferHandler;

import org.assertj.swing.edt.GuiActionRunner;
import org.assertj.swing.edt.GuiQuery;
import org.assertj.swing.edt.GuiTask;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Two things about the window and the files around it.
 * <p>
 * Files and folders dropped on the window are included as Include file and Include
 * directory include them. A drop cannot be made from a test without a second window to
 * drag from, so this checks the parts: that the prompt, the log and the frame all carry
 * the drop handler (the text components still with their own handler inside it, so a
 * text paste is still a paste), that a file: URI list reads as paths, and that what a
 * drop hands over - a file and a folder - comes out as one include of each kind.
 * <p>
 * Where the log was last saved or exported to is kept in the folder's settings, so a
 * restart opens the save dialog there again rather than in the working directory.
 *
 * @see JRockGuiFixture for how the application is started and stopped
 */
class JRockDropAndSaveDirTest extends JRockGuiFixture {

    private static final long INCLUDE_TIMEOUT_SECONDS = 30;

    @Test
    @DisplayName("a dropped file and folder are included as Include file and Include directory would")
    void includesDroppedFilesAndFolders() throws Exception {
        awaitReadyCount(1);
        field("includeMarkdownRefs").set(null, false);
        field("includeProcessedCopies").set(null, false);

        // 1. Every place a drop can land takes one, and the text components keep their
        //    own handler for what is not a drop of files.
        final JTextArea input = (JTextArea) promptArea().target();
        final JTextPane output = (JTextPane) logPane().target();
        final javax.swing.JFrame frame = (javax.swing.JFrame) window.target();
        List<TransferHandler> handlers = GuiActionRunner.execute(new GuiQuery<List<TransferHandler>>() {
            @Override
            protected List<TransferHandler> executeInEDT() {
                return Arrays.asList(frame.getTransferHandler(), input.getTransferHandler(),
                        output.getTransferHandler());
            }
        });
        for (TransferHandler handler : handlers) {
            assertThat(handler).isNotNull();
            assertThat(handler.getClass().getSimpleName()).isEqualTo("FileDropHandler");
        }
        assertThat(GuiActionRunner.execute(new GuiQuery<Boolean>() {
            @Override
            protected Boolean executeInEDT() {
                return input.getTransferHandler().canImport(new TransferHandler.TransferSupport(
                        input, new java.awt.datatransfer.StringSelection("pasted")));
            }
        })).describedAs("a text paste into the prompt, still taken").isTrue();

        // 2. A text/uri-list, as an X11 file manager may offer the files.
        Path note = workingDirectory().resolve("dropped note.txt");
        Files.write(note, "A dropped note.".getBytes(StandardCharsets.UTF_8));
        Path dir = Files.createDirectories(workingDirectory().resolve("dropped-folder"));
        Files.write(dir.resolve("inside.txt"), "Inside.".getBytes(StandardCharsets.UTF_8));
        Method uris = JRock.class.getDeclaredMethod("pathsOfUriList", String.class);
        uris.setAccessible(true);
        @SuppressWarnings("unchecked")
        List<Path> fromUris = (List<Path>) uris.invoke(null, "# a comment\r\n"
                + note.toUri() + "\r\n" + dir.toUri() + "\r\nhttp://example.com/x\r\n");
        assertThat(fromUris).containsExactly(note, dir);

        // 3. What the drop hands over: a file, then a folder.
        //    Handed to the frame's own drop callback, the one a real drop ends in.
        java.lang.reflect.Field drop = handlers.get(0).getClass().getDeclaredField("drop");
        drop.setAccessible(true);
        @SuppressWarnings("unchecked")
        final java.util.function.Consumer<List<Path>> onDrop =
                (java.util.function.Consumer<List<Path>>) drop.get(handlers.get(0));
        GuiActionRunner.execute(new GuiTask() {
            @Override
            protected void executeInEDT() {
                onDrop.accept(Arrays.asList(note, dir));
            }
        });
        awaitLogLine("file(s) included, ", INCLUDE_TIMEOUT_SECONDS);

        assertThat(logPane().text()).describedAs("the log pane's text")
                .contains("Included @txt ")
                .contains("from _'" + note + "'_")
                .contains("Include directory _'" + dir + "'_: 1 file(s) included, 0 skipped.");
        assertThat(countOccurrences(promptArea().text(), "@txt "))
                .describedAs("@txt tokens in the prompt").isEqualTo(2);
    }

    @Test
    @DisplayName("where the log was saved is kept in the folder's settings, and a restart opens there")
    void remembersWhereTheLogWasSavedAcrossARestart() throws Exception {
        awaitReadyCount(1);
        final Path downloads = Files.createDirectories(workingDirectory().resolve("downloads"));

        Method remember = JRock.class.getDeclaredMethod("rememberLogSaveDir", JFileChooser.class);
        remember.setAccessible(true);
        GuiActionRunner.execute(new GuiTask() {
            @Override
            protected void executeInEDT() throws Exception {
                JFileChooser chooser = new JFileChooser(downloads.toFile());
                remember.invoke(null, chooser);
            }
        });

        String config = new String(Files.readAllBytes(
                workingDirectory().resolve("__JRock").resolve("jrock-config.txt")),
                StandardCharsets.UTF_8);
        assertThat(config).describedAs("__JRock/jrock-config.txt")
                .contains("log-save-dir$\n" + downloads.toAbsolutePath().normalize() + "\n");

        restartTheApplication();
        awaitReadyCount(2);
        assertThat(logChooserStart()).describedAs("where the next log save opens")
                .isEqualTo(downloads.toAbsolutePath().normalize().toFile());

        // A folder that has gone: the working directory, as before there was a setting.
        Files.delete(downloads);
        restartTheApplication();
        awaitReadyCount(3);
        assertThat(logChooserStart().toPath().toAbsolutePath().normalize())
                .describedAs("where the next log save opens, its folder gone")
                .isEqualTo(workingDirectory().toAbsolutePath().normalize());
    }

    @Test
    @DisplayName("a backup goes to __JRock.bak/, never to where the log was last saved")
    void backupsGoBesideTheJRockFolderAndNowhereElse() throws Exception {
        awaitReadyCount(1);
        final Path downloads = Files.createDirectories(workingDirectory().resolve("downloads"));
        Method remember = JRock.class.getDeclaredMethod("rememberLogSaveDir", JFileChooser.class);
        remember.setAccessible(true);
        Method backup = JRock.class.getDeclaredMethod("backupLog", javax.swing.JFrame.class,
                Class.forName("JRock$LogView"), java.util.function.Consumer.class, boolean.class);
        backup.setAccessible(true);
        Object ui = field("ui").get(null);
        java.lang.reflect.Field logField = ui.getClass().getDeclaredField("log");
        logField.setAccessible(true);
        final Object log = logField.get(ui);
        final java.util.function.Consumer<Boolean> sendGate = open -> { };

        // A document saved to downloads/, which is where the log's dialogs now open -
        // and then the backup that the idle timer takes with nobody at the keyboard.
        GuiActionRunner.execute(new GuiTask() {
            @Override
            protected void executeInEDT() throws Exception {
                remember.invoke(null, new JFileChooser(downloads.toFile()));
                backup.invoke(null, window.target(), log, sendGate, false);
            }
        });
        awaitLogLine("Backed up ", INCLUDE_TIMEOUT_SECONDS);

        Path backups = workingDirectory().resolve("__JRock.bak");
        try (java.util.stream.Stream<Path> in = Files.list(backups)) {
            assertThat(in.map(p -> p.getFileName().toString()))
                    .describedAs("__JRock.bak/").singleElement()
                    .satisfies(name -> assertThat(name).startsWith("jrock-backup-").endsWith(".zip"));
        }
        try (java.util.stream.Stream<Path> in = Files.list(downloads)) {
            assertThat(in).describedAs("downloads/, where the log was saved").isEmpty();
        }
        try (java.util.stream.Stream<Path> in = Files.list(workingDirectory())) {
            assertThat(in.map(p -> p.getFileName().toString()))
                    .describedAs("the working directory").noneMatch(n -> n.endsWith(".zip"));
        }
    }

        private static java.io.File logChooserStart() throws Exception {
        Object chooserDir = field("logChooserDir").get(null);
        Method start = chooserDir.getClass().getDeclaredMethod("start");
        start.setAccessible(true);
        return (java.io.File) start.invoke(chooserDir);
    }
}
