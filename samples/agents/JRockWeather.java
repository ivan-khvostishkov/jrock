// A JRock agent (it loops, and is started with JRock): where to get the weather for a
// location - the address on open-meteo.com that has it, checked, for other agents to
// fetch.
//
// Run it the way JRock itself runs - no build step, no Maven, one file - with the jar on
// the class path:
//
//     java -cp jrock.jar JRockWeather.java [--working-dir <dir>]
//
// The jar is wherever the installer put it - one folder up from samples/flows/,
// two up from an agent's own folder - and -cp names it. Take the flags as
// JRock's own and expect a typed static call rather than reflection: all of
// that is samples/flows/JRockDocInventory.java's opening comment, and it is
// true of every agent and every flow. Read that file first.
//
//   1. JRock is started and taken as an automation: its prompt read-only and Mic always
//      on muted. This JRock is the agent's own - it asks the model for the address - so
//      run it in a folder of its own, with Append off there. It needs a Bedrock API key.
//   2. A small window opens beside JRock's: what it has been asked, and what it answered.
//      A location typed into it and Get address asks the same way another agent would.
//   3. Other agents ask over TCP, on the loopback interface only: connect to
//      127.0.0.1:PORT, send a location and a newline, and read until the connection
//      closes. What comes back is one line: the address, or an empty line when there is
//      none - and this window's status line says why.
//
// The location is a line as the geo location agent (JRockGeoLocation.java) sends it, and it has
// to have coordinates in it - the weather is for a point, not a name:
//
//     Munich, Bavaria, Lat: 48.13, Lon: 11.59
//
// The model is asked for the address (jrock-prompt-weather-url.txt, read again every
// time, with #lat, #lon and #place in it filled in). Building it - which service, which
// query string - is the model's to know. The address out of its reply must parse as a
// Java URL, be https, and point to open-meteo.com or one of its subdomains - on the
// default port, with no user name in it. Anything else is not answered with. Nothing is
// fetched here: that is the asking agent's to do.
//
// The address for a location is the same whatever the time - it is the weather at it
// that changes - so answers are kept for the run, and asking again is instant.
//
// The push-to-talk agent asks when the model's answer is "I need weather for this
// location: ...", and fetches the address into jrock-prompt-ptt-weather.txt for its own
// model to read out.

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class JRockWeather {

    // JRock's agents' ports (see JRockTimer.java), and the weather agent's, the third of
    // them. Other agents connect to PORT.
    public static final int AGENT_PORTS_FIRST = 47470;
    public static final int PORT = AGENT_PORTS_FIRST + 2;

    // Starting a JVM's worth of Swing, on a cold machine.
    private static final long READY_TIMEOUT_MS = 120_000;

    // How long a client has to send its line, and the longest line taken.
    private static final int CLIENT_TIMEOUT_MS = 5000;
    private static final int LINE_MAX = 512;

    // How long the model may take, and an answer to a client.
    private static final long REPLY_TIMEOUT_MS = 75_000;
    private static final long ANSWER_TIMEOUT_MS = 90_000;

    // The prompt, expected beside this file.
    private static final String WEATHER_URL = "jrock-prompt-weather-url.txt";
    private static Path prompts;

    // The one site addresses are answered from.
    private static final String SITE = "open-meteo.com";

    // A location line as JRockGeoLocation.java has it: the place, then the coordinates,
    // either way round, the labels short or long.
    private static final String NUMBER = "[-+]?\\d+(?:[.,]\\d+)?";
    private static final String LABEL = "(Lat(?:itude)?|Lon(?:gitude)?|Lng)";
    private static final Pattern LINE = Pattern.compile(
            "^(?:(.*?)\\s*,\\s*)?" + LABEL + "\\s*:\\s*(" + NUMBER + ")\\s*,\\s*"
            + LABEL + "\\s*:\\s*(" + NUMBER + ")\\s*$", Pattern.CASE_INSENSITIVE);

    // An address in the model's answer: the first thing that looks like one.
    private static final Pattern ADDRESS = Pattern.compile("https?://[^\\s<>\"'`()\\[\\]{}]+",
            Pattern.CASE_INSENSITIVE);

    // Why a step failed, in one sentence.
    private static final class Stop extends RuntimeException {
        private static final long serialVersionUID = 1L;   // never leaves this JVM
        Stop(String why) { super(why); }
    }

    // Everything that asks JRock goes through this one thread: automation calls must not
    // overlap, and two clients asking at once are answered one after the other.
    private static final java.util.concurrent.ExecutorService RESOLVER =
            JRock.automationWorker(r -> daemon(r, "jrock-weather-resolver"));

    // Addresses found, for the run, by the coordinates they are for.
    private static final java.util.Map<String, String> cache =
            new java.util.concurrent.ConcurrentHashMap<>();

    // THE SMALLEST THIS WINDOW CAN BE, as a whole number of cells on JRock's 32x27
    // grid (JRock.CELL_W, JRock.CELL_H - one grid for every window in this project):
    // 16 x 13 cells = 512 x 351, room for the place, the buttons and a line of weather.
    //
    // A NUMBER IN THIS FILE, and not whatever the layout worked out. This used to be
    // "pack(); setMinimumSize(getSize())", which makes the floor a figure nobody wrote
    // and nobody can read off the source - one that moves with the platform's fonts, the
    // display scaling, and even the text that happened to be in a label while the window
    // was being built. pack() still asks for the size of what is in this window, and it
    // opens at whichever of the two is larger.
    private static final int WINDOW_MIN_CELLS_W = 12;
    private static final int WINDOW_MIN_CELLS_H = 9;

    // Between a place and the address it was answered with, in the list (and in a copy).
    private static final String SERVED_ARROW = "   ->   ";

    private static String html(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
    private static final int WINDOW_MIN_W = WINDOW_MIN_CELLS_W * JRock.CELL_W;
    private static final int WINDOW_MIN_H = WINDOW_MIN_CELLS_H * JRock.CELL_H;

    private static javax.swing.JFrame window;
    private static javax.swing.JTextField locationField;
    private static javax.swing.JButton askButton;
    private static javax.swing.DefaultListModel<String> served;   // EDT only
    private static javax.swing.JTextArea status;
    private static javax.swing.JLabel listening;
    private static volatile ServerSocket server;

    public static void main(String[] args) {
        String problem;
        try {
            prompts = ownDirectory();
            if (!Files.isRegularFile(prompts.resolve(WEATHER_URL))) {
                throw new Stop("there is no " + prompts.resolve(WEATHER_URL) + ".");
            }
            JRock.main(args);
            problem = JRock.automationAwaitReady(READY_TIMEOUT_MS);
            if (problem == null) problem = JRock.automationBegin("weather agent");
        } catch (Stop stop) {
            problem = stop.getMessage();
        }
        if (problem != null) {
            String why = problem;
            System.out.println("Stopped: " + why);
            onEdt(() -> javax.swing.JOptionPane.showMessageDialog(JRock.automationWindow(),
                    "The weather agent could not start:\n\n" + why,
                    "Weather", javax.swing.JOptionPane.ERROR_MESSAGE));
            return;
        }
        // Idle until a request comes in: the prompt is the operator's until then, and
        // after each one (see JRock.automationWorker).
        JRock.automationRelease();
        onEdt(JRockWeather::showWindow);
        String said = listen();
        later(() -> listening.setText(said));
        System.out.println("Weather is ready. " + said);
    }

    // ---- Answering -------------------------------------------------------------
    // The address for one location line, or "" - and the status line says why. On the
    // resolver.
    private static String answer(String request) {
        String line = request == null ? "" : request.trim();
        try {
            Matcher m = LINE.matcher(line);
            if (!m.matches()) throw new Stop("\"" + line + "\" has no coordinates in it.");
            boolean firstIsLat = m.group(2).toLowerCase().startsWith("lat");
            if (firstIsLat == m.group(4).toLowerCase().startsWith("lat")) {
                throw new Stop("\"" + line + "\" has two latitudes or two longitudes.");
            }
            BigDecimal lat = number(firstIsLat ? m.group(3) : m.group(5));
            BigDecimal lon = number(firstIsLat ? m.group(5) : m.group(3));
            if (lat == null || lon == null || lat.abs().compareTo(BigDecimal.valueOf(90)) > 0
                    || lon.abs().compareTo(BigDecimal.valueOf(180)) > 0) {
                throw new Stop("\"" + line + "\" is not a place on the Earth.");
            }
            String place = m.group(1) == null ? "" : m.group(1).trim();
            String key = lat.toPlainString() + "," + lon.toPlainString();
            String url = cache.get(key);
            if (url != null) {
                served(line, url, "from what was found before");
                return url;
            }
            later(() -> say("Asking the model for the address for " + line + "\u2026"));
            String reply = ask(prompt(WEATHER_URL)
                    .replace("#lat", lat.toPlainString())
                    .replace("#lon", lon.toPlainString())
                    .replace("#place", place.isEmpty() ? "(not named)" : place));
            url = address(reply);
            cache.put(key, url);
            served(line, url, null);
            return url;
        } catch (Stop stop) {
            later(() -> {
                say("No address for \"" + line + "\": " + stop.getMessage());
                served.add(0, line + SERVED_ARROW + "(none)");
            });
            return "";
        }
    }

    private static void served(String line, String url, String how) {
        later(() -> {
            served.add(0, line + SERVED_ARROW + url);
            say("Answered " + line + (how == null ? "." : ", " + how + "."));
        });
    }

    private static BigDecimal number(String text) {
        try {
            return new BigDecimal(text.trim().replace(',', '.'));
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    // The address in the model's answer, if it is one this agent answers with (see
    // invalidAddress).
    private static String address(String reply) {
        Matcher m = ADDRESS.matcher(reply);
        if (!m.find()) throw new Stop("the model's answer has no address in it: \"" + reply + "\".");
        String url = m.group().replaceAll("[.,;:!?]+$", "");
        String why = invalidAddress(url);
        if (why != null) throw new Stop(url + " " + why);
        return url;
    }

    // Null when url is one to answer with: a Java URL, https, on open-meteo.com or one of
    // its subdomains, on the default port and with no user name - else why not.
    static String invalidAddress(String url) {
        java.net.URI uri;
        try {
            uri = new java.net.URI(url);
            uri.toURL();
        } catch (java.net.URISyntaxException | java.net.MalformedURLException | IllegalArgumentException ex) {
            return "is not a URL (" + ex.getMessage() + ").";
        }
        if (!"https".equalsIgnoreCase(uri.getScheme())) return "is not https.";
        if (uri.getRawUserInfo() != null) return "has a user name in it.";
        if (uri.getPort() != -1 && uri.getPort() != 443) return "is not on the https port.";
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(java.util.Locale.ROOT);
        if (!host.equals(SITE) && !host.endsWith("." + SITE)) return "is not on " + SITE + ".";
        return null;
    }

    // Asks this agent's JRock one question and returns the reply. On the resolver.
    private static String ask(String prompt) {
        check(JRock.automationClearPrompt());
        check(JRock.automationSetPrompt(prompt));
        JRock.Sent sent = JRock.automationSend(REPLY_TIMEOUT_MS);
        if (!sent.ok()) throw new Stop("the model did not answer: " + sent.failure());
        String reply = read(JRock.automationMessageFile("assistant", sent.assistant()));
        if (reply == null) throw new Stop("the answer was not written to __JRock/messages/.");
        return reply.trim();
    }

    private static String prompt(String name) {
        String text = read(prompts.resolve(name));
        if (text == null) throw new Stop("there is no " + prompts.resolve(name) + ".");
        return text;
    }

    // ---- The server ------------------------------------------------------------
    // Opens PORT on the loopback interface and takes connections on a thread of its own.
    // Returns what the window should say about it.
    private static String listen() {
        try {
            ServerSocket socket = new ServerSocket(PORT, 16, InetAddress.getLoopbackAddress());
            server = socket;
            daemon(() -> {
                while (!socket.isClosed()) {
                    try {
                        Socket client = socket.accept();
                        daemon(() -> serve(client), "jrock-weather-client").start();
                    } catch (IOException closed) {
                        // Closed with the window, or failed: either way, no more clients.
                        return;
                    }
                }
            }, "jrock-weather-server").start();
            return "Other agents ask on 127.0.0.1:" + PORT + ".";
        } catch (IOException ex) {
            return "Not listening on port " + PORT + " (" + ex.getMessage() + ") - is "
                    + "another weather agent running?";
        }
    }

    // One client: a line in, a line out, closed.
    private static void serve(Socket client) {
        try (Socket c = client) {
            c.setSoTimeout(CLIENT_TIMEOUT_MS);
            String line = readLine(c.getInputStream());
            String reply = "";
            if (line != null) {
                java.util.concurrent.Future<String> found = RESOLVER.submit(() -> answer(line));
                try {
                    reply = found.get(ANSWER_TIMEOUT_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
                } catch (java.util.concurrent.TimeoutException ex) {
                    later(() -> say("No address for \"" + line + "\" in time - answered with an empty line."));
                } catch (java.util.concurrent.ExecutionException ex) {
                    String why = String.valueOf(ex.getCause());
                    later(() -> say("Could not answer \"" + line + "\": " + why));
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
            OutputStream out = c.getOutputStream();
            out.write((reply + "\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
        } catch (IOException ex) {
            // A client that went away, or never wrote: nobody to tell.
        }
    }

    // The text up to a newline (a \r before it dropped), or null for none within
    // LINE_MAX bytes.
    private static String readLine(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        for (int b; (b = in.read()) != -1; ) {
            if (b == '\n') return bytes.toString(StandardCharsets.UTF_8.name()).replaceAll("\r$", "");
            if (bytes.size() >= LINE_MAX) return null;
            bytes.write(b);
        }
        return null;
    }

    // ---- The window ------------------------------------------------------------
    private static final java.awt.Color BACKGROUND = new java.awt.Color(0xF4F5F7);
    private static final java.awt.Color MUTED = new java.awt.Color(0x6B7280);

    private static void showWindow() {
        window = new javax.swing.JFrame("JRock - Weather");
        // Closing this window ends the agent, not JRock: no more clients.
        window.setDefaultCloseOperation(javax.swing.WindowConstants.DISPOSE_ON_CLOSE);
        window.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosed(java.awt.event.WindowEvent e) {
                ServerSocket s = server;
                if (s != null) {
                    try { s.close(); } catch (IOException ignored) { }
                }
                RESOLVER.submit(() -> JRock.automationEnd("weather agent closed"));
            }
        });

        java.awt.Font base = javax.swing.UIManager.getFont("Label.font");
        if (base == null) base = new java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.PLAIN, 13);
        java.awt.Font small = base.deriveFont(java.awt.Font.PLAIN, 12f);

        locationField = new javax.swing.JTextField("Munich, Bavaria, Lat: 48.13, Lon: 11.59", 14);
        locationField.setFont(base.deriveFont(java.awt.Font.PLAIN, 14f));
        locationField.setToolTipText("A location as the geo location agent gives it, with its coordinates");
        askButton = new javax.swing.JButton("Get address");
        Runnable askIt = () -> {
            String line = locationField.getText();
            askButton.setEnabled(false);
            RESOLVER.submit(() -> {
                try {
                    answer(line);
                } finally {
                    later(() -> askButton.setEnabled(true));
                }
            });
        };
        askButton.addActionListener(e -> askIt.run());
        locationField.addActionListener(e -> askIt.run());

        javax.swing.JPanel top = new javax.swing.JPanel(new java.awt.BorderLayout(8, 0));
        top.setOpaque(false);
        top.add(locationField, java.awt.BorderLayout.CENTER);
        top.add(askButton, java.awt.BorderLayout.EAST);

        // A WRAPPING TEXT AREA AND NOT A LABEL. A label wraps only where its HTML names a
        // width in CSS pixels, and Swing scales those by the display: "width:440px" asked
        // for 576 device pixels on a 130% screen, in a window with 460 to give, so the line
        // was cut off on the right. A text area wraps to the width it HAS, and breaks
        // inside a word when the word is wider than that - which a file name or an
        // address, being one long token with no space in it, always is.
        status = new javax.swing.JTextArea(1, 1);
        status.setFont(small);
        status.setForeground(MUTED);
        status.setBorder(javax.swing.BorderFactory.createEmptyBorder(4, 2, 6, 2));
        status.setEditable(false);
        status.setOpaque(false);
        status.setFocusable(false);
        status.setLineWrap(true);
        status.setWrapStyleWord(true);

        served = new javax.swing.DefaultListModel<>();
        javax.swing.JList<String> list = new javax.swing.JList<>(served);
        list.setFont(small);
        // TWO LINES AN ENTRY: the place, then the address it was answered with under it,
        // rather than "place   ->   address" on one line as wide as both. A copy still
        // takes the one line (see copyable).
        list.setCellRenderer(new javax.swing.DefaultListCellRenderer() {
            private static final long serialVersionUID = 1L;
            @Override public java.awt.Component getListCellRendererComponent(
                    javax.swing.JList<?> l, Object value, int index, boolean selected,
                    boolean focused) {
                String text = String.valueOf(value);
                int at = text.indexOf(SERVED_ARROW);
                String shown = at < 0 ? html(text)
                        : html(text.substring(0, at)) + "<br>&nbsp;&nbsp;<font color='#6B7280'>"
                          + html(text.substring(at + SERVED_ARROW.length())) + "</font>";
                super.getListCellRendererComponent(l, "<html>" + shown + "</html>", index,
                        selected, focused);
                setBorder(javax.swing.BorderFactory.createEmptyBorder(2, 2, 4, 2));
                return this;
            }
        });
        copyable(list);
        javax.swing.JScrollPane scroll = new javax.swing.JScrollPane(list);
        scroll.setPreferredSize(new java.awt.Dimension(300, 90));

        listening = new javax.swing.JLabel(" ");
        listening.setFont(small);
        listening.setForeground(MUTED);
        listening.setBorder(javax.swing.BorderFactory.createEmptyBorder(6, 2, 0, 2));

        javax.swing.JPanel north = new javax.swing.JPanel(new java.awt.BorderLayout());
        north.setOpaque(false);
        north.add(top, java.awt.BorderLayout.NORTH);
        north.add(status, java.awt.BorderLayout.CENTER);

        javax.swing.JPanel content = new javax.swing.JPanel(new java.awt.BorderLayout());
        content.setBackground(BACKGROUND);
        content.setBorder(javax.swing.BorderFactory.createEmptyBorder(10, 12, 8, 12));
        content.add(north, java.awt.BorderLayout.NORTH);
        content.add(scroll, java.awt.BorderLayout.CENTER);
        content.add(listening, java.awt.BorderLayout.SOUTH);
        window.setContentPane(content);

        window.pack();
        window.setMinimumSize(new java.awt.Dimension(WINDOW_MIN_W, WINDOW_MIN_H));
        // Beside JRock's window rather than on top of it, so both can be watched.
        // Where it was last left, if it was (see JRock.automationRememberWindow); the
        // first time, beside JRock's window rather than on top of it.
        if (!JRock.automationRememberWindow(window, ownDirectory().resolve(SETTINGS),
                15, 16, 18, 15)) {
            java.awt.Window jrock = JRock.automationWindow();
            if (jrock != null) {
                java.awt.Rectangle at = jrock.getBounds();
                window.setLocation(Math.max(0, at.x - window.getWidth()), at.y);
            } else {
                window.setLocationRelativeTo(null);
            }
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
    }

    /**
     * Makes the answered-addresses list copyable: Ctrl+C, and a right-click or long-press
     * menu with the two things worth copying.
     *
     * <p>WHY. Every row here is "a location line -> the address this agent answered with",
     * and that address is the thing somebody wants in their hand: to paste into a browser
     * and see what the model actually asked for, into curl, into a bug report when the
     * weather comes back wrong. A JList lets a row be SELECTED and offers no way to get it
     * out - no copy binding, no menu - so the one piece of evidence this window holds was
     * on screen and unreachable.
     *
     * <p>TWO ITEMS, because the row has two halves and only one of them is ever pasted
     * anywhere: the address on its own is what goes into a browser, and the whole row is
     * what goes into a report, where the question is which location produced it.
     */
    private static void copyable(javax.swing.JList<String> list) {
        javax.swing.JPopupMenu menu = new javax.swing.JPopupMenu();
        javax.swing.JMenuItem open = new javax.swing.JMenuItem("Open in browser");
        open.addActionListener(e -> browse(addressOf(list.getSelectedValue())));
        menu.add(open);
        menu.addSeparator();
        javax.swing.JMenuItem copyUrl = new javax.swing.JMenuItem("Copy the address");
        javax.swing.JMenuItem copyRow = new javax.swing.JMenuItem("Copy the whole line");
        copyUrl.addActionListener(e -> toClipboard(addressOf(list.getSelectedValue())));
        copyRow.addActionListener(e -> toClipboard(list.getSelectedValue()));
        menu.add(copyUrl);
        menu.add(copyRow);
        list.setComponentPopupMenu(menu);
        // A right-click selects the row it is over before the menu opens, so the items
        // act on what was clicked rather than on whatever was selected beforehand.
        list.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mousePressed(java.awt.event.MouseEvent e) {
                int row = list.locationToIndex(e.getPoint());
                if (row >= 0 && e.isPopupTrigger()) list.setSelectedIndex(row);
            }
            @Override public void mouseReleased(java.awt.event.MouseEvent e) {
                mousePressed(e);
            }
            // A double-click opens the row's address in the default browser: what the
            // model asked open-meteo for, as JSON, without a copy and a paste between.
            // Only on a row the click was really on - locationToIndex answers with the
            // last row for a click in the empty space below the list.
            @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() != 2 || !javax.swing.SwingUtilities.isLeftMouseButton(e)) return;
                int row = list.locationToIndex(e.getPoint());
                if (row < 0 || !list.getCellBounds(row, row).contains(e.getPoint())) return;
                browse(addressOf(served.getElementAt(row)));
            }
        });
        // Ctrl+C copies the address, that being the half of the row anybody reaches for.
        list.getInputMap(javax.swing.JComponent.WHEN_FOCUSED).put(
                javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_C,
                        java.awt.event.InputEvent.CTRL_DOWN_MASK), "copy-address");
        list.getActionMap().put("copy-address", new javax.swing.AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) {
                toClipboard(addressOf(list.getSelectedValue()));
            }
        });
        // Enter opens it, as a double-click does, for the keyboard.
        list.getInputMap(javax.swing.JComponent.WHEN_FOCUSED).put(
                javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ENTER, 0),
                "open-address");
        list.getActionMap().put("open-address", new javax.swing.AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) {
                browse(addressOf(list.getSelectedValue()));
            }
        });
        list.setToolTipText("The address this agent answered with. Double-click or Enter "
                + "opens it in your browser; Ctrl+C copies it; right-click for the whole line.");
    }

    /** The address half of a "location   ->   address" row, or the row if it has none. */
    private static String addressOf(String row) {
        if (row == null) return null;
        int arrow = row.indexOf("->");
        return arrow < 0 ? row.trim() : row.substring(arrow + 2).trim();
    }

    // Opens an address in the default browser, off the EDT - a browser being started can
    // take a moment, and the window should not freeze while it does. Only http(s): a row
    // with no address in it ("(none)") opens nothing. java.awt.Desktop where it can
    // browse; on a Linux desktop where it cannot, xdg-open, which is what it would use.
    private static void browse(String address) {
        if (address == null || !address.matches("(?i)https?://\\S+")) {
            say("No address on that line to open.");
            return;
        }
        say("Opening in your browser: " + address);
        Thread t = new Thread(() -> {
            try {
                if (java.awt.Desktop.isDesktopSupported()
                        && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.BROWSE)) {
                    java.awt.Desktop.getDesktop().browse(new java.net.URI(address));
                } else {
                    new ProcessBuilder("xdg-open", address).start();
                }
            } catch (Exception ex) {
                later(() -> say("Could not open " + address + ": " + ex.getMessage()));
            }
        }, "jrock-weather-browse");
        t.setDaemon(true);
        t.start();
    }

    private static void toClipboard(String text) {
        if (text == null || text.isEmpty() || "(none)".equals(text)) return;
        java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
                .setContents(new java.awt.datatransfer.StringSelection(text), null);
        say("Copied: " + text);
    }

    // The status line, wrapped rather than widening the window for a long message.
    private static void say(String text) {
        status.setText(text);
        // A wrapped line's height depends on the width it is given, so the area is pinned
        // to the width it HAS before the layout runs again - otherwise the row keeps the
        // height it had for the sentence before. Width 0 is a window not laid out yet.
        int wide = status.getWidth();
        if (wide > 0) status.setSize(wide, Short.MAX_VALUE);
        status.revalidate();
    }

    // ---- Plumbing --------------------------------------------------------------
    // Turns an automation API result into a stop, a null meaning there is nothing wrong.
    private static void check(String problem) {
        if (problem != null) throw new Stop(problem);
    }

    // A file's text, or null when there is none to read.
    private static String read(Path file) {
        if (file == null) return null;
        try {
            return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new Stop("could not read " + file + ": " + ex.getMessage());
        }
    }

    // The directory this source file sits in, which is where the prompt is looked for
    // (see JRockPushToTalk.ownDirectory).
    // This agent's own settings file, beside it: where its window was left (see
    // JRock.automationRememberWindow) - the one thing it keeps.
    private static final String SETTINGS = "jrock-weather.txt";

    private static Path ownDirectory() {
        String source = System.getProperty("jdk.launcher.sourcefile");
        if (source != null && !source.isBlank()) {
            Path parent = Paths.get(source).toAbsolutePath().normalize().getParent();
            if (parent != null) return parent;
        }
        try {
            java.security.CodeSource code =
                    JRockWeather.class.getProtectionDomain().getCodeSource();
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

    private static Thread daemon(Runnable body, String name) {
        Thread t = new Thread(body, name);
        t.setDaemon(true);
        return t;
    }

    private static void later(Runnable body) {
        javax.swing.SwingUtilities.invokeLater(body);
    }

    // Runs body on the event dispatch thread and waits for it.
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
