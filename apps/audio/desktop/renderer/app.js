/* Pintland Audio — renderer (1.4).
 *
 * View state + render(), the websocket, and the wiring between server
 * messages and the audio engine:
 *
 *   master ─┬─ music layer   (player.js; play_region)
 *           ├─ ambient layer (player.js; layer_play/layer_stop)
 *           ├─ sfx           (sounds.js; play_sound channel "sfx")
 *           └─ voice         (sounds.js; play_sound channel "voice": ducks the
 *                             layers and shows a subtitle)
 *
 * This whole directory can be replaced by a signed self-update, so it may only
 * rely on window.pintland (preload.js), whose functions are never removed.
 * Anything it needs from a newer main process must be checked against
 * appInfo().mainCapabilities first.
 */
import { createLayer } from './player.js';
import { createSounds } from './sounds.js';
import { createSelfHostedSource } from './sources/self-hosted.js';
import { assertTrackSource } from './sources/track-source.js';
import { createPairing } from './pairing.js';
import { describeArea } from './regions.js';

const PROTOCOL_VERSION = 2;
const CAPABILITIES = ['shared-timeline', 'layers', 'sounds', 'voice', 'self-update', 'rtt', 'no-blip', 'place'];
const PING_MS = 15000;
const LIVENESS_MS = 45000;          // no frame for this long = dead socket
const CONNECT_TIMEOUT_MS = 10000;   // no handshake for this long = try again
const CLIENT_STATE_MS = 10000;
const RECONNECT_BASE_MS = 1000;
const RECONNECT_CAP_MS = 10000;
const UPDATE_IDLE_MS = 5 * 60 * 1000;

// ---- DOM -------------------------------------------------------------------
const $ = (id) => document.getElementById(id);
const unpairedEl = $('unpaired');
const pairedEl = $('paired');
const statusEl = $('status');
const statusDot = $('status-dot');
const npRegion = $('np-region');
const npExplain = $('np-explain');
const npCredits = $('np-credits');
const npReconnect = $('np-reconnect');
const npArtwork = $('np-artwork');
const npArtworkWrap = $('np-artwork-wrap');
const npArtFallback = $('np-artwork-fallback');
const npTitle = $('np-title');
const npSubtitle = $('np-subtitle');
const pasteInput = $('paste-input');
const pasteGo = $('paste-go');
const pasteErr = $('paste-err');
const diagCopy = $('diag-copy');
const volumeEl = $('volume');
const volumeValue = $('volume-value');
const clipboardNote = $('clipboard-note');

// ---- diagnostics log -------------------------------------------------------
const LOG_KEEP = 300;
const logLines = [];
function record(level, args) {
  const text = Array.prototype.map.call(args, (a) => {
    if (typeof a === 'string') return a;
    try { return JSON.stringify(a); } catch (e) { return String(a); }
  }).join(' ');
  logLines.push(new Date().toISOString().slice(11, 23) + ' [' + level + '] ' + text);
  if (logLines.length > LOG_KEEP) logLines.shift();
}
['log', 'warn', 'error'].forEach((level) => {
  const original = console[level].bind(console);
  console[level] = function () { record(level, arguments); original.apply(null, arguments); };
});
window.addEventListener('error', (e) => console.error('[pintland] uncaught: ' + (e.message || e)));
window.addEventListener('unhandledrejection', (e) => {
  console.error('[pintland] unhandled rejection: ' + (e.reason && e.reason.message || e.reason));
});

// ---- what the window says --------------------------------------------------
const view = {
  linked: false,
  socket: 'idle',        // idle | connecting | open | retrying | evicted
  host: null,
  serverName: null,
  region: null,
  hasAudio: false,
  awaitingPlayer: false,
  audio: 'idle',         // idle | starting | playing | skipping | failed
  outdated: false,
  downloadUrl: null,
};

/** Regions the player stands in, highest priority first (from `place` frames). */
let standingIn = [];

