// The seam between "what should play here" and "where the bytes come from".
//
// v1.0 hardcoded SoundCloud URLs into the wire protocol, so replacing the audio
// backend meant rewriting the plugin, the relay and the renderer together. v1.1
// sends a source *descriptor* instead, and a TrackSource turns that into a list
// of playable tracks plus a URL per track. Swapping platforms is then one file.
//
// A TrackSource must implement:
//
//   id            string, e.g. 'self-hosted'
//   resolve(spec, signal) -> Promise<Track[]>    PLAYABLE tracks only
//   streamUrl(track, signal) -> Promise<string>
//
// A Track is:
//
//   { id, title, path, durationSec?, bytes?, etag? }
//
//   durationSec is optional and usually absent: the <audio> element reports the
//   real duration once metadata loads, so nothing server-side needs to parse
//   audio headers to fill it in.
//
// CONTRACT — resolve():
//   Return only tracks that are actually playable. Filtering belongs here, not
//   in the player. v1.0 leaked this the other way: the renderer carried a
//   53-entry blocklist, a stall watchdog and a retry budget because the source
//   could not answer "is this playable" and the player had to discover it by
//   trying. A source that cannot answer that question honestly is the wrong
//   source.
//
// CONTRACT — streamUrl():
//   Treat the returned URL as SHORT-LIVED. Resolve it at play time and never
//   cache it beyond a single play. Many music APIs hand out signed URLs with an
//   embedded timestamp; caching one produces a 403 minutes later that looks
//   exactly like a dead track. On a network-class media error the player calls
//   streamUrl() again before giving up on a track, so an expiring URL costs one
//   retry rather than a skip.
//
//   The self-hosted source returns stable URLs and is unaffected by this, but
//   the contract is written for the general case so a future source cannot
//   quietly violate an assumption the player is making.

/**
 * Minimal shape check, used at wiring time so a malformed source fails loudly
 * at startup rather than on the first region change.
 * @param {object} source
 * @returns {object} the same source
 */
export function assertTrackSource(source) {
  if (!source || typeof source !== 'object') {
    throw new TypeError('TrackSource: expected an object, got ' + typeof source);
  }
  for (const method of ['resolve', 'streamUrl']) {
    if (typeof source[method] !== 'function') {
      throw new TypeError('TrackSource "' + (source.id || '?') + '" is missing ' + method + '()');
    }
  }
  if (typeof source.id !== 'string' || source.id === '') {
    throw new TypeError('TrackSource is missing a non-empty id');
  }
  return source;
}
