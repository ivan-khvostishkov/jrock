import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Includes a HEIC photo, which JRock turns into a JPEG with ImageMagick, and checks the
 * picture that comes back.
 * <p>
 * Like the PDF test, this one runs an external program: ImageMagick with a HEIC decoder
 * has to be on PATH (the workflow installs it). The photo is {@code red-blue.heic}, a
 * 64 x 48 picture, red on its left half and blue on its right - so what is measured is
 * not only that a JPEG came out, but that it is this picture, the right way round.
 *
 * @see JRockGuiFixture for how the application is started and stopped
 */
class JRockHeicIncludeTest extends JRockGuiFixture {

    private static final String HEIC_FILTER = "HEIC photos, as JPEG by ImageMagick (*.heic, *.heif)";

    private static final long CONVERSION_TIMEOUT_SECONDS = 60;

    @Test
    @DisplayName("a HEIC photo is converted from its copy into a JPEG and included as @img")
    void convertsAHeicPhotoToAJpegAndIncludesIt() throws Exception {
        awaitReadyCount(1);
        field("includeMarkdownRefs").set(null, false);

        Path photo = Files.createDirectories(workingDirectory().resolve("phone"))
                .resolve("IMG_0001.HEIC");
        try (InputStream in = JRockHeicIncludeTest.class.getResourceAsStream("/red-blue.heic")) {
            assertThat(in).describedAs("the red-blue.heic test resource").isNotNull();
            Files.copy(in, photo);
        }

        chooseInTheIncludeDialog(HEIC_FILTER, true, photo);
        awaitLogLine("Included @img ", CONVERSION_TIMEOUT_SECONDS);

        // 1. Copied first, and ImageMagick given the copy.
        Path includes = workingDirectory().resolve("__JRock").resolve("includes");
        Path copy = includes.resolve("IMG_0001.HEIC");
        assertThat(copy).describedAs("the photo's copy").exists();
        String magickLine = logLines().get(lineStartingWith(logLines(),
                "Converting HEIC with ImageMagick: "));
        assertThat(magickLine).describedAs("the logged ImageMagick command line")
                .contains(copy + "[0]")
                .doesNotContain(photo.toString());

        // 2. The JPEG is the picture: its size, red on the left and blue on the right.
        Path jpeg = includes.resolve("IMG_0001.HEIC.magick.jpg");
        BufferedImage image = ImageIO.read(jpeg.toFile());
        assertThat(image).describedAs("decoded " + jpeg.getFileName()).isNotNull();
        assertThat(image.getWidth()).isEqualTo(64);
        assertThat(image.getHeight()).isEqualTo(48);
        assertThat(reddish(image.getRGB(8, 24))).describedAs("left half red").isTrue();
        assertThat(reddish(image.getRGB(56, 24))).describedAs("right half not red").isFalse();

        // 3. Included as a picture, from that JPEG.
        assertThat(logPane().text()).describedAs("the log pane's text")
                .contains("Image: 64 x 48")
                .contains("from _'__JRock/includes/IMG_0001.HEIC.magick.jpg'_");
        assertThat(countOccurrences(promptArea().text(), "@img "))
                .describedAs("@img tokens in the prompt").isEqualTo(1);
    }

    private static boolean reddish(int rgb) {
        int r = (rgb >> 16) & 0xff, b = rgb & 0xff;
        return r > 150 && b < 100;
    }
}
