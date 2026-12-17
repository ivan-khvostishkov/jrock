// BuildJar - deterministic (reproducible) JAR packer for JRock, run with:
//     java BuildJar.java
//
// A plain `jar` invocation is NOT reproducible on JDK 11 (entry timestamps and
// order vary), and `jar --date` only exists on JDK 19+. So this utility repacks
// the compiled classes into a JAR (a JAR is just a ZIP) deterministically:
//   - entries sorted by name
//   - every entry's timestamp fixed to a constant (SOURCE_DATE_EPOCH), written in
//     UTC whatever the machine's time zone is
//   - fixed DEFLATE level, fixed metadata (no volatile fields)
//   - a hand-written manifest (no auto-generated Created-By/Build-Jdk lines)
//
// The result is byte-for-byte identical from the same source on any machine/OS,
// given the same JDK build (which the CI pins). Also emits SHA-256 and MD5
// checksum files, jrock.jar.txt, and a source ZIP.
//
// jrock.jar.txt is the jar's provenance: the jar's checksums, the JDK that built it -
// vendor, exact version, its own "release" file - the fingerprints of its java, javac
// and lib/modules, and who signed those binaries, as this operating system sees it.
// THE CHAIN OF TRUST IS THE JDK. Somebody reproducing the jar downloads that same JDK,
// checks its signature themselves (on Windows: java.exe → Properties → Digital
// Signatures, which also says whether Windows trusts the certificate), unpacks
// jrock-src.zip - which carries JRock.java, this file and jrock.jar.txt - and runs the
// two commands the txt gives. The same SHA-256 coming out is the proof.
//
// The classes are compiled by this file, every run, into a fresh "out" directory - with
// the javac of the JDK running it and exactly the options of COMPILE below. Fresh because
// whatever else is in "out" gets packed: classes left there by an earlier compile of an
// older JRock.java (its anonymous classes are numbered, JRock$1 ... JRock$NN, so another
// revision leaves different ones behind) make a larger jar with another checksum, from
// the very same JDK. And by the JDK running this file, because on a machine with several
// JDKs the "javac" first on the PATH is not always the "java" that runs this.

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class BuildJar {

    private static final String OUT_DIR    = "out";
    private static final String JAR        = "jrock.jar";
    private static final String SRC        = "JRock.java";
    private static final String SRC_ZIP    = "jrock-src.zip";
    // The model price list, packed beside the classes: data, not code (see JRock's
    // "Model prices"). With its line endings as LF whatever the checkout did to them, so
    // a Windows clone builds the same jar.
    private static final String PRICES     = "jrock-model-prices.txt";
    private static final String MAIN_CLASS = "JRock";
    private static final String PROVENANCE = JAR + ".txt";
    // THE PUBLISHED BUILD'S PROVENANCE, as it travels in jrock-src.zip: under a name of its
    // own, so that rebuilding in the unpacked folder - which writes jrock.jar.txt - leaves
    // it standing, and this file then compares the two (see compareWithOriginal).
    private static final String ORIGINAL = JAR + ".original.txt";
    // This file, packed into the source zip so the zip rebuilds itself: where it sits in
    // the repository, or beside JRock.java when run from an unpacked source zip.
    private static final String[] SELF = { ".github/build/BuildJar.java", "BuildJar.java" };
    private static final String COMPILE =
            "javac -encoding UTF-8 --release 11 -g:source,lines,vars -d out JRock.java";

    // Fixed timestamp so output never depends on build time or machine.
    // 2026-01-01T00:00:00Z. (Reproducible-builds convention: SOURCE_DATE_EPOCH.)
    private static final long SOURCE_DATE_EPOCH_MS = 1767225600L * 1000L;

    public static void main(String[] args) throws Exception {
        // UTC, whatever this machine's clock says. A zip entry's date and time are stored
        // in the old DOS format, which has no time zone, and ZipEntry.setTime fills it in
        // as LOCAL time: the same fixed instant became 00:00 on a UTC build server and
        // 01:00 in Berlin, so the same source and the same JDK gave two jars of the same
        // size with different checksums. The published jars are built on UTC runners.
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"));
        Path outDir = Paths.get(OUT_DIR);
        compile(outDir);

        // Collect .class files as forward-slash relative paths, sorted.
        List<Path> classFiles = new ArrayList<>();
        try (var stream = Files.walk(outDir)) {
            stream.filter(p -> p.toString().endsWith(".class"))
                  .forEach(classFiles::add);
        }
        List<String[]> entries = new ArrayList<>(); // {relName, absPath}
        for (Path p : classFiles) {
            String rel = outDir.relativize(p).toString().replace('\\', '/');
            entries.add(new String[] { rel, p.toString() });
        }
        entries.sort(Comparator.comparing(e -> e[0]));
        classCount = entries.size();

        // Hand-written manifest (CRLF-terminated, ends with a blank line).
        String manifest = "Manifest-Version: 1.0\r\n"
                        + "Main-Class: " + MAIN_CLASS + "\r\n"
                        + "\r\n";

        // Build the JAR deterministically.
        buildZip(Paths.get(JAR), () -> {
            List<Object[]> zipEntries = new ArrayList<>(); // {name, bytes}
            zipEntries.add(new Object[] { "META-INF/MANIFEST.MF",
                    manifest.getBytes(java.nio.charset.StandardCharsets.UTF_8) });
            for (String[] e : entries) {
                zipEntries.add(new Object[] { e[0], Files.readAllBytes(Paths.get(e[1])) });
            }
            zipEntries.add(new Object[] { PRICES, pricesLf() });
            return zipEntries;
        });

        byte[] jarBytes = Files.readAllBytes(Paths.get(JAR));
        String sha = hex(MessageDigest.getInstance("SHA-256").digest(jarBytes));
        String md5 = hex(MessageDigest.getInstance("MD5").digest(jarBytes));
        Files.write(Paths.get(JAR + ".sha256"), (sha + "  " + JAR + "\n")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Files.write(Paths.get(JAR + ".md5"), (md5 + "  " + JAR + "\n")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));

        System.out.println("Built " + JAR + " (" + jarBytes.length + " bytes)");
        System.out.println("SHA-256: " + sha);
        System.out.println("MD5:     " + md5);

        // Which JDK made it, and who signed that JDK: on stdout for the build log, and
        // in jrock.jar.txt for the source zip and the artifact.
        String provenance = provenance(jarBytes.length, sha, md5);
        Files.write(Paths.get(PROVENANCE),
                provenance.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        System.out.println();
        System.out.print(provenance);
        System.out.println();
        compareWithOriginal(provenance);

        // Zip the source file too, with what rebuilds it - this file and the jar's
        // provenance - and nothing else. The samples are not in it: they ship loose beside
        // the jar in the build artifact, where the installer and a reader find them, and
        // a copy here would only be a second copy to keep in step.
        Path self = null;
        for (String candidate : SELF) {
            if (Files.isRegularFile(Paths.get(candidate))) { self = Paths.get(candidate); break; }
        }
        final Path selfFile = self;
        buildZip(Paths.get(SRC_ZIP), () -> {
            List<Object[]> zipEntries = new ArrayList<>();
            zipEntries.add(new Object[] { SRC, Files.readAllBytes(Paths.get(SRC)) });
            zipEntries.add(new Object[] { PRICES, pricesLf() });
            if (selfFile != null) {
                zipEntries.add(new Object[] { "BuildJar.java", Files.readAllBytes(selfFile) });
            }
            zipEntries.add(new Object[] { ORIGINAL, Files.readAllBytes(Paths.get(PROVENANCE)) });
            return zipEntries;
        });
        System.out.println("Wrote " + SRC_ZIP + " (" + SRC + ", " + PRICES + ", BuildJar.java, "
                + ORIGINAL + ")");
    }

    private static byte[] pricesLf() throws IOException {
        String text = new String(Files.readAllBytes(Paths.get(PRICES)),
                java.nio.charset.StandardCharsets.UTF_8).replace("\r\n", "\n");
        return text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    // ---- Provenance: jrock.jar.txt ---------------------------------------------------

    private static String provenance(long jarSize, String sha, String md5) {
        String nl = "\n";
        Path home = Paths.get(System.getProperty("java.home"));
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT)
                .startsWith("windows");
        boolean mac = System.getProperty("os.name", "").toLowerCase(Locale.ROOT)
                .startsWith("mac");
        String exe = windows ? ".exe" : "";
        Path javaBin = home.resolve("bin").resolve("java" + exe);
        Path javacBin = home.resolve("bin").resolve("javac" + exe);
        Path modules = home.resolve("lib").resolve("modules");
        String runtime = System.getProperty("java.runtime.version", "");
        String vendorVersion = System.getProperty("java.vendor.version", "");

        StringBuilder t = new StringBuilder();
        t.append("JRock ").append(jrockVersion()).append(" - ").append(JAR).append(nl);
        t.append("Size:    ").append(jarSize).append(" bytes").append(nl);
        t.append("SHA-256: ").append(sha).append(nl);
        t.append("MD5:     ").append(md5).append(nl);
        // What went in, so two of these files can be compared when the checksums differ:
        // another source, or another set of classes, shows here before anything else.
        // The source is hashed with its line endings as LF - as git stores it - so a
        // Windows checkout that turned them into CRLF (which javac does not care about)
        // hashes the same.
        t.append("Source:  ").append(SRC).append(" SHA-256 ").append(sourceSha())
                .append(" (line endings as LF)").append(nl);
        t.append("Prices:  ").append(PRICES).append(" SHA-256 ").append(pricesSha())
                .append(" (line endings as LF)").append(nl);
        t.append("Classes: ").append(classCount).append(" in the jar").append(nl);
        t.append(nl);
        t.append("Built with").append(nl);
        t.append("  Vendor:          ").append(System.getProperty("java.vendor", "")).append(nl);
        if (!vendorVersion.isEmpty()) {
            t.append("  Vendor version:  ").append(vendorVersion).append(nl);
        }
        t.append("  Runtime version: ").append(runtime).append(nl);
        t.append("  VM:              ").append(System.getProperty("java.vm.name", ""))
                .append(" ").append(System.getProperty("java.vm.version", "")).append(nl);
        t.append("  On:              ").append(System.getProperty("os.name", "")).append(" ")
                .append(System.getProperty("os.arch", "")).append(nl);
        String download = downloadPage(vendorVersion, runtime);
        if (download != null) t.append("  Download:        ").append(download).append(nl);
        t.append(nl);

        // The JDK's own description of itself, as its builder wrote it: IMPLEMENTOR,
        // JAVA_RUNTIME_VERSION and SOURCE (the commits it was built from).
        Path release = home.resolve("release");
        if (Files.isRegularFile(release)) {
            t.append("The JDK's release file").append(nl);
            try {
                for (String line : Files.readAllLines(release, java.nio.charset.StandardCharsets.UTF_8)) {
                    if (!line.isBlank()) t.append("  ").append(line).append(nl);
                }
            } catch (IOException ex) {
                t.append("  (unreadable: ").append(ex.getMessage()).append(")").append(nl);
            }
            t.append(nl);
        }

        // Fingerprints of what did the work: the launcher, the compiler's launcher, and
        // lib/modules, where the compiler and the class library themselves live. Per
        // operating system - each platform's JDK is its own download - so compare them
        // with the copy downloaded for the same platform.
        t.append("Fingerprints (SHA-256)").append(nl);
        for (Path p : new Path[] { javaBin, javacBin, modules, release }) {
            t.append("  ").append(sha256Of(p)).append("  ").append(home.relativize(p).toString()
                    .replace('\\', '/')).append(nl);
        }
        t.append(nl);

        // Who signed the binaries, as this operating system checks it.
        t.append("Signature").append(nl);
        if (windows) {
            for (Path p : new Path[] { javaBin, javacBin }) {
                t.append("  ").append(p.getFileName()).append(nl);
                t.append(indent(run(10, "powershell", "-NoProfile", "-NonInteractive", "-Command",
                        "try { $s = Get-AuthenticodeSignature -ErrorAction Stop -LiteralPath '"
                        + p.toString().replace("'", "''") + "' } "
                        + "catch { '(no signature check: ' + $_.Exception.Message + ')'; exit } "
                        + "$c = $s.SignerCertificate; "
                        + "'Status:     ' + $s.Status; "
                        + "'Message:    ' + $s.StatusMessage; "
                        + "if ($c) { "
                        + "'Signer:     ' + $c.Subject; "
                        + "'Issuer:     ' + $c.Issuer; "
                        + "'Thumbprint: ' + $c.Thumbprint + ' (SHA-1)'; "
                        + "'Valid:      ' + $c.NotBefore.ToUniversalTime().ToString('yyyy-MM-dd') + ' to ' + $c.NotAfter.ToUniversalTime().ToString('yyyy-MM-dd') + ' (UTC)' }; "
                        + "if ($s.TimeStamperCertificate) { 'Timestamp:  ' + $s.TimeStamperCertificate.Subject }"), "    "));
            }
            t.append("  Status Valid means Windows trusts the certificate. Check it yourself:").append(nl);
            t.append("  right-click java.exe -> Properties -> Digital Signatures -> Details, or").append(nl);
            t.append("  Get-AuthenticodeSignature <path to java.exe> in PowerShell.").append(nl);
        } else if (mac) {
            for (Path p : new Path[] { javaBin, javacBin }) {
                t.append("  ").append(p.getFileName()).append(nl);
                t.append(indent(filter(run(10, "codesign", "-dvv", p.toString()),
                        "Identifier=", "Authority=", "TeamIdentifier=", "Timestamp="), "    "));
                t.append(indent(run(10, "codesign", "--verify", "--strict", "-v", p.toString()), "    "));
            }
            t.append("  Check it yourself: codesign -dvv <path to bin/java>, and").append(nl);
            t.append("  codesign --verify --strict -v <path to bin/java>.").append(nl);
        } else {
            t.append("  Linux binaries carry no signature of their own. The JDK's download is").append(nl);
            t.append("  signed instead: check the archive against the .sig (GPG) and .sha256.txt").append(nl);
            t.append("  published beside it on the download page above.").append(nl);
        }
        t.append(nl);

        t.append("To build the same jar").append(nl);
        t.append("  1. Download the JDK named above, for your platform, and check its").append(nl);
        t.append("     signature as shown above - the JDK is what this build trusts.").append(nl);
        t.append("  2. Unpack jrock-src.zip and, in that folder, with that JDK's bin/ first").append(nl);
        t.append("     on the PATH, run:").append(nl);
        t.append("       java BuildJar.java").append(nl);
        t.append("     It compiles JRock.java into out/ first, as").append(nl);
        t.append("       ").append(COMPILE).append(nl);
        t.append("     does (run that yourself if you prefer; the result is the same).").append(nl);
        t.append("  3. The SHA-256 and MD5 it prints must be the two above. Unpacked from").append(nl);
        t.append("     jrock-src.zip, this file is there as " + ORIGINAL + ", and the").append(nl);
        t.append("     rebuild compares the two itself: MATCHES, or what differs.").append(nl);
        return t.toString();
    }

    // Compiles JRock.java into a fresh out with the javac of the JDK running this file -
    // the same compiler the javac command is, given the same options (COMPILE). The
    // options are part of the checksum: --release 11 and the -g set decide what javac
    // writes, so a plain "javac -d out" makes another jar.
    private static void compile(Path outDir) throws IOException {
        if (!Files.isRegularFile(Paths.get(SRC))) {
            System.err.println("No " + SRC + " here to build from. Run this in the folder that"
                    + " holds it (the repository, or an unpacked " + SRC_ZIP + ").");
            System.exit(1);
        }
        javax.tools.JavaCompiler javac = javax.tools.ToolProvider.getSystemJavaCompiler();
        if (javac == null) {
            System.err.println("This Java has no compiler (a JRE, not a JDK). Run with a JDK,"
                    + " or compile first: " + COMPILE);
            System.exit(1);
        }
        String[] args = COMPILE.substring("javac ".length()).split(" ");
        if (Files.exists(outDir)) {
            try (var old = Files.walk(outDir)) {
                for (Path p : (Iterable<Path>) old.sorted(Comparator.reverseOrder())::iterator) {
                    Files.delete(p);
                }
            }
        }
        System.out.println("Compiling into a fresh '" + OUT_DIR + "': " + COMPILE);
        Files.createDirectories(outDir);
        int code = javac.run(null, null, null, args);
        if (code != 0 || !Files.exists(outDir.resolve(MAIN_CLASS + ".class"))) {
            System.err.println("Compiling " + SRC + " failed (javac exit code " + code + ").");
            System.exit(1);
        }
    }

    private static int classCount;

    private static String pricesSha() {
        try {
            return hex(MessageDigest.getInstance("SHA-256").digest(pricesLf()));
        } catch (Exception ex) {
            return "(unreadable: " + ex.getMessage() + ")";
        }
    }

    private static String sourceSha() {
        try {
            String text = new String(Files.readAllBytes(Paths.get(SRC)),
                    java.nio.charset.StandardCharsets.UTF_8).replace("\r\n", "\n");
            return hex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            return "(unreadable: " + ex.getMessage() + ")";
        }
    }

    // JRock's VERSION, read out of the source being packed.
    private static String jrockVersion() {
        try {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("String VERSION = \"([^\"]+)\"")
                    .matcher(new String(Files.readAllBytes(Paths.get(SRC)),
                            java.nio.charset.StandardCharsets.UTF_8));
            if (m.find()) return m.group(1);
        } catch (IOException ignored) {
            // no version, then
        }
        return "(version unknown)";
    }

    // The page a Temurin build is downloaded from, by its exact version: Adoptium's
    // GitHub release for it, with every platform's archive, its .sha256.txt and its .sig.
    private static String downloadPage(String vendorVersion, String runtime) {
        if (!vendorVersion.startsWith("Temurin") || runtime.isEmpty()) return null;
        String v = runtime.replaceAll("-LTS$", "");
        int feature = Runtime.version().feature();
        return "https://github.com/adoptium/temurin" + feature + "-binaries/releases/tag/jdk-"
                + v.replace("+", "%2B");
    }

    private static String sha256Of(Path file) {
        if (!Files.isRegularFile(file)) return "(not there)                                                     ";
        try (java.io.InputStream in = Files.newInputStream(file)) {
            MessageDigest d = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[1 << 16];
            for (int n; (n = in.read(buf)) > 0; ) d.update(buf, 0, n);
            return hex(d.digest());
        } catch (Exception ex) {
            return "(unreadable: " + ex.getMessage() + ")";
        }
    }

    // A command's output, stdout and stderr together, or why there is none. Never fails
    // the build: provenance is reported, not required.
    private static String run(int seconds, String... command) {
        try {
            ProcessBuilder b = new ProcessBuilder(command).redirectErrorStream(true);
            // Windows PowerShell 5.1 started from PowerShell 7 (as on GitHub's runners)
            // inherits 7's module path and then cannot load its own Security module, so
            // Get-AuthenticodeSignature is missing. Without the variable it uses its own.
            if (command[0].equals("powershell")) {
                b.environment().keySet().removeIf(k -> k.equalsIgnoreCase("PSModulePath"));
            }
            Process p = b.start();
            p.getOutputStream().close();
            byte[] out = p.getInputStream().readAllBytes();
            if (!p.waitFor(seconds, java.util.concurrent.TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return "(" + command[0] + " did not finish)\n";
            }
            String text = new String(out, java.nio.charset.StandardCharsets.UTF_8)
                    .replace("\r", "");
            return text.endsWith("\n") || text.isEmpty() ? text : text + "\n";
        } catch (Exception ex) {
            return "(" + command[0] + " not available: " + ex.getMessage() + ")\n";
        }
    }

    private static String filter(String text, String... prefixes) {
        StringBuilder kept = new StringBuilder();
        for (String line : text.split("\n")) {
            for (String p : prefixes) {
                if (line.startsWith(p)) { kept.append(line).append("\n"); break; }
            }
        }
        return kept.length() > 0 ? kept.toString() : text;
    }

    private static String indent(String text, String by) {
        StringBuilder out = new StringBuilder();
        for (String line : text.split("\n")) {
            if (!line.isEmpty()) out.append(by).append(line).append("\n");
        }
        return out.toString();
    }

    // Functional supplier of the entries (name -> bytes) to write, in order.
    private interface Entries { List<Object[]> get() throws IOException; }

    // Writes a deterministic ZIP: caller-provided order, fixed timestamps, fixed
    // DEFLATE level. Uses a fixed Deflater so compressed bytes are stable.
    private static void buildZip(Path target, Entries entries) throws IOException {
        FileTime fixed = FileTime.fromMillis(SOURCE_DATE_EPOCH_MS);
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(target))) {
            zos.setLevel(Deflater.BEST_COMPRESSION);   // fixed level
            for (Object[] e : entries.get()) {
                String name = (String) e[0];
                byte[] data = (byte[]) e[1];
                ZipEntry ze = new ZipEntry(name);
                ze.setMethod(ZipEntry.DEFLATED);
                ze.setTime(SOURCE_DATE_EPOCH_MS);
                ze.setCreationTime(fixed);
                ze.setLastModifiedTime(fixed);
                ze.setLastAccessTime(fixed);
                CRC32 crc = new CRC32();
                crc.update(data);
                ze.setCrc(crc.getValue());
                zos.putNextEntry(ze);
                zos.write(data);
                zos.closeEntry();
            }
        }
    }

    // A rebuild in an unpacked jrock-src.zip, next to the published build's provenance:
    // says outright whether the jar is the same, and if not, which of what went into it
    // differs - the source, the classes, the JDK - so nobody has to read two files side
    // by side to find out. Nothing to do in the repository, where there is no original.
    private static void compareWithOriginal(String mine) throws IOException {
        Path original = Paths.get(ORIGINAL);
        if (!Files.isRegularFile(original)) return;
        String theirs = new String(Files.readAllBytes(original),
                java.nio.charset.StandardCharsets.UTF_8);
        String[] keys = { "SHA-256:", "MD5:", "Size:", "Source:", "Prices:", "Classes:",
                "Vendor version:", "Runtime version:" };
        System.out.println("Compared with " + ORIGINAL + " (the published build):");
        boolean same = valueOf(theirs, "SHA-256:").equals(valueOf(mine, "SHA-256:"))
                && !valueOf(mine, "SHA-256:").isEmpty();
        System.out.println(same
                ? "  MATCHES - the same jar, byte for byte."
                : "  DIFFERS - not the same jar. What went into it:");
        for (String key : keys) {
            String a = valueOf(theirs, key), b = valueOf(mine, key);
            if (a.isEmpty() && b.isEmpty()) continue;
            boolean eq = a.equals(b);
            if (same && eq) continue;
            System.out.println("    " + key + (eq ? " same  " + b
                    : " published " + (a.isEmpty() ? "(none)" : a) + ", this build " + b));
        }
        System.out.println();
    }

    // The rest of the first line starting with key, trimmed; "" when there is none.
    private static String valueOf(String text, String key) {
        for (String line : text.split("\\R")) {
            String t = line.trim();
            if (t.startsWith(key)) return t.substring(key.length()).trim();
        }
        return "";
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
