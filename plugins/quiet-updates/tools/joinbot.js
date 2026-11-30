// Joins the local test server, records every chat/system line it receives, optionally runs one
// command, then prints the lines and quits.
// Usage: node tools/joinbot.js <username> [command] [listenSeconds]
// mineflayer is borrowed from the Horror Plugin test setup.
const path = require('path');
const mineflayer = require(path.resolve(__dirname, '../../Horror Plugin/testserver/bot/node_modules/mineflayer'));

const [, , username = 'QuietOp', command = '', listenArg = '10'] = process.argv;
const listenMs = Number(listenArg) * 1000;
const lines = [];
const t0 = Date.now();

const bot = mineflayer.createBot({ host: '127.0.0.1', port: 25576, username, auth: 'offline', physicsEnabled: false });

bot.on('message', (msg, position) => {
  if (position === 'game_info') return; // actionbar
  lines.push(`[+${((Date.now() - t0) / 1000).toFixed(1)}s] ${msg.toString()}`);
});

bot.once('spawn', () => {
  lines.push(`[+${((Date.now() - t0) / 1000).toFixed(1)}s] -- spawned`);
  setTimeout(() => {
    if (command) {
      lines.push(`[+${((Date.now() - t0) / 1000).toFixed(1)}s] -- ran /${command}`);
      bot.chat('/' + command);
    }
    setTimeout(() => { bot.quit(); }, command ? listenMs : 0);
  }, command ? 8000 : listenMs);
});

bot.on('kicked', (r) => lines.push('KICKED ' + JSON.stringify(r)));
bot.on('error', (e) => lines.push('ERROR ' + e.message));
bot.on('end', () => {
  console.log(`== ${username} ${command ? '/' + command : '(join only)'}`);
  console.log(lines.join('\n'));
  process.exit(0);
});
