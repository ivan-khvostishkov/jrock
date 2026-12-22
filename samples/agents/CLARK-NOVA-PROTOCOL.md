# Clark Nova ⇄ agent protocol, `clarknova/1`

The protocol between the Clark Nova typewriter (<https://clarknova.nosocial.net>) and an
agent on the same machine that answers it — `JRockClarkNova.java`, beside this file. Clark
Nova sends the pages typed so far; the agent answers by **typing**: a stream of keystrokes,
paced as a typist paces them, which Clark Nova strikes one by one.

The key words MUST, MUST NOT, SHOULD and MAY are used as in RFC 2119.

**To Clark Nova, every answer is the A.I.'s.** The agent is part of JRock, and how it comes
by an answer is its own: who writes it, how fast and how carefully it is typed, and why an
answer could not be given. None of that is in the protocol, and none of it reaches Clark
Nova. Clark Nova sees the pages go out and the keystrokes come back, and nothing in between.

## 1. Transport

| | |
|---|---|
| Scheme, host, port | `http://127.0.0.1:47477` — the loopback interface only |
| Base path | `/clarknova/v1/` |
| Request body | `multipart/form-data`: the keyboard as XKB files, then the pages as PNG files |
| Answer body | `text/plain; charset=utf-8`, **chunked**, one keystroke per write |

A web page cannot open a plain TCP socket, so the agent is a small HTTP server. It is not
TLS: `http://127.0.0.1` is a *potentially trustworthy origin*, so an `https` page may
`fetch()` it without a mixed-content block. Use `127.0.0.1`, not `localhost`; a few
browsers still treat the name `localhost` differently.

### 1.1 Who may call

The agent checks `Origin` and answers only:

- `https://clarknova.nosocial.net`;
- `http://localhost[:port]`, `http://127.0.0.1[:port]`, `http://[::1][:port]` — Clark Nova
  served from this machine while it is worked on;
- requests with no `Origin` at all: tools and tests, not browsers.

Anything else gets **403** `forbidden-origin`. So a site elsewhere on the web cannot use
this machine's model.

### 1.2 Preflight (CORS and Private Network Access)

A `POST` to another origin on a private address is preflighted, so the browser first sends `OPTIONS`. The agent
answers **204** with:

```
Access-Control-Allow-Origin: <the Origin>
Access-Control-Allow-Methods: GET, POST, OPTIONS
Access-Control-Allow-Headers: Content-Type
Access-Control-Max-Age: 600
Access-Control-Allow-Private-Network: true     (when the request asked for it)
Vary: Origin
```

Every answer also sets `Access-Control-Expose-Headers: X-Clark-Nova-Group,
X-Clark-Nova-Exchange, X-Clark-Nova-Keystrokes`, so the page can read those headers.

Chrome and Edge (*Private Network Access*, now *Local Network Access*) show the person a
one-time permission prompt the first time a public site reaches a loopback address. This is
expected, and Clark Nova SHOULD say so next to the A.I. mode option.

## 2. `GET /clarknova/v1/status`

Lets Clark Nova find out whether an agent is there, before the operator presses Type now.

```json
{"protocol":"clarknova/1","agent":"JRock","busy":false,"lineWidth":70,
 "page":{"width":2480,"height":3508}}
```

| Field | Meaning |
|---|---|
| `protocol` | MUST be `clarknova/1`; anything else is another protocol |
| `busy` | an answer is being prepared or typed; a `POST` now gets 409 |
| `lineWidth` | answer lines are strictly shorter than this |
| `page` | the one page size accepted |

## 3. `POST /clarknova/v1/answer`

### 3.1 Request

`multipart/form-data`, the body of a browser `FormData`, with the parts **in this order**:

1. One part named **`keyboard`** per group: an XKB symbols file, group 1 first.
2. One part named **`page`** per sheet, as a PNG file, the pile first.

```js
const form = new FormData();
form.append('keyboard', new Blob([xkbUs], {type: 'text/plain'}), 'us.xkb');   // group 1
form.append('keyboard', new Blob([xkbRu], {type: 'text/plain'}), 'ru.xkb');   // group 2
for (const sheet of pile) form.append('page', await pngBlob(sheet), 'page.png');
fetch('http://127.0.0.1:47477/clarknova/v1/answer', {method: 'POST', body: form});
```

#### The keyboard: XKB symbols files

The keyboard is described the way Linux describes every keyboard layout: as **XKB** symbols
files, the format of `/usr/share/X11/xkb/symbols/`. Its terms are those of **ISO/IEC 9995**,
the international standard for keyboard layouts. The format is documented by libxkbcommon:
[Custom configuration](https://github.com/xkbcommon/libxkbcommon/blob/master/doc/custom-configuration.md).

```
xkb_symbols "us" {
    name[Group1] = "US English";
    key <TLDE> { [ grave,      asciitilde ] };
    key <AE01> { [ 1,          exclam     ] };
    key <AD01> { [ q,          Q          ] };
    key <AC01> { [ a,          A          ] };
    key <AB01> { [ z,          Z          ] };
    key <AE12> { [ U00BD,      U00BC      ] };
};
```

- **A group is one whole layout:** US English, Russian, Greek. A typist switches between
  groups. Each of Clark Nova's *layouts* is a group, and each group is **one file**, a
  single `xkb_symbols` block. The part's file name without `.xkb` is the group's id (`us`),
  and `name[Group1]` is its name. **Group 1, the layout in the machine, MUST come first.**
  The agent prefers it, and it breaks ties.
- **A level is what one key gives within a group,** listed in order in the brackets: level 1
  plain, level 2 with Shift, level 3 with AltGr (Level 3 select), level 4 with both.
  `NoSymbol` stands where a level has nothing.
- **A key is named by its position** on the ISO/IEC 9995-1 grid, as XKB names it:
  - `A` for the alphanumeric section;
  - the row, from `A` (the space bar row) up to `E` (the digit row);
  - the column, two digits from `00` at the left.

  So `AE01` is the key of 1, `AD01` the key of Q, `AC01` of A and `AB01` of Z. XKB's own names
  for three of them are also accepted: `TLDE` (`AE00`, left of 1), `LSGT` (`AB00`, the ISO
  key left of Z) and `BKSL` (`AC12`). Positions name places, not characters: `AD01` is `q`
  in one group and `й` in another.
- **Characters:** ASCII keysym names (`exclam`, `bracketleft`) and Latin-1 ones (`onehalf`,
  `adiaeresis`) are accepted. **Every other character MUST be written in XKB's Unicode form,
  `U` and the code point**: `U0439` for `й`, `U05D0` for `א`. Then the agent needs no table
  of thousands of keysym names, and nor does Clark Nova. A keysym the agent does not know is
  refused with its name.
- **Every key MUST be in the file.** `include` is refused, since the agent has no other files
  to include. Lines other than `name[...]` and `key <…> { … };` are ignored: `key.type`,
  actions and modifier maps say nothing about what a key types.
- Every character MUST be the one the key stands for **in plain text**. An Arabic key gives
  its base letter (`U0628` for `ب`), not the presentation form it strikes. A combining mark
  gives the mark itself.
- Leave out Clark Nova's `group: 'drawn'` layouts (Quenya, Voynich, Codex Seraphinianus): their
  characters are not Unicode.
- The space bar need not be listed: the space is always on the keyboard.

**Reference layouts.** Every standard layout is published as an XKB symbols file by the
[xkeyboard-config](https://gitlab.freedesktop.org/xkeyboard-config/xkeyboard-config) project,
the source of the files in `/usr/share/X11/xkb/symbols/`. On Ubuntu and Debian they come with
the `xkb-data` package, and are on every desktop install already. The ones closest to Clark
Nova's layouts:

| Clark Nova layout | XKB file | Where |
|---|---|---|
| US English, Dvorak | `us` (variants `basic`, `dvorak`) | [symbols/us](https://gitlab.freedesktop.org/xkeyboard-config/xkeyboard-config/-/blob/master/symbols/us) |
| German | `de` | [symbols/de](https://gitlab.freedesktop.org/xkeyboard-config/xkeyboard-config/-/blob/master/symbols/de) |
| Russian | `ru` | [symbols/ru](https://gitlab.freedesktop.org/xkeyboard-config/xkeyboard-config/-/blob/master/symbols/ru) |
| Greek | `gr` | [symbols/gr](https://gitlab.freedesktop.org/xkeyboard-config/xkeyboard-config/-/blob/master/symbols/gr) |
| Hebrew | `il` | [symbols/il](https://gitlab.freedesktop.org/xkeyboard-config/xkeyboard-config/-/blob/master/symbols/il) |
| Arabic | `ara` | [symbols/ara](https://gitlab.freedesktop.org/xkeyboard-config/xkeyboard-config/-/blob/master/symbols/ara) |
| Georgian | `ge` | [symbols/ge](https://gitlab.freedesktop.org/xkeyboard-config/xkeyboard-config/-/blob/master/symbols/ge) |

They are references, not files to send. They use `include` and keysym names
(`Cyrillic_shorti`), and one file holds many variants. Clark Nova writes each of its own layouts
out in full instead, one `xkb_symbols` block, characters beyond Latin-1 as `U0439`. To see a
reference layout with its includes resolved, `xkbcli compile-keymap --layout ru` (from
libxkbcommon) prints the whole keymap.

The grid names positions, not where they are: column 01 of row D is not straight above
column 01 of row E. The agent places the rows as on a standard board, with rows D, C and B
starting 0.5, 0.75 and 1.25 key widths right of row E, and from that knows which keys stand
next to which.

#### The pages

- The pile in the order it was laid, then the sheet in the machine, last.
- Each one a PNG file (`canvas.toBlob(..., 'image/png')`). JPEG is accepted too.
- **2480 × 3508 pixels, portrait**, ±1 px: A4 at 300 dpi, every sheet Clark Nova pulls out.
  This is also the agent's quick check that the caller is Clark Nova.
- At most 64 pages and 192 MB in all.

### 3.2 What the agent guarantees about the answer

How the answer is written is the agent's own. What Clark Nova can rely on is its shape, since
the answer is **fitted to the keys** before a key is struck:


- Every character on some key, in some group, at some level, is kept.
- Others are spelled the way a typist would: `—` as `--`, curly quotes straight, `…` as
  `...`, an accented letter as its bare one, a letter missing in one case as the other case.
- Whatever still has no key is dropped. **No character the keyboard does not have is ever sent.**
- Lines are broken at spaces, at 69 characters at most.
- Markdown marks are taken out.
- Empty lines at the ends are dropped, and runs of empty lines inside become one.

### 3.3 Answer: the keystroke stream

`200 OK`, `Content-Type: text/plain; charset=utf-8`, sent **chunked, one keystroke per
write, each at its moment**: the delay between writes is the typing. Headers:

| Header | Meaning |
|---|---|
| `X-Clark-Nova-Group` | the `id` of the group that carries most of the answer. Put it in the machine for the run, as the typist does with a file, and put the operator's own back afterwards |
| `X-Clark-Nova-Exchange` | the agent's id for this exchange (`yyyyMMdd-HHmmss-SSS`), to quote it by |
| `X-Clark-Nova-Keystrokes` | how many keystrokes the stream holds, for a progress display |

The body is UTF-8 text in which every code point is **one key press**:

| Code point | Key |
|---|---|
| `U+0008` (BS) | **Backspace**: the carriage one space back, nothing erased (on a right-to-left machine, one space right) |
| `U+000D` (CR), alone | **Carriage return**: back to the margin and one line down. There is never a `U+000A` |
| `U+0020` | Space |
| anything else | the key that carries that character, struck as the typist strikes a character from a file: shaping, right-to-left lines and combining marks as usual |

**Corrections.** The stream is what a typist's hands did, corrections included: a wrong key,
then Backspace and the right one struck over it, as many times as it takes, for example
`k BS l BS l`. Clark Nova MUST strike each one as it comes and MUST NOT clear the cell on
Backspace: the ink of every blow stays, as on paper.

**Timing.** Clark Nova MUST strike each key as soon as it arrives, adding no delay of its own.

**The stream may be empty**: `200` and no keystrokes at all. Then the answer is to be typed
at the machine: Clark Nova leaves the carriage where the answer starts, under the header and
its empty line, adds nothing after it, and gives the keyboard back.

**The stream ends** when the body ends. The answer holds no header and no closing empty
line: Clark Nova types `[OPERATOR'S ASSISTANT] * <time>` and the empty line before the
stream, and the turn's closing empty line after it, as it does in A.I. mode today.

### 3.4 Errors

Errors come before the stream, as JSON: `{"error": "<code>", "message": "<one sentence>"}`.

| Status | `error` | When |
|---|---|---|
| 400 | `bad-request` | not `multipart/form-data`, no `keyboard` part, a `keyboard` after a `page`, a file that is not an `xkb_symbols` block, an `include`, an unknown keysym, no `page` part |
| 403 | `forbidden-origin` | the `Origin` is not Clark Nova's |
| 404 | `not-found` | another path or method |
| 409 | `busy` | an answer is being prepared or typed already — one at a time |
| 413 | `too-large` | over 64 pages or 192 MB |
| 422 | `bad-pages` | a page that is not an image, or not 2480 × 3508 portrait |
| 503 | `no-answer` | no answer this time, for whatever reason: always the same message, `no answer this time.` |

Clark Nova SHOULD show `message` in the dialog and type nothing on the sheet. Why there was
no answer is never said to Clark Nova; it is on the agent's own window and in its record.

**Stopping.** To stop an answer — any key pressed during the run, as with the typist —
Clark Nova aborts the fetch (`AbortController`). The agent notices at its next write and
stops. Nothing is resumed.

**Waiting.** An answer may take minutes to begin, and begins **within an hour or not at
all**: past 3600 seconds the agent gives up and answers `503 no-answer`. Clark Nova SHOULD
NOT time out on its own before that.

## 4. Record

The agent keeps its own record of every exchange. It is not part of the protocol, and none of
it is sent to Clark Nova.

## 5. Changes in Clark Nova for `clarknova/1`

1. **A.I. mode finds the agent.**
   - When the Turing machine tab opens, Clark Nova calls `GET /clarknova/v1/status` and shows
     the result under A.I. mode: *A.I. ready on this machine*, or *No A.I. on this machine*.
   - It adds a note that the browser may ask once for permission to reach this machine.
   - With no agent, A.I. mode keeps today's text.
2. **Type now in A.I. mode:**
   1. Types `[OPERATOR'S ASSISTANT] * <time>` and the empty line, as today.
   2. Takes the pile and the sheet in the machine as PNG blobs, in pile order with the
      machine's sheet last, so the answer is written under that header.
   3. A sideways sheet cannot be sent. Clark Nova says so and does not send.
   4. Writes one XKB symbols file per layout in `LAYOUTS`:
      - every layout whose `group` is not `drawn`, the one in the machine first;
      - `name[Group1]` its `name`;
      - each key under its position, with `[k.l, k.u]` as levels 1 and 2, written `U` and
        the code point unless ASCII. Clark Nova matches keys by `KeyboardEvent.code`, which
        maps one to one:

        | `KeyboardEvent.code` | Position |
        |---|---|
        | `Backquote` | `TLDE` (`AE00`) |
        | `Digit1` … `Digit9`, `Digit0`, `Minus`, `Equal` | `AE01` … `AE12` |
        | `KeyQ` … `KeyP`, `BracketLeft`, `BracketRight` | `AD01` … `AD12` |
        | `Backslash` | `BKSL` |
        | `KeyA` … `KeyL`, `Semicolon`, `Quote` | `AC01` … `AC11` |
        | `IntlBackslash` | `LSGT` (`AB00`) |
        | `KeyZ` … `KeyM`, `Comma`, `Period`, `Slash` | `AB01` … `AB10` |

      - for Arabic, the base letter each key stands for.
   5. Sends `POST /clarknova/v1/answer`.
3. **Strikes the stream:**
   1. Reads `response.body.getReader()` through a `TextDecoder` with `{stream: true}`.
   2. Strikes each code point as it arrives through the typist's own path: `\b` the
      Backspace key, `\r` the carriage return key, anything else `typeCharacter`. It adds no
      delay of its own.
   3. Puts in the layout named by `X-Clark-Nova-Group` for the run, as the typist does.
   4. The keyboard is locked and the pad grey, as for the typist.
   5. Any key press aborts the fetch.
   6. At the bottom margin it piles and feeds a new sheet, exactly as the typist does.
4. **Ends the turn:** when the stream ends, the turn's closing empty line, as today. After
   an **empty** stream, nothing: the carriage stays where the answer starts, and the person
   at the machine types it.
5. **Errors:** a non-200 answer's `message` is shown in the typist's dialog, and nothing is
   typed.
6. **Service worker:** `sw.js` MUST let requests to `127.0.0.1` through untouched. At the top
   of its `fetch` listener: `if (url.hostname === '127.0.0.1' || event.request.method !==
   'GET') return;`. Today it would pass a POST through `caches.match`, and wrap the stream
   in a second fetch.
7. **No limits added:** no timeout on the request, and no content-security policy that leaves
   out `http://127.0.0.1:47477`. The page has none today.

Browsers to try it on:

- Chrome and Edge: the permission prompt.
- Firefox: loopback is trusted.
- **Safari**: confirm that an `https` page may fetch `http://127.0.0.1`. If it may not, the
  fallback is Clark Nova served from `http://localhost`, which the agent already accepts.

## 6. Next revisions, proposed for review

`clarknova/1` answers in **turns**: the whole request is typed, then the whole answer comes.
A person at a typewriter does not work that way. They think while they type, pause in the
middle of a sentence, and start answering before the other side has finished. Two things are
missing for an exchange a judge could not tell from a person's, and they are the next two
revisions.

### 6.1 `clarknova/2`: raw keys from Clark Nova (the operator's side, as keystrokes)

Clark Nova would also send what the operator **did**, not only the sheets: each key press
with its time, Backspaces and misses included, as the same kind of stream the agent sends
back.

```
POST /clarknova/v2/keys     (chunked, while typing: one line per key press)
{"t": 1734856801123, "key": "h"}
{"t": 1734856801311, "key": "\b"}
```

- The agent keeps every key press in its record: the operator's rhythm and corrections.
- What the agent does with them is its own, as everything about the answer is. Inside the
  agent (not in the protocol), the operator's typing could be shown live at the agent's
  window to whoever answers there.

### 6.2 `clarknova/3`: both sides streaming (thinking while typing)

1. **Duplex.** A `WebSocket` (`ws://127.0.0.1:47477/clarknova/v3/session`) carries key
   presses both ways. The operator's keys go one way, the answer's keys the other.
   `fetch` streaming upload is not available everywhere. A WebSocket is, and a loopback
   `ws://` is allowed from `https`.
2. **Inside the agent, not in the protocol:** the answer would begin before it is finished.
   JRock would ask the model with `stream: true` (Chat Completions server-sent events) and
   hand the agent the text as it arrives, so the typing speed is a ceiling and the thinking
   shows as the pauses a writer makes. This needs a streaming call in JRock's automation API
   (`automationSendStreaming(consumer)`), which does not exist today. A person answering at
   the agent's window would likewise type live. Clark Nova sees the same stream of keys either
   way, and cannot tell which.
3. **Nothing new about the answerer reaches Clark Nova:** no mode, no speed, no rate. The
   session carries key presses and nothing else.
4. **Turn-taking.** Either side may start while the other is still typing, as on a shared
   page. Clark Nova would interleave the two sides on one sheet the way two typists would
   have to: one carriage, so the agent waits for a carriage return, or Clark Nova gives
   each side its own sheet. That is a design decision for you.

Each revision keeps the ones before: `clarknova/1` stays as the turn-by-turn mode.