function render() {
  const area = describeArea(standingIn, view.region);
  setArtwork(area.artUrl);
  if (!view.linked) {
    npRegion.textContent = 'Not linked';
    setExplain('Link the app from the ♫ Pintland Audio message in Minecraft chat.');
    setStatus('Not linked', 'err');
    npReconnect.hidden = true;
    return;
  }
  if (view.outdated) {
    npRegion.textContent = 'Update needed';
    setExplain('This app is out of date and the server won\'t play to it. '
      + (view.downloadUrl ? 'Download the new version to carry on.' : 'Ask an admin for the new version.'));
    setStatus('Out of date', 'err');
    npReconnect.hidden = true;
    return;
  }
  if (view.socket === 'evicted') {
    npRegion.textContent = 'Paused';
    setExplain('Your account is playing in another window or on another machine. '
      + 'Reconnect here to take it back.');
    setStatus('Playing elsewhere', 'err');
    npReconnect.hidden = false;
    return;
  }
  if (view.socket === 'connecting' || view.socket === 'retrying') {
    // Music keeps playing through a reconnect; only say so if nothing plays.
    if (view.audio !== 'playing') {
      npRegion.textContent = 'Connecting…';
      setExplain(view.socket === 'retrying'
        ? 'Lost contact with the music server. Retrying automatically — this usually takes a few seconds.'
        : 'Contacting the music server…');
    }
    setStatus(view.socket === 'retrying' ? 'Reconnecting…' : 'Connecting…', 'err');
    npReconnect.hidden = true;
    return;
  }
  if (view.socket !== 'open') {
    npRegion.textContent = 'Offline';
    setExplain('Not connected to the music server.');
    setStatus('Offline', 'err');
    npReconnect.hidden = false;
    return;
  }

  npReconnect.hidden = true;
  setStatus('Connected to ' + (view.serverName || view.host || 'server'), 'ok');

  if (view.awaitingPlayer || view.region == null) {
    npRegion.textContent = 'Waiting for the server';
    setExplain('Connected. Join the Minecraft server and music will start on its own — '
      + 'you don\'t need to click anything.');
    return;
  }
  npRegion.textContent = area.name;
  if (!view.hasAudio) { setExplain('This area has no music.'); return; }
  if (view.audio === 'skipping') {
    setExplain('Sitting out a track that wouldn\'t load, so you stay in step with '
      + 'everyone else here. Retrying in a moment.');
    return;
  }
  if (view.audio === 'failed') {
    setExplain('Couldn\'t play this area\'s music. Check your connection to the server.');
    setStatus('Region audio unavailable', 'err');
    return;
  }
  if (view.audio === 'starting') { setExplain('Loading…'); return; }
  setExplain('');
}

function setExplain(text) { npExplain.textContent = text || ''; npExplain.hidden = !text; }
function setStatus(text, kind) { statusEl.textContent = text; statusDot.className = 'dot' + (kind ? ' ' + kind : ''); }
/**
 * Crossfade to a new picture: the old one stays as the frame's background while
 * the new one fades in over it. Nothing changes until the new image has loaded.
 */
let shownArt = null;
function setArtwork(url) {
  if (url === shownArt) return;
  const previous = shownArt;
  shownArt = url;
  const next = new Image();
  next.onload = () => {
    if (shownArt !== url) return;   // moved on again before this one loaded
    npArtworkWrap.style.backgroundImage = previous ? 'url("' + previous + '")' : '';
    npArtwork.classList.remove('shown');
    npArtwork.src = url;
    npArtwork.hidden = false;
    npArtFallback.hidden = true;
    requestAnimationFrame(() => requestAnimationFrame(() => npArtwork.classList.add('shown')));
  };
  next.src = url;
}
function setCredits(text) { npCredits.textContent = text || ''; npCredits.hidden = !text; }
function setSubtitle(line) {
  if (!line) { npSubtitle.hidden = true; npSubtitle.textContent = ''; return; }
  npSubtitle.textContent = (line.speaker ? line.speaker + ': ' : '') + (line.subtitle || '');
  npSubtitle.hidden = !npSubtitle.textContent;
}
function clearTrackInfo() { npTitle.textContent = ''; }

// ---- audio graph -----------------------------------------------------------

let config = { token: null, relayUrl: null };
let mediaBase = null;
let serverSettings = {};
let rttMs = 0;

const source = assertTrackSource(createSelfHostedSource({
  mediaBase: () => mediaBase,
  token: () => config.token,
}));

