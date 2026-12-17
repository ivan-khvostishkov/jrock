import static org.assertj.core.api.Assertions.assertThat;

import javax.swing.JButton;

import org.assertj.swing.core.GenericTypeMatcher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Demo mode: JRock LLVM, built in. No key, no endpoint: a send is answered from inside
 * JRock with the recorded answers, in turn, and costed at the price list's $0.
 *
 * @see JRockGuiFixture for how the application is started and stopped
 */
class JRockDemoModeTest extends JRockGuiFixture {

    private static final long REPLY_TIMEOUT_SECONDS = 30;

    @AfterEach
    void leaveDemoMode() throws Exception {
        field("demoMode").set(null, false);
    }

    @Test
    @DisplayName("with no key and no endpoint, demo mode answers with JRock LLVM's recorded answers")
    void answersWithoutAKeyOrANetwork() throws Exception {
        awaitReadyCount(1);
        field("apiKey").set(null, null);
        // Nowhere to go: a send that left the program would fail.
        field("ENDPOINT").set(null, "http://127.0.0.1:9/v1/chat/completions");
        field("demoMode").set(null, true);

        enterText(promptArea(), "What is due?");
        press(window.button(new GenericTypeMatcher<JButton>(JButton.class) {
            @Override protected boolean isMatching(JButton button) {
                return button.getText() != null && button.getText().startsWith("Send");
            }
        }));
        awaitLogLine("Calling [jrock-llvm] at JRock LLVM, built in", REPLY_TIMEOUT_SECONDS);
        awaitLogLine("Amount due: 1,240.00 EUR", REPLY_TIMEOUT_SECONDS);
        awaitLogLine("--- stats ---", REPLY_TIMEOUT_SECONDS);
        assertThat(logPane().text()).contains("Cost: in $0.0000 + out $0.0000 = $0.0000");
    }

    @Test
    @DisplayName("JRock LLVM is free in the price list")
    void isFree() {
        assertThat(JRock.priceFor("jrock-llvm", "us-east-1", 1000)).containsExactly(0.0, 0.0);
    }

    @Test
    @DisplayName("a fresh folder with no key starts in demo mode; one with a key does not")
    void freshFoldersStartInDemoMode() throws Exception {
        awaitReadyCount(1);
        java.nio.file.Path jrock = workingDirectory().resolve("__JRock");
        java.lang.reflect.Method adopt = JRock.class.getDeclaredMethod("adoptSettingsOfWorkingDir");
        adopt.setAccessible(true);
        field("demoByDefault").set(null, true);
        try {
            java.nio.file.Files.deleteIfExists(jrock.resolve("jrock-config.txt"));
            java.nio.file.Files.write(jrock.resolve("bedrock-key.txt"), new byte[0]);
            adopt.invoke(null);
            assertThat((Boolean) field("demoMode").get(null)).describedAs("fresh, no key").isTrue();

            java.nio.file.Files.deleteIfExists(jrock.resolve("jrock-config.txt"));
            java.nio.file.Files.write(jrock.resolve("bedrock-key.txt"), "ABSK-x\n".getBytes());
            adopt.invoke(null);
            assertThat((Boolean) field("demoMode").get(null)).describedAs("fresh, with a key").isFalse();
        } finally {
            field("demoByDefault").set(null, false);
        }
    }
}
