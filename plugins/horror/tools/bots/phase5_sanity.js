// Phase 5: one-way sanity drain by group size, and static that lies within the fairness limits.
// Uses sped-up rates (written to the test server's config.yml and restored afterwards).
// Run from the project root with the test server up:  node tools/bots/phase5_sanity.js
const { rcon, join, sleep, check, finish } = require('./harness');
const config = require('./config');

const Y = -60;
const sanityOf = async (name) => {
  const m = (await rcon('horror roster')).match(new RegExp(`${name} player\\s+online(?: caught)? sanity (\\d+)`));
  return m ? parseInt(m[1], 10) : NaN;
};
const staticPackets = (bot, since) =>
  bot.log.sounds.filter((s) => s.at >= since && s.name.startsWith('tipsyvibes:static')).map((s) => s.at);
/** Longest silence between static packets in [since, until]. */
function longestGap(times, since, until) {
  const pts = [since, ...times.filter((t) => t >= since && t <= until), until].sort((a, b) => a - b);
  let gap = 0;
  for (let i = 1; i < pts.length; i++) gap = Math.max(gap, pts[i] - pts[i - 1]);
  return gap;
}

(async () => {
  await rcon('horror off');
  await rcon('horror clear');
  await rcon('fill -5 -61 -5 60 -50 30 air');
  await rcon('fill -5 -61 -5 60 -61 30 stone');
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

  // Killer parked far away, survivors apart: both alone.
  await rcon(`tp Killer1 300 ${Y} 0`);
  await rcon(`tp Surv1 0 ${Y} 0`);
  await rcon(`tp Surv2 0 ${Y} 25`);
  await config.set({ 'group-drain-per-second': '[10, 4, 1]', 'killer-drain-per-second': 10, 'hit-damage-fraction-of-max': 1,
    'burst-chance-per-second-uneasy': 0, 'burst-chance-per-second-broken': 0, 'dropout-chance-per-second': 0 });
  await rcon('horror on');
  await sleep(500);
  const start = await sanityOf('Surv1');
  check('sanity starts at 100', start === 100, `${start}`);
  await sleep(3200);
  const alone = await sanityOf('Surv1');
  check('sanity drains fast when alone', alone <= 75 && alone >= 50, `${start} -> ${alone}`);

  await rcon(`tp Surv2 3 ${Y} 0`);
  let t0 = Date.now();
  await sleep(3000);
  const together = await sanityOf('Surv1');
  const pairRate = (alone - together) / ((Date.now() - t0) / 1000);
  check('in a pair it never goes back up', together < alone, `${alone} -> ${together}`);
  check('in a pair it drains slower than alone', pairRate > 1 && pairRate < 7, `${pairRate.toFixed(1)} per second (alone: 10)`);

  // Teammate caught nearby (one hit catches in this test).
  await rcon(`tp Surv2 0 ${Y} 20`);
  await config.set({ 'group-drain-per-second': '[0]', 'killer-drain-per-second': 0 });
  await sleep(1200);
  const beforeCatch = await sanityOf('Surv1');
  await rcon(`tp Killer1 2 ${Y} 20 90 0`);
  await sleep(600);
  const t = killer.players.Surv2.entity;
  await killer.lookAt(t.position.offset(0, 1.5, 0), true);
  killer.attack(t);
  await sleep(700);
  const afterCatch = await sanityOf('Surv1');
  check('watching a teammate get caught costs sanity', beforeCatch - afterCatch === 15, `${beforeCatch} -> ${afterCatch}`);
  await rcon(`tp Killer1 300 ${Y} 0`);
  await sleep(2500);

  // Broken sanity, no killer in range: false bursts.
  await config.set({ 'group-drain-per-second': '[40]' });
  await sleep(2500);
  check('sanity can be driven to broken', (await sanityOf('Surv1')) < 30, `${await sanityOf('Surv1')}`);
  await config.set({ 'burst-chance-per-second-broken': 2 });
  let since = Date.now();
  await sleep(3000);
  check('broken sanity: false static bursts with no killer near', staticPackets(s1, since).length > 0,
    `${staticPackets(s1, since).length} static packets`);
  await config.set({ 'burst-chance-per-second-broken': 0 });

  // Broken sanity, killer Close: dropouts, each at most 3 seconds.
  await config.set({ 'dropout-chance-per-second': 3 });
  await rcon(`tp Killer1 9 ${Y} 0`);
  since = Date.now();
  await sleep(8000);
  const gapClose = longestGap(staticPackets(s1, since), since + 500, Date.now());
  check('broken sanity: static drops out with a killer Close', gapClose > 1300, `longest silence ${gapClose} ms`);
  check('dropouts never last longer than 3 seconds', gapClose < 3000 + 1100, `longest silence ${gapClose} ms`);

  // Same, but Imminent: never drops out.
  await rcon(`tp Killer1 2 ${Y} 0`);
  await sleep(1200);
  since = Date.now();
  await sleep(6000);
  const gapImminent = longestGap(staticPackets(s1, since), since, Date.now());
  check('no dropouts while a killer is Imminent', gapImminent <= 1100, `longest silence ${gapImminent} ms`);

  // Back at full sanity (a fresh run), no killer: the static never lies, however high the odds.
  await rcon('horror off');
  await config.set({ 'group-drain-per-second': '[0]', 'burst-chance-per-second-uneasy': 5,
    'burst-chance-per-second-broken': 5, 'dropout-chance-per-second': 5 });
  await rcon(`tp Killer1 300 ${Y} 0`);
  await rcon('horror on');
  await sleep(500);
  since = Date.now();
  await sleep(3000);
  check('normal sanity: no false static', staticPackets(s1, since).length === 0 && (await sanityOf('Surv1')) >= 60,
    `${staticPackets(s1, since).length} packets at sanity ${await sanityOf('Surv1')}`);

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
