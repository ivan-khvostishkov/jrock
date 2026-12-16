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
  Without xpdf installed, `JRockAutomationDocTest` and `JRockXpdfIncludeTest` fail; nothing else should.
