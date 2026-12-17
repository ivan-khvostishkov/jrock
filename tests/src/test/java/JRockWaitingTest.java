import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The Waiting indicator's count: seconds, then minutes and seconds. */
class JRockWaitingTest {
    @Test
    @DisplayName("seconds under a minute, minutes and seconds after")
    void countsUp() {
        assertThat(JRock.waitedFor(0)).isEqualTo("0 s");
        assertThat(JRock.waitedFor(7_900)).isEqualTo("7 s");
        assertThat(JRock.waitedFor(59_999)).isEqualTo("59 s");
        assertThat(JRock.waitedFor(65_000)).isEqualTo("1:05");
        assertThat(JRock.waitedFor(-5)).isEqualTo("0 s");
    }
}
