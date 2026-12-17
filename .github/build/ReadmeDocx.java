import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.swing.JFrame;

/**
 * The README as a DOCX, written by JRock.
 *
 * <p>Run after the JAR, with it on the class path, from the repository root:
 *
 * <pre>
 *     java -cp jrock.jar .github/build/ReadmeDocx.java README.md JRock-README.docx
 * </pre>
 *
 * <p>WHY JROCK WRITES IT. JRock already turns Markdown into a DOCX - it is how an answer
 * leaves the window on its way to being typeset, and the reason that export is DOCX and
 * not RTF is the one that applies here: it carries NAMED PARAGRAPH STYLES a layout
 * application maps onto its own. The document comes out with Word's own {@code Heading
 * 1..6}, {@code Normal}, {@code Code}, {@code Quote} and {@code Hyperlink}, in Calibri
 * and Consolas - two fonts every Windows 10 machine has, so InDesign finds them instead
 * of asking. Placing this in a primary text frame and mapping five style names is then
 * the whole of the import.
 *
 * <p>So there is no pandoc here, no LaTeX, nothing to install and no second Markdown
 * dialect to keep in step with the first. The program documents itself, and the step that
 * builds the document is a check on the exporter every bit as much as the screenshots are
 * a check on the window.
 *
 * <p>WHAT IS DROPPED. The table of contents between the README's {@code <!-- toc:start
 * -->} and {@code <!-- toc:end -->} markers: a layout application generates its own from
 * the heading styles, with its own page numbers, and an imported one would be a list of
 * dead anchors in front of it. Nothing else is touched - the Markdown that goes in is the
 * README as it stands.
 *
 * <p>HOW THE DIAGRAMS GET IN. The README's seven diagrams are {@code ```mermaid} blocks,
 * which GitHub renders itself and a word processor cannot: left alone they would arrive as
 * eighteen lines of {@code sequenceDiagram} in Consolas, which is source code where a
 * picture belongs. So each one is rendered to a PNG first, by
 * <a href="https://github.com/mermaid-js/mermaid-cli">mermaid-cli</a> through {@code npx} -
 * the one cross-platform renderer there is, being the reference implementation itself
 * driving a headless browser - and the block is replaced by a reference to the picture, so
 * the rest of this program attaches it exactly as it attaches a screenshot.
 *
 * <p>It is the only outside tool in this build, it is asked for by {@code npx} rather than
 * installed, and <b>nothing stops if it is missing</b>: the blocks stay as they are, the
 * document says so, and the DOCX is still written. The browser is the one already on the
 * machine where there is one - {@code JROCK_CHROMIUM}, or Edge or Chrome where they live -
 * so a second Chromium is not downloaded to draw seven pictures.
 *
 * <p>HOW THE PICTURES GET IN. The exporter places a {@code ![...](<target>)} when the
 * target names one of the session's includes, so every image the README refers to is
 * attached first, through the same {@code automationInclude} call a flow uses. The
 * working directory is the repository root, which is what makes {@code images/x.png}
 * resolve; processed copies are turned off for this session, so an include points at the
 * file in {@code images/} rather than at a copy of it.
 */
public final class ReadmeDocx {

    /** The TOC markers in the README, and everything between them, including them. */
    private static final Pattern TOC = Pattern.compile(
            "<!--\\s*toc:start\\s*-->.*?<!--\\s*toc:end\\s*-->\\s*", Pattern.DOTALL);

    /** A fenced mermaid diagram, and the diagram source inside it. */
    private static final Pattern MERMAID = Pattern.compile(
            "^```mermaid[ \\t]*\\r?\\n(.*?)\\r?\\n```[ \\t]*$",
            Pattern.DOTALL | Pattern.MULTILINE);

    /** Where a Chromium might be, for mermaid-cli to draw in. */
    private static final String[] CHROMIUM = {
        "C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe",
        "C:\\Program Files\\Microsoft\\Edge\\Application\\msedge.exe",
        "C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe",
        "C:\\Program Files (x86)\\Google\\Chrome\\Application\\chrome.exe",
        "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome",
        "/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge",
        "/usr/bin/google-chrome", "/usr/bin/chromium", "/usr/bin/chromium-browser",
    };

    /** An image reference, for finding what has to be attached before the export. */
    private static final Pattern IMAGE = Pattern.compile(
            "!\\[[^\\]\\n]*\\]\\((<[^>\\n]+>|[^)\\s]+)\\)");

    /**
     * The same, written as HTML - which is how a picture is given a width on GitHub, and
     * so how the README's two iPhone pictures are written. The exporter reads these as
     * references too, and a reference to a file that was never attached places nothing.
     */
    private static final Pattern HTML_IMAGE = Pattern.compile("(?is)<img\\s[^>]*>");
    private static final Pattern HTML_SRC = Pattern.compile(
            "(?is)\\bsrc\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s\"'>]+))");

