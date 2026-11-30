'use strict';
/* Signed self-updates of the renderer (player engine + interface).
 *
 * Why: getting players to install a new app is hard, so 1.4 is built to be the
 * last install. Nearly all behaviour lives in renderer/ (audio engine,
 * protocol, UI); this module lets the server deliver a new renderer that the
 * app verifies and switches to. The main process (this file, the cache, the
 * protocol handler) is deliberately small and generic so it rarely needs to
 * change -- and can't be changed this way.
 *
 * Trust: an update is accepted only if its Ed25519 signature verifies against
 * the PUBLIC key below. The private key never leaves the owner's PC; the game
 * server only relays signed files, so a compromised server cannot run code on
 * players' machines. Versions only ever go up, so an old (validly signed)
 * bundle cannot be replayed to downgrade anyone.
 *
 * Safety net: a new renderer must report ready within READY_TIMEOUT_MS of
 * loading. If it doesn't (crash, syntax error, bad logic at boot), the app
 * marks that version bad, falls back to the renderer it shipped with, and never
 * tries that version again.
 *
 * Bundle format (one JSON file, signed as a whole via its sha256):
 *   { "format": 1, "version": "1.4.1", "requires": ["ensure-media", ...],
 *     "files": { "app.js": "<base64>", "sub/x.js": "<base64>", ... } }
 * Signed message: "pintland-update:1\n<version>\n<sha256 hex>"
 */
const electron = require('electron');
// Under `node --test` require('electron') is only a path; fall back so the
// verification logic can be tested without launching the app.
const app = electron && electron.app
  ? electron.app
  : { getVersion: () => process.env.PINTLAND_TEST_APP_VERSION || '1.4.0' };
const doFetch = electron && electron.net
  ? (url, opts) => electron.net.fetch(url, opts)
  : (url, opts) => fetch(url, opts);
const fs = require('node:fs');
const fsp = require('node:fs/promises');
const path = require('node:path');
const crypto = require('node:crypto');

const PUBLIC_KEY_PEM = `-----BEGIN PUBLIC KEY-----
MCowBQYDK2VwAyEAll00Z/+QfVP7urbeLy9x96tlCwIyQvPq9nMFtgM3RKg=
-----END PUBLIC KEY-----`;

/**
 * What this main process provides. A bundle lists what it needs in `requires`;
 * if anything is missing here the bundle is skipped rather than loaded into a
 * main process that cannot support it.
 */
const MAIN_CAPABILITIES = Object.freeze([
  'app-protocol', 'cache-range', 'ensure-media', 'evict-media', 'cache-stats',
  'self-update', 'app-info', 'open-external', 'clipboard-pairing', 'tray',
  'autostart', 'playback-started', 'config',
]);

const READY_TIMEOUT_MS = 30000;
const MAX_BUNDLE_BYTES = 16 * 1024 * 1024;
const SAFE_PATH = /^(?!.*\.\.)(?!\/)[A-Za-z0-9_\-./]{1,200}$/;
const VERSION_RE = /^\d+\.\d+\.\d+$/;

let root = null;           // userData/updates
let builtInDir = null;     // the renderer shipped in the app
let state = { active: null, staged: null, bad: [] };
let readyTimer = null;
let downloading = null;    // version currently being fetched
let onStagedCallback = null;

function isNewer(a, b) {
  const pa = String(a).split('.').map(Number);
  const pb = String(b).split('.').map(Number);
  for (let i = 0; i < 3; i++) {
    if ((pa[i] || 0) !== (pb[i] || 0)) return (pa[i] || 0) > (pb[i] || 0);
  }
  return false;
}

function statePath() {
  return path.join(root, 'state.json');
}

function saveState() {
  try {
    fs.mkdirSync(root, { recursive: true });
    fs.writeFileSync(statePath(), JSON.stringify(state, null, 2));
  } catch (e) {
    console.error('[pintland] could not save update state:', e.message);
  }
}

function init(userData, shippedRendererDir) {
  root = path.join(userData, 'updates');
  builtInDir = shippedRendererDir;
  try {
    const s = JSON.parse(fs.readFileSync(statePath(), 'utf8'));
    state = {
      active: VERSION_RE.test(s.active || '') ? s.active : null,
      staged: VERSION_RE.test(s.staged || '') ? s.staged : null,
      bad: Array.isArray(s.bad) ? s.bad.filter((v) => VERSION_RE.test(v)) : [],
    };
  } catch {
    state = { active: null, staged: null, bad: [] };
  }
  // Promote a staged update at launch. It is only kept if it reports ready.
  if (state.staged && !state.bad.includes(state.staged) && isNewer(state.staged, app.getVersion())) {
    state.active = state.staged;
  }
  state.staged = null;
  // An active update older than (or equal to) this build is obsolete: a new
  // installer shipped a newer renderer than the update.
  if (state.active && !isNewer(state.active, app.getVersion())) state.active = null;
  if (state.active && !fs.existsSync(path.join(root, state.active, 'index.html'))) state.active = null;
  saveState();
}

/** Directory the app:// origin serves the renderer from. */
function rendererDir() {
  return state.active ? path.join(root, state.active) : builtInDir;
}

function rendererVersion() {
  return state.active || app.getVersion();
}

