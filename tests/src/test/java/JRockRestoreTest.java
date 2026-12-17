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
                java.util.function.Consumer.class, Path.class, Path.class);
        restore.setAccessible(true);
        Object ui = field("ui").get(null);
        java.lang.reflect.Field logField = ui.getClass().getDeclaredField("log");
        logField.setAccessible(true);
        final Object log = logField.get(ui);
        final javax.swing.JTextArea input = (javax.swing.JTextArea) promptArea().target();
        GuiActionRunner.execute(new GuiTask() {
            @Override protected void executeInEDT() throws Exception {
                restore.invoke(null, window.target(), input, log,
                        (java.util.function.Consumer<Boolean>) open -> { }, zip, target);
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
}
