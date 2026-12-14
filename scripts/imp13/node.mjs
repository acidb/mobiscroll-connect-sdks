#!/usr/bin/env node
/**
 * IMP-13 (1.8.0) live check for the Node SDK: `events.update()` with `null` removes the value of a field.
 *
 * Drives a RUNNING Connect on localhost through the SDK, on a CalDAV calendar you name (use a throwaway one):
 *   1. events.create() with title, description, location, custom, availability, privacy, status and conference set
 *   2. events.update() with only a new title            -> every other field keeps its value
 *   3. events.update() with null on the nine fields     -> the values are removed / reset (SDK 1.7.x types refused null)
 *   4. events.delete(), then a read that must not find the event
 * Each step is read back with events.list(). Nothing is left behind (the event is deleted even when a check fails).
 *
 * Usage (Node 24, after `npm run build` in sdks/node):
 *   CONNECT_TOKEN=<token> node scripts/imp13/node.mjs --calendar='<caldav calendar id>' [--base=http://localhost:3000/api]
 * The token is read from the environment, never printed or written. Hosts other than localhost are refused.
 * Not checked here: the provider's own app (compare with the REST script's read-back), attendees (none on the event).
 */
import { MobiscrollConnectClient } from '../../sdks/node/dist/index.js';

const args = process.argv.slice(2);
const opt = (n) => args.find((a) => a.startsWith(`--${n}=`))?.slice(n.length + 3);
const token = process.env.CONNECT_TOKEN;
const calendar = opt('calendar');
const base = (opt('base') || 'http://localhost:3000/api').replace(/\/+$/, '');
const provider = opt('provider') || 'caldav';
if (!token) die('Set CONNECT_TOKEN in the environment.');
if (!calendar) die('--calendar=<calendarId> is required.');
if (!/^https?:\/\/(localhost|127\.0\.0\.1)(:\d+)?(\/|$)/.test(base)) die(`Refusing ${base}: only localhost.`);
function die(m) { console.error(m); process.exit(2); }

const client = new MobiscrollConnectClient({ clientId: 'imp13', clientSecret: 'imp13', redirectUri: 'http://localhost/cb' });
client.apiClient.axiosInstance.defaults.baseURL = base; // the SDK has no base URL option: point its HTTP client at localhost
client.setCredentials({ access_token: token, token_type: 'Bearer', expires_in: 3600 });

const RUN = Date.now().toString(36);
const TITLE = `zz-sdk-node ${RUN}`;
const WINDOW = { start: '2027-02-20T00:00:00Z', end: '2027-05-01T00:00:00Z' };
const iso = (v) => (v ? new Date(v).toISOString() : null);
const snap = (e) => e && ({
  title: e.title || null, description: e.description || null, location: e.location || null,
  start: iso(e.start), end: iso(e.end),
  custom: e.custom && Object.keys(e.custom).length ? JSON.stringify(Object.fromEntries(Object.entries(e.custom).sort())) : null,
  availability: e.availability ?? null, privacy: e.privacy ?? null, status: e.status ?? null,
  conference: e.conference || e.conferenceData?.url || null,
});
async function read(id) {
  const r = await client.events.list({ ...WINDOW, calendarIds: { [provider]: [calendar] }, singleEvents: false, pageSize: 100 });
  return snap(r.events.find((e) => e.id === id));
}

let fails = 0;
const check = (name, got, want) => { const ok = got === want; if (!ok) fails++; console.log(`  ${ok ? 'ok  ' : 'FAIL'} ${name.padEnd(14)} ${got ?? '-'}${ok ? '' : `   (expected ${want ?? '-'})`}`); };

let id;
try {
  const created = await client.events.create({
    provider, calendarId: calendar, title: TITLE, description: 'zz description', location: 'zz location',
    start: '2027-03-01T10:00:00Z', end: '2027-03-01T11:00:00Z', custom: { k1: 'one', k2: 'two' },
    availability: 'free', privacy: 'private', status: 'tentative', conference: 'https://example.com/zz-conn-meeting',
  });
  id = created.id;
  const before = await read(id);
  console.log(`created ${id}`);

  console.log('\nupdate with only a new title: every other field keeps its value');
  await client.events.update({ provider, calendarId: calendar, eventId: id, title: TITLE + ' renamed' });
  const kept = await read(id);
  check('title', kept.title, TITLE + ' renamed');
  for (const f of Object.keys(before).filter((k) => k !== 'title')) check(f, kept[f], before[f]);

  console.log('\nupdate with null on title, description, location, attendees, custom, availability, privacy, status, conference');
  await client.events.update({
    provider, calendarId: calendar, eventId: id,
    title: null, description: null, location: null, attendees: null, custom: null,
    availability: null, privacy: null, status: null, conference: null,
  });
  const after = await read(id);
  check('title', after.title, null);
  check('description', after.description, null);
  check('location', after.location, null);
  check('custom', after.custom, null);
  check('availability', after.availability, 'busy');
  check('privacy', after.privacy, 'public');
  check('status', after.status, 'confirmed');
  check('conference', after.conference, null);
  check('start', after.start, before.start);
  check('end', after.end, before.end);
} catch (e) {
  fails++;
  console.error('ERROR', e?.response?.status ?? '', e?.message ?? e);
} finally {
  if (id) {
    try { await client.events.delete({ provider, calendarId: calendar, eventId: id }); } catch (e) { fails++; console.error('cleanup failed:', e?.message ?? e); }
    const gone = await read(id).catch(() => 'unreadable');
    check('deleted', gone == null ? 'gone' : 'still there', 'gone');
  }
}
console.log(fails ? `\n${fails} FAIL` : '\nall ok');
process.exit(fails ? 1 : 0);
