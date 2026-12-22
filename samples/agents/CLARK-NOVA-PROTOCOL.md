# Clark Nova ⇄ agent protocol, `clarknova/1`

The protocol between the Clark Nova typewriter (<https://clarknova.nosocial.net>) and an
agent on the same machine that answers it — `JRockClarkNova.java`, beside this file. Clark
Nova sends the pages typed so far; the agent answers by **typing**: a stream of keystrokes,
paced as a typist paces them, which Clark Nova strikes one by one.

The key words MUST, MUST NOT, SHOULD and MAY are used as in RFC 2119.

## 1. Transport

| | |
|---|---|
| Scheme, host, port | `http://127.0.0.1:47477` — the loopback interface only |
| Base path | `/clarknova/v1/` |
| Request body | JSON, UTF-8, `Content-Type: application/json` |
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

`POST` with JSON is not a "simple" request, so the browser first sends `OPTIONS`. The agent
answers **204** with:

```
Access-Control-Allow-Origin: <the Origin>
Access-Control-Allow-Methods: GET, POST, OPTIONS
Access-Control-Allow-Headers: Content-Type
Access-Control-Max-Age: 600
Access-Control-Allow-Private-Network: true     (when the request asked for it)
Vary: Origin
```

Every answer also sets `Access-Control-Expose-Headers: X-Clark-Nova-Layout,
X-Clark-Nova-Exchange, X-Clark-Nova-Keystrokes`, so the page can read those headers.

Chrome and Edge (*Private Network Access*, now *Local Network Access*) show the person a
one-time permission prompt the first time a public site reaches a loopback address. This is
expected, and Clark Nova SHOULD say so next to the A.I. mode option.

## 2. `GET /clarknova/v1/status`

Lets Clark Nova find out whether an agent is there, before the operator presses Type now.

```json
{"protocol":"clarknova/1","agent":"JRock Clark Nova agent","mode":"ai","busy":false,
 "wpm":40,"errorPercent":3,"lineWidth":70,"page":{"width":2480,"height":3508}}
```

| Field | Meaning |
|---|---|
| `protocol` | MUST be `clarknova/1`; anything else is another protocol |
| `mode` | `ai` (the model answers) or `human` (the operator at the agent's window answers) |
| `busy` | an answer is being prepared or typed; a `POST` now gets 409 |
| `wpm`, `errorPercent` | the agent's typing speed and miss rate, for display only |
| `lineWidth` | answer lines are strictly shorter than this |
| `page` | the one page size accepted |

## 3. `POST /clarknova/v1/answer`

### 3.1 Request

```json
{
  "layouts": [
    {"id": "us", "name": "US English", "rows": [
      {"offset": 0,    "keys": [["`","~"], ["1","!"], ["2","@"], ...]},
      {"offset": 1.5,  "keys": [["q","Q"], ["w","W"], ...]},
      {"offset": 1.75, "keys": [["a","A"], ...]},
      {"offset": 2.25, "keys": [["z","Z"], ...]}
    ]},
    {"id": "ru", "name": "Russian (ЙЦУКЕН)", "rows": [ ... ]}
  ],
  "pages": ["data:image/png;base64,iVBORw0KG...", "data:image/png;base64,..."]
}
```

**`layouts`** — the keyboards a typist could type the answer on.

- The layout in the machine MUST come first. The agent prefers it, and it breaks ties.
- Leave out layouts whose characters are not Unicode: Clark Nova's `group: 'drawn'` ones
  (Quenya, Voynich, Codex Seraphinianus). Every character sent MUST be the character the key
  stands for **in plain text**. An Arabic key sends its base letter (`ب`), not the
  presentation form it strikes. A combining mark sends the mark itself.
- `rows` go top to bottom. `keys` go left to right, one key each, as `[plain, shifted]`. A
  key with nothing on a level has `""` there.
- `offset` is where the row's first key starts, in key widths from the left of the top row.
  It MAY be left out; the defaults are 0, 1.5, 1.75, 2.25 and 2.75. The agent uses offsets to
  find a key's neighbours, the keys a finger aiming at it can land on: either side in its
  row, and the keys above and below whose centres are within one key width.
- `rtl: true` MAY be given; the agent does not need it.

**`pages`** — the conversation so far, as the sheets themselves:

- The pile in the order it was laid, then the sheet in the machine, last.
- Each one a `data:image/png;base64,…` URL (`canvas.toDataURL('image/png')`). JPEG is
  accepted too.
- **2480 × 3508 pixels, portrait**, ±1 px: A4 at 300 dpi, every sheet Clark Nova pulls out.
  This is also the agent's quick check that the caller is Clark Nova.
- At most 64 pages and 192 MB in all.

### 3.2 What the agent does with them

**`mode: ai`.** The pages go to the model as images, in order, with
`jrock-prompt-clarknova-request.txt` in front of them. The system message
(`jrock-prompt-clarknova-system.txt`) tells the model:

- the conversation arrives as typewritten pages, the operator's messages under
  `[HUMAN OPERATOR]` and the assistant's under `[OPERATOR'S ASSISTANT]`;
- to write the next answer's text alone, with no header, date or time;
- to write plain text with no Markdown;
- to keep lines strictly shorter than 70 characters;
- to use only the layouts' characters, which are listed for it.

Nothing else about the exchange is said to the model.

**`mode: human`.** The pages are shown at the agent's window, and the operator there types or
pastes the answer, or presses **Fall back to A.I.** to hand the turn to the model: its answer
(asked exactly as in `ai` mode) lands in the box, to review, edit or write over. Nothing is
sent until they press **Type it**.

Either way the answer is then **fitted to the keys**:

- Every character that is on some key of the layouts is kept.
- Others are spelled the way a typist would: `—` as `--`, curly quotes straight, `…` as
  `...`, an accented letter as its bare one, a letter missing in one case as the other case.
- Whatever still has no key is dropped. **No character outside the layouts is ever sent.**
- Lines are broken at spaces, at 69 characters at most.
- Markdown marks are taken out.
- Empty lines at the ends are dropped, and runs of empty lines inside become one.

### 3.3 Answer: the keystroke stream

`200 OK`, `Content-Type: text/plain; charset=utf-8`, sent **chunked, one keystroke per
write, each at its moment**: the delay between writes is the typing. Headers:

| Header | Meaning |
|---|---|
| `X-Clark-Nova-Layout` | the `id` of the layout that carries most of the answer. Put it in the machine for the run, as the typist does with a file, and put the operator's own back afterwards |
| `X-Clark-Nova-Exchange` | the agent's id for this exchange (`yyyyMMdd-HHmmss-SSS`), the name of its record folder |
| `X-Clark-Nova-Keystrokes` | how many keystrokes the stream holds, for a progress display |

The body is UTF-8 text in which every code point is **one key press**:

| Code point | Key |
|---|---|
| `U+0008` (BS) | **Backspace**: the carriage one space back, nothing erased (on a right-to-left machine, one space right) |
| `U+000D` (CR), alone | **Carriage return**: back to the margin and one line down. There is never a `U+000A` |
| `U+0020` | Space |
| anything else | the key that carries that character, struck as the typist strikes a character from a file: shaping, right-to-left lines and combining marks as usual |

**Misses and corrections.** A miss is a neighbouring key struck before the right one; it is
corrected the way it is on paper, by striking over it:

```
"l" missed once:   k  BS  l  BS  l
"l" missed twice:  k  BS  o  BS  l  BS  l  BS  l
```

After a miss, Backspace and the next try. Once the right key is struck, Backspace and the
right key once more for every miss, so the right letter wins over the ink beneath it. This is
also why the ink builds up: Clark Nova MUST NOT clear the cell on Backspace.

**Timing.** Clark Nova MUST strike each key as soon as it arrives, adding no delay of its own.

**The stream ends** when the body ends. The answer holds no header and no closing empty
line: Clark Nova types `[OPERATOR'S ASSISTANT] * <time>` and the empty line before the
stream, and the turn's closing empty line after it, as it does in A.I. mode today.

### 3.4 Errors

Errors come before the stream, as JSON: `{"error": "<code>", "message": "<one sentence>"}`.

| Status | `error` | When |
|---|---|---|
| 400 | `bad-request` | not JSON, no `layouts`, no `pages`, a page that is not a base64 image data URL |
| 403 | `forbidden-origin` | the `Origin` is not Clark Nova's |
| 404 | `not-found` | another path or method |
| 409 | `busy` | an answer is being prepared or typed already — one at a time |
| 413 | `too-large` | over 64 pages or 192 MB |
| 422 | `bad-pages` | a page that is not an image, or not 2480 × 3508 portrait |
| 502 | `model-failed` | the model did not answer, or nothing in its answer can be typed |
| 503 | `no-answer` | human mode: the agent's window was closed before an answer was typed |

Clark Nova SHOULD show `message` in the dialog and type nothing on the sheet.

**Stopping.** To stop an answer — any key pressed during the run, as with the typist —
Clark Nova aborts the fetch (`AbortController`). The agent notices at its next write, stops,
and records how far it got. Nothing is resumed.

**Waiting.** In human mode the answer waits for a person, with no limit. In A.I. mode the
model has 300 s. Clark Nova SHOULD NOT time out on its own while the request is open.

## 4. Record

Every exchange is kept by the agent in `clarknova/<exchange id>/`, beside the agent:

| File | Holds |
|---|---|
| `page-NN.png` | the pages as they came |
| `answer.txt` | the model's or the operator's answer, as written |
| `typed.txt` | the same answer fitted to the keys |
| `keystrokes.txt` | every keystroke with its delay in ms, misses marked |
| `exchange.txt` | mode, page hashes (SHA-256), layouts, typing speed, miss rate, **the random seed**, counts, the total typing time, and any failure |

The answer, the speed, the miss rate and the seed are enough to type it again keystroke for
keystroke.

## 5. Changes in Clark Nova for `clarknova/1`

1. **A.I. mode finds the agent.**
   - When the Turing machine tab opens, Clark Nova calls `GET /clarknova/v1/status` and shows
     the result under A.I. mode: *Agent found: the model answers, 40 wpm, 3% misses* or
     *No agent on this machine*.
   - It adds a note that the browser may ask once for permission to reach this machine.
   - With no agent, A.I. mode keeps today's text.
2. **Type now in A.I. mode:**
   1. Types `[OPERATOR'S ASSISTANT] * <time>` and the empty line, as today.
   2. Takes the pile and the sheet in the machine as PNG data URLs, in pile order with the
      machine's sheet last, so the model sees the header it answers under.
   3. A sideways sheet cannot be sent. Clark Nova says so and does not send.
   4. Builds `layouts` from `LAYOUTS`:
      - every layout whose `group` is not `drawn`, the one in the machine first;
      - each row's keys as `[k.l, k.u]`;
      - each row's `offset` from the pad's own geometry;
      - for Arabic, the base letter each key stands for.
   5. Sends `POST /clarknova/v1/answer`.
3. **Strikes the stream:**
   1. Reads `response.body.getReader()` through a `TextDecoder` with `{stream: true}`.
   2. Strikes each code point as it arrives through the typist's own path: `\b` the
      Backspace key, `\r` the carriage return key, anything else `typeCharacter`. It adds no
      delay of its own.
   3. Puts in the layout named by `X-Clark-Nova-Layout` for the run, as the typist does.
   4. The keyboard is locked and the pad grey, as for the typist.
   5. Any key press aborts the fetch.
   6. At the bottom margin it piles and feeds a new sheet, exactly as the typist does.
4. **Ends the turn:** when the stream ends, the turn's closing empty line, as today.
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

- The agent keeps every key press in the record: the operator's rhythm and corrections,
  for the judges to compare with the machine's.
- The model still reads the pages. The keystrokes are evidence, not input.
- On the agent's side, **human mode** gets them live. The person answering sees the
  operator typing as it happens, on the agent's window, not only the finished sheet.

### 6.2 `clarknova/3`: both sides streaming (thinking while typing)

1. **Duplex.** A `WebSocket` (`ws://127.0.0.1:47477/clarknova/v3/session`) carries key
   presses both ways. The operator's keys go one way, the answer's keys the other.
   `fetch` streaming upload is not available everywhere. A WebSocket is, and a loopback
   `ws://` is allowed from `https`.
2. **The model streams.** JRock would ask with `stream: true` (Chat Completions server-sent
   events) and hand the agent the text as it arrives. The agent types each word as it comes,
   so the typing speed is a ceiling and the model's thinking shows as the pauses a writer
   makes. This needs a streaming call in JRock's automation API
   (`automationSendStreaming(consumer)`), which does not exist today.
3. **Human mode streams too.** The agent's answer box would send each key as it is pressed,
   so the person on the other side types live, at their own speed and with their own misses.
   The agent's noise model is then off, since a person makes their own.
4. **Turn-taking.** Either side may start while the other is still typing, as on a shared
   page. Clark Nova would interleave the two sides on one sheet the way two typists would
   have to: one carriage, so the agent waits for a carriage return, or Clark Nova gives
   each side its own sheet. That is a design decision for you.

Each revision keeps the ones before: `clarknova/1` stays as the turn-by-turn mode.
