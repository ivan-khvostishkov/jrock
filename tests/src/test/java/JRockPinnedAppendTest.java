import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import javax.swing.JButton;
import javax.swing.JCheckBox;

import org.assertj.swing.core.GenericTypeMatcher;
import org.assertj.swing.edt.GuiActionRunner;
import org.assertj.swing.edt.GuiQuery;
import org.assertj.swing.finder.JOptionPaneFinder;
import org.assertj.swing.fixture.JOptionPaneFixture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

/**
 * The pinned Append (Ctrl+Shift+E): pick how many earlier requests go along - the ones
 * sent standalone too, which the plain Append leaves out - and every answer adds one.
 * <p>
 * Against an endpoint of this test's own on 127.0.0.1, as {@link JRockReplyPayloadTest}
 * does, which keeps every request body it is sent: what goes out with each message is
 * read off the wire, not off JRock's idea of it.
 *
 * @see JRockGuiFixture for how the application is started and stopped
 */
class JRockPinnedAppendTest extends JRockGuiFixture {

    private static final long REPLY_TIMEOUT_SECONDS = 30;

    private HttpServer server;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final AtomicInteger answered = new AtomicInteger();

    @BeforeEach
    void startTheEndpoint() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            requests.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            String text = "Answer-" + answered.incrementAndGet();
            byte[] body = ("{\"id\":\"chatcmpl-pinned\",\"object\":\"chat.completion\","
                    + "\"choices\":[{\"index\":0,\"finish_reason\":\"stop\",\"message\":"
                    + "{\"role\":\"assistant\",\"content\":\"" + text + "\"}}],"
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
    @DisplayName("pinned at 2 messages, a standalone exchange goes along, and each exchange adds two")
    void pinsAppendAtTheLastRequestsAndCountsOn() throws Exception {
        awaitReadyCount(1);
        field("promptCacheOn").set(null, false);
        JCheckBox append = checkBox("Append");
        assertThat(selected(append)).describedAs("Append, as a fresh folder has it").isFalse();
        assertThat(text(append)).describedAs("the box says Append, nothing more").isEqualTo("Append");
        assertThat(count()).describedAs("the count beside it: no Append limit set").isEqualTo("all messages");

        // Two standalone exchanges: no Append, so no date in their headers.
        sendAndAwait("Question-one", 1);
        sendAndAwait("Question-two", 2);
        assertThat(requests.get(1)).doesNotContain("Question-one");

        // Pinned at the last one.
        pressCtrlShift(java.awt.event.KeyEvent.VK_E);
        JOptionPaneFixture ask = JOptionPaneFinder.findOptionPane()
                .withTimeout(10_000).using(robot);
        // Set and pressed on the EDT, not typed and clicked: with no window manager the
        // robot's keystrokes and clicks can miss a dialog that has not taken the focus
        // (see JRockGuiFixture#press).
        final javax.swing.JSpinner count = ask.spinner("appendPinnedCount").target();
        // The number is where the dialog's focus goes, all of it selected, so a typed digit
        // replaces it rather than going to OK. Asserted as the window's record of it OR the
        // selection the same call makes: with no window manager the OS may give the dialog
        // no focus at all (see JRockGuiFixture#press), and then the request is only
        // remembered - while the selection is made either way.
        final javax.swing.JTextField number =
                ((javax.swing.JSpinner.DefaultEditor) count.getEditor()).getTextField();
        org.assertj.swing.timing.Pause.pause(new org.assertj.swing.timing.Condition(
                "the number to be focused, or selected whole for typing over") {
            @Override public boolean test() {
                return GuiActionRunner.execute(new GuiQuery<Boolean>() {
                    @Override protected Boolean executeInEDT() {
                        java.awt.Window w = javax.swing.SwingUtilities.getWindowAncestor(number);
                        if (w != null && w.getMostRecentFocusOwner() == number) return true;
                        String text = number.getText();
                        return !text.isEmpty() && text.equals(number.getSelectedText());
                    }
                });
            }
        }, org.assertj.swing.timing.Timeout.timeout(10_000));
        GuiActionRunner.execute(new GuiQuery<Void>() {
            @Override
            protected Void executeInEDT() {
                count.setValue(2);
                return null;
            }
        });
        press(ask.okButton().target());
        awaitLogLine("History pinned: the last 2 messages", REPLY_TIMEOUT_SECONDS);
        assertThat(selected(append)).describedAs("the box, pinned: not ticked").isFalse();
        assertThat(icon(append)).describedAs("the box, pinned: the dash drawn on it").isTrue();
        assertThat(count()).describedAs("the count, pinned at 2").isEqualTo("2+ messages");

        // The standalone Question-two goes along, Question-one does not.
        sendAndAwait("Question-three", 3);
        assertThat(requests.get(2)).contains("Question-two").contains("Answer-2")
                .doesNotContain("Question-one");
        assertThat(logPane().text()).contains("(Append 2+ messages: 2 earlier messages)");
        assertThat(field("appendPinned").get(null)).isEqualTo(4);
        assertThat(count()).describedAs("the count, one exchange later").isEqualTo("4+ messages");

        // And the pin grows: two and three now, still not one.
        sendAndAwait("Question-four", 4);
        assertThat(requests.get(3)).contains("Question-two").contains("Question-three")
                .contains("Answer-3").doesNotContain("Question-one");
        assertThat(field("appendPinned").get(null)).isEqualTo(6);

        // A click on the box leaves it: empty, and the next message stands alone.
        clickOn(append);
        awaitLogLine("History pinned: off", REPLY_TIMEOUT_SECONDS);
        assertThat(field("appendPinned").get(null)).isEqualTo(-1);
        assertThat(count()).describedAs("the count, out of the pin").isEqualTo("all messages");
        assertThat(selected(append)).isFalse();
        assertThat(icon(append)).isFalse();
        sendAndAwait("Question-five", 5);
        assertThat(requests.get(4)).doesNotContain("Question-four").doesNotContain("Question-two");

        // The plain Append, for contrast: the dated exchanges go, the standalone ones not.
        clickOn(append);
        assertThat(selected(append)).isTrue();
        sendAndAwait("Question-six", 6);
        assertThat(requests.get(5)).contains("Question-three").contains("Question-four")
                .doesNotContain("Question-one").doesNotContain("Question-two")
                .doesNotContain("Question-five");
    }

    private String count() {
        final javax.swing.JLabel label = window.label("appendCount").target();
        return GuiActionRunner.execute(new GuiQuery<String>() {
            @Override
            protected String executeInEDT() {
                return label.getText();
            }
        });
    }

    private static String text(final JCheckBox box) {
        return GuiActionRunner.execute(new GuiQuery<String>() {
            @Override
            protected String executeInEDT() {
                return box.getText();
            }
        });
    }

    private void sendAndAwait(String prompt, int answer) {
        enterText(promptArea(), prompt);
        press(window.button(new GenericTypeMatcher<JButton>(JButton.class) {
            @Override
            protected boolean isMatching(JButton button) {
                return button.getText() != null && button.getText().startsWith("Send");
            }
        }));
        awaitLogLine("Answer-" + answer, REPLY_TIMEOUT_SECONDS);
        // The stats block is the last thing a send writes, and the Send button is back.
        awaitLogLine("--- stats ---", REPLY_TIMEOUT_SECONDS);
        robot.waitForIdle();
        assertThat(requests).hasSize(answer);
    }

    private void clickOn(JCheckBox box) {
        press(box);
        robot.waitForIdle();
    }

    private static boolean selected(JCheckBox box) {
        return GuiActionRunner.execute(new GuiQuery<Boolean>() {
            @Override
            protected Boolean executeInEDT() {
                return box.isSelected();
            }
        });
    }

    private static boolean icon(JCheckBox box) {
        return GuiActionRunner.execute(new GuiQuery<Boolean>() {
            @Override
            protected Boolean executeInEDT() {
                return box.getIcon() != null;
            }
        });
    }
}