    public static void main(String[] args) throws Exception {
        Path readme = Paths.get(args.length > 0 ? args[0] : "README.md").toAbsolutePath();
        Path target = Paths.get(args.length > 1 ? args[1] : "JRock-README.docx").toAbsolutePath();
        Path repo = readme.getParent();

        String markdown = new String(Files.readAllBytes(readme), StandardCharsets.UTF_8);
        String withoutToc = TOC.matcher(markdown).replaceAll("");
        if (withoutToc.length() == markdown.length()) {
            System.out.println("no <!-- toc:start --> ... <!-- toc:end --> block found: "
                    + "exporting the README as it stands");
        }

        // THE FOLDER FIRST, because the diagrams are drawn into it before anything is
        // read out of the Markdown: a rendered diagram is a picture reference like any
        // other by the time the references are counted.
        Path root = Files.createTempDirectory("jrock-readme-docx");
        String text = diagramsAsPictures(withoutToc, root);

        // A FOLDER OF ITS OWN, and not the repository root - which is the obvious place
        // and the wrong one. JRock works in a folder and keeps its settings in it, so
        // running this at a desk would write a __JRock/ into the checkout and overwrite
        // the endpoint, the model and the settings of whoever works in that folder. So
        // the pictures the README refers to are copied into a throwaway folder under the
        // same relative names and JRock is pointed at that, which is also what makes
        // "images/x.png" resolve (see refTargetHash in JRock.java).
        List<String> references = imagesIn(text);
        int copied = 0;
        for (String reference : references) {
            Path from = repo.resolve(reference);
            if (!Files.isRegularFile(from)) continue;
            Path to = root.resolve(reference);
            Files.createDirectories(to.getParent());
            Files.copy(from, to);
            copied++;
        }
        System.out.println("working in " + root + " with " + copied + " of "
                + references.size() + " referenced picture(s)");

        // The settings this one session wants, written before JRock reads them: no
        // processed copies, so an include is the picture itself and the README's own
        // reference to it resolves. No endpoint and no key, because nothing here sends
        // anything - JRock says so and skips the model list, so this step needs no
        // credential and reaches no network.
        Path settings = root.resolve("__JRock");
        Files.createDirectories(settings);
        Files.write(settings.resolve("jrock-config.txt"),
                ("' Written by .github/build/ReadmeDocx.java for one export.\n\n"
                 + "include-processed-copies$\nfalse\n\n")
                        .getBytes(StandardCharsets.UTF_8));

        JRock.main(new String[] { "--working-dir", root.toString() });
        String notReady = JRock.automationAwaitReady(120_000);
        JFrame window = JRock.automationWindow();
        if (window == null) {
            System.out.println("no window: " + notReady);
            System.exit(1);
        }
        String problem = JRock.automationBegin("readme-docx");
        if (problem != null) {
            System.out.println("could not drive JRock: " + problem);
            System.exit(1);
        }

        int attached = 0;
        for (String reference : references) {
            Path file = root.resolve(reference);
            if (!Files.isRegularFile(file)) {
                System.out.println("no file for " + reference + ": the reference stays in "
                        + "the text and no picture is placed");
                continue;
            }
            String refused = JRock.automationInclude(file);
            if (refused != null) System.out.println(reference + ": " + refused);
            else attached++;
        }
        System.out.println("attached " + attached + " picture(s)");

        // The whole README into the prompt, and then out as a document. The prompt is
        // JRock's own sheet of paper for exactly this: text put there is text the window
        // is showing, which is the rule the export follows (see automationExportPromptDocx).
        String rejected = JRock.automationSetPrompt(text);
        if (rejected != null) {
            System.out.println("could not set the prompt: " + rejected);
            System.exit(1);
        }
        String failure = JRock.automationExportPromptDocx(target.toString());
        if (failure != null) {
            System.out.println("could not export: " + failure);
            System.exit(1);
        }
        System.out.println("wrote " + target + "  "
                + Files.size(target) + " bytes, from " + text.length()
                + " characters of Markdown");

        if (args.length > 2) chapters(text, Paths.get(args[2]).toAbsolutePath());

        // THE WORKING FOLDER GOES. It holds a copy of every picture the document places
        // and the diagrams drawn for it, which is megabytes a run - and this tool is run
        // over and over while a book is being set, so the copies add up under %TEMP%
        // where nobody thinks to look for them.
        deleteTree(root);
        System.exit(0);
    }

    /**
     * Deletes a tree, best effort, saying so when it cannot: scratch left behind
     * silently is a disk filling up for no reason anybody can find.
     */
    private static void deleteTree(Path folder) {
        if (folder == null || !Files.exists(folder)) return;
        try (java.util.stream.Stream<Path> tree = Files.walk(folder)) {
            for (Path each : tree.sorted(java.util.Comparator.reverseOrder())
                    .collect(java.util.stream.Collectors.toList())) {
                try {
                    Files.deleteIfExists(each);
                } catch (IOException held) {
                    // Something still has it open; the rest of the tree still goes.
                }
            }
        } catch (IOException unreadable) {
            System.out.println("could not clean up " + folder + ": " + unreadable);
        }
        if (Files.exists(folder)) {
            System.out.println("left " + folder + " behind, to delete by hand");
        }
    }

