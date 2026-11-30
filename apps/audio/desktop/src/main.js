/* Pintland Audio — Electron main process (1.4).
 *
 * Kept small and generic ON PURPOSE. 1.4 is meant to be the last install
 * players ever run: the renderer (audio engine, protocol, interface) can be
 * replaced by a signed self-update (updater.js), but this file cannot. So it
 * only does what a renderer cannot do for itself -- window, tray, auto-start,
 * pairing via the clipboard, the on-disk media cache, and verifying updates --
 * and exposes each as a narrow, stable IPC call (preload.js) that future
 * renderers can rely on.
 */
'use strict';

const { app, BrowserWindow, Tray, Menu, dialog, shell, ipcMain, nativeImage,
        protocol, net, clipboard } = require('electron');
const fs = require('node:fs');
const path = require('node:path');
const { pathToFileURL } = require('node:url');
const migrate = require('./migrate');

// ---- identity & data folder (must run before anything reads userData) --------
// 1.0-1.2 kept data in a folder named after the product ("Pintland Audio 1.2"),
// so every version started from scratch. 1.4 settles on one stable folder and
// moves the newest older install's pairing and music cache into it.
const LEGACY_FROM = (() => {
  if (app.commandLine.hasSwitch('user-data-dir')) return null;   // dev profiles
  const stable = migrate.stableUserData(app.getPath('appData'));
  app.setPath('userData', stable);
  return migrate.migrateLegacy(app.getPath('appData'), stable);
})();

const autostart = require('./autostart');
const pairingCode = require('./pairing-code');
const mediaCache = require('./media-cache');
const updater = require('./updater');

const BUILT_IN_RENDERER = path.join(__dirname, '..', 'renderer');
const CONFIG_PATH = path.join(app.getPath('userData'), 'config.json');

process.env.PINTLAND_VERSION = app.getVersion();

// ---- lightweight by default ---------------------------------------------------
// The window is a small static panel; GPU compositing buys nothing and costs a
// GPU process plus video memory on every player's machine.
app.disableHardwareAcceleration();
// Must be set before ready: audio starts without a click, and a hidden window
// is never deprioritised.
app.commandLine.appendSwitch('autoplay-policy', 'no-user-gesture-required');
app.commandLine.appendSwitch('disable-renderer-backgrounding');

let win = null;
let tray = null;
let quitting = false;

// ---- config -----------------------------------------------------------------

function readConfig() {
  try {
    // Strip a UTF-8 BOM: hand-edited files on Windows often have one.
    return JSON.parse(fs.readFileSync(CONFIG_PATH, 'utf8').replace(/^﻿/, ''));
  } catch {
    return {};
  }
}

function writeConfig(patch) {
  const next = { ...readConfig(), ...patch };
  try {
    fs.mkdirSync(path.dirname(CONFIG_PATH), { recursive: true });
    fs.writeFileSync(CONFIG_PATH, JSON.stringify(next, null, 2));
  } catch (e) {
    console.error('[pintland] could not persist config:', e.message);
  }
  return next;
}

// ---- app:// origin ------------------------------------------------------------
// The renderer and cached audio share one origin, so the CSP stays at
// media-src 'self' and no file:// access is ever needed.

const APP_SCHEME = 'app';
const APP_ORIGIN = `${APP_SCHEME}://pintland`;

protocol.registerSchemesAsPrivileged([
  {
    scheme: APP_SCHEME,
    // stream: true is what lets <audio> seek within an app:// source. 1.2 left
    // it off AND ignored Range headers, which is why joining a shared region
    // late (a seek) failed on cached tracks.
    privileges: { standard: true, secure: true, supportFetchAPI: true, stream: true },
  },
]);

function registerAppProtocol() {
  protocol.handle(APP_SCHEME, async (request) => {
    const url = new URL(request.url);
    const rel = decodeURIComponent(url.pathname);

    if (rel.startsWith('/cache/')) {
      return mediaCache.respond(request, rel.slice('/cache/'.length));
    }

    const dir = updater.rendererDir();
    const file = path.join(dir, rel === '/' ? 'index.html' : rel);
    if (file !== dir && !file.startsWith(dir + path.sep)) {
      return new Response('forbidden', { status: 403 });
    }
    try {
      const res = await net.fetch(pathToFileURL(file).toString());
      // Never cache renderer files: the same app://pintland/app.js URL can be
      // backed by the built-in renderer or by an update, and a cached copy
      // survived a rollback in testing -- reloading the broken update again.
      const headers = new Headers(res.headers);
      headers.set('Cache-Control', 'no-store');
      return new Response(res.body, { status: res.status, headers });
    } catch {
      return new Response('not found', { status: 404 });
    }
  });
}

