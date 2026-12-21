# Working on JRock

- Commit straight to `main` and push. No pull requests.
- Commit as `Ivan Khvostishkov <87804596+ivan-khvostishkov@users.noreply.github.com>`.
  No `Co-Authored-By`, no `Claude-Session`, and no other Claude metadata in commits,
  PRs or files.
- **Every change bumps the version**, so the user always knows which build they are on:
  the patch number for a fix or a small change, the minor number for a new feature.
  The version is in four places that must match - `JRockWebVersionTest` checks them:
  - `JRock.java`: `private static final String VERSION`
  - `jrock-web/index.html`: `<title>`, the header's `webVersion` span, and `WEB_VERSION`
  - `jrock-web/sw.js`: `const VERSION`
- Say the new version number in the reply that reports the change.
- Tests: `cd tests && LANG=C.UTF-8 LC_ALL=C.UTF-8 xvfb-run -a -s "-screen 0 1280x1024x24" mvn -B -q test`.
  `JRockAutomationDocTest` and `JRockXpdfIncludeTest` need **xpdf's** `pdftohtml` and `pdftotext`
  on PATH - not Poppler's, which Ubuntu installs under the same names and which takes other options
  and writes no folder of pages. Without xpdf's, those two fail and nothing else should. To get them
  (as the Tests workflow does; needs dl.xpdfreader.com):
  `curl -sSL https://dl.xpdfreader.com/xpdf-tools-linux-4.06.tar.gz | tar xz -C /opt && cp /opt/xpdf-tools-linux-4.06/bin64/pdftohtml /opt/xpdf-tools-linux-4.06/bin64/pdftotext /usr/local/bin/`
- **The README's ending never changes.** Its last lines are always the build hashes
  block, then "Or, if you want to modify the source and run it in place (no build step):",
  then a `sh` block whose only line is `java JRock.java`. Insert new material anywhere
  before that final chapter's ending - never after it, and never in place of it.
- **Words follow the README's Glossary (§05)**, in the UI, the log, comments, identifiers
  and the README alike: the operator's message is a **request** (not a "question"), the
  assistant's is an **answer** (not a "reply"), and both are **messages**; the **prompt** is
  the text not sent yet; the person is the **operator** (the models' "user"); a model's ask of
  an agent is a **helper request**; the models are **LLVMs** and **foundation models**.
  HTTP's "request"/"response", API names ("Chat Completions", "Responses") and e-mail
  replies keep their own words.
