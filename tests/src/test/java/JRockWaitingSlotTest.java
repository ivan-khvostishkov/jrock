import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Component;
import java.awt.Container;

import javax.swing.JCheckBox;
import javax.swing.JComponent;

import org.assertj.swing.edt.GuiActionRunner;
import org.assertj.swing.edt.GuiQuery;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The waiting timer takes the Enter tick's place while a request is out, and gives it
 * back when the answer is in: on a phone the two side by side ran into the Append count.
 *
 * @see JRockGuiFixture for how the application is started and stopped
 */
class JRockWaitingSlotTest extends JRockGuiFixture {

    @Test
    @DisplayName("while a request is out the timer stands where Enter was, and Enter comes back after")
    void timerTakesEntersPlace() throws Exception {
        awaitReadyCount(1);
        assertThat(visible("waitingIndicator")).isFalse();
        assertThat(enterVisible()).isTrue();

        field("requestStartedAt").set(null, System.currentTimeMillis());
        field("requestInFlight").set(null, true);
        try {
            Thread.sleep(1500);   // the bottom bar looks again every half second
            assertThat(visible("waitingIndicator")).isTrue();
            assertThat(enterVisible()).isFalse();
        } finally {
            field("requestInFlight").set(null, false);
        }
        Thread.sleep(1500);
        assertThat(visible("waitingIndicator")).isFalse();
        assertThat(enterVisible()).isTrue();
    }

    private boolean visible(String name) {
        return GuiActionRunner.execute(new GuiQuery<Boolean>() {
            @Override protected Boolean executeInEDT() {
                Component c = find(window.target(), name);
                return c != null && c.isVisible();
            }
        });
    }

    private boolean enterVisible() {
        return GuiActionRunner.execute(new GuiQuery<Boolean>() {
            @Override protected Boolean executeInEDT() {
                JCheckBox box = enter(window.target());
                return box != null && box.isVisible();
            }
        });
    }

    private static Component find(Container c, String name) {
        for (Component k : c.getComponents()) {
            if (name.equals(k.getName())) return k;
            if (k instanceof Container) {
                Component f = find((Container) k, name);
                if (f != null) return f;
            }
        }
        return null;
    }

    private static JCheckBox enter(Container c) {
        for (Component k : c.getComponents()) {
            if (k instanceof JCheckBox && "Enter".equals(((JCheckBox) k).getText())) {
                return (JCheckBox) k;
            }
            if (k instanceof Container) {
                JCheckBox f = enter((Container) k);
                if (f != null) return f;
            }
        }
        return null;
    }
}
