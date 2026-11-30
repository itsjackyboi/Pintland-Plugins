'use strict';
/* On-disk cache for audio, and the ONLY way 1.4 plays anything.
 *
 * 1.2 streamed a track from the server while ALSO downloading a second full
 * copy in the background (buffered entirely in memory), then on later plays
 * served the cached copy through a protocol handler that ignored Range
 * requests. That last part broke shared listening: anyone joining a region
 * after the first listener must seek into the middle of the song, and a seek
 * into a source that cannot serve ranges either never completes (silence,
 * "starting" forever) or snaps back to 0:00 -- and the drift correction then
 * re-seeks, restarting the song mid-play. That was "Linux users who are not
 * first hear nothing" and "the music cuts out and starts the song over".
 *
 * 1.4:
 *   - every track is downloaded ONCE, streamed to disk (never held in memory),
 *     one file at a time per priority, resumable after a dropped connection;
 *   - playback is always from the local file, so a network blip mid-song is
 *     inaudible, and seeking is a local disk read;
 *   - the app:// route below answers Range requests with 206 Partial Content.
 *
 * Correctness rests on the ETag the server sends (size + mtime): a cached file
 * is only used when its ETag matches what the region command described, so a
 * replaced track invalidates itself everywhere with no purge step.
 */
// Electron's net.fetch in the app (system proxy, Chromium network stack);
// Node's fetch under `node --test`, where require('electron') is just a path.
const electron = require('electron');
const app = electron && electron.app;
const doFetch = electron && electron.net
  ? (url, opts) => electron.net.fetch(url, opts)
  : (url, opts) => fetch(url, opts);
const fs = require('node:fs');
const fsp = require('node:fs/promises');
const path = require('node:path');
const crypto = require('node:crypto');
const { Readable } = require('node:stream');

const DEFAULT_LIMIT_BYTES = 2 * 1024 * 1024 * 1024; // 2 GB
const MAX_PARALLEL = 2;              // the track needed now + one prefetch
const STALL_TIMEOUT_MS = 20000;      // no bytes for this long = dead connection
const MAX_ATTEMPTS = 4;              // per download, resuming each time

let cacheDir = null;
let limitBytes = DEFAULT_LIMIT_BYTES;

const CONTENT_TYPES = {
  mp3: 'audio/mpeg',
  ogg: 'audio/ogg',
  opus: 'audio/ogg',
  flac: 'audio/flac',
  wav: 'audio/wav',
  m4a: 'audio/mp4',
  aac: 'audio/aac',
};

function init(dir) {
  cacheDir = dir || path.join(app.getPath('userData'), 'media');
  fs.mkdirSync(cacheDir, { recursive: true });
}

function setLimitMb(mb) {
  if (typeof mb === 'number' && mb >= 256) limitBytes = Math.floor(mb) * 1024 * 1024;
}

function extensionOf(p) {
  const m = /[.]([A-Za-z0-9]+)$/.exec(p || '');
  const ext = m ? m[1].toLowerCase() : '';
  return Object.prototype.hasOwnProperty.call(CONTENT_TYPES, ext) ? ext : 'bin';
}

/**
 * Cache filename: a hash of path + etag, so a remote path can never escape the
 * cache directory. The extension is kept and is load-bearing: without it the
 * media element gets no usable content type and rejects the file.
 */
function keyFor(relPath, etag) {
  const hash = crypto.createHash('sha256').update(relPath + ' ' + etag).digest('hex');
  return hash + '.' + extensionOf(relPath);
}

function contentTypeForKey(key) {
  return CONTENT_TYPES[extensionOf(key)] || 'application/octet-stream';
}

/** Key -> real file, refusing anything that is not a bare key (it comes from a URL). */
function filePathForKey(key) {
  if (!cacheDir || typeof key !== 'string') return null;
  if (!/^[0-9a-f]{64}\.(mp3|ogg|opus|flac|wav|m4a|aac|bin)$/.test(key)) return null;
  const file = path.join(cacheDir, key);
  return fs.existsSync(file) ? file : null;
}

async function pathIfCached(relPath, etag) {
  if (!cacheDir || !etag) return null;
  const file = path.join(cacheDir, keyFor(relPath, etag));
  try {
    await fsp.access(file, fs.constants.R_OK);
    const now = new Date();
    fsp.utimes(file, now, now).catch(() => {});   // LRU: keep what is played
    return file;
  } catch {
    return null;
  }
}

// ---- downloads ---------------------------------------------------------------

