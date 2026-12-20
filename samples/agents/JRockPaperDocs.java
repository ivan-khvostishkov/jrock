// A JRock agent (it loops, and is started with JRock): the PAPER post. What is in the
// operator's documents folder, what arrived when, and - once a letter has been filed -
// what it says.
//
// PAPERS, NOT MAIL. The Thunderbird agent reads e-mail; this one reads what is on paper.
// ONE FOLDER, ~/Documents by default: the scanner writes its PDFs there, a kept answer is
// saved there, and anything downloaded or copied in lands there too. A document with a
// PDF in it is a letter, anything else a document, and the answer says which (see kindOf).
//
// "THE LAST ONE" IS THE NEWEST, WHENEVER IT ARRIVED. A letter scanned yesterday evening is
// still the last letter this morning, so nothing here looks back a number of minutes:
// #recent lists the newest few documents, and "last", "latest" or "newest" in place of a
// name means the newest document there is (see isNewest).
//
// Run it the way JRock itself runs - no build step, no Maven, one file:
//
//     java -cp jrock.jar JRockPaperDocs.java [--folder <the documents folder>]
//     java -cp jrock.jar JRockPaperDocs.java --print recent
//
// NO JROCK OF ITS OWN: AN AGENT THAT DRIVES A FLOW.
//
// Listing folders and reading text files needs no model and no key, so this agent starts
// no JRock. Anything that needs one - filing a scan, converting a document, making a
// document out of a kept answer - it hands to the DOC INVENTORY FLOW
// (samples/flows/JRockDocInventory.java, with --auto) as a process of its own. The flow
// opens a JRock, does the work, prints one line saying what it did, and exits with its
// window.
//
// So the part that runs all day holds no key, and the part that uses a model lives for
// one document.
//
// What it answers, over TCP on 127.0.0.1:PORT - one line in, read until closed:
//
//     #recent [n]         the newest n documents, whenever they arrived (5 by default)
//     #documents [n]      the same, 20 by default - everything in the folder
//     #scans [n]          the newest n scans (PDFs), with their times
//     #file <name>        the TEXT of a document, by any part of its name
//     #file last          the text of the newest document
//     #filed [n]          the letters that have been filed and named, newest first
//     #inventory          file the newest scan, by itself
//     #inventory <name>   file that one, by itself
//     #inventory duplex   file the newest TWO as one two-sided letter, merged
//     #inventory <a> <b>  file those two as one two-sided letter, merged
//     #print [last]       print the newest document on the default printer
//     #print <name>       print that document, in the best kind there is of it
//     #save <markdown>    keep an answer as a named Word document in the folder
//     #folder             where it is looking, and whether that folder is there
//
// PRINTING IS THE DESKTOP'S OWN PRINT ACTION, not a page this agent draws. It hands the
// file to the shell with the "print" verb - the same thing as right-clicking it in
// Explorer and choosing Print - so a PDF goes to the PDF reader, a DOCX to Word, and the
// default printer is the one the operator set. A document that exists in several kinds is
// printed in the best of them, which is the PDF when there is one: see PRINTABLE.
//
// WHETHER TWO SCANS ARE ONE TWO-SIDED LETTER IS NOT SOMETHING THIS CAN KNOW, and the
// first version of this agent pretended otherwise. It grouped two scans with adjacent
// names a few minutes apart into one document, which sounds reasonable until you look at
// a real scanner folder:
//
//     scan0164.pdf  21:55:24   2 pages
//     scan0165.pdf  21:58:38   2 pages
//     scan0166.pdf  21:58:59   2 pages
//     scan0167.pdf  21:59:22   2 pages
//     scan0168.pdf  21:59:42   2 pages
//
// Five letters put through a flatbed one after the other look exactly like two-and-a-half
// two-sided letters. Twenty seconds apart is both the time it takes to turn a stack over
// AND the time it takes to put the next letter in; the page counts are equal either way;
// and the names are always adjacent, because a scanner counts. There is no signal here,
// and a wrong guess merges two unrelated letters into one PDF and files them under one
// name - which is the worst thing this agent could do.
//
// So it guesses nothing at all. Every scan is reported as itself, with its time and its
// size, and WHICH FILES MAKE UP ONE LETTER IS SAID BY THE OPERATOR - one scan by itself,
// or two named scans merged as the two passes of one. They know whether they turned the
// stack over; this does not, and does not pretend to.
//
// ONLY .txt FOR CONTENT. Asked what a letter says, this agent reads the .txt file beside
// it and nothing else. It does not convert anything: turning a PDF into text is the doc
// inventory flow's job, with Ghostscript and xpdf and a model, and doing it a second way
// here would be a second answer to the same question. A letter that has not been filed
// yet has no .txt, and the answer says so.

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;

public final class JRockPaperDocs {

    // The next port after the browser's.
    private static final int PORT = 47475;

    // Where this agent keeps the one thing it is told: the documents folder, as
    // "documents=" in this file beside the agent.
    private static final String SETTINGS = "jrock-papers.txt";
    private static final String SETTINGS_KEY = "documents=";

    // The flow it drives, and the flag that stops it asking.
    private static final String FLOW = "JRockDocInventory.java";
    private static final String FLOW_FOLDER = "DocInventory";
    private static final String AUTO_FLAG = "--auto";
    private static final String AUTO_RESULT = "AUTO-RESULT";

    // What a scanner writes, and what a filed letter is read from.
    private static final String SCAN_EXT = ".pdf";
    private static final String TEXT_EXT = ".txt";

    // THE ONE FOLDER: Documents in the operator's home, where they would look for their
    // papers anyway. The scanner is set to write there, kept answers are saved there,
    // and whatever else arrives - downloaded, copied off a phone - lands there too. Not
    // recursive: a folder of the operator's own inside it is theirs, not this agent's.
    private static final String DOCUMENTS_DEFAULT = "Documents";

    // Files in that folder that are not documents of anybody's: Windows' and Office's
    // own bookkeeping. Never listed, never "the newest".
    private static final String[] NOT_DOCUMENTS = { "desktop.ini", "thumbs.db" };

    // The words that, in place of a name, mean THE NEWEST DOCUMENT - "#file last",
    // "#print the latest letter" - and the words that may come with them without
    // naming anything.
    private static final Set<String> NEWEST_WORDS = Set.of(
            "last", "latest", "newest", "recent", "new");
    private static final Set<String> FILLER_WORDS = Set.of(
            "the", "my", "a", "one", "most", "letter", "document", "doc", "scan", "file",
            "post", "paper", "thing", "that", "came", "arrived", "in", "received", "got");

    // What can be read out, which is what the doc inventory flow converts and nothing
    // else: text, the word-processor documents, a PDF, and a picture of a page. A
    // spreadsheet is not on it, so a .xlsx in the folder is listed and said to be a kind
    // that cannot be read out rather than promised and then refused.
    private static final String[] READABLE = {
        ".txt", ".md", ".docx", ".rtf", ".pdf", ".png", ".jpg", ".jpeg", ".gif",
    };

    // What can be PRINTED, BEST FIRST - and the order is the whole of #print's decision.
    //
    // One document is usually several files: a filed letter is a PDF with a .txt beside
    // it, a kept answer is a DOCX with the markdown it was made from. They are the same
    // document in different kinds, so printing takes the first of these that is there:
    //
    //   a PDF is the document AS IT WILL PRINT - fixed pages, the scan itself;
    //   a word-processor file is that document still being laid out by whatever opens it;
    //   a text file is the words without the layout;
    //   a picture is a page with no text in it at all.
    //
    // So the PDF of a letter is printed and its .txt is not, which is what somebody
    // asking for a letter on paper means.
    private static final String[] PRINTABLE = {
        ".pdf", ".docx", ".doc", ".rtf", ".odt", ".txt", ".md",
        ".png", ".jpg", ".jpeg", ".gif",
    };

    // How long the shell gets to take the document off this agent's hands. It is a
    // handover and not a print run - the program that owns the kind does the printing,
    // and the paper comes out after this has returned.
    private static final long PRINT_HANDOVER_MS = 60_000;

    // Nothing here measures how alike two scans are, on purpose: see the note at the top
    // of this file. Which files make up one letter is said by the operator, not inferred.

    // How many documents #recent lists when it is not told, and how many the longer
    // lists show.
    private static final int RECENT_COUNT = 5;
    private static final int LIST_MAX = 20;

    // How much of a letter goes back in one answer. A letter is a page or two; a hundred
    // thousand characters is a scanner that was fed a book, and sending it through a
    // model is a bill nobody meant to run up.
    private static final int TEXT_MAX = 100_000;

