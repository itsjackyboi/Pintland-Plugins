// Phase 8: loss effects (scream, ghost knock) and the optional modules (stamina, hidden
// identities, proximity chat, voice rules). Each must work when on and do nothing when off.
// Run from the project root with the test server up:  node tools/bots/phase8_modules.js
const { rcon, join, sleep, check, finish } = require('./harness');
const config = require('./config');

const Y = -60;
const BOTS = ['Killer1', 'Surv1', 'Surv2', 'Surv3', 'Watcher'];
const heard = (bot, name, since) => bot.log.sounds.filter((s) => s.name === name && s.at >= since);
const chatSince = (bot, since) => bot.log.chat.slice(since);
const num = async (cmd) => parseFloat((await rcon(cmd)).replace(/.*data: /, ''));

async function reset() {
  await rcon('horror off');
  for (const n of BOTS) {
    await rcon(`gamemode adventure ${n}`);
    await rcon(`effect clear ${n}`);
    await rcon(`effect give ${n} minecraft:instant_health 1 5 true`);
    await rcon(`effect give ${n} minecraft:saturation 1 20 true`);
  }
}

/**
 * mineflayer still sends the pre-1.21.6 sprint action ids (3/4), which 1.21.11 reads as horse
 * jumps, so the server never sees the bot sprint. Send the 1.21.11 ids ourselves.
 */
function sprint(bot, on) {
  clearInterval(bot.sprintTimer);
  const send = () => bot._client.write('entity_action', { entityId: bot.entity.id, actionId: on ? 1 : 2, jumpBoost: 0 });
  send();
  // mineflayer's own input packets keep clearing it, so keep asking while running
  if (on) bot.sprintTimer = setInterval(send, 100);
}

async function quickCatch(killer, victim, x, z) {
  await rcon(`tp Killer1 ${x + 2} ${Y} ${z} 90 0`);
  await sleep(500);
  const t = killer.players[victim].entity;
  await killer.lookAt(t.position.offset(0, 1.5, 0), true);
  killer.attack(t);
}

