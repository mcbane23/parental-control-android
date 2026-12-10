'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { TEXTS, newEvents, ago, alertMessage, unreachableMessage } = require('../messages');

test('only events that were not there before are new, oldest first', () => {
  const before = { events: [{ type: 'DATA_OFF', at: 1000 }] };
  const after = {
    events: [
      { type: 'DATA_OFF', at: 1000 },
      { type: 'PIN_WRONG', at: 3000 },
      { type: 'DATA_ON', at: 2000 },
    ],
  };
  assert.deepEqual(newEvents(before, after), [
    { type: 'DATA_ON', at: 2000 },
    { type: 'PIN_WRONG', at: 3000 },
  ]);
  assert.deepEqual(newEvents(after, after), []);
  assert.deepEqual(newEvents(after, null), []);
});

test('a first write and broken entries are handled', () => {
  const after = { events: [{ type: 'ADMIN_OFF', at: 5 }, null, { type: 7 }, { at: 9 }] };
  assert.deepEqual(newEvents(null, after), [{ type: 'ADMIN_OFF', at: 5 }]);
  assert.deepEqual(newEvents(null, { events: 'nonsense' }), []);
});

test('a fresh alert has no age, a late one says how old it is', () => {
  const now = 10_000_000;
  const fresh = alertMessage('DATA_OFF', 'Leo', now - 60_000, now);
  assert.equal(fresh.title, 'Leo: mobile data was cut off');
  assert.ok(!fresh.body.includes('ago'));
  const late = alertMessage('DATA_OFF', 'Leo', now - 2 * 3600_000, now);
  assert.ok(late.body.endsWith('This happened 2 hours ago.'));
});

test('unknown types are skipped and a missing name still reads well', () => {
  assert.equal(alertMessage('SOMETHING_NEW', 'Leo', 0, 0), null);
  assert.equal(alertMessage('PIN_WRONG', '', 0, 0).title, 'Child phone: wrong parent PIN');
  assert.ok(unreachableMessage('Mia', 3600_000).body.includes('1 hour ago'));
});

test('zone alerts name the zone', () => {
  const enter = alertMessage('ZONE_ENTER', 'Mia', 0, 0, 'School');
  assert.equal(enter.title, 'Mia: arrived at School');
  assert.equal(enter.body, 'The phone entered the zone School.');
  assert.equal(alertMessage('ZONE_EXIT', 'Mia', 0, 0).title, 'Mia: left a zone');
});

test('content alerts name the app, the word and the picture check', () => {
  const word = alertMessage('CONTENT_WORD', 'Mia', 0, 0, undefined, { app: 'Chrome', word: 'porn*', excerpt: 'free porn videos' });
  assert.equal(word.title, 'Mia: flagged word in Chrome');
  assert.equal(word.body, '"porn" appeared in Chrome: “free porn videos”.');
  const image = alertMessage('CONTENT_IMAGE', 'Mia', 0, 0, undefined, { app: 'Telegram', score: 93 });
  assert.equal(image.title, 'Mia: possible adult image in Telegram');
  assert.ok(image.body.includes('93% sure'));
  assert.equal(alertMessage('CONTENT_WORD', 'Mia', 0, 0).title, 'Mia: flagged word in an app');
});

test('ages are rounded to minutes, hours and days', () => {
  assert.equal(ago(25 * 60_000), '25 minutes ago');
  assert.equal(ago(60 * 60_000), '1 hour ago');
  assert.equal(ago(5 * 3600_000), '5 hours ago');
  assert.equal(ago(24 * 3600_000), '1 day ago');
  assert.equal(ago(72 * 3600_000), '3 days ago');
});

test('every alert type of the app has a text', () => {
  const kotlin = fs.readFileSync(
    path.join(__dirname, '../../app/src/main/java/com/mcbane23/parentalcontrol/data/Protection.kt'),
    'utf8',
  );
  const body = kotlin.match(/enum class AlertType \{([\s\S]*?)\n\}/)[1];
  const types = body
    .replace(/\/\*\*[\s\S]*?\*\//g, '')
    .split(',')
    .map((s) => s.trim())
    .filter(Boolean);
  assert.ok(types.length >= 7);
  assert.deepEqual(Object.keys(TEXTS).sort(), types.sort());
});

test('a request for time names the app and its group', () => {
  const ask = alertMessage('TIME_REQUEST', 'Mia', 0, 0, undefined, { app: 'Minecraft', word: 'Games' });
  assert.equal(ask.title, 'Mia: asks for more time');
  assert.equal(ask.body, 'Time ran out for Minecraft (group Games). Tap to give extra time for today.');
});
