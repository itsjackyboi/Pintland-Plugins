'use strict';
/* Decoder for the pairing code the plugin puts on the clipboard.
 *
 *   pintland1:<percent-encoded ws url>:<token>:<checksum6>
 *
 * Must stay byte-compatible with plugin/src/main/java/gg/pintland/audio/PairingCode.java.
 *
 * Lives in the main process, and the renderer's paste box forwards raw text here
 * rather than parsing its own copy -- one implementation, so the two cannot
 * drift into disagreeing about what a valid code is.
 */
const crypto = require('node:crypto');

const PREFIX = 'pintland1:';

function checksum(encUrl, token) {
  return crypto.createHash('sha256')
    .update(`${encUrl}:${token}`)
    .digest('hex')
    .slice(0, 6);
}

/**
 * @returns {{wsUrl: string, token: string} | null} null for anything malformed,
 *   truncated, or checksum-invalid. Callers report that as "that code looks
 *   incomplete" rather than attempting a connection that would fail as a
 *   timeout eight seconds later.
 */
function decode(raw) {
  if (typeof raw !== 'string') return null;
  const s = raw.trim();
  if (!s.startsWith(PREFIX)) return null;

  const rest = s.slice(PREFIX.length);
  // Split from the right: token and checksum never contain ':', but the encoded
  // URL might not have been encoded by us.
  const lastColon = rest.lastIndexOf(':');
  if (lastColon < 0) return null;
  const prevColon = rest.lastIndexOf(':', lastColon - 1);
  if (prevColon < 0) return null;

  const encUrl = rest.slice(0, prevColon);
  const token = rest.slice(prevColon + 1, lastColon);
  const sum = rest.slice(lastColon + 1);

  if (!encUrl || !token || sum.length !== 6) return null;
  if (sum !== checksum(encUrl, token)) return null;

  let wsUrl;
  try {
    wsUrl = decodeURIComponent(encUrl);
  } catch {
    return null;
  }
  if (!wsUrl.startsWith('ws://') && !wsUrl.startsWith('wss://')) return null;

  // Reject anything that isn't a parseable URL, so a malformed host can never
  // reach the WebSocket constructor.
  try {
    // eslint-disable-next-line no-new
    new URL(wsUrl);
  } catch {
    return null;
  }
  return { wsUrl, token };
}

/** Strict enough that clipboard polling never matches unrelated content. */
function looksLikeCode(text) {
  return typeof text === 'string'
    && text.length < 600
    && text.trimStart().startsWith(PREFIX);
}

module.exports = { decode, looksLikeCode, PREFIX };
