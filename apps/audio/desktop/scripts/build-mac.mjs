#!/usr/bin/env node
/* Package the macOS builds (Apple Silicon + Intel) from Windows or Linux.
 *
 *   node scripts/build-mac.mjs
 *
 * electron-builder refuses to build for macOS anywhere but a Mac, so this uses
 * @electron/packager (which can), trims Chromium's UI locales, and leaves
 * signing to a second step: Apple Silicon will not run an unsigned app at all,
 * so the bundles are ad-hoc signed afterwards with rcodesign (see
 * scripts/sign-mac.sh, run in a Linux container). That is exactly how the 1.2
 * Mac builds were made: same bundle id (gg.pintland.audio12), ad-hoc signature.
 *
 * Output: dist/mac/Pintland Audio-darwin-{arm64,x64}/Pintland Audio.app
 */
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { packager } from '@electron/packager';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const DESKTOP = path.resolve(HERE, '..');
const pkg = JSON.parse(fs.readFileSync(path.join(DESKTOP, 'package.json'), 'utf8'));
const electronVersion = JSON.parse(fs.readFileSync(
  path.join(DESKTOP, 'node_modules', 'electron', 'package.json'), 'utf8')).version;

const out = path.join(DESKTOP, 'dist', 'mac');
fs.rmSync(out, { recursive: true, force: true });

for (const arch of ['arm64', 'x64']) {
  const [appDir] = await packager({
    dir: DESKTOP,
    out,
    name: 'Pintland Audio',
    executableName: 'Pintland Audio',
    platform: 'darwin',
    arch,
    electronVersion,
    appBundleId: 'gg.pintland.audio12',
    helperBundleId: 'gg.pintland.audio12.helper',
    appVersion: pkg.version,
    buildVersion: pkg.version,
    appCategoryType: 'public.app-category.music',
    icon: path.join(DESKTOP, 'build', 'icon.icns'),
    asar: true,
    prune: true,
    overwrite: true,
    // Only what the app needs at runtime.
    ignore: [/^\/(dist|test|scripts|\.dev-userdata|node_modules\/\.cache)(\/|$)/, /\.map$/],
    extendInfo: { LSMinimumSystemVersion: '12.0', NSHighResolutionCapable: true },
  });

  // Trim Chromium's UI locales (Electron Framework + app Resources).
  const frameworkRes = path.join(appDir, 'Pintland Audio.app', 'Contents', 'Frameworks',
    'Electron Framework.framework', 'Versions', 'A', 'Resources');
  let removed = 0;
  for (const dir of [frameworkRes, path.join(appDir, 'Pintland Audio.app', 'Contents', 'Resources')]) {
    if (!fs.existsSync(dir)) continue;
    for (const name of fs.readdirSync(dir)) {
      if (name.endsWith('.lproj') && name !== 'en.lproj' && name !== 'Base.lproj') {
        fs.rmSync(path.join(dir, name), { recursive: true, force: true });
        removed++;
      }
    }
  }
  console.log(`${arch}: ${appDir} (removed ${removed} locale folders)`);
}
console.log('Next: ad-hoc sign with scripts/sign-mac.sh (Apple Silicon refuses unsigned apps).');
