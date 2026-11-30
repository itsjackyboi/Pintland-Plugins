'use strict';
/* Moving in from an older install.
 *
 * Each previous version kept its data in a folder named after its product name
 * ("Pintland Audio 1.2", "Pintland Audio 1.1"). 1.4 uses one stable folder,
 * "PintlandAudio", so future self-updates never move it again. On first launch
 * it takes over the newest older install's pairing, volume and downloaded
 * music, so a player upgrading from 1.2 does not have to re-link or re-download.
 */
const fs = require('node:fs');
const path = require('node:path');
const { execFile } = require('node:child_process');

const STABLE_DIR_NAME = 'PintlandAudio';
const LEGACY_DIR_NAMES = ['Pintland Audio 1.2', 'Pintland Audio 1.1'];

/** The userData directory 1.4+ uses, under the OS's app-data folder. */
function stableUserData(appData) {
  return path.join(appData, STABLE_DIR_NAME);
}

/**
 * Copy config and move the media cache from the newest legacy install, once.
 * Never throws: a failed migration just means a fresh start.
 *
 * @returns {string|null} the folder migrated from, or null
 */
function migrateLegacy(appData, userData) {
  try {
    if (fs.existsSync(path.join(userData, 'config.json'))) return null;   // already ours
    for (const name of LEGACY_DIR_NAMES) {
      const from = path.join(appData, name);
      const cfg = path.join(from, 'config.json');
      if (!fs.existsSync(cfg)) continue;
      fs.mkdirSync(userData, { recursive: true });
      const parsed = JSON.parse(fs.readFileSync(cfg, 'utf8').replace(/^\uFEFF/, ''));
      const keep = {
        token: parsed.token || null,
        relayUrl: parsed.relayUrl || null,
        volume: typeof parsed.volume === 'number' ? parsed.volume : 100,
        autoStartOptOut: parsed.autoStartOptOut === true,
        migratedFrom: name,
      };
      fs.writeFileSync(path.join(userData, 'config.json'), JSON.stringify(keep, null, 2));
      // Move, don't copy: the cache can be gigabytes. Same parent folder, so a
      // rename is instant. If it fails (in use, odd filesystem) we just
      // re-download over time.
      const media = path.join(from, 'media');
      const target = path.join(userData, 'media');
      if (fs.existsSync(media) && !fs.existsSync(target)) {
        try { fs.renameSync(media, target); } catch { /* re-download instead */ }
      }
      return name;
    }
  } catch (e) {
    console.error('[pintland] migration from an older install failed:', e.message);
  }
  return null;
}

/**
 * Windows: delete run-at-login entries that launch an OLDER Pintland Audio.
 * Electron names its entry "electron.app.Electron" for every version, so 1.4
 * enabling auto-start overwrites that one anyway; this catches entries under
 * other names pointing at "Pintland Audio 1.x.exe" files that no longer exist.
 */
function cleanLegacyWindowsAutostart(currentExe) {
  if (process.platform !== 'win32') return;
  const key = 'HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run';
  execFile('reg', ['query', key], { windowsHide: true }, (err, stdout) => {
    if (err || !stdout) return;
    for (const line of stdout.split(/\r?\n/)) {
      const m = /^\s{4}(.+?)\s{4}REG_\w+\s{4}(.*)$/.exec(line);
      if (!m) continue;
      const [, name, data] = m;
      const exe = /"?([^"]*Pintland Audio[^"\\]*\\[^"\\]*\.exe)"?/i.exec(data);
      if (!exe) continue;
      const target = exe[1];
      if (path.resolve(target).toLowerCase() === path.resolve(currentExe).toLowerCase()) continue;
      if (fs.existsSync(target)) continue;   // a different install that still exists: leave it
      execFile('reg', ['delete', key, '/v', name, '/f'], { windowsHide: true }, () => {
        console.log(`[pintland] removed stale startup entry "${name}" -> ${target}`);
      });
    }
  });
}

module.exports = { stableUserData, migrateLegacy, cleanLegacyWindowsAutostart, LEGACY_DIR_NAMES };