    // How long the flow gets: a PDF through Ghostscript, xpdf and three model passes.
    private static final long FLOW_TIMEOUT_MS = 20 * 60_000;

    // And how long it gets to EXIT once its output has ended - a JVM closing a window.
    // Short on purpose: by then the letter is filed and the answer is in hand, and the
    // only thing left to do with a process that will not go is to end it.
    private static final long FLOW_EXIT_MS = 20_000;

    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("EEE d MMM HH:mm:ss", Locale.ENGLISH);

    private static volatile Path folder;
    private static volatile Process flowRunning;

    // THE SMALLEST THIS WINDOW CAN BE, as a whole number of cells on JRock's 32x27
    // grid (JRock.CELL_W, JRock.CELL_H - one grid for every window in this project):
    // 20 x 18 cells = 640 x 486, room for the four rows of controls, and a few file names under them.
    //
    // A NUMBER IN THIS FILE, and not whatever the layout worked out. This used to be
    // "pack(); setMinimumSize(getSize())", which makes the floor a figure nobody wrote
    // and nobody can read off the source - one that moves with the platform's fonts, the
    // display scaling, and even the text that happened to be in a label while the window
    // was being built. pack() still asks for the size of what is in this window, and it
    // opens at whichever of the two is larger.
    private static final int WINDOW_MIN_CELLS_W = 15;
    private static final int WINDOW_MIN_CELLS_H = 13;
    private static final int WINDOW_MIN_W = WINDOW_MIN_CELLS_W * JRock.CELL_W;
    private static final int WINDOW_MIN_H = WINDOW_MIN_CELLS_H * JRock.CELL_H;

    private static javax.swing.JFrame window;
    private static javax.swing.JTextField folderField;
    private static javax.swing.JTextArea result;
    private static javax.swing.JTextArea status;
    private static javax.swing.JLabel listening;
    private static volatile ServerSocket server;

