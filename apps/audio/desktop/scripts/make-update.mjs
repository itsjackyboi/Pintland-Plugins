#!/usr/bin/env node
/* Build and sign a self-update for Pintland Audio 1.4+ apps.
 *
 *   node scripts/make-update.mjs --version 1.4.1
 *
 * Packs renderer/ into one bundle, signs it with the PRIVATE key in
 * ../signing/, and writes two files to ../dist-out/app-update/:
 *
 *   pintland-update-<version>.bundle   the renderer files
 *   update.json                        version, file name, sha256, signature
 *
 * Copy BOTH into plugins/PintlandAudio/app-update/ on the server and run
 * /pa reload. Apps pick it up on their next connect, verify the signature
 * against the public key they shipped with, and switch over the next time
 * nothing is playing.
 *
 * The version must be higher than every app's current renderer, or apps
 * ignore it. Never upload the private key anywhere.
 */
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const DESKTOP = path.resolve(HERE, '..');
const PROJECT = path.resolve(DESKTOP, '..');

function arg(name, fallback) {
  const i = process.argv.indexOf('--' + name);
  return i > 0 && process.argv[i + 1] ? process.argv[i + 1] : fallback;
}

const version = arg('version');
const keyPath = arg('key', path.join(PROJECT, 'signing', 'pintland-update-private.pem'));
const rendererDir = arg('renderer', path.join(DESKTOP, 'renderer'));
const outDir = arg('out', path.join(PROJECT, 'dist-out', 'app-update'));
// Main-process capabilities this renderer needs (see src/updater.js).
const requires = (arg('requires', '') || '').split(',').map((s) => s.trim()).filter(Boolean);

if (!/^\d+\.\d+\.\d+$/.test(version || '')) {
  console.error('usage: node scripts/make-update.mjs --version X.Y.Z [--requires cap1,cap2]');
  process.exit(2);
}
const appVersion = JSON.parse(fs.readFileSync(path.join(DESKTOP, 'package.json'), 'utf8')).version;
const newer = (a, b) => {
  const pa = a.split('.').map(Number), pb = b.split('.').map(Number);
  for (let i = 0; i < 3; i++) if (pa[i] !== pb[i]) return pa[i] > pb[i];
  return false;
};
if (!newer(version, appVersion)) {
  console.error(`--version ${version} must be higher than the app's own version ${appVersion}`);
  process.exit(2);
}
if (!fs.existsSync(keyPath)) {
  console.error('signing key not found: ' + keyPath);
  process.exit(2);
}

function walk(dir, base = dir, out = {}) {
  for (const name of fs.readdirSync(dir).sort()) {
    const full = path.join(dir, name);
    const rel = path.relative(base, full).split(path.sep).join('/');
    if (fs.statSync(full).isDirectory()) walk(full, base, out);
    else out[rel] = fs.readFileSync(full).toString('base64');
  }
  return out;
}

const files = walk(rendererDir);
if (!files['index.html']) {
  console.error('renderer has no index.html: ' + rendererDir);
  process.exit(2);
}
const bundle = Buffer.from(JSON.stringify({ format: 1, version, requires, files }));
const sha256 = crypto.createHash('sha256').update(bundle).digest('hex');
const privateKey = crypto.createPrivateKey(fs.readFileSync(keyPath));
const signature = crypto.sign(null, Buffer.from(`pintland-update:1\n${version}\n${sha256}`), privateKey)
  .toString('base64');

fs.mkdirSync(outDir, { recursive: true });
const file = `pintland-update-${version}.bundle`;
fs.writeFileSync(path.join(outDir, file), bundle);
fs.writeFileSync(path.join(outDir, 'update.json'),
  JSON.stringify({ version, file, sha256, signature }, null, 2) + '\n');

console.log(`signed update ${version}: ${Object.keys(files).length} files, ${bundle.length} bytes`);
console.log(`  ${path.join(outDir, file)}`);
console.log(`  ${path.join(outDir, 'update.json')}`);
console.log('Copy both into plugins/PintlandAudio/app-update/ and run /pa reload.');
