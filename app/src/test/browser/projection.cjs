// Set TESLINK_TEST_CLASSPATH to the compiled controller classes and Kotlin stdlib.
// Uses the project's JDK 17+, Playwright, and a Chromium build with AVC support.
const assert = require('node:assert/strict');
const http = require('node:http');
const fs = require('node:fs');
const path = require('node:path');
const {execFileSync} = require('node:child_process');
const {chromium} = require('playwright');
const {wsServer} = require('playwright-core/lib/utilsBundle');
const assets = path.resolve(__dirname, '../../main/assets/web');

async function encode(fullSize) {
  const c = document.createElement('canvas');
  c.width = fullSize ? 1280 : 320; c.height = fullSize ? 720 : 180;
  const ctx = c.getContext('2d'), units = [];
  const encoder = new VideoEncoder({error(error) { throw error; }, output(chunk) {
    const bytes = new Uint8Array(chunk.byteLength);
    chunk.copyTo(bytes);
    units.push(btoa(String.fromCharCode(...bytes)));
  }});
  encoder.configure({codec:'avc1.42001f', width:c.width, height:c.height, bitrate:250000, framerate:30,
    latencyMode:'realtime', avc:{format:'annexb'}});
  for (let i = 0; i < (fullSize ? 150 : 360); i++) {
    ctx.fillStyle = 'green'; ctx.fillRect(0, 0, c.width, c.height / 2);
    ctx.fillStyle = 'blue'; ctx.fillRect(0, c.height / 2, c.width, c.height / 2);
    ctx.fillStyle = 'white'; ctx.fillRect(i % 310, 50, 8, 8);
    const frame = new VideoFrame(c, {timestamp:i * 33333});
    encoder.encode(frame, {keyFrame:i % 30 === 0});
    frame.close();
    if (i % 20 === 19) await encoder.flush();
  }
  await encoder.flush(); encoder.close();
  return units;
}

