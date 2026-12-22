// A JRock agent (it loops, and is started with JRock): the other side of the Clark Nova
// typewriter (clarknova.nosocial.net). Clark Nova sends the pages typed so far; this
// agent answers by TYPING - a stream of keystrokes, at a typist's speed and with a
// typist's misses, which Clark Nova strikes one by one on the same machine.
//
// Run it the way JRock itself runs - no build step, no Maven, one file - with the jar on
// the class path:
//
//     java -cp jrock.jar JRockClarkNova.java [--working-dir <dir>]
//
// The jar is wherever the installer put it, and -cp names it. Take the flags as JRock's
// own: all of that is samples/flows/JRockDocInventory.java's opening comment, and it is
// true of every agent and every flow.
//
//   1. JRock is started and taken as an automation. This JRock is the agent's own - it
//      asks the model for every answer - so run it in a folder of its own. It needs a
//      Bedrock API key and a model that reads images. Append is turned off there: the
//      whole conversation comes in every time, as the pages.
//   2. A window opens beside JRock's: who answers (the model, or the operator at this
//      window), the typing speed, the error rate, and every exchange so far.
//   3. Clark Nova reaches it over HTTP on the loopback interface only, on
//      http://127.0.0.1:PORT/clarknova/v1/ - a web page cannot open a plain socket, and
//      a page on https://clarknova.nosocial.net may call a server on this machine only
//      when the server says it may (CORS, and Private Network Access). The protocol is
//      CLARK-NOVA-PROTOCOL.md, beside this file.
//
// WHAT IS ASKED. Clark Nova sends its keyboard - one XKB symbols file per layout, the ones
// with Unicode characters, not the three drawn by hand - and the pile of pages, each a portrait A4
// sheet at 300 dpi, 2480 x 3508 pixels - which is also the check that it is Clark Nova
// sending them. In A.I. mode the pages go to the model as images, one include each, with
// jrock-prompt-clarknova-request.txt in front of them, and the system message is
// jrock-prompt-clarknova-system.txt: the conversation comes as pages, answer the next
// turn, plain text, lines shorter than LINE_WIDTH, only the characters the keyboards
// have. The model is not told anything else about who reads the answer, or why.
//
// WHAT IS ANSWERED. The model's text is fitted to the keys (fitToKeys: a character no
// key has is written the way a typist would - a dash as --, a curly quote straight - or
// dropped), broken into lines shorter than LINE_WIDTH, and typed (Typist.plan): every
// character at the speed set, a miss now and then on a key next to the right one, and
// every miss corrected the way it is on paper - Backspace and the right key, struck
// twice, the second time over the ink of the first. The stream is UTF-8 text with two
// control characters in it: 0x08 for Backspace and a lone 0x0D for the carriage return.
//
// HUMAN MODE is the same exchange the other way round: the operator at this window reads
// the pages and types or pastes the answer, and the agent types it into Clark Nova at
// the same speed and with the same misses.
//
// EVERY EXCHANGE IS KEPT, in clarknova/<date>-<time>/ beside this file: the pages as they
// came, what the model or the operator answered, the text as typed, every keystroke with
// its delay, and the settings and random seed it was typed with - enough to type it
// again exactly, keystroke for keystroke.

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

public final class JRockClarkNova {

    // JRock's agents' ports run from 47470 (see JRockTimer.java); this is the eighth.
    public static final int PORT = 47477;
    static final String API = "/clarknova/v1/";
    static final String PROTOCOL = "clarknova/1";

    // Where Clark Nova is served from, and where it is developed: nothing else may call.
    // A page's Origin is the browser's to set, not the page's, so a site anywhere else
    // on the web cannot make this machine's model answer it.
    static final String SITE_ORIGIN = "https://clarknova.nosocial.net";

    // A4 at 300 dpi, portrait - every sheet Clark Nova pulls out - and the pixel either
    // way it allows itself.
    static final int PAGE_W = 2480, PAGE_H = 3508, PAGE_SLACK = 1;
    // One typist's run is at most 24 fresh sheets; the pile and the one in the machine.
    static final int PAGES_MAX = 64;
    static final int BODY_MAX = 192 * 1024 * 1024;

    // Lines strictly shorter than this: what the model is told, and what fitToKeys
    // holds the answer to.
    static final int LINE_WIDTH = 70;

    // ---- Typing speed, in words per minute of five keystrokes --------------------------
    //
    // THE NOTCHES are what the record says of typists on MANUAL machines:
    //   ONE FINGER     - hunt and peck, one finger looking for each key: about 15.
    //   AVERAGE        - the office typist of the typewriter era: about 40, the figure
    //                    every typing course aimed past. The default.
    //   PROFESSIONAL   - a trained typist or a writer at the machine all day: about 75.
    //   RECORD         - Albert Tangora's hour on a manual Underwood, 1923: 147 net.
    //   ROBOT          - see below.
    //
    // THE ROBOT. A finger built as a machine: phalanges as rods, metal hinges for joints,
    // tendons as strings pulled by servomotors. A fast digital servo turns 60 degrees in
    // about 30 ms; a key on a manual typewriter travels about 12 mm, which a rod finger
    // 60 mm long covers in about 12 degrees - 6 ms down and 6 ms back, with a few more for
    // the string to take up its slack and the joint to settle: a stroke about every 25 ms
    // per finger. Ten such fingers overlap, so the finger is no longer the limit: the
    // MACHINE is. A manual typebar swings up to the platen and falls back in roughly
    // 25 ms, and a second bar launched before the first is home jams the basket - one bar
    // in flight at a time. So about 40 keystrokes a second, 480 words a minute, and not
    // a keystroke faster: past that, it is not typing on a typewriter.
    static final int WPM_MIN = 10, ONE_FINGER = 15, AVERAGE = 40, PROFESSIONAL = 75,
            RECORD = 147, ROBOT = 480;

    // ---- The error rate: misses per character, in percent ------------------------------
    // 0 is the robot. Up to 100, the chance a character is first struck on a neighbouring
    // key; past 100 every character is missed once and the part over 100 is the chance of
    // missing twice - 150 misses twice every other character. The default is a careful
    // typist's few per cent.
    static final int ERRORS_MAX = 150, ERRORS_DEFAULT = 3;

    private static final long READY_TIMEOUT_MS = 120_000;
    private static final long REPLY_TIMEOUT_MS = 300_000;

    private static final String SYSTEM_PROMPT = "jrock-prompt-clarknova-system.txt";
    private static final String REQUEST_PROMPT = "jrock-prompt-clarknova-request.txt";
    private static final String SETTINGS = "jrock-clarknova.txt";
    private static final String EXCHANGES = "clarknova";

    private static Path own;

    // Who answers: the model, or the operator at this window.
    enum Mode { AI, HUMAN }

    static volatile Mode mode = Mode.AI;
    static volatile int wpm = AVERAGE;
    static volatile int errorPercent = ERRORS_DEFAULT;

    // One exchange at a time: Clark Nova types one answer at a time, and the model is
    // asked through one JRock.
    private static final java.util.concurrent.atomic.AtomicBoolean busy =
            new java.util.concurrent.atomic.AtomicBoolean();

    // Everything that asks JRock goes through this one thread: automation calls must not
    // overlap.
    private static final java.util.concurrent.ExecutorService RESOLVER =
            JRock.automationWorker(r -> daemon(r, "jrock-clarknova-resolver"));

    private static final class Stop extends RuntimeException {
        private static final long serialVersionUID = 1L;   // never leaves this JVM
        final int status;
        Stop(int status, String why) { super(why); this.status = status; }
    }

    public static void main(String[] args) {
        own = ownDirectory();
        readSettings();
        String problem = null;
        for (String name : new String[] { SYSTEM_PROMPT, REQUEST_PROMPT }) {
            if (!Files.isRegularFile(own.resolve(name))) {
                problem = "there is no " + own.resolve(name) + ".";
            }
        }
        if (problem == null) {
            JRock.main(args);
            problem = JRock.automationAwaitReady(READY_TIMEOUT_MS);
            if (problem == null) problem = JRock.automationBegin("Clark Nova agent");
            // The conversation comes whole, as pages, every time: nothing of the log's
            // own goes with it.
            if (problem == null) problem = JRock.automationSetAppend(false);
        }
        if (problem != null) {
            String why = problem;
            System.out.println("Stopped: " + why);
            onEdt(() -> javax.swing.JOptionPane.showMessageDialog(JRock.automationWindow(),
                    "The Clark Nova agent could not start:\n\n" + why,
                    "Clark Nova", javax.swing.JOptionPane.ERROR_MESSAGE));
            return;
        }
        JRock.automationRelease();
        onEdt(Window::show);
        String said = listen();
        later(() -> Window.listening(said));
        System.out.println("Clark Nova agent is ready. " + said);
    }

    // =====================================================================================
    // The server
    // =====================================================================================

    private static volatile HttpServer server;

    private static String listen() {
        try {
            HttpServer s = HttpServer.create(
                    new InetSocketAddress(InetAddress.getLoopbackAddress(), PORT), 16);
            s.createContext(API, JRockClarkNova::handle);
            s.setExecutor(java.util.concurrent.Executors.newCachedThreadPool(
                    r -> daemon(r, "jrock-clarknova-http")));
            s.start();
            server = s;
            return "Clark Nova reaches this agent on http://127.0.0.1:" + PORT + API;
        } catch (IOException ex) {
            return "Not listening on port " + PORT + " (" + ex.getMessage() + ") - is "
                    + "another Clark Nova agent running?";
        }
    }

