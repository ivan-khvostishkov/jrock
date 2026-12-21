import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** How ffmpeg is told which camera to take a photo with (see JRock.cameraInput). */
class JRockCameraTest {

    @Test
    @DisplayName("on Linux, the default camera is /dev/video0, and a listed one is its device file")
    void linuxCameraInput() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(
                System.getProperty("os.name", "").toLowerCase().contains("linux"));
        assertThat(JRock.cameraInput("")).containsExactly("-f", "v4l2", "-i", "/dev/video0");
        assertThat(JRock.cameraInput("/dev/video2 (USB Camera)"))
                .containsExactly("-f", "v4l2", "-i", "/dev/video2");
    }
}