const ctx = new AudioContext({ latencyHint: 'playback' });
const master = ctx.createGain();
master.connect(ctx.destination);
const bus = (level) => { const g = ctx.createGain(); g.gain.value = level; g.connect(master); return g; };
const musicOut = bus(1);
const ambientOut = bus(1);
const sfxOut = bus(1);
const voiceOut = bus(1);

/**
 * Download (if needed) and return a playable LOCAL url. If the cache itself is
 * broken (disk full, permissions) fall back to streaming rather than going
 * silent -- but a 401/403/404 from the server is a real answer, not a cache
 * problem.
 */
async function localUrl(track, priority) {
  const url = await source.streamUrl(track);
  try {
    return await window.pintland.ensureMedia(
      { url, path: track.path, etag: track.etag || '', bytes: track.bytes }, priority);
  } catch (err) {
    const msg = String(err && err.message || err);
    if (/answered 40[134]/.test(msg) || priority === 'prefetch') throw err;
    console.warn('[pintland] cache unavailable (' + msg + '); streaming ' + track.path);
    return url;
  }
}
const evict = (track) => window.pintland.evictMedia({ path: track.path, etag: track.etag || '' });
const settings = () => serverSettings;

const music = createLayer({
  name: 'music', ctx, output: musicOut, localUrl, evict, settings,
  onState: (patch) => {
    Object.assign(view, patch);
    render();
    if (patch.audio === 'playing') { window.pintland.playbackStarted(); sendClientState(); }
  },
  onTrack: (track) => {
    npTitle.textContent = track ? track.title : '';
    sendClientState();
  },
});
const ambient = createLayer({ name: 'ambient', ctx, output: ambientOut, localUrl, evict, settings });
const sounds = createSounds({
  ctx, sfxOut, voiceOut, localUrl,
  duck: (factor, ms) => { music.duck(factor, ms); ambient.duck(factor, ms); },
  onSubtitle: setSubtitle,
});

let currentSeq = null;
let currentRegion = null;

let cacheInfo = '(not read yet)';
function refreshCacheInfo() {
  window.pintland.cacheStats().then((s) => {
    cacheInfo = s.files + ' files, ' + Math.round(s.bytes / (1024 * 1024)) + ' MB'
      + (s.downloading ? ', downloading ' + s.downloading + (s.queued ? ' (+' + s.queued + ' queued)' : '') : '');
  }).catch(() => { cacheInfo = '(unavailable)'; });
}
refreshCacheInfo();
setInterval(refreshCacheInfo, 60000);

// ---- local volume ----------------------------------------------------------
let persistVolumeTimer = null;
function applyVolume(pct, { persist }) {
  const v = Math.max(0, Math.min(100, Math.round(pct)));
  volumeEl.value = String(v);
  volumeValue.textContent = v + '%';
  const t = ctx.currentTime;
  master.gain.cancelScheduledValues(t);
  master.gain.setValueAtTime(master.gain.value, t);
  master.gain.linearRampToValueAtTime((v / 100) * (v / 100), t + 0.05);   // ramp: no click
  if (persist) {
    clearTimeout(persistVolumeTimer);
    persistVolumeTimer = setTimeout(() => window.pintland.setConfig({ volume: v }), 400);
  }
}
volumeEl.addEventListener('input', () => applyVolume(Number(volumeEl.value), { persist: true }));

/** serverNow arrived after roughly half a round trip; account for it. */
function correctedServerNow(serverNow) {
  return typeof serverNow === 'number' ? serverNow + rttMs / 2 : undefined;
}

function onPlayRegion(msg) {
  currentSeq = msg.seq;
  currentRegion = msg.region;
  view.region = msg.region;
  view.awaitingPlayer = false;
  view.hasAudio = !!(msg.source && Array.isArray(msg.source.tracks) && msg.source.tracks.length);
  setCredits(msg.credits || '');
  render();
  music.play({
    region: msg.region,
    spec: view.hasAudio ? msg.source : null,
    volume: msg.volume, fadeMs: msg.fadeMs, shuffle: msg.shuffle, loop: msg.loop,
    shared: msg.shared === true,
    serverNow: correctedServerNow(msg.serverNow),
    source,
  });
  sendAck(msg.seq, msg.region);
}