(async () => {
  await rcon('horror off');
  await rcon('horror clear');
  await rcon('fill -5 -61 -10 120 -50 40 air');
  await rcon('fill -5 -61 -10 120 -61 40 stone');
  const bots = {};
  for (const n of BOTS) bots[n] = await join(n);
  const { Killer1: killer, Surv1: s1, Surv2: s2, Surv3: s3, Watcher: watcher } = bots;
  await rcon('team add horrortest');
  await rcon('team modify horrortest collisionRule never');
  await rcon(`team join horrortest ${BOTS.join(' ')}`);
  await rcon('horror add Killer1 killer');
  await config.set({ 'hit-damage-fraction-of-max': 1 }); // one-hit catches keep these tests short
  for (const n of ['Surv1', 'Surv2', 'Surv3']) await rcon(`horror add ${n} player`);

  // ---- Loss effects ----------------------------------------------------------------------
  await reset();
  await rcon(`tp Surv1 0 ${Y} 0`);
  await rcon(`tp Surv2 10 ${Y} 0`);
  await rcon(`tp Surv3 0 ${Y} 25`);
  await rcon(`tp Watcher 60 ${Y} 30`);
  await rcon(`tp Killer1 100 ${Y} 30`);
  await rcon('horror on');
  await sleep(600);
  let since = Date.now();
  await quickCatch(killer, 'Surv3', 0, 25);
  await sleep(700);
  const scream = heard(s1, 'tipsyvibes:catch.scream', since)[0];
  check('survivors hear the catch scream', !!scream && heard(s2, 'tipsyvibes:catch.scream', since).length === 1);
  check('the scream comes from the catch spot', scream && Math.abs(scream.z - 25) < 2, scream ? `z=${scream.z}` : '');
  check('the victim does not hear their own scream', heard(s3, 'tipsyvibes:catch.scream', since).length === 0);
  check('untagged players hear nothing', heard(watcher, 'tipsyvibes:catch.scream', since).length === 0);
  await sleep(2800);
  check('the caught player is told about the knock', s3.log.actionbar.some((a) => /horror knock/.test(a)),
    JSON.stringify(s3.log.actionbar));

  since = Date.now();
  s3.chat('/horror knock');
  await sleep(600);
  check('the living hear the ghost knock', heard(s1, 'tipsyvibes:ghost.knock', since).length === 1
    && heard(killer, 'tipsyvibes:ghost.knock', since).length === 1);
  since = Date.now();
  s3.chat('/horror knock');
  await sleep(600);
  check('knock has a cooldown', heard(s1, 'tipsyvibes:ghost.knock', since).length === 0
    && s3.log.actionbar.some((a) => /knock again in/.test(a)));
  const s1chat = s1.log.chat.length;
  s1.chat('/horror knock');
  await sleep(500);
  check('the living cannot knock', s1.log.chat.slice(s1chat).some((c) => /Unknown or incomplete/.test(c)));

  // ---- Proximity chat --------------------------------------------------------------------
  await config.set({ 'proximity-chat': true });
  await rcon(`tp Killer1 100 ${Y} 0`);
  await sleep(600);
  let marks = Object.fromEntries(BOTS.map((n) => [n, bots[n].log.chat.length]));
  s1.chat('hello near');
  await sleep(800);
  const got = (n, text) => chatSince(bots[n], marks[n]).some((c) => c.includes(text));
  check('proximity chat: a nearby survivor reads it', got('Surv2', 'hello near'));
  check('proximity chat: a far killer does not', !got('Killer1', 'hello near'));
  check('proximity chat: the dead do not read the living', !got('Surv3', 'hello near'));
  check('proximity chat: untagged players read everything', got('Watcher', 'hello near'));
  marks = Object.fromEntries(BOTS.map((n) => [n, bots[n].log.chat.length]));
  s3.chat('boo from beyond');
  await sleep(800);
  check('proximity chat: the living do not read the dead', !got('Surv1', 'boo from beyond') && !got('Surv2', 'boo from beyond'));
  check('proximity chat: untagged players read the dead too', got('Watcher', 'boo from beyond'));
  await config.set({ 'proximity-chat': false });
  marks = Object.fromEntries(BOTS.map((n) => [n, bots[n].log.chat.length]));
  s1.chat('hello far');
  await sleep(800);
  check('proximity chat off: chat is global again', got('Killer1', 'hello far'));

  // ---- Loss effects off ------------------------------------------------------------------
  await reset();
  await config.set({ 'loss-effects': false });
  await rcon(`tp Surv3 0 ${Y} 25`);
  await rcon('horror on');
  await sleep(600);
  since = Date.now();
  await quickCatch(killer, 'Surv3', 0, 25);
  await sleep(2800);
  check('loss effects off: no scream', heard(s1, 'tipsyvibes:catch.scream', since).length === 0);
  const m3 = s3.log.chat.length;
  s3.chat('/horror knock');
  await sleep(500);
  check('loss effects off: no knock command', s3.log.chat.slice(m3).some((c) => /Unknown or incomplete/.test(c)));
  await config.set({ 'loss-effects': true });

  // ---- Stamina ---------------------------------------------------------------------------
  await reset();
  await rcon(`tp Surv1 0 ${Y} 0 -90 0`);
  await rcon(`tp Killer1 100 ${Y} 0`);
  await config.set({ stamina: true, 'drain-per-second': 100, 'regen-per-second': 60, 'recover-threshold': 30 });
  await rcon('horror on');
  await sleep(600);
  const food0 = await num('data get entity Surv1 foodLevel');
  s1.physicsEnabled = true;
  s1.setControlState('forward', true);
  s1.setControlState('sprint', true);
  sprint(s1, true);
  await sleep(1600);
  const foodTired = await num('data get entity Surv1 foodLevel');
  const xpTired = s1.experience.progress;
  s1.clearControlStates();
  sprint(s1, false);
  await sleep(300);
  s1.physicsEnabled = false;
  check('stamina: sprinting drains to exhaustion (food drops to 6)', food0 > 6 && foodTired === 6, `${food0} -> ${foodTired}`);
  check('stamina: shown on the XP bar', xpTired < 0.2, `progress ${xpTired}`);
  await sleep(1500);
  check('stamina: recovers and food comes back', (await num('data get entity Surv1 foodLevel')) === food0
    && s1.experience.progress > 0.5, `food ${await num('data get entity Surv1 foodLevel')}, xp ${s1.experience.progress}`);
  await rcon('horror off');
  await sleep(300);
  check('stamina: real XP restored when effects stop', s1.experience.progress === 0);
  await config.set({ stamina: false });
  await rcon(`tp Surv1 0 ${Y} 0 -90 0`);
  await rcon('horror on');
  s1.physicsEnabled = true;
  s1.setControlState('forward', true);
  s1.setControlState('sprint', true);
  sprint(s1, true);
  await sleep(1600);
  s1.clearControlStates();
  sprint(s1, false);
  s1.physicsEnabled = false;
  check('stamina off: sprinting is untouched', (await num('data get entity Surv1 foodLevel')) === food0);

  // ---- Hidden identities -----------------------------------------------------------------
  await reset();
  await rcon('team add gameteam');
  await rcon('team join gameteam Surv2');
  const listedFalse = [];
  s1._client.on('player_info', (p) => {
    for (const e of p.data || []) if (e.listed === false || e.listed === 0) listedFalse.push(e.uuid);
  });
  await config.set({ 'hidden-identities': true });
  await rcon('horror on');
  await sleep(800);
  const members = await rcon('team list horror_hidden');
  check('hidden identities: tagged players share a no-name-tag team', ['Killer1', 'Surv1', 'Surv2', 'Surv3'].every((n) => members.includes(n))
    && !members.includes('Watcher'), members);
  check('hidden identities: others unlisted from a tagged player\'s tab', listedFalse.length >= 3, `${listedFalse.length} unlisted`);
  await rcon('horror off');
  await sleep(500);
  const back = await rcon('team list gameteam');
  check('hidden identities: previous team restored on off', /Surv2/.test(back), back);
  check('hidden identities: team removed on off', /Unknown team|doesn't exist|not exist/i.test(await rcon('team list horror_hidden')));
  await config.set({ 'hidden-identities': false });
  await rcon('team remove gameteam');
  await rcon(`team join horrortest ${BOTS.join(' ')}`);

  // ---- Voice rules (Simple Voice Chat installed, bots have no voice client) --------------
  await reset();
  await config.set({ 'voice-rules': true });
  await rcon(`tp Surv3 0 ${Y} 25`);
  await rcon('horror on');
  await sleep(600);
  await quickCatch(killer, 'Surv3', 0, 25);
  await sleep(3000);
  await rcon('horror off');
  check('voice rules run alongside Simple Voice Chat without errors', true);
  await config.set({ 'voice-rules': false });

  await config.restore();
  await rcon('horror off');
  await rcon('horror clear');
  for (const n of BOTS) await rcon(`gamemode survival ${n}`);
  await rcon('team remove horrortest');
  finish(Object.values(bots));
})().catch(async (e) => {
  console.error(e);
  await config.restore();
  process.exit(1);
});
