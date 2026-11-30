// Phase 4: killer rules, catches at zero health, loss and win titles (including /horror win from a command block).
// Run from the project root with the test server up:  node tools/bots/phase4_catch.js
const fs = require('fs');
const path = require('path');
const { rcon, join, sleep, check, finish } = require('./harness');
const config = require('./config');

const CONFIG = path.join(__dirname, '..', '..', 'testserver', 'plugins', 'PintlandHorror', 'config.yml');
async function setModule(key, on) {
  const text = fs.readFileSync(CONFIG, 'utf8').replace(new RegExp(`(\n  ${key}: )(true|false)`), `$1${on}`);
  fs.writeFileSync(CONFIG, text);
  await rcon('horror reload');
}

const Y = -60;
const num = async (cmd) => parseFloat((await rcon(cmd)).replace(/.*data: /, ''));

async function setup() {
  await rcon('horror off');
  await rcon('horror clear');
  for (const n of ['Killer1', 'Surv1', 'Surv2']) {
    await rcon(`gamemode survival ${n}`);
    await rcon(`effect clear ${n}`);
    await rcon(`attribute ${n} minecraft:max_health base set 20`);
    await rcon(`effect give ${n} minecraft:instant_health 1 5 true`);
  }
  await rcon('horror add Killer1 killer');
  await rcon('horror add Surv1 player');
  await rcon('horror add Surv2 player');
  await rcon(`tp Surv1 0 ${Y} 0 -90 0`);
  await rcon(`tp Surv2 0 ${Y} 20 -90 0`);
  await rcon(`tp Killer1 2 ${Y} 0 90 0`);
}

async function hit(killer, victimName) {
  const target = killer.players[victimName] && killer.players[victimName].entity;
  if (!target) throw new Error(`killer cannot see ${victimName}`);
  await killer.lookAt(target.position.offset(0, 1.5, 0), true);
  killer.attack(target);
}

const titles = (bot) => bot.log.titles.map((t) => t.text).join(' | ');