function onLayerPlay(msg) {
  if (msg.layer !== 'ambient') return;   // future layers: ignored until supported
  ambient.play({
    region: msg.region,
    spec: msg.source && Array.isArray(msg.source.tracks) && msg.source.tracks.length ? msg.source : null,
    volume: msg.volume, fadeMs: msg.fadeMs, shuffle: msg.shuffle, loop: msg.loop,
    shared: msg.shared === true,
    serverNow: correctedServerNow(msg.serverNow),
    source,
  });
}

// ---- websocket -------------------------------------------------------------
let socket = null;
let reconnectAttempt = 0;
let pingTimer = null;
let stateTimer = null;
let livenessTimer = null;
let reconnectTimer = null;
let connectTimer = null;
let lastRx = 0;
const unknownTypes = new Set();

function wsUrl() {
  return config.relayUrl.replace(/\/+$/, '') + '/ctl?token=' + encodeURIComponent(config.token)
    + '&v=' + encodeURIComponent(window.pintland.version || '0.0.0');
}

function send(obj) {
  if (socket && socket.readyState === WebSocket.OPEN) socket.send(JSON.stringify(obj));
}

function sendAck(seq, region) {
  send({ type: 'ack', seq, region, path: music.state().path });
}

function sendClientState() {
  const s = music.state();
  send({
    type: 'client_state',
    seq: currentSeq,
    region: currentRegion,
    audio: view.audio,
    path: s.path,
    etag: s.etag,
    title: s.title,
    positionSec: Number(s.positionSec.toFixed(1)),
    durationSec: Number(s.durationSec.toFixed(1)),
    gain: Number(s.gain.toFixed(3)),
    ctxState: s.ctxState,
    rttMs: Math.round(rttMs),
  });
}

function isOlder(a, b) {
  const pa = String(a || '0').split('.').map(Number);
  const pb = String(b || '0').split('.').map(Number);
  for (let i = 0; i < 3; i++) {
    const x = pa[i] || 0, y = pb[i] || 0;
    if (x !== y) return x < y;
  }
  return false;
}

function clearTimers() {
  clearInterval(pingTimer);
  clearInterval(stateTimer);
  clearInterval(livenessTimer);
  clearTimeout(reconnectTimer);
  clearTimeout(connectTimer);
}

function teardown() {
  clearTimers();
  if (socket) {
    socket.onopen = socket.onclose = socket.onerror = socket.onmessage = null;
    try { socket.close(); } catch (e) { /* ignore */ }
    socket = null;
  }
}

function scheduleReconnect(why) {
  view.socket = 'retrying';
  render();
  // Exponential with jitter, so a server restart is not met by every app at
  // the same instant.
  const base = Math.min(RECONNECT_CAP_MS, RECONNECT_BASE_MS * Math.pow(2, reconnectAttempt));
  const delay = Math.round(base * (0.7 + Math.random() * 0.6));
  reconnectAttempt = Math.min(reconnectAttempt + 1, 6);
  clearTimeout(reconnectTimer);
  reconnectTimer = setTimeout(() => connect(why), delay);
}

