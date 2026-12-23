import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * pandoc, the outside tool behind the DOCX engine, the HTML export and "Copy selected TeX
 * math as MathML": what JRock does with its output, always, and pandoc itself where it is
 * installed (the tests that need it are skipped where it is not).
 */
class JRockPandocTest {

    @TempDir
    Path dir;

    @Test
    @DisplayName("MathML for InDesign: no <semantics>, no <annotation>, the namespace on")
    void cleansPandocsMathMl() {
        String html = "<p>x <math display=\"inline\"><semantics><mrow><mi>a</mi></mrow>"
                + "<annotation encoding=\"application/x-tex\">a</annotation></semantics></math>"
                + " and <math display=\"block\" xmlns=\"http://www.w3.org/1998/Math/MathML\">"
                + "<semantics><mi>b</mi><annotation encoding=\"application/x-tex\">b</annotation>"
                + "</semantics></math></p>";
        assertThat(JRock.mathMlOf(html)).isEqualTo(
                "<math xmlns=\"http://www.w3.org/1998/Math/MathML\" display=\"inline\"><mrow><mi>a</mi></mrow></math>\n"
                + "<math display=\"block\" xmlns=\"http://www.w3.org/1998/Math/MathML\"><mi>b</mi></math>");
        assertThat(JRock.mathMlOf("<p>no maths</p>")).isEmpty();
    }

    @Test
    @DisplayName("pandoc reads \\( \\), \\[ \\] and $ $ as maths: MathML out, Word equations in a DOCX")
    void turnsTexMathIntoMathMlAndWordEquations() throws Exception {
        assumeTrue(JRock.pandocPath() != null, "pandoc is not on PATH");
        String tex = "Roots \\(x = \\frac{-b}{2a}\\), and \\[E = mc^2\\] and $a^2$.";
        String html = new String(JRock.runPandoc(Arrays.asList("-f", JRock.PANDOC_MARKDOWN,
                "-t", "html", "--mathml"), tex.getBytes(StandardCharsets.UTF_8), dir),
                StandardCharsets.UTF_8);
        String mathMl = JRock.mathMlOf(html);
        assertThat(mathMl.split("</math>", -1).length - 1).isEqualTo(3);
        assertThat(mathMl).contains("<mfrac>").doesNotContain("semantics").doesNotContain("annotation");

        Path docx = dir.resolve("maths.docx");
        JRock.runPandoc(Arrays.asList("-f", JRock.PANDOC_MARKDOWN, "-t", "docx", "-o",
                docx.toString()), tex.getBytes(StandardCharsets.UTF_8), dir);
        String body;
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(docx.toFile())) {
            body = new String(zip.getInputStream(zip.getEntry("word/document.xml")).readAllBytes(),
                    StandardCharsets.UTF_8);
        }
        assertThat(body.split("<m:oMath\\b", -1).length - 1).isEqualTo(3);
        assertThat(Files.size(docx)).isGreaterThan(0);
    }
}
