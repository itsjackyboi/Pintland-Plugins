// One-shot sounds and voice lines (NPC dialogue).
//
// A sound is fetched into the local cache like any track, then played once on
// its own element. A voice line additionally ducks the music/ambient layers
// while it plays and shows its speaker and subtitle; a new voice line replaces
// one still playing, because overlapping dialogue is never what anyone wants.

const MAX_SFX = 6;
const DUCK_RAMP_MS = 300;

/**
 * @param {object} o
 * @param {AudioContext} o.ctx
 * @param {AudioNode} o.sfxOut
 * @param {AudioNode} o.voiceOut
 * @param {(track, priority) => Promise<string>} o.localUrl
 * @param {(factor: number, ms: number) => void} o.duck   duck the layers
 * @param {(line: {speaker, subtitle}|null) => void} o.onSubtitle
 */
export function createSounds(o) {
  const playing = new Map();   // id -> { el, node, gain, channel }
  let voiceId = null;

  function release(id) {
    const s = playing.get(id);
    if (!s) return;
    playing.delete(id);
    try { s.el.pause(); } catch (_) {}
    try { s.node.disconnect(); s.gain.disconnect(); } catch (_) {}
    s.el.removeAttribute('src');
    if (id === voiceId) {
      voiceId = null;
      o.duck(1, DUCK_RAMP_MS);
      o.onSubtitle(null);
    }
  }

  async function play(msg, source) {
    const channel = msg.channel === 'voice' ? 'voice' : 'sfx';
    if (channel === 'sfx' && playing.size >= MAX_SFX) return;
    let tracks;
    try {
      tracks = await source.resolve({ kind: 'self-hosted', tracks: [msg] });
    } catch (_) { return; }
    const track = tracks[0];
    if (!track) return;

    let url;
    try {
      url = await o.localUrl(track, 'now');
    } catch (err) {
      console.warn('[pintland] sound ' + msg.path + ' failed to load: ' + err.message);
      return;
    }

    if (channel === 'voice' && voiceId) release(voiceId);
    const id = String(msg.id || Math.random().toString(36).slice(2));
    const el = new Audio();
    el.crossOrigin = 'anonymous';   // see player.js: streaming fallback needs CORS
    el.src = url;
    const node = o.ctx.createMediaElementSource(el);
    const gain = o.ctx.createGain();
    const v = Math.max(0, Math.min(100, typeof msg.volume === 'number' ? msg.volume : 100)) / 100;
    gain.gain.value = v * v;
    node.connect(gain).connect(channel === 'voice' ? o.voiceOut : o.sfxOut);
    playing.set(id, { el, node, gain, channel });
    el.addEventListener('ended', () => release(id));
    el.addEventListener('error', () => release(id));

    if (channel === 'voice') {
      voiceId = id;
      const factor = typeof msg.duck === 'number' ? Math.max(0, Math.min(1, msg.duck)) : 0.3;
      o.duck(factor, DUCK_RAMP_MS);
      if (msg.subtitle || msg.speaker) {
        o.onSubtitle({ speaker: msg.speaker || null, subtitle: msg.subtitle || '' });
      }
    }
    try {
      if (o.ctx.state === 'suspended') await o.ctx.resume();
      await el.play();
    } catch (err) {
      console.warn('[pintland] sound ' + msg.path + ' failed to play: ' + err.message);
      release(id);
    }
  }

  return {
    play,
    stop(id) { release(String(id)); },
    stopAll() { for (const id of Array.from(playing.keys())) release(id); },
    count() { return playing.size; },
  };
}