function connect(why) {
  teardown();
  if (!config.token || !config.relayUrl) return;
  console.log('[pintland] connecting (' + (why || 'unknown') + ')');
  if (view.socket !== 'retrying') view.socket = 'connecting';
  view.host = hostOf(config.relayUrl);
  render();
  try {
    socket = new WebSocket(wsUrl());
  } catch (e) {
    console.warn('[pintland] bad server address: ' + e.message);
    scheduleReconnect('backoff');
    return;
  }

  // A connection attempt into a black hole can hang for minutes, and the
  // liveness check below only starts once a socket is open.
  const opening = socket;
  connectTimer = setTimeout(() => {
    if (socket !== opening || socket.readyState !== WebSocket.CONNECTING) return;
    console.warn('[pintland] server did not answer within ' + CONNECT_TIMEOUT_MS / 1000 + 's; retrying');
    teardown();
    armOrphanGrace();
    scheduleReconnect('connect timeout');
  }, CONNECT_TIMEOUT_MS);

  socket.onopen = () => {
    clearTimeout(connectTimer);
    reconnectAttempt = 0;
    lastRx = Date.now();
    console.log('[pintland] socket open');
    view.socket = 'open';
    view.awaitingPlayer = view.region == null;
    render();
    send({
      type: 'client_hello',
      protocol: PROTOCOL_VERSION,
      clientVersion: window.pintland.version || '0.0.0',
      platform: navigator.platform,
      capabilities: CAPABILITIES,
    });
    const ping = () => send({ type: 'ping', t: Date.now() });
    ping();
    pingTimer = setInterval(ping, PING_MS);
    stateTimer = setInterval(sendClientState, CLIENT_STATE_MS);
    // A silently dropped connection (Wi-Fi blip, NAT timeout) can look open
    // for minutes. The server answers every ping, so a long silence means the
    // socket is dead: drop it and reconnect now.
    livenessTimer = setInterval(() => {
      if (Date.now() - lastRx > LIVENESS_MS) {
        console.warn('[pintland] no reply from the server for ' + Math.round(LIVENESS_MS / 1000)
          + 's; reconnecting');
        teardown();
        armOrphanGrace();
        scheduleReconnect('liveness');
      }
    }, 5000);
  };

  socket.onmessage = (ev) => {
    lastRx = Date.now();
    let msg;
    try { msg = JSON.parse(ev.data); } catch (e) { return; }
    try { handle(msg); } catch (e) { console.error('[pintland] handling ' + msg.type + ' failed: ' + e.message); }
  };

  socket.onclose = (ev) => {
    clearTimers();
    console.log('[pintland] socket closed: code=' + ev.code + ' reason=' + (ev.reason || '(none)'));
    // 4001: another app owns this account now. Reconnecting would start an
    // eviction war, so wait for the player's Reconnect.
    if (ev.code === 4001) { goIdle(); view.socket = 'evicted'; render(); return; }
    // 4002 protocol mismatch, 4003 revoked token: retrying cannot help.
    if (ev.code === 4002 || ev.code === 4003) {
      goIdle();
      view.socket = 'idle';
      view.outdated = ev.code === 4002;
      render();
      return;
    }
    // Anything else: keep the music playing and reconnect.
    armOrphanGrace();
    scheduleReconnect('backoff');
  };

  socket.onerror = () => { /* onclose follows and reconnects */ };
}

