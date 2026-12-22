import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@code --cli} as a shell sees it: silent until ready, then the log's own headers, in
 * demo mode so nothing leaves the machine. Run as a process of its own, as it is run.
 */
class JRockCliTest {

    @TempDir
    Path dir;

    @Test
    @DisplayName("--cli says nothing until ready, then speaks in the log's headers")
    void talksInTheLogsHeaders() throws Exception {
        Files.createDirectories(dir.resolve("__JRock"));
        Files.write(dir.resolve("__JRock/jrock-config.txt"),
                "demo-mode=true\n".getBytes(StandardCharsets.UTF_8));

        String out = run("--cli", "--working-dir", dir.toString(),
                "Hello there\nWhat is 2 + 2?\n\n");
        String[] lines = out.split("\n", -1);

        // Not a word of the session report: the first line is the operator's header.
        assertThat(lines[0]).isEqualTo("[HUMAN OPERATOR]");
        assertThat(out).doesNotContain("Working directory").doesNotContain("Ready.")
                .doesNotContain("Ask, and press Enter");
        // Header, empty line, the (piped, so unechoed) request's line, then an empty
        // line, the assistant's header and an empty line before the answer.
        assertThat(lines[1]).isEmpty();
        assertThat(lines[2]).isEmpty();
        assertThat(lines[3]).isEqualTo("[OPERATOR'S ASSISTANT]");
        assertThat(lines[4]).isEmpty();
        assertThat(lines[5]).isNotEmpty();
        // Two requests, two answers, and the operator's header after each, an empty
        // line before it.
        assertThat(count(out, "[OPERATOR'S ASSISTANT]\n\n")).isEqualTo(2);
        assertThat(count(out, "\n\n[HUMAN OPERATOR]\n\n")).isEqualTo(2);
        // The report is in the log, where it belongs.
        String log = new String(Files.readAllBytes(dir.resolve("__JRock/jrock-log.txt")),
                StandardCharsets.UTF_8);
        assertThat(log).contains("Working directory").contains("Ready.");
    }

    @Test
    @DisplayName("--cli with a request prints the answer alone, for a script")
    void answersAloneForAScript() throws Exception {
        Files.createDirectories(dir.resolve("__JRock"));
        Files.write(dir.resolve("__JRock/jrock-config.txt"),
                "demo-mode=true\n".getBytes(StandardCharsets.UTF_8));
        String out = run("--cli", "Hi", "--working-dir", dir.toString(), "");
        assertThat(out).doesNotContain("[HUMAN OPERATOR]").doesNotContain("[OPERATOR'S ASSISTANT]")
                .doesNotContain("Ready.");
        assertThat(out.trim()).isNotEmpty();
    }

    private static String run(String a, String b, String c, String stdin) throws Exception {
        return run(new String[] {a, b, c}, stdin);
    }

    private static String run(String a, String b, String c, String d, String stdin)
            throws Exception {
        return run(new String[] {a, b, c, d}, stdin);
    }

    private static String run(String[] args, String stdin) throws Exception {
        Path classes = Path.of(JRock.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        java.util.List<String> cmd = new java.util.ArrayList<>();
        cmd.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        cmd.add("-Dfile.encoding=UTF-8");
        cmd.add("-cp");
        cmd.add(classes.toString());
        cmd.add("JRock");
        cmd.addAll(java.util.Arrays.asList(args));
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.environment().remove("JAVA_TOOL_OPTIONS");
        pb.environment().remove("_JAVA_OPTIONS");
        pb.redirectErrorStream(false);
        Process p = pb.start();
        p.getOutputStream().write(stdin.getBytes(StandardCharsets.UTF_8));
        p.getOutputStream().close();
        byte[] bytes = p.getInputStream().readAllBytes();
        assertThat(p.waitFor(60, TimeUnit.SECONDS)).describedAs("--cli ended").isTrue();
        return new String(bytes, StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static int count(String s, String what) {
        int n = 0;
        for (int i = s.indexOf(what); i >= 0; i = s.indexOf(what, i + 1)) n++;
        return n;
    }
}
