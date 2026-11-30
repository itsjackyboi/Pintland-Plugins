// Self-update verification: the security-critical path, tested end to end
// with a real signed bundle served over HTTP.
import { test, before, after } from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import crypto from 'node:crypto';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';

const require = createRequire(import.meta.url);
const HERE = path.dirname(fileURLToPath(import.meta.url));
const PRIVATE_KEY = path.resolve(HERE, '..', '..', 'signing', 'pintland-update-private.pem');
const haveKey = fs.existsSync(PRIVATE_KEY);
const updater = require('../src/updater.js');

let server;
let base;
const served = new Map();

before(async () => {
  server = http.createServer((req, res) => {
    const body = served.get(req.url);
    if (!body) { res.writeHead(404); res.end(); return; }
    res.writeHead(200, { 'Content-Length': body.length });
    res.end(body);
  });
  await new Promise((r) => server.listen(0, '127.0.0.1', r));
  base = `http://127.0.0.1:${server.address().port}`;
});
after(() => server.close());

function makeBundle(version, files, { key = PRIVATE_KEY, requires = [] } = {}) {
  const enc = {};
  for (const [k, v] of Object.entries(files)) enc[k] = Buffer.from(v).toString('base64');
  const bundle = Buffer.from(JSON.stringify({ format: 1, version, requires, files: enc }));
  const sha256 = crypto.createHash('sha256').update(bundle).digest('hex');
  const sk = typeof key === 'string' ? crypto.createPrivateKey(fs.readFileSync(key)) : key;
  const signature = crypto.sign(null, Buffer.from(`pintland-update:1\n${version}\n${sha256}`), sk).toString('base64');
  const urlPath = `/media/~app/pintland-update-${version}-${Math.random().toString(36).slice(2)}.bundle`;
  served.set(urlPath, bundle);
  return { version, url: base + urlPath, sha256, signature, bundle };
}

function freshInit() {
  const userData = fs.mkdtempSync(path.join(os.tmpdir(), 'pintland-upd-'));
  const builtIn = fs.mkdtempSync(path.join(os.tmpdir(), 'pintland-builtin-'));
  fs.writeFileSync(path.join(builtIn, 'index.html'), 'built-in');
  updater.init(userData, builtIn);
  return { userData, builtIn };
}

test('a correctly signed newer bundle is verified, staged, and becomes the renderer', { skip: !haveKey && 'no private key' }, async () => {
  const { userData, builtIn } = freshInit();
  const d = makeBundle('1.4.5', { 'index.html': '<h1>new</h1>', 'js/app.js': 'x=1' });
  const r = await updater.offer(d);
  assert.deepEqual(r, { ok: true, staged: '1.4.5' });
  assert.equal(updater.rendererDir(), builtIn, 'not live until applied');
  assert.equal(updater.applyStaged(), true);
  assert.equal(updater.rendererDir(), path.join(userData, 'updates', '1.4.5'));
  assert.equal(fs.readFileSync(path.join(updater.rendererDir(), 'js', 'app.js'), 'utf8'), 'x=1');
  // And it survives a restart.
  updater.init(userData, builtIn);
  assert.equal(updater.rendererVersion(), '1.4.5');
});

test('a bundle signed with any other key is refused and remembered as bad', async () => {
  freshInit();
  const { privateKey } = crypto.generateKeyPairSync('ed25519');
  const d = makeBundle('1.4.6', { 'index.html': 'evil' }, { key: privateKey });
  const r = await updater.offer(d);
  assert.equal(r.ok, false);
  assert.match(r.reason, /signature/);
  assert.ok(updater.info().bad.includes('1.4.6'));
});

test('a tampered bundle fails its checksum even with a valid signature', { skip: !haveKey && 'no private key' }, async () => {
  freshInit();
  const d = makeBundle('1.4.7', { 'index.html': 'good' });
  // Swap the (base64) index.html for different content, as an attacker on the
  // server would: the signed metadata no longer matches the bytes.
  const parsed = JSON.parse(d.bundle.toString());
  parsed.files['index.html'] = Buffer.from('evil').toString('base64');
  const evil = Buffer.from(JSON.stringify(parsed));
  assert.notDeepEqual(evil, d.bundle);
  served.set(new URL(d.url).pathname, evil);
  const r = await updater.offer(d);
  assert.equal(r.ok, false);
  assert.match(r.reason, /checksum/);
});

test('no downgrades: an older or equal version is ignored', { skip: !haveKey && 'no private key' }, async () => {
  freshInit();
  const r = await updater.offer(makeBundle('1.4.0', { 'index.html': 'old' }));
  assert.deepEqual(r, { ok: false, reason: 'not newer' });
});

test('path traversal inside a signed bundle is refused', { skip: !haveKey && 'no private key' }, async () => {
  const { userData } = freshInit();
  const r = await updater.offer(makeBundle('1.4.8', { 'index.html': 'x', '../escape.js': 'boom' }));
  assert.equal(r.ok, false);
  assert.match(r.reason, /unsafe/);
  assert.equal(fs.existsSync(path.join(userData, 'escape.js')), false);
});

test('a bundle needing main-process features this install lacks is skipped, not marked bad', { skip: !haveKey && 'no private key' }, async () => {
  freshInit();
  const r = await updater.offer(makeBundle('1.4.9', { 'index.html': 'x' }, { requires: ['teleporter'] }));
  assert.equal(r.ok, false);
  assert.match(r.reason, /newer app install/);
  assert.ok(!updater.info().bad.includes('1.4.9'));
});

test('a renderer that never reports ready is rolled back to the built-in one', { skip: !haveKey && 'no private key' }, async () => {
  const { builtIn } = freshInit();
  await updater.offer(makeBundle('1.5.1', { 'index.html': 'broken' }));
  updater.applyStaged();
  updater.markBad('1.5.1');   // what armReadyCheck's timeout does
  assert.equal(updater.rendererDir(), builtIn);
  const again = await updater.offer(makeBundle('1.5.1', { 'index.html': 'broken' }));
  assert.deepEqual(again, { ok: false, reason: 'previously failed' });
});
