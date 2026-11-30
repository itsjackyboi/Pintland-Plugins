// Figures in tight spaces: real 3x3 hallways with carpet and redstone floors, walls and dead ends.
// Run from the project root with the test server up:  node tools/bots/hallways.js
const { rcon, join, sleep, check, finish } = require('./harness');
const config = require('./config');

const MANNEQUIN = 83;
const CARPET_Y = -60 + 0.0625;

/** A hollow stone box whose inside is x1..x2, y -60..-58, z1..z2, with a carpet floor. */
async function hall(x1, x2, z1, z2) {
  await rcon(`fill ${x1 - 1} -61 ${z1 - 1} ${x2 + 1} -57 ${z2 + 1} stone`);
  await rcon(`fill ${x1} -60 ${z1} ${x2} -58 ${z2} air`);
  await rcon(`fill ${x1} -60 ${z1} ${x2} -60 ${z2} yellow_carpet`);
}

(async () => {
  await rcon('horror off');
  await rcon('horror clear');
  await rcon('forceload add 90 90 150 120');
  await rcon('fill 90 -61 90 150 -50 120 air');
  await hall(101, 124, 101, 103); // long hallway A
  await hall(101, 124, 106, 108); // hallway B, parallel to A behind a 2-thick wall
  await hall(131, 134, 101, 103); // dead end, 4 long
  // Hallway C: stone floor covered in redstone dust, with a torch and a repeater on it.
  await rcon('fill 100 -61 110 125 -57 114 stone');
  await rcon('fill 101 -60 111 124 -58 113 air');
  await rcon('fill 101 -60 111 124 -60 113 redstone_wire');
  await rcon('setblock 112 -60 111 redstone_torch');
  await rcon('setblock 116 -60 113 repeater');
  await rcon('fill 140 -61 100 142 -57 102 stone');
  await rcon('fill 141 -60 101 141 -59 101 air'); // a 1x1 cell

  await rcon('op HallBot');
  const bot = await join('HallBot');
  await rcon('gamemode adventure HallBot');
  await sleep(3000); // let the server settle after the fills
  const spawns = [];
  bot._client.on('spawn_entity', (p) => { if (p.type === MANNEQUIN) spawns.push({ x: p.x, y: p.y, z: p.z, at: Date.now() }); });
  const chatAfter = (i) => bot.log.chat.slice(i).join(' / ');
  const spot = async (x, z, yaw) => {
    await rcon(`tp HallBot ${x} ${CARPET_Y} ${z} ${yaw} 0`);
    await sleep(500);
  };
  const run = async (cmd) => {
    const mark = bot.log.chat.length;
    const from = spawns.length;
    bot.chat(`/horrortest ${cmd}`);
    // Wait for the reply, not a fixed time: the server can lag right after building the hallways.
    for (let i = 0; i < 80 && !bot.log.chat.slice(mark).some((c) => c.startsWith('[test]')); i++) await sleep(50);
    await sleep(200);
    await rcon('kill @e[type=mannequin]');
    await sleep(100);
    return { fig: spawns[from], text: chatAfter(mark) };
  };
  const inA = (f) => f && f.z >= 101 && f.z <= 104 && f.x >= 101 && f.x <= 125;

  // ---- The illusion figure, down a hallway ---------------------------------------------
  await spot(103.5, 102.5, -90);
  let r = await run('illusion figure');
  check('looking straight down a 3x3 hallway: figure appears', !!r.fig, r.text);
  check('it stands inside the hallway', inA(r.fig), JSON.stringify(r.fig));
  check('it stands on the carpet, not floating or sunk', r.fig && Math.abs(r.fig.y - CARPET_Y) < 0.01, JSON.stringify(r.fig));
  check('it stands far down the hallway', r.fig && r.fig.x - 103.5 >= 10, JSON.stringify(r.fig));

  await spot(103.5, 102.5, -65); // looking 25 degrees toward the wall
  r = await run('illusion figure');
  check('looking 25 degrees off the hallway: figure still appears', !!r.fig && inA(r.fig), `${JSON.stringify(r.fig)} ${r.text}`);
  check('off-axis: it still uses the hallway, not the nearby wall', r.fig && r.fig.x - 103.5 >= 10, JSON.stringify(r.fig));

  r = await run('figure 1');
  check('/horrortest figure works on carpet', !!r.fig && Math.abs(r.fig.y - CARPET_Y) < 0.01, `${JSON.stringify(r.fig)} ${r.text}`);
  await sleep(1200);

  // ---- Redstone dust on the floor ---------------------------------------------------------
  const inC = (f) => f && f.z >= 111 && f.z <= 114 && f.x >= 101 && f.x <= 125;
  const onStone = (f) => f && Math.abs(f.y - -60) < 0.13; // the dust has no height (a repeater adds 0.125)
  const dust = async (x, z, yaw) => {
    await rcon(`tp HallBot ${x} -60 ${z} ${yaw} 0`);
    await sleep(500);
  };
  await dust(103.5, 112.5, -90);
  r = await run('illusion figure');
  check('redstone floor: illusion figure appears far down the hallway', inC(r.fig) && r.fig.x - 103.5 >= 10, `${JSON.stringify(r.fig)} ${r.text}`);
  check('redstone floor: it stands on the floor, not above the dust', onStone(r.fig), JSON.stringify(r.fig));
  await dust(103.5, 112.5, -65);
  r = await run('illusion figure');
  check('redstone floor, looking off-axis: figure still appears', inC(r.fig) && onStone(r.fig), `${JSON.stringify(r.fig)} ${r.text}`);
  await dust(110.5, 112.5, -90);
  r = await run('ambush figure');
  check('redstone floor: ambush figure appears close', inC(r.fig) && onStone(r.fig) && Math.abs(r.fig.x - 110.5) <= 4, `${JSON.stringify(r.fig)} ${r.text}`);
  await dust(110.5, 112.5, 0);
  r = await run('ambush figure');
  check('redstone floor, facing a wall: ambush figure still appears', inC(r.fig) && onStone(r.fig), `${JSON.stringify(r.fig)} ${r.text}`);
  const wire = await rcon('execute if block 110 -60 112 minecraft:redstone_wire run say kept');
  check('the redstone dust is left untouched', /kept/.test(wire) || wire === '', wire);

  // ---- No room, or a wall in the way ----------------------------------------------------
  await spot(131.5, 102.5, -90);
  r = await run('illusion figure');
  check('a dead end too short for it: no figure, says so', !r.fig && /No room/.test(r.text), `${JSON.stringify(r.fig)} ${r.text}`);

  await spot(110.5, 103.5, 0); // hallway A, facing the wall with hallway B behind it
  r = await run('illusion figure');
  check('never through a wall: nothing appears in the hallway behind it', !r.fig || r.fig.z <= 104, `${JSON.stringify(r.fig)} ${r.text}`);

  // ---- The ambush figure, up close ------------------------------------------------------
  await spot(110.5, 102.5, -90);
  r = await run('ambush figure');
  check('ambush figure appears close, in the hallway', !!r.fig && inA(r.fig) && Math.abs(r.fig.x - 110.5) <= 4, `${JSON.stringify(r.fig)} ${r.text}`);
  check('ambush figure stands on the carpet', r.fig && Math.abs(r.fig.y - CARPET_Y) < 0.01, JSON.stringify(r.fig));

  await spot(110.5, 102.5, 0); // facing the side wall, 1.5 blocks away
  r = await run('ambush figure');
  check('facing a wall: ambush figure finds a spot off to the side', !!r.fig && inA(r.fig), `${JSON.stringify(r.fig)} ${r.text}`);

  await rcon('tp HallBot 141.5 -60 101.5 -90 0');
  await sleep(500);
  r = await run('ambush figure');
  check('boxed in: no figure, says so', !r.fig && /No room/.test(r.text), `${JSON.stringify(r.fig)} ${r.text}`);

  // ---- A real ambush when boxed in still jolts ------------------------------------------
  await config.set({ 'group-drain-per-second': '[0]', illusions: false, 'grace-seconds': 0, 'ambush.min-gap-seconds': 0,
    'max-per-player': 50, chance: 1, 'ambush.seconds': 1 });
  await rcon('horror add HallBot player');
  const from = spawns.length;
  const started = Date.now();
  await rcon('horror on');
  await sleep(11500);
  await rcon('horror off');
  const stings = bot.log.sounds.filter((s) => s.name === 'tipsyvibes:ambush.sting' && s.at >= started).length;
  check('boxed in: every ambush still lands (flash instead of figure)', stings >= 9, `${stings} stings in about 11 calm stretches`);
  check('boxed in: no figure was ever spawned', spawns.length === from, `${spawns.length - from}`);

  await rcon('horror clear');
  await config.restore();
  await rcon('deop HallBot');
  await rcon('gamemode survival HallBot');
  await rcon('tp HallBot 0 -60 0');
  await rcon('fill 90 -61 90 150 -50 120 air');
  await rcon('forceload remove 90 90 150 120');
  finish([bot]);
})().catch(async (e) => {
  console.error(e);
  await config.restore();
  process.exit(1);
});