    /**
     * Every {@code ```mermaid} block rendered to a PNG under the session folder, and the
     * Markdown with each block replaced by a reference to its picture. The blocks are left
     * exactly as they are when there is no renderer to be had - a document with seven
     * diagrams as source in it is worth more than no document.
     */
    private static String diagramsAsPictures(String markdown, Path root) throws Exception {
        List<String> sources = new ArrayList<>();
        Matcher blocks = MERMAID.matcher(markdown);
        while (blocks.find()) sources.add(blocks.group(1));
        if (sources.isEmpty()) return markdown;

        // ONE FILE OF NOTHING BUT DIAGRAMS, and not the README itself, although mermaid-cli
        // will happily take a Markdown file and hand back a rewritten one. What comes back
        // then is 400 kB of somebody else's idea of this document, and the substitution
        // here is three lines. So it gets the seven blocks, and this program keeps the text.
        Path folder = root.resolve("images").resolve("diagrams");
        Files.createDirectories(folder);
        StringBuilder together = new StringBuilder();
        for (String source : sources) {
            together.append("```mermaid\n").append(source).append("\n```\n\n");
        }
        Path input = folder.resolve("diagrams.md");
        Files.write(input, together.toString().getBytes(StandardCharsets.UTF_8));

        List<String> command = new ArrayList<>();
        boolean windows = System.getProperty("os.name", "").toLowerCase().contains("win");
        if (windows) command.addAll(Arrays.asList("cmd.exe", "/c"));
        // The binary named rather than guessed at: npx will work out that this package's
        // one command is mmdc, and then not work it out on the machine where the cache is
        // cold or the package grows a second binary. --package says which, and the pinned
        // major says which mermaid - a diagram that renders today renders the same in a
        // year, which is the whole point of pinning a tool nobody here maintains.
        command.addAll(Arrays.asList("npx", "--yes",
                "--package=@mermaid-js/mermaid-cli@12", "mmdc",
                "--input", input.toString(),
                "--output", folder.resolve("diagram.md").toString(),
                "--outputFormat", "png",
                "--backgroundColor", "white",
                // Twice the size, which is what makes the type in them readable on paper:
                // a diagram placed at its physical size on A4 is small, and a 1x PNG of it
                // is the one picture in the document that looks worse than the screenshots.
                "--scale", "2"));

        String browser = chromium();
        ProcessBuilder running = new ProcessBuilder(command);
        if (browser != null) {
            // The Chromium that is here already, named in a file of puppeteer's own, and
            // the download of another one turned off in the same breath.
            Path configuration = folder.resolve("puppeteer.json");
            // protocolTimeout, because puppeteer's own is three minutes per command and
            // a screenshot of a large diagram on a busy machine can take longer than
            // that - which failed one run of thirteen diagrams here and left the
            // document with its blocks as source. Ten minutes, the same as the cap on
            // the whole process below, so one hang cannot outlive the step.
            Files.write(configuration, ("{\"executablePath\":"
                    + quoted(browser) + ",\"protocolTimeout\":600000"
                    + ",\"args\":[\"--no-sandbox\"]}")
                            .getBytes(StandardCharsets.UTF_8));
            command.addAll(Arrays.asList("--puppeteerConfigFile", configuration.toString()));
            running.environment().put("PUPPETEER_SKIP_DOWNLOAD", "true");
            running.environment().put("PUPPETEER_SKIP_CHROMIUM_DOWNLOAD", "true");
            System.out.println("drawing " + sources.size() + " diagram(s) in " + browser);
        } else {
            System.out.println("drawing " + sources.size() + " diagram(s) in whichever "
                    + "browser npx brings: no Chromium found on this machine");
        }
        running.command(command);
        running.redirectErrorStream(true);
        Path report = folder.resolve("mermaid-cli.log");
        running.redirectOutput(report.toFile());

        Process rendering = running.start();
        // Ten minutes, because the first run on a machine fetches mermaid-cli itself.
        if (!rendering.waitFor(10, TimeUnit.MINUTES)) {
            rendering.destroy();
            return left(markdown, "mermaid-cli did not finish in ten minutes", report);
        }
        if (rendering.exitValue() != 0) {
            return left(markdown, "mermaid-cli exited with " + rendering.exitValue(), report);
        }

        // Named by mermaid-cli after the output file, one per block, in the order they
        // were written. A missing one is a diagram that stays as it is; the rest go in.
        StringBuilder done = new StringBuilder();
        Matcher each = MERMAID.matcher(markdown);
        int number = 0, drawn = 0;
        while (each.find()) {
            number++;
            String name = "diagram-" + number + ".png";
            String replacement;
            if (Files.isRegularFile(folder.resolve(name))) {
                replacement = "![" + caption(markdown, each.start(), number)
                        + "](images/diagrams/" + name + ")";
                drawn++;
            } else {
                replacement = each.group();                 // the block, as it was
            }
            each.appendReplacement(done, Matcher.quoteReplacement(replacement));
        }
        each.appendTail(done);
        System.out.println("drew " + drawn + " of " + number + " diagram(s); mermaid-cli "
                + "said what it said in " + report);
        return done.toString();
    }

