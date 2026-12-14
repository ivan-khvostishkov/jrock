import static org.assertj.core.api.Assertions.assertThat;

import javax.swing.JButton;

import org.assertj.swing.core.GenericTypeMatcher;
import org.assertj.swing.edt.GuiActionRunner;
import org.assertj.swing.edt.GuiQuery;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * An agent that is idle hands the window back (JRock.automationRelease): the prompt is
 * editable and Send free, and the agent's next step takes them back by itself - keeping
 * what the operator had typed, which comes back when the agent releases again.
 *
 * @see JRockGuiFixture for how the application is started and stopped
 */
class JRockAutomationReleaseTest extends JRockGuiFixture {

    @Test
    @DisplayName("released: the prompt is the operator's; the next step takes it back and keeps the draft")
    void releasesAndTakesBack() throws Exception {
        awaitReadyCount(1);
        final JButton send = window.button(new GenericTypeMatcher<JButton>(JButton.class) {
            @Override protected boolean isMatching(JButton b) {
                return b.getText() != null && b.getText().startsWith("Send");
            }
        }).target();

        prompt = promptArea().target();   // found while editable, which is how it is found
        assertThat(JRock.automationBegin("release test")).isNull();
        try {
            assertThat(editable()).describedAs("held by the automation").isFalse();

            assertThat(JRock.automationRelease()).isNull();
            assertThat(editable()).describedAs("released: editable").isTrue();
            assertThat(enabled(send)).describedAs("released: Send free").isTrue();

            // The operator writes something while the agent idles.
            enterText(promptArea(), "my own draft");

            // The agent's next step takes the prompt back - and the draft is put aside.
            assertThat(JRock.automationSetPrompt("the agent's work")).isNull();
            assertThat(editable()).describedAs("taken back").isFalse();
            assertThat(enabled(send)).describedAs("taken back: Send held").isFalse();
            assertThat(text()).isEqualTo("the agent's work");

            // Idle again: the draft is back.
            assertThat(JRock.automationRelease()).isNull();
            assertThat(text()).describedAs("the draft, restored").isEqualTo("my own draft");
            assertThat(editable()).isTrue();
        } finally {
            JRock.automationEnd("done");
        }
        assertThat(editable()).describedAs("after the end").isTrue();
        assertThat(enabled(send)).describedAs("after the end: Send free, once").isTrue();
    }

    private javax.swing.text.JTextComponent prompt;

    private boolean editable() {
        return GuiActionRunner.execute(new GuiQuery<Boolean>() {
            @Override protected Boolean executeInEDT() { return prompt.isEditable(); }
        });
    }

    private String text() {
        return GuiActionRunner.execute(new GuiQuery<String>() {
            @Override protected String executeInEDT() { return prompt.getText(); }
        });
    }

    private static boolean enabled(final JButton b) {
        return GuiActionRunner.execute(new GuiQuery<Boolean>() {
            @Override protected Boolean executeInEDT() { return b.isEnabled(); }
        });
    }
}
