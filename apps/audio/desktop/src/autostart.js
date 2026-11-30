'use strict';
/* Run-on-login, per platform.
 *
 * `app.setLoginItemSettings` is Windows/macOS only. On Linux it silently does
 * nothing -- no error, no warning -- so a single implementation would appear to
 * work and simply never run at login. Two of six players are on Linux, so this
 * is behind a shim from the start rather than discovered at Stage 6.
 *
 * Same interface either way: isEnabled() / enable() / disable().
 */
const { app } = require('electron');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');

const DESKTOP_FILE = 'pintland-audio.desktop';

function linuxAutostartPath() {
  const base = process.env.XDG_CONFIG_HOME || path.join(os.homedir(), '.config');
  return path.join(base, 'autostart', DESKTOP_FILE);
}

/**
 * The command a .desktop entry should run. Packaged builds get an AppImage or
 * an installed binary; `npm start` gets electron plus the project path, which
 * would otherwise produce an entry that launches a bare Electron welcome window.
 */
function linuxExec() {
  const appImage = process.env.APPIMAGE;
  if (appImage) return `"${appImage}" --hidden`;
  if (process.defaultApp && process.argv.length >= 2) {
    return `"${process.execPath}" "${path.resolve(process.argv[1])}" --hidden`;
  }
  return `"${process.execPath}" --hidden`;
}

function linuxDesktopEntry() {
  return [
    '[Desktop Entry]',
    'Type=Application',
    'Name=Pintland Audio',
    'Comment=Plays your Minecraft region music',
    `Exec=${linuxExec()}`,
    'Terminal=false',
    // GNOME honours this specifically; without it some sessions skip the entry.
    'X-GNOME-Autostart-enabled=true',
    'NoDisplay=false',
    '',
  ].join('\n');
}

function isEnabled() {
  try {
    if (process.platform === 'linux') {
      // Must launch THIS install. 1.2 wrote the same file name pointing at its
      // own binary (or an AppImage the player has since deleted); existence
      // alone would leave that stale entry in place after upgrading to 1.4.
      const file = linuxAutostartPath();
      if (!fs.existsSync(file)) return false;
      return fs.readFileSync(file, 'utf8').includes(`Exec=${linuxExec()}`);
    }
    // Same args as enable(), or Windows reports the --hidden entry as "off"
    // and every launch rewrites it.
    return app.getLoginItemSettings({ args: ['--hidden'] }).openAtLogin === true;
  } catch (e) {
    console.error('[pintland] could not read run-on-startup state:', e.message);
    return false;
  }
}

function enable() {
  try {
    if (process.platform === 'linux') {
      const file = linuxAutostartPath();
      fs.mkdirSync(path.dirname(file), { recursive: true });
      fs.writeFileSync(file, linuxDesktopEntry(), { mode: 0o644 });
    } else {
      // --hidden so booting the PC doesn't throw a window up; the window
      // reveals itself later, when audio actually starts.
      app.setLoginItemSettings({ openAtLogin: true, args: ['--hidden'] });
    }
    console.log('[pintland] run-on-startup enabled');
    return true;
  } catch (e) {
    console.error('[pintland] could not enable run-on-startup:', e.message);
    return false;
  }
}

function disable() {
  try {
    if (process.platform === 'linux') {
      fs.rmSync(linuxAutostartPath(), { force: true });
    } else {
      app.setLoginItemSettings({ openAtLogin: false, args: ['--hidden'] });
    }
    console.log('[pintland] run-on-startup disabled');
    return true;
  } catch (e) {
    console.error('[pintland] could not disable run-on-startup:', e.message);
    return false;
  }
}

module.exports = { isEnabled, enable, disable, linuxAutostartPath };