    /** What a diagram is called in the document: its number, and the section it is in. */
    private static String caption(String markdown, int at, int number) {
        String before = markdown.substring(0, at);
        Matcher headings = Pattern.compile("(?m)^#{1,4} (.+)$").matcher(before);
        String last = null;
        while (headings.find()) last = headings.group(1).trim();
        String name = "Diagram " + number;
        return last == null ? name : name + ": " + last.replace("]", "").replace("[", "");
    }

    /** The message, and the Markdown with its diagrams still in it as source. */
    private static String left(String markdown, String why, Path report) {
        System.out.println(why + ": the diagrams stay in the document as mermaid source. "
                + "What it said is in " + report);
        return markdown;
    }

    /** The first Chromium this machine has, or null to let npx bring its own. */
    private static String chromium() {
        String told = System.getenv("JROCK_CHROMIUM");
        if (told != null && !told.isBlank() && Files.isExecutable(Paths.get(told))) {
            return told;
        }
        for (String candidate : CHROMIUM) {
            if (Files.isExecutable(Paths.get(candidate))) return candidate;
        }
        return null;
    }

    /** One JSON string, which on Windows means the backslashes doubled. */
    private static String quoted(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    /**
     * The same document again, one DOCX per chapter, for a book of linked documents -
     * which is how a long manual is actually laid out: InDesign's Book panel takes one
     * document per chapter, numbers them itself, and builds one table of contents and
     * one index across the lot. A single 300-page DOCX is one story thread nobody can
     * work on in parallel; thirty-seven are thirty-seven jobs, and InCopy can have an
     * editor in one while the rest are being typeset.
     *
     * <p>A chapter is a level-two heading and everything under it, and the file is named
     * for the section mark the text uses: {@code 14-settings-files.docx} is what
     * <b>§14</b> in a sentence points at, in the README on the web and on paper alike.
     * What comes before the first chapter - the title, the sentence under it, the first
     * picture - is {@code 00-}, the front matter.
     *
     * <p>Every heading moves up one level on the way in, because a chapter of its own is
     * a document of its own: the chapter title becomes {@code Heading 1} and the sections
     * in it {@code Heading 2}, so each file reads from its own top rather than starting
     * at the second level of a document that is not there.
     */
    private static void chapters(String markdown, Path folder) throws Exception {
        List<String> lines = Arrays.asList(markdown.split("\n", -1));
        List<int[]> spans = new ArrayList<>();      // first line, last line
        List<String> titles = new ArrayList<>();
        boolean fenced = false;
        int from = 0;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.startsWith("```")) fenced = !fenced;
            if (fenced || !line.startsWith("## ") || line.startsWith("## Contents")) continue;
            spans.add(new int[] { from, i - 1 });
            from = i;
        }
        spans.add(new int[] { from, lines.size() - 1 });

        // The heading that opens each span names its file, and "" is the front matter,
        // which opens with the document's own H1 instead.
        for (int[] span : spans) {
            String first = lines.get(span[0]);
            titles.add(first.startsWith("## ") ? first.substring(3).trim() : "");
        }

