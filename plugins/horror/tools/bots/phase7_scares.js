// Phase 7: resource pack delivery, catch scare frames, ambush scares and their budget.
// Needs the pack served locally first (from the project root):
//   python tools/build_pack.py
//   python -m http.server 8089 --directory build
// then:  node tools/bots/phase7_scares.js
const crypto = require('crypto');
const fs = require('fs');
const path = require('path');
const { rcon, join, sleep, check, finish, answerPack } = require('./harness');
const config = require('./config');

const Y = -60;
const ZIP = path.join(__dirname, '..', '..', 'build', 'TipsyVibes-pack.zip');
const glyphs = (bot, since) => bot.log.titles.filter((t) => t.at >= since && t.type === 'title')
  .map((t) => t.text).filter((t) => t && t.charCodeAt(0) >= 0xe000 && t.charCodeAt(0) < 0xf000);

(async () => {
  await rcon('horror off');
  await rcon('horror clear');
  await rcon('kill @e[type=mannequin]');
  await rcon('fill -5 -61 -10 60 -50 30 air');
  await rcon('fill -5 -61 -10 60 -61 30 stone');

  // ---- Resource pack ---------------------------------------------------------------------
  const sha1 = crypto.createHash('sha1').update(fs.readFileSync(ZIP)).digest('hex');
  await config.set({ url: '"http://127.0.0.1:8089/TipsyVibes-pack.zip"', sha1: `"${sha1}"` });

  await rcon('op PackAdmin');
  const admin = await join('PackAdmin');
  const d = await join('Decliner');
  await sleep(1000);
  const offer = d.log.packs[0];
  check('pack offered on join', !!offer, JSON.stringify(d.log.packs).slice(0, 200));
  if (offer) {
    check('pack offer has the right URL and hash', offer.url.endsWith('/TipsyVibes-pack.zip') && offer.hash === sha1,
      `${offer.url} ${offer.hash}`);
    check('pack is not forced by default', !offer.forced);
    let kicked = null;
    d.on('kicked', (r) => { kicked = JSON.stringify(r); });
    d.on('end', () => { kicked = kicked || 'ended'; });
    answerPack(d, offer, 'declined');
    await sleep(1500);
    check('declining the pack does not remove the player', kicked === null, kicked || 'still connected');
    check('admins are told who declined', admin.log.chat.some((c) => /Decliner does not have the resource pack \(declined/.test(c)),
      admin.log.chat.slice(-2).join(' / '));
  }

  const acc = await join('Accepter');
  await sleep(1000);
  let accKicked = false;
  acc.on('kicked', () => { accKicked = true; });
  if (acc.log.packs[0]) answerPack(acc, acc.log.packs[0], 'accepted', 'loaded');
  await sleep(2500);
  check('accepting the pack keeps the player', acc.log.packs.length === 1 && !accKicked);
  await rcon('horror add Decliner player');
  await rcon('horror add Accepter player');
  const onReply = await rcon('horror on');
  check('/horror on names tagged players without the pack', /No resource pack loaded yet: Decliner/.test(onReply), onReply);
  check('/horror on does not name those who have it', !/loaded yet:.*Accepter/.test(onReply), onReply);
  await rcon('horror off');
  await rcon('horror clear');
  acc.quit();
  d.quit();
  await sleep(500);

  // required: true still removes players, for anyone who wants that.
  await config.set({ 'resource-pack.required': true });
  const strict = await join('Decliner');
  await sleep(1000);
  check('required: true forces the pack', strict.log.packs[0] && strict.log.packs[0].forced === true);
  let strictKicked = null;
  strict.on('kicked', (r) => { strictKicked = JSON.stringify(r); });
  strict.on('end', () => { strictKicked = strictKicked || 'ended'; });
  if (strict.log.packs[0]) answerPack(strict, strict.log.packs[0], 'declined');
  await sleep(1500);
  check('required: true removes a player who declines', strictKicked !== null, strictKicked || 'still connected');
  await config.set({ 'resource-pack.required': false });
  await rcon('deop PackAdmin');
  admin.quit();
  await config.set({ url: '""', sha1: '""' });

  // ---- Catch scare frames ----------------------------------------------------------------
  const killer = await join('Killer1');
  const s1 = await join('Surv1');
  const s2 = await join('Surv2');
  await rcon('team add horrortest');
  await rcon('team modify horrortest collisionRule never');
  await rcon('team join horrortest Killer1 Surv1 Surv2');
  for (const n of ['Killer1', 'Surv1', 'Surv2']) await rcon(`gamemode adventure ${n}`);
  await rcon('horror add Killer1 killer');
  await rcon('horror add Surv1 player');
  await rcon('horror add Surv2 player');
  await rcon(`tp Surv1 0 ${Y} 0 -90 0`);
  await rcon(`tp Surv2 0 ${Y} 25 -90 0`);
  await rcon(`tp Killer1 2 ${Y} 0 90 0`);
  await config.set({ 'ambush-scares': false, 'hit-damage-fraction-of-max': 1 });
  await rcon('horror on');
  await sleep(800);
  let since = Date.now();
  await killer.lookAt(killer.players.Surv1.entity.position.offset(0, 1.5, 0), true);
  killer.attack(killer.players.Surv1.entity);
  await sleep(2000);
  const frames = glyphs(s1, since);
  check('catch shows a full-screen image (scare font glyph)', frames.length > 0, `${frames.length} frames`);
  check('catch image animates between frames', new Set(frames).size >= 2, [...new Set(frames)].map((f) => f.charCodeAt(0).toString(16)).join(','));
  check('nobody else sees the catch image', glyphs(s2, since).length === 0 && glyphs(killer, since).length === 0);
  await rcon('horror off');

  // ---- Ambush scares ---------------------------------------------------------------------
  // Fast budget for the test: no grace, 1 s gap, 3 per player, every trap live, calm after 2 s.
  await rcon(`gamemode adventure Surv1`);
  await rcon(`tp Killer1 400 ${Y} 0`);
  await rcon(`tp Surv1 10 ${Y} 0 -90 0`);
  await sleep(500);
  const trap = await rcon('execute as Surv1 run horror addtrap');
  check('addtrap marks the block under the player', /Trap spot marked at 10 -61 0/.test(trap), trap);
  await config.set({ 'ambush-scares': true, 'group-drain-per-second': '[0]', 'illusions': false, 'grace-seconds': 0,
    'ambush.min-gap-seconds': 1, 'max-per-player': 3, 'live-fraction': 1, 'chance': 0, 'killer-distance': 40 });
  await rcon(`tp Surv1 6 ${Y} 0 -90 0`);
  await rcon('effect clear Surv1');
  await rcon('effect give Surv1 minecraft:instant_health 1 5 true');
  await sleep(300);
  const on = await rcon('horror on');
  check('admin told how many traps are live', /1 of 1 trap spots are live/.test(on), on);
  since = Date.now();
  s1.physicsEnabled = true;
  s1.setControlState('forward', true);
  await sleep(1500);
  s1.setControlState('forward', false);
  await sleep(300);
  s1.physicsEnabled = false;
  const stingsAfterTrap = s1.log.sounds.filter((s) => s.name === 'tipsyvibes:ambush.sting' && s.at >= since).length;
  check('stepping on a live trap fires an ambush', stingsAfterTrap === 1, `${stingsAfterTrap} stings`);
  const hp = await rcon('data get entity Surv1 Health');
  check('ambushes never hurt', parseFloat(hp.replace(/.*data: /, '')) === 20, hp);
  check('ambushes never blind', !/blindness/.test(await rcon('data get entity Surv1 active_effects[{id:"minecraft:blindness"}].id')));

  // Calm stretches top up to the cap of 3, alternating types.
  await config.set({ 'chance': 1, 'seconds': 1 });
  // reload restarted the module: its per-player record is fresh, so the cap applies from here
  since = Date.now();
  const types = [];
  s1._client.on('spawn_entity', (p) => { if (p.type === 83) types.push({ t: 'figure', at: Date.now() }); });
  await sleep(9000);
  const stings = s1.log.sounds.filter((s) => s.name === 'tipsyvibes:ambush.sting' && s.at >= since);
  const flashes = s1.log.titles.filter((t) => t.at >= since && t.type === 'title' && t.text.charCodeAt(0) >= 0xe010);
  check('calm stretches fire ambushes up to max-per-player', stings.length === 3, `${stings.length} ambushes`);
  const seq = stings.map((s) => {
    if (flashes.some((f) => Math.abs(f.at - s.at) < 300)) return 'flash';
    if (types.some((f) => Math.abs(f.at - s.at) < 300)) return 'figure';
    return 'sting';
  });
  check('never the same ambush type twice in a row', seq.every((x, i) => i === 0 || x !== seq[i - 1]), seq.join(' -> '));

  // Grace period: none in the first seconds after /horror on.
  await rcon('horror off');
  await config.set({ 'grace-seconds': 6 });
  await rcon('horror on');
  since = Date.now();
  await sleep(4500);
  check('no ambush during the grace period', s1.log.sounds.filter((s) => s.name === 'tipsyvibes:ambush.sting' && s.at >= since).length === 0);

  // Never inside Imminent.
  await rcon('horror off');
  await config.set({ 'grace-seconds': 0 });
  await rcon(`tp Killer1 9 ${Y} 0`);
  await rcon('horror on');
  since = Date.now();
  await sleep(3500);
  check('no ambush while a killer is Imminent', s1.log.sounds.filter((s) => s.name === 'tipsyvibes:ambush.sting' && s.at >= since).length === 0);

  await config.restore();
  await rcon('horror off');
  await rcon('horror clear');
  await rcon('kill @e[type=mannequin]');
  for (const n of ['Killer1', 'Surv1', 'Surv2']) await rcon(`gamemode survival ${n}`);
  await rcon('team remove horrortest');
  finish([killer, s1, s2]);
})().catch(async (e) => {
  console.error(e);
  await config.restore();
  process.exit(1);
});
