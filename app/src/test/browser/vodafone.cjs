// TESLINK_TEST_CLASSPATH includes controller classes, Kotlin stdlib and android.jar.
// Set TESLINK_LIVE_DEMOS=1 to exercise the publishers' real HTTPS services.
const {chromium} = require('playwright');
const {spawn} = require('node:child_process');
const assert = require('node:assert/strict');
const {once} = require('node:events');
const readline = require('node:readline');
const path = require('node:path');
const fs = require('node:fs/promises');

async function report(page) {
  const pending = page.waitForEvent('download');
  await page.locator('#tv-export').click();
  const file = await (await pending).path();
  return JSON.parse(await fs.readFile(file, 'utf8')).vodafoneTV;
}
async function finish(page) {
  await page.locator('#tv-stop').waitFor({state:'hidden', timeout:160000});
}
async function main() {
  const java = process.env.JAVA_HOME ? path.join(process.env.JAVA_HOME, 'bin/java') : 'java';
  const fixture = spawn(java, ['-cp', process.env.TESLINK_TEST_CLASSPATH,
    path.join(__dirname, 'VodafoneFixture.java'), path.resolve(__dirname, '../../main/assets')], {stdio:['pipe','pipe','inherit']});
  let browser;
  try {
    const lines = readline.createInterface({input:fixture.stdout});
    const [port] = await Promise.race([once(lines, 'line'), once(fixture, 'exit').then(() => { throw Error('Fixture exited'); })]);
    browser = await chromium.launch({executablePath:process.env.CHROME_PATH, headless:true,
      args:['--host-resolver-rules=MAP teslahub.local 127.0.0.1', '--no-proxy-server']});
    for (const host of ['127.0.0.1','teslahub.local']) {
      const page = await browser.newPage({viewport:{width:773,height:601}});
      const errors = [];
      page.on('pageerror', e => errors.push(e.message));
      // Only Android-specific heartbeat endpoints are fixtures. The remaining requests hit LocalHttpServer.
      await page.route(/\/api\/(state|report|ping)$/, route => route.fulfill({json:{}}));
      const live = !!process.env.TESLINK_LIVE_DEMOS;
      if (!live) await page.route('https://**/*', route => route.abort());
      await page.goto('http://' + host + ':' + port);
      await page.locator('#vodafone').click();
      assert(await page.locator('#tv-play').isDisabled());
      await page.locator('#tv-parked').check();
      await page.locator('#tv-advanced').click();
      await finish(page);
      for (const id of live ? ['mp4','drm','ccc','camara'] : ['drm']) {
        if (id !== 'drm') await page.locator('#tv-source').selectOption(id);
        await page.locator(id === 'drm' ? '#tv-drm' : '#tv-play').click();
        await finish(page);
      }
      const result = await report(page);
      console.log(host, Object.fromEntries(Object.entries(result.tests).map(([k,v]) => [k, v.status + ' ' + v.detail])));
      if (live) console.log('Stream measurements', Object.fromEntries(Object.entries(result.tests).filter(([k]) => /Big Buck|Angel One|Flower|Câmara/.test(k))));
      if (live) {
        for (const name of ['MP4 · MDN Flower', 'HLS · Big Buck Bunny', 'MPEG-DASH · Big Buck Bunny']) {
          assert.equal(result.tests[name].status, 'PASS', name);
        }
      }
      for (const name of ['Canvas 2D','WebGL','Media Source Extensions','VP9','AV1','H.264 / AVC','First-party cookies',
        'First-party sign-in session','localStorage','sessionStorage']) assert.equal(result.tests[name].status, 'PASS', name);
      const secure = host === '127.0.0.1';
      assert.equal(result.secureContext, secure);
      assert.equal(result.tests['Secure context'].status, secure ? 'PASS' : 'FAIL');
      assert.equal(result.tests.WebCodecs.status, secure ? 'PASS' : 'INCONCLUSIVE');
      if (secure) assert.deepEqual(result.tests['org.w3.clearkey'].evidence.keyStatuses, ['usable']);
      if (!secure) assert.match(result.tests['Widevine · Angel One'].detail, /insecure origin/);
      if (!live) assert.equal(result.tests['HTTPS reachability'].status, 'INCONCLUSIVE');
      await page.route('https://storage.googleapis.com/shaka-demo-assets/bbb-dark-truths/dash.mpd', route =>
        route.fulfill({status:404, headers:{'Access-Control-Allow-Origin':'*'}, body:'Unavailable test source'}));
      await page.locator('#tv-source').selectOption('dash');
      await page.locator('#tv-play').click();
      await finish(page);
      const failedManifest = (await report(page)).tests['MPEG-DASH · Big Buck Bunny'];
      assert.equal(failedManifest.status, 'INCONCLUSIVE');
      assert.equal(failedManifest.evidence.playerError.httpStatus, 404);
      let held;
      await page.route('https://stream3.camara.gov.br/**', route => { held = route; });
      await page.locator('#tv-source').selectOption('camara');
      await page.locator('#tv-play').click();
      await page.locator('#tv-stage video').waitFor();
      await page.locator('#tv-stop').click();
      await finish(page);
      if (held) await held.abort().catch(() => {});
      assert.equal(await page.locator('#tv-stage video').count(), 0);
      assert.match((await report(page)).tests['Live TV · TV Câmara'].detail, /Stopped/);
      await page.locator('#tv-provider-observation').evaluate(el => { el.value = 'WF052 before sign-in'; el.dispatchEvent(new Event('change')); });
      await page.reload();
      await page.locator('#vodafone').click();
      const restored = await report(page);
      assert.equal(restored.tests['VP9'].status, 'PASS');
      assert.match(restored.finding, /WF052 appeared before sign-in/);
      assert(await page.locator('#tv-play').isDisabled());
      assert.deepEqual(errors, []);
      await page.close();
    }
  } finally { if (browser) await browser.close(); fixture.stdin.end(); }
}
main().catch(e => { console.error(e); process.exitCode = 1; });
