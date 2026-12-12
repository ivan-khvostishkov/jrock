import static org.assertj.core.api.Assertions.assertThat;

import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.Set;

import javax.swing.JButton;
import javax.swing.SwingConstants;

import org.assertj.swing.core.GenericTypeMatcher;
import org.assertj.swing.edt.GuiActionRunner;
import org.assertj.swing.edt.GuiQuery;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

/**
 * While an answer is on its way the Send button reads "Stop...", centred and still, on
 * a tint of its own - and the button keeps one size throughout.
 * <p>
 * Against an endpoint of this test's own that takes a few seconds to answer.
 *
 * @see JRockGuiFixture for how the application is started and stopped
 */
class JRockStopButtonTest extends JRockGuiFixture {

    private static final long ANSWER_DELAY_MS = 3_500;

    private HttpServer server;

    @BeforeEach
    void startTheEndpoint() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            exchange.getRequestBody().readAllBytes();
            try {
                Thread.sleep(ANSWER_DELAY_MS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            byte[] body = ("{\"id\":\"chatcmpl-slow\",\"object\":\"chat.completion\","
                    + "\"choices\":[{\"index\":0,\"finish_reason\":\"stop\",\"message\":"
                    + "{\"role\":\"assistant\",\"content\":\"Slow-answer\"}}],"
                    + "\"usage\":{\"prompt_tokens\":5,\"completion_tokens\":2,\"total_tokens\":7}}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        field("ENDPOINT").set(null, "http://" + server.getAddress().getHostString() + ":"
                + server.getAddress().getPort() + "/v1/chat/completions");
        field("apiKey").set(null, "fake-bedrock-key-not-a-real-credential");
    }

    @AfterEach
    void stopTheEndpoint() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    @Test
    @DisplayName("Stop... centred on a tint while waiting, the same size, then Send in its own colour")
    void saysStopOnATintAtOneSize() throws Exception {
        awaitReadyCount(1);
        field("promptCacheOn").set(null, false);
        final JButton send = window.button(new GenericTypeMatcher<JButton>(JButton.class) {
            @Override
            protected boolean isMatching(JButton button) {
                return button.getText() != null && button.getText().startsWith("Send");
            }
        }).target();
        java.awt.Dimension before = size(send);
        java.awt.Color colour = background(send);

        enterText(promptArea(), "Take your time");
        press(send);

        // Sampled through the wait: the label is "Stop..." and nothing else - it does
        // not move - centred, on another colour, and the size never moves.
        Set<String> seen = new LinkedHashSet<>();
        long end = System.currentTimeMillis() + ANSWER_DELAY_MS - 500;
        while (System.currentTimeMillis() < end) {
            String[] state = state(send);
            if (state[0].startsWith("Stop")) {
                seen.add(state[0]);
                assertThat(state[0]).isEqualTo("Stop...");
                assertThat(state[1]).describedAs("alignment while waiting")
                        .isEqualTo(String.valueOf(SwingConstants.CENTER));
                assertThat(background(send)).describedAs("the colour while waiting")
                        .isNotEqualTo(colour);
                assertThat(size(send)).describedAs("the button's size while waiting")
                        .isEqualTo(before);
            }
            Thread.sleep(100);
        }
        assertThat(seen).describedAs("the labels seen while waiting").containsExactly("Stop...");

        awaitLogLine("Slow-answer", 30);
        awaitLogLine("--- stats ---", 30);
        robot.waitForIdle();
        assertThat(state(send)[0]).startsWith("Send");
        assertThat(size(send)).describedAs("the button's size after the answer").isEqualTo(before);
        assertThat(background(send)).describedAs("the colour after the answer").isEqualTo(colour);
    }

    private static java.awt.Color background(JButton button) {
        return GuiActionRunner.execute(new GuiQuery<java.awt.Color>() {
            @Override
            protected java.awt.Color executeInEDT() {
                return button.getBackground();
            }
        });
    }

    private static String[] state(JButton button) {
        return GuiActionRunner.execute(new GuiQuery<String[]>() {
            @Override
            protected String[] executeInEDT() {
                return new String[] { button.getText(),
                        String.valueOf(button.getHorizontalAlignment()) };
            }
        });
    }

    private static java.awt.Dimension size(JButton button) {
        return GuiActionRunner.execute(new GuiQuery<java.awt.Dimension>() {
            @Override
            protected java.awt.Dimension executeInEDT() {
                return button.getSize();
            }
        });
    }
}
