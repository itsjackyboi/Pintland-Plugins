#!/usr/bin/env node
/* Stage 1 verification harness.
 *
 * Stands in for the plugin that Stage 2 will build: serves audio over HTTP with
 * range support and speaks the v1.1 control protocol over a WebSocket. Its only
 * job is to let the audio graph be measured before any plugin exists.
 *
 * It generates its own audio -- two constant-amplitude sine tones at different
 * pitches. Constant amplitude is deliberate: it makes the gain ramp the ONLY
 * thing changing, so a measured level is unambiguous evidence about the
 * crossfade rather than about the material.
 *
 *   node scripts/dev-server.mjs
 */
import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { WebSocketServer } from 'ws';

const PORT = Number(process.env.PORT || 8787);
const HERE = path.dirname(fileURLToPath(import.meta.url));
const MEDIA = path.join(HERE, '.dev-media');

// ---- generate test audio ----------------------------------------------------

function makeWav(freq, seconds, rate = 44100) {
  const n = Math.floor(rate * seconds);
  const data = Buffer.alloc(n * 2);
  for (let i = 0; i < n; i++) {
    // 0.4 amplitude leaves headroom so nothing clips when both decks overlap.
    data.writeInt16LE(Math.round(Math.sin((2 * Math.PI * freq * i) / rate) * 0.4 * 32767), i * 2);
  }
  const head = Buffer.alloc(44);
  head.write('RIFF', 0);
  head.writeUInt32LE(36 + data.length, 4);
  head.write('WAVE', 8);
  head.write('fmt ', 12);
  head.writeUInt32LE(16, 16);
  head.writeUInt16LE(1, 20);   // PCM
  head.writeUInt16LE(1, 22);   // mono
  head.writeUInt32LE(rate, 24);
  head.writeUInt32LE(rate * 2, 28);
  head.writeUInt16LE(2, 32);
  head.writeUInt16LE(16, 34);
  head.write('data', 36);
  head.writeUInt32LE(data.length, 40);
  return Buffer.concat([head, data]);
}

const TRACKS = [
  { region: 'alpha', file: 'tone-a4.wav', freq: 440.0, secs: 30 },
  { region: 'alpha', file: 'tone-c5.wav', freq: 523.25, secs: 30 },
  { region: 'beta', file: 'tone-e5.wav', freq: 659.25, secs: 30 },
];

for (const t of TRACKS) {
  const dir = path.join(MEDIA, t.region);
  fs.mkdirSync(dir, { recursive: true });
  const p = path.join(dir, t.file);
  if (!fs.existsSync(p)) fs.writeFileSync(p, makeWav(t.freq, t.secs));
}
console.log('[dev] media ready in ' + MEDIA);

function specFor(region) {
  return {
    kind: 'self-hosted',
    tracks: TRACKS.filter((t) => t.region === region).map((t) => {
      const p = path.join(MEDIA, t.region, t.file);
      const st = fs.statSync(p);
      return {
        path: t.region + '/' + t.file,
        bytes: st.size,
        etag: st.size + '-' + Math.floor(st.mtimeMs).toString(16),
      };
    }),
  };
}

// ---- media over HTTP, with range --------------------------------------------

const server = http.createServer((req, res) => {
  const url = new URL(req.url, 'http://127.0.0.1');
  if (!url.pathname.startsWith('/media/')) {
    res.writeHead(404).end('not found');
    return;
  }
  const rel = decodeURIComponent(url.pathname.slice('/media/'.length));
  const file = path.join(MEDIA, rel);
  if (file !== MEDIA && !file.startsWith(MEDIA + path.sep)) {
    res.writeHead(403).end('forbidden');
    return;
  }
  let st;
  try { st = fs.statSync(file); } catch { res.writeHead(404).end('not found'); return; }

  const etag = st.size + '-' + Math.floor(st.mtimeMs).toString(16);
  const base = {
    'Content-Type': 'audio/wav',
    'Accept-Ranges': 'bytes',
    ETag: etag,
    // The real media server is cross-origin from the app:// renderer, so CORS
    // is required or crossorigin="anonymous" taints the element into silence.
    'Access-Control-Allow-Origin': '*',
  };

  const m = /^bytes=(\d*)-(\d*)$/.exec(req.headers.range || '');
  if (m) {
    const start = m[1] ? Number(m[1]) : 0;
    const end = m[2] ? Number(m[2]) : st.size - 1;
    res.writeHead(206, {
      ...base,
      'Content-Range': `bytes ${start}-${end}/${st.size}`,
      'Content-Length': end - start + 1,
    });
    fs.createReadStream(file, { start, end }).pipe(res);
    console.log(`[dev] 206 ${rel} bytes ${start}-${end}/${st.size}`);
  } else {
    res.writeHead(200, { ...base, 'Content-Length': st.size });
    fs.createReadStream(file).pipe(res);
    console.log(`[dev] 200 ${rel} (${st.size} bytes)`);
  }
});

// ---- control socket ---------------------------------------------------------

const wss = new WebSocketServer({ server, path: '/ctl' });
let seq = 0;

wss.on('connection', (ws) => {
  console.log('[dev] client connected');

  const send = (o) => { o.seq = o.seq ?? undefined; ws.send(JSON.stringify(o)); };

  send({
    type: 'hello',
    protocol: 1,
    serverName: 'dev-harness',
    playerName: 'DevPlayer',
    minClientVersion: '0.0.0',
    orphanGraceSec: 45,
    mediaBase: `http://127.0.0.1:${PORT}/media`,
  });

  const play = (region, fadeMs) => {
    seq += 1;
    console.log(`\n[dev] --> play_region seq=${seq} region=${region} fadeMs=${fadeMs}`);
    ws.send(JSON.stringify({
      type: 'play_region',
      seq,
      region,
      volume: 80,
      fadeMs,
      shuffle: false,
      loop: true,
      source: specFor(region),
      credits: 'Generated test tones',
    }));
  };

  // alpha, then the crossfade into beta -- the event under test.
  const t1 = setTimeout(() => play('alpha', 1500), 1500);
  const t2 = setTimeout(() => play('beta', 1500), 14000);

  ws.on('message', (buf) => {
    let m; try { m = JSON.parse(buf.toString()); } catch { return; }
    if (m.type === 'ping') { ws.send(JSON.stringify({ type: 'pong' })); return; }
    console.log('[dev] <-- ' + JSON.stringify(m));
  });
  ws.on('close', () => { clearTimeout(t1); clearTimeout(t2); console.log('[dev] client gone'); });
});

server.listen(PORT, '127.0.0.1', () => {
  console.log(`[dev] http  http://127.0.0.1:${PORT}/media/...`);
  console.log(`[dev] ws    ws://127.0.0.1:${PORT}/ctl`);
});
