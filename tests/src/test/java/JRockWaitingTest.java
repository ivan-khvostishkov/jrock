import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The Waiting indicator's count, as a clock: mm:ss. */
class JRockWaitingTest {
    @Test
    @DisplayName("minutes and seconds, mm:ss, the minutes going past 59")
    void countsUp() {
        assertThat(JRock.waitedFor(0)).isEqualTo("00:00");
        assertThat(JRock.waitedFor(7_900)).isEqualTo("00:07");
        assertThat(JRock.waitedFor(59_999)).isEqualTo("00:59");
        assertThat(JRock.waitedFor(65_000)).isEqualTo("01:05");
        assertThat(JRock.waitedFor(4_500_000)).isEqualTo("75:00");
        assertThat(JRock.waitedFor(-5)).isEqualTo("00:00");
    }
}
