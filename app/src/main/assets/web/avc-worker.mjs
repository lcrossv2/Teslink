import initialize from './h264bsd/h264bsd.mjs';

// Each worker owns one decoder generation. Only copied, transferable pictures leave its heap.
let decoder, nextId = 0;
const timestamps = new Map();
const ready = initialize().then(module => { decoder = new module.Decoder(); });

function decode(nals, timestamp) {
  const id = ++nextId;
  if (timestamp !== null) timestamps.set(id, timestamp);
  if (timestamps.size > 24) throw Error('Decoder output stalled');
  const result = decoder.decode(nals, id);
  if (result.code >= 3) throw Error('Unsupported AVC data');
  function output(picture) {
    const time = timestamps.get(picture.picId);
    if (time === undefined) throw Error('Unmatched picture');
    timestamps.delete(picture.picId);
    const data = picture.bytes.slice();
    self.postMessage({time, info: picture.info, data}, [data.buffer]);
  }
  if (result.picture) output(result.picture);
  for (let i = 0; i < result.extraPictureCount; i++) output(decoder.getNextPicture());
}

function annexB(data, fieldSize, count) {
  let offset = 0;
  const units = [];
  while (offset < data.length && units.length < count) {
    if (offset + fieldSize > data.length) throw Error('Truncated AVC length');
    let size = 0;
    for (let n = 0; n < fieldSize; n++) size = size * 256 + data[offset++];
    if (!size || size > data.length - offset) throw Error('Invalid NAL length');
    units.push(data.subarray(offset, offset + size));
    offset += size;
  }
  const bytes = new Uint8Array(offset + units.length * (4 - fieldSize));
  let written = 0;
  for (const nal of units) {
    bytes[written + 3] = 1;
    bytes.set(nal, written + 4);
    written += nal.length + 4;
  }
  return {bytes, offset};
}

self.onmessage = async function ({data}) {
  try {
    await ready;
    if (data.description) {
      const config = new Uint8Array(data.description);
      if (config[0] !== 1 || config[1] !== 66 || (config[4] & 3) !== 3) throw Error('Expected Baseline AVC');
      const sps = annexB(config.subarray(6), 2, config[5] & 31);
      const ppsCount = 6 + sps.offset;
      const pps = annexB(config.subarray(ppsCount + 1), 2, config[ppsCount]);
      decode(sps.bytes, null); decode(pps.bytes, null);
    } else {
      decode(annexB(data.bytes, 4, Infinity).bytes, data.time);
    }
  } catch (_) {
    self.postMessage({error: true});
    self.close();
  }
};
