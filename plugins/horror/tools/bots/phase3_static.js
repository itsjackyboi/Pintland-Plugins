// Phase 3: proximity static tiers, line-of-sight softening, range multiplier, killer footsteps.
// Run from the project root with the test server up:  node tools/bots/phase3_static.js
const { rcon, join, sleep, check, finish } = require('./harness');
const config = require('./config');

const Y = -60; // standing height on the default superflat world

/** Sounds the survivor received in the last `ms` milliseconds, grouped by name with the max volume. */
function heard(bot, ms) {
  const since = Date.now() - ms;
  const out = {};
  for (const s of bot.log.sounds) {
    if (s.at >= since) out[s.name] = Math.max(out[s.name] || 0, s.volume);
  }
  return out;
}

async function place(name, x, z) {
  await rcon(`tp ${name} ${x} ${Y} ${z} 90 0`);
}

/** Survivor at the origin, killer x blocks east. Both re-placed so neither can drift. */
async function arrange(x) {
  await place('Surv1', 0, 0);
  await place('Killer1', x, 0);
}

(async () => {
  await rcon('horror off');
  await rcon('horror clear');
  await rcon('fill -5 -61 -5 80 -50 5 air');
  await rcon('fill -5 -61 -5 80 -61 5 stone');
  const killer = await join('Killer1');
  const surv = await join('Surv1');
  await rcon('gamemode adventure Killer1');
  await rcon('gamemode adventure Surv1');
  // Test-only: stop the bots pushing each other around.
  await rcon('team add horrortest');
  await rcon('team modify horrortest collisionRule never');
  await rcon('team join horrortest Killer1 Surv1');
  await rcon('horror add Killer1 killer');
  await rcon('horror add Surv1 player');
  await place('Surv1', 0, 0);
  await place('Killer1', 70, 0);
  await rcon('horror on');
  await sleep(1500);

  check('no static when the killer is out of range', Object.keys(heard(surv, 1000)).every((n) => !n.includes('static')),
    JSON.stringify(heard(surv, 1000)));

  const tiers = [
    { x: 32, want: ['tipsyvibes:static.hiss'], not: ['tipsyvibes:static.crackle', 'tipsyvibes:static.harsh'], label: 'Far: faint hiss' },
    { x: 18, want: ['tipsyvibes:static.hiss', 'tipsyvibes:static.crackle'], not: ['tipsyvibes:static.harsh'], label: 'Mid: hiss + crackle' },
    { x: 8, want: ['tipsyvibes:static.crackle', 'tipsyvibes:static.harsh'], not: ['tipsyvibes:static.hiss'], label: 'Close: crackle + harsh' },
    { x: 3, want: ['tipsyvibes:static.harsh', 'tipsyvibes:heartbeat'], not: ['tipsyvibes:static.hiss', 'tipsyvibes:static.crackle'], label: 'Imminent: harsh + heartbeat' },
  ];
  const volumes = [];
  for (const t of tiers) {
    await arrange(t.x);
    await sleep(2200);
    const h = heard(surv, 1500);
    const ok = t.want.every((n) => n in h) && t.not.every((n) => !(n in h));
    check(t.label, ok, JSON.stringify(h));
    volumes.push(h);
  }
  check('harsh static is louder at Imminent than at Close',
    (volumes[3]['tipsyvibes:static.harsh'] || 0) > (volumes[2]['tipsyvibes:static.harsh'] || 0),
    `${volumes[2]['tipsyvibes:static.harsh']} -> ${volumes[3]['tipsyvibes:static.harsh']}`);

  // Heartbeat speeds up: count beats over 3 seconds at Imminent vs Far.
  await arrange(3);
  await sleep(3000);
  const fastBeats = surv.log.sounds.filter((s) => s.name === 'tipsyvibes:heartbeat' && s.at > Date.now() - 3000).length;
  await arrange(35);
  await sleep(3000);
  const slowBeats = surv.log.sounds.filter((s) => s.name === 'tipsyvibes:heartbeat' && s.at > Date.now() - 3000).length;
  check('heartbeat is faster up close', fastBeats > slowBeats, `${slowBeats} beats far vs ${fastBeats} close in 3s`);

  // A wall between them softens the static.
  await arrange(18);
  await sleep(2000);
  const open = heard(surv, 1200)['tipsyvibes:static.crackle'];
  await rcon('fill 9 -60 -3 9 -55 3 stone');
  await sleep(2000);
  const walled = heard(surv, 1200)['tipsyvibes:static.crackle'];
  check('a wall softens the static', walled < open, `${open} open vs ${walled} walled`);
  await rcon('fill 9 -60 -3 9 -55 3 air');

  // Killers hear none of it.
  check('the killer hears no static', killer.log.sounds.every((s) => !s.name.includes('static') && s.name !== 'tipsyvibes:heartbeat'),
    [...new Set(killer.log.sounds.map((s) => s.name))].join(','));

  // Killer footsteps: walk the killer toward the survivor and listen for thuds.
  await arrange(30);
  await sleep(800);
  surv.log.sounds.length = 0;
  await killer.lookAt(surv.entity.position.offset(0, 1.6, 0), true);
  killer.physicsEnabled = true;
  killer.setControlState('forward', true);
  await sleep(2500);
  killer.setControlState('forward', false);
  killer.physicsEnabled = false;
  await sleep(300);
  const thuds = surv.log.sounds.filter((s) => s.name === 'tipsyvibes:killer.phantom_step').length;
  check('killer steps thud for the survivor', thuds >= 3, `${thuds} thuds while walking`);

  // The range multiplier stretches the tiers: at 1.4, 50 blocks is Far.
  await config.set({ 'static-range-multiplier': 1.4 });
  await arrange(50);
  await sleep(2000);
  check('static-range-multiplier stretches the range', 'tipsyvibes:static.hiss' in heard(surv, 1200), JSON.stringify(heard(surv, 1200)));
  await config.restore();
  await sleep(500);
  await arrange(50);
  await sleep(2000);
  check('at 1.0, 50 blocks is out of range', Object.keys(heard(surv, 1200)).every((n) => !n.includes('static')), JSON.stringify(heard(surv, 1200)));

  await rcon('horror off');
  await sleep(600);
  surv.log.sounds.length = 0;
  await sleep(1500);
  check('effects off: silence', surv.log.sounds.filter((s) => s.name.startsWith('tipsyvibes:')).length === 0,
    JSON.stringify(heard(surv, 1500)));
  await rcon('horror clear');
  await rcon('team remove horrortest');
  finish([killer, surv]);
})().catch((e) => {
  console.error(e);
  process.exit(1);
});