function handle(msg) {
  switch (msg.type) {
    case 'hello': {
      clearOrphanGrace();
      if (typeof msg.orphanGraceSec === 'number' && msg.orphanGraceSec >= 0) orphanGraceSec = msg.orphanGraceSec;
      view.serverName = msg.serverName || null;
      view.downloadUrl = msg.downloadUrl || null;
      mediaBase = msg.mediaBase || null;
      serverSettings = (msg.settings && typeof msg.settings === 'object') ? msg.settings : {};
      if (typeof serverSettings.cacheLimitMb === 'number') window.pintland.setCacheLimitMb(serverSettings.cacheLimitMb);
      const mine = window.pintland.version || '0.0.0';
      view.outdated = !!(msg.minClientVersion && isOlder(mine, msg.minClientVersion));
      if (view.outdated) {
        console.warn('[pintland] app ' + mine + ' is below the server minimum ' + msg.minClientVersion);
        goIdle();
      }
      console.log('[pintland] hello from ' + (msg.serverName || '?') + ' protocol=' + msg.protocol
        + (msg.pluginVersion ? ' plugin=' + msg.pluginVersion : ''));
      if (msg.update) offerUpdate(msg.update);
      render();
      break;
    }
    case 'play_region':
      if (!view.outdated) onPlayRegion(msg);
      break;
    case 'library_update':
      if (view.outdated) break;
      music.updateLibrary({ region: msg.region, spec: msg.source, applyAt: msg.applyAt });
      if (msg.credits) setCredits(msg.credits);
      break;
    case 'layer_play':
      if (!view.outdated) onLayerPlay(msg);
      break;
    case 'layer_stop':
      if (msg.layer === 'ambient') ambient.stop(typeof msg.fadeMs === 'number' ? msg.fadeMs : 1500);
      break;
    case 'play_sound':
      if (!view.outdated) sounds.play(msg, source);
      break;
    case 'stop_sound':
      if (msg.id) sounds.stop(msg.id); else sounds.stopAll();
      break;
    case 'stop':
      // A server restart is not "stop the music": keep playing through it, and
      // fade out only if the server is not back within the grace period.
      // (Every restart used to cut the music for its whole duration, even
      // though config.yml's orphan-grace-seconds promised otherwise.)
      if (msg.reason === 'server_stopping') {
        console.log('[pintland] server restarting; playing on for up to ' + orphanGraceSec + 's');
        armOrphanGrace();
        break;
      }
      clearOrphanGrace();
      standingIn = [];
      currentRegion = null;
      currentSeq = null;
      music.stop();
      ambient.stop();
      sounds.stopAll();
      clearTrackInfo();
      setCredits('');
      view.region = null;
      view.hasAudio = false;
      view.awaitingPlayer = true;
      console.log('[pintland] stop (' + (msg.reason || 'unspecified') + ')');
      render();
      break;
    case 'place':
      standingIn = Array.isArray(msg.regions) ? msg.regions.filter((r) => typeof r === 'string') : [];
      render();
      break;
    case 'awaiting_player':
      view.awaitingPlayer = true;
      render();
      break;
    case 'pong':
      if (typeof msg.t === 'number') {
        const sample = Date.now() - msg.t;
        if (sample >= 0 && sample < 10000) rttMs = rttMs === 0 ? sample : rttMs * 0.8 + sample * 0.2;
      }
      break;
    default:
      // Unknown frames are ignored, so a newer server can add features
      // without breaking this app. Logged once per type.
      if (!unknownTypes.has(msg.type)) {
        unknownTypes.add(msg.type);
        console.log('[pintland] ignoring unknown message type: ' + msg.type);
      }
  }
}

function hostOf(url) {
  try { return new URL(url).host; } catch (e) { return url; }
}

// ---- orphan grace ----------------------------------------------------------
// While the server is unreachable the last region keeps playing, for up to
// the server's orphanGraceSec (config.yml client.orphan-grace-seconds).
let orphanGraceSec = 45;
let orphanTimer = null;

function armOrphanGrace() {
  if (orphanTimer) return;
  orphanTimer = setTimeout(() => {
    orphanTimer = null;
    console.log('[pintland] server still unreachable after ' + orphanGraceSec + 's; fading out');
    goIdle();
    render();
  }, orphanGraceSec * 1000);
}

function clearOrphanGrace() {
  clearTimeout(orphanTimer);
  orphanTimer = null;
}

function goIdle() {
  standingIn = [];
  music.stop(300);
  ambient.stop(300);
  sounds.stopAll();
  currentRegion = null;
  currentSeq = null;
  clearTrackInfo();
  setCredits('');
  view.region = null;
  view.hasAudio = false;
  view.audio = 'idle';
}

// ---- self-update -----------------------------------------------------------
// The main process downloads and verifies; we only decide WHEN to switch:
// never while anything is playing.
let stagedUpdate = null;

function offerUpdate(desc) {
  // Update files sit behind the same per-player token as the music.
  const url = typeof desc.url === 'string' && config.token
    ? desc.url + (desc.url.includes('?') ? '&' : '?') + 'token=' + encodeURIComponent(config.token)
    : desc.url;
  window.pintland.offerUpdate(Object.assign({}, desc, { url })).then((r) => {
    if (r && r.ok && r.staged) { stagedUpdate = r.staged; tryApplyUpdate(); }
    else if (r && !r.ok && r.reason && r.reason !== 'not newer') console.log('[pintland] update not taken: ' + r.reason);
  }).catch((e) => console.warn('[pintland] update offer failed: ' + e.message));
}

function tryApplyUpdate() {
  if (!stagedUpdate) return;
  const quiet = !view.linked || view.socket === 'evicted'
    || (music.idleFor(UPDATE_IDLE_MS) && ambient.idleFor(UPDATE_IDLE_MS) && sounds.count() === 0);
  if (!quiet) return;
  console.log('[pintland] applying update ' + stagedUpdate);
  window.pintland.applyUpdate();
}
window.pintland.onUpdateStaged((v) => { stagedUpdate = v; tryApplyUpdate(); });
setInterval(tryApplyUpdate, 60000);

