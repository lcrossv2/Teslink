(function () {
  'use strict';
  var defaults = {
    vodafone: 'https://tv.vodafone.pt/'
  };
  var urls = loadUrls();
  var latestState = null;
  var latestReport = null;
  var capabilityPromise = null;
  var reportTimer = null;
  var toastTimer = null;

  function byId(id) { return document.getElementById(id); }
  function showToast(message) {
    var el = byId('toast');
    el.textContent = message;
    el.classList.add('visible');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(function () { el.classList.remove('visible'); }, 3500);
  }
  function showView(id) {
    if (id !== 'diagnostics') leaveTvTests();
    document.body.classList.toggle('projecting', id === 'projection');
    if (id !== 'projection' && document.fullscreenElement === byId('projection-panel'))
      document.exitFullscreen().catch(function () {});
    document.querySelectorAll('.view').forEach(function (view) { view.classList.toggle('active', view.id === id); });
    if (id === 'diagnostics') refreshState();
    if (id === 'projection') window.TeslinkProjection.start();
    else window.TeslinkProjection.stop();
    window.scrollTo(0, 0);
  }
  function loadUrls() {
    try {
      var stored = JSON.parse(localStorage.getItem('teslahub.urls') || '{}');
      return { vodafone: validUrl(stored.vodafone) || defaults.vodafone };
    } catch (_) { return Object.assign({}, defaults); }
  }
  function validUrl(value) {
    try {
      var url = new URL(value);
      if ((url.protocol === 'https:' || url.protocol === 'http:') && !url.username && !url.password) return url.href;
    } catch (_) { }
    return null;
  }
  function fillSettings() {
    byId('vodafone-url').value = urls.vodafone;
  }
  function openUrl(key) { window.location.assign(urls[key]); }
  function value(value) {
    if (value === null || value === undefined || value === '') return 'Unavailable';
    if (typeof value === 'boolean') return value ? 'Yes' : 'No';
    return String(value);
  }
  function addRows(id, rows) {
    var target = byId(id);
    target.replaceChildren();
    rows.forEach(function (row) {
      var dt = document.createElement('dt');
      var dd = document.createElement('dd');
      dt.textContent = row[0]; dd.textContent = value(row[1]);
      target.append(dt, dd);
    });
  }
  function render() {
    var state = latestState || {};
    var browser = latestReport || state.browser || {};
    var phone = state.phone || {};
    var automation = state.automation || {};
    var receiver = state.receiver || {};
    var session = receiver.session || {};
    var connected = !!state.browserConnected;
    byId('connection').textContent = connected ? 'Local browser connected' : 'Waiting for phone server';
    byId('connection').classList.toggle('online', connected);
    var addressRows = (state.addresses || []).map(function (item) { return item.interface + ': ' + item.url; }).join(' · ');
    addRows('phone-data', [
      ['Device', [phone.manufacturer, phone.model].filter(Boolean).join(' ')],
      ['Android', phone.android], ['ColorOS', phone.colorOs],
      ['App version', state.appVersion],
      ['Hotspot', state.hotspot], ['Local server', state.serverRunning ? 'Running' : state.serverError],
      ['Phone server checks', (state.serverChecks || []).map(function (check) { return check.url + ': ' + check.detail; }).join(' · ')],
      ['Connections from other devices', state.externalConnectionCount],
      ['Last external client', state.lastExternalClientAddress || 'None'], ['VPN active', state.vpnActive],
      ['Last request error', state.lastRequestError || 'None'],
      ['Experimental local route', state.localRouteStatus], ['Local route URL', state.localRouteUrl || 'None'],
      ['Route packets', state.localRoutePackets],
      ['Last route packet', state.localRouteLastPacket], ['Route monitor error', state.localRouteMonitorError || 'None'],
      ['Interfaces / URLs', addressRows], ['Preferred mDNS URL', state.preferredAddress],
      ['mDNS', state.mdnsStatus], ['Tesla Bluetooth', state.bluetooth],
      ['Automatic connection', automation.state], ['Connection monitor', automation.monitorRunning],
      ['Disconnect delay', automation.graceSeconds], ['Shutdown remaining', automation.shutdownRemainingSeconds],
      ['Hotspot control', automation.hotspotStrategy], ['Automation error', automation.lastError || 'None']
    ]);
    addRows('browser-data', [
      ['Connected', connected], ['Viewport', value(browser.innerWidth) + ' × ' + value(browser.innerHeight)],
      ['Device pixel ratio', browser.devicePixelRatio], ['Screen', value(browser.screenWidth) + ' × ' + value(browser.screenHeight)],
      ['Orientation', browser.orientation], ['Platform', browser.platform],
      ['User agent', browser.userAgent], ['Secure context', browser.secureContext]
    ]);
    addRows('feature-data', [
      ['WebSocket', browser.webSocket], ['WebRTC', browser.webRTC],
      ['WebCodecs', browser.webCodecs], ['H.264 WebCodecs', browser.h264WebCodecs],
      ['MediaSource / MSE', browser.mediaSource], ['EME', browser.eme],
      ['Widevine API', browser.widevine], ['ClearKey API', browser.clearKey], ['H.264 video', browser.h264],
      ['H.265 video', browser.h265], ['AAC audio', browser.aac],
      ['Cookies enabled', browser.cookiesEnabled], ['localStorage', browser.localStorage],
      ['Service workers', browser.serviceWorker]
    ]);
    var projection = window.TeslinkProjection ? window.TeslinkProjection.diagnostics() : {};
    var tesla = state.teslaReceiver || {};
    addRows('future-data', [
      ['Receiver', state.androidAuto],
      ['Receiver app version', receiver.receiverVersion], ['Android Auto version', receiver.androidAutoVersion],
      ['Receiver query fresh', receiver.fresh], ['Video decoded on phone', receiver.videoDecodedOnPhone],
      ['Decoded video size', session.decodedWidth && session.decodedHeight ? session.decodedWidth + ' × ' + session.decodedHeight : 'Unavailable'],
      ['Announced video size', session.announcedWidth && session.announcedHeight ? session.announcedWidth + ' × ' + session.announcedHeight : 'Unavailable'],
      ['Announced DPI', session.announcedDpi], ['Announced FPS (not measured)', session.announcedFps],
      ['Video codec', session.codec], ['Frames rendered on phone', session.framesRendered],
      ['Last frame age (ms)', session.lastFrameAgeMs],
      ['Configured audio sinks (not playback proof)', Object.keys(session.audioSinks || {}).map(function (key) { return key + ': ' + session.audioSinks[key]; }).join(' · ') || 'None'],
      ['Receiver command', receiver.command], ['Receiver error', receiver.error || 'None'],
      ['Tesla receiver', state.stream],
      ['Headless H.264 frames', tesla.videoFrames], ['Headless keyframes', tesla.keyFrames],
      ['Browser player', projection.status], ['Browser decoded size', projection.size],
      ['Browser video frames', projection.frames], ['Browser dropped frames', projection.dropped],
      ['Frames submitted to the browser compositor', projection.presentedFrames],
      ['Buffered video ahead (ms)', projection.bufferMs]
    ]);
    byId('vodafone-note').textContent = tvFinding();
  }
  function refreshState() {
    fetch('/api/state', { cache: 'no-store' }).then(function (response) {
      if (!response.ok) throw Error('HTTP ' + response.status);
      return response.json();
    }).then(function (data) { latestState = data; render(); })
      .catch(function (error) { byId('connection').textContent = 'Server unavailable: ' + error.message; });
  }
  function storageAvailable() {
    try { var key = 'teslahub.probe'; localStorage.setItem(key, '1'); localStorage.removeItem(key); return true; }
    catch (_) { return false; }
  }
  function reportBase() {
    var video = document.createElement('video');
    var audio = document.createElement('audio');
    var orientation = window.screen && screen.orientation ? screen.orientation.type :
      (typeof window.orientation !== 'undefined' ? String(window.orientation) : 'Unavailable');
    return {
      innerWidth: window.innerWidth, innerHeight: window.innerHeight,
      devicePixelRatio: window.devicePixelRatio, screenWidth: screen.width, screenHeight: screen.height,
      userAgent: navigator.userAgent, platform: navigator.platform, orientation: orientation,
      language: navigator.language, secureContext: window.isSecureContext === true,
      webSocket: typeof WebSocket !== 'undefined', webRTC: typeof RTCPeerConnection !== 'undefined',
      webCodecs: typeof VideoDecoder !== 'undefined', mediaSource: typeof MediaSource !== 'undefined',
      eme: typeof navigator.requestMediaKeySystemAccess === 'function',
      h264: video.canPlayType('video/mp4; codecs="avc1.42E01E"') || 'No',
      h265: video.canPlayType('video/mp4; codecs="hvc1.1.6.L93.B0"') || 'No',
      aac: audio.canPlayType('audio/mp4; codecs="mp4a.40.2"') || 'No',
      cookiesEnabled: navigator.cookieEnabled, localStorage: storageAvailable(),
      serviceWorker: 'serviceWorker' in navigator,
      widevine: 'Unavailable', clearKey: 'Unavailable', h264WebCodecs: 'Unavailable'
    };
  }
  function probeCapabilities(report) {
    var tasks = [];
    if (typeof VideoDecoder !== 'undefined' && typeof VideoDecoder.isConfigSupported === 'function') {
      tasks.push(VideoDecoder.isConfigSupported({ codec: 'avc1.42E01E', codedWidth: 1280, codedHeight: 720 })
        .then(function (result) { report.h264WebCodecs = result.supported ? 'Supported' : 'Unsupported'; })
        .catch(function (error) { report.h264WebCodecs = 'Error: ' + error.name; }));
    }
    if (report.eme) {
      var keyConfig = [{
        initDataTypes: ['cenc'], videoCapabilities: [{ contentType: 'video/mp4; codecs="avc1.42E01E"' }]
      }];
      tasks.push(navigator.requestMediaKeySystemAccess('com.widevine.alpha', keyConfig)
        .then(function () { report.widevine = 'API access granted; playback unverified'; })
        .catch(function (error) { report.widevine = 'Unavailable: ' + error.name; }));
      tasks.push(navigator.requestMediaKeySystemAccess('org.w3.clearkey', keyConfig)
        .then(function () { report.clearKey = 'API access granted'; })
        .catch(function (error) { report.clearKey = 'Unavailable: ' + error.name; }));
    }
    return Promise.all(tasks).then(function () { return report; });
  }
  function capabilitiesOnce() {
    if (!capabilityPromise) {
      capabilityPromise = probeCapabilities(reportBase()).then(function (report) {
        return { widevine: report.widevine, clearKey: report.clearKey, h264WebCodecs: report.h264WebCodecs };
      });
    }
    return capabilityPromise;
  }
  function sendReport() {
    capabilitiesOnce().then(function (capabilities) {
      var report = Object.assign(reportBase(), capabilities);
      latestReport = report;
      render();
      return fetch('/api/report', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(report) });
    }).then(refreshState).catch(function (error) { showToast('Diagnostic report failed: ' + error.message); });
  }
  function downloadReport(event) {
    var data = { generatedAt: new Date().toISOString(), phoneAndServer: latestState, currentBrowser: latestReport || reportBase(),
      vodafoneTV: { origin: location.origin, secureContext: window.isSecureContext, tests: tvResults,
        operatorObservations: tvObservations(), finding: tvFinding() } };
    const jsonExport = event.currentTarget.id === 'tv-export';
    const serialized = JSON.stringify(data, null, 2);
    if (jsonExport) {
      byId('tv-report-text').value = serialized;
      byId('tv-report-copy').hidden = false;
    }
    var blob = new Blob([serialized], { type: jsonExport ? 'application/json' : 'text/plain' });
    var link = document.createElement('a');
    link.href = URL.createObjectURL(blob);
    link.download = jsonExport ? 'teslink-vodafone-diagnostics.json' : 'teslink-diagnostics.txt';
    document.body.appendChild(link);
    link.click(); link.remove();
    setTimeout(function () { URL.revokeObjectURL(link.href); }, 2000);
  }

  // The Vodafone panel keeps its evidence on this browser, separate from the phone heartbeat.
  const demoAssets = 'https://storage.googleapis.com/shaka-demo-assets/';
  const widevine = 'com.widevine.alpha';
  const playready = 'com.microsoft.playready';
  const clearKey = 'org.w3.clearkey';
  const keySystems = [widevine, playready, clearKey];
  const hdcpVersions = ['1.4', '2.2', '2.3'];
  const codecSamples = [
    ['H.264 / AVC', 'avc.mp4', 'video/mp4; codecs="avc1.42C01E"'],
    ['H.265 / HEVC', 'hevc.mp4', 'video/mp4; codecs="hvc1.1.6.L30.B0"'],
    ['VP9', 'vp9.webm', 'video/webm; codecs="vp9"'],
    ['AV1', 'av1.webm', 'video/webm; codecs="av01.0.00M.08"']
  ];
  const sources = {
    mp4: {name: 'MP4 · MDN Flower', url: 'https://developer.mozilla.org/shared-assets/videos/flower.mp4'},
    hls: {name: 'HLS · Big Buck Bunny', url: demoAssets + 'bbb-dark-truths-hls/hls.m3u8'},
    dash: {name: 'MPEG-DASH · Big Buck Bunny', url: demoAssets + 'bbb-dark-truths/dash.mpd'},
    drm: {name: 'Widevine · Angel One', url: demoAssets + 'angel-one-widevine/dash.mpd'},
    ccc: {name: 'Live HLS · C3VOC'},
    camara: {name: 'Live TV · TV Câmara', url: 'https://stream3.camara.gov.br/tv1/manifest.m3u8'}
  };
  const tvResults = {};
  const resultRows = new Map();
  const tvCache = 'teslink.vodafone.results.v1';
  let tvRun, shakaLoad;

  function tvObservations() {
    return { httpsDemo: byId('tv-https-observation').value, provider: byId('tv-provider-observation').value };
  }
  function tvFinding() {
    const observed = tvObservations();
    if (observed.provider === 'Protected video played') return 'Operator confirmed playback at Vodafone TV on this device for the programme tested.';
    const notes = [];
    if (observed.provider === 'WF052 before sign-in') notes.push('WF052 appeared before sign-in. Credentials were never submitted on that visit.');
    if (observed.provider === 'WF052 after sign-in') notes.push('The operator reached sign-in before WF052 appeared.');
    if (observed.provider === 'Sign-in failed') notes.push('The official sign-in failed. Account access and provider-origin storage still need to be distinguished.');
    if (observed.provider === 'Signed in, playback failed') notes.push('The operator signed in successfully and saw playback fail.');
    if (observed.httpsDemo === 'Protected video played' || tvResults[sources.drm.name]?.status === 'PASS')
      notes.push('A protected Widevine demo played on this device. Vodafone can apply additional platform, entitlement and output policies.');
    else if (observed.httpsDemo === 'Playback error') notes.push('The independent HTTPS protected demo also failed. Its error can help distinguish a CDM, output or network problem.');
    else if (!window.isSecureContext) notes.push('This launcher origin is insecure. Vodafone and the HTTPS demo each run in their own security context.');
    if (['dash','hls','mp4'].every(id => tvResults[sources[id].name]?.status === 'PASS'))
      notes.push('Clear MP4, HLS and DASH all presented frames on this device.');
    if (!notes.length) notes.push('Run the playback tests and record the official HTTPS observations to narrow the cause of WF052.');
    return notes.join(' ');
  }
  function cacheTv() {
    byId('vodafone-note').textContent = tvFinding();
    try { sessionStorage.setItem(tvCache, JSON.stringify({ results: tvResults, observations: tvObservations() })); }
    catch (_) { /* Results remain on screen and in the export. */ }
  }
  function record(name, status, detail, evidence = {}, timestamp = new Date().toISOString()) {
    const row = resultRows.get(name);
    tvResults[name] = {status, detail, evidence, timestamp};
    row.status.textContent = status;
    row.status.dataset.status = status;
    row.detail.textContent = detail + (timestamp ? '\n' + timestamp : '') +
      (Object.keys(evidence).length ? '\n' + JSON.stringify(evidence, null, 2) : '');
    cacheTv();
  }
  function registerResult(name, container, saved) {
    const row = document.createElement('details');
    row.className = 'tv-result';
    const summary = document.createElement('summary');
    const status = document.createElement('strong');
    summary.append(status, document.createTextNode(name));
    const detail = document.createElement('pre');
    row.append(summary, detail);
    container.append(row);
    resultRows.set(name, {status, detail});
    const previous = saved[name];
    if (previous && ['PASS', 'FAIL', 'UNSUPPORTED', 'INCONCLUSIVE'].includes(previous.status)) {
      record(name, previous.status, previous.detail === 'Test in progress.' ? 'Previous run was interrupted.' : previous.detail,
        previous.evidence, previous.timestamp);
    } else record(name, 'INCONCLUSIVE', 'Not run on this origin.', {}, null);
  }
  function issue(status, message) { return Object.assign(new Error(message), {status}); }
  function classify(error) {
    if (error.status) return error.status;
    if (error.name === 'NotSupportedError') return 'UNSUPPORTED';
    if (['SecurityError', 'NotAllowedError', 'AbortError'].includes(error.name)) return 'INCONCLUSIVE';
    return 'FAIL';
  }
  function missing(name, secureOnly) {
    if (secureOnly && !window.isSecureContext)
      throw issue('INCONCLUSIVE', name + ' is restricted on this insecure origin. Repeat on trusted HTTPS.');
    throw issue('UNSUPPORTED', name + ' is unavailable on this origin.');
  }
  function requireEme() {
    if (!navigator.requestMediaKeySystemAccess) missing('EME', true);
    const policy = document.permissionsPolicy || document.featurePolicy;
    if (policy && policy.allowsFeature && !policy.allowsFeature('encrypted-media'))
      throw issue('INCONCLUSIVE', 'The document permissions policy blocks encrypted-media.');
  }

  // Race the whole operation, including CDM and player promises that may never settle.
  async function measure(run, name, operation, limit = 10000) {
    if (run.signal.aborted) return;
    const controller = new AbortController();
    const signal = controller.signal;
    const cleanups = [];
    const evidence = {};
    const fail = error => controller.abort(error);
    const stop = () => fail(issue('INCONCLUSIVE', 'Stopped before completion.'));
    run.signal.addEventListener('abort', stop, {once:true});
    const timer = setTimeout(() => fail(issue('INCONCLUSIVE', 'Timed out during ' + (evidence.stage || name) + '.')), limit);
    const interrupted = new Promise((_, reject) => signal.addEventListener('abort', () => reject(signal.reason), {once:true}));
    byId('tv-progress').textContent = 'Testing ' + name + '…';
    record(name, 'INCONCLUSIVE', 'Test in progress.', {});
    try {
      const detail = await Promise.race([interrupted, Promise.resolve().then(() => operation({
        signal, evidence, fail, cleanup: fn => cleanups.push(fn), check: () => signal.throwIfAborted()
      }))]);
      record(name, 'PASS', detail, evidence);
    } catch (error) {
      record(name, classify(error), (error.name === 'Error' ? '' : error.name + ': ') + error.message, evidence);
    } finally {
      clearTimeout(timer);
      run.signal.removeEventListener('abort', stop);
      controller.abort();
      for (const fn of cleanups.reverse()) {
        try { Promise.resolve(fn()).catch(() => {}); } catch (_) { }
      }
    }
    return tvResults[name];
  }
  async function checkedFetch(url, options) {
    let response;
    try { response = await fetch(url, options); }
    catch (error) { throw issue('INCONCLUSIVE', 'Request unavailable (network, CORS or browser policy): ' + error.name); }
    if (!response.ok) throw issue('INCONCLUSIVE', 'Test endpoint returned HTTP ' + response.status);
    return response;
  }
  function checkStorage(type) {
    const store = window[type];
    if (!store) missing(type);
    const key = 'teslink.test.' + nonce();
    try {
      store.setItem(key, key);
      if (store.getItem(key) !== key) throw Error('Value did not survive the write/read cycle.');
    } finally { store.removeItem(key); }
    return 'Wrote, read and removed a temporary first-party value.';
  }
  function nonce() {
    return Array.from(crypto.getRandomValues(new Uint8Array(8)), n => n.toString(16).padStart(2, '0')).join('');
  }
  function checkCookies() {
    const key = 'teslink_probe_' + nonce();
    try {
      document.cookie = key + '=1; Path=/; SameSite=Strict; Max-Age=30';
      if (!document.cookie.split(';').some(c => c.trim() === key + '=1'))
        throw issue('FAIL', 'First-party cookie was not readable after writing.');
    } finally { document.cookie = key + '=; Path=/; Max-Age=0'; }
    return 'Set, read and expired a first-party test cookie.';
  }
  async function checkSession(ctx) {
    const options = {method:'POST', credentials:'same-origin', headers:{'X-Teslink-Probe':nonce()}, signal:ctx.signal};
    await checkedFetch('/api/tv/session/start', options);
    const check = await checkedFetch('/api/tv/session/check', options);
    if (await check.text() !== 'true') throw issue('FAIL', 'The server did not receive its temporary HttpOnly session cookie.');
    return 'Server received and expired a synthetic HttpOnly cookie. Provider SSO and account entitlement require an official sign-in.';
  }
  function checkCanvas() {
    const ctx = document.createElement('canvas').getContext('2d');
    if (!ctx) missing('Canvas 2D');
    ctx.fillStyle = '#ff0000'; ctx.fillRect(0, 0, 1, 1);
    const pixel = ctx.getImageData(0, 0, 1, 1).data;
    if (pixel.join(',') !== '255,0,0,255') throw Error('Pixel readback mismatch: ' + pixel.join(','));
    return 'Drew and read back an opaque red pixel.';
  }
  function checkWebGL() {
    const gl = document.createElement('canvas').getContext('webgl');
    if (!gl) missing('WebGL context');
    try {
      gl.clearColor(0, 1, 0, 1); gl.clear(gl.COLOR_BUFFER_BIT);
      const pixel = new Uint8Array(4);
      gl.readPixels(0, 0, 1, 1, gl.RGBA, gl.UNSIGNED_BYTE, pixel);
      if (gl.getError() || pixel.join(',') !== '0,255,0,255') throw Error('Framebuffer readback mismatch.');
      return 'Cleared and read back an opaque green pixel from the WebGL framebuffer.';
    } finally { const ext = gl.getExtension('WEBGL_lose_context'); if (ext) ext.loseContext(); }
  }
  async function checkWebCodecs(ctx) {
    if (!window.VideoDecoder || !window.EncodedVideoChunk) missing('WebCodecs video decoder', true);
    const config = {codec:'vp09.00.10.08', codedWidth:64, codedHeight:64};
    if (!(await VideoDecoder.isConfigSupported(config)).supported) throw issue('UNSUPPORTED', 'VP9 Profile 0 WebCodecs configuration rejected.');
    ctx.check();
    const decoder = new VideoDecoder({error:ctx.fail, output(frame) {
      ctx.evidence.decodedSize = [frame.displayWidth, frame.displayHeight]; frame.close();
    }});
    ctx.cleanup(() => { if (decoder.state !== 'closed') decoder.close(); });
    decoder.configure(config);
    // One generated red 64x64 VP9 keyframe, stripped of its IVF file and frame headers.
    const bytes = Uint8Array.from(atob('gkmDQgAD8AP2ADgkHBhKAAAwYAAAE7//+HMQAAj////3FNv////+rHWAAA=='), c => c.charCodeAt(0));
    decoder.decode(new EncodedVideoChunk({type:'key', timestamp:0, data:bytes}));
    await decoder.flush();
    if (String(ctx.evidence.decodedSize) !== '64,64') throw Error('Decoder returned no matching frame.');
    return 'Decoded the VP9 keyframe and released its VideoFrame.';
  }

  function makeVideo(ctx, external = false) {
    const video = document.createElement('video');
    video.muted = true; video.playsInline = true;
    byId('tv-stage').replaceChildren(video);
    ctx.evidence.waitingEvents = 0;
    video.addEventListener('waiting', () => ctx.evidence.waitingEvents++, {signal:ctx.signal});
    video.addEventListener('error', () => {
      const error = video.error;
      if (!error) return;
      ctx.evidence.mediaError = {code:error.code, message:error.message};
      const status = error.code === 3 ? 'FAIL' : error.code === 4 && !external ? 'UNSUPPORTED' : 'INCONCLUSIVE';
      ctx.fail(issue(status, 'HTML media error ' + error.code + ' during ' + ctx.evidence.stage + ': ' + error.message));
    }, {signal:ctx.signal});
    ctx.cleanup(() => { video.pause(); video.removeAttribute('src'); video.load(); video.remove(); });
    return video;
  }
  function monitorFrames(ctx, video, player, protectedTest) {
    const evidence = ctx.evidence;
    evidence.minimumPlaybackSeconds = evidence.source ? 3 : 0.45;
    let presented = 0, callback;
    function countFrame() {
      presented++;
      callback = video.requestVideoFrameCallback(countFrame);
    }
    if (video.requestVideoFrameCallback) {
      callback = video.requestVideoFrameCallback(countFrame);
      ctx.cleanup(() => video.cancelVideoFrameCallback(callback));
    }
    const start = performance.now();
    return new Promise(resolve => {
      let firstTime;
      const tick = () => {
        const quality = video.getVideoPlaybackQuality && video.getVideoPlaybackQuality();
        let ahead = 0;
        for (let i = 0; i < video.buffered.length; i++) {
          if (video.buffered.start(i) <= video.currentTime && video.buffered.end(i) >= video.currentTime)
            ahead = video.buffered.end(i) - video.currentTime;
        }
        Object.assign(evidence, {mediaTime: +video.currentTime.toFixed(3), size:[video.videoWidth, video.videoHeight],
          presentedCallbacks:presented, totalFrames:quality ? quality.totalVideoFrames : null,
          droppedFrames:quality ? quality.droppedVideoFrames : null, bufferedAheadSeconds:+ahead.toFixed(2),
          elapsedSeconds:+((performance.now() - start) / 1000).toFixed(2)});
        if (player) {
          const stats = player.getStats();
          const active = player.getVariantTracks().find(track => track.active);
          Object.assign(evidence, {videoCodec:active && active.videoCodec, audioCodec:active && active.audioCodec,
            bandwidth:active && active.bandwidth, bufferingSeconds:stats.bufferingTime, live:player.isLive()});
          if (protectedTest) {
            evidence.keySystem = player.keySystem();
            evidence.keyStatuses = [...new Set(Object.values(player.getKeyStatuses()))];
          }
        }
        if (video.readyState >= 2 && firstTime === undefined) firstTime = video.currentTime;
        const frames = presented || (quality && quality.totalVideoFrames - quality.droppedVideoFrames) || video.webkitDecodedFrameCount;
        if (frames >= 2 && video.videoWidth && video.currentTime - firstTime >= evidence.minimumPlaybackSeconds &&
            (!protectedTest || (evidence.keySystem === widevine && evidence.licenseResponses > 0 && evidence.keyStatuses.includes('usable'))))
          resolve('Observed decoded video frames and advancing playback' + (protectedTest ? ' with a usable licensed Widevine key.' : '.'));
      };
      const timer = setInterval(() => { try { tick(); } catch (error) { ctx.fail(error); } }, 120);
      ctx.cleanup(() => clearInterval(timer));
    });
  }
  async function playMeasured(ctx, video, player, protectedTest) {
    ctx.evidence.stage = 'play() and frame presentation';
    const frames = monitorFrames(ctx, video, player, protectedTest);
    try { await video.play(); }
    catch (error) {
      if (error.name === 'NotSupportedError' && ctx.evidence.source && !player)
        throw issue('INCONCLUSIVE', 'The native player could not open this external source. Network, format and decoder support are possible causes.');
      throw error;
    }
    return frames;
  }
  async function checkCodec(ctx, sample) {
    const video = makeVideo(ctx);
    ctx.evidence.mime = sample[2];
    ctx.evidence.advertised = video.canPlayType(sample[2]) || 'no';
    ctx.evidence.sample = sample[1];
    // Fetch independently so a missing fixture cannot be mistaken for an unsupported codec.
    const response = await checkedFetch('/tv-test/' + sample[1], {signal:ctx.signal});
    const blob = await response.blob();
    ctx.check();
    const url = URL.createObjectURL(blob);
    ctx.cleanup(() => URL.revokeObjectURL(url));
    video.src = url;
    return playMeasured(ctx, video);
  }
  function once(target, name, ctx) {
    return new Promise(resolve => target.addEventListener(name, resolve, {once:true, signal:ctx.signal}));
  }
  async function checkMse(ctx) {
    if (!window.MediaSource) missing('MediaSource');
    const sample = codecSamples[0];
    const video = makeVideo(ctx);
    const media = new MediaSource();
    const url = URL.createObjectURL(media);
    ctx.cleanup(() => URL.revokeObjectURL(url));
    ctx.evidence.stage = 'MediaSource attachment';
    const opened = once(media, 'sourceopen', ctx);
    video.src = url;
    await opened;
    ctx.check();
    const buffer = media.addSourceBuffer(sample[2]);
    ctx.evidence.mime = sample[2];
    ctx.evidence.stage = 'fragmented MP4 append';
    const response = await checkedFetch('/tv-test/' + sample[1], {signal:ctx.signal});
    const bytes = await response.arrayBuffer();
    ctx.check();
    buffer.addEventListener('error', () => ctx.fail(Error('SourceBuffer rejected the fragment.')), {signal:ctx.signal});
    const updated = once(buffer, 'updateend', ctx);
    buffer.appendBuffer(bytes);
    await updated;
    ctx.check();
    if (!buffer.buffered.length) throw Error('Append completed with no buffered range.');
    ctx.evidence.appendedSeconds = buffer.buffered.end(0);
    media.endOfStream();
    return playMeasured(ctx, video);
  }
  function loadShaka() {
    if (!shakaLoad) shakaLoad = new Promise((resolve, reject) => {
      const script = document.createElement('script');
      script.src = '/tv-test/shaka-player.compiled.js';
      script.onload = () => {
        try {
          window.shaka.polyfill.installAll();
          resolve(window.shaka);
        } catch (error) { reject(error); }
      };
      script.onerror = () => reject(Error('Bundled Shaka Player failed to load.'));
      document.head.append(script);
    }).catch(error => { shakaLoad = null; throw error; });
    return shakaLoad;
  }
  async function cccStream(ctx) {
    ctx.evidence.stage = 'C3VOC on-air directory';
    const response = await checkedFetch('https://streaming.media.ccc.de/streams/v2.json', {signal:ctx.signal, credentials:'omit'});
    const events = await response.json();
    for (const event of events) for (const group of event.groups || []) for (const room of group.rooms || []) {
      for (const stream of room.streams || []) {
        const hls = stream.urls && stream.urls.hls;
        if (stream.type !== 'video' || !hls || !hls.url) continue;
        const url = new URL(hls.url);
        if (url.protocol === 'https:' && (url.hostname === 'cdn.c3voc.de' || url.hostname.endsWith('.c3voc.de')) &&
            !url.username && !url.password) {
          ctx.evidence.broadcast = [event.conference, room.display || room.slug].filter(Boolean).join(' · ');
          return url.href;
        }
      }
    }
    throw issue('INCONCLUSIVE', 'C3VOC lists no on-air HTTPS video feed for its CDN. Retry during a broadcast.');
  }
  async function streamTest(ctx, id) {
    const drm = id === 'drm';
    if (drm) requireEme();
    const url = id === 'ccc' ? await cccStream(ctx) : sources[id].url;
    ctx.check();
    ctx.evidence.source = url;
    const video = makeVideo(ctx, true);
    const live = id === 'ccc' || id === 'camara';
    const isHls = id === 'hls' || live;
    if (id === 'camara') {
      ctx.evidence.broadcaster = 'Câmara dos Deputados, Brazil';
      byId('tv-credit').hidden = false;
      ctx.cleanup(() => { byId('tv-credit').hidden = true; });
    }
    if (id === 'mp4' || (isHls && video.canPlayType('application/vnd.apple.mpegurl') && !window.MediaSource)) {
      ctx.evidence.engine = 'Native HTML video';
      ctx.evidence.videoCodec = id === 'mp4' ? 'H.264 (source encoding)' : 'Not exposed by native HLS';
      video.src = url;
      const observed = await playMeasured(ctx, video);
      if (live) {
        ctx.evidence.live = video.duration === Infinity;
        if (!ctx.evidence.live) throw issue('INCONCLUSIVE', 'Video played but native HLS did not expose a live timeline.');
      }
      return observed;
    }
    ctx.evidence.stage = 'Shaka initialization';
    const shaka = await loadShaka();
    ctx.check();
    if (!shaka.Player.isBrowserSupported()) missing('Shaka playback engine');
    const player = new shaka.Player();
    ctx.cleanup(() => player.destroy());
    ctx.evidence.engine = 'Shaka ' + shaka.Player.version;
    const describeError = e => {
      const codes = shaka.util.Error.Code;
      const label = Object.keys(codes).find(key => codes[key] === e.code) || 'Unknown';
      const description = {code:e.code, name:label, category:e.category, severity:e.severity, stage:ctx.evidence.stage};
      if (e.code === codes.BAD_HTTP_STATUS && e.data) description.httpStatus = e.data[1];
      ctx.evidence.playerError = description;
      const status = e.category === shaka.util.Error.Category.NETWORK || label === 'LICENSE_REQUEST_FAILED' ? 'INCONCLUSIVE' :
        ['REQUESTED_KEY_SYSTEM_CONFIG_UNAVAILABLE', 'CONTENT_UNSUPPORTED_BY_BROWSER'].includes(label) ? 'UNSUPPORTED' : 'FAIL';
      return issue(status, 'Shaka ' + e.code + ' (' + label + ') during ' + ctx.evidence.stage + '.');
    };
    player.addEventListener('error', event => {
      const error = describeError(event.detail);
      if (event.detail.severity === shaka.util.Error.Severity.CRITICAL) ctx.fail(error);
    });
    try {
      await player.attach(video);
      ctx.check();
      if (drm) {
        player.configure({drm:{servers:{[widevine]:'https://proxy.uat.widevine.com/proxy'}, preferredKeySystems:[widevine]}});
        ctx.evidence.licenseRequests = 0; ctx.evidence.licenseResponses = 0;
        const license = shaka.net.NetworkingEngine.RequestType.LICENSE;
        const net = player.getNetworkingEngine();
        net.registerRequestFilter(type => { if (type === license) ctx.evidence.licenseRequests++; });
        net.registerResponseFilter(type => { if (type === license) ctx.evidence.licenseResponses++; });
      }
      ctx.evidence.stage = 'manifest, tracks and DRM initialization';
      await player.load(url);
      ctx.check();
      if (live && !player.isLive()) throw issue('INCONCLUSIVE', 'The published feed is currently on demand.');
      return await playMeasured(ctx, video, player, drm);
    } catch (error) {
      if (typeof error.category === 'number') throw describeError(error);
      throw error;
    }
  }

  const checkNames = ['Secure context', 'HTTPS reachability', 'EME negotiation', ...keySystems, 'CDM initialization',
    ...keySystems.flatMap(id => hdcpVersions.map(v => id + ' · HDCP ' + v)),
    'Media Source Extensions', ...codecSamples.map(s => s[0]), 'WebCodecs', 'Canvas 2D', 'WebGL',
    'localStorage', 'sessionStorage', 'First-party cookies', 'First-party sign-in session'];

  async function checkSyntheticClearKey(ctx, session) {
    // Both values are fresh fixtures, unrelated to any provider or media asset.
    const randomJwkValue = () => btoa(String.fromCharCode(...crypto.getRandomValues(new Uint8Array(16))))
      .replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
    const kid = randomJwkValue();
    const encode = obj => new TextEncoder().encode(JSON.stringify(obj));
    ctx.evidence.stage = 'synthetic ClearKey license exchange';
    const message = once(session, 'message', ctx);
    await session.generateRequest('keyids', encode({kids:[kid]}));
    ctx.evidence.messageType = (await message).messageType;
    ctx.check();
    const changed = once(session, 'keystatuseschange', ctx);
    await session.update(encode({keys:[{kty:'oct', kid, k:randomJwkValue()}], type:'temporary'}));
    if (!session.keyStatuses.size) await changed;
    ctx.evidence.keyStatuses = [...session.keyStatuses.values()];
    if (!ctx.evidence.keyStatuses.includes('usable')) throw Error('The CDM did not mark the synthetic key usable.');
  }

  async function checkDrmSystems(run) {
    const granted = [], initialized = [];
    for (const id of keySystems) {
      if (run.signal.aborted) return;
      let mediaKeys;
      const result = await measure(run, id, async ctx => {
        requireEme();
        ctx.evidence.stage = 'requestMediaKeySystemAccess';
        const configurations = [
          {initDataTypes:id === clearKey ? ['keyids','cenc'] : ['cenc'], videoCapabilities:[{contentType:codecSamples[0][2]}]},
          {initDataTypes:['webm'], videoCapabilities:[{contentType:'video/webm; codecs="vp9"'}]},
          {initDataTypes:['cenc'], audioCapabilities:[{contentType:'audio/mp4; codecs="mp4a.40.2"'}]}
        ].map(config => ({...config, distinctiveIdentifier:'optional', persistentState:'not-allowed', sessionTypes:['temporary']}));
        const access = await navigator.requestMediaKeySystemAccess(id, configurations);
        ctx.check();
        granted.push(access.keySystem);
        ctx.evidence.configuration = access.getConfiguration();
        ctx.evidence.stage = 'createMediaKeys';
        const keys = await access.createMediaKeys();
        ctx.check();
        const element = document.createElement('video');
        ctx.evidence.stage = 'setMediaKeys and temporary session creation';
        await element.setMediaKeys(keys);
        try {
          ctx.check();
          const session = keys.createSession('temporary');
          mediaKeys = keys; initialized.push(id);
          if (id === clearKey && access.getConfiguration().initDataTypes.includes('keyids')) {
            ctx.cleanup(() => session.close());
            await checkSyntheticClearKey(ctx, session);
            return 'CDM attached and accepted a synthetic temporary ClearKey license with a usable key.';
          }
        } finally { await element.setMediaKeys(null); }
        return 'Negotiated access, attached the CDM and created a temporary session.';
      });
      if (run.signal.aborted) return;
      for (const version of hdcpVersions) {
        if (run.signal.aborted) return;
        const label = id + ' · HDCP ' + version;
        if (!mediaKeys) {
          record(label, 'INCONCLUSIVE', 'Policy could not run without this CDM. ' + result.detail);
          continue;
        }
        await measure(run, label, async ctx => {
          if (!mediaKeys.getStatusForPolicy) missing('MediaKeys.getStatusForPolicy');
          const policy = await mediaKeys.getStatusForPolicy({minHdcpVersion:version});
          ctx.evidence.keyStatus = policy;
          if (policy !== 'usable') throw issue(['output-restricted', 'output-downscaled'].includes(policy) ? 'FAIL' : 'INCONCLUSIVE',
            'CDM reported ' + policy + ' for minimum HDCP ' + version + ' on the current output.');
          return 'CDM reports this output usable for minimum HDCP ' + version + '.';
        });
      }
    }
    if (run.signal.aborted) return;
    for (const [label, ids] of [['EME negotiation', granted], ['CDM initialization', initialized]]) {
      const outcomes = keySystems.map(id => tvResults[id].status);
      const status = ids.length ? 'PASS' : outcomes.includes('INCONCLUSIVE') ? 'INCONCLUSIVE' :
        outcomes.every(s => s === 'UNSUPPORTED') ? 'UNSUPPORTED' : 'FAIL';
      record(label, status, ids.length ? 'Successful key systems are listed below.' : 'No successful probe. See the key-system results for stage and cause.',
        {keySystems:ids, origin:location.origin});
    }
  }
  async function advanced(run) {
    await measure(run, 'Secure context', async ctx => {
      const response = await checkedFetch('/api/health', {signal:ctx.signal, cache:'no-store'});
      ctx.evidence.transport = new URL(response.url).protocol;
      ctx.evidence.secureContext = window.isSecureContext;
      if (!window.isSecureContext) throw issue('FAIL', 'Page loaded on an insecure origin. Secure-only probes are restricted here.');
      return 'Same-origin server request completed in a browser-trusted context.';
    });
    await measure(run, 'HTTPS reachability', async ctx => {
      const response = await checkedFetch(sources.dash.url, {credentials:'omit', cache:'no-store', signal:ctx.signal});
      if (!response.url.startsWith('https://') || !(await response.text()).includes('<MPD')) throw Error('Expected an HTTPS DASH manifest.');
      return 'Fetched and read the public Shaka manifest over HTTPS from this page.';
    });
    await checkDrmSystems(run);
    for (const [name, test] of [
      ['Canvas 2D', checkCanvas], ['WebGL', checkWebGL], ['WebCodecs', checkWebCodecs],
      ['localStorage', () => checkStorage('localStorage')], ['sessionStorage', () => checkStorage('sessionStorage')],
      ['First-party cookies', checkCookies], ['First-party sign-in session', checkSession], ['Media Source Extensions', checkMse],
      ...codecSamples.map(sample => [sample[0], ctx => checkCodec(ctx, sample)])
    ]) await measure(run, name, test);
    for (const id of ['hls', 'dash']) await measure(run, sources[id].name, ctx => streamTest(ctx, id), 35000);
  }
  function tvControls() {
    const disabled = !byId('tv-parked').checked || !!tvRun;
    for (const id of ['tv-advanced','tv-play','tv-drm','tv-source']) byId(id).disabled = disabled;
    byId('tv-stop').hidden = !tvRun;
  }
  function leaveTvTests() {
    if (tvRun) tvRun.abort();
    byId('tv-parked').checked = false;
    tvControls();
  }
  async function startTv(id) {
    if (tvRun || !byId('tv-parked').checked || document.hidden) return;
    tvRun = new AbortController();
    const run = tvRun;
    tvControls();
    const group = byId(id === 'advanced' ? 'tv-checks' : 'tv-playback-results');
    group.parentElement.open = true;
    try {
      if (id === 'advanced') {
        for (const name of [...checkNames, sources.hls.name, sources.dash.name]) {
          record(name, 'INCONCLUSIVE', 'Not yet tested in this run.', {}, null);
        }
        await advanced(run);
      }
      else await measure(run, sources[id].name, ctx => streamTest(ctx, id), 35000);
      byId('tv-progress').textContent = run.signal.aborted ? 'Test stopped.' : id === 'advanced' ?
        'Diagnostics finished. Expand each result for measurements.' : sources[id].name + ' · ' + tvResults[sources[id].name].status;
    } catch (error) {
      byId('tv-progress').textContent = 'Diagnostic runner failed: ' + error.message;
    } finally { tvRun = null; tvControls(); }
  }
  function setupTv() {
    let saved = {};
    try { saved = JSON.parse(sessionStorage.getItem(tvCache)) || {}; } catch (_) { }
    const observations = saved.observations || {};
    for (const [id, value] of [['tv-https-observation', observations.httpsDemo], ['tv-provider-observation', observations.provider]]) {
      const field = byId(id);
      if (Array.from(field.options).some(option => option.value === value)) field.value = value;
      field.addEventListener('change', cacheTv);
    }
    for (const name of checkNames) registerResult(name, byId('tv-checks'), saved.results || {});
    for (const source of Object.values(sources)) registerResult(source.name, byId('tv-playback-results'), saved.results || {});
    byId('tv-advanced').addEventListener('click', () => startTv('advanced'));
    byId('tv-play').addEventListener('click', () => startTv(byId('tv-source').value));
    byId('tv-drm').addEventListener('click', () => startTv('drm'));
    byId('tv-stop').addEventListener('click', () => { if (tvRun) tvRun.abort(); });
    byId('tv-export').addEventListener('click', downloadReport);
    byId('tv-parked').addEventListener('change', () => {
      if (!byId('tv-parked').checked && tvRun) tvRun.abort();
      tvControls();
    });
    window.addEventListener('pagehide', leaveTvTests);
    document.addEventListener('visibilitychange', () => { if (document.hidden) leaveTvTests(); });
    tvControls();
  }

  setupTv();
  document.querySelectorAll('[data-view]').forEach(function (button) {
    button.addEventListener('click', function () { showView(button.dataset.view); });
  });
  byId('android-auto').addEventListener('click', function () {
    showView('projection');
    var panel = byId('projection-panel');
    if (panel.requestFullscreen && document.fullscreenEnabled) panel.requestFullscreen().catch(function () {});
  });
  byId('vodafone').addEventListener('click', function () {
    showView('diagnostics'); byId('vodafone-panel').scrollIntoView();
  });
  byId('open-vodafone').addEventListener('click', function () { openUrl('vodafone'); });
  byId('refresh').addEventListener('click', function () { sendReport(); });
  byId('save-settings').addEventListener('click', function () {
    var next = { vodafone: validUrl(byId('vodafone-url').value) };
    if (!next.vodafone) { byId('settings-result').textContent = 'Enter valid HTTP or HTTPS URLs without embedded credentials.'; return; }
    try { localStorage.setItem('teslahub.urls', JSON.stringify(next)); urls = next; byId('settings-result').textContent = 'Destinations saved in this browser.'; }
    catch (error) { byId('settings-result').textContent = 'Could not save destinations: ' + error.message; }
  });
  byId('reset-settings').addEventListener('click', function () {
    try { localStorage.removeItem('teslahub.urls'); } catch (_) { }
    urls = Object.assign({}, defaults); fillSettings(); byId('settings-result').textContent = 'Default destinations restored.';
  });
  byId('download-report').addEventListener('click', downloadReport);
  fillSettings(); render(); sendReport();
  setInterval(function () {
    fetch('/api/ping', { method: 'POST', cache: 'no-store' }).then(refreshState, refreshState);
  }, 5000);
  setInterval(sendReport, 15000);
  window.addEventListener('resize', function () { clearTimeout(reportTimer); reportTimer = setTimeout(sendReport, 400); });
  window.addEventListener('orientationchange', function () { clearTimeout(reportTimer); reportTimer = setTimeout(sendReport, 400); });
})();