        Files.createDirectories(folder);
        int written = 0;
        for (int c = 0; c < spans.size(); c++) {
            int[] span = spans.get(c);
            // The number is the chapter's place in the document and not how many have
            // been written: a chapter that fails must not renumber the ones after it,
            // because the section marks in the text are counted the same way.
            int number = c;
            StringBuilder chapter = new StringBuilder();
            boolean inside = false;
            for (int i = span[0]; i <= span[1]; i++) {
                String line = lines.get(i);
                if (line.startsWith("```")) inside = !inside;
                // Up one level, outside code - where a line beginning with # is a
                // comment in a shell script and nothing to do with a heading.
                if (!inside && line.startsWith("##")) line = line.substring(1);
                chapter.append(line).append('\n');
            }
            String name = String.format("%02d-%s.docx", number,
                    titles.get(c).isEmpty() ? "front-matter" : anchorOf(titles.get(c)));
            Path file = folder.resolve(name);
            String rejected = JRock.automationSetPrompt(chapter.toString());
            if (rejected != null) {
                System.out.println(name + ": " + rejected);
                continue;
            }
            String failure = JRock.automationExportPromptDocx(file.toString());
            if (failure != null) {
                System.out.println(name + ": " + failure);
                continue;
            }
            written++;
            System.out.println(String.format("  %-52s %7d bytes", name, Files.size(file)));
        }
        // The front matter is not a chapter and is not counted as one: the numbers
        // here are the section marks the README's own text uses, and §01 is the first
        // chapter rather than the title page.
        System.out.println("wrote " + (written - 1) + " chapter(s) and the front matter "
                + "into " + folder);
        references(lines, spans, titles, folder);
        styleSheet(folder);
    }

    /**
     * Writes the InDesign setup sheet beside the chapters.
     *
     * <p>WHY IT IS A FILE AND NOT A README SECTION. The README is for somebody using
     * JRock; this is for somebody setting a book, which is a different person on a
     * different day - and the one who needs it needs it open on a second screen while
     * they work through a panel, not buried in §31. It ships with the chapters because
     * that is what it is about: the styles THIS document arrives wearing.
     *
     * <p>The names and the parents are facts about the .docx and come from the exporter
     * (see MarkdownExport.styles). The numbers are the ones this book is set with, and
     * the reason for each is given, because a number with a reason can be argued with and
     * a number without one gets copied for ever.
     */
    private static void styleSheet(Path folder) throws IOException {
        String[] sheet = {
            "INDESIGN STYLES FOR THE JROCK BOOK",
            "==================================",
            "",
            "The .docx arrives wearing named styles. Place it with BOTH style-conflict",
            "menus set to \"Use InDesign Style Definition\" and the names map onto your own",
            "definitions, so the settings below are set once and the whole book follows.",
            "",
            "Paragraph Styles panel: double-click a style to edit it. The panel section is",
            "named in brackets after each setting.",
            "",
            "",
            "THE ONE RULE BEHIND ALL THE SPACING",
            "-----------------------------------",
            "",
            "With Align to Baseline Grid ON, only the 18 pt bucket a gap falls into",
            "matters. A sum of 0 is flush. 1-18 pt is exactly one clear line. 19-36 is two.",
            "That is why 9 pt and 18 pt look identical when the other side contributes 0,",
            "and why 9 + 9 also gives one line rather than half of one.",
            "",
            "The air between paragraphs is carried by Normal's Space BEFORE, not its Space",
            "After. The consequence to remember: every style that is not Normal must bring",
            "its own Space Before, or it sits flush on whatever precedes it.",
            "",
            "Four styles are OFF the grid, because their height is not a multiple of 18:",
            "a picture is as tall as it is, a code line is 13 pt, a table cell is 13 pt.",
            "Their spacing is therefore real rather than rounded - which is why Figure gets",
            "a literal 18 and a table needs a full 6.35 mm.",
            "",
            "",
            "PARAGRAPH STYLES",
            "----------------",
            "",
            "Normal                 parent: [No Paragraph Style]",
            "  Space Before 9 pt, Space After 0            [Indents and Spacing]",
            "  Align to Baseline Grid ON                   [Indents and Spacing]",
            "  Justify with last line aligned left         [Indents and Spacing]",
            "  Everything else inherits from this: set the typeface, size and leading here",
            "  and nowhere else. The grid is this leading.",
            "",
            "Heading 1              parent: Normal        (the book's title only)",
            "Heading 2              parent: Normal        (a section: 36 of them)",
            "  Space Before 36 pt, Space After 9 pt        [Indents and Spacing]",
            "  Keep Options: Start Paragraph On Next Page  [Keep Options]",
            "  Bullets and Numbering: Numbers, list \"Sections\", format 01/02/03,",
            "    Number \"^#\" + a space, character style \"Section number\", Start At 1",
            "                                              [Bullets and Numbering]",
            "  The numbering is what puts 01-36 in front of the titles and keeps them in",
            "  step with the 141 cross-references in the text. Do not type them.",
            "",
            "Heading 3              parent: Normal",
            "Heading 4              parent: Normal",
            "  Space Before 18 pt, Space After 9 pt        [Indents and Spacing]",
            "  Align to Baseline Grid ON",
            "  Space Before matters here: Normal carries no Space After, so a heading with",
            "  none of its own sits flush on the paragraph above it.",
            "",
            "Heading 5, Heading 6   parent: Normal        (declared; the README uses neither)",
            "",
            "List 1 ... List 5      parent: Normal        (one per nesting depth)",
            "  Space Before 0, Space After 0               [Indents and Spacing]",
            "  Left indent 5 mm x depth, First line -5 mm  [Indents and Spacing]",
            "  Align to Baseline Grid ON",
            "  Zero both ways on purpose: items sit on consecutive gridlines, a sub-list",
            "  stays with its parent, and the air after the last item comes from Normal's",
            "  Space Before. The hanging indent lines a wrapped item under its own text.",
            "",
            "Code                   parent: Normal",
            "  9.5 / 13 pt                                 [Basic Character Formats]",
            "  Alignment LEFT - not justified              [Indents and Spacing]",
            "  Align to Baseline Grid OFF                  [Indents and Spacing]",
            "  Left indent 10 mm, First line 0             [Indents and Spacing]",
            "  Space Before 9 pt, Space After 9 pt         [Indents and Spacing]",
            "  Hyphenation off                             [Hyphenation]",
            "  Keep Lines Together: At Start 2, At End 2   [Keep Options]",
            "  A whole fenced block is ONE paragraph with forced line breaks in it, so:",
            "  leading sets the spacing INSIDE the block and Space Before/After applies",
            "  once, at its edges. LEFT is the critical one - only the last line of a",
            "  paragraph escapes justification, so justified text stretches every code",
            "  line that ends in a break. Do not set Keep Lines Together to All Lines: a",
            "  40-line block would become unbreakable.",
            "",
            "Quote                  parent: Normal",
            "  12 / 18 pt, Font Style REGULAR              [Basic Character Formats]",
            "  Left indent 10 mm, Right indent 10 mm       [Indents and Spacing]",
            "  Space Before 9 pt, Space After 9 pt",
            "  Align to Baseline Grid ON",
            "  Keep Lines Together: At Start 2, At End 2   [Keep Options]",
            "  Upright, not italic, although the .docx asks for italic: three of the four",
            "  quotes are five-line technical notes with code and a link in them, and",
            "  fifteen lines of italic is a passage people skip. The italic is the style's",
            "  rather than the runs', which is why Regular here actually comes out regular.",
            "  Both sides indented: a left-only indent at 10 mm reads as a deep list item.",
            "",
            "Figure                 parent: Normal        (the paragraph a picture sits in)",
            "  Space Before 18 pt, Space After 4 pt        [Indents and Spacing]",
            "  Keep with Next 1 line                       [Keep Options]",
            "  Align to Baseline Grid OFF",
            "  Centred                                     [Indents and Spacing]",
            "  Big space above, small below: the caption belongs to the picture, so the",
            "  pair reads tight inside and loose outside. Keep with Next is what stops a",
            "  picture being stranded at the foot of a page with its caption overleaf.",
            "",
            "Caption                parent: Normal        (the italic line under a picture)",
            "  Italic, about 9 pt                          [Basic Character Formats]",
            "  Space Before 0, Space After 9 pt            [Indents and Spacing]",
            "  Keep with Next 0 - CHECK THIS               [Keep Options]",
            "  Keep Lines Together: All Lines              [Keep Options]",
            "  Align to Baseline Grid OFF",
            "  Keep with Next must be 0 or the caption welds itself to the NEXT picture and",
            "  no spacing will part them. All Lines because some captions run five lines,",
            "  and half a caption at the foot of a page is worse than moving the pair.",
            "",
            "Table text             parent: Normal        (every table cell)",
            "Table head             parent: Table text    (a repeated header row)",
            "  10 / 13 pt                                  [Basic Character Formats]",
            "  Alignment LEFT, Hyphenation off",
            "  Space Before 0, Space After 0, indents 0",
            "  Align to Baseline Grid OFF",
            "  Table head adds Bold and nothing else.",
            "  Off the grid is the important one: 13 pt leading snapped to an 18 pt grid",
            "  makes every row half again as tall and a four-column table a page of its own.",
            "",
            "Table space            parent: Normal        (the empty paragraph after a table)",
            "  Space Before 0, Space After 0, leading small, Align to Grid OFF",
            "  A table is a sibling of a paragraph in the .docx and content INSIDE one in",
            "  InDesign, so the export writes an empty paragraph after each table for the",
            "  filter to put the table in. Zero it, or whatever it carries lands at the",
            "  table's edges. Without it a table and the heading under it arrive as ONE",
            "  paragraph: unspaceable, unbreakable, and dragging the heading with it.",
            "",
            "TOC 1 / TOC 2 / TOC 3  parent: Normal        (made by you, not by the .docx)",
            "  12 / 18, 11.5 / 18, 11 / 18 pt; Bold, Regular, Regular",
            "  Left indent 0, 6 mm, 12 mm",
            "  TOC 1 Space Before 9 pt; the others 0",
            "  Keep Options: Start Paragraph ANYWHERE, Keep with Next 0   [Keep Options]",
            "  Hyphenation off, Align to Baseline Grid ON",
            "  Tabs: one RIGHT-aligned stop at the measure, leader \".\"     [Tabs]",
            "  Set these as the Entry Style for each level in Layout > Table of Contents.",
            "  Leaving the entry style as [Same style] is what makes every entry a Heading 2",
            "  - including its Start Paragraph On Next Page, which is why a contents page",
            "  came out one entry per page.",
            "",
            "",
            "CHARACTER STYLES",
            "----------------",
            "",
            "Code inline            `code` inside a sentence",
            "  Consolas, about 11.5 pt                     [Basic Character Formats]",
            "  Consolas has a large x-height, so it wants a point or so under the prose",
            "  around it. 1,839 runs in this book wear this.",
            "",
            "Hyperlink              the text of a [text](url)",
            "  Word's own name for it, which InDesign maps. For print, give it no colour",
            "  and no underline: blue underlined text in a printed book is a web page.",
            "",
            "Section number         the generated 01-36 in front of a Heading 2",
            "  Optional. Lets the number be set a shade lighter than the title.",
            "",
            "Section ref            made by JRock 3 - the section marks in the text",
            "  Black 75%, Tracking +10, NO size of its own   [Character Colour / Advanced]",
            "  Applied by the script to all 141 marks. No size, deliberately: a character",
            "  style's size is absolute and these marks sit in body text, in list items and",
            "  in captions - one number would be right in one and wrong in the other two.",
            "  Not superscript: the typeface has no superior section sign, superscript",
            "  promises a footnote that does not exist, and the marks are PDF links whose",
            "  hit area a smaller glyph shrinks.",
            "",
            "",
            "TABLE AND CELL STYLES                         (made by JRock 5)",
            "---------------------",
            "",
            "Book table             table style",
            "  Space Before 6.35 mm, Space After 6.35 mm   [Table Setup > Table Spacing]",
            "  Header region cell style: Table header; body region: Table body",
            "  6.35 mm is 18 pt - one whole gridline. A smaller value is swallowed",
            "  whenever the table's bottom edge falls just short of a gridline, which is",
            "  how a heading comes to sit on a table's bottom rule.",
            "",
            "Table body             cell style, paragraph style Table text",
            "Table header           cell style, paragraph style Table head, 8% black fill",
            "  Insets 1.5 mm top/bottom, 2 mm left/right",
            "  Hairlines above and below only, 0.25 pt at 25% black; no vertical rules",
            "  (the insets do that work, and vertical rules are what make a dense table",
            "  hard to read across).",
            "",
            "",
            "YOUR OWN, NOT FROM THE .DOCX",
            "----------------------------",
            "",
            "Title, Subtitle, Colophon, Imprint, Running head - the front matter and the",
            "page furniture. The .docx knows nothing about these and will not touch them.",
            "",
            "",
            "THE ORDER OF WORK",
            "-----------------",
            "",
            "1. Save a copy of the .indd first.",
            "2. Type tool in the body text, Ctrl+A, Delete. The threaded frames and the",
            "   parents stay. Check the title page and colophon are in frames of their own",
            "   and not threaded into the main story, or this deletes them.",
            "3. Ctrl+D, tick Show Import Options, choose jrock-readme-docx/JRock-README.docx.",
            "   Preserve Styles and Formatting; Import Inline Graphics ON; Import Unused",
            "   Styles OFF; Track Changes OFF; Convert Bullets and Numbers to Text ON.",
            "   BOTH conflict menus: Use InDesign Style Definition. Save it as a preset.",
            "4. Paragraph Styles panel: check nothing ends in \"copy\". If one does, undo",
            "   the place and look at step 3 again - nothing else about this goes wrong",
            "   quietly.",
            "5. Scripts, in this order: JRock 2 (pictures), JRock 5 (tables),",
            "   JRock 4 (repoint cross-references), JRock 3 (clickable marks + Section ref).",
            "6. Layout > Table of Contents, with TOC 1-3 as the entry styles and Numbered",
            "   Paragraphs set to Include Full Paragraph.",
            "7. JRock 1 (drop the _Ref bookmarks) LAST - script 4 needs them, and this is",
            "   what keeps _Ref2, _Ref3 ... out of the PDF's outline.",
            "8. Export. Interior: PDF/X-1a, no bleed. Cover: JRock 6 builds its own",
            "   document; PDF/X-1a with Use Document Bleed Settings and no crop marks.",
            "",
            "There is no Find/Change step for the figures any more: the .docx says Figure",
            "and Caption itself.",
            "",
        };
        Path file = folder.resolve("indesign-styles.txt");
        Files.write(file, String.join(System.lineSeparator(), sheet)
                .getBytes(StandardCharsets.UTF_8));
        System.out.println("wrote " + file.getFileName() + ": "
                + sheet.length + " lines of style settings");
    }

    /**
     * Writes the section-reference graph beside the chapters: who points at whom.
     *
     * <p>WHAT IT IS FOR. The README's cross-references are section NUMBERS, and a number
     * is only right while the order holds - move one section and two hundred marks are
     * wrong in a way nothing complains about, because a section mark is prose. A check
     * can say that every mark is in range and that the contents agree with the headings;
     * no check can say whether "the installer section 34" is pointing at the installer.
     * Only a reader can, and this is the sheet they read it from.
     *
     * <p>TWO FILES, because two questions get asked. references.txt is for reading: each
     * section with what it points at and what points back, titles included, so a mark
     * that has drifted is a line that reads wrongly. references.dot is for a picture -
     * "dot -Tsvg references.dot -o references.svg" - where a section nothing points at,
     * or one that points at everything, is visible at a glance.
     */
    private static void references(List<String> lines, List<int[]> spans,
                                   List<String> titles, Path folder) throws IOException {
        int n = spans.size();
        // Index 0 is the front matter, and the contents page lives in it: its marks are
        // the table of contents itself, and counting them would make every section
        // everybody's neighbour. Counted from 1, which is how the text counts too.
        List<List<Integer>> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            out.add(new ArrayList<>());
        }
        boolean fenced = false;
        for (int c = 1; c < n; c++) {
            for (int i = spans.get(c)[0]; i <= spans.get(c)[1]; i++) {
                String line = lines.get(i);
                if (line.startsWith("```")) fenced = !fenced;
                if (fenced) continue;    // a section mark in a sample is not a reference
                java.util.regex.Matcher m = SECTION_MARK.matcher(line);
                while (m.find()) {
                    int to = Integer.parseInt(m.group(1));
                    if (to >= 1 && to < n && to != c && !out.get(c).contains(to)) {
                        out.get(c).add(to);
                    }
                }
            }
        }

        StringBuilder text = new StringBuilder();
        text.append("Section references in README.md, for reading across.")
            .append(System.lineSeparator())
            .append("Each section, then what it points AT and what points BACK at it.")
            .append(System.lineSeparator())
            .append("A mark inside a code fence is a sample and is not counted.")
            .append(System.lineSeparator()).append(System.lineSeparator());

        StringBuilder dot = new StringBuilder();
        dot.append("// dot -Tsvg references.dot -o references.svg")
           .append(System.lineSeparator())
           .append("digraph readme {").append(System.lineSeparator())
           .append("  rankdir=LR;").append(System.lineSeparator())
           .append("  node [shape=box, fontsize=10];").append(System.lineSeparator());

        int edges = 0;
        for (int c = 1; c < n; c++) {
            dot.append(String.format("  s%02d [label=\"%02d %s\"];", c, c,
                            titles.get(c).replace('"', '\''))).append(System.lineSeparator());
            for (int to : out.get(c)) {
                dot.append(String.format("  s%02d -> s%02d;", c, to))
                   .append(System.lineSeparator());
                edges++;
            }
        }
        dot.append("}").append(System.lineSeparator());

        for (int c = 1; c < n; c++) {
            text.append(String.format("%02d  %s", c, titles.get(c)))
                .append(System.lineSeparator());
            text.append("   -> ").append(named(out.get(c), titles))
                .append(System.lineSeparator());
            List<Integer> back = new ArrayList<>();
            for (int from = 1; from < n; from++) {
                if (out.get(from).contains(c)) back.add(from);
            }
            text.append("   <- ").append(named(back, titles))
                .append(System.lineSeparator()).append(System.lineSeparator());
        }

        Path report = folder.resolve("references.txt");
        Path graph = folder.resolve("references.dot");
        Files.write(report, text.toString().getBytes(StandardCharsets.UTF_8));
        Files.write(graph, dot.toString().getBytes(StandardCharsets.UTF_8));
        System.out.println("wrote " + report.getFileName() + " and " + graph.getFileName()
                + ": " + (n - 1) + " sections, " + edges + " references between them");
    }

    /** The section mark the README's own text uses for a cross-reference. */
    private static final java.util.regex.Pattern SECTION_MARK =
            java.util.regex.Pattern.compile("§([0-9][0-9])");

    /** "14 Converting what you include, 33 Keyboard shortcuts", or "(none)". */
    private static String named(List<Integer> which, List<String> titles) {
        if (which.isEmpty()) return "(none)";
        List<Integer> sorted = new ArrayList<>(which);
        java.util.Collections.sort(sorted);
        StringBuilder out = new StringBuilder();
        for (int to : sorted) {
            if (out.length() > 0) out.append(", ");
            out.append(String.format("%02d %s", to, titles.get(to)));
        }
        return out.toString();
    }

    /** A heading's anchor, the way GitHub makes one - and the README's links expect. */
    private static String anchorOf(String heading) {
        StringBuilder out = new StringBuilder(heading.length());
        for (int i = 0; i < heading.length(); i++) {
            char c = Character.toLowerCase(heading.charAt(i));
            if (c == ' ') out.append('-');
            else if (Character.isLetterOrDigit(c) || c == '-' || c == '_') out.append(c);
        }
        return out.toString();
    }

    /** Every image reference in the text, in order, each one only the first time. */
    private static List<String> imagesIn(String markdown) throws IOException {
        List<String> found = new ArrayList<>();
        Matcher refs = IMAGE.matcher(markdown);
        while (refs.find()) {
            String target = refs.group(1).trim();
            if (target.startsWith("<") && target.endsWith(">")) {
                target = target.substring(1, target.length() - 1).trim();
            }
            if (target.contains("://")) continue;          // somebody else's picture
            if (!found.contains(target)) found.add(target);
        }
        Matcher tags = HTML_IMAGE.matcher(markdown);
        while (tags.find()) {
            Matcher source = HTML_SRC.matcher(tags.group());
            if (!source.find()) continue;
            for (int group = 1; group <= source.groupCount(); group++) {
                String target = source.group(group);
                if (target == null) continue;
                target = target.trim();
                if (!target.isEmpty() && !target.contains("://") && !found.contains(target)) {
                    found.add(target);
                }
                break;
            }
        }
        return found;
    }

    private ReadmeDocx() {
    }
}
