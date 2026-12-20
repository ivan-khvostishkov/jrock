// A JRock flow (one run, on something you point it at): one document in, its plain-text
// twin out - <name>.txt beside it, laid out for a fixed-width page with ASCII tables.
//
// Run it the way JRock itself runs - no build step, no Maven, one file - with the jar on
// the class path:
//
//     java -cp jrock.jar JRockDocToAscii.java [--working-dir <dir>] [--prompts-dir <dir>]
//                                            [--auto] [document]
//
// Without the document it asks for one in a file chooser, opened in the folder this was
// started in - which, from the right-click menu, is the folder that was clicked. CANCEL
// THAT CHOOSER AND THE JROCK WINDOW OPENS ANYWAY, with nothing run and no automation on
// it. The prompt it needs it finds beside itself, in whichever folder this file is in.
//
// The jar, the flags and the typed static calls are as samples/flows/JRockDocInventory.java's
// opening comment describes them, which is true of every agent and every flow.
//
// What this one does is one pass:
//
//   1. jrock-prompt-doc-to-ascii.txt + the document -> the whole document as plain text,
//      saved as <name>.txt beside it (<name>-2.txt when that is taken).
//
// A FLOW OF ITS OWN, AND NOT A STEP INSIDE THE INVENTORY, for one reason: the two want
// different things from the folder they run in. The plain text is the WHOLE document laid
// out page by page, so a PDF wants every page as an image, at a DPI that keeps small print
// readable, and a model that copies text exactly; the inventory names a document and
// fills in who it is from, which the first pages and a cheaper model do as well. Each
// flow has its own folder and its own __JRock (the installer gives it one), so "Include a
// PDF as", the images DPI, the page limit and the model are set for each separately.
//
// The inventory calls this one, as a process of its own with --auto, for its plain-text
// pass: --auto asks nothing, shows no dialog, prints one line beginning AUTO-RESULT with
// the file it wrote, and ends the process - the same contract the paper docs agent has
// with the inventory.

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public final class JRockDocToAscii {

    // The prompt, expected beside this file.
    private static final String PROMPT_ASCII = "jrock-prompt-doc-to-ascii.txt";

    // What the plain text is called: <name>.txt beside the original - the document's own
    // name, because it is the same document in another format and not a part of it.
    private static final String TARGET_EXTENSION = ".txt";

    // --auto: nobody is watching. Nothing is asked, no dialog is shown, the result is
    // the one line below, and the process ends when it is done (see main).
    private static final String AUTO_FLAG = "--auto";
    private static final String AUTO_RESULT = "AUTO-RESULT";

    // JRock's own flags, spelled out here because this automation both reads them and
    // passes them on (see parseArgs).
    private static final String WORKING_DIR_FLAG = "--working-dir";
    private static final String PROMPTS_DIR_FLAG = "--prompts-dir";

    // The folder this process was started in, which is where the file chooser opens.
    //
    // Not the working directory, and that is the whole point: --working-dir names the
    // folder whose model, DPI and key this run uses, one folder set up once and usually
    // nowhere near the document, so a chooser opening there opens in the one folder the
    // answer is certainly not in. Explorer runs a right-click command IN the folder it
    // was clicked in, so this is that folder - no flag needed, and nothing to pass on.
    //
    // Read once, here, and held: JRock's own --working-dir handling sets the user.dir
    // property, and Paths.get("").toAbsolutePath() reads that property every time it is
    // called, so asking later would answer with the settings folder instead.
    private static final Path STARTED_IN = Paths.get("").toAbsolutePath().normalize();

    // Starting a JVM's worth of Swing and fetching the model list, on a cold machine.
    private static final long READY_TIMEOUT_MS = 120_000;

    // A whole document set out as text is a long answer, and a long answer takes its
    // time. Generous on purpose: the failure this guards against is a request that
    // never comes back, and a minute either way is cheaper than giving up on an answer
    // that was on its way.
    private static final long REPLY_TIMEOUT_MS = 20 * 60_000;

    // The extensions this automation knows how to hand to JRock, by the include kind they
    // are handed under. Text is deliberately wider than JRock's own "Text files as is"
    // filter (.md and .log are here): the filter is a convenience in a dialog, while the
    // include itself reads any text file, and a Markdown note or an HTML page set out for
    // a fixed-width page is exactly what this flow is for.
    private static final String[] TEXT_EXTENSIONS =
            { "txt", "md", "csv", "json", "html", "htm", "log" };
    private static final String[] IMAGE_EXTENSIONS =
            { "png", "jpg", "jpeg", "gif", "webp" };

    // Why an automation stopped, said in one sentence and shown in one dialog.
    //
    // A RuntimeException so the steps below read as the sequence they are rather than as
    // a ladder of if-blocks: every automation API call returns null for "fine" and a
    // sentence for "not fine", and check() turns the second into one of these.
    private static final class Stop extends RuntimeException {
        private static final long serialVersionUID = 1L;   // never leaves this JVM
        Stop(String why) { super(why); }
    }

    public static void main(String[] args) {
        boolean auto = java.util.Arrays.asList(args).contains(AUTO_FLAG);
        String summary = null;
        String stopped = null;
        try {
            summary = run(args);
        } catch (Stop stop) {
            stopped = stop.getMessage();
        } catch (Exception ex) {
            stopped = ex.getClass().getSimpleName() + ": " + ex.getMessage();
        }

        // Nothing to say: the chooser was cancelled, so nothing was run - and the
        // window that was opened instead (see run) is the operator's now.
        if (summary == null && stopped == null) return;

        // The prompt becomes editable again and Send is released whatever happened - an
        // automation that failed must not leave the window locked. A no-op if it never
        // got as far as taking it.
        JRock.automationEnd(stopped == null ? summary : "stopped - " + stopped);
        if (stopped == null) {
            System.out.println("Finished: " + summary);
            if (!auto) {
                tell("Finished.\n\n" + summary, "Plain text finished",
                        javax.swing.JOptionPane.INFORMATION_MESSAGE);
            }
        } else {
            System.out.println("Stopped: " + stopped);
            if (!auto) {
                tell("The automation stopped:\n\n" + stopped
                        + "\n\nThe JRock log says where it got to.",
                        "Automation stopped", javax.swing.JOptionPane.ERROR_MESSAGE);
            }
        }

        // --auto ENDS THE PROCESS: whoever started this is waiting for it to end, and a
        // JVM with a window open does not end by itself (see JRockDocInventory's main).
        if (auto) {
            try {
                javax.swing.JFrame open = JRock.automationWindow();
                if (open != null) onEdt(open::dispose);
            } catch (RuntimeException closingAnyway) {
                // The window is going with the process in the next line regardless.
            }
            System.exit(stopped == null ? 0 : 1);
        }
    }

    // The one pass, start to finish. Returns what to report, or null when there was
    // nothing to do; throws Stop with the reason for anything else.
    private static String run(String[] args) throws IOException {
        Args told = parseArgs(args);
        Path here = ownDirectory();
        System.out.println("Automation directory: " + here);
        System.out.println("Working directory:    " + told.workingDir);
        System.out.println("Chooser opens in:     " + told.chooserStart());
        System.out.println("Driving JRock from:   " + jrockCame());
        Path prompt = mustExist(here.resolve(PROMPT_ASCII));

        // The document. Asked for before JRock is started, so a cancelled chooser leaves
        // nothing behind at all - and never asked for under --auto, where nobody is there.
        Path document = told.document;
        if (document == null && told.auto) {
            throw new Stop(AUTO_FLAG + " needs the document on the command line.");
        }
        if (document == null) document = chooseDocument(told.chooserStart());
        if (document == null) {
            // CANCELLED IS NOT "NOTHING TO DO": the window opens with no automation on it,
            // the operator's to use (see JRockTranslateToEnglish for the why).
            System.out.println("No document chosen - opening the JRock window instead.");
            JRock.main(told.forJRock.toArray(new String[0]));
            check(JRock.automationAwaitReady(READY_TIMEOUT_MS));
            return null;
        }
        if (!Files.isRegularFile(document)) throw new Stop("not a file: " + document);

        // Before the window, not after: an extension nobody can include is a stop worth
        // reaching in a second, and it says which ones would have worked.
        String kind = includeKind(document);
        System.out.println("Document: " + document + " (as \"" + kind + "\")");

        // ---- Start JRock and wait for it to be usable ----------------------
        JRock.main(told.forJRock.toArray(new String[0]));
        check(JRock.automationAwaitReady(READY_TIMEOUT_MS));
        check(JRock.automationBegin("plain text of " + document.getFileName()));

        // ---- The pass: the document as plain text ---------------------------
        // Included as this folder says - a PDF as page images or as text, every page or
        // the first few, at this folder's DPI - which is the reason this flow has a
        // folder of its own (see the opening comment). The prompt covers either.
        System.out.println("Pass: " + PROMPT_ASCII);
        check(JRock.automationLoadPrompt(prompt));
        dropPlaceholders();
        check(JRock.automationInclude(document));
        String text = reply(JRock.automationSend(REPLY_TIMEOUT_MS));
        if (text.isBlank()) throw new Stop("the reply was empty.");

        Path target = free(document.getParent(), stem(document), TARGET_EXTENSION);
        Files.write(target, text.getBytes(StandardCharsets.UTF_8));
        System.out.println("Wrote " + target);
        // The one line a caller reads out of all this output: the file, last on the line
        // so a path with spaces in it is read whole.
        if (told.auto) System.out.println(AUTO_RESULT + " file=" + target);
        return "wrote " + target.getFileName();
    }

    // ---- The command line --------------------------------------------------
    // What this automation was told, sorted into what JRock is to be started with and
    // what this automation keeps for itself.
    //
    // The division matters in one direction in particular: the flags are passed on, and
    // the bare argument is NOT. JRock reads a bare argument as a prompt file to load, so
    // handing it the document would load the document as the prompt and leave nothing to
    // work on. The working directory is kept as well as passed on, because the file
    // chooser opens in it.
    private static final class Args {
        private final java.util.List<String> forJRock = new java.util.ArrayList<>();
        private Path workingDir = STARTED_IN;
        private Path document = null;
        private boolean auto = false;

        // Where the file chooser opens: the folder this process was started in (see
        // STARTED_IN), falling back to the working directory if that folder has since
        // gone - a chooser must open somewhere.
        private Path chooserStart() {
            return Files.isDirectory(STARTED_IN) ? STARTED_IN : workingDir;
        }
    }

    // Both spellings of a flag - "--working-dir <dir>" and "--working-dir=<dir>" - as
    // JRock itself accepts both. A flag this automation does not know goes through
    // untouched: JRock may know it, and a launcher that grew a flag should not have to
    // wait for every agent to be edited.
    private static Args parseArgs(String[] args) {
        Args parsed = new Args();
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (arg == null || arg.isBlank()) continue;
            String flag = flagOf(arg);
            if (flag.equals(WORKING_DIR_FLAG) || flag.equals(PROMPTS_DIR_FLAG)) {
                String value = valueOf(arg);
                if (value == null) {
                    if (i + 1 >= args.length) {
                        throw new Stop(flag + " needs a directory after it.");
                    }
                    value = args[++i];
                    parsed.forJRock.add(flag);
                    parsed.forJRock.add(value);
                } else {
                    parsed.forJRock.add(arg);   // one word, passed on as one word
                }
                if (flag.equals(WORKING_DIR_FLAG)) {
                    Path dir = dirOrNull(value);
                    if (dir != null) parsed.workingDir = dir;
                }
            } else if (flag.equals(AUTO_FLAG)) {
                parsed.auto = true;
            } else if (arg.startsWith("-")) {
                parsed.forJRock.add(arg);
            } else if (parsed.document == null) {
                parsed.document = documentPath(arg);
            } else {
                throw new Stop("one document at a time, and two were given:\n\n"
                        + parsed.document + "\n" + arg);
            }
        }
        return parsed;
    }

    // The document argument as a path, or a stop saying why that text is not one.
    //
    // Worth its own sentence rather than an InvalidPathException out of a stack trace,
    // because the reason is nothing to do with this automation: on Windows the arguments
    // reaching main are decoded with the system ANSI code page, so a path holding a
    // character that code page has no room for - a Cyrillic name on a Western install -
    // arrives with a literal '?' in place of it, and '?' is illegal in a path. Nobody
    // can put those characters back; the chooser is the way round it, and the message
    // says so.
    private static Path documentPath(String value) {
        try {
            return Paths.get(value).toAbsolutePath().normalize();
        } catch (java.nio.file.InvalidPathException bad) {
            throw new Stop("Windows could not put this file name on the command line - a "
                    + "character in it has no place in the system code page, so it "
                    + "arrived as '?':\n\n    " + value + "\n\nTo fix it for good: Region "
                    + "settings > Administrative > Change system locale... > tick \"Beta: "
                    + "Use Unicode UTF-8 for worldwide language support\" and restart "
                    + "Windows.\n\nOr right-click the FOLDER instead and pick the file in "
                    + "the chooser, which never goes through a command line.");
        }
    }

    // A directory argument, or null when that text is no path at all (same reason as
    // above). Null rather than a stop: a flag whose folder cannot be read is a worse
    // chooser, not a reason to give up on the document (and JRock reports its own flags
    // for itself).
    private static Path dirOrNull(String value) {
        try {
            return Paths.get(value).toAbsolutePath().normalize();
        } catch (java.nio.file.InvalidPathException bad) {
            System.out.println("Ignored, not a readable path: " + value);
            return null;
        }
    }

    // "--flag=value" in two halves: the flag, and the value or null when the argument
    // carried none (the value is then the next argument).
    private static String flagOf(String arg) {
        int eq = arg.indexOf('=');
        return eq < 0 ? arg : arg.substring(0, eq);
    }

    private static String valueOf(String arg) {
        int eq = arg.indexOf('=');
        return eq < 0 ? null : arg.substring(eq + 1);
    }

    // ---- What to include it as ---------------------------------------------
    // The include kind for a document, from its extension - "pdf", "docx", "rtf",
    // "xlsx", "txt" or "img" (see JRock.automationInclude).
    //
    // The extension and not the bytes, because the choice is not only about what the file
    // is: an RTF is a text file JRock can include as it stands, and it is included as
    // "rtf" instead because that path converts it to Markdown, and headings and tables
    // that survive as structure are worth more to a plain-text layout than the same
    // document with its markup spelled out in the middle of it. What a PDF becomes is
    // this folder's own setting, as it is for a person pressing Ctrl+I.
    //
    // An extension nobody knows is a stop that lists the ones that work, rather than a
    // guess at "txt" that would send a model a page of binary.
    private static String includeKind(Path file) {
        String ext = extension(file);
        if (ext.equals("pdf")) return "pdf";
        if (ext.equals("docx")) return "docx";
        if (ext.equals("rtf")) return "rtf";
        if (ext.equals("xlsx")) return "xlsx";
        if (holds(TEXT_EXTENSIONS, ext)) return "txt";
        if (holds(IMAGE_EXTENSIONS, ext)) return "img";
        throw new Stop("there is no way to include " + file.getFileName() + ".\n\n"
                + "Readable here: pdf, docx, rtf, xlsx, " + String.join(", ", TEXT_EXTENSIONS)
                + ", " + String.join(", ", IMAGE_EXTENSIONS) + ".");
    }

    // A file's extension, lower-cased and without the dot ("" when it has none).
    private static String extension(Path file) {
        String name = file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(java.util.Locale.ROOT);
    }

    private static boolean holds(String[] extensions, String ext) {
        for (String one : extensions) {
            if (one.equals(ext)) return true;
        }
        return false;
    }

    // Every extension above, as one list for the file chooser's single filter.
    private static String[] readable() {
        java.util.List<String> all = new java.util.ArrayList<>();
        all.add("pdf");
        all.add("docx");
        all.add("rtf");
        all.add("xlsx");
        all.addAll(java.util.Arrays.asList(TEXT_EXTENSIONS));
        all.addAll(java.util.Arrays.asList(IMAGE_EXTENSIONS));
        return all.toArray(new String[0]);
    }

    // ---- Where the files are -----------------------------------------------
    // The directory this source file sits in, which is where the prompt is looked for. An
    // automation directory is self-contained by design, so "beside me" has to be
    // answerable however the file was launched - and it is not the working directory,
    // which is the folder whose settings the run uses.
    //
    // jdk.launcher.sourcefile is set by the launcher in source-file mode (`java
    // Foo.java`), which is how this is meant to be run, and it is absolute even when the
    // command line was not. The code source covers the other way - a compiled class, or
    // this file inside a jar - and the working directory is the last resort, which is
    // right often enough to be worth trying.
    private static Path ownDirectory() {
        String source = System.getProperty("jdk.launcher.sourcefile");
        if (source != null && !source.isBlank()) {
            Path parent = Paths.get(source).toAbsolutePath().normalize().getParent();
            if (parent != null) return parent;
        }
        try {
            java.security.CodeSource code =
                    JRockDocToAscii.class.getProtectionDomain().getCodeSource();
            if (code != null && code.getLocation() != null) {
                Path at = Paths.get(code.getLocation().toURI()).toAbsolutePath().normalize();
                Path parent = Files.isDirectory(at) ? at : at.getParent();
                if (parent != null) return parent;
            }
        } catch (RuntimeException | java.net.URISyntaxException ignore) {
            // Fall through to the working directory.
        }
        return Paths.get("").toAbsolutePath().normalize();
    }

    // Which jar is actually being driven, for one line on the console. A stale jrock.jar
    // in one directory and a newer one in another is a real mix-up, and saying which one
    // -cp found costs nothing.
    private static String jrockCame() {
        try {
            java.security.CodeSource code = JRock.class.getProtectionDomain().getCodeSource();
            if (code != null && code.getLocation() != null) return code.getLocation().toString();
        } catch (RuntimeException ignore) {
            // Nothing to say, which is what the fallback says.
        }
        return "the class path";
    }

    // A file the automation cannot run without.
    private static Path mustExist(Path file) {
        if (!Files.isRegularFile(file)) throw new Stop("there is no " + file + ".");
        return file;
    }

    // ---- The API's answers -------------------------------------------------
    // Turns an automation API result into a stop, a null meaning there is nothing wrong.
    private static void check(String problem) {
        if (problem != null) throw new Stop(problem);
    }

    // Takes the bare "@img" / "@txt" lines out of the prompt just loaded. The sample
    // prompts end with them as placeholders: a person reads them as "the attachments go
    // here" and presses Ctrl+I on one. This automation includes the document itself, so
    // they go - and what is left ends with one newline, as each include token goes on a
    // line of its own at the end of it. They are no tokens (a token carries a
    // 12-hex-digit hash), so one left in would go out as the word it is.
    private static void dropPlaceholders() {
        String prompt = JRock.automationPromptText();
        if (prompt == null) throw new Stop("the prompt could not be read.");
        StringBuilder kept = new StringBuilder();
        for (String line : prompt.split("\n", -1)) {
            String bare = line.trim();
            if (bare.equals("@img") || bare.equals("@txt") || bare.equals("@audio")) continue;
            kept.append(line).append('\n');
        }
        check(JRock.automationSetPrompt(kept.toString().replaceAll("\n+$", "\n")));
    }

    // The reply a send produced, read out of its own file under __JRock/messages/.
    //
    // The request's file is checked and not read, which is the point of checking it: if
    // the message JRock says it sent is not on disk, the stamps do not mean what they
    // look like they mean and the reply under the other one is not to be trusted.
    private static String reply(JRock.Sent sent) {
        if (!sent.ok()) throw new Stop(sent.failure());
        if (JRock.automationMessageFile("operator", sent.operator()) == null) {
            throw new Stop("the request was not written to __JRock/messages/.");
        }
        java.nio.file.Path file = JRock.automationMessageFile("assistant", sent.assistant());
        if (file == null) throw new Stop("the reply was not written to __JRock/messages/.");
        try {
            return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new Stop("could not read " + file + ": " + ex.getMessage());
        }
    }

    // ---- Files -------------------------------------------------------------
    // A file's name without its extension.
    private static String stem(Path file) {
        String name = file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    // A name in dir that is not taken: "<stem><ext>", or the same with "-2", "-3", ...
    // before the extension. Nothing this automation writes overwrites anything.
    private static Path free(Path dir, String stem, String ext) {
        Path target = dir.resolve(stem + ext);
        for (int n = 2; Files.exists(target); n++) {
            target = dir.resolve(stem + "-" + n + ext);
        }
        return target;
    }

    // ---- Dialogs -----------------------------------------------------------
    // The document, chosen in a file chooser with one filter and no "All files": one
    // filter because the kind is decided by the extension anyway, and no "All files"
    // because a file with no readable extension would only reach includeKind's stop. It
    // opens where Args.chooserStart says - the folder this process was started in, which
    // from the right-click menu is the folder that was clicked. Null when the chooser was
    // cancelled.
    private static Path chooseDocument(Path startIn) {
        Path[] chosen = { null };
        onEdt(() -> {
            javax.swing.JFileChooser chooser =
                    new javax.swing.JFileChooser(startIn.toFile());
            chooser.setDialogTitle("Choose the document to set out as plain text");
            chooser.setAcceptAllFileFilterUsed(false);
            chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter(
                    "Documents, text and images", readable()));
            if (chooser.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) {
                chosen[0] = chooser.getSelectedFile().toPath().toAbsolutePath().normalize();
            }
        });
        return chosen[0];
    }

    // The dialog below belongs to JRock's own window, so it cannot be lost behind it.
    // automationWindow() is null until that window exists, which JOptionPane reads as
    // "centre it on the screen" - right for a stop that came before the window.
    private static void tell(String message, String title, int kind) {
        onEdt(() -> javax.swing.JOptionPane.showMessageDialog(
                JRock.automationWindow(), message, title, kind));
    }

    // Runs body on the event dispatch thread and waits for it, every dialog above being a
    // widget and this automation running on a thread of its own.
    private static void onEdt(Runnable body) {
        try {
            javax.swing.SwingUtilities.invokeAndWait(body);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new Stop("interrupted.");
        } catch (java.lang.reflect.InvocationTargetException ex) {
            Throwable cause = ex.getCause();
            if (cause instanceof Stop) throw (Stop) cause;
            throw new Stop("a dialog failed: " + cause);
        }
    }
}
