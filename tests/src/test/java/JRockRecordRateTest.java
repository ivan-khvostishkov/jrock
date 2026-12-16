import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The recording rate setting (Configure > Audio > Record at), and the clicks that say a
 * recording has started and stopped.
 */
class JRockRecordRateTest {

    @Test
    @DisplayName("every rate goes to its dropdown item and back; anything else is 16 kHz")
    void readsAndNamesTheRates() {
        for (int hz : JRock.RECORD_RATES) {
            assertThat(JRock.recordRateOf(JRock.recordRateItem(hz))).isEqualTo(hz);
            assertThat(JRock.recordRateOf(String.valueOf(hz))).isEqualTo(hz);
        }
        assertThat(JRock.recordRateItem(16000)).isEqualTo("16 kHz (default)");
        assertThat(JRock.recordRateItem(11025)).isEqualTo("11.025 kHz");
        assertThat(JRock.recordRateItem(8000)).isEqualTo("8 kHz");
        assertThat(JRock.recordRateOf("12345")).isEqualTo(16000);
        assertThat(JRock.recordRateOf("loud")).isEqualTo(16000);
        assertThat(JRock.recordRateOf(null)).isEqualTo(16000);
    }

    @Test
    @DisplayName("the start and stop clicks are short, not silent, and never clip")
    void theClicksAreSounds() {
        for (boolean start : new boolean[] { true, false }) {
            byte[] pcm = JRock.cueSound(start);
            assertThat(pcm.length).isBetween(2000, 22050 * 2 / 2);   // under half a second
            int loudest = 0;
            for (int i = 0; i + 1 < pcm.length; i += 2) {
                int sample = (short) ((pcm[i] & 0xFF) | (pcm[i + 1] << 8));
                loudest = Math.max(loudest, Math.abs(sample));
            }
            assertThat(loudest).isGreaterThan(1000).isLessThan(Short.MAX_VALUE);
        }
    }
}
