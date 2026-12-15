import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JButton;

import org.assertj.swing.core.GenericTypeMatcher;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * New log starts a clean log without losing the old one: jrock-log.txt is renamed
 * aside to jrock-log-<stamp>.txt in __JRock/, with every gray line still in it.
 *
 * @see JRockGuiFixture for how the application is started and stopped
 */
class JRockNewLogTest extends JRockGuiFixture {

    @Test
    @DisplayName("New log renames the old log aside and starts an empty one")
    void renamesTheOldLogAside() throws Exception {
        awaitReadyCount(1);
        Path dir = workingDirectory().resolve("__JRock");
        Path log = dir.resolve("jrock-log.txt");
        awaitLogLine("JRock version", 30);
        String before = new String(Files.readAllBytes(log), StandardCharsets.UTF_8);
        assertThat(before).contains("Working directory:");

        press(window.button(new GenericTypeMatcher<JButton>(JButton.class) {
            @Override protected boolean isMatching(JButton b) {
                return "New log".equals(b.getText());
            }
        }));
        awaitLogLine("The previous one is kept as", 30);

        List<Path> kept = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir,
                "jrock-log-[0-9]*-[0-9]*-[0-9]*.txt")) {
            for (Path p : ds) kept.add(p);
        }
        assertThat(kept).describedAs("the renamed old log").hasSize(1);
        String old = new String(Files.readAllBytes(kept.get(0)), StandardCharsets.UTF_8);
        assertThat(old).describedAs("the old log, whole").startsWith(before.substring(0,
                before.indexOf('\n')));
        assertThat(old).contains("Working directory:");

        String now = new String(Files.readAllBytes(log), StandardCharsets.UTF_8);
        assertThat(now).describedAs("the new log").doesNotContain("Working directory:");
        assertThat(now).contains("The previous one is kept as");
    }
}
