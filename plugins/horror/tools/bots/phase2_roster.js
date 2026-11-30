// Phase 2: silent roster, hidden command, the killer's private role notice.
// Run from the project root with the test server up:  node tools/bots/phase2_roster.js
const { rcon, join, sleep, check, finish, items } = require('./harness');

(async () => {
  await rcon('horror clear');
  const killer = await join('Killer1');
  const late = await join('Killer2');
  const surv = await join('Surv1');

  await rcon('horror add Killer1 killer');
  await rcon('horror add Killer2 killer');
  await rcon('horror add Surv1 player');
  await sleep(1500);

  check('tagging gives nobody an item', items(killer).length === 0 && items(surv).length === 0,
    items(killer).concat(items(surv)).join(','));
  const realChat = (b) => b.log.chat.filter((c) => !/joined the game|left the game/.test(c));
  check('tagged players get no chat', realChat(killer).length === 0 && realChat(surv).length === 0,
    JSON.stringify([...realChat(killer), ...realChat(surv)]));
  check('tagged players get no title', killer.log.titles.length === 0 && surv.log.titles.length === 0);
  check('tagged players get no actionbar', killer.log.actionbar.length === 0 && surv.log.actionbar.length === 0);

  const survTab = await surv.tabComplete('/hor').catch(() => []);
  check('survivor tab completion hides /horror', !survTab.some((s) => String(s.match || s).startsWith('horror')),
    JSON.stringify(survTab));
  surv.chat('/horror roster');
  await sleep(800);
  check('survivor typing /horror gets unknown command',
    surv.log.chat.some((c) => /Unknown or incomplete command/i.test(c)), JSON.stringify(surv.log.chat));

  // mineflayer asks the server for completions, and Brigadier's server-side suggester does not
  // filter literal children. A real client completes from the filtered tree it was sent, so test
  // execution instead: admin subcommands must be refused for a killer.
  killer.chat('/horror on');
  await sleep(800);
  check('killer cannot run admin subcommands', realChat(killer).some((c) => /Incorrect argument|Unknown/i.test(c))
    && !/Effects on/.test(await rcon('horror roster')), JSON.stringify(realChat(killer)));

  const killerTab = realChat(killer).length;
  killer.chat('/horror knock');
  await sleep(800);
  check('killers have no /horror at all', /Unknown or incomplete/.test(realChat(killer).slice(killerTab).join(' ')),
    JSON.stringify(realChat(killer).slice(killerTab)));
  check('roster lists roles only', /Killer1 killer\s+online/.test(await rcon('horror roster')), await rcon('horror roster'));

  const on = await rcon('horror on');
  await sleep(800);
  check('killers told privately at /horror on', killer.log.actionbar.some((a) => /You are the killer/.test(a))
    && late.log.actionbar.some((a) => /You are the killer/.test(a)), JSON.stringify(killer.log.actionbar));
  check('survivor still told nothing after /horror on', realChat(surv).length === 1 && surv.log.actionbar.length === 0,
    JSON.stringify(surv.log));
  check('admin told the counts', /2 killers/.test(on) || /1 players and 2 killers/.test(on), on);

  await rcon('horror off');
  await rcon('horror clear');
  await sleep(500);
  finish([killer, late, surv]);
})().catch((e) => {
  console.error(e);
  process.exit(1);
});
