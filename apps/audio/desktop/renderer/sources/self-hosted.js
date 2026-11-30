// TrackSource backed by the Minecraft server's own media endpoint.
//
// The plugin indexes plugins/PintlandAudio/music/<region>/ and sends the whole
// track list inside the region command, so resolve() has no network call to
// make -- the work is validating the payload and turning relative paths into
// URLs. That is the point: the server already knows exactly what exists, so
// there is nothing for the client to discover, probe or blocklist.
//
// This module is imported by BOTH the renderer and scripts/check-library.mjs,
// so it must stay free of document / window / Audio references.

/** Extensions Chromium can decode. Kept in sync with MediaLibrary on the plugin side. */
const PLAYABLE_EXT = new Set(['mp3', 'ogg', 'opus', 'flac', 'wav', 'm4a', 'aac']);

/**
 * Turn "barbastion/kevin-macleod/long-watch.mp3" into "Long Watch".
 * Filenames are the only title metadata a dropped-in file is guaranteed to
 * have, and reading ID3 tags client-side would mean downloading each file just
 * to name it. A tidy filename is the cheapest possible metadata.
 */
function titleFromPath(path) {
  const base = path.split('/').pop() || path;
  const stem = base
    .replace(/\.[^.]+$/, '')
    // Left on the files by the site they were downloaded from.
    .replace(/[\s_-]*spotdown\.org$/i, '');
  return stem
    .replace(/[_-]+/g, ' ')
    .replace(/\s+/g, ' ')
    .trim()
    .replace(/\b\w/g, (c) => c.toUpperCase());
}

function extensionOf(path) {
  const m = /\.([^.\/]+)$/.exec(path);
  return m ? m[1].toLowerCase() : '';
}

/**
 * @param {object} opts
 * @param {() => string} opts.mediaBase  current media base URL, read lazily so a
 *   reconnect that moves mediaBase takes effect without rebuilding the source.
 * @param {() => string} opts.token      current pairing token, read lazily for
 *   the same reason.
 */
export function createSelfHostedSource({ mediaBase, token }) {
  if (typeof mediaBase !== 'function' || typeof token !== 'function') {
    throw new TypeError('createSelfHostedSource: mediaBase and token must be getter functions');
  }

  return {
    id: 'self-hosted',

    /**
     * @param {{kind: string, tracks: Array<{path: string, etag?: string, bytes?: number}>}} spec
     * @returns {Promise<Array<object>>}
     */
    async resolve(spec) {
      if (!spec || spec.kind !== 'self-hosted' || !Array.isArray(spec.tracks)) {
        throw new TypeError('self-hosted source: unrecognised source spec');
      }

      const out = [];
      for (const t of spec.tracks) {
        if (!t || typeof t.path !== 'string' || t.path === '') continue;

        // Defence in depth. The plugin already refuses to index these, but this
        // list is also fed to a URL builder, and a path that escapes the media
        // root is the one input worth rejecting twice.
        if (t.path.includes('..') || t.path.startsWith('/') || t.path.includes('\\')) {
          console.warn('[pintland] skipping suspicious media path:', t.path);
          continue;
        }
        if (!PLAYABLE_EXT.has(extensionOf(t.path))) {
          console.warn('[pintland] skipping undecodable extension:', t.path);
          continue;
        }

        out.push({
          id: t.path,
          path: t.path,
          title: titleFromPath(t.path),
          etag: typeof t.etag === 'string' ? t.etag : null,
          bytes: typeof t.bytes === 'number' ? t.bytes : null,
          // Sent only once the server has learned it. Without it for every
          // track in the region there is no shared timeline.
          durationMs: typeof t.durationMs === 'number' ? t.durationMs : 0,
        });
      }
      return out;
    },

    /**
     * The server URL for a track. Stable: no signing, no expiry. The token is a
     * query param because media requests cannot carry an Authorization header.
     * The 1.4 app does not stream from it: the main process downloads it once
     * into the cache and the player plays the local copy.
     */
    async streamUrl(track) {
      const base = String(mediaBase() || '').replace(/\/+$/, '');
      if (!base) throw new Error('self-hosted source: no mediaBase yet');
      const tok = token();
      if (!tok) throw new Error('self-hosted source: not paired');
      const path = track.path.split('/').map(encodeURIComponent).join('/');
      return base + '/' + path + '?token=' + encodeURIComponent(tok);
    },
  };
}

// Exported for check-library.mjs and unit tests.
export { titleFromPath, extensionOf, PLAYABLE_EXT };
