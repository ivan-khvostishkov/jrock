import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * One version number for the program and the web page: JRock.java's VERSION, the page's
 * WEB_VERSION, its header and title, and the service worker's VERSION - which is also
 * what makes a new release reach an installed web app.
 */
class JRockWebVersionTest {

    // The tests run in tests/target, so the repository is two levels up - or one, or
    // here, depending on where they were started from.
    private static Path repo(String path) {
        for (String up : new String[] { "", "..", "../.." }) {
            Path candidate = Paths.get(up.isEmpty() ? "." : up).resolve(path);
            if (Files.exists(candidate)) return candidate;
        }
        return Paths.get(path);
    }

    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(repo(path)), StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("the page, its header, its title and sw.js carry jrock.jar's version")
    void oneVersionEverywhere() throws Exception {
        Matcher m = Pattern.compile("private static final String VERSION = \"([^\"]+)\"")
                .matcher(read("JRock.java"));
        assertThat(m.find()).isTrue();
        String version = m.group(1);
        String page = read("jrock-web/index.html");
        assertThat(page).contains("var WEB_VERSION = \"" + version + "\";");
        assertThat(page).contains("<span class=\"version\" id=\"webVersion\">v" + version + "</span>");
        assertThat(page).contains("<title>JRock " + version + " in the browser</title>");
        assertThat(read("jrock-web/sw.js")).contains("const VERSION = \"" + version + "\";");
    }
}