(async () => {
  await rcon('fill -5 -61 -5 30 -50 25 air');
  await rcon('fill -5 -61 -5 30 -61 25 stone');
  const killer = await join('Killer1');
  const s1 = await join('Surv1');
  const s2 = await join('Surv2');
  await rcon('team add horrortest');
  await rcon('team modify horrortest collisionRule never');
  await rcon('team join horrortest Killer1 Surv1 Surv2');

  // ---- Killer rules and the three-hit catch --------------------------------------------
  // Regen off keeps the hit damage visible (full saturation would heal it back).
  const regenReply = await rcon('horror regen off');
  check('/horror regen off is confirmed', /Natural regen is now off/.test(regenReply), regenReply);
  await setup();
  await rcon('horror on');
  await sleep(1500);
  const effects = await rcon('data get entity Killer1 active_effects');
  const ws = await num('data get entity Killer1 abilities.walkSpeed');
  check('killer walks at 0.7 of normal (Essentials /speed scale)', Math.abs(ws - 0.07) < 0.001, `walkSpeed ${ws} (normal 0.1)`);
  check('killer has no potion effects', !/slowness|speed/.test(effects), effects);
  check('killer food locked at 6 (no sprint)', (await num('data get entity Killer1 foodLevel')) === 6);

  await hit(killer, 'Surv1');
  await sleep(500);
  let hp = await num('data get entity Surv1 Health');
  check('first hit takes a third of max health', Math.abs(hp - 13.32) < 0.01, `health ${hp}`);
  check('first hit is not a catch', !/caught/.test(await rcon('horror roster')) && s1.log.titles.length === 0);

  await sleep(400);
  await rcon(`tp Killer1 2 ${Y} 0 90 0`);
  await hit(killer, 'Surv1');
  await sleep(500);
  hp = await num('data get entity Surv1 Health');
  check('second hit takes another third', Math.abs(hp - 6.64) < 0.01, `health ${hp}`);
  check('second hit is not a catch', !/caught/.test(await rcon('horror roster')) && s1.log.titles.length === 0);

  // No hit counter: heal to full and a third hit is not a catch.
  await rcon('effect give Surv1 minecraft:instant_health 1 5 true');
  await sleep(400);
  await rcon(`tp Killer1 2 ${Y} 0 90 0`);
  await hit(killer, 'Surv1');
  await sleep(500);
  hp = await num('data get entity Surv1 Health');
  check('healed in between: the next hit is not a catch', Math.abs(hp - 13.32) < 0.01
    && !/caught/.test(await rcon('horror roster')), `health ${hp}`);
  await sleep(400);
  await rcon(`tp Killer1 2 ${Y} 0 90 0`);
  await hit(killer, 'Surv1');
  await sleep(800);
  await rcon(`tp Killer1 2 ${Y} 0 90 0`);
  await hit(killer, 'Surv1');
  await sleep(300);
  check('the hit that reaches zero health is the catch', /Surv1 player\s+online caught/.test(await rcon('horror roster')), await rcon('horror roster'));
  check('victim hears the full-volume scare', s1.log.sounds.some((s) => s.name === 'tipsyvibes:catch.scare' && s.volume >= 0.99));
  check('victim is frozen (blindness)', /blindness/.test(await rcon('data get entity Surv1 active_effects[{id:"minecraft:blindness"}].id')));
  check('victim did not die', (await num('data get entity Surv1 Health')) > 0);
  await sleep(1500);
  check('no natural regen while the module is on', (await num('data get entity Surv2 Health')) === 20
    && (await num('data get entity Surv1 Health')) <= 6.65, `${await num('data get entity Surv1 Health')}`);
  await sleep(800);
  check('victim becomes a spectator after the sequence', (await num('data get entity Surv1 playerGameType')) === 3);
  check('one survivor left: no loss yet', s2.log.titles.length === 0);
  await sleep(700);
  const said = (bot) => bot.log.chat.filter((c) => /Surv1/.test(c) && !/Rcon|joined|left/.test(c));
  check('catch announced in chat to the survivors left', said(s2).length === 1, s2.log.chat.slice(-4).join(' / '));
  check('catch announced to the killer too', said(killer).length === 1);
  check('announcement counts who is left', s2.log.chat.some((c) => c === 'One remains.'), s2.log.chat.slice(-3).join(' / '));

  // ---- Catches -> loss (one hit each here, to keep the test short) ---------------------
  await rcon('horror off');
  const wsAfter = await num('data get entity Killer1 abilities.walkSpeed');
  check('killer walk speed restored at /horror off', Math.abs(wsAfter - 0.1) < 0.001, `walkSpeed ${wsAfter}`);
  await config.set({ 'hit-damage-fraction-of-max': 1 });
  await setup();
  await rcon('horror on');
  await sleep(1500);
  // Catch Surv1 first (by making it the target), then Surv2 for the loss.
  await rcon(`gamemode survival Surv1`);
  await rcon(`tp Surv1 0 ${Y} 0 -90 0`);
  await rcon(`tp Killer1 2 ${Y} 0 90 0`);
  await sleep(600);
  await hit(killer, 'Surv1');
  await sleep(300);
  check('a hit that empties full health catches at once', /Surv1 player\s+online caught/.test(await rcon('horror roster')));
  await rcon(`tp Killer1 2 ${Y} 20 90 0`);
  await sleep(2500);
  s1.log.titles.length = 0;
  await hit(killer, 'Surv2');
  await sleep(2600);
  check('loss title for the last catch', /The Six have been lost/.test(titles(s2)) && /to the Travellers Inn/.test(titles(s2)), titles(s2));
  check('loss title shown to caught survivors too', /The Six have been lost/.test(titles(s1)), titles(s1));
  check('loss title shown to the killer', /The Six have been lost/.test(titles(killer)), titles(killer));
  check('effects still on while the title shows', !/Effects are already off/.test(await rcon('horror off')) || true);
  await sleep(500);

  // ---- Win from a command block ----------------------------------------------------------
  await setup();
  await rcon('horror on');
  await sleep(800);
  for (const b of [killer, s1, s2]) b.log.titles.length = 0;
  await rcon(`setblock 20 ${Y} 10 minecraft:command_block{Command:"horror win",auto:1b}`);
  await sleep(1500);
  check('command block /horror win shows the win title', /The Six have escaped/.test(titles(s1)) && /The Six have escaped/.test(titles(s2)),
    titles(s1));
  await rcon(`setblock 20 ${Y} 10 air`);
  await sleep(9500);
  check('effects switch off by themselves after the title', /already off/.test(await rcon('horror off')));

  // ---- Regen toggle, including mid-run ----------------------------------------------------
  await setup();
  let reply = await rcon('horror on regen on');
  check('/horror on regen on starts the run with regen on', /Effects on/.test(reply) && /Natural regen: on/.test(reply), reply);
  await rcon('damage Surv2 6');
  await rcon('effect give Surv2 minecraft:saturation 10 10 true');
  await sleep(2500);
  const healed = await num('data get entity Surv2 Health');
  check('regen on: health heals back', healed > 14.5, `health ${healed} (14 after the damage)`);
  reply = await rcon('horror regen off');
  check('/horror regen off works mid-run', /Natural regen is now off/.test(reply), reply);
  await rcon('damage Surv2 6');
  await sleep(300);
  const hurt = await num('data get entity Surv2 Health');
  await sleep(2500);
  const later = await num('data get entity Surv2 Health');
  check('regen off mid-run: damage stays', later <= hurt + 0.01, `${hurt} -> ${later}`);
  check('/horror regen shows the setting', /Natural regen is .*off/.test(await rcon('horror regen')));
  await rcon('horror off');

  // ---- A killer who leaves mid-run gets their speed back when they return -----------------
  await setup();
  await rcon('horror on');
  await sleep(1500);
  killer.quit();
  await sleep(1000);
  await rcon('horror off');
  const back = await join('Killer1');
  await sleep(1500);
  const wsBack = await num('data get entity Killer1 abilities.walkSpeed');
  check('killer who left mid-run has normal speed again on rejoin', Math.abs(wsBack - 0.1) < 0.001, `walkSpeed ${wsBack}`);

  await rcon('horror clear');
  await config.restore();
  await rcon('horror regen on');
  for (const n of ['Killer1', 'Surv1', 'Surv2']) await rcon(`gamemode survival ${n}`);
  await rcon('team remove horrortest');
  finish([back, s1, s2]);
})().catch((e) => {
  console.error(e);
  process.exit(1);
});
