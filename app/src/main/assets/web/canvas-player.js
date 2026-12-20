// The receiver supplies an AVCDecoderConfigurationRecord followed by timestamped AVC access units.
// One decoder is owned by each playback position. Seeking always restarts it at an IDR.
(function () {
  'use strict';
  const MAX_BYTES = 24 * 1024 * 1024;
  const MAX_SAMPLES = 3600;

  function webgl(canvas, planar) {
    const gl = canvas.getContext('webgl', {alpha: false, antialias: false, depth: false, stencil: false});
    if (!gl) throw Error('WebGL unavailable');
    const program = gl.createProgram();
    const vertices = gl.createBuffer();
    const textures = Array.from({length: planar ? 3 : 1}, () => gl.createTexture());
    function dispose() {
      textures.forEach(texture => gl.deleteTexture(texture));
      gl.deleteBuffer(vertices);
      gl.deleteProgram(program);
      const extension = gl.getExtension('WEBGL_lose_context');
      if (extension) extension.loseContext();
    }
    try {
      function attach(type, code) {
        const shader = gl.createShader(type);
        gl.shaderSource(shader, code);
        gl.compileShader(shader);
        gl.attachShader(program, shader);
        gl.deleteShader(shader);
      }
      attach(gl.VERTEX_SHADER, 'attribute vec2 p; varying vec2 uv; void main(){gl_Position=vec4(p,0.,1.);uv=vec2(.5+p.x*.5,.5-p.y*.5);}');
      attach(gl.FRAGMENT_SHADER, planar ? `precision mediump float; varying vec2 uv;
        uniform sampler2D yTex, uTex, vTex; uniform vec4 crop, conversion; uniform vec2 levels;
        void main() {
          vec2 pos = crop.xy + uv * crop.zw;
          float y = (texture2D(yTex,pos).r-levels.x)*levels.y;
          float u = texture2D(uTex,pos).r-128./255., v = texture2D(vTex,pos).r-128./255.;
          gl_FragColor=vec4(y+conversion.x*v,y-conversion.y*u-conversion.z*v,y+conversion.w*u,1.);
        }` : 'precision mediump float; varying vec2 uv; uniform sampler2D frame; void main(){gl_FragColor=texture2D(frame,uv);}');
      gl.linkProgram(program);
      if (!gl.getProgramParameter(program, gl.LINK_STATUS)) throw Error('WebGL program unavailable');
      gl.useProgram(program);
      gl.bindBuffer(gl.ARRAY_BUFFER, vertices);
      gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1,-1, 1,-1, -1,1, 1,1]), gl.STATIC_DRAW);
      const location = gl.getAttribLocation(program, 'p');
      gl.enableVertexAttribArray(location);
      gl.vertexAttribPointer(location, 2, gl.FLOAT, false, 0, 0);
      textures.forEach((texture, i) => {
        gl.activeTexture(gl.TEXTURE0 + i);
        gl.bindTexture(gl.TEXTURE_2D, texture);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
        if (planar) gl.uniform1i(gl.getUniformLocation(program, ['yTex','uTex','vTex'][i]), i);
      });
      const crop = gl.getUniformLocation(program, 'crop'), levels = gl.getUniformLocation(program, 'levels');
      const conversion = gl.getUniformLocation(program, 'conversion');
      let firstUpload = true;
      return {name: 'WebGL', dispose, draw(frame) {
        gl.viewport(0, 0, canvas.width, canvas.height);
        if (planar) {
          gl.uniform4f(crop, frame.left/frame.w, frame.top/frame.h, frame.width/frame.w, frame.height/frame.h);
          gl.uniform2f(levels, frame.black/255, frame.gain);
          gl.uniform4fv(conversion, frame.matrix);
          frame.planes.forEach((bytes, i) => {
            gl.activeTexture(gl.TEXTURE0 + i);
            gl.texImage2D(gl.TEXTURE_2D, 0, gl.LUMINANCE, i ? frame.w/2 : frame.w, i ? frame.h/2 : frame.h,
              0, gl.LUMINANCE, gl.UNSIGNED_BYTE, bytes);
          });
        } else gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, frame);
        gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
        if (firstUpload && gl.getError() !== gl.NO_ERROR || gl.isContextLost()) throw Error('WebGL draw failed');
        firstUpload = false;
      }};
    } catch (error) { dispose(); throw error; }
  }

  function softwareDecoder(config, output, error) {
    const worker = new Worker('/avc-worker.mjs', {type: 'module'});
    worker.onerror = error;
    worker.onmessage = function ({data}) {
      if (data.error) { error(); return; }
      const {info, time} = data, w = info.picWidth, h = info.picHeight, n = w * h;
      if (w <= 0 || h <= 0 || w > 4096 || h > 4096 || data.data.length !== n * 1.5) { error(); return; }
      const crop = info.cropParams;
      const full = !!info.videoRange, hd = info.matrixCoefficients === 1;
      const matrix = hd ? [1.5748, 0.1873, 0.4681, 1.8556] : [1.402, 0.3441, 0.7141, 1.772];
      output({timestamp: time, w, h, black: full ? 0 : 16, gain: full ? 1 : 255/219,
        matrix: matrix.map(v => v * (full ? 1 : 255/224)),
        left: info.croppingFlag ? crop.cropLeftOffset : 0, top: info.croppingFlag ? crop.cropTopOffset : 0,
        width: info.croppingFlag ? crop.cropOutWidth : w, height: info.croppingFlag ? crop.cropOutHeight : h,
        planes: [data.data.subarray(0,n), data.data.subarray(n,n*1.25), data.data.subarray(n*1.25)],
        close() { this.planes = null; }});
    };
    worker.postMessage({description: config.description});
    return {close() { worker.terminate(); }, submit(sample) {
      // The original AVC bytes remain in the seek window.
      worker.postMessage({bytes: sample.data, time: Math.round(sample.time * 1e6)});
    }};
  }

  function paintPlanar(ctx, frame, w, h) {
    const image = ctx.createImageData(w, h);
    const [y, u, v] = frame.planes, [rV, gU, gV, bU] = frame.matrix;
    for (let row = 0, p = 0; row < h; row++) {
      const sy = frame.top + Math.floor(row * frame.height / h);
      for (let col = 0; col < w; col++) {
        const sx = frame.left + Math.floor(col * frame.width / w);
        const chroma = (sy >> 1) * (frame.w / 2) + (sx >> 1);
        const luma = (y[sy*frame.w + sx] - frame.black) * frame.gain;
        const cb = u[chroma] - 128, cr = v[chroma] - 128;
        image.data[p++] = luma + rV*cr;
        image.data[p++] = luma - gU*cb - gV*cr;
        image.data[p++] = luma + bU*cb;
        image.data[p++] = 255;
      }
    }
    ctx.putImageData(image, 0, 0);
  }

  function player(host, config, callbacks) {
    let canvas, renderer, decoder, decoderGeneration = 0, outstanding = 0, disposed = false;
    let samples = [], bytes = 0, next = 0, pictures = [], raf = null;
    let paused = false, live = true, seeking = true, target = 0, end = 0, anchor = 0;
    let decoded = 0, dropped = 0, shown = 0, lastPicture = 0;
    let quality = 0, lastDraw = -Infinity, previousTick = 0, avgTick = 16, avgCost = 0, evaluated = 0;
    const scales = [1, 0.75, 0.5], intervals = [0, 1000 / 20, 1000 / 15];

    function surface(useGpu) {
      if (renderer) renderer.dispose();
      canvas = document.createElement('canvas');
      canvas.setAttribute('aria-label', 'Android Auto projection');
      host.replaceChildren(canvas);
      if (useGpu) {
        try {
          renderer = webgl(canvas, config.software);
          const current = canvas;
          canvas.addEventListener('webglcontextlost', function () {
            if (!disposed && current === canvas) {
              try {
                surface(false);
                if (paused && samples.length) restart(target);
              } catch (_) { callbacks.fallback(); }
            }
          }, {once: true});
          return;
        } catch (_) { renderer = null; surface(false); return; }
      }
      const ctx = canvas.getContext('2d', {alpha: false});
      if (!ctx) throw Error('Canvas 2D unavailable');
      renderer = {name: 'Canvas 2D', dispose() {}, draw(frame) {
        if (config.software) paintPlanar(ctx, frame, canvas.width, canvas.height);
        else ctx.drawImage(frame, 0, 0, canvas.width, canvas.height);
      }};
    }

    function schedule() {
      if (!disposed && raf === null) raf = requestAnimationFrame(tick);
    }
    function position(now) {
      return paused || seeking ? target : Math.min(end, target + Math.max(0, now - anchor) / 1000);
    }
    function clearDecoder() {
      ++decoderGeneration;
      if (decoder && decoder.state !== 'closed') decoder.close();
      decoder = null;
      outstanding = 0;
      for (const frame of pictures) frame.close();
      pictures = [];
    }
    function restart(time) {
      clearDecoder();
      let index = samples.length - 1;
      while (index > 0 && samples[index].time > time) index--;
      target = samples[index].time;
      while (index > 0 && !samples[index].key) index--;
      next = index;
      seeking = true;
      lastDraw = -Infinity;
      const generation = decoderGeneration;
      function output(frame) {
        if (disposed || generation !== decoderGeneration) { frame.close(); return; }
        outstanding--;
        decoded++;
        if (seeking && frame.timestamp < Math.round(target * 1e6)) { frame.close(); return; }
        pictures.push(frame);
        schedule();
      }
      function error() { if (!disposed && generation === decoderGeneration) callbacks.fallback(); }
      if (config.software) decoder = softwareDecoder(config, output, error);
      else {
        decoder = new VideoDecoder({output, error});
        decoder.configure(config);
      }
      schedule();
    }
    function draw(frame, now) {
      const ratio = Math.min(1, (window.devicePixelRatio || 1) * Math.min(
        host.clientWidth / config.codedWidth, host.clientHeight / config.codedHeight)) * scales[quality];
      const w = Math.max(1, Math.round(config.codedWidth * ratio));
      const h = Math.max(1, Math.round(config.codedHeight * ratio));
      function paint() {
        if (canvas.width !== w || canvas.height !== h) { canvas.width = w; canvas.height = h; }
        renderer.draw(frame);
      }
      const start = performance.now();
      try { paint(); } catch (error) {
        if (renderer.name !== 'WebGL') throw error;
        surface(false);
        paint();
      }
      avgCost += 0.1 * (performance.now() - start - avgCost);
      shown++;
      lastPicture = now;
      lastDraw = now;
      if (seeking) { seeking = false; anchor = now + (live ? 150 : 0); }
      callbacks.picture();
    }
    function tick(now) {
      raf = null;
      if (!decoder || disposed) return;
      try {
        if (previousTick && now - previousTick < 250) avgTick += 0.08 * (now - previousTick - avgTick);
        previousTick = now;
        if (now - evaluated > 2000) {
          if (avgTick > 29 || avgCost > 14) quality = Math.min(2, quality + 1);
          else if (avgTick < 21 && avgCost < 7) quality = Math.max(0, quality - 1);
          evaluated = now;
        }
        let time = position(now);
        if (live && !paused && !seeking && end - time > 0.9) {
          target = Math.max(samples[0].time, end - 0.18); anchor = now; time = target;
        }
        let due;
        while (pictures.length && pictures[0].timestamp <= Math.round(time * 1e6) + 1) {
          if (due) { due.close(); dropped++; }
          due = pictures.shift();
        }
        if (due) {
          try {
            if (seeking || now - lastDraw + 1 >= intervals[quality]) draw(due, now);
            else dropped++;
          } finally { due.close(); }
        }
        if (paused && !seeking) return;
        // Dequeuing a chunk and receiving its decoded picture are separate events.
        let budget = 12 - pictures.length - outstanding;
        while (budget-- > 0 && next < samples.length && samples[next].time <= time + 0.18) {
          const sample = samples[next++];
          if (config.software) decoder.submit(sample);
          else decoder.decode(new EncodedVideoChunk({type: sample.key ? 'key' : 'delta',
            timestamp: Math.round(sample.time * 1e6), duration: sample.duration, data: sample.data}));
          outstanding++;
        }
        schedule();
      } catch (_) { callbacks.fallback(); }
    }
    surface(true);
    return {
      push(packet) {
        const view = new DataView(packet);
        if (view.byteLength <= 17 || view.getUint32(0) !== 0x41564331) throw Error('Invalid AVC packet');
        const pts = view.getFloat64(4), duration = view.getUint32(12), key = !!view.getUint8(16);
        const time = pts / 1e6;
        if (!Number.isSafeInteger(pts) || pts < 0 || !duration || duration > 5000000 ||
            (samples.length ? time <= samples[samples.length - 1].time : !key)) throw Error('Invalid AVC timeline');
        samples.push({time, duration, key, data: new Uint8Array(packet, 17)});
        bytes += packet.byteLength;
        end = time + duration / 1e6;
        if (!decoder) restart(time);
        if (bytes > MAX_BYTES || samples.length > MAX_SAMPLES || end - samples[0].time > 120) {
          const keep = samples.findIndex((sample, i) => i > 0 && sample.key);
          if (keep < 0) { callbacks.overflow(); return; }
          for (const old of samples.splice(0, keep)) bytes -= old.data.buffer.byteLength;
          next -= keep;
          if (next < 0 || position(performance.now()) < samples[0].time) restart(samples[0].time);
        }
      },
      seek(time, goLive) {
        if (!samples.length) return;
        live = goLive;
        if (goLive) paused = false;
        restart(goLive ? Math.max(samples[0].time, end - 0.18) : time);
      },
      pause() {
        if (paused) return;
        target = position(performance.now());
        paused = true; live = false;
      },
      resume() {
        if (!paused) return;
        anchor = performance.now(); paused = false;
        schedule();
      },
      state() {
        return {name: (config.software ? 'WASM / ' : '') + renderer.name, start: samples.length ? samples[0].time : 0, end,
          time: position(performance.now()), paused, live, seeking, decoded, dropped, shown, lastPicture,
          renderWidth: canvas.width, renderHeight: canvas.height};
      },
      close() {
        disposed = true;
        cancelAnimationFrame(raf);
        clearDecoder();
        renderer.dispose(); host.replaceChildren(); samples = [];
      }
    };
  }
  window.TeslinkCanvasPlayer = player;
}());