    // Whether a page from origin may call: Clark Nova's own site, and Clark Nova run from
    // a server on this machine while it is being worked on.
    static boolean allowedOrigin(String origin) {
        if (origin == null) return true;            // not a browser: curl, a test, a tool
        if (SITE_ORIGIN.equals(origin)) return true;
        return origin.matches("http://(localhost|127\\.0\\.0\\.1|\\[::1\\])(:\\d{1,5})?");
    }

    private static void handle(HttpExchange ex) throws IOException {
        try {
            String origin = ex.getRequestHeaders().getFirst("Origin");
            if (!allowedOrigin(origin)) {
                respond(ex, 403, error("forbidden-origin", "this agent answers "
                        + SITE_ORIGIN + " and pages on this machine, not " + origin + "."));
                return;
            }
            if (origin != null) {
                ex.getResponseHeaders().set("Access-Control-Allow-Origin", origin);
                ex.getResponseHeaders().set("Vary", "Origin");
                ex.getResponseHeaders().set("Access-Control-Expose-Headers",
                        "X-Clark-Nova-Group, X-Clark-Nova-Exchange, X-Clark-Nova-Keystrokes");
            }
            String path = ex.getRequestURI().getPath();
            String method = ex.getRequestMethod();
            if ("OPTIONS".equals(method)) {
                ex.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
                ex.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type");
                ex.getResponseHeaders().set("Access-Control-Max-Age", "600");
                // A public page asking a private address: Chrome's Private Network Access
                // asks first, and this is the yes.
                if (ex.getRequestHeaders().getFirst("Access-Control-Request-Private-Network") != null) {
                    ex.getResponseHeaders().set("Access-Control-Allow-Private-Network", "true");
                }
                ex.sendResponseHeaders(204, -1);
                return;
            }
            if (path.equals(API + "status") && "GET".equals(method)) {
                respond(ex, 200, status());
            } else if (path.equals(API + "answer") && "POST".equals(method)) {
                answer(ex);
            } else {
                respond(ex, 404, error("not-found", method + " " + path + " is not part of "
                        + PROTOCOL + "."));
            }
        } catch (Stop stop) {
            // WHY THERE IS NO ANSWER STAYS HERE. Who answers, and how, is this agent's own
            // business: to Clark Nova every answer is the A.I.'s, and every failure to give
            // one is the same one. The reason is on this window and in the record.
            if (stop.status >= 500) {
                respond(ex, 503, error("no-answer", NO_ANSWER));
            } else {
                respond(ex, stop.status, error(code(stop.status), stop.getMessage()));
            }
        } catch (RuntimeException failed) {
            String why = String.valueOf(failed);
            later(() -> Window.failure(why));
            respond(ex, 503, error("no-answer", NO_ANSWER));
        } finally {
            ex.close();
        }
    }

    static final String NO_ANSWER = "no answer this time.";

    private static String code(int status) {
        switch (status) {
            case 400: return "bad-request";
            case 409: return "busy";
            case 413: return "too-large";
            case 422: return "bad-pages";
            default:  return "agent-error";
        }
    }

    // What Clark Nova may know: that the agent is there, whether it is free, and the shape
    // of what it takes and gives. Not who answers, nor how fast or how carefully it types:
    // those are the agent's own, and to Clark Nova every answer is the A.I.'s.
    private static String status() {
        return "{\"protocol\":\"" + PROTOCOL + "\",\"agent\":\"JRock\","
                + "\"busy\":" + busy.get() + ",\"lineWidth\":" + LINE_WIDTH
                + ",\"page\":{\"width\":" + PAGE_W + ",\"height\":" + PAGE_H + "}}";
    }

    static String error(String code, String message) {
        return "{\"error\":\"" + code + "\",\"message\":" + Json.quote(message) + "}";
    }

