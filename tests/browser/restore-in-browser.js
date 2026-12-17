// LOAD FROM BACKUP, IN A REAL BROWSER: the web build served from a folder, JRock started
// in library mode (#shots), a backup handed to it, and automationRestore run twice into
// the same folder - the second time into the folder JRock is then working in, which is
// the one a phone restores into. Then the restored files are read back out of the
// browser's storage and checked.
//
// The JUnit tests restore on a desktop JVM; this is the browser's storage, which is
// where a restore once reported success and put back nothing.
//
//   javac -encoding UTF-8 --release 11 -d out JRock.java && java .github/build/BuildJar.java
//   mkdir -p /tmp/rt/src/__JRock && printf 'ABSK-test\r\n' > /tmp/rt/src/__JRock/bedrock-key.txt
//   java -cp out tests/browser/MakeBackup.java /tmp/rt/src /tmp/rt/backup.zip
//   mkdir -p /tmp/rt/dist && cp jrock-web/* jrock.jar /tmp/rt/dist/
//   xvfb-run -a node tests/browser/restore-in-browser.js /tmp/rt/dist /tmp/rt/backup.zip
//
// Needs Playwright with a Chromium, and the network to reach cjrtnc.leaningtech.com.
// Exits 0 when both restores worked and the key came back; prints why not otherwise.
const { chromium } = require('playwright');
const http = require('http'), fs = require('fs'), path = require('path');

const [dist, zip, target = '/files/grock', shot] = process.argv.slice(2);
const types = { '.html': 'text/html', '.js': 'text/javascript', '.json': 'application/json',
  '.png': 'image/png', '.ico': 'image/x-icon', '.jar': 'application/java-archive' };
const server = http.createServer((q, r) => {
  let p = decodeURIComponent(q.url.split('?')[0].split('#')[0]);
  if (p === '/') p = '/index.html';
  const f = p === '/backup.zip' ? zip : path.join(dist, p);
  if (!fs.existsSync(f)) { r.writeHead(404); return r.end(); }
  r.writeHead(200, { 'Content-Type': types[path.extname(f)] || 'application/octet-stream' });
  fs.createReadStream(f).pipe(r);
});

(async () => {
  await new Promise(ok => server.listen(0, '127.0.0.1', ok));
  const port = server.address().port;
  // Not headless: headless Chromium starts CheerpJ and the JVM then exits unpainted.
  const browser = await chromium.launch({ headless: false });
  const page = await browser.newPage({ viewport: { width: 1200, height: 900 } });
  await page.goto(`http://127.0.0.1:${port}/?home#shots`);
  await page.waitForFunction(() => !!window.jrock, null, { timeout: 300000 });
  // window.jrock is there before main() has returned, and a call into Java meanwhile is
  // refused ("Java code still running"): asked again until one is taken.
  for (let i = 0; ; i++) {
    try {
      const begun = await page.evaluate(() => window.jrock.automationBegin('restore in the browser'));
      if (begun === null) break;
      if (!String(begun).includes('no window yet')) throw new Error('automationBegin: ' + begun);
    } catch (e) {
      if (!String(e).includes('still running') || i > 300) throw e;
    }
    await page.waitForTimeout(1000);
  }
  const result = await page.evaluate(async (target) => {
    const bytes = new Uint8Array(await (await fetch('/backup.zip')).arrayBuffer());
    cheerpOSAddStringFile('/str/backup.zip', bytes);
    const j = window.jrock;
    const runs = [];
    for (let k = 0; k < 2; k++) {
      const t0 = Date.now();
      runs.push({ failure: await j.automationRestore('/str/backup.zip', target),
                  ms: Date.now() - t0 });
    }
    await j.automationEnd(null);
    return { runs };
  }, target);
  // Read back in a step of its own: CheerpJ refuses a file read from JavaScript while a
  // call into Java made in the same step is still unwinding.
  await page.waitForTimeout(3000);
  Object.assign(result, await page.evaluate(async (target) => {
    const read = async f => {
      try { return await (await cjFileBlob(f)).text(); } catch (e) { return null; }
    };
    return { key: await read(target + '/__JRock/bedrock-key.txt'),
             staging: await read(target + '/__JRock.restoring/__JRock/bedrock-key.txt') };
  }, target));
  console.log(JSON.stringify(result, null, 2));
  if (shot) { await page.waitForTimeout(4000); await page.screenshot({ path: shot }); }
  await browser.close();
  server.close();
  const ok = result.runs.every(r => r.failure === null)
      && result.key && result.key.trim().length > 0 && result.staging === null;
  console.log(ok ? 'RESTORE IN THE BROWSER: OK' : 'RESTORE IN THE BROWSER: FAILED');
  process.exit(ok ? 0 : 1);
})().catch(e => { console.error(e); process.exit(1); });
