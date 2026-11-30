// Unit tests for the parts that broke in 1.2, run with plain Node:
//   npm test
import { test } from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import crypto from 'node:crypto';
import { createRequire } from 'node:module';
import { positionAt } from '../renderer/player.js';

const require = createRequire(import.meta.url);
const cache = require('../src/media-cache.js');

const tmp = () => fs.mkdtempSync(path.join(os.tmpdir(), 'pintland-test-'));

// ---- shared timeline ------------------------------------------------------------

test('positionAt walks entries and wraps', () => {
  const tl = { tracks: [{ durationMs: 1000 }, { durationMs: 2000 }], totalMs: 3000 };
  assert.deepEqual(positionAt(tl, 0), { index: 0, offsetSec: 0 });
  assert.deepEqual(positionAt(tl, 1500), { index: 1, offsetSec: 0.5 });
  assert.deepEqual(positionAt(tl, 3500), { index: 0, offsetSec: 0.5 });
  assert.deepEqual(positionAt(tl, -500), { index: 1, offsetSec: 1.5 }, 'clock behind: still valid');
});

// ---- cache: Range serving (the late-joiner seek fix) -------------------------------

test('parseRange handles every form and rejects nonsense', () => {
  assert.equal(cache.parseRange(null, 100), null);
  assert.deepEqual(cache.parseRange('bytes=10-19', 100), { start: 10, end: 19 });
  assert.deepEqual(cache.parseRange('bytes=90-', 100), { start: 90, end: 99 });
  assert.deepEqual(cache.parseRange('bytes=-10', 100), { start: 90, end: 99 });
  assert.deepEqual(cache.parseRange('bytes=50-500', 100), { start: 50, end: 99 });
  assert.equal(cache.parseRange('bytes=100-', 100), 'invalid');
  assert.equal(cache.parseRange('bytes=-', 100), 'invalid');
  assert.equal(cache.parseRange('items=1-2', 100), 'invalid');
});

test('respond() serves 206 partial content from the cached file', async () => {
  const dir = tmp();
  cache.init(dir);
  const key = cache.keyFor('r/a.mp3', '5-1');
  const data = crypto.randomBytes(5000);
  fs.writeFileSync(path.join(dir, key), data);

  const full = cache.respond(new Request('app://pintland/cache/' + key), key);
  assert.equal(full.status, 200);
  assert.equal(full.headers.get('accept-ranges'), 'bytes');
  assert.deepEqual(Buffer.from(await full.arrayBuffer()), data);

  const part = cache.respond(new Request('app://pintland/cache/' + key,
    { headers: { Range: 'bytes=1000-1999' } }), key);
  assert.equal(part.status, 206);
  assert.equal(part.headers.get('content-range'), 'bytes 1000-1999/5000');
  assert.deepEqual(Buffer.from(await part.arrayBuffer()), data.subarray(1000, 2000));

  const bad = cache.respond(new Request('app://x', { headers: { Range: 'bytes=9000-' } }), key);
  assert.equal(bad.status, 416);
  assert.equal(cache.respond(new Request('app://x'), '../../etc/passwd').status, 404, 'traversal refused');
});

// ---- cache: downloads ---------------------------------------------------------

/** A media server that supports Range, can cut connections, and counts requests. */
function mediaServer(data, { cutFirstAt = 0 } = {}) {
  let requests = 0;
  let cut = cutFirstAt;
  const srv = http.createServer((req, res) => {
    requests++;
    const m = /bytes=(\d+)-/.exec(req.headers.range || '');
    const start = m ? Number(m[1]) : 0;
    const body = data.subarray(start);
    res.writeHead(m ? 206 : 200, {
      'Content-Length': body.length,
      ...(m ? { 'Content-Range': `bytes ${start}-${data.length - 1}/${data.length}` } : {}),
    });
    if (cut > 0) {
      // Drop the connection part-way: a player's Wi-Fi blip mid-download.
      res.write(body.subarray(0, cut));
      cut = 0;
      setTimeout(() => res.socket.destroy(), 20);
      return;
    }
    res.end(body);
  });
  return new Promise((resolve) => srv.listen(0, '127.0.0.1', () => resolve({
    url: `http://127.0.0.1:${srv.address().port}/media/x.mp3`,
    requests: () => requests,
    close: () => srv.close(),
  })));
}

test('ensure() downloads once, shares concurrent requests, and is then a cache hit', async () => {
  cache.init(tmp());
  const data = crypto.randomBytes(200_000);
  const s = await mediaServer(data);
  try {
    const t = { url: s.url, path: 'r/once.mp3', etag: '200000-1', bytes: data.length };
    const [a, b] = await Promise.all([cache.ensure(t, 'now'), cache.ensure(t, 'prefetch')]);
    assert.equal(a, b);
    assert.deepEqual(fs.readFileSync(a), data);
    assert.equal(s.requests(), 1, 'one download for two callers (1.2 fetched every track twice)');
    await cache.ensure(t, 'now');
    assert.equal(s.requests(), 1, 'second play is served from disk');
  } finally { s.close(); }
});

test('a download cut mid-way resumes with a Range request instead of starting over', async () => {
  cache.init(tmp());
  const data = crypto.randomBytes(300_000);
  const s = await mediaServer(data, { cutFirstAt: 120_000 });
  try {
    const file = await cache.ensure({ url: s.url, path: 'r/cut.mp3', etag: '300000-2', bytes: data.length });
    assert.deepEqual(fs.readFileSync(file), data, 'resumed bytes stitch together exactly');
    assert.equal(s.requests(), 2);
  } finally { s.close(); }
});

test('a 404 fails fast without retrying', async () => {
  cache.init(tmp());
  const srv = http.createServer((req, res) => { res.writeHead(404); res.end(); });
  await new Promise((r) => srv.listen(0, '127.0.0.1', r));
  try {
    await assert.rejects(cache.ensure({
      url: `http://127.0.0.1:${srv.address().port}/media/gone.mp3`, path: 'r/gone.mp3', etag: '1-1',
    }), /404/);
  } finally { srv.close(); }
});