// ---- pairing (clipboard code) -----------------------------------------------

let clipboardTimer = null;
let lastSeenClipboard = null;

/** Watch the clipboard ONLY while the pairing screen is visible. */
function startClipboardWatch() {
  if (clipboardTimer) return;
  lastSeenClipboard = null;
  clipboardTimer = setInterval(() => {
    let text;
    try { text = clipboard.readText(); } catch { return; }
    if (!pairingCode.looksLikeCode(text)) return;
    if (text === lastSeenClipboard) return;
    lastSeenClipboard = text;
    applyPairingCode(text, 'clipboard');
  }, 500);
}

function stopClipboardWatch() {
  clearInterval(clipboardTimer);
  clipboardTimer = null;
}

async function applyPairingCode(raw, source) {
  const parsed = pairingCode.decode(raw);
  if (!parsed) {
    return {
      ok: false,
      error: pairingCode.looksLikeCode(raw)
        ? 'That code looks incomplete — copy the whole thing and try again.'
        : 'That doesn\'t look like a Pintland link code.',
    };
  }
  const existing = readConfig();
  if (existing.token !== parsed.token || existing.relayUrl !== parsed.wsUrl) {
    // A clipboard string is ambient: name the host and let the player refuse.
    const { response } = await dialog.showMessageBox(win, {
      type: 'question',
      buttons: ['Connect', 'Cancel'],
      defaultId: 0,
      cancelId: 1,
      title: 'Link this app to your Minecraft account?',
      message: `Connect to ${new URL(parsed.wsUrl).host}?`,
      detail: 'This links the app to the Minecraft account that produced the code, '
        + 'so the server can play your region music.',
    });
    if (response !== 0) return { ok: false, error: null };
  }
  writeConfig({ token: parsed.token, relayUrl: parsed.wsUrl });
  ensureAutoStart();
  stopClipboardWatch();
  console.log(`[pintland] paired via ${source} with ${new URL(parsed.wsUrl).host}`);
  showWindow();
  refreshTray();
  sendToRenderer('pintland:config', publicConfig(readConfig()));
  return { ok: true };
}

/** Paired apps start with the machine unless the player opted out. Self-repairing. */
function ensureAutoStart() {
  // A dev run must never register the development Electron as a startup app.
  if (!app.isPackaged) return;
  const cfg = readConfig();
  if (!cfg.token || !cfg.relayUrl) return;
  if (cfg.autoStartOptOut) return;
  if (autostart.isEnabled()) return;
  autostart.enable();
}

function sendToRenderer(channel, payload) {
  if (!win) return;
  const wc = win.webContents;
  if (wc.isLoading()) {
    wc.once('did-finish-load', () => wc.send(channel, payload));
    return;
  }
  wc.send(channel, payload);
}

// ---- window & tray ----------------------------------------------------------

function showWindow() {
  if (!win) return;
  if (win.isMinimized()) win.restore();
  win.show();
  win.focus();
}

function loadRenderer() {
  if (!win) return;
  const go = () => {
    if (!win) return;
    win.loadURL(`${APP_ORIGIN}/index.html`
      + (process.env.PINTLAND_DEV_PROBE === '1' ? '?probe=1' : ''));
    // An updated renderer that never says "ready" is replaced by the built-in one.
    updater.armReadyCheck(() => loadRenderer());
  };
  // Belt and braces with the no-store header: drop anything cached from the
  // previous renderer before loading a different one.
  win.webContents.session.clearCache().then(go, go);
}

