import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZoneId;
import java.time.ZonedDateTime;

import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JTextField;

import org.assertj.swing.core.GenericTypeMatcher;
import org.assertj.swing.edt.GuiActionRunner;
import org.assertj.swing.edt.GuiQuery;
import org.assertj.swing.fixture.JOptionPaneFixture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The system message the clock and the operator's name send, as Configure's History tab
 * shows it under them: the same words the request carries.
 */
class JRockSystemPreviewTest extends JRockGuiFixture {

    @Test
    @DisplayName("the clock and the name make the system message, word for word")
    void writesTheSystemMessage() {
        ZonedDateTime at = ZonedDateTime.of(2026, 12, 21, 22, 57, 5, 0, ZoneId.of("Europe/Berlin"));
        assertThat(JRock.contextMessage(true, "  Ivan   Khvostishkov ", "", at)).isEqualTo(
                "The current date and time is 2026-12-21 22:57:05 +01:00 (Europe/Berlin). "
                + "The operator you are talking to is called Ivan Khvostishkov.");
        assertThat(JRock.contextMessage(false, "Ivan", null, at))
                .isEqualTo("The operator you are talking to is called Ivan.");
        assertThat(JRock.contextMessage(true, "", "", at))
                .isEqualTo("The current date and time is 2026-12-21 22:57:05 +01:00 (Europe/Berlin).");
        assertThat(JRock.contextMessage(false, " ", " ", at)).isNull();
        // The instructions last, as typed: one space before them, and their own full
        // stop - or none, if they have none.
        assertThat(JRock.contextMessage(true, "Ivan", " Answer only with lines strictly "
                + "less than 70 symbols wide. ", at)).isEqualTo(
                "The current date and time is 2026-12-21 22:57:05 +01:00 (Europe/Berlin). "
                + "The operator you are talking to is called Ivan. "
                + "Answer only with lines strictly less than 70 symbols wide.");
        assertThat(JRock.contextMessage(false, "", "Be brief", at)).isEqualTo("Be brief");
    }

    @Test
    @DisplayName("the instructions come from __JRock/jrock-instructions.txt, read at every request")
    void readsTheInstructionsFileEveryTime() throws Exception {
        awaitReadyCount(1);
        java.nio.file.Path file = workingDirectory().resolve("__JRock/jrock-instructions.txt");
        java.lang.reflect.Method now = JRock.class.getDeclaredMethod("contextMessage", boolean.class);
        now.setAccessible(true);
        try {
            java.nio.file.Files.write(file, "Answer briefly.\nIn English.\n".getBytes("UTF-8"));
            assertThat((String) now.invoke(null, false)).endsWith("Answer briefly.\nIn English.");
            java.nio.file.Files.write(file, "Answer at length.".getBytes("UTF-8"));
            assertThat((String) now.invoke(null, false)).endsWith("Answer at length.");
        } finally {
            java.nio.file.Files.deleteIfExists(file);
        }
    }

    @Test
    @DisplayName("Configure shows it under Your name, the instructions by file name and length")
    void showsItUnderYourName() throws Exception {
        awaitReadyCount(1);
        java.nio.file.Path file = workingDirectory().resolve("__JRock/jrock-instructions.txt");
        java.nio.file.Files.write(file, "Be brief.".getBytes("UTF-8"));
        try {
            JOptionPaneFixture configure = openConfigure();
            configure.tabbedPane().selectTab("History");
            final JTextField name = robot.finder().find(configure.target(),
                    new GenericTypeMatcher<JTextField>(JTextField.class) {
                        @Override protected boolean isMatching(JTextField f) {
                            return "operator".equals(f.getName());
                        }
                    });
            final JCheckBox clock = robot.finder().find(configure.target(),
                    new GenericTypeMatcher<JCheckBox>(JCheckBox.class) {
                        @Override protected boolean isMatching(JCheckBox box) {
                            return "clock".equals(box.getName());
                        }
                    });
            final JLabel preview = robot.finder().find(configure.target(),
                    new GenericTypeMatcher<JLabel>(JLabel.class) {
                        @Override protected boolean isMatching(JLabel l) {
                            return "systemPreview".equals(l.getName());
                        }
                    });
            String withName = GuiActionRunner.execute(new GuiQuery<String>() {
                @Override protected String executeInEDT() {
                    if (!clock.isSelected()) clock.doClick();
                    name.setText("Ada <Lovelace>");
                    return preview.getText();
                }
            });
            assertThat(withName).contains("The current date and time is ")
                    .contains("The operator you are talking to is called Ada &lt;Lovelace&gt;. "
                            + "+ __JRock/jrock-instructions.txt (9 characters)")
                    .doesNotContain("Be brief");
            press(configure.cancelButton());
        } finally {
            java.nio.file.Files.deleteIfExists(file);
        }
    }
}
