// Phase 6: per-player illusions are seen and heard by one survivor only.
// Run from the project root with the test server up:  node tools/bots/phase6_illusions.js
const { rcon, join, sleep, check, finish } = require('./harness');
const config = require('./config');

const Y = -60;
const figuresSeenBy = (bot) => Object.values(bot.entities).filter((e) => e.name === 'mannequin');
const heardSince = (bot, name, since) => bot.log.sounds.filter((s) => s.name === name && s.at >= since);
const only = (kind) => ({ figure: 0, behind: 0, whisper: 0, scream: 0, [kind]: 100 });

async function weights(kind) {
  const w = only(kind);
  // weights.uneasy.* and weights.broken.* share key names, so write the block directly.
  const fs = require('fs');
  const path = require('path');
  const file = path.join(__dirname, '..', '..', 'testserver', 'plugins', 'PintlandHorror', 'config.yml');
  let text = fs.readFileSync(file, 'utf8');
  text = text.replace(/(\n    broken:\n)((?:      \w+: [^\n]*\n)+)/, `$1${Object.entries(w).map(([k, v]) => `      ${k}: ${v}`).join('\n')}\n`);
  fs.writeFileSync(file, text);
  await rcon('horror reload');
}

(async () => {
  await rcon('horror off');
  await rcon('horror clear');
  await rcon('kill @e[type=mannequin]');
  await rcon('fill -5 -61 -10 60 -50 30 air');
  await rcon('fill -5 -61 -10 60 -61 30 stone');
  const killer = await join('Killer1');
  const s1 = await join('Surv1');
  const s2 = await join('Surv2');
  await rcon('team add horrortest');
  await rcon('team modify horrortest collisionRule never');
  await rcon('team join horrortest Killer1 Surv1 Surv2');
  for (const n of ['Killer1', 'Surv1', 'Surv2']) await rcon(`gamemode adventure ${n}`);
  await rcon('horror add Killer1 killer');
  await rcon('horror add Surv1 player');
  // Surv2 is an untagged bystander: a second survivor would get illusions of their own.
  await rcon(`tp Killer1 400 ${Y} 0`);
  await rcon(`tp Surv1 0 ${Y} 0 -90 0`);   // facing east, down the long platform
  await rcon(`tp Surv2 0 ${Y} 20 180 0`);  // 20 blocks away, can see the corridor

  // Broken sanity fast, illusions every second, figure only.
  // A figure appears roughly where the survivor is looking and vanishes after a second of being
  // stared at, so a narrow look angle keeps it up until the stare check aims at it exactly.
  // Everything is set before effects start: a reload restarts modules and clears figures.
  await weights('figure');
  await config.set({ 'group-drain-per-second': '[100]', 'min-gap-seconds': 6, 'chance-per-second-broken': 5,
    'chance-per-second-uneasy': 0, 'look-angle-degrees': 0.5 });
  await rcon('horror on');
  let t0 = Date.now();
  while (figuresSeenBy(s1).length === 0 && Date.now() - t0 < 10000) await sleep(100);

  const seen1 = figuresSeenBy(s1);
  check('a figure appears for the survivor', seen1.length === 1, `${seen1.length} figures`);
  check('nobody else can see it', figuresSeenBy(s2).length === 0 && figuresSeenBy(killer).length === 0);
  if (seen1.length) {
    const d = seen1[0].position.distanceTo(s1.entity.position);
    check('it stands 6 to 30 blocks down the corridor', d >= 5 && d <= 31, `${d.toFixed(1)} blocks`);
    await s1.look(Math.PI / 2, 0, true); // face west, away from it
    await sleep(1500);
    check('it stays while not looked at', figuresSeenBy(s1).length === 1);
    await s1.lookAt(seen1[0].position.offset(0, 1.5, 0), true);
    await sleep(1500);
    check('it vanishes after being stared at', figuresSeenBy(s1).length === 0);
  }

  // Walking close also makes it vanish. Face east again and wait for the next one.
  await s1.look(-Math.PI / 2, 0, true);
  t0 = Date.now();
  while (figuresSeenBy(s1).length === 0 && Date.now() - t0 < 8000) await sleep(100);
  const second = figuresSeenBy(s1)[0];
  if (second) {
    await s1.look(Math.PI / 2, 0, true);
    await rcon(`tp Surv1 ${Math.round(second.position.x - 8)} ${Y} ${Math.round(second.position.z)} 90 0`);
    await sleep(800);
    check('it vanishes when the survivor gets within 12 blocks', figuresSeenBy(s1).length === 0);
  } else {
    check('a second figure appeared for the walk-up test', false);
  }
  await config.set({ 'chance-per-second-broken': 0, 'min-gap-seconds': 1 });
  check('no figure entities left on the server', /No entity was found/.test(await rcon('kill @e[type=mannequin]')));

  // Sound illusions reach Surv1 only.
  await rcon(`tp Surv1 0 ${Y} 0 -90 0`);
  for (const [kind, sound] of [['behind', 'tipsyvibes:illusion.footstep'], ['whisper', 'tipsyvibes:illusion.whisper'],
    ['scream', 'tipsyvibes:illusion.scream']]) {
    await weights(kind);
    const since = Date.now();
    await config.set({ 'chance-per-second-broken': 5 });
    await sleep(kind === 'behind' ? 3500 : 2200); // footsteps then the thud take about 2 seconds
    await config.set({ 'chance-per-second-broken': 0 });
    check(`${kind}: Surv1 hears it`, heardSince(s1, sound, since).length > 0);
    check(`${kind}: nobody else hears it`, heardSince(s2, sound, since).length === 0 && heardSince(killer, sound, since).length === 0);
    if (kind === 'behind') {
      const step = heardSince(s1, sound, since)[0];
      check('behind: footsteps come from behind', step && step.x < s1.entity.position.x, step ? `x=${step.x}` : 'none');
      check('behind: then a distant thud', heardSince(s1, 'tipsyvibes:illusion.thud', since).length > 0);
    }
  }

  // Nothing while a killer is Imminent.
  await weights('whisper');
  await rcon(`tp Killer1 3 ${Y} 0`);
  await sleep(800);
  let since = Date.now();
  await config.set({ 'chance-per-second-broken': 5 });
  await sleep(3000);
  check('no illusions while a killer is Imminent', heardSince(s1, 'tipsyvibes:illusion.whisper', since).length === 0);

  // Nothing at normal sanity.
  await rcon('horror off');
  await config.set({ 'group-drain-per-second': '[0]' });
  await rcon(`tp Killer1 400 ${Y} 0`);
  await rcon('horror on');
  since = Date.now();
  await sleep(3000);
  check('no illusions at normal sanity', heardSince(s1, 'tipsyvibes:illusion.whisper', since).length === 0
    && figuresSeenBy(s1).length === 0);

  await config.restore();
  await rcon('horror off');
  await rcon('horror clear');
  for (const n of ['Killer1', 'Surv1', 'Surv2']) await rcon(`gamemode survival ${n}`);
  await rcon('team remove horrortest');
  finish([killer, s1, s2]);
})().catch(async (e) => {
  console.error(e);
  await config.restore();
  process.exit(1);
});
