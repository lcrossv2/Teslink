(function () {
  'use strict';
  var video = document.getElementById('projection-video');
  var surface = document.getElementById('projection-surface');
  var canvasHost = document.getElementById('projection-canvas');
  var panel = document.getElementById('projection-panel');
  var controls = document.getElementById('projection-controls');
  var toggle = document.getElementById('projection-toggle');
  var seek = document.getElementById('projection-seek');
  var liveButton = document.getElementById('projection-live');
  var sound = document.getElementById('projection-sound');
  var full = document.getElementById('projection-fullscreen');
  var engine = document.getElementById('projection-engine');
  var canvasPlayer, audio, graphical, descriptionPending, codec, useMse, userPaused, followLive, controlTimer;
  var adjusting = false, mediaGeneration = 0, nextControlUpdate = 0, nativeDecoder, forceSoftware;
  function hasSoftwareDecoder() { return typeof Worker !== 'undefined' && typeof WebAssembly !== 'undefined'; }
  var status = document.getElementById('projection-status');
  var retryButton = document.getElementById('projection-retry');
  var tray = document.getElementById('projection-tray');
  var menu = document.getElementById('projection-menu');
  var notice = document.getElementById('projection-message');
  var session, media, buffer, url, retry, timer, moves, pointer, lastTouch;
  var monitor, frameCallback, errorCode, lastStageSent;
  var fragments = 0, presented = 0, lastPictureAt = 0, playbackAt = 0, sentAt = 0;
  var playRequested = false, authorized = false, failed = false;
  var frameEvents = typeof video.requestVideoFrameCallback === 'function';
  var queue = [], keyframes = [], queuedBytes = 0, width = 0, height = 0, selected = false;
  var epoch = 0, attempts = 0;
  var sideMargin = 0, offeredMargin = 0, resizeTimer;
  var mediaCard = document.getElementById('compact-media');
  var mediaButtons = mediaCard.querySelectorAll('button');
  var layoutButton = document.getElementById('projection-layout');
  var mediaBelow = false;
  try { mediaBelow = localStorage.getItem('teslink-media-below') === 'true'; } catch (_) {}
  layoutButton.setAttribute('aria-pressed', String(mediaBelow));
  layoutButton.addEventListener('click', function () {
    mediaBelow = !mediaBelow;
    layoutButton.setAttribute('aria-pressed', String(mediaBelow));
    try { localStorage.setItem('teslink-media-below', String(mediaBelow)); } catch (_) {}
    if (selected) { attempts = 0; reconnect(session); }
  });

  function mediaHeight() {
    return Math.min(Math.round(panel.clientHeight * 0.28), 132, Math.max(86, Math.round(panel.clientHeight * 0.20)));
  }
  function viewportMargin() {
    var ratio = panel.clientWidth / panel.clientHeight;
    if (!isFinite(ratio) || ratio >= 1.65) return 0;
    if (!mediaBelow) return Math.max(0, Math.min(320, Math.round((1280 - 720 * ratio) / 8) * 4));
    // The upper app uses 480 of the transport's 720 rows at the receiver's native density.
    var appWidth = 480 * panel.clientWidth / (panel.clientHeight - mediaHeight());
    return Math.max(4, Math.min(320, Math.round((1280 - appWidth) / 8) * 4));
  }
  function pictureMargin() {
    return width === 1280 && height === 720 ? sideMargin : 0;
  }
  function fitPicture() {
    var margin = pictureMargin();
    panel.style.setProperty('--media-height', mediaHeight() + 'px');
    var stacked = !!margin && mediaBelow;
    panel.classList.toggle('compact', stacked);
    mediaCard.hidden = !stacked;
    var w = surface.clientWidth, h = surface.clientHeight;
    var fit = margin && w && h ?
      Math.min(w / (width - 2 * margin), h / (stacked ? 480 : height)) / Math.min(w / width, h / height) : 1;
    layoutButton.hidden = !viewportMargin();
    canvasHost.style.transform = video.style.transform = fit === 1 ? '' : 'scale(' + fit + ')';
  }
  window.addEventListener('resize', function () {
    fitPicture();
    clearTimeout(resizeTimer);
    resizeTimer = setTimeout(function () {
      if (selected && session && viewportMargin() !== offeredMargin) {
        attempts = 0; reconnect(session);
      }
    }, 350);
  });

  var stage = 'connecting';
  var messages = {
    connecting: 'Opening Android Auto…',
    access_required: 'Open Android Auto again to reconnect this browser.',
    browser_unsupported: 'Projection needs WebSocket and a supported AVC decoder.',
    waiting_keyframe: 'Waiting for the next H.264 keyframe…',
    buffering: 'Buffering Android Auto…',
    awaiting_picture: 'Playback started · waiting for the first picture…',
    presented: 'Android Auto playing',
    playing_unmeasured: 'Video is playing · frame presentation unavailable',
    paused: 'Video is paused.',
    play_blocked: 'Select Play video to start playback.',
    no_picture: 'Video is arriving, but the browser hasn’t presented a picture. Retry while parked.',
    unsupported: 'This browser cannot decode the Android Auto H.264 profile.',
    media_error: 'The browser stopped decoding Android Auto. Retry while parked.',
    reconnecting: 'Waiting for Tesla projection on the phone…'
  };

  function report(next) {
    stage = next;
    status.textContent = messages[next];
    notice.hidden = next === 'presented' || next === 'playing_unmeasured';
    retryButton.hidden = ['access_required', 'play_blocked', 'no_picture', 'media_error', 'presented',
      'playing_unmeasured'].indexOf(next) === -1;
    retryButton.textContent = next === 'paused' || next === 'play_blocked' ? 'Play video' : 'Retry video';
    if (next === 'access_required') retryButton.textContent = 'Open Android Auto';
  }

  function disposeMedia() {
    mediaGeneration++;
    if (canvasPlayer) canvasPlayer.close();
    canvasPlayer = null; descriptionPending = false;
    if (audio) audio.reset();
    canvasHost.hidden = true; video.hidden = false; controls.hidden = true;
    adjusting = false; followLive = !userPaused;
    queue = []; keyframes = []; queuedBytes = 0; media = null; buffer = null;
    if (frameCallback != null && typeof video.cancelVideoFrameCallback === 'function')
      video.cancelVideoFrameCallback(frameCallback);
    frameCallback = null;
    fragments = 0; presented = 0; lastPictureAt = 0; playbackAt = 0;
    errorCode = null; playRequested = false; failed = false;
    cancelTouch();
    video.pause(); video.removeAttribute('src'); video.load();
    if (url) URL.revokeObjectURL(url);
    url = null; width = 0; height = 0;
  }

  function stop() {
    clearTimeout(resizeTimer);
    selected = false; epoch++;
    sideMargin = 0; fitPicture();
    clearTimeout(retry); clearTimeout(timer); clearInterval(monitor); clearInterval(controlTimer);
    authorized = false;
    retry = null; timer = null;
    var socket = session; session = null;
    if (socket) socket.close();
    disposeMedia();
    if (audio) audio.close();
    audio = null;
    tray.hidden = true; menu.setAttribute('aria-expanded', 'false');
  }

  function reconnect(socket) {
    if (socket && socket !== session) return;
    var previous = session; session = null;
    if (previous) previous.close();
    disposeMedia();
    clearTimeout(timer); clearTimeout(retry);
    if (!selected) return;
    report('reconnecting');
    retry = setTimeout(function () { connect(false); }, Math.min(10000, 750 * Math.pow(2, attempts++)));
  }

  function armDeadline(socket) {
    clearTimeout(timer);
    timer = setTimeout(function () { reconnect(socket); }, 12000);
  }

  function connect(open) {
    if (!selected) return;
    var version = ++epoch;
    fetch(open ? '/api/projection/open' : '/api/projection/session', {method: open ? 'POST' : 'GET', cache: 'no-store'}).then(function (response) {
      if (!selected || version !== epoch) return;
      if ((!response.ok && open) || response.status === 403) {
        authorized = false;
        report('access_required');
        if (open) response.text().then(function (message) {
          if (selected && version === epoch && message) status.textContent = message;
        });
        return;
      }
      if (!response.ok) throw Error('Session unavailable');
      authorized = true;
      graphical = !useMse;
      offeredMargin = viewportMargin(); sideMargin = 0; fitPicture();
      renderMedia(['', '', '', false]);
      var protocols = [graphical ? 'teslink.frames.v1' : 'teslink.mp4.v1', 'teslink.compact.' + offeredMargin];
      if (offeredMargin && mediaBelow) protocols.push('teslink.media');
      var socket = new WebSocket((location.protocol === 'https:' ? 'wss://' : 'ws://') +
        location.host + '/api/projection/video', protocols);
      socket.binaryType = 'arraybuffer';
      session = socket;
      armDeadline(socket);
      socket.onopen = function () { if (session === socket) report('waiting_keyframe'); };
      socket.onmessage = function (event) {
        if (session !== socket) return;
        armDeadline(socket);
        if (typeof event.data === 'string') {
          if (event.data.indexOf('media ') === 0) {
            try { renderMedia(JSON.parse(event.data.slice(6))); } catch (_) {}
            return;
          }
          var layout = /^margin (\d+)$/.exec(event.data);
          if (layout) {
            if (Number(layout[1]) === offeredMargin) { cancelTouch(); sideMargin = offeredMargin; fitPicture(); }
            return;
          }
          var marker = /^idr (\d+)$/.exec(event.data);
          if (!marker) configure(socket, event.data);
          else keyframes.push(Number(marker[1]) / 1000000);
          return;
        }
        if (event.data.byteLength >= 4 && new DataView(event.data).getUint32(0) === 0x50434d31) {
          audio.push(event.data);
          return;
        }
        if (graphical && descriptionPending) { configureDecoder(socket, event.data); return; }
        if (!width || (!graphical && !media)) { reconnect(socket); return; }
        fragments++;
        if (canvasPlayer) {
          try { canvasPlayer.push(event.data); } catch (_) { fallback(socket); }
          return;
        }
        queue.push(event.data); queuedBytes += event.data.byteLength;
        if (queue.length > 16 || queuedBytes > 8 * 1024 * 1024) { reconnect(socket); return; }
        if (!graphical) append(socket);
      };
      socket.onclose = function () { reconnect(socket); };
      socket.onerror = function () { reconnect(socket); };
    }).catch(function () { if (selected && version === epoch) reconnect(); });
  }

  function configure(socket, header) {
    var match = /^(\d+) (\d+) (video\/mp4; codecs="avc1\.[0-9a-fA-F]{6}")$/.exec(header);
    if (!match || +match[1] < 1 || +match[2] < 1 || +match[1] > 4096 || +match[2] > 4096) {
      failPlayback('unsupported'); return;
    }
    disposeMedia();
    width = Number(match[1]); height = Number(match[2]);
    fitPicture();
    codec = match[3].split('"')[1];
    report('buffering');
    if (graphical) { descriptionPending = true; return; }
    if (!MediaSource.isTypeSupported(match[3])) { failPlayback('unsupported'); return; }
    var source = new MediaSource();
    media = source;
    url = URL.createObjectURL(source);
    video.src = url;
    if (frameEvents) {
      frameCallback = video.requestVideoFrameCallback(function frame(now, info) {
        if (socket !== session || media !== source) return;
        lastPictureAt = now;
        presented = info.presentedFrames;
        if (!video.paused && stage !== 'presented') report('presented');
        attempts = 0;
        frameCallback = video.requestVideoFrameCallback(frame);
      });
    }
    source.addEventListener('sourceopen', function open() {
      if (socket !== session || source !== media) return;
      try {
        buffer = source.addSourceBuffer(match[3]);
        buffer.addEventListener('updateend', function () {
          if (socket !== session || source !== media) return;
          var ranges = video.buffered;
          if (ranges.length) {
            var end = ranges.end(ranges.length - 1);
            var start = ranges.start(ranges.length - 1);
            if (video.currentTime < start) video.currentTime = start;
            if (followLive && !userPaused && end - video.currentTime > 0.9)
              video.currentTime = Math.max(start, end - 0.25);
            if (!userPaused && !playRequested && end - video.currentTime > 0.12) playVideo();
          }
          append(socket);
        });
        buffer.addEventListener('error', function () {
          if (socket === session && source === media) failPlayback('media_error');
        });
        append(socket);
      } catch (_) { failPlayback('media_error'); }
    }, {once: true});
  }

  function fallback(socket) {
    if (session !== socket) return;
    if (!forceSoftware && hasSoftwareDecoder() && /^avc1\.42/i.test(codec)) forceSoftware = true;
    else {
      if (typeof MediaSource === 'undefined') { failPlayback('unsupported'); return; }
      useMse = true;
    }
    reconnect(socket);
  }

  function configureDecoder(socket, description) {
    descriptionPending = false;
    var generation = mediaGeneration;
    if (description.byteLength < 7 || description.byteLength > 16384) { fallback(socket); return; }
    var config = {codec: codec, codedWidth: width, codedHeight: height, description: description,
      optimizeForLatency: true};
    var supported = nativeDecoder && !forceSoftware ? VideoDecoder.isConfigSupported(config).catch(function () {
      return {supported: false};
    }) : Promise.resolve({supported: false});
    supported.then(function (support) {
      if (session !== socket || generation !== mediaGeneration) return;
      if (!support.supported) {
        forceSoftware = true;
        if (!hasSoftwareDecoder() || !/^avc1\.42/i.test(codec)) { fallback(socket); return; }
        config.software = true;
      }
      video.hidden = true; canvasHost.hidden = false;
      canvasPlayer = window.TeslinkCanvasPlayer(canvasHost, config, {
        picture: function () {
          attempts = 0;
          if (stage !== (userPaused ? 'paused' : 'presented')) report(userPaused ? 'paused' : 'presented');
        },
        fallback: function () { if (generation === mediaGeneration) fallback(socket); },
        overflow: function () { if (generation === mediaGeneration) reconnect(socket); }
      });
      if (userPaused) canvasPlayer.pause();
      var pending = queue;
      queue = []; queuedBytes = 0;
      for (var i = 0; i < pending.length && canvasPlayer; i++) canvasPlayer.push(pending[i]);
      playbackAt = performance.now();
    }).catch(function () { if (generation === mediaGeneration) fallback(socket); });
  }

  function append(socket) {
    if (!buffer || buffer.updating) return;
    try {
      if (buffer.buffered.length) {
        // MSE can remove dependent frames up to the next random access point.
        // Wait until that point has actually played before trimming earlier frames.
        var cutoff = 0;
        var edge = buffer.buffered.end(buffer.buffered.length - 1);
        while (keyframes.length && keyframes[0] <= edge - 30) cutoff = keyframes.shift();
        if (cutoff > buffer.buffered.start(0) + 0.001) {
          buffer.remove(0, cutoff - 0.000001);
          return;
        }
        var oldest = buffer.buffered.start(0);
        if (buffer.buffered.end(buffer.buffered.length - 1) - oldest > 120) {
          reconnect(socket);
          return;
        }
      }
      if (queue.length) {
        var next = queue.shift();
        queuedBytes -= next.byteLength;
        buffer.appendBuffer(next);
      }
    } catch (error) {
      if (error.name === 'QuotaExceededError') reconnect(socket);
      else failPlayback('media_error');
    }
  }

  function playVideo() {
    if (!media) return;
    var source = media;
    userPaused = false; playRequested = true;
    playbackAt = performance.now();
    video.muted = true;
    video.play().catch(function () {
      if (selected && source === media && !failed) report('play_blocked');
    });
  }

  function failPlayback(reason) {
    failed = true;
    errorCode = video.error ? video.error.code : null;
    clearTimeout(timer);
    var previous = session; session = null;
    if (previous) previous.close();
    if (canvasPlayer) canvasPlayer.pause();
    if (audio) audio.cancel();
    report(reason);
  }

  function monitorPlayback() {
    var now = performance.now();
    if (canvasPlayer && !failed && !userPaused && !document.hidden && fragments &&
        now - (canvasPlayer.state().lastPicture || playbackAt) > 8000) report('no_picture');
    if (media && !failed && !video.paused && playbackAt && stage !== 'play_blocked') {
      var frameAt = lastPictureAt || playbackAt;
      if (frameEvents && fragments && now - frameAt > 8000 && !document.hidden) report('no_picture');
      if (!frameEvents && video.readyState >= 2 && video.currentTime > 0) report('playing_unmeasured');
    }
    if (!authorized || !selected || (lastStageSent === stage && now - sentAt < 15000)) return;
    var details = diagnostics();
    sentAt = now;
    lastStageSent = stage;
    fetch('/api/projection/report', {
      method: 'POST', headers: {'Content-Type': 'application/json'},
      body: JSON.stringify({stage: stage, fragments: fragments, frames: details.frames,
        dropped: details.dropped, presentedFrames: details.presentedFrames, width: graphical ? width : video.videoWidth,
        height: graphical ? height : video.videoHeight, bufferMs: details.bufferMs, mediaError: errorCode})
    }).catch(function () {});
  }

  function start() {
    if (selected) return;
    selected = true; attempts = 0;
    nativeDecoder = typeof VideoDecoder !== 'undefined' && typeof VideoDecoder.isConfigSupported === 'function' &&
      typeof EncodedVideoChunk !== 'undefined';
    forceSoftware = !nativeDecoder;
    useMse = !nativeDecoder && !hasSoftwareDecoder();
    userPaused = false; followLive = true;
    report('connecting');
    if ((useMse && typeof MediaSource === 'undefined') || typeof WebSocket === 'undefined') {
      report('browser_unsupported');
      selected = false;
      return;
    }
    lastStageSent = null;
    monitor = setInterval(monitorPlayback, 2000);
    audio = window.TeslinkProjectionAudio();
    controlTimer = setInterval(function () {
      var state = timeline();
      if (audio.enabled && state) audio.tick(state.time, !failed && !state.paused && !state.seeking && !document.hidden);
      if (performance.now() >= nextControlUpdate) updateControls();
    }, 50);
    connect(true);
  }

  menu.addEventListener('click', function () {
    tray.hidden = !tray.hidden;
    menu.setAttribute('aria-expanded', String(!tray.hidden));
    if (!tray.hidden) updateControls();
  });

  video.addEventListener('playing', function () {
    if (!selected || !session || !media) return;
    playbackAt = performance.now();
    if (stage !== 'presented') report('awaiting_picture');
    if (!frameEvents) attempts = 0;
  });
  video.addEventListener('pause', function () {
    if (selected && session && media && playbackAt) report('paused');
  });
  video.addEventListener('error', function () {
    if (selected && media && session && video.error) failPlayback('media_error');
  });
  retryButton.addEventListener('click', function () {
    if (stage === 'access_required') connect(true);
    else if (stage === 'paused' || stage === 'play_blocked') playVideo();
    else if (stage === 'no_picture' && graphical && typeof MediaSource !== 'undefined') fallback(session);
    else {
      attempts = 0;
      reconnect();
    }
  });

  function timeline() {
    if (canvasPlayer) return canvasPlayer.state();
    var ranges = video.buffered;
    if (!media || !ranges.length) return null;
    var last = ranges.length - 1;
    return {start: ranges.start(last), end: ranges.end(last), time: video.currentTime, name: 'HTML5 / MSE',
      live: followLive, paused: video.paused, seeking: video.seeking || video.readyState < 3};
  }
  function updateControls() {
    nextControlUpdate = performance.now() + 250;
    var state = timeline();
    for (var i = 0; i < mediaButtons.length; i++)
      mediaButtons[i].disabled = failed || !state || state.paused || state.seeking || !state.live;
    if (failed || !state || state.end <= state.start) { controls.hidden = true; return; }
    controls.hidden = false;
    var behind = Math.max(0, state.end - state.time);
    toggle.textContent = state.paused ? 'Resume' : 'Pause';
    engine.textContent = state.name + (state.live && behind < 1 ? ' · Live' : ' · ' + behind.toFixed(1) + ' s behind live');
    liveButton.disabled = state.live && !state.paused && behind < 1;
    if (!adjusting) {
      seek.min = state.start; seek.max = state.end; seek.value = state.time;
      seek.setAttribute('aria-valuetext', Math.round(behind) + ' seconds behind live');
    }
    full.hidden = !document.fullscreenEnabled || !panel.requestFullscreen;
    sound.hidden = !audio.available;
    sound.textContent = audio.enabled ? 'Mute sound' : 'Enable sound';
  }
  function renderMedia(track) {
    if (!Array.isArray(track) || track.length !== 4) return;
    var source = track[0] || '';
    document.getElementById('compact-source').textContent = track[1] ? source : '';
    document.getElementById('compact-title').textContent = track[1] || source || 'Media';
    document.getElementById('compact-artist').textContent = track[2] || '';
    mediaButtons[1].textContent = track[3] ? 'Ⅱ' : '▶';
    mediaButtons[1].setAttribute('aria-label', track[3] ? 'Pause music' : 'Play music');
  }
  mediaCard.addEventListener('click', function (event) {
    var button = event.target.closest('button[data-media-key]');
    var state = timeline();
    if (!button || !sideMargin || failed || !state || !state.live || state.paused || state.seeking ||
        !session || session.readyState !== WebSocket.OPEN) return;
    session.send(new Uint8Array([4, Number(button.dataset.mediaKey)]));
  });
  toggle.addEventListener('click', function () {
    var state = timeline();
    if (!state) return;
    cancelTouch();
    if (state.paused) {
      userPaused = false;
      if (canvasPlayer) { canvasPlayer.resume(); report('awaiting_picture'); }
      else playVideo();
    } else {
      userPaused = true; followLive = false;
      if (canvasPlayer) canvasPlayer.pause(); else video.pause();
      audio.cancel(); report('paused');
    }
    updateControls();
  });
  function seekTo(time, live) {
    var state = timeline();
    if (!state) return;
    cancelTouch(); audio.cancel(); followLive = live;
    if (live) userPaused = false;
    if (canvasPlayer) canvasPlayer.seek(time, live);
    else {
      video.currentTime = Math.min(state.end, Math.max(state.start, live ? state.end - 0.18 : time));
      if (live) playVideo();
    }
    updateControls();
  }
  seek.addEventListener('pointerdown', function () { adjusting = true; });
  seek.addEventListener('input', function () { adjusting = true; });
  seek.addEventListener('change', function () { adjusting = false; seekTo(Number(seek.value), false); });
  ['pointerup', 'pointercancel', 'blur'].forEach(function (name) {
    seek.addEventListener(name, function () { adjusting = false; });
  });
  liveButton.addEventListener('click', function () { seekTo(0, true); });
  full.addEventListener('click', function () {
    var request = document.fullscreenElement ? document.exitFullscreen() : panel.requestFullscreen();
    request.catch(function () { status.textContent = 'Fullscreen is unavailable in this browser.'; });
  });
  document.addEventListener('fullscreenchange', function () {
    full.textContent = document.fullscreenElement ? 'Exit fullscreen' : 'Fullscreen';
  });
  sound.addEventListener('click', function () {
    audio.toggle().then(updateControls).catch(function () { status.textContent = 'Browser audio could not start.'; });
  });
  document.addEventListener('visibilitychange', function () {
    if (document.hidden && audio) audio.cancel();
  });

  function point(event, clamp) {
    var state = timeline();
    if (!width || !height || !state || state.paused || state.seeking || !state.live ||
        state.end - state.time > 0.9 || (!graphical && !video.videoWidth) || (graphical && !state.shown)) return null;
    var bounds = surface.getBoundingClientRect();
    var margin = pictureMargin();
    var top = margin && mediaBelow ? 120 : 0;
    var scale = Math.min(bounds.width / (width - 2 * margin), bounds.height / (height - 2 * top));
    var w = width * scale, h = height * scale;
    var x = (event.clientX - bounds.left - (bounds.width - w) / 2) / w;
    var y = (event.clientY - bounds.top - (bounds.height - h) / 2) / h;
    if (!clamp && (x * width < margin || x * width >= width - margin || y * height < top || y * height >= height - top)) return null;
    return [Math.max(margin, Math.min(width - margin - 1, Math.floor(x * width))),
      Math.max(top, Math.min(height - top - 1, Math.floor(y * height)))];
  }

  function send(action, xy) {
    if (!xy || !session || session.readyState !== WebSocket.OPEN) return;
    if (session.bufferedAmount > 4096) {
      if (action !== 2) reconnect(session);
      return;
    }
    var message = new DataView(new ArrayBuffer(5));
    message.setUint8(0, action); message.setUint16(1, xy[0]); message.setUint16(3, xy[1]);
    session.send(message.buffer);
  }

  surface.addEventListener('pointerdown', function (event) {
    if (pointer != null || !event.isPrimary || event.button !== 0) return;
    lastTouch = point(event, false);
    if (!lastTouch) return;
    pointer = event.pointerId;
    surface.setPointerCapture(pointer);
    send(0, lastTouch);
    event.preventDefault();
  });

  surface.addEventListener('pointermove', function (event) {
    if (pointer !== event.pointerId) return;
    var xy = point(event, true);
    if (!xy) { cancelTouch(); return; }
    lastTouch = xy;
    if (moves == null) moves = requestAnimationFrame(function () {
      moves = null;
      if (pointer != null) send(2, lastTouch);
    });
  });

  function release(event, action) {
    if (pointer !== event.pointerId) return;
    if (moves != null) cancelAnimationFrame(moves);
    moves = null;
    var xy = point(event, true);
    send(xy ? action : 3, xy || lastTouch);
    pointer = null;
  }

  function cancelTouch() {
    if (moves != null) cancelAnimationFrame(moves);
    moves = null;
    var captured = pointer;
    pointer = null;
    if (captured != null) {
      send(3, lastTouch);
      if (surface.hasPointerCapture(captured)) surface.releasePointerCapture(captured);
    }
    lastTouch = null;
  }
  surface.addEventListener('pointerup', function (event) { release(event, 1); });
  surface.addEventListener('pointercancel', function (event) { release(event, 3); });
  surface.addEventListener('lostpointercapture', function (event) { release(event, 3); });
  window.addEventListener('pagehide', stop);
  window.addEventListener('pageshow', function () {
    if (document.getElementById('projection').classList.contains('active')) start();
  });
  function diagnostics() {
    if (canvasPlayer) {
      var state = canvasPlayer.state();
      return {status: status.textContent, renderer: state.name, size: width + ' × ' + height,
        renderSize: state.renderWidth + ' × ' + state.renderHeight,
        frames: state.decoded, dropped: state.dropped, presentedFrames: state.shown,
        bufferMs: Math.round(Math.max(0, state.end - state.time) * 1000)};
    }
    var ranges = video.buffered;
    var quality = typeof video.getVideoPlaybackQuality === 'function' ? video.getVideoPlaybackQuality() : null;
    return {
      status: status.textContent,
      renderer: media ? 'HTML5 / MSE' : null,
      size: video.videoWidth && video.videoHeight ? video.videoWidth + ' × ' + video.videoHeight : null,
      frames: quality ? quality.totalVideoFrames : null,
      dropped: quality ? quality.droppedVideoFrames : null,
      presentedFrames: frameEvents ? presented : null,
      bufferMs: ranges.length ? Math.round(Math.max(0, ranges.end(ranges.length - 1) - video.currentTime) * 1000) : null
    };
  }
  window.TeslinkProjection = {start: start, stop: stop, diagnostics: diagnostics};
}());
