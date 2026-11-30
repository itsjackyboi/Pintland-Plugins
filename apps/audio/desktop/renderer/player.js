// The audio engine: one "layer" = two crossfading decks + a schedule.
//
// The music and the ambient bed are each a layer; app.js wires them to the
// output. Everything a layer plays comes from the LOCAL cache (see
// src/media-cache.js): the track is downloaded first, then played from disk,
// so seeking is reliable and a network blip mid-song is inaudible.
//
// Fixes over 1.2, each one a player-visible bug:
//   * Seek offsets are computed AFTER the download finishes, at the moment of
//     playing, so a late joiner lands exactly where everyone else is.
//   * A media error or stall resumes at the correct position. 1.2 re-set the
//     source and played from 0:00 ("cuts out, then starts the song over").
//   * A re-sent schedule that agrees with what is already playing (reconnect,
//     heartbeat, the server's 2-hour window swap) is adopted silently instead
//     of re-cueing the song with a crossfade into itself.
//
// TWO CONSTRAINTS FROM WEB AUDIO SHAPE THE DECK CODE:
// 1. createMediaElementSource(el) may be called once per element, ever, so the
//    decks are built once and only their src changes.
// 2. A routed element plays only through the graph; a misrouted graph is
//    silent while currentTime advances. describe() prints the gains for that.

const FLOOR = 0.0001;
const TRACK_FADE_MS = 600;
const STALL_GRACE_MS = 8000;
const WATCH_TICK_MS = 500;
const BOUNDARY_SLOP_MS = 1500;
const RESEEK_COOLDOWN_MS = 5000;
const METADATA_TIMEOUT_MS = 10000;
const LOAD_RETRY_MS = 10000;
const SETTLE_FROM_MS = 1500;
const SETTLE_UNTIL_MS = 10000;
const SETTLE_TOLERANCE_MS = 250;
const SETTLE_COOLDOWN_MS = 2000;
const CURVE_POINTS = 128;

/**
 * Which entry a schedule is on at a given server time, and how far into it.
 * Pure and exported: if two clients ever disagree here, they disagree audibly.
 */
export function positionAt(timeline, atMs) {
  if (!timeline || !timeline.totalMs) return { index: 0, offsetSec: 0 };
  let t = atMs % timeline.totalMs;
  if (t < 0) t += timeline.totalMs;
  for (let i = 0; i < timeline.tracks.length; i++) {
    const d = timeline.tracks[i].durationMs;
    if (t < d) return { index: i, offsetSec: t / 1000 };
    t -= d;
  }
  return { index: 0, offsetSec: 0 };
}

/** Same playlist and settings? Then a re-sent command needs no restart. */
function listSignature(tracks) {
  return tracks.map((t) => t.id + '@' + (t.etag || '') + '#' + (t.durationMs || 0)).join('|');
}

/**
 * @param {object} o
 * @param {string} o.name                      'music' | 'ambient' | ...
 * @param {AudioContext} o.ctx
 * @param {AudioNode} o.output                 where this layer's audio goes
 * @param {(track, priority) => Promise<string>} o.localUrl  download + local URL
 * @param {(track) => Promise<void>} o.evict   drop a bad cached copy
 * @param {() => object} o.settings            live server settings
 * @param {(patch) => void} [o.onState]
 * @param {(track) => void} [o.onTrack]
 */
