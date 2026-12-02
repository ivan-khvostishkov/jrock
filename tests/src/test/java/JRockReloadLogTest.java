import static org.assertj.core.api.Assertions.assertThat;

import java.awt.event.KeyEvent;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Ctrl+R reads the log again from disk without a restart: what another JRock in the same
 * folder wrote, or what somebody edited by hand - in the log, or in a message file under
 * __JRock/messages/ - is what the window shows afterwards.
 *
 * @see JRockGuiFixture for how the application is started and stopped
 */
class JRockReloadLogTest extends JRockGuiFixture {

    private static final long LINE_TIMEOUT_SECONDS = 10;

    @Test
    @DisplayName("Ctrl+R shows what was written to the log and its message files since it was read")
    void reloadsTheLogAndItsMessagesFromDisk() throws Exception {
        awaitReadyCount(1);
        message("assistant", "The first draft of the answer.");
        awaitLogLine("The first draft of the answer.", LINE_TIMEOUT_SECONDS);

        // Another JRock's line at the end of the log, and the answer corrected by hand.
        Path jrock = workingDirectory().resolve("__JRock");
        Path logFile = jrock.resolve("jrock-log.txt");
        awaitFileContains(logFile, "[");
        Files.write(logFile, (read(logFile) + "a line another JRock wrote\n")
                .getBytes(StandardCharsets.UTF_8));
        Path answer;
        try (Stream<Path> files = Files.list(jrock.resolve("messages"))) {
            List<Path> answers = files.filter(p -> p.getFileName().toString()
                    .endsWith("-assistant.txt")).collect(Collectors.toList());
            assertThat(answers).describedAs("the answer's message file").hasSize(1);
            answer = answers.get(0);
        }
        Files.write(answer, read(answer).replace("The first draft", "The corrected draft")
                .getBytes(StandardCharsets.UTF_8));

        pressCtrl(KeyEvent.VK_R);
        awaitReadyCount(2);

        assertThat(logPane().text()).describedAs("the log pane, reloaded")
                .contains("a line another JRock wrote")
                .contains("The corrected draft of the answer.")
                .doesNotContain("The first draft of the answer.");
    }

    private static String read(Path file) throws Exception {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }

    private static void awaitFileContains(Path file, String needle) throws Exception {
        long until = System.currentTimeMillis() + LINE_TIMEOUT_SECONDS * 1000;
        while (System.currentTimeMillis() < until) {
            if (Files.exists(file) && read(file).contains(needle)) return;
            Thread.sleep(50);
        }
        throw new AssertionError(file + " never contained " + needle);
    }

    /** Logs a dialog message the way a send does, without a send. */
    private void message(String role, String text) throws Exception {
        Object ui = field("ui").get(null);
        Field logField = ui.getClass().getDeclaredField("log");
        logField.setAccessible(true);
        Object log = logField.get(ui);
        Method m = log.getClass().getDeclaredMethod(role, String.class, boolean.class);
        m.setAccessible(true);
        m.invoke(log, text, false);
    }
}
