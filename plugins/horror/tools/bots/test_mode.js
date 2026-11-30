// /horrortest and the self-hosted resource pack.
// Run from the project root with the test server up:  node tools/bots/test_mode.js
const crypto = require('crypto');
const http = require('http');
const { rcon, join, sleep, check, finish } = require('./harness');

const Y = -60;
const since = () => Date.now();
const heard = (bot, name, t) => bot.log.sounds.filter((s) => s.name === name && s.at >= t);
const anyHorror = (bot, t) => bot.log.sounds.filter((s) => s.name.startsWith('tipsyvibes:') && s.at >= t);
const glyphs = (bot, t) => bot.log.titles.filter((x) => x.at >= t && x.type === 'title')
  .map((x) => x.text).filter((x) => x && x.charCodeAt(0) >= 0xe000 && x.charCodeAt(0) < 0xf000);

function download(url) {
  return new Promise((resolve, reject) => {
    http.get(url, (res) => {
      const chunks = [];
      res.on('data', (c) => chunks.push(c));
      res.on('end', () => resolve({ status: res.statusCode, body: Buffer.concat(chunks) }));
    }).on('error', reject);
  });
}

(async () => {
  await rcon('horror off');
  await rcon('horror clear');
  await rcon('kill @e[type=mannequin]');
  await rcon('fill -5 -61 -10 60 -50 30 air');
  await rcon('fill -5 -61 -10 60 -61 30 stone');
  await rcon('op Admin1');
  await rcon('deop Bystander');

  // ---- Self-hosted pack ------------------------------------------------------------------
  const admin = await join('Admin1');
  const other = await join('Bystander');
  await sleep(800);
  const offer = admin.log.packs[0];
  check('pack offered on join with no url configured', !!offer);
  if (offer) {
    check('link points at the built-in host on the address the player joined with',
      /^http:\/\/127\.0\.0\.1:\d+\/pack\.zip$/.test(offer.url), offer.url);
    const got = await download(offer.url);
    const sha = crypto.createHash('sha1').update(got.body).digest('hex');
    check('the link downloads the pack', got.status === 200 && got.body.length > 10000, `${got.status}, ${got.body.length} bytes`);
    check('the hash sent matches the file served', sha === offer.hash, `${sha} vs ${offer.hash}`);
    const notFound = await download(offer.url.replace('/pack.zip', '/plugins/PintlandHorror/config.yml'));
    check('the host serves nothing but the pack', notFound.status === 404, `${notFound.status}`);
  }

  // ---- Hidden from non-admins ------------------------------------------------------------
  let mark = other.log.chat.length;
  other.chat('/horrortest catch');
  await sleep(600);
  check('/horrortest is unknown to non-admins', other.log.chat.slice(mark).some((c) => /Unknown or incomplete/.test(c)));

  // Effects are off and nobody is tagged for everything below.
  await rcon('gamemode adventure Admin1');
  await rcon(`tp Admin1 0 ${Y} 0 -90 0`);
  await rcon(`tp Bystander 0 ${Y} 20`);
  await rcon('effect clear Admin1');
  await sleep(500);
  const otherStart = since();

  // ---- Static ----------------------------------------------------------------------------
  let t = since();
  admin.chat('/horrortest static close 2');
  await sleep(1200);
  check('static close: crackle + harsh', heard(admin, 'tipsyvibes:static.crackle', t).length > 0
    && heard(admin, 'tipsyvibes:static.harsh', t).length > 0 && heard(admin, 'tipsyvibes:static.hiss', t).length === 0);
  await sleep(1500);
  t = since();
  await sleep(1200);
  check('static stops when its time is up', anyHorror(admin, t).length === 0);

  t = since();
  admin.chat('/horrortest static sweep 5');
  await sleep(5600);
  const sweep = admin.log.sounds.filter((s) => s.at >= t && s.name.startsWith('tipsyvibes:static'));
  const firstHiss = sweep.findIndex((s) => s.name === 'tipsyvibes:static.hiss');
  const firstHarsh = sweep.findIndex((s) => s.name === 'tipsyvibes:static.harsh');
  check('static sweep: hiss first, harsh later', firstHiss === 0 && firstHarsh > firstHiss, sweep.map((s) => s.name.slice(18)).join(' '));

  t = since();
  admin.chat('/horrortest static far walled');
  await sleep(800);
  const walled = heard(admin, 'tipsyvibes:static.hiss', t)[0];
  admin.chat('/horrortest stop');
  await sleep(300);
  t = since();
  admin.chat('/horrortest static far');
  await sleep(800);
  const open = heard(admin, 'tipsyvibes:static.hiss', t)[0];
  check('far static is faint (barely noticeable)', open && open.volume < 0.15, `${open && open.volume}`);
  check('walled static is quieter', walled && open && walled.volume < open.volume, `${walled && walled.volume} vs ${open && open.volume}`);
  t = since();
  admin.chat('/horrortest stop');
  await sleep(1300);
  check('/horrortest stop silences it', anyHorror(admin, t + 300).length === 0);

  // ---- Lies ------------------------------------------------------------------------------
  t = since();
  admin.chat('/horrortest lie burst');
  await sleep(3500);
  check('lie burst: a short burst of static', heard(admin, 'tipsyvibes:static.hiss', t).length > 0);
  t = since();
  admin.chat('/horrortest lie heartbeat');
  await sleep(3000);
  check('lie heartbeat: heartbeats with no static', heard(admin, 'tipsyvibes:heartbeat', t).length >= 3
    && admin.log.sounds.filter((s) => s.at >= t && s.name.startsWith('tipsyvibes:static')).length === 0);
  admin.chat('/horrortest stop');
  t = since();
  admin.chat('/horrortest lie dropout');
  await sleep(7000);
  const drop = admin.log.sounds.filter((s) => s.at >= t + 300 && s.name.startsWith('tipsyvibes:static')).map((s) => s.at);
  let gap = 0;
  for (let i = 1; i < drop.length; i++) gap = Math.max(gap, drop[i] - drop[i - 1]);
  check('lie dropout: the static cuts out, then comes back', gap > 1300 && gap < 4200, `longest silence ${gap} ms`);

  // ---- Footsteps, scream, knock, hit ----------------------------------------------------
  t = since();
  admin.chat('/horrortest footsteps');
  await sleep(5600);
  check('footsteps: six approaching thuds', heard(admin, 'tipsyvibes:killer.phantom_step', t).length === 6);
  t = since();
  admin.chat('/horrortest scream');
  admin.chat('/horrortest knock');
  await sleep(600);
  check('scream and knock play', heard(admin, 'tipsyvibes:catch.scream', t).length === 1 && heard(admin, 'tipsyvibes:ghost.knock', t).length === 1);
  t = since();
  admin.chat('/horrortest hit');
  await sleep(500);
  const hp = parseFloat((await rcon('data get entity Admin1 Health')).replace(/.*data: /, ''));
  check('hit: the hit sound, no damage', heard(admin, 'tipsyvibes:killer.hit', t).length === 1 && hp === 20, `health ${hp}`);

  // ---- Catch scare -----------------------------------------------------------------------
  t = since();
  admin.chat('/horrortest catch');
  await sleep(700);
  const fx = (await rcon('data get entity Admin1 active_effects[0].id')) + (await rcon('data get entity Admin1 active_effects[1].id'));
  await sleep(1100);
  check('catch: scare sound', heard(admin, 'tipsyvibes:catch.scare', t).length === 1);
  check('catch: animated full-screen image', new Set(glyphs(admin, t)).size >= 2);
  const mode = await rcon('data get entity Admin1 playerGameType');
  check('catch: freeze, but no spectator', /blindness/.test(fx) && mode.endsWith('2'), `${fx.slice(0, 80)} | ${mode}`);
  await sleep(1500);

  // ---- Illusions and ambushes ------------------------------------------------------------
  for (const [cmd, sound] of [['illusion behind', 'tipsyvibes:illusion.footstep'], ['illusion whisper', 'tipsyvibes:illusion.whisper'],
    ['illusion scream', 'tipsyvibes:illusion.scream'], ['ambush sting', 'tipsyvibes:ambush.sting']]) {
    t = since();
    admin.chat(`/horrortest ${cmd}`);
    await sleep(cmd === 'illusion behind' ? 2300 : 600);
    check(`${cmd} plays`, heard(admin, sound, t).length > 0);
  }
  t = since();
  admin.chat('/horrortest ambush flash');
  await sleep(600);
  check('ambush flash: one image', glyphs(admin, t).length === 1 && glyphs(admin, t)[0].charCodeAt(0) >= 0xe010);
  const spawned = [];
  admin._client.on('spawn_entity', (p) => { if (p.type === 83) spawned.push(Date.now()); });
  t = since();
  admin.chat('/horrortest ambush figure');
  await sleep(1000);
  check('ambush figure: appears and is gone within a second', spawned.some((x) => x >= t)
    && Object.values(admin.entities).every((e) => e.name !== 'mannequin'));
  t = since();
  admin.chat('/horrortest illusion figure');
  await sleep(800);
  check('illusion figure: stands down the corridor', Object.values(admin.entities).some((e) => e.name === 'mannequin'));
  await rcon(`tp Admin1 0 ${Y} 0 90 0`); // turn away so it stays, then clean up
  await rcon('kill @e[type=mannequin]');

  // ---- Figure close-up and its skin ------------------------------------------------------
  const profiles = [];
  admin._client.on('entity_metadata', (p) => {
    for (const m of p.metadata) if (m.type === 'resolvable_profile') profiles.push(m.value);
  });
  await sleep(300);
  admin.chat('/horrortest figure 3');
  await sleep(1800);
  check('figure close-up: stays while stared at', Object.values(admin.entities).some((e) => e.name === 'mannequin'));
  const skin = profiles[profiles.length - 1];
  check('the figure wears the pack skin', !!skin && !!skin.skinPatch && skin.skinPatch.body === 'tipsyvibes:entity/figure'
    && skin.skinPatch.model === 'wide', JSON.stringify(skin));
  await sleep(2000);
  check('figure close-up: gone when its time is up', Object.values(admin.entities).every((e) => e.name !== 'mannequin'));

  // ---- Titles and images -----------------------------------------------------------------
  t = since();
  admin.chat('/horrortest title loss');
  await sleep(500);
  check('title loss shows', admin.log.titles.some((x) => x.at >= t && /have been lost/.test(x.text)));
  t = since();
  admin.chat('/horrortest image catch2 2');
  await sleep(500);
  check('image catch2 shows that frame', glyphs(admin, t)[0] === '');
  mark = admin.log.chat.length;
  admin.chat('/horrortest image nope');
  await sleep(500);
  check('unknown image names are listed back', admin.log.chat.slice(mark).some((c) => /catch1/.test(c)));

  // ---- Resend the pack -------------------------------------------------------------------
  const before = admin.log.packs.length;
  admin.chat('/horrortest pack');
  await sleep(600);
  check('/horrortest pack resends the pack', admin.log.packs.length === before + 1);

  check('nothing reached the bystander', anyHorror(other, otherStart).length === 0 && glyphs(other, otherStart).length === 0);

  await rcon('deop Admin1');
  await rcon('gamemode survival Admin1');
  finish([admin, other]);
})().catch((e) => {
  console.error(e);
  process.exit(1);
});
