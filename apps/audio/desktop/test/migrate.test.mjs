// Upgrading from 1.2 must keep the player's link, volume and music cache.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { createRequire } from 'node:module';

const require = createRequire(import.meta.url);
const migrate = require('../src/migrate.js');

function appData() {
  return fs.mkdtempSync(path.join(os.tmpdir(), 'pintland-appdata-'));
}

test('takes pairing, volume and the music cache from a 1.2 install', () => {
  const root = appData();
  const old = path.join(root, 'Pintland Audio 1.2');
  fs.mkdirSync(path.join(old, 'media'), { recursive: true });
  // A BOM, as a Windows editor would leave.
  fs.writeFileSync(path.join(old, 'config.json'),
    '﻿' + JSON.stringify({ token: 'tok', relayUrl: 'ws://x:8064/ctl', volume: 40, junk: 1 }));
  fs.writeFileSync(path.join(old, 'media', 'abc.mp3'), 'audio');

  const target = migrate.stableUserData(root);
  assert.equal(migrate.migrateLegacy(root, target), 'Pintland Audio 1.2');
  const cfg = JSON.parse(fs.readFileSync(path.join(target, 'config.json'), 'utf8'));
  assert.equal(cfg.token, 'tok');
  assert.equal(cfg.relayUrl, 'ws://x:8064/ctl');
  assert.equal(cfg.volume, 40);
  assert.equal(cfg.junk, undefined, 'only known keys are carried over');
  assert.equal(fs.readFileSync(path.join(target, 'media', 'abc.mp3'), 'utf8'), 'audio', 'cache moved, not lost');
  assert.equal(fs.existsSync(path.join(old, 'media')), false, 'moved rather than copied');
});

test('prefers 1.2 over 1.1, and runs only once', () => {
  const root = appData();
  for (const [name, tok] of [['Pintland Audio 1.1', 'old'], ['Pintland Audio 1.2', 'new']]) {
    fs.mkdirSync(path.join(root, name), { recursive: true });
    fs.writeFileSync(path.join(root, name, 'config.json'), JSON.stringify({ token: tok, relayUrl: 'ws://h/ctl' }));
  }
  const target = migrate.stableUserData(root);
  migrate.migrateLegacy(root, target);
  assert.equal(JSON.parse(fs.readFileSync(path.join(target, 'config.json'), 'utf8')).token, 'new');
  fs.writeFileSync(path.join(target, 'config.json'), JSON.stringify({ token: 'relinked' }));
  assert.equal(migrate.migrateLegacy(root, target), null, 'never overwrites a 1.4 config');
  assert.equal(JSON.parse(fs.readFileSync(path.join(target, 'config.json'), 'utf8')).token, 'relinked');
});

test('a fresh machine with nothing to migrate is fine', () => {
  const root = appData();
  assert.equal(migrate.migrateLegacy(root, migrate.stableUserData(root)), null);
});

test('a corrupt legacy config does not throw', () => {
  const root = appData();
  fs.mkdirSync(path.join(root, 'Pintland Audio 1.2'), { recursive: true });
  fs.writeFileSync(path.join(root, 'Pintland Audio 1.2', 'config.json'), '{not json');
  assert.equal(migrate.migrateLegacy(root, migrate.stableUserData(root)), null);
});
