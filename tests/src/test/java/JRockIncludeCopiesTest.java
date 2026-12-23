import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.swing.JFrame;
import javax.swing.JTextArea;

import org.assertj.swing.edt.GuiActionRunner;
import org.assertj.swing.edt.GuiQuery;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * "Include from copies in __JRock/includes/": on, every picked file is copied first and
 * included from the copy, and the reference names the copy - never the absolute path of
 * a folder outside the working directory.
 */
class JRockIncludeCopiesTest extends JRockGuiFixture {

    @TempDir
    Path elsewhere;

    @Test
    @DisplayName("Include directory from outside the working directory names the copies, not the folder")
    void namesTheCopies() throws Exception {
        awaitReadyCount(1);
        field("includeProcessedCopies").set(null, true);
        field("includeMarkdownRefs").set(null, true);
        Files.write(elsewhere.resolve("notes-outside.txt"), "a text from elsewhere".getBytes(StandardCharsets.UTF_8));

        Object ui = field("ui").get(null);
        java.lang.reflect.Field logField = ui.getClass().getDeclaredField("log");
        logField.setAccessible(true);
        Object log = logField.get(ui);
        final JTextArea input = (JTextArea) promptArea().target();
        Class<?> actClass = Class.forName("JRock$IncludeAction");
        Constructor<?> make = actClass.getDeclaredConstructor(JFrame.class, JTextArea.class,
                log.getClass(), boolean.class, boolean.class, boolean.class);
        make.setAccessible(true);
        Object act = make.newInstance(window.target(), input, log, false, false, false);
        Method dir = JRock.class.getDeclaredMethod("includeDirectory", actClass, Path.class);
        dir.setAccessible(true);
        dir.invoke(null, act, elsewhere);

        String prompt = GuiActionRunner.execute(new GuiQuery<String>() {
            @Override protected String executeInEDT() { return input.getText(); }
        });
        assertThat(prompt).contains("](__JRock/includes/notes-outside.txt)")
                .doesNotContain(elsewhere.toString().replace('\\', '/'));
        assertThat(workingDirectory().resolve("__JRock/includes/notes-outside.txt"))
                .hasContent("a text from elsewhere");
    }
}
