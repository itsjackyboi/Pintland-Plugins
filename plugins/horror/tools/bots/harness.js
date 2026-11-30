// Shared helpers for the bot tests. Bots are mineflayer clients that join the local
// offline-mode test server (testserver/), so we can check what a real player receives:
// chat, actionbars, titles, sounds, items and the command tree.
//
// mineflayer is installed in testserver/bot (gitignored):
//   cd testserver/bot && npm init -y && npm install mineflayer
const path = require('path');
const net = require('net');

const BOT_MODULES = path.join(__dirname, '..', '..', 'testserver', 'bot', 'node_modules');
const mineflayer = require(path.join(BOT_MODULES, 'mineflayer'));

const HOST = '127.0.0.1';
const PORT = 25575;
const RCON_PORT = 25585;
const RCON_PASSWORD = 'pintlandtest';

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

/** Minimal Source RCON client. */
function rcon(command) {
  return new Promise((resolve, reject) => {
    const sock = net.connect(RCON_PORT, HOST);
    let buf = Buffer.alloc(0);
    let authed = false;
    const send = (id, type, body) => {
      const payload = Buffer.concat([Buffer.alloc(8), Buffer.from(body, 'utf8'), Buffer.alloc(2)]);
      payload.writeInt32LE(id, 0);
      payload.writeInt32LE(type, 4);
      const len = Buffer.alloc(4);
      len.writeInt32LE(payload.length, 0);
      sock.write(Buffer.concat([len, payload]));
    };
    sock.on('connect', () => send(1, 3, RCON_PASSWORD));
    sock.on('data', (d) => {
      buf = Buffer.concat([buf, d]);
      while (buf.length >= 4) {
        const len = buf.readInt32LE(0);
        if (buf.length < 4 + len) return;
        const id = buf.readInt32LE(4);
        const body = buf.slice(12, 4 + len - 2).toString('utf8');
        buf = buf.slice(4 + len);
        if (!authed) {
          if (id === -1) return reject(new Error('rcon auth failed'));
          authed = true;
          send(2, 2, command);
        } else {
          sock.end();
          resolve(body.replace(/§./g, '').trim());
        }
      }
    });
    sock.on('error', reject);
  });
}

/** Pulls every text/translate string out of an NBT or JSON text component. */
function flatten(node) {
  const out = [];
  const walk = (n) => {
    if (n == null) return;
    if (typeof n === 'string') { out.push(n); return; }
    if (Array.isArray(n)) { n.forEach(walk); return; }
    if (typeof n === 'object') {
      for (const [k, v] of Object.entries(n)) {
        if ((k === 'text' || k === 'translate') && v && typeof v === 'object' && typeof v.value === 'string') out.push(v.value);
        else if ((k === 'text' || k === 'translate') && typeof v === 'string') out.push(v);
        else if (typeof v === 'object') walk(v);
      }
    }
  };
  walk(node);
  return out.join('');
}

/** Custom sounds arrive by name (sound.data.soundName); vanilla ones by registry id. */
function soundName(p) {
  const s = p.sound || {};
  if (s.data && s.data.soundName) return s.data.soundName;
  if (s.soundName) return s.soundName;
  return `id:${s.soundId ?? p.soundId}`;
}

/** Joins a bot and records everything interesting it receives. */
async function join(username) {
  const bot = mineflayer.createBot({ host: HOST, port: PORT, username, auth: 'offline', version: '1.21.11' });
  bot.log = { chat: [], actionbar: [], titles: [], sounds: [], packs: [] };
  bot._client.on('add_resource_pack', (p) => bot.log.packs.push(p));
  bot.on('message', (msg, position) => {
    const text = msg.toString();
    if (position === 'game_info') bot.log.actionbar.push(text);
    else bot.log.chat.push(text);
  });
  // Read actionbars and titles from the raw packets: mineflayer's own events miss the NBT text format.
  bot._client.on('action_bar', (p) => bot.log.actionbar.push(flatten(p.text)));
  bot._client.on('set_title_text', (p) => bot.log.titles.push({ type: 'title', text: flatten(p.text), at: Date.now() }));
  bot._client.on('set_title_subtitle', (p) => bot.log.titles.push({ type: 'subtitle', text: flatten(p.text), at: Date.now() }));
  bot._client.on('sound_effect', (p) => {
    bot.log.sounds.push({ name: soundName(p), volume: p.volume, pitch: p.pitch, at: Date.now(), x: p.x / 8, y: p.y / 8, z: p.z / 8 });
  });
  bot._client.on('entity_sound_effect', (p) => {
    bot.log.sounds.push({ name: soundName(p), volume: p.volume, pitch: p.pitch, at: Date.now(), entity: p.entityId });
  });
  await new Promise((resolve, reject) => {
    bot.once('spawn', resolve);
    bot.once('kicked', (r) => reject(new Error(`${username} kicked: ${JSON.stringify(r)}`)));
    bot.once('error', reject);
  });
  // With physics on, mineflayer sometimes keeps simulating from its old position after a /tp and
  // walks the server copy back. Tests place bots with /tp, so physics is off unless a test walks.
  bot.physicsEnabled = false;
  await sleep(500);
  return bot;
}

/** Answers a resource pack offer. mineflayer's own helpers miss the 1.20.3+ pack UUID. */
const PACK_RESULT = { loaded: 0, declined: 1, accepted: 3 };
function answerPack(bot, offer, ...results) {
  for (const r of results) bot._client.write('resource_pack_receive', { uuid: offer.uuid, result: PACK_RESULT[r] });
}

/** Simple assertion log; exits non-zero at the end if anything failed. */
const results = [];
function check(name, ok, detail = '') {
  results.push({ name, ok });
  console.log(`${ok ? 'PASS' : 'FAIL'}  ${name}${detail ? '  -- ' + detail : ''}`);
}
function finish(bots = []) {
  bots.forEach((b) => b.quit());
  const failed = results.filter((r) => !r.ok).length;
  console.log(`\n${results.length - failed}/${results.length} checks passed`);
  setTimeout(() => process.exit(failed ? 1 : 0), 500);
}

/** Item names in a bot's inventory (main + hotbar + offhand). */
function items(bot) {
  return bot.inventory.items().map((i) => i.name);
}

module.exports = { rcon, join, sleep, check, finish, items, answerPack };