/** key -> { promise, priority, run } for downloads queued or in flight. */
const jobs = new Map();
const queue = [];   // keys waiting, highest priority first
let active = 0;

/**
 * Make sure a track is on disk and resolve to its file path.
 *
 * Concurrent calls for the same track share one download. priority 'now'
 * (the track about to play) jumps ahead of 'prefetch' work.
 *
 * @param {{url: string, path: string, etag: string, bytes?: number}} t
 * @param {'now'|'prefetch'} priority
 */
function ensure(t, priority = 'now') {
  if (!cacheDir) return Promise.reject(new Error('cache not initialised'));
  if (!t || typeof t.url !== 'string' || typeof t.path !== 'string' || !t.etag) {
    return Promise.reject(new Error('bad track'));
  }
  const key = keyFor(t.path, t.etag);
  const existing = jobs.get(key);
  if (existing) {
    if (priority === 'now' && existing.priority !== 'now') {
      existing.priority = 'now';
      const i = queue.indexOf(key);
      if (i > 0) { queue.splice(i, 1); queue.unshift(key); }
    }
    return existing.promise;
  }

  let resolve, reject;
  const promise = new Promise((res, rej) => { resolve = res; reject = rej; });
  const job = {
    priority,
    promise,
    run: async () => {
      try {
        const hit = await pathIfCached(t.path, t.etag);
        resolve(hit || await download(t, key));
      } catch (e) {
        reject(e);
      }
    },
  };
  jobs.set(key, job);
  promise.finally(() => jobs.delete(key)).catch(() => {});
  if (priority === 'now') queue.unshift(key); else queue.push(key);
  pump();
  return promise;
}

function pump() {
  while (active < MAX_PARALLEL && queue.length) {
    const key = queue.shift();
    const job = jobs.get(key);
    if (!job) continue;
    active++;
    job.run().finally(() => { active--; pump(); });
  }
}

/**
 * Download to `<key>.part`, resuming from whatever is already there, then
 * rename into place. The rename is what makes an interrupted download
 * impossible to mistake for a complete one.
 */
async function download(t, key) {
  const final = path.join(cacheDir, key);
  const part = final + '.part';
  let lastErr = null;

  for (let attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
    let have = 0;
    try { have = (await fsp.stat(part)).size; } catch { have = 0; }
    if (typeof t.bytes === 'number' && t.bytes > 0 && have > t.bytes) {
      await fsp.rm(part, { force: true });   // stale partial of a different file
      have = 0;
    }

    try {
      // A previous run finished the bytes but quit before the rename.
      const alreadyWhole = typeof t.bytes === 'number' && t.bytes > 0 && have === t.bytes;
      if (!alreadyWhole) await fetchInto(t.url, part, have);
      const size = (await fsp.stat(part)).size;
      if (size === 0) throw new Error('server sent no bytes');
      if (typeof t.bytes === 'number' && t.bytes > 0 && size !== t.bytes) {
        if (size > t.bytes) { await fsp.rm(part, { force: true }); }
        throw new Error(`incomplete: ${size}/${t.bytes} bytes`);
      }
      await fsp.rename(part, final);
      sweep().catch(() => {});
      return final;
    } catch (e) {
      lastErr = e;
      if (e && e.fatal) break;
      // Back off a little; a server restart takes ~30-60s.
      await new Promise((r) => setTimeout(r, Math.min(8000, 1000 * attempt * attempt)));
    }
  }
  throw lastErr || new Error('download failed');
}

/** Fetch `url` into `part`, appending from byte `from` when the server allows it. */
async function fetchInto(url, part, from) {
  const ctrl = new AbortController();
  let stallTimer = setTimeout(() => ctrl.abort(), STALL_TIMEOUT_MS);
  const bump = () => {
    clearTimeout(stallTimer);
    stallTimer = setTimeout(() => ctrl.abort(), STALL_TIMEOUT_MS);
  };
  try {
    const headers = from > 0 ? { Range: `bytes=${from}-` } : {};
    const res = await doFetch(url, { headers, signal: ctrl.signal, cache: 'no-store' });
    if (res.status === 401 || res.status === 404) {
      const e = new Error(`server answered ${res.status}`);
      e.fatal = true;   // retrying cannot help
      throw e;
    }
    if (res.status === 416) {
      // Our partial is already the whole file (or garbage): start over.
      await fsp.rm(part, { force: true });
      throw new Error('range not satisfiable; restarting');
    }
    if (!res.ok || !res.body) throw new Error(`server answered ${res.status}`);
    const append = from > 0 && res.status === 206;
    const out = fs.createWriteStream(part, { flags: append ? 'a' : 'w' });
    try {
      const reader = res.body.getReader();
      for (;;) {
        const { done, value } = await reader.read();
        if (done) break;
        bump();
        if (!out.write(Buffer.from(value))) {
          await new Promise((r) => out.once('drain', r));
        }
      }
    } finally {
      await new Promise((r) => out.end(r));
    }
  } finally {
    clearTimeout(stallTimer);
  }
}

