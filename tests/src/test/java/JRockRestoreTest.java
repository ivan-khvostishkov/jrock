import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.assertj.swing.edt.GuiActionRunner;
import org.assertj.swing.edt.GuiTask;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Load from backup, end to end: a backup of a folder with a Bedrock key and its settings,
 * restored into another folder by a JRock in demo mode, brings the key and the settings
 * back - and JRock works in that folder with them, out of demo mode. In the browser it
 * once reported success and put back nothing.
 *
 * @see JRockGuiFixture for how the application is started and stopped
 */
class JRockRestoreTest extends JRockGuiFixture {

    @Test
    @DisplayName("a restore brings back the key and the settings, and leaves demo mode")
    void restoresKeyAndSettings() throws Exception {
        awaitReadyCount(1);
        Path jrock = workingDirectory().resolve("__JRock");
        Files.write(jrock.resolve("bedrock-key.txt"), "ABSK-restored\n".getBytes(StandardCharsets.UTF_8));
        Files.write(jrock.resolve("note.txt"), "kept\n".getBytes(StandardCharsets.UTF_8));
        field("demoMode").set(null, false);
        Method save = JRock.class.getDeclaredMethod("saveConfigQuietly");
        save.setAccessible(true);
        GuiActionRunner.execute(new GuiTask() {
            @Override protected void executeInEDT() throws Exception {
                save.invoke(null);
            }
        });
        Method write = JRock.class.getDeclaredMethod("writeBackup", Path.class);
        write.setAccessible(true);
        Path zip = Files.createTempDirectory("jrock-zip").resolve("backup.zip");
        write.invoke(null, zip);

        // The JRock that restores it is in demo mode, as a fresh one in a browser is.
        field("demoMode").set(null, true);
        Path target = Files.createTempDirectory("jrock-restore-into");
        Method restore = JRock.class.getDeclaredMethod("restoreInto", javax.swing.JFrame.class,
                javax.swing.JTextArea.class, Class.forName("JRock$LogView"),
                java.util.function.Consumer.class, Path.class, Path.class,
                java.util.function.Consumer.class);
        restore.setAccessible(true);
        Object ui = field("ui").get(null);
        java.lang.reflect.Field logField = ui.getClass().getDeclaredField("log");
        logField.setAccessible(true);
        final Object log = logField.get(ui);
        final javax.swing.JTextArea input = (javax.swing.JTextArea) promptArea().target();
        GuiActionRunner.execute(new GuiTask() {
            @Override protected void executeInEDT() throws Exception {
                restore.invoke(null, window.target(), input, log,
                        (java.util.function.Consumer<Boolean>) open -> { }, zip, target, null);
            }
        });
        awaitLogLine("Restored ", DIALOG_TIMEOUT_MS / 1000);

        Path restored = target.resolve("__JRock");
        assertThat(restored.resolve("bedrock-key.txt")).hasContent("ABSK-restored");
        assertThat(restored.resolve("note.txt")).hasContent("kept");
        assertThat(restored.resolve("jrock-config.txt")).exists();
        assertThat(target.resolve("__JRock.restoring")).doesNotExist();
        assertThat(field("workingDir").get(null)).isEqualTo(target);
        assertThat(field("demoMode").get(null)).isEqualTo(false);
    }

    @Test
    @DisplayName("a backup made on Windows restores in full: key, model, chat - CRLF, C:\\ paths and all")
    void restoresABackupFromWindows() throws Exception {
        awaitReadyCount(1);
        // What a Windows JRock writes: CRLF line ends, its own window and folders, and
        // (from before 6.9.0) no demo-mode line - with a key, which means a real model.
        Path zip = Files.createTempDirectory("jrock-win").resolve("jrock-backup-windows.zip");
        try (java.util.zip.ZipOutputStream out =
                     new java.util.zip.ZipOutputStream(Files.newOutputStream(zip))) {
            put(out, "__JRock/bedrock-key.txt", "ABSK-from-windows\r\n");
            put(out, "__JRock/jrock-config.txt", "model$\r\nopenai.gpt-5.4\r\n\r\n"
                    + "window$\r\n100,100,1400,900\r\n\r\n"
                    + "log-save-dir$\r\nC:\\Users\\someone\\Documents\r\n");
            put(out, "__JRock/jrock-log.txt", "[OPERATOR]\r\n\r\nHello from Windows\r\n");
        }
        field("demoMode").set(null, true);
        Path target = Files.createTempDirectory("jrock-phone");
        restore(zip, target);

        assertThat(field("demoMode").get(null)).isEqualTo(false);
        assertThat(field("apiKey").get(null)).isEqualTo("ABSK-from-windows");
        assertThat(field("MODEL_ID").get(null)).isEqualTo("openai.gpt-5.4");
        assertThat(target.resolve("__JRock/jrock-log.txt").toFile()).exists();
        awaitLogLine("Hello from Windows", DIALOG_TIMEOUT_MS / 1000);
    }

