/* Decoder tests for the pairing code.
 *
 *   node --test test/
 *
 * The literal below is also asserted in the plugin's PairingCodeTest. The
 * plugin writes these codes and this app reads them, so a change to either side
 * that the other doesn't follow would break pairing for every player at once --
 * and would only surface on a real machine, which is the worst place to find it.
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';

const require = createRequire(import.meta.url);
const { decode, looksLikeCode } = require('../src/pairing-code.js');

const CANONICAL = 'pintland1:ws%3A%2F%2F203.0.113.10%3A8064%2Fctl:testtoken123:db6f63';

test('decodes a code produced by the Java implementation', () => {
  const p = decode(CANONICAL);
  assert.ok(p, 'the canonical code must decode');
  assert.equal(p.wsUrl, 'ws://203.0.113.10:8064/ctl');
  assert.equal(p.token, 'testtoken123');
});

test('rejects a truncated code rather than attempting a doomed connection', () => {
  for (let cut = 1; cut < 12; cut++) {
    assert.equal(decode(CANONICAL.slice(0, -cut)), null, `missing ${cut} chars`);
  }
});

test('rejects a tampered checksum', () => {
  const bad = CANONICAL.slice(0, -1) + (CANONICAL.endsWith('8') ? '9' : '8');
  assert.equal(decode(bad), null);
});

test('rejects malformed and legacy input', () => {
  for (const bad of [
    null, undefined, '', 'hello', 'pintland1:', 'pintland1:onlyone',
    'pintland://pair?token=abc',          // the v1.0 format
    'pintland1:http%3A%2F%2Fh%2Fctl:t:000000',  // non-websocket scheme
  ]) {
    assert.equal(decode(bad), null, `must reject ${String(bad)}`);
  }
});

test('tolerates whitespace from a copy-paste', () => {
  assert.ok(decode('  ' + CANONICAL + '\n'));
});

test('looksLikeCode is strict enough that clipboard polling never false-positives', () => {
  assert.ok(looksLikeCode(CANONICAL));
  assert.ok(!looksLikeCode('https://example.com'));
  assert.ok(!looksLikeCode('some notes I copied'));
  assert.ok(!looksLikeCode('x'.repeat(1000)));
  assert.ok(!looksLikeCode(null));
});