// ---- pairing ---------------------------------------------------------------

function applyConfig(cfg) {
  config = { token: (cfg && cfg.token) || null, relayUrl: (cfg && cfg.relayUrl) || null };
  applyVolume(cfg && typeof cfg.volume === 'number' ? cfg.volume : 100, { persist: false });
  const paired = !!(config.token && config.relayUrl);
  unpairedEl.hidden = paired;
  pairedEl.hidden = !paired;
  view.linked = paired;
  pairing.setVisible(!paired);
  if (paired) {
    connect('config');
  } else {
    teardown();
    goIdle();
    view.socket = 'idle';
    render();
  }
}

// ---- diagnostics -----------------------------------------------------------
let appInfo = {};
window.pintland.appInfo().then((i) => {
  appInfo = i || {};
  // Says which version is really running, self-updates included.
  if (appInfo.rendererVersion) document.title = 'Pintland Audio ' + appInfo.rendererVersion;
}).catch(() => {});

function diagnosticsText() {
  const socketState = socket ? ['CONNECTING', 'OPEN', 'CLOSING', 'CLOSED'][socket.readyState] : 'none';
  return [
    '--- Pintland Audio diagnostics ---',
    'time:            ' + new Date().toISOString(),
    'app version:     ' + (window.pintland.version || 'unknown')
      + ' (renderer ' + (appInfo.rendererVersion || '?') + (appInfo.staged ? ', update ' + appInfo.staged + ' staged' : '') + ')',
    'platform:        ' + navigator.platform + ' / ' + (window.pintland.platform || '?'),
    'linked:          ' + view.linked,
    'server:          ' + (view.serverName || '(unknown)') + ' @ ' + (view.host || '(none)'),
    'media base:      ' + (mediaBase || '(none)'),
    'socket:          ' + socketState + ' / view=' + view.socket + ' / rtt ' + Math.round(rttMs) + 'ms'
      + ' / last frame ' + (lastRx ? Math.round((Date.now() - lastRx) / 1000) + 's ago' : 'never'),
    'region:          ' + (view.region == null ? '(none received)' : view.region)
      + ' / standing in: ' + (standingIn.join(', ') || '(none reported)'),
    'seq:             ' + (currentSeq == null ? '(none)' : currentSeq),
    'audio state:     ' + view.audio + ' / sounds playing: ' + sounds.count(),
    'media cache:     ' + cacheInfo,
    music.describe(),
    ambient.describe(),
    '',
    '--- recent log ---',
  ].concat(logLines).join('\n');
}

diagCopy.addEventListener('click', () => {
  refreshCacheInfo();
  navigator.clipboard.writeText(diagnosticsText()).then(() => {
    const original = diagCopy.textContent;
    diagCopy.textContent = 'Copied';
    setTimeout(() => { diagCopy.textContent = original; }, 1600);
  }).catch((e) => console.warn('[pintland] clipboard write failed:', e && e.message));
});

npReconnect.addEventListener('click', () => {
  reconnectAttempt = 0;
  view.socket = 'connecting';
  view.outdated = false;
  connect('manual');
});

const pairing = createPairing({
  panel: unpairedEl,
  input: pasteInput,
  button: pasteGo,
  error: pasteErr,
  note: clipboardNote,
  onPaired: () => { /* main sends pintland:config, which drives applyConfig */ },
});

// ---- boot ------------------------------------------------------------------
render();
window.pintland.onConfig(applyConfig);
window.pintland.onReconnect(() => { reconnectAttempt = 0; connect('tray'); });
window.pintland.getConfig().then((cfg) => {
  applyConfig(cfg);
  // Tells the main process this renderer booted. A self-updated renderer that
  // never gets here is rolled back to the one the app shipped with.
  window.pintland.rendererReady();
});

if (new URLSearchParams(location.search).get('probe') === '1') {
  setInterval(() => {
    console.log('[probe] ' + music.describe());
    console.log('[probe-ambient] ' + ambient.describe());
  }, 250);
}