    public static void main(String[] args) {
        String printing = null;
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("--folder") && i + 1 < args.length) {
                folder = Paths.get(args[++i]);
            } else if (args[i].equals("--print") && i + 1 < args.length) {
                printing = args[++i];
            }
        }
        if (folder == null) readSettings();

        // --print: one answer on standard output and nothing else. No window, no socket,
        // and nothing started - the way to see what an agent would be told.
        if (printing != null) {
            try {
                System.out.println(answer(printing.startsWith("#") ? printing
                        : "#" + printing));
            } catch (Stop stop) {
                System.out.println("Stopped: " + stop.getMessage());
            }
            return;
        }

        onEdt(JRockPaperDocs::showWindow);
        String said = listen();
        later(() -> listening.setText(said));
        System.out.println("Paper docs agent is ready. " + said);
    }

    // ---- Answering -------------------------------------------------------------
    private static String answer(String request) {
        String line = request == null ? "" : request.trim();
        if (line.isEmpty()) line = "#recent";
        if (!line.startsWith("#")) line = "#" + line;
        String[] parts = line.split("\\s+", 2);
        String what = parts[0].toLowerCase(Locale.ROOT);
        String rest = parts.length > 1 ? parts[1].trim() : "";

        switch (what) {
            case "#folder":
                return where();
            case "#recent":
            case "#latest":
            case "#newest":
                return listed(count(rest, RECENT_COUNT), false);
            case "#documents":
            case "#incoming":
            case "#all":
                return listed(count(rest, LIST_MAX), false);
            case "#scans":
                return listed(count(rest, LIST_MAX), true);
            case "#filed":
                return filed(count(rest, LIST_MAX));
            case "#file":
                if (rest.isEmpty()) {
                    throw new Stop("#file wants part of a letter's name, as #file Shipping.");
                }
                return text(rest);
            case "#inventory":
                return fileIt(rest);
            case "#save":
                return save(rest);
            case "#print":
                return print(rest);
            default:
                throw new Stop("\"" + line + "\" is not something this agent answers. Ask "
                        + "#recent [n], #documents [n], #scans [n], #filed [n], "
                        + "#save <markdown>, #file <name|last>, "
                        + "#inventory [name], #print [name|last] or #folder.");
        }
    }

    private static int count(String text, int whenMissing) {
        if (text.isBlank()) return whenMissing;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d{1,5})")
                .matcher(text);
        return m.find() ? Math.max(1, Math.min(10_000, Integer.parseInt(m.group(1))))
                : whenMissing;
    }

    // The documents folder: the one set, or ~/Documents.
    private static Path documentsFolder() {
        Path at = folder;
        if (at == null) {
            at = Paths.get(System.getProperty("user.home", ".")).resolve(DOCUMENTS_DEFAULT);
            folder = at;
        }
        return at;
    }

    // The same, made when it is not there yet, so the first scan or the first kept
    // answer has somewhere to go.
    private static Path scanFolder() {
        Path at = documentsFolder();
        if (!Files.isDirectory(at)) {
            try {
                Files.createDirectories(at);
            } catch (IOException ex) {
                throw new Stop(at + " is not a folder, and could not be made: "
                        + ex.getMessage());
            }
        }
        return at;
    }

    private static String where() {
        Path at = documentsFolder();
        if (!Files.isDirectory(at)) {
            return "The documents folder is " + at + ", which does not exist yet - it is "
                    + "made the first time something is written into it.";
        }
        List<Doc> docs = documentsIn(at);
        int scans = 0;
        int filed = 0;
        for (Doc doc : docs) {
            if (doc.scan()) scans++;
            if (doc.filed()) filed++;
        }
        return "Reading " + at + ": " + docs.size()
                + (docs.size() == 1 ? " document" : " documents") + ", " + scans
                + (scans == 1 ? " of them a scan" : " of them scans") + ", " + filed
                + " filed and named. Scans arrive here, and kept answers are saved here.";
    }

    // ---- What is in the folder -------------------------------------------------
    // One file the scanner wrote.
    private static final class Scan {
        final Path file;
        final Instant at;
        final long size;

        Scan(Path file, Instant at, long size) {
            this.file = file;
            this.at = at;
            this.size = size;
        }

        String name() {
            return file.getFileName().toString();
        }

        String megabytes() {
            return String.format(Locale.ENGLISH, "%.1f MB", size / 1_048_576.0);
        }
    }

    // Every PDF in the folder, newest first. Not recursive: the folders inside it are
    // the operator's own filing, and a tree would turn "what just arrived" into a search.
    private static List<Scan> scansIn(Path at) {
        return filesIn(at, SCAN_EXT);
    }

    // The same for any one extension, or for ALL files when ext is null: a document that
    // arrived is a document, whatever it arrived as. Hidden files, Office's "~$" lock
    // files and Windows' own bookkeeping are nobody's documents, and are left out.
    private static List<Scan> filesIn(Path at, String ext) {
        List<Scan> scans = new ArrayList<>();
        try (java.util.stream.Stream<Path> files = Files.list(at)) {
            for (Path file : (Iterable<Path>) files.filter(Files::isRegularFile)::iterator) {
                String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
                if (ext != null && !name.endsWith(ext)) continue;
                if (!isDocument(file)) continue;
                try {
                    scans.add(new Scan(file, Files.getLastModifiedTime(file).toInstant(),
                            Files.size(file)));
                } catch (IOException ex) {
                    // A file being written this second: it will be there next time.
                }
            }
        } catch (IOException ex) {
            throw new Stop("could not read " + at + ": " + ex.getMessage());
        }
        scans.sort(Comparator.comparing((Scan s) -> s.at).reversed());
        return scans;
    }

    // Whether a file's first line starts with prefix; false for one that will not read.
    private static boolean startsWith(Path file, String prefix) {
        try (java.io.BufferedReader in = Files.newBufferedReader(file,
                java.nio.charset.StandardCharsets.UTF_8)) {
            String first = in.readLine();
            return first != null && first.startsWith(prefix);
        } catch (IOException | RuntimeException ex) {
            return false;
        }
    }

    private static boolean isDocument(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.startsWith(".") || name.startsWith("~$")) return false;
        // The doc inventory's own note of what a document is and what it was called
        // before it was renamed (<name>-file_id.diz, <name>-info.txt before 6.12.0; its
        // first line ORIGINAL_NAME ...): part of that document, not a document that
        // arrived. And the zip the inventory writes of a filed document's files.
        if ((name.endsWith("-file_id.diz") || name.endsWith("-info.txt"))
                && startsWith(file, "ORIGINAL_NAME ")) return false;
        if (name.endsWith(".zip")) return false;
        for (String not : NOT_DOCUMENTS) {
            if (name.equals(not)) return false;
        }
        try {
            return !Files.isHidden(file);
        } catch (IOException ex) {
            return true;
        }
    }

    // The ones that have been filed: a PDF with a .txt of the same name beside it, which
    // is what the inventory flow leaves behind.
    private static List<Scan> filedIn(Path at) {
        List<Scan> filed = new ArrayList<>();
        for (Scan scan : scansIn(at)) {
            if (Files.isRegularFile(textOf(scan.file))) filed.add(scan);
        }
        return filed;
    }

    private static Path textOf(Path pdf) {
        String name = pdf.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return pdf.resolveSibling((dot > 0 ? name.substring(0, dot) : name) + TEXT_EXT);
    }

    // ONE DOCUMENT, which is usually several files: a filed letter is a PDF with the .txt
    // the flow wrote beside it, a kept answer a DOCX with the text it was made from. They
    // share a name without the extension, and that name is the document.
    //
    // It arrived when its FIRST file did - a letter scanned on Monday and filed on
    // Wednesday is Monday's letter, and filing it does not make it new.
    private static final class Doc {
        final String stem;
        final List<Scan> kinds = new ArrayList<>();
        Instant at = Instant.MAX;

        Doc(String stem) {
            this.stem = stem;
        }

        boolean has(String ext) {
            return kind(ext) != null;
        }

        Scan kind(String ext) {
            for (Scan file : kinds) {
                if (file.name().toLowerCase(Locale.ROOT).endsWith(ext)) return file;
            }
            return null;
        }

        boolean scan() {
            return has(SCAN_EXT);
        }

        boolean filed() {
            return scan() && has(TEXT_EXT);
        }

        // The file that stands for it: the best kind to print, else whatever it is.
        Scan main() {
            for (String ext : PRINTABLE) {
                Scan file = kind(ext);
                if (file != null) return file;
            }
            return kinds.get(0);
        }

        String name() {
            return main().name();
        }

        boolean readable() {
            for (Scan file : kinds) {
                if (JRockPaperDocs.readable(file.file)) return true;
            }
            return false;
        }
    }

    // Every document in the folder, NEWEST FIRST, however long ago that was.
    private static List<Doc> documentsIn(Path at) {
        java.util.LinkedHashMap<String, Doc> byStem = new java.util.LinkedHashMap<>();
        for (Scan file : filesIn(at, null)) {
            String stem = withoutExtension(file.file).toLowerCase(Locale.ROOT);
            Doc doc = byStem.computeIfAbsent(stem, Doc::new);
            doc.kinds.add(file);
            if (file.at.isBefore(doc.at)) doc.at = file.at;
        }
        List<Doc> docs = new ArrayList<>(byStem.values());
        docs.sort(Comparator.comparing((Doc d) -> d.at).reversed()
                .thenComparing(d -> d.stem));
        return docs;
    }

    // The newest document, whenever it arrived.
    private static Doc newest(Path at) {
        List<Doc> docs = documentsIn(at);
        if (docs.isEmpty()) throw new Stop("there is nothing in " + at + " yet.");
        return docs.get(0);
    }

    // Whether what was asked for is "the last one" rather than a name: a word meaning
    // newest, and nothing else but words that name no document - "last", "the latest
    // letter", "most recent scan".
    private static boolean isNewest(String asked) {
        boolean newest = false;
        for (String word : asked.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            if (word.isEmpty()) continue;
            if (NEWEST_WORDS.contains(word)) {
                newest = true;
            } else if (!FILLER_WORDS.contains(word)) {
                return false;
            }
        }
        return newest;
    }

    // The newest many documents - or only the scans - with the date and time each
    // arrived. A date and not only a clock: the newest may be from yesterday or last
    // week, and it is still the newest.
    private static String listed(int many, boolean scansOnly) {
        Path at = scanFolder();
        List<Doc> docs = new ArrayList<>();
        for (Doc doc : documentsIn(at)) {
            if (!scansOnly || doc.scan()) docs.add(doc);
        }
        String what = scansOnly ? "scans" : "documents";
        if (docs.isEmpty()) return "No " + what + " in " + at + " yet.\n" + footer(at);
        ZoneId zone = ZoneId.systemDefault();
        StringBuilder out = new StringBuilder("The newest " + what + " in "
                + at.getFileName() + ", newest first, whenever they arrived ("
                + Math.min(many, docs.size()) + " of " + docs.size() + "):");
        boolean unfiled = false;
        int shown = 0;
        for (Doc doc : docs) {
            if (shown++ >= many) break;
            Scan main = doc.main();
            out.append("\n- ").append(main.name()).append("  ")
                    .append(ZonedDateTime.ofInstant(doc.at, zone).format(STAMP))
                    .append("  ").append(main.megabytes());
            if (doc.filed()) {
                out.append("  (filed)");
            } else if (doc.scan()) {
                out.append("  (scan, not filed yet)");
                unfiled = true;
            } else if (!doc.readable()) {
                out.append("  (not a kind that can be read out)");
            }
        }
        // NO GUESS about which scans belong together. Which files make up one letter is
        // the operator's to say, in words, naming them.
        if (unfiled) {
            out.append("\nSay which scan to file, or which TWO to file as one two-sided "
                    + "letter, and it is done that way.");
        }
        out.append("\nAsk for any of them by any part of its name, or for \"the last one\".");
        return out.append('\n').append(footer(at)).toString();
    }

    // Two names a scanner wrote one after the other: the same but for a trailing number,
    // one apart. "scan0166.pdf" and "scan0167.pdf", or "letter.pdf" and "letter-2.pdf".
    private static boolean adjacent(String one, String two) {
        java.util.regex.Pattern tail = java.util.regex.Pattern.compile(
                "^(.*?)(\\d+)(\\.[A-Za-z0-9]+)$");
        java.util.regex.Matcher a = tail.matcher(one);
        java.util.regex.Matcher b = tail.matcher(two);
        if (!a.matches() || !b.matches()) {
            // No numbers to compare: the same stem with "-2" on one of them still counts.
            String stemA = one.replaceAll("(?i)[-_ ]?2?\\.pdf$", "");
            String stemB = two.replaceAll("(?i)[-_ ]?2?\\.pdf$", "");
            return stemA.equalsIgnoreCase(stemB);
        }
        if (!a.group(1).equalsIgnoreCase(b.group(1))) return false;
        try {
            return Math.abs(Long.parseLong(a.group(2)) - Long.parseLong(b.group(2))) == 1;
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    private static String filed(int many) {
        Path at = scanFolder();
        List<Scan> filed = filedIn(at);
        if (filed.isEmpty()) {
            return "Nothing in " + at + " has been filed yet - no letter there has a .txt "
                    + "beside it.\n" + footer(at);
        }
        ZoneId zone = ZoneId.systemDefault();
        StringBuilder out = new StringBuilder("Letters filed in " + at.getFileName()
                + ", newest first (" + Math.min(many, filed.size()) + " of " + filed.size()
                + "):");
        int shown = 0;
        for (Scan scan : filed) {
            if (shown++ >= many) break;
            out.append("\n- ").append(scan.name()).append("  ")
                    .append(ZonedDateTime.ofInstant(scan.at, zone).format(STAMP));
        }
        out.append("\nAsk for any of them by any part of its name to be told what it says.");
        return out.append('\n').append(footer(at)).toString();
    }

    // ---- What a letter says ----------------------------------------------------
    // The text of one document, by any part of its name or as "the last one".
    //
    // A SCAN IS READ ONCE IT HAS BEEN FILED, which is what the .txt beside it means: the
    // flow put it there. A scan with no .txt is not filed here as a side effect of being
    // asked about, because it may be one pass of a two-sided letter, and which files make
    // up one letter is the operator's to say. Every other kind is readable now: text as it
    // is, and a Word file, an RTF or a picture through the flow (see textFor).
    private static String text(String asked) {
        Path at = scanFolder();
        List<Doc> docs = documentsIn(at);
        StringBuilder why = new StringBuilder();
        Doc doc = pick(docs, asked, "read", Doc::readable, why);
        if (doc == null) return why.toString();
        if (doc.scan() && !doc.filed()) {
            return doc.name() + " is a scan that has not been filed yet, so there is no "
                    + "text to read. File it first - by itself, or with its other pass as "
                    + "one two-sided letter - and then ask again.";
        }
        Scan read = doc.kind(TEXT_EXT);
        if (read == null) read = doc.kind(".md");
        if (read == null) {
            for (Scan file : doc.kinds) {
                if (readable(file.file)) {
                    read = file;
                    break;
                }
            }
        }
        // Text already, or the text the flow wrote beside it - see textFor. Either way
        // what is read here is a file, and this agent asks no model anything.
        Path text = textFor(read.file);
        String body;
        try {
            body = new String(Files.readAllBytes(text), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new Stop("could not read " + text.getFileName() + ": " + ex.getMessage());
        }
        boolean cut = body.length() > TEXT_MAX;
        if (cut) body = body.substring(0, TEXT_MAX);
        // CONTENT, then the kind, then a file name: the marker the asking agent splits
        // on. Everything after the first line is the letter itself, to be written to a
        // file and included rather than pasted into a prompt - and the kind is what tells
        // it whether it is holding a letter or an e-mail.
        return "CONTENT " + kindOf(doc) + " " + text.getFileName() + "\n" + body
                + (cut ? "\n\n(Cut off after " + TEXT_MAX + " characters.)" : "");
    }

    // THE DOCUMENT MEANT: the newest one that can be used when "the last one" was asked
    // for, else the one whose name matches. Null with the reason in why when it is not
    // one document - nothing matches, or several do and none is clearly the one.
    //
    // "The last one" is the NEWEST, whenever it arrived: there is no window of minutes
    // or hours it has to fall in.
    private static Doc pick(List<Doc> docs, String asked, String verb,
                            java.util.function.Predicate<Doc> usable, StringBuilder why) {
        List<Doc> fit = new ArrayList<>();
        for (Doc doc : docs) {
            if (usable.test(doc)) fit.add(doc);
        }
        if (isNewest(asked)) {
            if (!fit.isEmpty()) return fit.get(0);
            why.append("There is nothing in the documents folder that can be ").append(verb)
               .append(" yet.");
            return null;
        }
        List<Doc> matches = new ArrayList<>();
        for (Doc doc : fit) {
            for (Scan file : doc.kinds) {
                if (matches(file.name(), asked)) {
                    matches.add(doc);
                    break;
                }
            }
        }
        if (matches.isEmpty()) {
            why.append("Nothing that can be ").append(verb).append(" matches \"").append(asked)
               .append("\". The newest there is:");
            int shown = 0;
            for (Doc doc : fit) {
                if (shown++ >= 20) break;
                why.append("\n- ").append(doc.name());
            }
            if (fit.isEmpty()) why.append("\n- nothing yet.");
            return null;
        }
        if (matches.size() > 1) {
            // One clearly shortest name is the one that was meant; several of a length
            // is a question, not an answer - and more firmly so when it costs paper.
            matches.sort(Comparator.comparingInt(d -> nameOf(d.stem).length()));
            if (nameOf(matches.get(1).stem).length() == nameOf(matches.get(0).stem).length()) {
                why.append(matches.size()).append(" documents match \"").append(asked)
                   .append("\". Which one:");
                for (Doc doc : matches) why.append("\n- ").append(doc.name());
                return null;
            }
        }
        return matches.get(0);
    }

    // Any part of the name, in any case, with spaces and punctuation ignored on both
    // sides: a name said out loud arrives as "Shipping Confirmation" and the file
    // is called "2026-10-02-DHL-ShippingConfirmation-1234.txt".
    private static boolean matches(String name, String asked) {
        String plain = plain(name);
        String want = plain(asked);
        if (want.isEmpty()) return false;
        if (plain.contains(want)) return true;
        // Every word of the question somewhere in the name, which is how a spoken name
        // arrives with its words in a different order.
        Set<String> words = new LinkedHashSet<>();
        for (String word : asked.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            if (word.length() > 2) words.add(word);
        }
        if (words.isEmpty()) return false;
        for (String word : words) {
            if (!plain.contains(word)) return false;
        }
        return true;
    }

    private static String plain(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", "");
    }

    // ---- Filing one, through the flow ------------------------------------------
    // The doc inventory flow, as a process of its own, with --auto.
    //
    // A process rather than a call: the flow starts a JRock of its own and ends it, which
    // is not something to do inside a long-running agent - and its one line of result
    // comes back on standard output, which is why it is started with java rather than
    // javaw. Its window appears while it works, which is the point: the operator can see
    // the letter being read.
    private static String fileIt(String asked) {
        Path at = scanFolder();
        Process already = flowRunning;
        if (already != null && already.isAlive()) {
            throw new Stop("a letter is being filed already - one at a time, because they "
                    + "share a folder, and the flow has one JRock of its own.");
        }
        List<Scan> scans = scansIn(at);
        if (scans.isEmpty()) throw new Stop("there are no PDFs in " + at + ".");

        // WHAT TO FILE, said rather than guessed:
        //
        //   (nothing)        the newest scan, by itself
        //   duplex           the newest two, as one two-sided letter
        //   <name>           that one, by itself
        //   <name> <name>    those two, as one two-sided letter
        //
        // One by itself is the default because it is the one that cannot go wrong: a
        // two-sided letter filed as two single-sided ones is two files to tidy up, while
        // two letters merged into one are a document that is half somebody else's.
        List<Scan> document = new ArrayList<>();
        // "the last one" is the newest scan, the same as asking for nothing.
        String[] named = asked.isBlank() || isNewest(asked) ? new String[0]
                : asked.trim().split("\\s+");
        boolean duplex = named.length > 0 && named[0].equalsIgnoreCase("duplex");
        if (duplex) {
            named = java.util.Arrays.copyOfRange(named, 1, named.length);
        }
        if (named.length == 0) {
            if (scans.size() < (duplex ? 2 : 1)) {
                throw new Stop("there are not two scans in " + at + " to merge.");
            }
            document.add(scans.get(0));
            if (duplex) document.add(scans.get(1));
        } else {
            for (String part : named) {
                Scan found = null;
                for (Scan scan : scans) {
                    if (matches(scan.name(), part)) {
                        found = scan;
                        break;
                    }
                }
                if (found == null) {
                    throw new Stop("no scan in " + at + " matches \"" + part + "\".");
                }
                if (!document.contains(found)) document.add(found);
            }
        }
        if (document.size() > 2) {
            throw new Stop("one letter at a time: one scan, or two scans of one two-sided "
                    + "letter. " + document.size() + " were named.");
        }
        if (document.size() == 2 && !adjacent(document.get(0).name(),
                document.get(1).name())) {
            // Said rather than refused: the operator may know something the names do not.
            later(() -> say("Those two scans are not next to each other in name - merging "
                    + "them anyway, as asked."));
        }
        for (Scan scan : document) {
            if (Files.isRegularFile(textOf(scan.file))) {
                throw new Stop(scan.name() + " has been filed already - there is a .txt "
                        + "beside it. Ask what it says instead.");
            }
        }

        Path jar = jar();
        Path flow = flow();
        List<String> command = new ArrayList<>(List.of(java(), "-cp", jar.toString(),
                flow.toString(), AUTO_FLAG));
        // THE FLOW'S OWN SETTINGS, where it has a folder of its own (the installer gives
        // every flow one): its model, its DPI, its page limit - set for naming documents,
        // which is not what this agent's folder is set for.
        Path flowSettings = flow.getParent();
        if (flowSettings != null && Files.isDirectory(flowSettings.resolve("__JRock"))) {
            command.add("--working-dir");
            command.add(flowSettings.toString());
        }
        // Oldest first: the earlier name is the front pass, which the flow relies on.
        for (int i = document.size() - 1; i >= 0; i--) {
            command.add(document.get(i).file.toString());
        }
        later(() -> say("Filing " + document.size()
                + (document.size() == 1 ? " scan" : " scans (two passes)")
                + " through the doc inventory flow - its own JRock window will open."));
        String resultLine = runFlow(command, at);
        String name = valueIn(resultLine, "name=");
        String scanned = valueIn(resultLine, "scanned=");
        String files = valueIn(resultLine, "files=");
        return "Filed: " + name + "\nScanned: " + scanned + "\nFiles renamed: " + files
                + "\nAsk what it says by any part of that name.";
    }

    // THE FLOW, RUN AND READ: the command, started in dir, with its one result line
    // returned. Throws Stop with the reason when there is no result line to return.
    //
    // Shared by the two things here that end in a named document - a letter off the
    // scanner, and a document this agent was asked to keep - because naming is the
    // same job either way and the flow is the only thing that does it.
    // The doc inventory flow, started by hand with no document: it asks for one itself.
    // Not waited for and not timed - a person is choosing a file and watching it run -
    // but it is the flow that is running, so "File newest" waits its turn.
    private static void openFlow() {
        Process already = flowRunning;
        if (already != null && already.isAlive()) {
            say("The doc inventory flow is running already - one at a time.");
            return;
        }
        Thread starting = new Thread(() -> {
            try {
                Path flow = flow();
                List<String> command = new ArrayList<>(List.of(java(), "-cp",
                        jar().toString(), flow.toString()));
                // Its own folder's settings, as for a filed letter (see the filing above).
                if (flow.getParent() != null
                        && Files.isDirectory(flow.getParent().resolve("__JRock"))) {
                    command.add("--working-dir");
                    command.add(flow.getParent().toString());
                }
                Process p = new ProcessBuilder(command)
                        .directory(scanFolder().toFile())
                        .redirectErrorStream(true)
                        .redirectOutput(ProcessBuilder.Redirect.INHERIT)
                        .start();
                p.getOutputStream().close();
                flowRunning = p;
                later(() -> say("The doc inventory flow is open: choose the document in "
                        + "its file chooser."));
                int code = p.waitFor();
                later(() -> say("The doc inventory flow has closed"
                        + (code == 0 ? "." : " (exit code " + code + ").")));
            } catch (Stop stop) {
                later(() -> say("The doc inventory flow cannot start: " + stop.getMessage()));
            } catch (IOException ex) {
                later(() -> say("The doc inventory flow would not start: " + ex.getMessage()));
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }, "paper-docs-open-flow");
        starting.setDaemon(true);
        starting.start();
    }

    private static String runFlow(List<String> command, Path dir) {
        StringBuilder out = new StringBuilder();
        String resultLine = null;
        try {
            Process flowProcess = new ProcessBuilder(command)
                    .directory(dir.toFile())
                    .redirectErrorStream(true)
                    .start();
            flowRunning = flowProcess;
            flowProcess.getOutputStream().close();

            // THE CLOCK RUNS BESIDE THE READING, not after it.
            //
            // Reading the flow's output stops at the end of the stream, and a stream ends
            // when the process does - so a flow that will not exit is not slow here, it
            // is permanent: this thread never reaches the line that was supposed to time
            // it out, and every later request to this agent waits behind it. That is
            // precisely what a flow with a dialog up, or one leaving its window open, used
            // to do - the letter was filed, the result line was read and printed, and the
            // agent was wedged from then on.
            //
            // So the limit is enforced by a thread of its own that kills the process,
            // which ends the stream, which ends the read. Killing a flow is safe at any
            // point: it renames files one at a time and the model is asked before anything
            // is renamed, so what is lost is a conversion, never a half-renamed document.
            boolean[] overdue = { false };
            Thread clock = new Thread(() -> {
                try {
                    if (!flowProcess.waitFor(FLOW_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                        overdue[0] = true;
                        flowProcess.destroyForcibly();
                    }
                } catch (InterruptedException readingFinished) {
                    Thread.currentThread().interrupt();
                }
            }, "letters-flow-clock");
            clock.setDaemon(true);
            clock.start();
            try (java.io.BufferedReader r = new java.io.BufferedReader(
                    new java.io.InputStreamReader(flowProcess.getInputStream(),
                            StandardCharsets.UTF_8))) {
                for (String line; (line = r.readLine()) != null; ) {
                    out.append(line).append('\n');
                    System.out.println("flow: " + line);
                    if (line.startsWith(AUTO_RESULT)) resultLine = line;
                    String shown = line;
                    if (line.startsWith("Pass ") || line.startsWith("Renamed")
                            || line.startsWith("Finished") || line.startsWith("Stopped")) {
                        later(() -> say("Flow: " + shown));
                    }
                }
            }
            clock.interrupt();
            if (overdue[0]) {
                throw new Stop("the inventory flow took longer than "
                        + FLOW_TIMEOUT_MS / 60_000 + " minutes and was stopped.");
            }
            // The stream has ended, so the process is on its way out; this is the last
            // moment it could hold anything. A flow that printed its answer and then hung
            // on to the JVM is still answered for - the letter is filed, and saying so
            // matters more than the process - but it does not get to stay.
            if (!flowProcess.waitFor(FLOW_EXIT_MS, TimeUnit.MILLISECONDS)) {
                flowProcess.destroyForcibly();
                System.out.println("flow: it would not exit after its output ended - stopped.");
            }
        } catch (IOException ex) {
            throw new Stop("the inventory flow would not start: " + ex.getMessage());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new Stop("interrupted while the letter was being filed.");
        } finally {
            flowRunning = null;
        }

        if (resultLine == null) {
            String why = lastLine(out.toString());
            throw new Stop("the inventory flow did nothing"
                    + (why.isEmpty() ? "." : ": " + why));
        }
        return resultLine;
    }

    private static String valueIn(String line, String key) {
        int at = line.indexOf(key);
        if (at < 0) return "";
        int from = at + key.length();
        int to = line.indexOf(" ", from);
        String value = to < 0 ? line.substring(from) : line.substring(from, to);
        // "scanned=2026-10-11 22:31:02" has a space in the middle of its value.
        if (key.equals("scanned=") && to > 0 && to + 1 < line.length()) {
            int second = line.indexOf(" ", to + 1);
            value = second < 0 ? line.substring(from) : line.substring(from, second);
        }
        return value.trim();
    }

    private static String lastLine(String text) {
        String[] lines = text.trim().split("\n");
        return lines.length == 0 ? "" : lines[lines.length - 1].trim();
    }

    // The jar this agent is running with, off its own class path - which is how it was
    // started, and so the one jar that certainly works.
    private static Path jar() {
        for (String part : System.getProperty("java.class.path", "")
                .split(java.io.File.pathSeparator)) {
            if (part.toLowerCase(Locale.ROOT).endsWith(".jar")
                    && Files.isRegularFile(Paths.get(part))) {
                return Paths.get(part).toAbsolutePath().normalize();
            }
        }
        throw new Stop("this agent is not running with a jrock.jar on its class path, and "
                + "the inventory flow needs one.");
    }

    // The flow's own file: in Flows/ beside the jar, which is where the installer puts
    // it, or beside this agent for anybody who keeps them together.
    private static Path flow() {
        Path jar = jar();
        Path home = jar.getParent();
        List<Path> tries = new ArrayList<>();
        if (home != null) {
            // Its own folder first, as the installer lays flows out from 6.12.0 on, and
            // the shared Flows folder they were all in before that.
            tries.add(home.resolve("Flows").resolve(FLOW_FOLDER).resolve(FLOW));
            tries.add(home.resolve("Flows").resolve(FLOW));
            tries.add(home.resolve(FLOW));
        }
        tries.add(ownDirectory().resolve(FLOW));
        tries.add(ownDirectory().resolveSibling("flows").resolve(FLOW));
        for (Path at : tries) {
            if (Files.isRegularFile(at)) return at;
        }
        throw new Stop("could not find " + FLOW + " - looked in "
                + (home == null ? "" : home.resolve("Flows") + ", ") + ownDirectory()
                + ". That flow is what files a letter.");
    }

    private static String java() {
        String home = System.getProperty("java.home");
        for (String name : new String[] { "java.exe", "java" }) {
            Path at = Paths.get(home, "bin", name);
            if (Files.isRegularFile(at)) return at.toString();
        }
        return "java";
    }

    private static String footer(Path at) {
        return "Read from " + at + " - the documents folder, where scans arrive and kept "
                + "answers are saved.";
    }

    // ---- Listening -------------------------------------------------------------
    private static String listen() {
        try {
            server = new ServerSocket(PORT, 8, InetAddress.getLoopbackAddress());
        } catch (IOException ex) {
            return "Not listening on " + PORT + ": " + ex.getMessage()
                    + " - the window still works.";
        }
        Thread t = daemon(() -> {
            while (true) {
                try (Socket client = server.accept()) {
                    client.setSoTimeout(30_000);
                    serve(client);
                } catch (IOException ex) {
                    if (server == null || server.isClosed()) return;
                }
            }
        }, "jrock-paperdocs-listener");
        t.start();
        return "Listening on 127.0.0.1:" + PORT + " for #recent, #scans, #file, "
                + "#inventory and #print.";
    }

    // How long a request may be.
    //
    // Generous, because #save carries a whole document - a kept answer with its
    // headings, its lists and whatever length it happens to have.
    private static final int REQUEST_MAX = 1_000_000;

    // ONE REQUEST, DECODED AS UTF-8. The agents speak UTF-8 to each other, and a request
    // carries words: a letter's name, a question, a whole document. Reading it a byte at
    // a time into chars would be reading it as Latin-1, which turns the two bytes of a
    // Cyrillic letter into two characters of their own - "Ð¡" for "С" - and that then
    // goes to a model, into a file name, or into a saved file as the mojibake it has
    // become.
    //
    // Longer than REQUEST_MAX is refused rather than cut: half a document, saved under a
    // name that says it is the whole one, is worse than an error.
    private static String readRequest(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        for (int b; (b = in.read()) != -1; ) {
            if (b == '\n') break;
            if (bytes.size() >= REQUEST_MAX) {
                throw new IOException("the request is longer than " + REQUEST_MAX
                        + " bytes");
            }
            bytes.write(b);
        }
        return new String(bytes.toByteArray(), StandardCharsets.UTF_8)
                .replaceAll("\r$", "").trim();
    }

    private static void serve(Socket client) throws IOException {
        String request;
        try {
            request = readRequest(client.getInputStream());
        } catch (IOException tooLong) {
            String why = "Stopped: " + tooLong.getMessage() + ".";
            client.getOutputStream().write(why.getBytes(StandardCharsets.UTF_8));
            client.getOutputStream().flush();
            later(() -> say(why));
            return;
        }
        later(() -> say("Asked: " + request));
        String out;
        try {
            out = answer(request);
        } catch (Stop stop) {
            out = "Stopped: " + stop.getMessage();
        } catch (RuntimeException ex) {
            out = "Stopped: " + ex;
        }
        OutputStream os = client.getOutputStream();
        os.write(out.getBytes(StandardCharsets.UTF_8));
        os.flush();
        String shown = out;
        later(() -> show(shown));
    }

    // ---- The window ------------------------------------------------------------
    private static final java.awt.Color BACKGROUND = new java.awt.Color(0xF4F5F7);
    private static final java.awt.Color MUTED = new java.awt.Color(0x6B7280);

    private static void showWindow() {
        window = new javax.swing.JFrame("JRock - Paper docs");
        window.setDefaultCloseOperation(javax.swing.WindowConstants.DISPOSE_ON_CLOSE);
        window.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosed(java.awt.event.WindowEvent e) {
                ServerSocket s = server;
                server = null;
                if (s != null) {
                    try { s.close(); } catch (IOException ignored) { }
                }
            }
        });

        java.awt.Font base = javax.swing.UIManager.getFont("Label.font");
        if (base == null) base = new java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.PLAIN, 13);
        java.awt.Font small = base.deriveFont(java.awt.Font.PLAIN, 12f);
        java.awt.Font fixed = new java.awt.Font(java.awt.Font.MONOSPACED, java.awt.Font.PLAIN, 12);

        folderField = new javax.swing.JTextField(documentsFolder().toString(), 12);
        folderField.setFont(small);
        folderField.setToolTipText("The one folder: where the scanner writes its PDFs, and "
                + "where kept answers are saved");
        // "...", as a file chooser's button is drawn beside a path: the window is one of
        // a dashboard of them, and "Browse..." was the widest thing on its row.
        javax.swing.JButton browse = new javax.swing.JButton("\u2026");
        browse.setToolTipText("Browse for the documents folder");
        browse.addActionListener(e -> {
            javax.swing.JFileChooser chooser = new javax.swing.JFileChooser();
            chooser.setDialogTitle("The documents folder");
            chooser.setFileSelectionMode(javax.swing.JFileChooser.DIRECTORIES_ONLY);
            if (Files.isDirectory(documentsFolder())) {
                chooser.setCurrentDirectory(documentsFolder().toFile());
            }
            if (chooser.showOpenDialog(window) == javax.swing.JFileChooser.APPROVE_OPTION) {
                folderField.setText(chooser.getSelectedFile().getAbsolutePath());
                useFolder();
            }
        });
        javax.swing.JButton use = new javax.swing.JButton("Use");
        use.addActionListener(e -> useFolder());
        folderField.addActionListener(e -> useFolder());

        javax.swing.JPanel folderButtons = new javax.swing.JPanel(new java.awt.FlowLayout(
                java.awt.FlowLayout.LEFT, 6, 0));
        folderButtons.setOpaque(false);
        folderButtons.add(browse);
        folderButtons.add(use);

        javax.swing.JPanel folderRow = new javax.swing.JPanel(new java.awt.BorderLayout(8, 0));
        folderRow.setOpaque(false);
        javax.swing.JLabel folderLabel = new javax.swing.JLabel("Folder:");
        folderLabel.setToolTipText("The documents folder");
        folderRow.add(folderLabel, java.awt.BorderLayout.WEST);
        folderRow.add(folderField, java.awt.BorderLayout.CENTER);
        folderRow.add(folderButtons, java.awt.BorderLayout.EAST);

        // THE FLOW THIS AGENT FILES WITH, said and offered: filing a letter is the doc
        // inventory flow's work (samples/flows/JRockDocInventory.java), and this button
        // starts it the way a person would, with no document named - it asks for one in
        // a file chooser opened in the documents folder, and then runs in its own JRock
        // window. "File newest" below runs the same flow on the newest scan by itself.
        javax.swing.JButton flowButton = new javax.swing.JButton("Doc inventory flow\u2026");
        flowButton.setToolTipText("Start the doc inventory flow yourself: it asks which "
                + "document to file, in the documents folder, and runs in a JRock window "
                + "of its own");
        flowButton.addActionListener(e -> openFlow());
        javax.swing.JLabel flowLabel = new javax.swing.JLabel("Files with:");
        flowLabel.setForeground(MUTED);
        javax.swing.JPanel flowRow = new javax.swing.JPanel(new java.awt.FlowLayout(
                java.awt.FlowLayout.LEFT, 6, 0));
        flowRow.setOpaque(false);
        flowRow.setBorder(javax.swing.BorderFactory.createEmptyBorder(4, 0, 4, 0));
        flowRow.add(flowLabel);
        flowRow.add(flowButton);

        javax.swing.JPanel asks = new javax.swing.JPanel(new java.awt.FlowLayout(
                java.awt.FlowLayout.LEFT, 6, 0));
        asks.setOpaque(false);
        // "Newest" is the newest few documents however long ago they arrived, so the
        // letter scanned last night is still at the top in the morning.
        for (String[] ask : new String[][] { { "Newest", "#recent" },
                                             { "All", "#documents" },
                                             { "Scans", "#scans" },
                                             { "Filed", "#filed" },
                                             { "File newest", "#inventory" } }) {
            javax.swing.JButton b = new javax.swing.JButton(ask[0]);
            b.setToolTipText("Asks what another agent would: " + ask[1]);
            String request = ask[1];
            b.addActionListener(e -> ask(request));
            asks.add(b);
        }
        javax.swing.JTextField nameField = new javax.swing.JTextField(9);
        nameField.setToolTipText("Part of a filed letter's name");
        javax.swing.JButton read = new javax.swing.JButton("Read\u2026");
        read.setToolTipText("What does it say: the text of the letter named");
        java.awt.event.ActionListener readIt = e -> {
            String typed = nameField.getText().trim();
            if (typed.isEmpty()) {
                say("Type part of a letter's name first.");
                return;
            }
            ask("#file " + typed);
        };
        read.addActionListener(readIt);
        nameField.addActionListener(readIt);
        // THE TWO THAT NEED A NAME TYPED GO ON A ROW OF THEIR OWN. One row of six
        // buttons, two more buttons and a field set this window's smallest width at over
        // a thousand pixels - a window that cannot be put beside anything, for a list of
        // file names. Two rows cost one row's height and take three hundred pixels off
        // the width.
        javax.swing.JPanel named = new javax.swing.JPanel(new java.awt.FlowLayout(
                java.awt.FlowLayout.LEFT, 6, 0));
        named.setOpaque(false);
        named.add(new javax.swing.JLabel("Name:"));
        named.add(nameField);
        named.add(read);
        // Printing takes a NAME and has no button of its own for "the newest", which
        // #print still answers: a row of buttons is one stray click away from paper, and
        // the request that spends it should be one somebody typed.
        javax.swing.JButton print = new javax.swing.JButton("Print\u2026");
        print.setToolTipText("Print that document on the default printer, in the best "
                + "kind there is of it");
        print.addActionListener(e -> {
            String typed = nameField.getText().trim();
            if (typed.isEmpty()) {
                say("Type part of a document's name first - printing uses paper, so it "
                        + "prints what was named and nothing by default.");
                return;
            }
            ask("#print " + typed);
        });
        named.add(print);

        result = new javax.swing.JTextArea(7, 36);
        result.setFont(fixed);
        result.setEditable(false);
        result.setLineWrap(true);
        result.setWrapStyleWord(true);
        javax.swing.JScrollPane scroll = new javax.swing.JScrollPane(result);
        scroll.setBorder(javax.swing.BorderFactory.createTitledBorder(
                "What an agent is told"));

        // A WRAPPING TEXT AREA AND NOT A LABEL, for two reasons that both ended up on
        // the operator's screen. A label wraps only if the HTML gives it a width in CSS
        // pixels, and Swing scales those by the display: "width:720px" asked for 939
        // device pixels on a 130% screen where the window had 818 to give, so the text
        // was cut off on the right. And a file name here is seventy characters with no
        // space in it, which Swing's HTML cannot break at all. A text area wraps to the
        // width it actually HAS, and breaks inside a word when a word is wider than that.
        status = new javax.swing.JTextArea(1, 1);
        status.setFont(small);
        status.setForeground(MUTED);
        status.setBorder(javax.swing.BorderFactory.createEmptyBorder(4, 2, 4, 2));
        status.setEditable(false);
        status.setOpaque(false);
        status.setFocusable(false);
        status.setLineWrap(true);
        status.setWrapStyleWord(true);

        listening = new javax.swing.JLabel(" ");
        listening.setFont(small);
        listening.setForeground(MUTED);
        listening.setBorder(javax.swing.BorderFactory.createEmptyBorder(4, 2, 0, 2));

        javax.swing.JPanel north = new javax.swing.JPanel();
        north.setLayout(new javax.swing.BoxLayout(north, javax.swing.BoxLayout.Y_AXIS));
        north.setOpaque(false);
        for (javax.swing.JComponent row : new javax.swing.JComponent[] {
                folderRow, flowRow, asks, named }) {
            row.setAlignmentX(0f);
            row.setMaximumSize(new java.awt.Dimension(Integer.MAX_VALUE,
                    row.getPreferredSize().height));
            north.add(row);
        }
        // The status line is NOT capped at the height it has while the window is being
        // built, which is the height of the single space in it. It grows to the lines its
        // sentence needs, and the list below gives up the room.
        status.setAlignmentX(0f);
        north.add(status);

        javax.swing.JPanel content = new javax.swing.JPanel(new java.awt.BorderLayout());
        content.setBackground(BACKGROUND);
        content.setBorder(javax.swing.BorderFactory.createEmptyBorder(10, 12, 8, 12));
        content.add(north, java.awt.BorderLayout.NORTH);
        content.add(scroll, java.awt.BorderLayout.CENTER);
        content.add(listening, java.awt.BorderLayout.SOUTH);
        window.setContentPane(content);

        window.pack();
        window.setMinimumSize(new java.awt.Dimension(WINDOW_MIN_W, WINDOW_MIN_H));
        // Where it was last left, if it was (see JRock.automationRememberWindow).
        if (!JRock.automationRememberWindow(window, ownDirectory().resolve(SETTINGS))) {
            window.setLocationRelativeTo(null);
        }
        window.setVisible(true);
        // NOTHING THAT CAN BE CHANGED HAS THE FOCUS WHEN THIS OPENS. Swing gives it to
        // the first focusable component, which in these windows is a field, a checkbox or
        // a button - a setting one stray keypress away from being something else, with a
        // caret blinking in it as an invitation. The root pane takes it instead: it has no
        // key bindings of its own, so a keypress does nothing at all, and Tab still steps
        // into the window the usual way. Done in a later() so it happens AFTER Swing has
        // handed the focus out on activation.
        window.getRootPane().setFocusable(true);
        later(() -> window.getRootPane().requestFocusInWindow());
        ask("#recent");
    }

    private static void useFolder() {
        String typed = folderField.getText().trim();
        if (typed.isEmpty()) {
            say("No folder set.");
            return;
        }
        folder = Paths.get(typed).toAbsolutePath().normalize();
        folderField.setText(folder.toString());
        writeSettings();
        ask("#recent");
    }

    private static void ask(String request) {
        say("Asked: " + request);
        daemon(() -> {
            String out;
            try {
                out = answer(request);
            } catch (Stop stop) {
                out = "Stopped: " + stop.getMessage();
            } catch (RuntimeException ex) {
                out = "Stopped: " + ex;
            }
            String shown = out;
            later(() -> show(shown));
        }, "jrock-paperdocs-ask").start();
    }

    private static void show(String text) {
        result.setText(text);
        result.setCaretPosition(0);
    }

    private static void say(String text) {
        status.setText(text);
        // How tall a wrapped line is depends on how wide it is allowed to be, so the area
        // is pinned to the width it HAS before the layout is asked again - otherwise the
        // row keeps the height it had for the sentence before this one. Width 0 means the
        // window has not been laid out yet, and then there is nothing to re-measure.
        int wide = status.getWidth();
        if (wide > 0) status.setSize(wide, Short.MAX_VALUE);
        status.revalidate();
        System.out.println(text);
    }

    private static boolean readable(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        for (String ext : READABLE) {
            if (name.endsWith(ext)) return true;
        }
        return false;
    }

    // ---- Keeping a document ------------------------------------------------------
    // Markdown in, a named document in the documents folder out.
    //
    // WHY THIS AGENT. Documents are what it is for: a kept answer lands in the folder
    // the operator synchronises, named by the same flow that names a scanned letter, and
    // the markdown travels between two agents as every other document here does.
    //
    // The route is the markdown ONTO THE DISK and then the flow, which is the only thing
    // here that turns one kind of document into another. The agent writes the text it was
    // handed to a .txt, where anybody can see it; the flow takes a .txt standing on its
    // own as a document in its own right, exports it as a DOCX with its pictures placed,
    // and names both files.
    //
    // A .txt and not a .md: markdown and plain text are both human readable, the exporter
    // lays out whichever it finds, and one text extension is enough for everything
    // downstream.
    private static String save(String markdown) {
        String words = markdown == null ? "" : markdown.trim();
        if (words.isEmpty()) {
            throw new Stop("#save wants the document itself, as markdown, after the "
                    + "command.");
        }
        Path at = scanFolder();
        String stamp = java.time.LocalDateTime.now()
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm"));
        Path file = free(at, "saved-" + stamp, TEXT_EXT);
        try {
            Files.write(file, words.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ex) {
            throw new Stop("could not write " + file + ": " + ex.getMessage());
        }
        later(() -> say("Wrote " + file.getFileName() + " - making the document and "
                + "naming it now, through the doc inventory flow."));

        // The flow: the DOCX, the text, and the name. A failure here is not a save that
        // failed - the markdown is on the disk either way, and the answer says so.
        String named = file.getFileName().toString();
        try {
            List<String> command = new ArrayList<>(List.of(java(), "-cp",
                    jar().toString(), flow().toString(), AUTO_FLAG, file.toString()));
            String renamed = valueIn(runFlow(command, at), "name=");
            if (!renamed.isEmpty()) named = renamed + ".docx";
        } catch (Stop stop) {
            return "The markdown is in " + at.getFileName() + " as " + named + ", but no "
                    + "document was made of it: " + stop.getMessage();
        }
        return "Saved in " + at.getFileName() + " as " + named + ".";
    }

    // A name in dir that is not taken: "<stem><ext>", or the same with -2, -3...
    private static Path free(Path dir, String stem, String ext) {
        Path file = dir.resolve(stem + ext);
        for (int n = 2; Files.exists(file) && n < 100; n++) {
            file = dir.resolve(stem + "-" + n + ext);
        }
        return file;
    }

    // ---- Printing one, on paper --------------------------------------------------
    // A document, on paper, by the DESKTOP'S OWN PRINT ACTION - the same thing as
    // right-clicking the file in Explorer and choosing Print. Nothing here lays out a
    // page: the program that owns the kind does it, on whichever printer the operator has
    // set as the default, so a PDF prints as its reader prints it and a DOCX as Word does.
    //
    // Nothing named, or "the last one", is the NEWEST document, whenever it arrived.
    //
    // WHICH FILE, when a document is several of them: the best kind there is of it, the
    // PDF first - see PRINTABLE and Doc.main. Printing the .txt beside a filed letter
    // would be the right document in the wrong form, which is a sheet of paper nobody
    // asked for.
    private static String print(String asked) {
        Path at = scanFolder();
        StringBuilder why = new StringBuilder();
        Doc doc = pick(documentsIn(at), asked.isBlank() ? "last" : asked, "printed",
                d -> printable(d.main().file), why);
        if (doc == null) return why.toString();
        return printFile(doc.main().file);
    }

    private static boolean printable(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        for (String ext : PRINTABLE) {
            if (name.endsWith(ext)) return true;
        }
        return false;
    }

    // The file's whole path with its extension taken off, which is what makes two kinds
    // of one document one key - and keeps two documents of the same name in different
    // folders apart.
    private static String withoutExtension(Path file) {
        String path = file.toAbsolutePath().normalize().toString();
        int dot = path.lastIndexOf('.');
        int slash = Math.max(path.lastIndexOf('\\'), path.lastIndexOf('/'));
        return dot > slash ? path.substring(0, dot) : path;
    }

    private static String nameOf(String path) {
        Path name = Paths.get(path).getFileName();
        return name == null ? path : name.toString();
    }

    // THE PRINT VERB, and not a page this agent draws. Java's own desktop print IS that
    // verb on Windows, so it is what is tried first: no process to start, no path to
    // quote, and exactly the action the context menu performs.
    //
    // The shell is then asked directly for the kinds the desktop will not take, by the
    // verb's name, which is the same route by another door.
    private static String printFile(Path file) {
        later(() -> say("Printing " + file.getFileName() + " - the default print action "
                + "for that kind of file, on the default printer."));
        try {
            if (java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop()
                    .isSupported(java.awt.Desktop.Action.PRINT)) {
                java.awt.Desktop.getDesktop().print(file.toFile());
                return sentToPrinter(file);
            }
        } catch (IOException | RuntimeException ex) {
            // Nothing claims the print verb for this kind, or the desktop would not take
            // it. The shell is asked below, and its complaint is the one reported.
        }

        List<String> command;
        if (windows()) {
            // The verb by name. The path goes in single quotes with any of its own
            // doubled, which is PowerShell's escape, so a file called "O'Brien.pdf"
            // prints rather than ending the string early.
            command = List.of("powershell", "-NoProfile", "-Command",
                    "Start-Process -FilePath '"
                            + file.toAbsolutePath().toString().replace("'", "''")
                            + "' -Verb Print");
        } else if (mac()) {
            command = List.of("lpr", file.toAbsolutePath().toString());
        } else {
            command = List.of("lp", file.toAbsolutePath().toString());
        }
        try {
            Process shell = new ProcessBuilder(command)
                    .redirectErrorStream(true)
                    .start();
            shell.getOutputStream().close();
            if (!shell.waitFor(PRINT_HANDOVER_MS, TimeUnit.MILLISECONDS)) {
                shell.destroyForcibly();
                throw new Stop("the print command for " + file.getFileName() + " did not "
                        + "finish within " + PRINT_HANDOVER_MS / 1000 + " seconds.");
            }
            // Read AFTER it has gone, which is safe here and keeps this to one thread:
            // handing a file to the shell says nothing at all when it works and a line
            // or two of complaint when it does not.
            String said = new String(shell.getInputStream().readAllBytes(),
                    StandardCharsets.UTF_8);
            if (shell.exitValue() != 0) {
                String why = lastLine(said);
                throw new Stop("printing " + file.getFileName() + " failed"
                        + (why.isEmpty() ? "." : ": " + why));
            }
        } catch (IOException ex) {
            throw new Stop("could not print " + file.getFileName() + ": " + ex.getMessage());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new Stop("interrupted while " + file.getFileName() + " was being sent to "
                    + "the printer.");
        }
        return sentToPrinter(file);
    }

    // What the asking agent is told: the file that went, so the operator hears WHICH kind
    // of the document was printed, and where the paper is coming from.
    private static String sentToPrinter(Path file) {
        return "Printing " + file.getFileName() + " - it was "
                + "handed to the program that owns that kind of file with the default "
                + "print action, as right-clicking it and choosing Print does. The pages "
                + "come out of the default printer.";
    }

    // ---- A document, read out --------------------------------------------------
    // The text of one file: itself when it is text, and otherwise the .txt the doc
    // inventory flow writes beside it - the flow being run first if nobody has.
    //
    // WHY THE FLOW AND NOT A MODEL OF THIS AGENT'S OWN. One route to "what does this
    // say", for a scan and for a document alike: the flow converts, names and writes the
    // text, and this agent reads files. So a document asked about twice is converted
    // once, the conversion is the one a letter gets, the text stays on the disk where the
    // operator can see what was read, and nothing here needs a key, a model or a window
    // of its own.
    //
    // The flow takes a PDF, a DOCX, an RTF, a TXT or an image, and nothing else - which
    // is now also exactly what this agent will read out (see READABLE).
    private static Path textFor(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(TEXT_EXT) || name.endsWith(".md")) return file;
        Path beside = textOf(file);
        if (Files.isRegularFile(beside)) return beside;      // filed before, by anybody

        Path dir = file.toAbsolutePath().getParent();
        if (dir == null) throw new Stop(file + " is not in a folder this can work in.");
        later(() -> say("Reading " + file.getFileName() + " through the doc inventory flow "
                + "- its own JRock window will open."));
        List<String> command = new ArrayList<>(List.of(java(), "-cp", jar().toString(),
                flow().toString(), AUTO_FLAG, file.toString()));
        String named = valueIn(runFlow(command, dir), "name=");
        if (named.isEmpty()) {
            throw new Stop("the flow did not say what it filed " + file.getFileName()
                    + " as, so there is no text to read.");
        }
        // The flow RENAMES every file of the document to the name it chose, so the text
        // to read is beside the new name and not the old one.
        Path text = dir.resolve(named + TEXT_EXT);
        if (!Files.isRegularFile(text)) {
            throw new Stop("the flow filed it as " + named + " but left no " + TEXT_EXT
                    + " beside it.");
        }
        return text;
    }

    // "letter" for a document with a scan in it, "document" for anything else: the kind
    // tells the asking agent how to talk about it.
    private static String kindOf(Doc doc) {
        return doc.scan() ? "letter" : "document";
    }

    private static String read(Path file) {
        try {
            return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            return null;
        }
    }

    // ---- Settings --------------------------------------------------------------
    private static void readSettings() {
        Path file = ownDirectory().resolve(SETTINGS);
        if (!Files.isRegularFile(file)) return;
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String text = line.trim();
                if (text.startsWith(SETTINGS_KEY)) {
                    String at = text.substring(SETTINGS_KEY.length()).trim();
                    if (!at.isEmpty()) folder = Paths.get(at);
                }
            }
        } catch (IOException ex) {
            System.out.println("Could not read " + file + ": " + ex.getMessage());
        }
    }

    private static void writeSettings() {
        Path file = ownDirectory().resolve(SETTINGS);
        String out = "' JRock paper docs agent\n"
                + (folder == null ? "" : SETTINGS_KEY + folder + "\n")
                + JRock.automationWindowLine(file);   // where the window was, kept
        try {
            Files.write(file, out.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ex) {
            say("Could not remember the folder in " + file + ": " + ex.getMessage());
        }
    }

    // ---- Plumbing --------------------------------------------------------------
    private static Path ownDirectory() {
        String source = System.getProperty("jdk.launcher.sourcefile");
        if (source != null && !source.isBlank()) {
            Path parent = Paths.get(source).toAbsolutePath().normalize().getParent();
            if (parent != null) return parent;
        }
        try {
            java.security.CodeSource code =
                    JRockPaperDocs.class.getProtectionDomain().getCodeSource();
            if (code != null && code.getLocation() != null) {
                Path at = Paths.get(code.getLocation().toURI()).toAbsolutePath().normalize();
                Path parent = Files.isDirectory(at) ? at : at.getParent();
                if (parent != null) return parent;
            }
        } catch (RuntimeException | java.net.URISyntaxException ignore) {
            // The working directory it is, then.
        }
        return Paths.get("").toAbsolutePath().normalize();
    }

    private static boolean windows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    private static boolean mac() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac");
    }

    private static Thread daemon(Runnable what, String name) {
        Thread t = new Thread(what, name);
        t.setDaemon(true);
        return t;
    }

    private static void onEdt(Runnable what) {
        try {
            javax.swing.SwingUtilities.invokeAndWait(what);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (java.lang.reflect.InvocationTargetException ex) {
            System.out.println("Failed on the event thread: " + ex.getCause());
        }
    }

    private static void later(Runnable what) {
        javax.swing.SwingUtilities.invokeLater(what);
    }

    private static final class Stop extends RuntimeException {
        private static final long serialVersionUID = 1L;

        Stop(String why) {
            super(why);
        }
    }

    private JRockPaperDocs() {
    }
}
