// What the app shows for where the player is.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { placeFor, describeArea } from '../renderer/regions.js';

const ART = path.join(path.dirname(fileURLToPath(import.meta.url)), '..', 'renderer');

test('every region the owner listed has its name and a real image', () => {
  const expected = {
    default: ['Open World', 'open-world'],
    concepthall: ['New Haven', 'new-haven'],
    cloister: ['Cloister', 'cloister'],
    rotto: ['Rotto', 'rotto'],
    providence: ['Providence', 'providence'],
    hoegaarden_hall: ['Hoegaarden Hall', 'hoegaarden-hall'],
    shanty_town: ['Shanty Town', 'shanty-town'],
    fenwick: ['Fenwick', 'fenwick'],
    tavern: ['Tavern', 'tavern'],
    aleforge: ['Aleforge', 'aleforge'],
  };
  for (const [id, [name, art]] of Object.entries(expected)) {
    const area = describeArea([id], null);
    assert.equal(area.name, name, id);
    assert.equal(area.artUrl, `art/${art}.webp`, id);
    assert.ok(fs.existsSync(path.join(ART, area.artUrl)), `missing file for ${id}`);
  }
});

test('spellings and sub-regions find the right place', () => {
  for (const id of ['hoegaarden', 'HoegaardenHall', 'hoegaarden-hall']) assert.equal(placeFor(id).name, 'Hoegaarden Hall');
  for (const id of ['shanty', 'shantytown', 'Shanty_Town']) assert.equal(placeFor(id).name, 'Shanty Town');
  assert.equal(placeFor('newhaven').name, 'New Haven');
  assert.equal(placeFor('rotto_docks').name, 'Rotto');
  assert.equal(placeFor('aleforge_tavern').name, 'Tavern', 'most specific wins');
  assert.equal(placeFor('some_farm'), null);
});

test('a region with no soundtrack shows as itself while open-world music plays', () => {
  const area = describeArea(['providence'], 'default');
  assert.equal(area.name, 'Providence');
  assert.equal(area.artUrl, 'art/providence.webp');
});

test('the highest-priority region we know about wins; unknown ones are skipped', () => {
  assert.equal(describeArea(['some_plot', 'tavern', 'aleforge'], 'tavern').name, 'Tavern');
  assert.equal(describeArea(['spawn_protection'], 'default').name, 'Open World');
});

test('with no position from the server (older plugin), the music region decides', () => {
  assert.equal(describeArea([], 'concepthall').name, 'New Haven');
  assert.equal(describeArea([], 'default').name, 'Open World');
});

test('events show their own name over the place art', () => {
  const area = describeArea(['tavern'], 'event:bossfight');
  assert.equal(area.name, 'bossfight');
  assert.equal(area.artUrl, 'art/tavern.webp');
});

test('a place with no image yet, or an unknown region, falls back to the open-world art', () => {
  const b = describeArea(['barbastion'], 'barbastion');
  assert.equal(b.name, 'Barbastion');
  assert.equal(b.artUrl, 'art/open-world.webp');
  const u = describeArea([], 'mystery');
  assert.equal(u.name, 'mystery');
  assert.equal(u.artUrl, 'art/open-world.webp');
});

test('song titles drop the download-site suffix from filenames', async () => {
  const { titleFromPath } = await import('../renderer/sources/self-hosted.js');
  assert.equal(titleFromPath('rotto/醉_spotdown.org.mp3'), '醉');
  assert.equal(titleFromPath('fenwick/Deep Blue Sea_spotdown.org.mp3'), 'Deep Blue Sea');
  assert.equal(titleFromPath('tavern/Hush now Love.mp3'), 'Hush Now Love');
  assert.equal(titleFromPath('~silence/120s/ .mp3'), '', 'gaps stay blank');
});