    private static void respond(HttpExchange ex, int status, String json) throws IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.sendResponseHeaders(status, body.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(body);
        }
    }

    // ---- One exchange -----------------------------------------------------------------

    private static void answer(HttpExchange ex) throws IOException {
        if (!busy.compareAndSet(false, true)) {
            throw new Stop(409, "an answer is being typed already: one at a time.");
        }
        Exchange x = null;
        try {
            List<Multipart.Part> parts = Multipart.parse(readBody(ex.getRequestBody()),
                    ex.getRequestHeaders().getFirst("Content-Type"));
            List<Keyboard> keyboards = new ArrayList<>();
            List<String> xkb = new ArrayList<>();
            List<byte[]> images = new ArrayList<>();
            for (Multipart.Part part : parts) {
                if ("keyboard".equals(part.name)) {
                    if (!images.isEmpty()) throw new Stop(400, "the keyboard comes before the pages.");
                    String text = new String(part.body, StandardCharsets.UTF_8);
                    String id = part.filename == null || part.filename.isEmpty()
                            ? "group" + (keyboards.size() + 1)
                            : part.filename.replaceFirst("\\.[^.]*$", "");
                    keyboards.add(Keyboard.fromXkb(id, text));
                    xkb.add(text);
                } else if ("page".equals(part.name)) {
                    images.add(part.body);
                } else {
                    throw new Stop(400, "a part named \"" + part.name + "\": the parts are \"keyboard\" and \"page\".");
                }
            }
            if (keyboards.isEmpty()) throw new Stop(400, "no keyboard: one \"keyboard\" part per group, an XKB xkb_symbols file, group 1 first.");
            List<byte[]> pages = pages(images);
            x = new Exchange(keyboards, xkb, pages, mode, wpm, errorPercent);
            Exchange running = x;
            later(() -> Window.started(running));
            String answer = x.mode == Mode.AI ? askModel(x) : askOperator(x);
            x.answered(answer);
            stream(ex, x);
        } catch (Stop stop) {
            if (x != null) x.failed(stop.getMessage());
            throw stop;
        } finally {
            busy.set(false);
            Exchange done = x;
            if (done != null) later(() -> Window.finished(done));
        }
    }

    // The pages, decoded and checked: PNG or JPEG, portrait, 2480 x 3508 give or take a
    // pixel - the size of every sheet Clark Nova pulls out, and so the quick check that
    // it is Clark Nova sending them.
    static List<byte[]> pages(List<byte[]> images) {
        if (images.isEmpty()) throw new Stop(400, "no pages: one \"page\" part per sheet, the pile first.");
        if (images.size() > PAGES_MAX) throw new Stop(413, images.size() + " pages; at most " + PAGES_MAX + ".");
        for (int i = 0; i < images.size(); i++) {
            String n = "page " + (i + 1);
            java.awt.Dimension size = imageSize(images.get(i));
            if (size == null) throw new Stop(422, n + " is not an image this agent can read.");
            if (Math.abs(size.width - PAGE_W) > PAGE_SLACK || Math.abs(size.height - PAGE_H) > PAGE_SLACK) {
                throw new Stop(422, n + " is " + size.width + " x " + size.height + "; a Clark "
                        + "Nova page is " + PAGE_W + " x " + PAGE_H + ", portrait.");
            }
        }
        return images;
    }

    // Width and height, read from the header without decoding the pixels.
    static java.awt.Dimension imageSize(byte[] bytes) {
        try (javax.imageio.stream.ImageInputStream in = javax.imageio.ImageIO
                .createImageInputStream(new java.io.ByteArrayInputStream(bytes))) {
            java.util.Iterator<javax.imageio.ImageReader> readers = javax.imageio.ImageIO.getImageReaders(in);
            if (!readers.hasNext()) return null;
            javax.imageio.ImageReader reader = readers.next();
            try {
                reader.setInput(in);
                return new java.awt.Dimension(reader.getWidth(0), reader.getHeight(0));
            } finally {
                reader.dispose();
            }
        } catch (IOException ex) {
            return null;
        }
    }

    private static byte[] readBody(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[1 << 16];
        for (int n; (n = in.read(buf)) > 0; ) {
            out.write(buf, 0, n);
            if (out.size() > BODY_MAX) throw new Stop(413, "the request is over " + (BODY_MAX >> 20) + " MB.");
        }
        return out.toByteArray();
    }

    // A.I. MODE: the pages to the model, as images, under the system message.
    private static String askModel(Exchange x) {
        String system = read(own.resolve(SYSTEM_PROMPT))
                .replace("#width", String.valueOf(LINE_WIDTH))
                .replace("#characters", x.characterList());
        String request = read(own.resolve(REQUEST_PROMPT)).trim();
        java.util.concurrent.Future<String> asked = RESOLVER.submit(() -> {
            check(JRock.automationClearPrompt());
            check(JRock.automationSetInstructions(system));
            check(JRock.automationSetPrompt(request + "\n"));
            for (Path page : x.pageFiles) check(JRock.automationInclude(page));
            JRock.Sent sent = JRock.automationSend(REPLY_TIMEOUT_MS);
            if (!sent.ok()) throw new Stop(502, "the model did not answer: " + sent.failure());
            String reply = read(JRock.automationMessageFile("assistant", sent.assistant()));
            if (reply == null) throw new Stop(502, "the answer was not written to __JRock/messages/.");
            return reply;
        });
        try {
            return asked.get(REPLY_TIMEOUT_MS + 30_000, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.ExecutionException failed) {
            Throwable cause = failed.getCause();
            if (cause instanceof Stop) throw (Stop) cause;
            throw new Stop(502, String.valueOf(cause));
        } catch (java.util.concurrent.TimeoutException late) {
            asked.cancel(true);
            throw new Stop(502, "no answer from the model in " + REPLY_TIMEOUT_MS / 1000 + " s.");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new Stop(502, "interrupted.");
        }
    }

    // HUMAN MODE: the pages on this window, and the operator's answer when they press
    // Type it - their own, or the model's after Fall back to A.I., as they left it. Or
    // none, after Decline: to Clark Nova that is the same "no answer this time" a model
    // that gave none would bring, with no reason given.
    private static String askOperator(Exchange x) {
        java.util.concurrent.CompletableFuture<String> typed = new java.util.concurrent.CompletableFuture<>();
        later(() -> Window.askOperator(x, typed));
        try {
            // An hour, as long as JRock waits for anything (JRock.REQUEST_MAX_SECONDS).
            String text = typed.get(JRock.REQUEST_MAX_SECONDS, java.util.concurrent.TimeUnit.SECONDS);
            if (text == null) throw new Stop(503, "declined at the agent's window, or the window was closed.");
            return text;
        } catch (java.util.concurrent.TimeoutException late) {
            throw new Stop(503, "no answer at the agent's window within an hour.");
        } catch (java.util.concurrent.ExecutionException | InterruptedException ex) {
            throw new Stop(503, "the operator's answer was lost: " + ex);
        }
    }

    private static void check(String problem) {
        if (problem != null) throw new Stop(502, problem);
    }

    // The keystrokes, each at its moment: written and flushed one at a time, so Clark
    // Nova strikes it as it arrives.
    private static void stream(HttpExchange ex, Exchange x) throws IOException {
        ex.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        ex.getResponseHeaders().set("X-Clark-Nova-Group", x.layout.id);
        ex.getResponseHeaders().set("X-Clark-Nova-Exchange", x.stamp);
        ex.getResponseHeaders().set("X-Clark-Nova-Keystrokes", String.valueOf(x.strokes.size()));
        ex.sendResponseHeaders(200, 0);                // chunked: as long as it takes
        OutputStream out = ex.getResponseBody();
        int sent = 0;
        try {
            for (Typist.Stroke s : x.strokes) {
                if (s.delayMs > 0) Thread.sleep(s.delayMs);
                out.write(s.key.getBytes(StandardCharsets.UTF_8));
                out.flush();
                sent++;
                if (sent % 8 == 0) {
                    int done = sent;
                    later(() -> Window.progress(x, done));
                }
            }
            out.close();
            x.finished(sent, null);
        } catch (IOException gone) {
            x.finished(sent, "Clark Nova stopped listening after " + sent + " of "
                    + x.strokes.size() + " keystrokes.");
        } catch (InterruptedException ex2) {
            Thread.currentThread().interrupt();
            x.finished(sent, "interrupted after " + sent + " keystrokes.");
        }
    }

    // =====================================================================================
    // One exchange, and its record on disk
    // =====================================================================================

    static final class Exchange {
        final String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS"));
        final List<Keyboard> keyboards;
        final List<byte[]> pages;
        final List<Path> pageFiles = new ArrayList<>();
        final Mode mode;
        final int wpm, errorPercent;
        final long seed = System.nanoTime() ^ Double.doubleToLongBits(Math.random());
        final Path dir;
        volatile String answer, typed, failure;
        volatile Keyboard layout;
        volatile List<Typist.Stroke> strokes = new ArrayList<>();
        volatile int sent;
        final long startedAt = System.currentTimeMillis();

        Exchange(List<Keyboard> keyboards, List<String> xkb, List<byte[]> pages, Mode mode, int wpm, int errorPercent) {
            this.keyboards = keyboards;
            this.pages = pages;
            this.mode = mode;
            this.wpm = wpm;
            this.errorPercent = errorPercent;
            this.dir = own.resolve(EXCHANGES).resolve(stamp);
            try {
                Files.createDirectories(dir);
                for (int i = 0; i < xkb.size(); i++) {
                    String safe = keyboards.get(i).id.replaceAll("[^A-Za-z0-9_-]", "_");
                    Files.write(dir.resolve(String.format("group-%d-%s.xkb", i + 1, safe)),
                            xkb.get(i).getBytes(StandardCharsets.UTF_8));
                }
                for (int i = 0; i < pages.size(); i++) {
                    Path f = dir.resolve(String.format("page-%02d.%s", i + 1, extension(pages.get(i))));
                    Files.write(f, pages.get(i));
                    pageFiles.add(f);
                }
            } catch (IOException ex) {
                throw new Stop(500, "could not keep the pages in " + dir + ": " + ex.getMessage());
            }
        }

        // Every character a key on any of the layouts strikes, as one line for the model.
        String characterList() {
            StringBuilder out = new StringBuilder();
            for (String c : Keyboard.union(keyboards)) {
                if (!c.equals(" ")) out.append(c);
            }
            return out.toString();
        }

        void answered(String text) {
            answer = text;
            java.util.Set<String> keys = Keyboard.union(keyboards);
            typed = fitToKeys(text, keys, LINE_WIDTH);
            // Nothing to type is an answer only when nothing was written - the operator's
            // empty box, left for the person at the machine to type under the header. An
            // answer whose every character fell off the keys is a failure.
            if (typed.isEmpty() && (mode == Mode.AI || !text.trim().isEmpty())) {
                throw new Stop(502, "nothing in the answer can be typed on these keys.");
            }
            layout = Keyboard.mostOf(keyboards, typed);
            strokes = Typist.plan(typed, layout, keyboards, wpm, errorPercent / 100.0, seed);
            write("answer.txt", text);
            write("typed.txt", typed.replace("\r", "\n"));
            write("keystrokes.txt", Typist.describe(strokes));
            write("exchange.txt", record(null));
        }

        void failed(String why) {
            failure = why;
            write("exchange.txt", record(why));
        }

        void finished(int count, String why) {
            sent = count;
            failure = why;
            write("exchange.txt", record(why));
        }

        String record(String why) {
            StringBuilder out = new StringBuilder();
            out.append("protocol=").append(PROTOCOL).append('\n')
               .append("started=").append(stamp).append('\n')
               .append("mode=").append(mode == Mode.AI ? "ai" : "human").append('\n')
               .append("pages=").append(pages.size()).append('\n');
            for (int i = 0; i < pages.size(); i++) {
                out.append("page.").append(i + 1).append(".sha256=").append(sha256(pages.get(i))).append('\n');
            }
            out.append("groups=");
            for (int i = 0; i < keyboards.size(); i++) out.append(i == 0 ? "" : ",").append(keyboards.get(i).id);
            out.append('\n')
               .append("group.typed=").append(layout == null ? "" : layout.id).append('\n')
               .append("wpm=").append(wpm).append('\n')
               .append("error.percent=").append(errorPercent).append('\n')
               .append("seed=").append(seed).append('\n')
               .append("line.width.max=").append(LINE_WIDTH - 1).append('\n')
               .append("keystrokes.planned=").append(strokes.size()).append('\n')
               .append("keystrokes.sent=").append(sent).append('\n')
               .append("typing.ms=").append(Typist.duration(strokes)).append('\n');
            if (why != null) out.append("failure=").append(why.replace('\n', ' ')).append('\n');
            return out.toString();
        }

        private void write(String name, String text) {
            try {
                Files.write(dir.resolve(name), text.getBytes(StandardCharsets.UTF_8));
            } catch (IOException ignored) {
                // The record is a convenience; the exchange goes on without it.
            }
        }
    }

    static String extension(byte[] image) {
        return image.length > 3 && (image[0] & 0xFF) == 0xFF && (image[1] & 0xFF) == 0xD8 ? "jpg" : "png";
    }

    static String sha256(byte[] bytes) {
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder hex = new StringBuilder();
            for (byte b : d) hex.append(String.format("%02x", b));
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException ex) {
            return "";
        }
    }

    // =====================================================================================
    // The answer, fitted to the keys
    // =====================================================================================

    // What a typist does with a character the machine has no key for.
    private static final String[][] TYPIST_SPELLING = {
        {"\u2018", "'"}, {"\u2019", "'"}, {"\u201A", "'"}, {"\u2032", "'"}, {"`", "'"},
        {"\u201C", "\""}, {"\u201D", "\""}, {"\u201E", "\""}, {"\u2033", "\""},
        {"\u00AB", "\""}, {"\u00BB", "\""},
        {"\u2014", "--"}, {"\u2013", "-"}, {"\u2010", "-"}, {"\u2011", "-"}, {"\u2212", "-"},
        {"\u2026", "..."}, {"\u00A0", " "}, {"\u2009", " "}, {"\u202F", " "},
        {"\u2022", "-"}, {"\u00B7", "-"}, {"\u00D7", "x"}, {"\t", " "},
    };

    // The answer as it can be typed: plain text, every character on one of the keys
    // (or spelled with them, or dropped), lines shorter than width, the carriage return
    // a lone 0x0D.
    static String fitToKeys(String answer, java.util.Set<String> keys, int width) {
        String text = java.text.Normalizer.normalize(answer == null ? "" : answer,
                java.text.Normalizer.Form.NFC).replace("\r\n", "\n").replace('\r', '\n');
        StringBuilder plain = new StringBuilder();
        for (String line : text.split("\n", -1)) {
            String l = line;
            if (l.trim().startsWith("```")) continue;              // a code fence
            l = l.replaceFirst("^\\s*#{1,6}\\s+", "");               // a heading's hashes
            l = l.replace("**", "").replace("__", "");               // bold
            l = l.replaceFirst("^(\\s*)[*+]\\s+", "$1- ");           // a bullet
            plain.append(l).append('\n');
        }
        StringBuilder out = new StringBuilder();
        plain.codePoints().forEach(cp -> out.append(onKeys(new String(Character.toChars(cp)), keys)));
        List<String> lines = new ArrayList<>();
        for (String line : out.toString().split("\n", -1)) lines.addAll(wrap(stripEnd(line), width - 1));
        while (!lines.isEmpty() && lines.get(0).trim().isEmpty()) lines.remove(0);
        while (!lines.isEmpty() && lines.get(lines.size() - 1).trim().isEmpty()) lines.remove(lines.size() - 1);
        StringBuilder joined = new StringBuilder();
        int blanks = 0;
        for (String line : lines) {
            blanks = line.isEmpty() ? blanks + 1 : 0;
            if (blanks > 1) continue;                               // one empty line at most
            if (joined.length() > 0) joined.append('\r');
            joined.append(line);
        }
        return joined.toString();
    }

    private static String onKeys(String c, java.util.Set<String> keys) {
        if (c.equals("\n") || c.equals(" ") || keys.contains(c)) return c;
        for (String[] spelled : TYPIST_SPELLING) {
            if (spelled[0].equals(c)) {
                String instead = spelled[1];
                for (int i = 0; i < instead.length(); i++) {
                    if (!instead.equals(" ") && !keys.contains(instead.substring(i, i + 1))) return "";
                }
                return instead;
            }
        }
        // An accented letter as its bare one, then the other case: an all-capitals
        // machine types the capital.
        String bare = java.text.Normalizer.normalize(c, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "");
        for (String candidate : new String[] { bare, c.toUpperCase(java.util.Locale.ROOT),
                c.toLowerCase(java.util.Locale.ROOT), bare.toUpperCase(java.util.Locale.ROOT),
                bare.toLowerCase(java.util.Locale.ROOT) }) {
            if (!candidate.isEmpty() && keys.contains(candidate)) return candidate;
        }
        return "";
    }

    private static String stripEnd(String s) {
        int end = s.length();
        while (end > 0 && s.charAt(end - 1) == ' ') end--;
        return s.substring(0, end);
    }

    // A line broken into lines of at most max characters (code points), at spaces where
    // there are any, and inside a word only when the word alone is longer than max.
    static List<String> wrap(String line, int max) {
        List<String> out = new ArrayList<>();
        int[] cps = line.codePoints().toArray();
        if (cps.length <= max) { out.add(line); return out; }
        int start = 0;
        while (cps.length - start > max) {
            int cut = -1;
            for (int i = start + max; i > start; i--) {
                if (cps[i] == ' ') { cut = i; break; }
            }
            if (cut < 0) {
                out.add(new String(cps, start, max));
                start += max;
            } else {
                out.add(stripEnd(new String(cps, start, cut - start)));
                start = cut + 1;
                while (start < cps.length && cps[start] == ' ') start++;
            }
        }
        if (start < cps.length) out.add(new String(cps, start, cps.length - start));
        return out;
    }

    // =====================================================================================
    // The keyboard Clark Nova sent, in the terms of ISO/IEC 9995
    // =====================================================================================
    //
    // A GROUP is one whole layout - US English, Russian, Greek - and a typist switches
    // between them; group 1 is the one in the machine. A LEVEL is what one key gives in a
    // group: 1 plain, 2 with Shift, 3 with AltGr (Level 3 select), 4 with both. A key is
    // named by its POSITION on the ISO/IEC 9995-1 grid, the names XKB uses too: section A
    // (alphanumeric), row A (the space bar) up to E (the digits), column from 00 at the
    // left - AE01 is "1", AD01 "Q", AC01 "A", AB01 "Z", AE00 the key left of 1 and AB00 the
    // ISO key left of Z.
    //
    // THE GRID IS NOT GEOMETRY: column 01 is not straight above column 01, since the rows
    // are staggered. Where each row starts, in key widths to the right of row E, is the
    // stagger - the standard board's (see STAGGER) - and with it a
    // key's centre, which is what "next to" is measured on.

    static final class Keyboard {
        static final class Key {
            final String position;
            final String[] levels;      // level 1..4 at 0..3; "" where the key has none
            final int row;              // A=0 .. E=4
            final double x;             // the centre, in key widths
            Key(String position, String[] levels, int row, double x) {
                this.position = position; this.levels = levels; this.row = row; this.x = x;
            }
        }

        static final java.util.regex.Pattern POSITION = java.util.regex.Pattern.compile("A([A-E])(\\d\\d)");
        static final int LEVELS = 4;

        // Where rows D, C and B start against row E on a standard board, in key widths:
        // Tab is 1.5 keys wide against the 1 key's place, Caps Lock 1.75, Shift 2.25. An
        // XKB symbols file names positions, not where they are; this is where they are.
        static final Map<String, Double> STAGGER = new LinkedHashMap<>();
        static {
            STAGGER.put("AE", 0.0); STAGGER.put("AD", 0.5); STAGGER.put("AC", 0.75);
            STAGGER.put("AB", 1.25); STAGGER.put("AA", 1.25);
        }

        // XKB's names for the keys off the plain grid (see keycodes/evdev): the key left of
        // 1, the backslash, and the ISO key left of Z.
        static final Map<String, String> ALIASES = new LinkedHashMap<>();
        static {
            ALIASES.put("TLDE", "AE00"); ALIASES.put("BKSL", "AC12"); ALIASES.put("LSGT", "AB00");
        }

        final String id;
        String name;
        final List<Key> keys = new ArrayList<>();
        final Map<String, Key> byChar = new LinkedHashMap<>();
        final Map<String, Integer> levelOf = new LinkedHashMap<>();

        Keyboard(String id, String name) { this.id = id; this.name = name; }

        // ONE GROUP FROM ONE XKB SYMBOLS FILE - the format of /usr/share/X11/xkb/symbols/,
        // as libxkbcommon documents it in
        // https://github.com/xkbcommon/libxkbcommon/blob/master/doc/custom-configuration.md
        // - a single xkb_symbols block, its name in name[Group1], and a line per key:
        //
        //     xkb_symbols "us" {
        //         name[Group1] = "US English";
        //         key <AE01> { [ 1, exclam ] };
        //         key <AD01> { [ q, Q ] };
        //         key <AC01> { symbols[Group1] = [ U0444, U0424 ] };
        //     };
        //
        // The levels in order, up to four. A character is a keysym: XKB's Unicode form
        // (U0444, or 0x1000444), an ASCII keysym name, a Latin-1 one, or NoSymbol for none.
        // Not read: include, which would pull in files this agent does not have - the
        // file has to say every key itself - and actions, types and modifier maps, which
        // say nothing about what a key types.
        static Keyboard fromXkb(String id, String text) {
            String src = text.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("//[^\\n]*", " ")
                    .replaceAll("(?m)^\\s*#[^\\n]*", " ");
            if (!src.contains("xkb_symbols")) {
                throw new Stop(400, "keyboard " + id + " is not an XKB xkb_symbols file.");
            }
            if (src.matches("(?s).*\\binclude\\s*\".*")) {
                throw new Stop(400, "keyboard " + id + " includes another file: every key has to be in it.");
            }
            Keyboard k = new Keyboard(id, id);
            java.util.regex.Matcher name = java.util.regex.Pattern
                    .compile("name\\s*\\[\\s*[Gg]roup1\\s*\\]\\s*=\\s*\"([^\"]*)\"").matcher(src);
            if (name.find()) k.name = name.group(1);
            java.util.regex.Matcher key = java.util.regex.Pattern
                    .compile("\\bkey\\s*<\\s*([A-Za-z0-9]+)\\s*>\\s*\\{(.*?)\\}\\s*;", java.util.regex.Pattern.DOTALL)
                    .matcher(src);
            while (key.find()) {
                String position = ALIASES.getOrDefault(key.group(1).toUpperCase(java.util.Locale.ROOT),
                        key.group(1).toUpperCase(java.util.Locale.ROOT));
                java.util.regex.Matcher m = POSITION.matcher(position);
                if (!m.matches()) continue;             // not a typing key: Return, Space, F1...
                java.util.regex.Matcher list = java.util.regex.Pattern.compile("\\[([^\\]]*)\\]")
                        .matcher(key.group(2).replaceAll("symbols\\s*\\[[^\\]]*\\]\\s*=", ""));
                if (!list.find()) continue;
                String[] levels = new String[LEVELS];
                java.util.Arrays.fill(levels, "");
                String[] syms = list.group(1).split(",");
                for (int l = 0; l < LEVELS && l < syms.length; l++) {
                    levels[l] = Keysym.character(syms[l].trim(), id, position);
                }
                int row = "ABCDE".indexOf(m.group(1).charAt(0));
                int column = Integer.parseInt(m.group(2));
                k.keys.add(new Key(position, levels, row, column + STAGGER.getOrDefault("A" + m.group(1), 0.0)));
            }
            if (k.keys.isEmpty()) throw new Stop(400, "keyboard " + id + " has no keys in it.");
            // Level by level, so a character on two keys is taken where it is easiest to
            // reach: level 1 before Shift, Shift before AltGr.
            for (int l = 0; l < LEVELS; l++) {
                for (Key one : k.keys) {
                    String c = one.levels[l];
                    if (c.codePointCount(0, c.length()) == 1 && !k.byChar.containsKey(c)) {
                        k.byChar.put(c, one);
                        k.levelOf.put(c, l);
                    }
                }
            }
            return k;
        }

        // The keys a finger aiming at c could land on instead: either side in its row,
        // and the ones above and below whose middles are within a key's width - at the
        // same shift, because a miss is the finger's, not the shift's.
        List<String> neighbours(String c) {
            Key aim = byChar.get(c);
            List<String> out = new ArrayList<>();
            if (aim == null) return out;
            int level = levelOf.get(c);
            for (Key k : keys) {
                if (k == aim) continue;
                int dr = Math.abs(k.row - aim.row);
                double dx = Math.abs(k.x - aim.x);
                boolean near = (dr == 0 && dx <= 1.01) || (dr == 1 && dx <= 1.0);
                if (!near) continue;
                String n = k.levels[level];
                if (n.codePointCount(0, n.length()) == 1 && !n.equals(c) && !n.trim().isEmpty()) out.add(n);
            }
            return out;
        }

        static java.util.Set<String> union(List<Keyboard> keyboards) {
            java.util.Set<String> all = new java.util.LinkedHashSet<>();
            for (Keyboard k : keyboards) all.addAll(k.byChar.keySet());
            all.add(" ");
            return all;
        }

        // The layout that carries most of text: the one a typist would put in. The first
        // (the one in the machine) on a tie.
        static Keyboard mostOf(List<Keyboard> keyboards, String text) {
            Keyboard best = keyboards.get(0);
            long bestCount = -1;
            for (Keyboard k : keyboards) {
                long n = text.codePoints().filter(cp -> k.byChar.containsKey(new String(Character.toChars(cp)))).count();
                if (n > bestCount) { best = k; bestCount = n; }
            }
            return best;
        }
    }

    // =====================================================================================
    // The typist: keystrokes and when they come
    // =====================================================================================

    static final class Typist {
        static final String BACKSPACE = "\b", RETURN = "\r";

        static final class Stroke {
            final String key;
            final long delayMs;      // after the stroke before it
            final boolean miss;      // a wrong key, or the correction of one
            Stroke(String key, long delayMs, boolean miss) { this.key = key; this.delayMs = delayMs; this.miss = miss; }
        }

        // How human the typing is, 1 up to the record and falling to 0 at the robot: the
        // spread of the intervals and the pauses go with it.
        static double human(int wpm) {
            if (wpm <= RECORD) return 1;
            if (wpm >= ROBOT) return 0;
            return (ROBOT - wpm) / (double) (ROBOT - RECORD);
        }

        // The keystrokes for text (lines already fitted, 0x0D between them), on layout
        // first and on the others for what it lacks.
        //
        // A MISS strikes a key next to the right one. It is seen, Backspace, and the next
        // try; once the right key is struck, the typist goes over it again - Backspace and
        // the right key, once for every miss - because the wrong letter's ink is still
        // under it and one more blow of the right one is what makes the right one win.
        // So "l" missed as "k": k BS l BS l. Missed twice: k BS o BS l BS l BS l.
        static List<Stroke> plan(String text, Keyboard layout, List<Keyboard> keyboards,
                                 int wpm, double errorRate, long seed) {
            java.util.Random rnd = new java.util.Random(seed);
            double base = 60_000.0 / (Math.max(WPM_MIN, wpm) * 5.0);
            double h = human(wpm);
            double sigma = 0.35 * h;
            List<Stroke> out = new ArrayList<>();
            int[] cps = text.codePoints().toArray();
            for (int i = 0; i < cps.length; i++) {
                String c = new String(Character.toChars(cps[i]));
                boolean sentenceGap = c.equals(" ") && i > 0 && ".!?".indexOf(cps[i - 1]) >= 0;
                if (c.equals(RETURN)) {
                    out.add(new Stroke(RETURN, interval(base * (1 + 5 * h), sigma, rnd), false));
                    continue;
                }
                if (c.equals(" ")) {
                    out.add(new Stroke(" ", interval(base * (sentenceGap ? 1 + 1.5 * h : 1), sigma, rnd), false));
                    continue;
                }
                List<String> near = neighboursOf(c, layout, keyboards);
                int misses = 0;
                if (!near.isEmpty()) {
                    if (errorRate >= 1) misses = 1 + (rnd.nextDouble() < errorRate - 1 ? 1 : 0);
                    else if (rnd.nextDouble() < errorRate) misses = 1;
                }
                for (int m = 0; m < misses; m++) {
                    out.add(new Stroke(near.get(rnd.nextInt(near.size())), interval(base, sigma, rnd), true));
                    out.add(new Stroke(BACKSPACE, interval(base * (1 + 2 * h), sigma, rnd), true));
                }
                out.add(new Stroke(c, interval(base, sigma, rnd), misses > 0));
                for (int m = 0; m < misses; m++) {
                    out.add(new Stroke(BACKSPACE, interval(base, sigma, rnd), true));
                    out.add(new Stroke(c, interval(base, sigma, rnd), true));
                }
            }
            return out;
        }

        private static List<String> neighboursOf(String c, Keyboard layout, List<Keyboard> keyboards) {
            if (layout.byChar.containsKey(c)) return layout.neighbours(c);
            for (Keyboard k : keyboards) if (k.byChar.containsKey(c)) return k.neighbours(c);
            return new ArrayList<>();
        }

        // An interval around mean, log-normal (never negative, now and then long) with
        // the given spread; exactly mean for the robot.
        static long interval(double mean, double sigma, java.util.Random rnd) {
            if (sigma <= 0) return Math.round(mean);
            double factor = Math.exp(sigma * rnd.nextGaussian() - sigma * sigma / 2);
            return Math.max(1, Math.round(mean * factor));
        }

        static long duration(List<Stroke> strokes) {
            long ms = 0;
            for (Stroke s : strokes) ms += s.delayMs;
            return ms;
        }

        // One keystroke a line: the delay, then the key - \b and \r spelled out.
        static String describe(List<Stroke> strokes) {
            StringBuilder out = new StringBuilder("' delay_ms key (BS = 0x08, CR = 0x0D); * = a miss or its correction\n");
            for (Stroke s : strokes) {
                String key = s.key.equals(BACKSPACE) ? "BS" : s.key.equals(RETURN) ? "CR"
                        : s.key.equals(" ") ? "SPACE" : s.key;
                out.append(s.delayMs).append(' ').append(key).append(s.miss ? " *" : "").append('\n');
            }
            return out.toString();
        }
    }

    // =====================================================================================
    // JSON out, for the error answers and the status
    // =====================================================================================

    static final class Json {
        static String quote(String text) {
            StringBuilder out = new StringBuilder("\"");
            for (char c : text.toCharArray()) {
                if (c == '"' || c == '\\') out.append('\\').append(c);
                else if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
                else out.append(c);
            }
            return out.append('"').toString();
        }
    }

    // =====================================================================================
    // multipart/form-data in: what a browser's FormData sends
    // =====================================================================================

    static final class Multipart {
        static final class Part {
            final String name, filename;
            final byte[] body;
            Part(String name, String filename, byte[] body) { this.name = name; this.filename = filename; this.body = body; }
        }

        static List<Part> parse(byte[] body, String contentType) {
            String type = contentType == null ? "" : contentType;
            java.util.regex.Matcher b = java.util.regex.Pattern
                    .compile("(?i)^multipart/form-data\\s*;.*?boundary=\"?([^\";]+)\"?").matcher(type.trim());
            if (!b.find()) throw new Stop(400, "the request is not multipart/form-data: the keyboard and the pages come as parts.");
            byte[] delimiter = ("--" + b.group(1)).getBytes(StandardCharsets.ISO_8859_1);
            List<Part> out = new ArrayList<>();
            int at = indexOf(body, delimiter, 0);
            if (at < 0) throw new Stop(400, "the request has no parts.");
            while (true) {
                int start = at + delimiter.length;
                if (start + 1 < body.length && body[start] == '-' && body[start + 1] == '-') break;  // the last
                start = skipLine(body, start);
                int headersEnd = indexOf(body, "\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1), start);
                if (headersEnd < 0) throw new Stop(400, "a part has no end to its headers.");
                String headers = new String(body, start, headersEnd - start, StandardCharsets.UTF_8);
                int next = indexOf(body, delimiter, headersEnd + 4);
                if (next < 0) throw new Stop(400, "the request ends inside a part.");
                int end = next - 2;                         // the CRLF before the delimiter
                byte[] content = java.util.Arrays.copyOfRange(body, headersEnd + 4, Math.max(headersEnd + 4, end));
                out.add(new Part(param(headers, "name"), param(headers, "filename"), content));
                at = next;
            }
            return out;
        }

        private static String param(String headers, String key) {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("(?i)content-disposition:[^\\r\\n]*?[;\\s]" + key + "=\"([^\"]*)\"").matcher(headers);
            return m.find() ? m.group(1) : null;
        }

        private static int skipLine(byte[] b, int from) {
            int i = from;
            while (i < b.length && b[i] != '\n') i++;
            return Math.min(b.length, i + 1);
        }

        static int indexOf(byte[] hay, byte[] needle, int from) {
            outer:
            for (int i = Math.max(0, from); i <= hay.length - needle.length; i++) {
                for (int k = 0; k < needle.length; k++) if (hay[i + k] != needle[k]) continue outer;
                return i;
            }
            return -1;
        }
    }

    // =====================================================================================
    // XKB keysyms, as characters
    // =====================================================================================

    static final class Keysym {
        // The ASCII and Latin-1 keysyms by name; every other character in XKB's Unicode
        // form, U0444 - which the protocol asks for, so that no table of thousands of names
        // is needed on either side.
        private static final Map<String, String> NAMES = new java.util.HashMap<>();
        static {
            String[][] ascii = {
                {"space", " "}, {"exclam", "!"}, {"quotedbl", "\""}, {"numbersign", "#"},
                {"dollar", "$"}, {"percent", "%"}, {"ampersand", "&"}, {"apostrophe", "'"},
                {"quoteright", "'"}, {"parenleft", "("}, {"parenright", ")"}, {"asterisk", "*"},
                {"plus", "+"}, {"comma", ","}, {"minus", "-"}, {"period", "."}, {"slash", "/"},
                {"colon", ":"}, {"semicolon", ";"}, {"less", "<"}, {"equal", "="},
                {"greater", ">"}, {"question", "?"}, {"at", "@"}, {"bracketleft", "["},
                {"backslash", "\\"}, {"bracketright", "]"}, {"asciicircum", "^"},
                {"underscore", "_"}, {"grave", "`"}, {"quoteleft", "`"}, {"braceleft", "{"},
                {"bar", "|"}, {"braceright", "}"}, {"asciitilde", "~"},
                {"nobreakspace", "\u00A0"}, {"exclamdown", "\u00A1"}, {"cent", "\u00A2"},
                {"sterling", "\u00A3"}, {"currency", "\u00A4"}, {"yen", "\u00A5"},
                {"brokenbar", "\u00A6"}, {"section", "\u00A7"}, {"diaeresis", "\u00A8"},
                {"copyright", "\u00A9"}, {"ordfeminine", "\u00AA"}, {"guillemotleft", "\u00AB"},
                {"guillemetleft", "\u00AB"}, {"notsign", "\u00AC"}, {"registered", "\u00AE"},
                {"macron", "\u00AF"}, {"degree", "\u00B0"}, {"plusminus", "\u00B1"},
                {"twosuperior", "\u00B2"}, {"threesuperior", "\u00B3"}, {"acute", "\u00B4"},
                {"mu", "\u00B5"}, {"paragraph", "\u00B6"}, {"periodcentered", "\u00B7"},
                {"cedilla", "\u00B8"}, {"onesuperior", "\u00B9"}, {"masculine", "\u00BA"},
                {"guillemotright", "\u00BB"}, {"guillemetright", "\u00BB"},
                {"onequarter", "\u00BC"}, {"onehalf", "\u00BD"}, {"threequarters", "\u00BE"},
                {"questiondown", "\u00BF"}, {"multiply", "\u00D7"}, {"division", "\u00F7"},
                {"ssharp", "\u00DF"},
            };
            for (String[] pair : ascii) NAMES.put(pair[0], pair[1]);
            for (char c = '0'; c <= '9'; c++) NAMES.put(String.valueOf(c), String.valueOf(c));
            for (char c = 'a'; c <= 'z'; c++) {
                NAMES.put(String.valueOf(c), String.valueOf(c));
                NAMES.put(String.valueOf(Character.toUpperCase(c)), String.valueOf(Character.toUpperCase(c)));
            }
            // The Latin-1 letters whose keysym names are their Unicode names, shortened:
            // adiaeresis, Eacute, ...
            String[] marks = { "grave", "acute", "circumflex", "tilde", "diaeresis", "ring", "cedilla", "slash" };
            for (int cp = 0xC0; cp <= 0xFF; cp++) {
                String c = new String(Character.toChars(cp));
                String bare = java.text.Normalizer.normalize(c, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
                if (bare.length() != 1 || bare.equals(c)) continue;
                for (String mark : marks) {
                    String decomposed = java.text.Normalizer.normalize(c, java.text.Normalizer.Form.NFD);
                    if (decomposed.length() == 2 && markName(decomposed.charAt(1)).equals(mark)) {
                        NAMES.put(bare + mark, c);
                    }
                }
            }
        }

        private static String markName(char mark) {
            switch (mark) {
                case '\u0300': return "grave";
                case '\u0301': return "acute";
                case '\u0302': return "circumflex";
                case '\u0303': return "tilde";
                case '\u0308': return "diaeresis";
                case '\u030A': return "ring";
                case '\u0327': return "cedilla";
                default: return "";
            }
        }

        // The character a keysym stands for; "" for none (NoSymbol, VoidSymbol).
        static String character(String keysym, String group, String position) {
            String k = keysym.trim();
            if (k.isEmpty() || k.equals("NoSymbol") || k.equals("VoidSymbol")) return "";
            java.util.regex.Matcher u = java.util.regex.Pattern.compile("U([0-9A-Fa-f]{4,6})").matcher(k);
            if (u.matches()) return codePoint(Integer.parseInt(u.group(1), 16), group, position, k);
            java.util.regex.Matcher hex = java.util.regex.Pattern.compile("0x0*1([0-9A-Fa-f]{6})").matcher(k);
            if (hex.matches()) return codePoint(Integer.parseInt(hex.group(1), 16), group, position, k);
            String named = NAMES.get(k);
            if (named != null) return named;
            throw new Stop(400, "keyboard " + group + ", key <" + position + ">: the keysym " + k
                    + " is not one this agent knows - write it in XKB's Unicode form, U plus the code point (U0439).");
        }

        private static String codePoint(int cp, String group, String position, String k) {
            if (!Character.isValidCodePoint(cp) || cp < 0x20 || (cp >= 0x7F && cp < 0xA0)) {
                throw new Stop(400, "keyboard " + group + ", key <" + position + ">: " + k + " is not a printable character.");
            }
            return new String(Character.toChars(cp));
        }
    }

    // =====================================================================================
    // The window
    // =====================================================================================

    static final class Window {
        private static final java.awt.Color BACKGROUND = new java.awt.Color(0xF4F5F7);
        private static final java.awt.Color MUTED = new java.awt.Color(0x6B7280);
        private static final int MIN_CELLS_W = 18, MIN_CELLS_H = 22;

        private static javax.swing.JFrame frame;
        private static javax.swing.JRadioButton aiMode, humanMode;
        private static javax.swing.JSlider speed, errors;
        private static javax.swing.JLabel speedValue, errorsValue, listeningLine, pageLabel, pageCount;
        private static javax.swing.JTextArea status, operatorAnswer;
        private static javax.swing.JButton typeIt, askModel, decline, previous, next;
        private static javax.swing.DefaultListModel<String> exchanges;
        private static Exchange waiting;
        private static java.util.concurrent.CompletableFuture<String> waitingAnswer;
        private static int pageShown;

        // The speed slider is logarithmic: the human range, 10 to 147, is most of it, and
        // the robot's 480 the far end. Positions 0..1000.
        static int position(int wpmValue) {
            return (int) Math.round(1000 * Math.log(wpmValue / (double) WPM_MIN) / Math.log(ROBOT / (double) WPM_MIN));
        }

        static int wpmAt(int position) {
            return (int) Math.round(WPM_MIN * Math.exp(position / 1000.0 * Math.log(ROBOT / (double) WPM_MIN)));
        }

        static void show() {
            frame = new javax.swing.JFrame("JRock - Clark Nova");
            frame.setDefaultCloseOperation(javax.swing.WindowConstants.DISPOSE_ON_CLOSE);
            frame.addWindowListener(new java.awt.event.WindowAdapter() {
                @Override public void windowClosed(java.awt.event.WindowEvent e) {
                    HttpServer s = server;
                    if (s != null) s.stop(0);
                    if (waitingAnswer != null) waitingAnswer.complete(null);
                    RESOLVER.submit(() -> JRock.automationEnd("Clark Nova agent closed"));
                }
            });
            java.awt.Font base = javax.swing.UIManager.getFont("Label.font");
            if (base == null) base = new java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.PLAIN, 13);
            java.awt.Font small = base.deriveFont(java.awt.Font.PLAIN, 12f);
            java.awt.Font heading = base.deriveFont(java.awt.Font.BOLD, 13f);

            // WHO ANSWERS.
            aiMode = new javax.swing.JRadioButton("The model (A.I.)", mode == Mode.AI);
            humanMode = new javax.swing.JRadioButton("The operator, at this window", mode == Mode.HUMAN);
            aiMode.setToolTipText("The pages go to this agent's JRock as images, and the model's answer is typed");
            humanMode.setToolTipText("The pages are shown here, and what you write below - or the model's answer, reviewed - is typed");
            javax.swing.ButtonGroup who = new javax.swing.ButtonGroup();
            who.add(aiMode);
            who.add(humanMode);
            aiMode.addActionListener(e -> { mode = Mode.AI; writeSettings(); });
            humanMode.addActionListener(e -> { mode = Mode.HUMAN; writeSettings(); });

            // TYPING SPEED, with the notches of the record.
            speed = new javax.swing.JSlider(0, 1000, position(wpm));
            java.util.Hashtable<Integer, javax.swing.JComponent> marks = new java.util.Hashtable<>();
            marks.put(position(ONE_FINGER), mark("1 finger", small));
            marks.put(position(AVERAGE), mark("average", small));
            marks.put(position(PROFESSIONAL), mark("professional", small));
            marks.put(position(ROBOT), mark("robot", small));
            speed.setOpaque(false);
            speed.setLabelTable(marks);
            speed.setPaintLabels(true);
            speed.setToolTipText("Words a minute of five keystrokes. 1 finger: hunt and peck, about "
                    + ONE_FINGER + ". Average: the office typist of the typewriter era, about " + AVERAGE
                    + ". Professional: about " + PROFESSIONAL + " (the record on a manual machine is "
                    + RECORD + ", Albert Tangora, 1923). Robot: " + ROBOT + ", one typebar in flight at a "
                    + "time - as fast as a manual typewriter can be struck.");
            speedValue = new javax.swing.JLabel();
            speed.addChangeListener(e -> {
                wpm = wpmAt(speed.getValue());
                showValues();
                if (!speed.getValueIsAdjusting()) writeSettings();
            });

            // ERROR RATE: 150% on the left, the robot's none on the right.
            errors = new javax.swing.JSlider(0, ERRORS_MAX, errorPercent);
            errors.setInverted(true);
            errors.setOpaque(false);
            java.util.Hashtable<Integer, javax.swing.JComponent> rates = new java.util.Hashtable<>();
            rates.put(150, mark("150%", small));
            rates.put(100, mark("100%", small));
            rates.put(50, mark("50%", small));
            rates.put(0, mark("none", small));
            errors.setLabelTable(rates);
            errors.setPaintLabels(true);
            errors.setToolTipText("Misses per character: a neighbouring key struck first, then "
                    + "Backspace and the right key, struck twice over the ink. Past 100%, every "
                    + "character is missed once and the rest is the chance of missing twice.");
            errorsValue = new javax.swing.JLabel();
            errors.addChangeListener(e -> {
                errorPercent = errors.getValue();
                showValues();
                if (!errors.getValueIsAdjusting()) writeSettings();
            });
            showValues();

            // THE OPERATOR'S ANSWER, in human mode: the page, and the answer to type.
            pageLabel = new javax.swing.JLabel("No pages yet.", javax.swing.SwingConstants.CENTER);
            pageLabel.setForeground(MUTED);
            pageLabel.setPreferredSize(new java.awt.Dimension(190, 268));
            previous = new javax.swing.JButton("<");
            next = new javax.swing.JButton(">");
            pageCount = new javax.swing.JLabel("", javax.swing.SwingConstants.CENTER);
            previous.addActionListener(e -> showPage(pageShown - 1));
            next.addActionListener(e -> showPage(pageShown + 1));
            operatorAnswer = new javax.swing.JTextArea(8, 30);
            operatorAnswer.setLineWrap(true);
            operatorAnswer.setWrapStyleWord(true);
            operatorAnswer.setToolTipText("Type or paste the answer; it is typed into Clark Nova at the speed set, with the misses set. "
                    + "Left empty, Type it sends nothing: the answer is then typed by hand at the machine, under the header");
            typeIt = new javax.swing.JButton("Type it");
            typeIt.setToolTipText("Type what is in the box into Clark Nova, at the speed and with the misses set");
            // FALL BACK TO A.I.: the operator hands this turn to the model - the same pages,
            // asked exactly as in A.I. mode - and its answer lands in the box, to be read
            // before it goes: sent as it is, edited, or written over. Nothing goes to Clark
            // Nova until Type it.
            askModel = new javax.swing.JButton("Fall back to A.I.");
            askModel.setToolTipText("Hand this turn to the model: its answer to these pages goes in the box, to review before Type it");
            // DECLINE: no answer, and no reason - Clark Nova is told only what it is told
            // when a model gives none.
            decline = new javax.swing.JButton("Decline");
            decline.setToolTipText("Give no answer: Clark Nova hears \"no answer this time\", as when the model gives none, and no reason");
            typeIt.addActionListener(e -> answerOperator(operatorAnswer.getText()));
            askModel.addActionListener(e -> draftFromModel());
            decline.addActionListener(e -> answerOperator(null));
            waitingForOperator(false);

            exchanges = new javax.swing.DefaultListModel<>();
            javax.swing.JList<String> list = new javax.swing.JList<>(exchanges);
            list.setFont(small);
            list.setVisibleRowCount(4);

            status = new javax.swing.JTextArea(1, 1);
            status.setFont(small);
            status.setForeground(MUTED);
            status.setEditable(false);
            status.setOpaque(false);
            status.setLineWrap(true);
            status.setWrapStyleWord(true);
            status.setText("Waiting for Clark Nova.");
            listeningLine = new javax.swing.JLabel(" ");
            listeningLine.setFont(small);
            listeningLine.setForeground(MUTED);

            javax.swing.JPanel form = new javax.swing.JPanel(new java.awt.GridBagLayout());
            form.setOpaque(false);
            java.awt.GridBagConstraints c = new java.awt.GridBagConstraints();
            c.gridx = 0; c.gridy = 0; c.anchor = java.awt.GridBagConstraints.WEST;
            c.fill = java.awt.GridBagConstraints.HORIZONTAL; c.weightx = 1;
            c.insets = new java.awt.Insets(2, 0, 2, 0);
            form.add(title("Who answers", heading), c);
            c.gridy++; form.add(row(aiMode, humanMode), c);
            c.gridy++; c.insets = new java.awt.Insets(10, 0, 2, 0);
            form.add(titled("Typing speed", speedValue, heading, small), c);
            c.gridy++; c.insets = new java.awt.Insets(0, 0, 2, 0); form.add(speed, c);
            c.gridy++; c.insets = new java.awt.Insets(10, 0, 2, 0);
            form.add(titled("Error rate", errorsValue, heading, small), c);
            c.gridy++; c.insets = new java.awt.Insets(0, 0, 2, 0); form.add(errors, c);

            javax.swing.JPanel pager = new javax.swing.JPanel(new java.awt.BorderLayout(4, 0));
            pager.setOpaque(false);
            pager.add(previous, java.awt.BorderLayout.WEST);
            pager.add(pageCount, java.awt.BorderLayout.CENTER);
            pager.add(next, java.awt.BorderLayout.EAST);
            javax.swing.JPanel pagePanel = new javax.swing.JPanel(new java.awt.BorderLayout(0, 4));
            pagePanel.setOpaque(false);
            pagePanel.add(pageLabel, java.awt.BorderLayout.CENTER);
            pagePanel.add(pager, java.awt.BorderLayout.SOUTH);
            javax.swing.JPanel buttons = new javax.swing.JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT, 6, 0));
            buttons.setOpaque(false);
            buttons.add(decline);
            buttons.add(askModel);
            buttons.add(typeIt);
            javax.swing.JPanel answerPanel = new javax.swing.JPanel(new java.awt.BorderLayout(0, 4));
            answerPanel.setOpaque(false);
            answerPanel.add(new javax.swing.JScrollPane(operatorAnswer), java.awt.BorderLayout.CENTER);
            answerPanel.add(buttons, java.awt.BorderLayout.SOUTH);
            javax.swing.JPanel operator = new javax.swing.JPanel(new java.awt.BorderLayout(8, 0));
            operator.setOpaque(false);
            operator.add(pagePanel, java.awt.BorderLayout.WEST);
            operator.add(answerPanel, java.awt.BorderLayout.CENTER);

            c.gridy++; c.insets = new java.awt.Insets(10, 0, 2, 0);
            form.add(title("The operator's answer", heading), c);
            c.gridy++; c.insets = new java.awt.Insets(0, 0, 2, 0); form.add(operator, c);
            c.gridy++; c.insets = new java.awt.Insets(10, 0, 2, 0);
            form.add(title("Exchanges", heading), c);
            c.gridy++; c.insets = new java.awt.Insets(0, 0, 2, 0);
            c.weighty = 1; c.fill = java.awt.GridBagConstraints.BOTH;
            form.add(new javax.swing.JScrollPane(list), c);
            c.gridy++; c.weighty = 0; c.fill = java.awt.GridBagConstraints.HORIZONTAL;
            form.add(status, c);

            javax.swing.JPanel content = new javax.swing.JPanel(new java.awt.BorderLayout(0, 6));
            content.setBackground(BACKGROUND);
            content.setBorder(javax.swing.BorderFactory.createEmptyBorder(10, 12, 8, 12));
            content.add(form, java.awt.BorderLayout.CENTER);
            content.add(listeningLine, java.awt.BorderLayout.SOUTH);
            frame.setContentPane(content);
            frame.pack();
            java.awt.Dimension min = new java.awt.Dimension(MIN_CELLS_W * JRock.CELL_W, MIN_CELLS_H * JRock.CELL_H);
            frame.setMinimumSize(min);
            frame.setSize(Math.max(frame.getWidth(), min.width), Math.max(frame.getHeight(), min.height));
            if (!JRock.automationRememberWindow(frame, own.resolve(SETTINGS))) {
                frame.setLocationRelativeTo(JRock.automationWindow());
            }
            frame.setVisible(true);
        }

        private static javax.swing.JLabel mark(String text, java.awt.Font font) {
            javax.swing.JLabel l = new javax.swing.JLabel(text);
            l.setFont(font);
            l.setForeground(MUTED);
            return l;
        }

        private static javax.swing.JLabel title(String text, java.awt.Font font) {
            javax.swing.JLabel l = new javax.swing.JLabel(text);
            l.setFont(font);
            return l;
        }

        private static javax.swing.JPanel titled(String text, javax.swing.JLabel value,
                                                 java.awt.Font font, java.awt.Font small) {
            javax.swing.JPanel p = new javax.swing.JPanel(new java.awt.BorderLayout(8, 0));
            p.setOpaque(false);
            p.add(title(text, font), java.awt.BorderLayout.WEST);
            value.setFont(small);
            value.setForeground(MUTED);
            p.add(value, java.awt.BorderLayout.CENTER);
            return p;
        }

        private static javax.swing.JPanel row(javax.swing.JComponent... parts) {
            javax.swing.JPanel p = new javax.swing.JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 0, 0));
            p.setOpaque(false);
            for (javax.swing.JComponent part : parts) {
                part.setOpaque(false);
                p.add(part);
                p.add(javax.swing.Box.createHorizontalStrut(16));
            }
            return p;
        }

        private static void showValues() {
            double perSecond = wpm * 5 / 60.0;
            speedValue.setText(wpm + " words a minute, " + String.format(java.util.Locale.ROOT,
                    "%.1f", perSecond) + " keystrokes a second" + (wpm >= ROBOT ? " - the typebar's limit" : ""));
            errorsValue.setText(errorPercent == 0 ? "none: every key struck right"
                    : errorPercent + "% of characters missed first" + (errorPercent > 100 ? ", some twice" : ""));
        }

        static void failure(String why) {
            status.setText("No answer: " + why);
        }

        static void listening(String said) {
            listeningLine.setText(said);
        }

        static void started(Exchange x) {
            status.setText((x.mode == Mode.AI ? "Asking the model" : "Waiting for the operator's answer")
                    + " - " + x.pages.size() + " page" + (x.pages.size() == 1 ? "" : "s") + " from Clark Nova.");
        }

        static void progress(Exchange x, int done) {
            status.setText("Typing: " + done + " of " + x.strokes.size() + " keystrokes on " + x.layout.name + ".");
        }

        static void finished(Exchange x) {
            String time = x.stamp.substring(9, 11) + ":" + x.stamp.substring(11, 13) + ":" + x.stamp.substring(13, 15);
            String who = x.mode == Mode.AI ? "model" : "operator";
            String line = x.answer == null || x.typed == null
                    ? time + "  " + who + "  " + x.pages.size() + " p.  -  " + x.failure
                    : time + "  " + who + "  " + x.pages.size() + " p.  " + x.typed.length() + " characters, "
                      + x.sent + "/" + x.strokes.size() + " keystrokes, " + x.wpm + " wpm, " + x.errorPercent + "%"
                      + (x.failure == null ? "" : "  -  " + x.failure);
            exchanges.add(0, line);
            status.setText(x.failure == null ? "Typed. The record is in " + own.relativize(x.dir) + "."
                    : "Ended: " + x.failure);
            if (waiting == x) {
                waiting = null;
                waitingAnswer = null;
                waitingForOperator(false);
            }
        }

        static void askOperator(Exchange x, java.util.concurrent.CompletableFuture<String> answer) {
            waiting = x;
            waitingAnswer = answer;
            showPage(x.pages.size() - 1);
            waitingForOperator(true);
            operatorAnswer.requestFocusInWindow();
            frame.toFront();
        }

        private static void answerOperator(String text) {
            java.util.concurrent.CompletableFuture<String> answer = waitingAnswer;
            if (answer == null) return;
            // An EMPTY BOX IS AN ANSWER: an empty stream, so Clark Nova has only the header
            // typed, and the person at the machine types the answer under it by hand.
            waitingAnswer = null;
            waitingForOperator(false);
            answer.complete(text);
            if (text != null) operatorAnswer.setText("");
        }

        private static void waitingForOperator(boolean on) {
            typeIt.setEnabled(on);
            askModel.setEnabled(on);
            decline.setEnabled(on);
            operatorAnswer.setEditable(true);
        }

        // Fall back to A.I.: the model's answer to the waiting pages, into the box. Off the event
        // thread, since the model takes its time; the buttons wait with it.
        private static void draftFromModel() {
            Exchange x = waiting;
            if (x == null) return;
            typeIt.setEnabled(false);
            askModel.setEnabled(false);
            decline.setEnabled(false);
            status.setText("Falling back to A.I.: the model is answering these pages...");
            daemon(() -> {
                String draft = null, why = null;
                try {
                    draft = JRockClarkNova.askModel(x);
                } catch (Stop stop) {
                    why = stop.getMessage();
                } catch (RuntimeException failed) {
                    why = String.valueOf(failed);
                }
                String text = draft, failure = why;
                later(() -> {
                    if (waiting != x) return;          // answered or gone meanwhile
                    if (text != null) {
                        operatorAnswer.setText(text.trim());
                        operatorAnswer.setCaretPosition(0);
                        status.setText("The model's answer is in the box: review it, edit it, then Type it.");
                    } else {
                        status.setText("The model did not answer: " + failure);
                    }
                    waitingForOperator(true);
                    operatorAnswer.requestFocusInWindow();
                });
            }, "jrock-clarknova-draft").start();
        }

        private static void showPage(int index) {
            Exchange x = waiting;
            if (x == null || x.pages.isEmpty()) return;
            pageShown = Math.max(0, Math.min(index, x.pages.size() - 1));
            try {
                java.awt.image.BufferedImage img = javax.imageio.ImageIO.read(
                        new java.io.ByteArrayInputStream(x.pages.get(pageShown)));
                int h = pageLabel.getHeight() > 0 ? pageLabel.getHeight() : 268;
                int w = (int) Math.round(h * PAGE_W / (double) PAGE_H);
                pageLabel.setIcon(new javax.swing.ImageIcon(img.getScaledInstance(w, h, java.awt.Image.SCALE_SMOOTH)));
                pageLabel.setText(null);
                pageLabel.setToolTipText("Page " + (pageShown + 1) + ": click to open it full size");
                for (java.awt.event.MouseListener l : pageLabel.getMouseListeners()) pageLabel.removeMouseListener(l);
                Path file = x.pageFiles.get(pageShown);
                pageLabel.addMouseListener(new java.awt.event.MouseAdapter() {
                    @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                        try {
                            java.awt.Desktop.getDesktop().open(file.toFile());
                        } catch (IOException | RuntimeException ex) {
                            status.setText("Could not open " + file + ": " + ex.getMessage());
                        }
                    }
                });
            } catch (IOException ex) {
                pageLabel.setText("Page " + (pageShown + 1) + " cannot be shown.");
            }
            pageCount.setText((pageShown + 1) + " / " + x.pages.size());
            previous.setEnabled(pageShown > 0);
            next.setEnabled(pageShown < x.pages.size() - 1);
        }
    }

    // =====================================================================================
    // Settings, files, threads
    // =====================================================================================

    private static void readSettings() {
        Path file = own.resolve(SETTINGS);
        if (!Files.isRegularFile(file)) return;
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String t = line.trim();
                try {
                    if (t.startsWith("mode=")) mode = "human".equals(t.substring(5).trim()) ? Mode.HUMAN : Mode.AI;
                    else if (t.startsWith("wpm=")) wpm = Math.max(WPM_MIN, Math.min(ROBOT, Integer.parseInt(t.substring(4).trim())));
                    else if (t.startsWith("errors=")) errorPercent = Math.max(0, Math.min(ERRORS_MAX, Integer.parseInt(t.substring(7).trim())));
                } catch (NumberFormatException ignored) {
                    // A hand-edited number that is not one: the default stands.
                }
            }
        } catch (IOException ex) {
            System.out.println("Could not read " + file + ": " + ex.getMessage());
        }
    }

    private static void writeSettings() {
        Path file = own.resolve(SETTINGS);
        String text = "' JRock Clark Nova agent\nmode=" + (mode == Mode.AI ? "ai" : "human")
                + "\nwpm=" + wpm + "\nerrors=" + errorPercent + "\n" + JRock.automationWindowLine(file);
        try {
            Files.write(file, text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ex) {
            System.out.println("Could not write " + file + ": " + ex.getMessage());
        }
    }

    private static String read(Path file) {
        try {
            return file == null ? null : new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            return null;
        }
    }

    // The folder this agent's own file is in - where its prompts, settings and records go.
    private static Path ownDirectory() {
        String source = System.getProperty("jdk.launcher.sourcefile");
        if (source != null && !source.isBlank()) {
            Path parent = Paths.get(source).toAbsolutePath().normalize().getParent();
            if (parent != null) return parent;
        }
        return Paths.get("").toAbsolutePath().normalize();
    }

    private static Thread daemon(Runnable body, String name) {
        Thread t = new Thread(body, name);
        t.setDaemon(true);
        return t;
    }

    private static void later(Runnable body) {
        javax.swing.SwingUtilities.invokeLater(body);
    }

    private static void onEdt(Runnable body) {
        try {
            javax.swing.SwingUtilities.invokeAndWait(body);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (java.lang.reflect.InvocationTargetException ex) {
            throw new RuntimeException(ex.getCause());
        }
    }
}