export function createLayer(o) {
  const ctx = o.ctx;
  const name = o.name;
  const onState = o.onState || (() => {});
  const onTrack = o.onTrack || (() => {});
  const settings = () => Object.assign({ prefetchTracks: 2, driftToleranceMs: 2500 }, o.settings());

  // Layer gain sits after the decks: ducking for voice lines happens here, so
  // it never fights a crossfade in flight on the decks.
  const layerGain = ctx.createGain();
  layerGain.gain.value = 1;
  layerGain.connect(o.output);

  const decks = [makeDeck('A'), makeDeck('B')];
  let activeIdx = 0;
  let generation = 0;

  let queue = [];
  let queueIdx = -1;
  let region = null;
  let listSig = '';
  let regionVolume = 100;
  let regionFadeMs = 1500;
  let shuffle = true;
  let loop = true;
  let source = null;
  let timeline = null;
  let lastReseekAt = 0;
  let idleSince = Date.now();
  let startSeq = 0;

  function makeDeck(label) {
    const el = new Audio();
    el.preload = 'auto';
    // Required for the streaming fallback: a cross-origin element without CORS
    // is "tainted" and the graph outputs silence. Harmless for app:// files.
    el.crossOrigin = 'anonymous';
    const node = ctx.createMediaElementSource(el);
    const gainNode = ctx.createGain();
    gainNode.gain.value = 0;
    node.connect(gainNode).connect(layerGain);
    const deck = { label, el, gain: gainNode.gain, track: null, url: null, retried: false, lastTimeupdate: 0 };
    wireDeck(deck);
    return deck;
  }

  const active = () => decks[activeIdx];
  const idle = () => decks[activeIdx === 0 ? 1 : 0];

  /** regions.yml speaks 0-100; perceived loudness ~ amplitude squared. */
  function targetGain() {
    const v = Math.max(0, Math.min(100, regionVolume)) / 100;
    return Math.max(FLOOR, v * v);
  }

  /** Equal-power fade on the audio clock (sin/cos keep the summed power flat). */
  function ramp(param, to, durSec, shape) {
    const t = ctx.currentTime;
    const from = param.value;
    param.cancelScheduledValues(t);
    if (durSec <= 0) { param.setValueAtTime(to, t); return; }
    const curve = new Float32Array(CURVE_POINTS);
    for (let i = 0; i < CURVE_POINTS; i++) {
      const x = i / (CURVE_POINTS - 1);
      curve[i] = shape === 'in'
        ? from + (to - from) * Math.sin((x * Math.PI) / 2)
        : to + (from - to) * Math.cos((x * Math.PI) / 2);
    }
    param.setValueCurveAtTime(curve, t, durSec);
  }

  function shuffled(list) {
    const a = list.slice();
    for (let i = a.length - 1; i > 0; i--) {
      const j = Math.floor(Math.random() * (i + 1));
      [a[i], a[j]] = [a[j], a[i]];
    }
    const playing = active().track;
    if (a.length > 1 && playing && a[0].id === playing.id) [a[0], a[1]] = [a[1], a[0]];
    return a;
  }

  /** Resolve once el has metadata (needed before currentTime can be set). */
  function whenMetadata(el) {
    return new Promise((resolve) => {
      if (el.readyState >= 1) { resolve(true); return; }
      const done = (ok) => {
        el.removeEventListener('loadedmetadata', onMeta);
        el.removeEventListener('error', onErr);
        clearTimeout(timer);
        resolve(ok);
      };
      const onMeta = () => done(true);
      const onErr = () => done(false);
      const timer = setTimeout(() => done(false), METADATA_TIMEOUT_MS);
      el.addEventListener('loadedmetadata', onMeta);
      el.addEventListener('error', onErr);
    });
  }

  function seekTo(el, sec) {
    try { el.currentTime = Math.max(0, sec); } catch (_) { /* ignore */ }
  }

  function timelineNow() {
    return positionAt(timeline, Date.now() + timeline.clockOffsetMs);
  }

  function isSilence(track) {
    return !!track && track.path.startsWith('~silence/');
  }

  // ---- downloads -------------------------------------------------------------

  /** Upcoming entries, in play order, for prefetching. */
  function upcoming(n) {
    const out = [];
    for (let i = 1; i <= n && i < queue.length; i++) out.push(queue[(queueIdx + i) % queue.length]);
    return out;
  }

  function prefetch() {
    const n = settings().prefetchTracks;
    for (const t of upcoming(n)) {
      o.localUrl(t, 'prefetch').catch(() => { /* retried when it is needed */ });
    }
  }

  // ---- playing ---------------------------------------------------------------

  /**
   * Start `track` on the idle deck and crossfade to it.
   * @param {() => number} offsetFn  seconds into the track, evaluated at the
   *   instant of playing (after the download), so time spent loading counts.
   */
  async function startTrack(track, fadeMs, gen, offsetFn, retried) {
    if (gen !== generation || !track) return;
    // Only the most recent start may proceed past an await: a boundary that
    // arrives while the previous entry is still downloading must win.
    const mySeq = ++startSeq;
    const expectIdx = queueIdx;
    const deck = idle();
    deck.track = track;
    deck.retried = !!retried;
    if (!active().track || active().el.paused) onState({ audio: 'starting' });

    let url;
    try {
      url = await o.localUrl(track, 'now');
    } catch (err) {
      if (gen !== generation || mySeq !== startSeq) return;
      console.warn('[pintland] ' + name + ': could not load ' + track.path + ': ' + err.message);
      failed(gen, 'load-failed');
      return;
    }
    if (gen !== generation || mySeq !== startSeq) return;
    // On a shared clock, the download may have outlasted this entry. Starting
    // it now would play the wrong song; the watch starts the right one. (One
    // entry EARLY is fine: that is a file ending a moment before its measured
    // length, and the clock catches up within the boundary slop.)
    if (timeline) {
      const nowIdx = timelineNow().index;
      if (nowIdx !== expectIdx && (nowIdx + 1) % queue.length !== expectIdx) return;
    }

    try {
      if (deck.url !== url) {
        deck.url = url;
        deck.el.src = url;
        deck.el.load();
      }
      if (ctx.state === 'suspended') await ctx.resume();
      const offset = offsetFn ? offsetFn() : 0;
      if (offset > 0.05) {
        if (!(await whenMetadata(deck.el))) throw new Error('no metadata');
        if (gen !== generation || mySeq !== startSeq) return;
        seekTo(deck.el, offsetFn());   // re-evaluate: metadata took time too
      }
      await deck.el.play();
      if (gen !== generation || mySeq !== startSeq) { try { deck.el.pause(); } catch (_) {} return; }
    } catch (err) {
      if (gen !== generation || mySeq !== startSeq) return;
      console.warn('[pintland] ' + name + ': could not start ' + track.path + ': ' + err.message);
      // A cached file the decoder rejects is corrupt: drop it and refetch once.
      if (!deck.retried) {
        deck.url = null;
        await o.evict(track).catch(() => {});
        startTrack(track, fadeMs, gen, offsetFn, true);
        return;
      }
      failed(gen, 'start-failed');
      return;
    }

    const out = active();
    const durSec = Math.max(0, fadeMs) / 1000;
    ramp(deck.gain, targetGain(), durSec, 'in');
    if (out !== deck) {
      ramp(out.gain, 0, durSec, 'out');
      const stale = out;
      setTimeout(() => {
        if (stale.track !== deck.track || stale !== active()) { try { stale.el.pause(); } catch (_) {} }
      }, fadeMs + 50);
    }
    activeIdx = decks.indexOf(deck);
    deck.lastTimeupdate = Date.now();
    deck.startedAt = Date.now();
    idleSince = null;
    onState({ audio: 'playing' });
    onTrack(isSilence(track) ? null : track);
    prefetch();
  }

  /** The current entry could not be played. */
  function failed(gen, why) {
    if (gen !== generation) return;
    if (timeline) {
      // Stay in step: go quiet, and keep retrying THIS entry while the clock is
      // still on it (a server restart takes ~30-60s; a song lasts minutes).
      const stale = active();
      ramp(stale.gain, 0, TRACK_FADE_MS / 1000, 'out');
      onState({ audio: 'skipping' });
      onTrack(null);
      const idx = queueIdx;
      setTimeout(() => {
        if (gen !== generation || !timeline || queueIdx !== idx) return;
        if (timelineNow().index !== idx) return;   // the watch handles the next entry
        startTrack(queue[idx], TRACK_FADE_MS, gen, () => timelineNow().offsetSec);
      }, LOAD_RETRY_MS);
      return;
    }
    advance(TRACK_FADE_MS, gen, why);
  }

  /** Solo playback: next in queue. Shared playback: follow the clock. */
  function advance(fadeMs, gen, why) {
    if (gen !== generation) return;
    if (queue.length === 0) { onState({ audio: 'idle' }); return; }
    if (timeline) {
      const at = timelineNow();
      if (at.index !== queueIdx) {
        queueIdx = at.index;
        startTrack(queue[queueIdx], fadeMs, gen, () => timelineNow().offsetSec);
        return;
      }
      // Our copy ended a moment early (decoder vs measured length): treat the
      // boundary as now instead of leaving a gap.
      const remainingMs = (queue[queueIdx]?.durationMs || 0) - at.offsetSec * 1000;
      if (why === 'ended' && remainingMs < BOUNDARY_SLOP_MS) {
        queueIdx = (queueIdx + 1) % queue.length;
        startTrack(queue[queueIdx], fadeMs, gen, () => 0);
      }
      return;
    }
    queueIdx += 1;
    if (queueIdx >= queue.length) {
      if (!loop) { stopInternal(fadeMs); return; }
      queue = shuffle ? shuffled(queue) : queue;
      queueIdx = 0;
    }
    startTrack(queue[queueIdx], fadeMs, gen, () => 0);
  }

  /** Re-cue the CURRENT entry at the right position on the same deck path. */
  function resume(gen, why) {
    const cur = active();
    if (!cur.track || gen !== generation) return;
    const track = cur.track;
    const pos = cur.el.currentTime || 0;
    console.warn('[pintland] ' + name + ': ' + why + ' on ' + track.path + '; resuming in place');
    // startTrack uses the IDLE deck, giving a short crossfade from the stuck
    // one instead of a jump back to 0:00.
    startTrack(track, TRACK_FADE_MS, gen, timeline ? () => timelineNow().offsetSec : () => pos);
  }

  function wireDeck(deck) {
    deck.el.addEventListener('timeupdate', () => { deck.lastTimeupdate = Date.now(); });
    deck.el.addEventListener('ended', () => {
      if (deck !== active()) return;
      advance(TRACK_FADE_MS, generation, 'ended');
    });
    deck.el.addEventListener('error', () => {
      if (deck !== active() || !deck.track) return;
      const code = deck.el.error ? deck.el.error.code : 0;
      const gen = generation;
      if (!deck.retried) {
        deck.retried = true;
        deck.url = null;
        o.evict(deck.track).catch(() => {}).finally(() => resume(gen, 'media error ' + code));
        return;
      }
      console.warn('[pintland] ' + name + ': media error ' + code + ' on ' + deck.track.path);
      failed(gen, 'error-' + code);
    });
  }

  // One timer for both watches: cheap, and nothing runs when the layer is idle.
  let watchTimer = null;
  function startWatch() {
    if (watchTimer) return;
    watchTimer = setInterval(() => {
      const cur = active();
      // Stall: unpaused, but the playhead has not moved.
      if (cur.track && !cur.el.paused && ctx.state === 'running'
          && Date.now() - cur.lastTimeupdate > STALL_GRACE_MS) {
        cur.lastTimeupdate = Date.now();
        resume(generation, 'stall');
        return;
      }
      if (!timeline || queue.length === 0) return;
      const at = timelineNow();
      if (at.index !== queueIdx) {
        // Everyone crosses the boundary at the same instant.
        queueIdx = at.index;
        startTrack(queue[queueIdx], TRACK_FADE_MS, generation, () => timelineNow().offsetSec);
        return;
      }
      if (!cur.track || cur.el.paused) return;
      const drift = Math.abs((cur.el.currentTime || 0) - at.offsetSec);
      // Just after a start, align tightly: some audio outputs (PulseAudio on
      // Linux, measured in testing) hold the playhead still for ~1s while the
      // device opens, which left a late joiner 1.3s behind for the whole song.
      // The first 1.5s are skipped so the device-open stall itself is not
      // "corrected"; after 10s the relaxed tolerance avoids needless re-seeks.
      const sinceStart = Date.now() - (cur.startedAt || 0);
      const settling = sinceStart > SETTLE_FROM_MS && sinceStart < SETTLE_UNTIL_MS;
      const toleranceMs = settling ? SETTLE_TOLERANCE_MS : settings().driftToleranceMs;
      const cooldownMs = settling ? SETTLE_COOLDOWN_MS : RESEEK_COOLDOWN_MS;
      if (drift * 1000 > toleranceMs && Date.now() - lastReseekAt > cooldownMs) {
        lastReseekAt = Date.now();
        console.log('[pintland] ' + name + ': drift ' + drift.toFixed(2) + 's, reseeking'
          + (settling ? ' (settling)' : ''));
        seekTo(cur.el, timelineNow().offsetSec);
      }
    }, WATCH_TICK_MS);
  }
  function stopWatch() {
    clearInterval(watchTimer);
    watchTimer = null;
  }

  function stopInternal(fadeMs) {
    const durSec = Math.max(0, fadeMs) / 1000;
    // Only pause after the fade if nothing new has started meanwhile.
    const genAtStop = generation;
    for (const d of decks) {
      ramp(d.gain, 0, durSec, 'out');
      const dd = d;
      setTimeout(() => {
        if (generation !== genAtStop) return;
        try { dd.el.pause(); } catch (_) {}
        dd.track = null;
      }, fadeMs + 50);
    }
    queue = [];
    queueIdx = -1;
    listSig = '';
    timeline = null;
    stopWatch();
    idleSince = Date.now();
    onState({ audio: 'idle' });
    onTrack(null);
  }

  return {
    name,

    /**
     * A schedule from the server (play_region, or layer_play for non-music).
     * @param {object} cmd { region, spec, volume, fadeMs, shuffle, loop,
     *                       source, shared, serverNow (already RTT-corrected) }
     */
    async play(cmd) {
      const nextVolume = typeof cmd.volume === 'number' ? cmd.volume : 100;
      const nextFade = typeof cmd.fadeMs === 'number' ? cmd.fadeMs : 1500;
      if (!cmd.spec) {
        generation += 1;
        region = cmd.region;
        stopInternal(nextFade);
        return;
      }

      let tracks;
      try {
        tracks = await cmd.source.resolve(cmd.spec);
      } catch (err) {
        console.warn('[pintland] ' + name + ': bad source: ' + err.message);
        onState({ audio: 'failed' });
        return;
      }
      if (!tracks.length) { generation += 1; region = cmd.region; stopInternal(nextFade); return; }

      const isShared = cmd.shared === true && tracks.every((t) => t.durationMs > 0);
      const nextTimeline = isShared ? {
        tracks,
        totalMs: tracks.reduce((n, t) => n + t.durationMs, 0),
        clockOffsetMs: (typeof cmd.serverNow === 'number' ? cmd.serverNow : Date.now()) - Date.now(),
      } : null;
      const nextSig = listSignature(tracks);
      const cur = active();

      // ---- the "no blip" path ----------------------------------------------
      // Same region, and what is playing already matches the new schedule:
      // adopt it without touching the audio.
      if (cmd.region === region && cur.track && !cur.el.paused) {
        if (nextTimeline) {
          const at = positionAt(nextTimeline, Date.now() + nextTimeline.clockOffsetMs);
          const want = tracks[at.index];
          const drift = Math.abs((cur.el.currentTime || 0) - at.offsetSec) * 1000;
          if (want && want.id === cur.track.id && drift < settings().driftToleranceMs) {
            timeline = nextTimeline;
            queue = tracks;
            queueIdx = at.index;
            listSig = nextSig;
            source = cmd.source;
            if (nextVolume !== regionVolume) { regionVolume = nextVolume; ramp(cur.gain, targetGain(), 1, 'in'); }
            startWatch();
            prefetch();
            return;
          }
        } else if (!timeline && nextSig === listSig) {
          if (nextVolume !== regionVolume) { regionVolume = nextVolume; ramp(cur.gain, targetGain(), 1, 'in'); }
          return;
        }
      }

      generation += 1;
      const gen = generation;
      region = cmd.region;
      regionVolume = nextVolume;
      regionFadeMs = nextFade;
      shuffle = cmd.shuffle !== false;
      loop = cmd.loop !== false;
      source = cmd.source;
      timeline = nextTimeline;
      listSig = nextSig;
      queue = timeline ? tracks : (shuffle ? shuffled(tracks) : tracks);
      startWatch();
      if (timeline) {
        const at = timelineNow();
        queueIdx = at.index;
        console.log('[pintland] ' + name + ': shared ' + region + ': entry ' + (at.index + 1)
          + '/' + tracks.length + ' at ' + Math.round(at.offsetSec) + 's');
        startTrack(queue[queueIdx], regionFadeMs, gen, () => timelineNow().offsetSec);
      } else {
        queueIdx = 0;
        startTrack(queue[0], regionFadeMs, gen, () => 0);
      }
    },

    /** A file was added/removed in a solo region: merge without restarting. */
    async updateLibrary({ region: r, spec, applyAt }) {
      if (r !== region || !spec || timeline) return;
      let tracks;
      try { tracks = await source.resolve(spec); } catch (_) { return; }
      const playing = active().track;
      const stillThere = playing && tracks.some((t) => t.id === playing.id);
      queue = shuffle ? shuffled(tracks) : tracks;
      queueIdx = stillThere ? queue.findIndex((t) => t.id === playing.id) : -1;
      listSig = listSignature(tracks);
      if (applyAt === 'now' || !stillThere) advance(TRACK_FADE_MS, generation, 'library-update');
    },

    stop(fadeMs) {
      generation += 1;
      region = null;
      stopInternal(typeof fadeMs === 'number' ? fadeMs : regionFadeMs);
    },

    /** Duck this layer (voice lines): multiply its level by `factor`. */
    duck(factor, ms) {
      const t = ctx.currentTime;
      layerGain.gain.cancelScheduledValues(t);
      layerGain.gain.setValueAtTime(layerGain.gain.value, t);
      layerGain.gain.linearRampToValueAtTime(Math.max(FLOOR, factor), t + Math.max(0.01, ms / 1000));
    },

    /** True when nothing has played for at least `ms`. */
    idleFor(ms) {
      return idleSince !== null && Date.now() - idleSince >= ms;
    },

    describe() {
      const a = decks[0], b = decks[1];
      const cur = active();
      const pos = cur.el.currentTime || 0;
      const dur = Number.isFinite(cur.el.duration) ? cur.el.duration : 0;
      return name + ': ctx=' + ctx.state
        + ' | gainA=' + a.gain.value.toFixed(3) + ' gainB=' + b.gain.value.toFixed(3)
        + ' layer=' + layerGain.gain.value.toFixed(3)
        + ' | ' + cur.label + ': ' + (cur.el.paused ? 'paused' : 'playing')
        + ' ' + pos.toFixed(1) + '/' + dur.toFixed(1) + 's'
        + ' | ' + (timeline ? 'shared' : 'solo') + ' ' + (queueIdx + 1) + '/' + queue.length
        + ' | ' + (cur.track ? cur.track.path : '(none)');
    },

    state() {
      const cur = active();
      return {
        region,
        ctxState: ctx.state,
        gain: cur.gain.value * layerGain.gain.value,
        path: cur.track ? cur.track.path : null,
        etag: cur.track ? cur.track.etag : null,
        title: cur.track && !isSilence(cur.track) ? cur.track.title : null,
        positionSec: cur.el.currentTime || 0,
        durationSec: Number.isFinite(cur.el.duration) ? cur.el.duration : 0,
        paused: cur.el.paused,
        shared: !!timeline,
      };
    },
  };
}