async function run() {
  const fixtures = {frames:[], mp4:[]};
  const layoutFixtures = {frames:[], mp4:[]};
  let testLayout = false;
  const layoutOffers = [];
  const sockets = new wsServer({noServer:true});
  const httpServer = http.createServer((req, res) => {
    if (req.url.startsWith('/api/')) { res.end('{}'); return; }
    const name = req.url === '/' ? 'index.html' : req.url.slice(1);
    if (name.includes('..')) { res.writeHead(404).end(); return; }
    const type = {js:'application/javascript', mjs:'application/javascript', wasm:'application/wasm',
      html:'text/html', css:'text/css'}[name.split('.').pop()];
    if (!type) { res.writeHead(404).end(); return; }
    if (name === 'avc-worker.mjs') res.setHeader('Content-Security-Policy', "default-src 'self'; script-src 'self' 'wasm-unsafe-eval'");
    res.setHeader('content-type', type); res.end(fs.readFileSync(path.join(assets, name)));
  });
  const touches = [];
  httpServer.on('upgrade', (req, stream, head) => sockets.handleUpgrade(req, stream, head, socket => {
    const isCanvas = socket.protocol === 'teslink.frames.v1';
    const data = testLayout ? layoutFixtures : fixtures;
    const packets = isCanvas ? data.frames : data.mp4;
    if (testLayout) {
      const offered = req.headers['sec-websocket-protocol'].match(/teslink\.compact\.(\d+)/);
      assert(offered, 'Missing viewport offer');
      layoutOffers.push(Number(offered[1]));
      socket.send('margin ' + offered[1]);
      if (req.headers['sec-websocket-protocol'].split(',').some(p => p.trim() === 'teslink.media'))
        socket.send('media ' + JSON.stringify(['Spotify', 'Test track', 'Artist', true]));
    }
    socket.on('message', data => touches.push([...data]));
    let index = 0;
    const timer = setInterval(() => {
      while (index < packets.length) {
        const [type, detail, bytes] = packets[index++];
        if (type === 'init') socket.send((testLayout ? '1280 720 ' : '320 180 ') + detail);
        if (type === 'video' && !isCanvas && detail !== 'null') socket.send('idr ' + detail);
        socket.send(bytes);
        if (type === 'video') break;
      }
    }, 33);
    socket.on('close', () => clearInterval(timer));
  }));
  await new Promise(resolve => httpServer.listen(0, '127.0.0.1', resolve));
  const origin = 'http://127.0.0.1:' + httpServer.address().port;
  let browser;
  try {
    browser = await chromium.launch({executablePath:process.env.CHROME_PATH, headless:true,
      args:['--no-proxy-server', '--host-resolver-rules=MAP teslink.test 127.0.0.1']});
    const source = await browser.newPage();
    await source.goto(origin);
    const java = process.env.JAVA_HOME ? path.join(process.env.JAVA_HOME, 'bin/java') : 'java';
    for (const fullSize of [false, true]) {
      const input = await source.evaluate(encode, fullSize);
      const result = execFileSync(java, ['-cp', process.env.TESLINK_TEST_CLASSPATH,
        path.join(__dirname, 'ProjectionFixture.java'), fullSize ? '1280' : '320', fullSize ? '720' : '180'],
        {input:input.join('\n'), encoding:'utf8', maxBuffer:32*1024*1024});
      for (const line of result.trim().split(/\r?\n/)) {
        const [mode, type, detail, data] = line.split('\t');
        (fullSize ? layoutFixtures : fixtures)[mode].push([type, detail, Buffer.from(data, 'base64')]);
      }
    }
    await source.close();
    for (const mode of ['WebGL', 'Canvas 2D', 'WASM / WebGL', 'WASM / Canvas 2D', 'HTML5 / MSE', 'unsupported-profile']) {
      const page = await browser.newPage({viewport:{width:773,height:601}});
      const errors = [];
      page.on('pageerror', error => errors.push(error.message));
      await page.addInitScript(mode => {
        if (mode === 'HTML5 / MSE') window.VideoDecoder = undefined;
        if (mode === 'HTML5 / MSE' || mode === 'unsupported-profile') window.WebAssembly = undefined;
        if (mode === 'unsupported-profile') VideoDecoder.isConfigSupported = async () => ({supported:false});
        if (mode.endsWith('Canvas 2D')) {
          const get = HTMLCanvasElement.prototype.getContext;
          HTMLCanvasElement.prototype.getContext = function(type, ...args) {
            return type === 'webgl' ? null : get.call(this, type, ...args);
          };
        }
        window.pcmStarts = 0;
        const start = AudioBufferSourceNode.prototype.start;
        AudioBufferSourceNode.prototype.start = function(...args) {
          if (this.buffer && this.buffer.getChannelData(0).some(sample => sample > 0.1)) window.pcmStarts++;
          return start.apply(this, args);
        };
      }, mode);
      await page.goto(mode.startsWith('WASM') ? origin.replace('127.0.0.1', 'teslink.test') : origin);
      if (mode.startsWith('WASM')) assert(await page.evaluate(() => !isSecureContext && typeof VideoDecoder === 'undefined'));
      const opened = page.waitForRequest(req => req.method() === 'POST' && req.url().endsWith('/api/projection/open'));
      await page.locator('#android-auto').click();
      await opened;
      assert(await page.evaluate(() => {
        const bounds = document.querySelector('#projection-surface').getBoundingClientRect();
        return bounds.left === 0 && bounds.top === 0 && bounds.width === innerWidth && bounds.height === innerHeight;
      }), 'Projection must occupy the complete browser viewport');
      const renderer = mode === 'unsupported-profile' ? 'HTML5 / MSE' : mode;
      await page.waitForFunction(name => {
        const d = TeslinkProjection.diagnostics();
        return d.renderer === name && d.presentedFrames > 25;
      }, renderer, {timeout:14000});
      const pixels = await page.locator('#projection-surface').screenshot();
      const colors = await page.evaluate(async png => {
        const bitmap = await createImageBitmap(await (await fetch('data:image/png;base64,' + png)).blob());
        const canvas = document.createElement('canvas');
        const ctx = canvas.getContext('2d'); ctx.drawImage(bitmap, 0, 0, 20, 20); bitmap.close();
        return [5,15].map(y => [...ctx.getImageData(10,y,1,1).data]);
      }, pixels.toString('base64'));
      assert(colors[0][1] > 80 && colors[1][2] > 150, 'Picture is absent or inverted');
      await page.getByRole('button', {name:'Controls', exact:true}).click();
      await page.getByRole('button', {name:'Enable sound'}).click();
      await page.waitForFunction(() => window.pcmStarts > 3);
      await page.locator('#projection-surface').click();
      assert(touches.some(message => message[0] === 0), 'Live input was not sent');
      if (mode === 'WebGL') {
        await page.evaluate(() => document.querySelector('#projection-canvas canvas').getContext('webgl')
          .getExtension('WEBGL_lose_context').loseContext());
        await page.waitForFunction(() => TeslinkProjection.diagnostics().renderer === 'Canvas 2D');
      }
      await page.getByRole('button', {name:'Pause', exact:true}).click();
      const count = touches.length;
      await page.locator('#projection-seek').fill('0.4');
      await page.waitForTimeout(300);
      assert(Math.abs(Number(await page.locator('#projection-seek').inputValue()) - 0.4) < 0.05);
      await page.locator('#projection-surface').click();
      assert.equal(touches.length, count, 'Replay sent a live touch');
      await page.getByRole('button', {name:'Resume'}).click();
      await page.getByRole('button', {name:'Go live'}).click();
      if (await page.evaluate(() => !!document.fullscreenElement))
        await page.getByRole('button', {name:'Exit fullscreen'}).click();
      await page.getByRole('button', {name:'Fullscreen',exact:true}).click();
      assert(await page.evaluate(() => document.fullscreenElement.id === 'projection-panel'));
      await page.getByRole('button', {name:'Exit fullscreen'}).click();
      await page.locator('#projection .back').click();
      assert.equal(await page.locator('#projection-canvas canvas').count(), 0);
      assert.deepEqual(errors, []);
      await page.close();
      console.log(mode + ' passed');
    }
    testLayout = true;
    const page = await browser.newPage({viewport:{width:1256, height:706}});
    await page.addInitScript(() => { Element.prototype.requestFullscreen = () => Promise.resolve(); });
    await page.goto(origin);
    await page.locator('#android-auto').click();
    const sizes = [[1256,706,0],[773,601,176],[773,601,256],[1256,706,0]];
    for (const [index, [width, height, inset]] of sizes.entries()) {
      await page.setViewportSize({width,height});
      const stacked = inset === 256;
      if (stacked) {
        await page.getByRole('button', {name:'Controls', exact:true}).click();
        await page.getByRole('button', {name:'Media below'}).click();
        await page.getByRole('button', {name:'Controls', exact:true}).click();
      }
      for (let i = 0; i < 80 && layoutOffers.length <= index; i++) await page.waitForTimeout(100);
      assert.deepEqual(layoutOffers, sizes.slice(0, index + 1).map(size => size[2]));
      await page.waitForFunction(inset => {
        const transform = document.querySelector('#projection-canvas').style.transform;
        return (inset ? parseFloat(transform.slice(6)) > 1.37 : !transform) &&
          TeslinkProjection.diagnostics().presentedFrames > 12;
      }, inset);
      const card = page.locator('#compact-media');
      const surface = await page.locator('#projection-surface').boundingBox();
      assert.equal(await card.isVisible(), stacked);
      if (stacked) {
        const footer = await card.boundingBox();
        assert.equal(footer.y, surface.height);
        assert.equal(footer.height + surface.height, height);
        assert.equal(footer.height, 120);
        assert.equal(await page.locator('#compact-title').textContent(), 'Test track');
        await page.getByRole('button', {name:'Pause music'}).click();
        await page.waitForTimeout(100);
        assert.deepEqual(touches.at(-1), [4,1]);
      }
      const count = touches.length;
      await page.mouse.click(10, surface.height / 2);
      await page.waitForTimeout(150);
      const down = touches.slice(count).find(msg => msg[0] === 0);
      assert(down, 'Touch missing after layout change');
      const x = down[1] * 256 + down[2], y = down[3] * 256 + down[4];
      const scale = Math.min(width / (1280 - inset * 2), surface.height / (stacked ? 480 : 720));
      assert(Math.abs(x - (640 + (10 - width / 2) / scale)) <= 1 && Math.abs(y - 360) <= 1,
        'Incorrect touch coordinates at ' + width + '×' + height + ': ' + x + ',' + y);
    }
    await page.close();
    console.log('Compact and expanded video geometry and touches passed');
  } finally {
    if (browser) await browser.close();
    for (const socket of sockets.clients) socket.terminate();
    sockets.close(); httpServer.close();
  }
}
run().catch(error => { console.error(error); process.exitCode = 1; });
