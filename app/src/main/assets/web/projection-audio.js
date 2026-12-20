// PCM16 from the receiver uses the video track's microsecond origin. Keep encoded samples
// for replay and convert only the next scheduling window into Web Audio buffers.
(function () {
  'use strict';
  window.TeslinkProjectionAudio = function () {
    const Context = window.AudioContext || window.webkitAudioContext;
    const tracks = new Map(), playing = new Set();
    let context, enabled = false, closed = false, previousTime = null, previousClock = 0;
    function cancel() {
      for (const source of playing) {
        source.onended = null;
        source.stop(); source.disconnect();
      }
      playing.clear();
      previousTime = null;
    }
    function locate(track, time) {
      let lo = 0, hi = track.packets.length;
      while (lo < hi) {
        const mid = Math.floor((lo + hi) / 2);
        if (track.packets[mid].end <= time) lo = mid + 1;
        else hi = mid;
      }
      return lo;
    }
    function push(packet) {
      const view = new DataView(packet);
      if (packet.byteLength < 15 || packet.byteLength > 262157) return;
      const id = view.getUint8(12);
      if (id < 1 || id > 3) return;
      const channels = id === 1 ? 2 : 1, rate = id === 1 ? 48000 : 16000;
      const frames = (packet.byteLength - 13) / (channels * 2);
      const pts = view.getFloat64(4);
      if (!Number.isInteger(frames) || !Number.isSafeInteger(pts) || pts < 0) return;
      const time = pts / 1e6;
      if (!tracks.has(id)) tracks.set(id, {packets: [], index: 0, bytes: 0});
      const track = tracks.get(id);
      const last = track.packets[track.packets.length - 1];
      if (last && time < last.time) return;
      track.packets.push({time, end: time + frames / rate, channels, rate, frames, view});
      track.bytes += packet.byteLength;
      const byteLimit = id === 1 ? 24 * 1024 * 1024 : 4 * 1024 * 1024;
      while (track.bytes > byteLimit || track.packets.length > 12000 || time - track.packets[0].time > 120) {
        track.bytes -= track.packets.shift().view.byteLength;
        track.index = Math.max(0, track.index - 1);
      }
    }
    function schedule(packet, time, clock) {
      const buffer = context.createBuffer(packet.channels, packet.frames, packet.rate);
      for (let channel = 0; channel < packet.channels; channel++) {
        const samples = buffer.getChannelData(channel);
        for (let i = 0, offset = 13 + channel * 2; i < samples.length; i++, offset += packet.channels * 2)
          samples[i] = packet.view.getInt16(offset, true) / 32768;
      }
      const node = context.createBufferSource();
      node.buffer = buffer;
      node.connect(context.destination);
      node.onended = function () { playing.delete(node); node.disconnect(); };
      playing.add(node);
      node.start(clock + Math.max(0, packet.time - time), Math.max(0, time - packet.time));
    }
    return {
      push, cancel,
      get available() { return !!Context && tracks.size > 0; },
      get enabled() { return enabled && context && context.state === 'running'; },
      async toggle() {
        if (!context) context = new Context();
        if (enabled && context.state === 'running') {
          enabled = false; cancel(); await context.suspend();
        } else {
          await context.resume();
          if (!closed) enabled = true;
        }
      },
      tick(time, running) {
        if (!enabled || context.state !== 'running') return;
        if (!running) { if (previousTime !== null) cancel(); return; }
        const clock = context.currentTime;
        if (previousTime !== null && Math.abs(time - previousTime - (clock - previousClock)) > 0.08) cancel();
        for (const track of tracks.values()) {
          if (previousTime === null) track.index = locate(track, time);
          while (track.index < track.packets.length && track.packets[track.index].time < time + 0.16) {
            const packet = track.packets[track.index++];
            if (packet.end > time && playing.size < 96) schedule(packet, time, clock);
          }
        }
        previousTime = time; previousClock = clock;
      },
      reset() { cancel(); tracks.clear(); },
      close() {
        closed = true; enabled = false; cancel(); tracks.clear();
        if (context) context.close().catch(function () {});
      }
    };
  };
}());