function createWindow() {
  win = new BrowserWindow({
    width: 460,
    height: 640,
    minWidth: 380,
    minHeight: 480,
    show: false,
    backgroundColor: '#12151f',
    autoHideMenuBar: true,
    icon: path.join(__dirname, '..', 'build', process.platform === 'win32' ? 'icon.ico' : 'icon.png'),
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
      webSecurity: true,
      spellcheck: false,
      // The window lives hidden in the tray most of the time. Throttled timers
      // there would delay track changes and drift correction.
      backgroundThrottling: false,
    },
  });

  loadRenderer();
  const startHidden = process.argv.includes('--hidden');
  win.once('ready-to-show', () => { if (!startHidden) win.show(); });

  // Renderer logs on stdout, for players who run the app from a terminal.
  // One parameter only: Electron warns when a listener declares the old
  // positional (level, message, ...) arguments.
  win.webContents.on('console-message', (e) => {
    console.log(`[renderer:${e.level}] ${e.message}`);
  });
  win.webContents.on('did-fail-load', (_e, code, desc, _url, isMainFrame) => {
    if (isMainFrame) console.error(`[pintland] renderer failed to load: ${desc} (${code})`);
  });
  // OS-level check that the window really emits sound: separates a broken
  // audio graph from an output-device problem in a player's log.
  win.webContents.on('audio-state-changed', (e) => {
    console.log(`[pintland] audio ${e.audible ? 'PLAYING' : 'silent'}`);
  });
  win.webContents.on('render-process-gone', (_e, details) => {
    console.error(`[pintland] renderer process gone: ${details.reason}`);
    if (!quitting && win) setTimeout(() => win && loadRenderer(), 1000);
  });

  win.on('close', (e) => {
    if (quitting) return;
    e.preventDefault();
    if (tray) win.hide();
    else win.minimize();
  });

  win.webContents.setWindowOpenHandler(({ url }) => {
    if (/^https?:\/\//.test(url)) shell.openExternal(url);
    return { action: 'deny' };
  });
  win.webContents.on('will-navigate', (e, url) => {
    if (!url.startsWith(APP_ORIGIN)) e.preventDefault();
  });
}

function buildTrayMenu() {
  const cfg = readConfig();
  return Menu.buildFromTemplate([
    { label: cfg.token ? `Linked to ${cfg.relayUrl ? new URL(cfg.relayUrl).host : 'server'}` : 'Not linked yet', enabled: false },
    { type: 'separator' },
    { label: 'Show', click: showWindow },
    { label: 'Reconnect', click: () => win && win.webContents.send('pintland:reconnect') },
    {
      label: 'Run on startup',
      type: 'checkbox',
      checked: autostart.isEnabled(),
      click: (item) => {
        if (item.checked) autostart.enable();
        else autostart.disable();
        writeConfig({ autoStartOptOut: !item.checked });
      },
    },
    { type: 'separator' },
    {
      label: 'Unlink this account',
      click: () => {
        writeConfig({ token: null, relayUrl: null });
        sendToRenderer('pintland:config', { token: null, relayUrl: null });
        refreshTray();
      },
    },
    { label: 'Quit', click: () => { quitting = true; app.quit(); } },
  ]);
}

function refreshTray() {
  if (tray) tray.setContextMenu(buildTrayMenu());
}

function createTray() {
  try {
    const img = nativeImage.createFromPath(path.join(__dirname, '..', 'build', 'tray.png'));
    if (img.isEmpty()) throw new Error('tray icon image is empty or missing');
    tray = new Tray(img);
    tray.setToolTip(`Pintland Audio ${updater.rendererVersion()}`);
    tray.on('click', showWindow);
    refreshTray();
  } catch (e) {
    tray = null;
    console.error('[pintland] no tray icon (' + e.message
      + '); closing the window will minimise instead of hiding');
  }
}

// ---- single instance & boot ---------------------------------------------------