/** Drop one entry, e.g. a cached file the decoder rejected. */
async function evict(relPath, etag) {
  if (!cacheDir || !etag) return;
  await fsp.rm(path.join(cacheDir, keyFor(relPath, etag)), { force: true });
}

/** Drop least-recently-used entries once the cache exceeds its limit. */
async function sweep() {
  if (!cacheDir) return;
  let entries;
  try { entries = await fsp.readdir(cacheDir); } catch { return; }
  const stats = [];
  let total = 0;
  for (const name of entries) {
    if (name.endsWith('.part')) continue;
    const p = path.join(cacheDir, name);
    try {
      const st = await fsp.stat(p);
      if (!st.isFile()) continue;
      stats.push({ p, size: st.size, atime: Math.max(st.atimeMs, st.mtimeMs) });
      total += st.size;
    } catch { /* raced with another sweep */ }
  }
  if (total <= limitBytes) return;
  stats.sort((a, b) => a.atime - b.atime);
  for (const s of stats) {
    if (total <= limitBytes) break;
    try { await fsp.unlink(s.p); total -= s.size; } catch { /* in use or gone */ }
  }
}

async function stats() {
  if (!cacheDir) return { files: 0, bytes: 0, dir: null, downloading: 0 };
  let files = 0;
  let bytes = 0;
  try {
    for (const name of await fsp.readdir(cacheDir)) {
      if (name.endsWith('.part')) continue;
      try {
        const st = await fsp.stat(path.join(cacheDir, name));
        if (st.isFile()) { files++; bytes += st.size; }
      } catch { /* ignore */ }
    }
  } catch { /* ignore */ }
  return { files, bytes, dir: cacheDir, downloading: active, queued: queue.length };
}

// ---- serving ------------------------------------------------------------------

/**
 * Answer an app://pintland/cache/<key> request, honouring Range.
 *
 * This is the half of the fix that makes seeking work: the media element asks
 * for `bytes=N-` when it seeks, and gets exactly that, from local disk.
 */
function respond(request, key) {
  const file = filePathForKey(key);
  if (!file) return new Response('not found', { status: 404 });
  let size;
  try { size = fs.statSync(file).size; } catch { return new Response('not found', { status: 404 }); }
  const type = contentTypeForKey(key);
  const range = parseRange(request.headers.get('range'), size);

  if (range === 'invalid') {
    return new Response('range not satisfiable', {
      status: 416, headers: { 'Content-Range': `bytes */${size}` },
    });
  }
  const start = range ? range.start : 0;
  const end = range ? range.end : size - 1;
  const body = size === 0 ? null : Readable.toWeb(fs.createReadStream(file, { start, end }));
  return new Response(body, {
    status: range ? 206 : 200,
    headers: {
      'Content-Type': type,
      'Content-Length': String(size === 0 ? 0 : end - start + 1),
      'Accept-Ranges': 'bytes',
      ...(range ? { 'Content-Range': `bytes ${start}-${end}/${size}` } : {}),
    },
  });
}

/** "bytes=A-B" / "bytes=A-" / "bytes=-N" -> {start, end}, null for none, 'invalid'. */
function parseRange(header, size) {
  if (!header) return null;
  const m = /^bytes=(\d*)-(\d*)$/.exec(String(header).trim());
  if (!m || (m[1] === '' && m[2] === '')) return 'invalid';
  let start;
  let end;
  if (m[1] === '') {
    const n = Number(m[2]);
    start = Math.max(0, size - n);
    end = size - 1;
  } else {
    start = Number(m[1]);
    end = m[2] === '' ? size - 1 : Math.min(Number(m[2]), size - 1);
  }
  if (!Number.isFinite(start) || !Number.isFinite(end) || start > end || start >= size) return 'invalid';
  return { start, end };
}

module.exports = {
  init, setLimitMb, ensure, evict, respond, stats, pathIfCached,
  keyFor, filePathForKey, contentTypeForKey, parseRange,
};