    @Test
    @DisplayName("a backup an iPhone unzipped and zipped again, as \"__JRock 2\", restores as __JRock")
    void restoresTheFolderAnIphoneRenamed() throws Exception {
        awaitReadyCount(1);
        Path zip = Files.createTempDirectory("jrock-ios").resolve("__JRock 2.zip");
        try (java.util.zip.ZipOutputStream out =
                     new java.util.zip.ZipOutputStream(Files.newOutputStream(zip))) {
            put(out, "__JRock 2/bedrock-key.txt", "ABSK-from-the-phone\n");
            put(out, "__JRock 2/jrock-log.txt", "[OPERATOR]\n\nHello from the iPhone\n");
        }
        Path target = Files.createTempDirectory("jrock-phone");
        restore(zip, target);
        assertThat(target.resolve("__JRock/bedrock-key.txt")).hasContent("ABSK-from-the-phone");
        assertThat(target.resolve("__JRock 2")).doesNotExist();
        assertThat(logPane().text()).contains("it holds a Bedrock key");
    }

    @Test
    @DisplayName("a backup with no key says so, in the line that reports the restore")
    void saysWhenTheBackupHoldsNoKey() throws Exception {
        awaitReadyCount(1);
        Path zip = Files.createTempDirectory("jrock-nokey").resolve("jrock-backup-2612170939.zip");
        try (java.util.zip.ZipOutputStream out =
                     new java.util.zip.ZipOutputStream(Files.newOutputStream(zip))) {
            put(out, "__JRock/bedrock-key.txt", "");
            put(out, "__JRock/jrock-config.txt", "model$\nxai.grok-4.3\n");
        }
        restore(zip, Files.createTempDirectory("jrock-phone"));
        assertThat(logPane().text()).contains("it holds NO Bedrock key")
                .contains("its newest file is from");
    }

    @Test
    @DisplayName("a backup Windows compressed with its folder around it restores, and says its size")
    void restoresABackupWindowsWrappedInAFolder() throws Exception {
        awaitReadyCount(1);
        Path zip = Files.createTempDirectory("jrock-wrapped").resolve("jrock-backup-2612170939.zip");
        try (java.util.zip.ZipOutputStream out =
                     new java.util.zip.ZipOutputStream(Files.newOutputStream(zip))) {
            put(out, "jrock-backup-2612170939/__JRock/bedrock-key.txt", "ABSK-wrapped\r\n");
            put(out, "jrock-backup-2612170939/__JRock/jrock-log.txt", "[OPERATOR]\r\n\r\nWrapped\r\n");
        }
        Path target = Files.createTempDirectory("jrock-phone");
        restore(zip, target);
        assertThat(target.resolve("__JRock/bedrock-key.txt")).hasContent("ABSK-wrapped");
        assertThat(target.resolve("jrock-backup-2612170939")).doesNotExist();
        assertThat(logPane().text()).contains("bytes, saved ").contains("it holds a Bedrock key");
    }

    @Test
    @DisplayName("which folders in a zip are a backup's")
    void backupFolders() {
        assertThat(JRock.backupFolderOf("__JRock/jrock-log.txt")).isEqualTo("__JRock/");
        assertThat(JRock.backupFolderOf("__JRock 2/jrock-log.txt")).isEqualTo("__JRock 2/");
        assertThat(JRock.backupFolderOf("JRock/jrock-log.txt")).isEqualTo("JRock/");
        assertThat(JRock.backupFolderOf("__JRock.bak/x.zip")).isNull();
        assertThat(JRock.backupFolderOf("__JRockX/a")).isNull();
        // One folder around it, as Windows' Compress to ZIP puts there - and no deeper.
        assertThat(JRock.backupFolderOf("jrock-backup-2612170939/__JRock/a"))
                .isEqualTo("jrock-backup-2612170939/__JRock/");
        assertThat(JRock.backupFolderOf("a/b/__JRock/x")).isNull();
        assertThat(JRock.backupFolderOf("__JRock/includes/x/__JRock/y")).isEqualTo("__JRock/");
    }

    @Test
    @DisplayName("a remembered window is moved and cut to fit the screen")
    void windowFitsTheScreen() {
        java.awt.Rectangle screen = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment()
                .getMaximumWindowBounds();
        java.awt.Rectangle fitted = JRock.fittedToScreen(new java.awt.Rectangle(
                screen.x + 100, screen.y + 100, screen.width + 1000, screen.height + 500));
        assertThat(screen.contains(fitted)).describedAs(fitted + " in " + screen).isTrue();
    }

    private static void put(java.util.zip.ZipOutputStream out, String name, String text)
            throws java.io.IOException {
        out.putNextEntry(new java.util.zip.ZipEntry(name));
        out.write(text.getBytes(StandardCharsets.UTF_8));
        out.closeEntry();
    }

    private void restore(Path zip, Path target) throws Exception {
        Method restore = JRock.class.getDeclaredMethod("restoreInto", javax.swing.JFrame.class,
                javax.swing.JTextArea.class, Class.forName("JRock$LogView"),
                java.util.function.Consumer.class, Path.class, Path.class,
                java.util.function.Consumer.class);
        restore.setAccessible(true);
        Object ui = field("ui").get(null);
        java.lang.reflect.Field logField = ui.getClass().getDeclaredField("log");
        logField.setAccessible(true);
        final Object log = logField.get(ui);
        final javax.swing.JTextArea input = (javax.swing.JTextArea) promptArea().target();
        GuiActionRunner.execute(new GuiTask() {
            @Override protected void executeInEDT() throws Exception {
                restore.invoke(null, window.target(), input, log,
                        (java.util.function.Consumer<Boolean>) open -> { }, zip, target, null);
            }
        });
        awaitLogLine("Restored ", DIALOG_TIMEOUT_MS / 1000);
    }
}
