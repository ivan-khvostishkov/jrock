import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.assertj.swing.edt.GuiActionRunner;
import org.assertj.swing.edt.GuiTask;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Fork: a new __JRock in another folder from this one - everything, or the settings and
 * the key only - and JRock working there, the original left as it was.
 *
 * @see JRockGuiFixture for how the application is started and stopped
 */
class JRockForkTest extends JRockGuiFixture {

    @Test
    @DisplayName("forking everything takes the history with it, and leaves the original as it was")
    void forksEverything() throws Exception {
        awaitReadyCount(1);
        Path here = workingDirectory();
        Path jrock = prepare(here);
        Path target = Files.createTempDirectory("jrock-fork").resolve("grock-fork");

        assertThat(fork(target, true)).isNull();

        Path forked = target.resolve("__JRock");
        assertThat(forked.resolve("bedrock-key.txt")).hasContent("ABSK-fork");
        assertThat(forked.resolve("messages/m1.txt")).hasContent("an answer");
        assertThat(forked.resolve("includes/note.txt")).hasContent("included");
        assertThat(field("workingDir").get(null)).isEqualTo(target);
        awaitLogLine("Forked from ", DIALOG_TIMEOUT_MS / 1000);
        assertThat(logPane().text()).contains("the history carries on here");
        // The original: everything still there, and its log says where the fork went.
        assertThat(jrock.resolve("messages/m1.txt")).hasContent("an answer");
        assertThat(new String(Files.readAllBytes(jrock.resolve("jrock-log.txt")),
                StandardCharsets.UTF_8)).contains("Forked into");
    }

    @Test
    @DisplayName("forking settings and key only starts clean, with the same key and settings")
    void forksSettingsOnly() throws Exception {
        awaitReadyCount(1);
        Path here = workingDirectory();
        prepare(here);
        Path target = Files.createTempDirectory("jrock-fork").resolve("clean");

        assertThat(fork(target, false)).isNull();

        Path forked = target.resolve("__JRock");
        assertThat(forked.resolve("bedrock-key.txt")).hasContent("ABSK-fork");
        assertThat(forked.resolve("jrock-config.txt")).exists();
        assertThat(forked.resolve("messages/m1.txt")).doesNotExist();
        assertThat(forked.resolve("includes/note.txt")).doesNotExist();
        awaitLogLine("Forked from ", DIALOG_TIMEOUT_MS / 1000);
        assertThat(logPane().text()).contains("settings and key only: a clean start")
                .doesNotContain("Hello before the fork");
        assertThat(field("apiKey").get(null)).isEqualTo("ABSK-fork");
    }

    @Test
    @DisplayName("a folder that already has a __JRock is refused, and nothing is touched")
    void refusesAFolderWithItsOwnJRock() throws Exception {
        awaitReadyCount(1);
        prepare(workingDirectory());
        Path target = Files.createTempDirectory("jrock-taken");
        Files.createDirectories(target.resolve("__JRock"));
        Files.write(target.resolve("__JRock/bedrock-key.txt"), "theirs".getBytes(StandardCharsets.UTF_8));

        assertThat(fork(target, true)).contains("already has a __JRock");
        assertThat(target.resolve("__JRock/bedrock-key.txt")).hasContent("theirs");
        assertThat(field("workingDir").get(null)).isEqualTo(workingDirectory());
    }

    private static Path prepare(Path here) throws Exception {
        Path jrock = here.resolve("__JRock");
        Files.write(jrock.resolve("bedrock-key.txt"), "ABSK-fork\n".getBytes(StandardCharsets.UTF_8));
        Files.createDirectories(jrock.resolve("messages"));
        Files.write(jrock.resolve("messages/m1.txt"), "an answer".getBytes(StandardCharsets.UTF_8));
        Files.createDirectories(jrock.resolve("includes"));
        Files.write(jrock.resolve("includes/note.txt"), "included".getBytes(StandardCharsets.UTF_8));
        Files.write(jrock.resolve("jrock-log.txt"),
                "[OPERATOR]\n\nHello before the fork\n\n".getBytes(StandardCharsets.UTF_8));
        return jrock;
    }

    private String fork(Path target, boolean everything) throws Exception {
        Method fork = JRock.class.getDeclaredMethod("forkInto", javax.swing.JFrame.class,
                javax.swing.JTextArea.class, Class.forName("JRock$LogView"),
                java.util.function.Consumer.class, Path.class, boolean.class,
                java.util.function.Consumer.class);
        fork.setAccessible(true);
        Object ui = field("ui").get(null);
        java.lang.reflect.Field logField = ui.getClass().getDeclaredField("log");
        logField.setAccessible(true);
        final Object log = logField.get(ui);
        final javax.swing.JTextArea input = (javax.swing.JTextArea) promptArea().target();
        CompletableFuture<String> done = new CompletableFuture<>();
        GuiActionRunner.execute(new GuiTask() {
            @Override protected void executeInEDT() throws Exception {
                fork.invoke(null, window.target(), input, log,
                        (java.util.function.Consumer<Boolean>) open -> { }, target, everything,
                        (java.util.function.Consumer<String>) why -> done.complete(why == null ? "" : why));
            }
        });
        String why = done.get(DIALOG_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        return why.isEmpty() ? null : why;
    }
}
