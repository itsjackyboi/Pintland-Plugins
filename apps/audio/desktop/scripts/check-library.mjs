#!/usr/bin/env node
/* Offline audit of a music library, before it ever reaches the server.
 *
 *   node scripts/check-library.mjs "C:\\path\\to\\music"
 *
 * The plugin does its own checking at runtime, but finding out there that a
 * folder name can't be a region, or that a file isn't really an MP3, means
 * finding out via silence. This says so on your own machine in a second.
 */
import fs from 'node:fs';
import path from 'node:path';
import process from 'node:process';

const PLAYABLE = new Set(['mp3', 'ogg', 'opus', 'flac', 'wav', 'm4a', 'aac']);

/* WorldGuard region ids permit letters, digits and - _ , ' . # : -- notably NOT
 * spaces, and they are matched lowercase. A folder the server can never match
 * is the single most likely reason a region stays silent, and it is invisible
 * until someone stands there and hears nothing. */
const VALID_REGION_ID = /^[a-z0-9\-_,'.#:]+$/;

const RESET = '\x1b[0m';
const RED = '\x1b[31m';
const YELLOW = '\x1b[33m';
const GREEN = '\x1b[32m';
const DIM = '\x1b[2m';

let problems = 0;
let warnings = 0;

function fail(msg) { problems++; console.log(`${RED}  ERROR${RESET} ${msg}`); }
function warn(msg) { warnings++; console.log(`${YELLOW}  WARN ${RESET} ${msg}`); }
function ok(msg) { console.log(`${GREEN}  ok   ${RESET} ${msg}`); }

function extensionOf(name) {
  const dot = name.lastIndexOf('.');
  return dot < 0 ? '' : name.slice(dot + 1).toLowerCase();
}

function mib(bytes) {
  return (bytes / (1024 * 1024)).toFixed(1) + ' MB';
}

/**
 * Confirm the bytes match the extension. A file renamed rather than converted
 * plays on nothing, and the failure looks like a broken app rather than a
 * mislabelled file.
 */
function sniff(file, ext) {
  let fd;
  try {
    fd = fs.openSync(file, 'r');
    const buf = Buffer.alloc(12);
    fs.readSync(fd, buf, 0, 12, 0);

    if (ext === 'mp3') {
      // ID3v2 tag, or an MPEG frame sync.
      if (buf.slice(0, 3).toString('latin1') === 'ID3') return true;
      return buf[0] === 0xff && (buf[1] & 0xe0) === 0xe0;
    }
    if (ext === 'ogg' || ext === 'opus') return buf.slice(0, 4).toString('latin1') === 'OggS';
    if (ext === 'flac') return buf.slice(0, 4).toString('latin1') === 'fLaC';
    if (ext === 'wav') {
      return buf.slice(0, 4).toString('latin1') === 'RIFF'
        && buf.slice(8, 12).toString('latin1') === 'WAVE';
    }
    if (ext === 'm4a' || ext === 'aac') {
      if (buf.slice(4, 8).toString('latin1') === 'ftyp') return true;
      return buf[0] === 0xff && (buf[1] & 0xf0) === 0xf0;   // raw ADTS
    }
    return true;
  } catch {
    return true;   // unreadable is reported separately
  } finally {
    if (fd !== undefined) fs.closeSync(fd);
  }
}

function walk(dir) {
  const out = [];
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const p = path.join(dir, entry.name);
    if (entry.isDirectory()) out.push(...walk(p));
    else if (entry.isFile()) out.push(p);
  }
  return out;
}

const root = process.argv[2];
if (!root) {
  console.error('usage: node scripts/check-library.mjs <path to music folder>');
  process.exit(2);
}
if (!fs.existsSync(root) || !fs.statSync(root).isDirectory()) {
  console.error(`not a directory: ${root}`);
  process.exit(2);
}

console.log(`\nPintland Audio — library check\n${DIM}${path.resolve(root)}${RESET}\n`);

const regionDirs = fs.readdirSync(root, { withFileTypes: true })
  .filter((e) => e.isDirectory())
  .map((e) => e.name)
  .sort();

if (regionDirs.length === 0) {
  fail('no region folders here. Each folder is one WorldGuard region, e.g. music/barbastion/');
}

let grandTracks = 0;
let grandBytes = 0;

for (const dirName of regionDirs) {
  const dir = path.join(root, dirName);
  const asRegionId = dirName.toLowerCase();

  console.log(`${dirName}`);

  if (!VALID_REGION_ID.test(asRegionId)) {
    const suggestion = asRegionId.replace(/[^a-z0-9\-_,'.#:]+/g, '');
    fail(`"${dirName}" cannot be a WorldGuard region id`
      + (asRegionId.includes(' ') ? ' (contains a space)' : ' (contains an unusable character)')
      + `. This region will be SILENT. Rename the folder to match the region exactly`
      + (suggestion ? ` — perhaps "${suggestion}"` : ''));
  } else if (dirName !== asRegionId) {
    // Not fatal: the plugin lowercases before matching.
    console.log(`${DIM}         matched as "${asRegionId}"${RESET}`);
  }

  const files = walk(dir);
  let tracks = 0;
  let bytes = 0;
  let hasCredits = false;

  for (const file of files) {
    const name = path.basename(file);
    const rel = path.relative(dir, file).replace(/\\/g, '/');

    if (name.toLowerCase() === 'credits.md') { hasCredits = true; continue; }
    if (name.startsWith('.') || name.startsWith('~')
        || /\.(part|crdownload|tmp)$/i.test(name)) {
      warn(`${rel} — temporary file, will be skipped`);
      continue;
    }

    const ext = extensionOf(name);
    if (!PLAYABLE.has(ext)) {
      fail(`${rel} — ${ext ? `.${ext} cannot be played` : 'no file extension'}. Convert it to .mp3 or .ogg`);
      continue;
    }

    const size = fs.statSync(file).size;
    if (size === 0) {
      fail(`${rel} — empty file`);
      continue;
    }
    if (!sniff(file, ext)) {
      fail(`${rel} — the contents don't match .${ext}. Renaming a file does not convert it`);
      continue;
    }

    tracks++;
    bytes += size;
  }

  if (tracks === 0) {
    warn('no playable tracks — this region will be silent');
  } else {
    ok(`${tracks} track${tracks === 1 ? '' : 's'}, ${mib(bytes)}`);
  }
  if (tracks > 0 && !hasCredits) {
    warn('no CREDITS.md — add one naming each track\'s source and licence. '
      + 'CC-BY requires visible credit, and reconstructing it later from filenames is miserable');
  }

  grandTracks += tracks;
  grandBytes += bytes;
  console.log('');
}

console.log(`${grandTracks} tracks, ${mib(grandBytes)} across ${regionDirs.length} region folders`);
console.log(`${problems} error${problems === 1 ? '' : 's'}, ${warnings} warning${warnings === 1 ? '' : 's'}\n`);

if (problems > 0) {
  console.log(`${RED}Fix the errors above before copying this to the server.${RESET}\n`);
  process.exit(1);
}
