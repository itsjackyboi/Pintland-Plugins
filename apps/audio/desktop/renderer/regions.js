// What each place on Pintland is called, and its artwork.
//
// Matching is by substring on a normalised WorldGuard id ("Hoegaarden_Hall" ->
// "hoegaardenhall"), so sub-regions ("rotto_docks") get their parent's name and
// picture, and a differently spelled id still finds its art. Order matters:
// more specific entries come first, since a "aleforge_tavern" is a tavern.
//
// To add a place: put a square image in art/ and an entry here, then publish a
// signed update (scripts/make-update.mjs). No new install is needed.

const PLACES = [
  { match: /tavern/, name: 'Tavern', art: 'tavern' },
  { match: /concepthall|newhaven/, name: 'New Haven', art: 'new-haven' },
  { match: /cloister/, name: 'Cloister', art: 'cloister' },
  { match: /rotto/, name: 'Rotto', art: 'rotto' },
  { match: /providence/, name: 'Providence', art: 'providence' },
  { match: /hoegaarden/, name: 'Hoegaarden Hall', art: 'hoegaarden-hall' },
  { match: /shanty/, name: 'Shanty Town', art: 'shanty-town' },
  { match: /fenwick/, name: 'Fenwick', art: 'fenwick' },
  { match: /aleforge/, name: 'Aleforge', art: 'aleforge' },
  { match: /barbastion/, name: 'Barbastion', art: null },
];

const OPEN_WORLD = { name: 'Open World', art: 'open-world' };

function normalise(id) {
  return String(id == null ? '' : id).toLowerCase().replace(/[^a-z0-9]/g, '');
}

/** The known place for a region id, or null. "default" is the open world. */
export function placeFor(id) {
  const n = normalise(id);
  if (n === 'default') return OPEN_WORLD;
  return PLACES.find((p) => p.match.test(n)) || null;
}

/**
 * What to show, given where the player stands and what is playing.
 *
 * @param {string[]} standingIn  WorldGuard regions at the player's position,
 *   highest priority first. Includes regions with no soundtrack, so Providence
 *   shows as Providence even while the open-world music plays there.
 * @param {string|null} musicRegion  the region the music belongs to; an
 *   "event:name" means an event is overriding the music.
 * @returns {{name: string|null, artUrl: string}}
 */
export function describeArea(standingIn, musicRegion) {
  let place = null;
  for (const id of standingIn || []) {
    place = placeFor(id);
    if (place) break;
  }
  const music = typeof musicRegion === 'string' ? musicRegion : null;
  const isEvent = !!music && music.startsWith('event:');
  if (!place && music && !isEvent) place = placeFor(music);

  let name;
  if (isEvent) name = music.slice('event:'.length);
  else if (place) name = place.name;
  else name = music;    // a region we have no entry for: its id beats nothing

  const art = (place && place.art) || OPEN_WORLD.art;
  return { name, artUrl: 'art/' + art + '.webp' };
}