/**
 * Call after loading the renderer. If an update is active and the renderer
 * does not call markReady() in time, `fallback` runs (reload the shipped one).
 */
function armReadyCheck(fallback) {
  clearTimeout(readyTimer);
  if (!state.active) return;
  const v = state.active;
  readyTimer = setTimeout(() => {
    console.error(`[pintland] renderer ${v} never reported ready; reverting to the built-in ${app.getVersion()}`);
    markBad(v);
    fallback();
  }, READY_TIMEOUT_MS);
}

function markReady() {
  clearTimeout(readyTimer);
  readyTimer = null;
}

function markBad(version) {
  if (!state.bad.includes(version)) state.bad.push(version);
  if (state.active === version) state.active = null;
  if (state.staged === version) state.staged = null;
  saveState();
}

/** The renderer saw an update offered in the server's hello. */
async function offer(desc) {
  if (!desc || typeof desc !== 'object') return { ok: false, reason: 'no update' };
  const { version, url, sha256, signature } = desc;
  if (!VERSION_RE.test(version || '') || typeof url !== 'string' || !/^https?:\/\//.test(url)
      || !/^[0-9a-f]{64}$/.test(sha256 || '') || typeof signature !== 'string') {
    return { ok: false, reason: 'malformed offer' };
  }
  if (!isNewer(version, rendererVersion())) return { ok: false, reason: 'not newer' };
  if (state.bad.includes(version)) return { ok: false, reason: 'previously failed' };
  if (state.staged === version) return { ok: true, staged: version };
  if (downloading === version) return { ok: true, reason: 'downloading' };
  downloading = version;
  try {
    // Verify the signature on the METADATA first: nothing unsigned is even
    // downloaded in full.
    const message = Buffer.from(`pintland-update:1\n${version}\n${sha256}`);
    const okSig = crypto.verify(null, message, crypto.createPublicKey(PUBLIC_KEY_PEM),
      Buffer.from(signature, 'base64'));
    if (!okSig) throw new Error('bad signature');

    const res = await doFetch(url, { cache: 'no-store' });
    if (!res.ok) throw new Error(`download failed: ${res.status}`);
    const buf = Buffer.from(await res.arrayBuffer());
    if (buf.length > MAX_BUNDLE_BYTES) throw new Error('bundle too large');
    const actual = crypto.createHash('sha256').update(buf).digest('hex');
    if (actual !== sha256) throw new Error('checksum mismatch');

    const bundle = JSON.parse(buf.toString('utf8'));
    if (bundle.format !== 1 || bundle.version !== version || !bundle.files
        || typeof bundle.files !== 'object') {
      throw new Error('bundle contents do not match its signature');
    }
    const missing = (bundle.requires || []).filter((c) => !MAIN_CAPABILITIES.includes(c));
    if (missing.length) {
      // Not "bad": a future installer may provide these. Just not for us.
      return { ok: false, reason: 'needs a newer app install: ' + missing.join(', ') };
    }
    if (!Object.prototype.hasOwnProperty.call(bundle.files, 'index.html')) {
      throw new Error('bundle has no index.html');
    }

    // Write to a temp dir, then rename: a half-written renderer never loads.
    const dest = path.join(root, version);
    const tmp = dest + '.tmp';
    await fsp.rm(tmp, { recursive: true, force: true });
    for (const [rel, b64] of Object.entries(bundle.files)) {
      if (!SAFE_PATH.test(rel) || typeof b64 !== 'string') throw new Error('unsafe path in bundle: ' + rel);
      const file = path.join(tmp, rel);
      if (!file.startsWith(tmp + path.sep)) throw new Error('unsafe path in bundle: ' + rel);
      await fsp.mkdir(path.dirname(file), { recursive: true });
      await fsp.writeFile(file, Buffer.from(b64, 'base64'));
    }
    await fsp.rm(dest, { recursive: true, force: true });
    await fsp.rename(tmp, dest);

    state.staged = version;
    saveState();
    console.log(`[pintland] update ${version} verified and staged`);
    if (onStagedCallback) onStagedCallback(version);
    return { ok: true, staged: version };
  } catch (e) {
    console.error(`[pintland] update ${version} rejected: ${e.message}`);
    // Signature or checksum failures are permanent for this version.
    if (/signature|checksum|contents|unsafe|index\.html/.test(e.message)) markBad(version);
    return { ok: false, reason: e.message };
  } finally {
    downloading = null;
  }
}

/**
 * Switch to the staged update now (the renderer asks when nothing is playing).
 * @returns true if the caller should reload the window.
 */
function applyStaged() {
  if (!state.staged || state.bad.includes(state.staged)) return false;
  state.active = state.staged;
  state.staged = null;
  saveState();
  return true;
}

function onStaged(cb) {
  onStagedCallback = cb;
}

function info() {
  return {
    appVersion: app.getVersion(),
    rendererVersion: rendererVersion(),
    staged: state.staged,
    bad: state.bad.slice(),
    mainCapabilities: MAIN_CAPABILITIES.slice(),
  };
}

module.exports = {
  init, rendererDir, rendererVersion, armReadyCheck, markReady, markBad,
  offer, applyStaged, onStaged, info, isNewer, MAIN_CAPABILITIES, PUBLIC_KEY_PEM,
};