if (!app.requestSingleInstanceLock()) {
  app.quit();
} else {
  app.on('second-instance', showWindow);

  app.whenReady().then(() => {
    console.log(`[pintland] app v${app.getVersion()} (electron ${process.versions.electron})`);
    console.log(`[pintland] userData: ${app.getPath('userData')}`);
    if (LEGACY_FROM) console.log(`[pintland] moved pairing and music cache in from "${LEGACY_FROM}"`);

    if (process.env.PINTLAND_DEBUG_NET === '1') {
      const { session } = require('electron');
      session.defaultSession.webRequest.onCompleted({ urls: ['*://*/media/*'] }, (d) =>
        console.log(`[net] ${d.statusCode} ${d.method} ${d.url.slice(0, 150)}`));
    }

    updater.init(app.getPath('userData'), BUILT_IN_RENDERER);
    updater.onStaged((v) => sendToRenderer('pintland:updateStaged', v));
    console.log(`[pintland] renderer v${updater.rendererVersion()}`);
    registerAppProtocol();
    mediaCache.init();
    createWindow();
    createTray();
    ensureAutoStart();
    // Only a real install touches the machine's startup entries: never a dev
    // run (`npm start`) or a test profile (--user-data-dir).
    if (app.isPackaged && !app.commandLine.hasSwitch('user-data-dir')) {
      migrate.cleanLegacyWindowsAutostart(process.execPath);
    }
  });

  app.on('window-all-closed', () => { /* lives in the tray */ });
  app.on('activate', showWindow);   // macOS Dock click re-shows the hidden window
  app.on('before-quit', () => { quitting = true; });
}

// ---- renderer IPC -----------------------------------------------------------
// Every call here is part of the contract future (self-updated) renderers rely
// on. Add new ones freely; never change or remove an existing one. Each has a
// matching entry in updater.MAIN_CAPABILITIES.

const publicConfig = (c) => ({
  token: c.token || null,
  relayUrl: c.relayUrl || null,
  volume: typeof c.volume === 'number' ? c.volume : 100,
});

ipcMain.handle('pintland:getConfig', () => publicConfig(readConfig()));

ipcMain.handle('pintland:setConfig', (_e, patch) => {
  // Only the keys the renderer owns. The token is set by pairing, not here.
  const allowed = {};
  if (patch && typeof patch.volume === 'number') allowed.volume = Math.max(0, Math.min(100, patch.volume));
  const next = writeConfig(allowed);
  refreshTray();
  return publicConfig(next);
});

ipcMain.on('pintland:openExternal', (_e, url) => {
  if (typeof url === 'string' && /^https?:\/\//.test(url)) shell.openExternal(url);
});

ipcMain.on('pintland:startClipboardWatch', startClipboardWatch);
ipcMain.on('pintland:stopClipboardWatch', stopClipboardWatch);
ipcMain.handle('pintland:submitPairingCode', (_e, raw) => applyPairingCode(raw, 'paste box'));

/**
 * Download a track if needed and return a same-origin URL for the local file.
 * Only http(s) URLs: the renderer must not be able to point the cache at
 * anything else on the machine.
 */
ipcMain.handle('pintland:ensureMedia', async (_e, track, priority) => {
  if (!track || typeof track.url !== 'string' || !/^https?:\/\//.test(track.url)) {
    throw new Error('ensureMedia: http(s) url required');
  }
  await mediaCache.ensure({
    url: track.url,
    path: String(track.path || ''),
    etag: String(track.etag || ''),
    bytes: typeof track.bytes === 'number' ? track.bytes : undefined,
  }, priority === 'prefetch' ? 'prefetch' : 'now');
  return `${APP_ORIGIN}/cache/${mediaCache.keyFor(String(track.path), String(track.etag))}`;
});

ipcMain.handle('pintland:evictMedia', (_e, track) =>
  mediaCache.evict(String(track && track.path || ''), String(track && track.etag || '')));

ipcMain.handle('pintland:cacheStats', () => mediaCache.stats());

ipcMain.on('pintland:setCacheLimitMb', (_e, mb) => mediaCache.setLimitMb(Number(mb)));

ipcMain.handle('pintland:appInfo', () => ({ ...updater.info(), platform: process.platform }));

ipcMain.handle('pintland:offerUpdate', (_e, desc) => updater.offer(desc));

ipcMain.on('pintland:rendererReady', () => updater.markReady());

/** The renderer calls this only when nothing is playing. */
ipcMain.handle('pintland:applyUpdate', () => {
  if (!updater.applyStaged()) return false;
  console.log(`[pintland] switching to renderer v${updater.rendererVersion()}`);
  setImmediate(() => win && loadRenderer());
  return true;
});

// Reveal a --hidden window the first time audio actually plays, without
// stealing focus from a fullscreen game.
let shownForPlayback = false;
ipcMain.on('pintland:playbackStarted', () => {
  if (shownForPlayback || !win) return;
  shownForPlayback = true;
  if (!win.isVisible()) win.showInactive();
});
