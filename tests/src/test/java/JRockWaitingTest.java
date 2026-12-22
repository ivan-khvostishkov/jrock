import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The Waiting indicator's count, as a clock: mm:ss. */
class JRockWaitingTest {
    @Test
    @DisplayName("minutes and seconds, mm:ss, never past an hour")
    void countsUp() {
        assertThat(JRock.waitedFor(0)).isEqualTo("00:00");
        assertThat(JRock.waitedFor(7_900)).isEqualTo("00:07");
        assertThat(JRock.waitedFor(59_999)).isEqualTo("00:59");
        assertThat(JRock.waitedFor(65_000)).isEqualTo("01:05");
        assertThat(JRock.waitedFor(3_599_000)).isEqualTo("59:59");
        assertThat(JRock.waitedFor(4_500_000)).isEqualTo("60:00");
        assertThat(JRock.waitedFor(-5)).isEqualTo("00:00");
    }

    @Test
    @DisplayName("a model timeout is one the dropdown offers, at most an hour")
    void capsTheModelTimeout() throws Exception {
        java.lang.reflect.Method of = JRock.class.getDeclaredMethod("chatTimeoutOf", String.class);
        of.setAccessible(true);
        assertThat(of.invoke(null, "3600")).isEqualTo(3600);
        assertThat(of.invoke(null, "900")).isEqualTo(900);
        assertThat(of.invoke(null, "360")).isEqualTo(300);
        assertThat(of.invoke(null, "99999")).isEqualTo(3600);
        assertThat(of.invoke(null, "soon")).isEqualTo(60);
        assertThat(JRock.REQUEST_MAX_SECONDS).isEqualTo(3600);
    }
}
