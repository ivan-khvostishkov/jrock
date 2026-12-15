import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The most time on air a narration gets with "Speaker on only while narrating": the
 * dropdown's presets are named by their standard, and a typed number is seconds.
 */
class JRockTransmitLimitTest {

    @Test
    @DisplayName("a preset is its standard's seconds; a typed number is seconds; anything else is no limit")
    void readsTheDropdown() {
        assertThat(JRock.transmitLimitOf("No limit")).isZero();
        assertThat(JRock.transmitLimitOf("PMR446, latched PTT - CEPT ERC/DEC(98)25 - 180 s")).isEqualTo(180);
        assertThat(JRock.transmitLimitOf("PMR446, VOX - ETSI EN 303 405 - 180 s")).isEqualTo(180);
        assertThat(JRock.transmitLimitOf("45")).isEqualTo(45);
        assertThat(JRock.transmitLimitOf("90 s")).isEqualTo(90);
        assertThat(JRock.transmitLimitOf("")).isZero();
        assertThat(JRock.transmitLimitOf("forever")).isZero();
        assertThat(JRock.transmitLimitOf(null)).isZero();
    }

    @Test
    @DisplayName("seconds back to the dropdown: the standard's name when one says exactly that")
    void namesTheSeconds() {
        assertThat(JRock.transmitLimitItem(0)).isEqualTo("No limit");
        assertThat(JRock.transmitLimitItem(180)).startsWith("PMR446");
        assertThat(JRock.transmitLimitItem(45)).isEqualTo("45 s");
        assertThat(JRock.transmitLimitOf(JRock.transmitLimitItem(45))).isEqualTo(45);
    }
}
