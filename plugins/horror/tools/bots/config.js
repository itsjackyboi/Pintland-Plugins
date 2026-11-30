// Edits the test server's config.yml for a test, then restores it. Keys are matched by name;
// for a name used in more than one section, prefix the top-level section: "ambush.min-gap-seconds".
const fs = require('fs');
const path = require('path');
const { rcon } = require('./harness');

const CONFIG = path.join(__dirname, '..', '..', 'testserver', 'plugins', 'PintlandHorror', 'config.yml');
let original = null;

async function set(values) {
  if (original === null) original = fs.readFileSync(CONFIG, 'utf8');
  let text = fs.readFileSync(CONFIG, 'utf8');
  for (const [name, value] of Object.entries(values)) {
    const dot = name.indexOf('.');
    const section = dot < 0 ? null : name.slice(0, dot);
    const key = dot < 0 ? name : name.slice(dot + 1);
    const from = section === null ? 0 : text.indexOf(`\n${section}:`);
    if (from < 0) throw new Error(`config section not found: ${section}`);
    // Matches "key: value" and also a block list ("key:" followed by "- item" lines), which is
    // how Bukkit re-saves a list written inline as [a, b].
    const re = new RegExp(`^([ \\t]*${key.replace(/-/g, '\\-')}:)(?:[ \\t]+[^#\\n]*|(?:\\n[ \\t]*- [^\\n]*)+)`, 'm');
    const head = text.slice(0, from);
    const tail = text.slice(from);
    if (!re.test(tail)) throw new Error(`config key not found: ${name}`);
    text = head + tail.replace(re, `$1 ${value} `);
  }
  fs.writeFileSync(CONFIG, text);
  await rcon('horror reload');
}

async function restore() {
  if (original !== null) {
    fs.writeFileSync(CONFIG, original);
    original = null;
    await rcon('horror reload');
  }
}

module.exports = { set, restore };
