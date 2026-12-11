import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.Locale;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * What the log's <em>Open local file</em> will take as a name, and what greys it out.
 * <p>
 * The whole selection is the name - a path holds spaces, and nothing in running text says
 * where one ends - so this is the rule that decides whether the item is live: what the
 * text looks like, on this machine. Nothing is opened here and no file is touched; whether
 * the name is really there is the click's question, not the menu's.
 */
class JRockLocalFileTest {

    private static final boolean WINDOWS =
            System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");

    @Test
    @DisplayName("a path for this machine is taken whole, quotes and stray spaces aside")
    void takesALocalPath() throws Exception {
        String path = WINDOWS ? "C:\\work\\Quarterly report.docx" : "/work/Quarterly report.docx";

        // Spaces in the name are the reason the whole selection is the name.
        assertThat(localPathIn(path)).isEqualTo(path);
        // A selection dragged over the line takes the newline after it, and often a
        // space or two; a path quoted in the text is still that path.
        assertThat(localPathIn("  " + path + "\n")).isEqualTo(path);
        assertThat(localPathIn("\"" + path + "\"")).isEqualTo(path);

        // A folder is a name like any other: the click opens the file manager at it.
        String folder = WINDOWS ? "C:\\work" : "/work";
        assertThat(localPathIn(folder)).isEqualTo(folder);

        if (WINDOWS) {
            // Forward slashes are a Windows path too, and so is a UNC share.
            assertThat(localPathIn("C:/work/report.docx")).isEqualTo("C:/work/report.docx");
            assertThat(localPathIn("\\\\nas\\share\\report.docx"))
                    .isEqualTo("\\\\nas\\share\\report.docx");
        }
    }

    @Test
    @DisplayName("anything that is not a local name greys the item out")
    void refusesWhatIsNotALocalPath() throws Exception {
        assertThat(localPathIn(null)).isNull();
        assertThat(localPathIn("")).isNull();
        assertThat(localPathIn("   \n  ")).isNull();

        // An address is the other menu item's business.
        assertThat(localPathIn("https://example.org/a/report.docx")).isNull();
        assertThat(localPathIn("file:///C:/work/report.docx")).isNull();

        // A relative name says nothing about where it is relative to.
        assertThat(localPathIn("report.docx")).isNull();
        assertThat(localPathIn("includes/report.docx")).isNull();

        // More than one line is never one name, however it was selected.
        assertThat(localPathIn((WINDOWS ? "C:\\a.txt\nC:\\b.txt" : "/a.txt\n/b.txt"))).isNull();

        // A path for the OTHER kind of machine: the item says "local", and means it.
        assertThat(localPathIn(WINDOWS ? "/usr/share/report.docx" : "C:\\work\\report.docx"))
                .isNull();

        if (WINDOWS) {
            // Characters no name on Windows can hold, and a second colon.
            assertThat(localPathIn("C:\\work\\*.docx")).isNull();
            assertThat(localPathIn("C:\\work\\re|port.docx")).isNull();
            assertThat(localPathIn("C:\\work\\C:\\report.docx")).isNull();
            // A sentence that merely starts with a drive is not a path either: the
            // quotation marks inside it are not name characters.
            assertThat(localPathIn("C:\\work said \"no\"")).isNull();
        }
    }

    @Test
    @DisplayName("a name the log wrote _'like this'_ is that name, its quote and all")
    void takesANameAsTheLogWritesIt() throws Exception {
        String path = WINDOWS ? "C:\\work\\Ivan's report.docx" : "/work/Ivan's report.docx";
        java.nio.file.Path file = java.nio.file.Paths.get(path);

        // Written in single quotes a shell takes as they are, the quote in the name as
        // '\'' the way a shell wants it, and between underscores.
        String shown = (String) call("shown", java.nio.file.Path.class, file);
        assertThat(shown).isEqualTo("_'" + path.replace("'", "'\\''") + "'_");
        assertThat(call("unshown", String.class, shown)).isEqualTo(path);

        // Taken back whole, with the underscores or without them - Select previous
        // file / URL selects the quoted part alone.
        assertThat(localPathIn(shown)).isEqualTo(path);
        assertThat(localPathIn(shown.substring(1, shown.length() - 1))).isEqualTo(path);

        // An address: a quote in it is %27, which is the same address.
        String address = (String) call("shown", java.net.URI.class,
                java.net.URI.create("https://example.org/it's"));
        assertThat(address).isEqualTo("_'https://example.org/it%27s'_");
    }

    @Test
    @DisplayName("a __JRock/ name the log wrote is opened from the working directory")
    void takesAJRockNameFromTheWorkingDirectory() throws Exception {
        java.lang.reflect.Field wd = JRock.class.getDeclaredField("workingDir");
        wd.setAccessible(true);
        java.nio.file.Path before = (java.nio.file.Path) wd.get(null);
        java.nio.file.Path here = java.nio.file.Files.createTempDirectory("jrock-shown");
        try {
            wd.set(null, here);
            assertThat(localPathIn("'__JRock/includes/IMG_4002.png'"))
                    .isEqualTo(here.resolve("__JRock").resolve("includes")
                            .resolve("IMG_4002.png").toAbsolutePath().toString());
        } finally {
            wd.set(null, before);
        }
    }

    private static Object call(String name, Class<?> type, Object arg) throws Exception {
        Method m = JRock.class.getDeclaredMethod(name, type);
        m.setAccessible(true);
        return m.invoke(null, arg);
    }

    private static String localPathIn(String selection) throws Exception {
        Method m = JRock.class.getDeclaredMethod("localPathIn", String.class);
        m.setAccessible(true);
        return (String) m.invoke(null, selection);
    }
}
