'use strict';

// The words of each notification, and which events are new. Kept free of Firebase so it
// can be tested with plain Node (npm test).

/** An alert that sat on an offline phone for longer than this says how old it is. */
const LATE_MS = 10 * 60 * 1000;

/** Must list every AlertType of the app (data/Protection.kt). */
const TEXTS = {
  DATA_OFF: {
    title: (name) => `${name}: mobile data was cut off`,
    body: 'Mobile data was switched off or flight mode was on, away from Wi-Fi. Apps were locked.',
  },
  DATA_ON: {
    title: (name) => `${name}: connected again`,
    body: 'The phone has a connection again. Apps were unlocked.',
  },
  ADMIN_OFF: {
    title: (name) => `${name}: uninstall protection is off`,
    body: 'Uninstall protection was switched off. The app can now be removed from the phone.',
  },
  GUARD_OFF: {
    title: (name) => `${name}: rules are not applied`,
    body: 'The accessibility permission was switched off, so limits and blocked apps do not work.',
  },
  SETTINGS_BLOCKED: {
    title: (name) => `${name}: protected settings were opened`,
    body: 'A settings screen about Parental Control was opened and closed again.',
  },
  PIN_WRONG: {
    title: (name) => `${name}: wrong parent PIN`,
    body: 'The wrong PIN was entered several times.',
  },
  PIN_USED: {
    title: (name) => `${name}: parent PIN was used`,
    body: 'Protected settings were opened with the parent PIN.',
  },
  ZONE_ENTER: {
    title: (name, zone) => `${name}: arrived at ${zone}`,
    body: (zone) => `The phone entered the zone ${zone}.`,
  },
  ZONE_EXIT: {
    title: (name, zone) => `${name}: left ${zone}`,
    body: (zone) => `The phone left the zone ${zone}.`,
  },
  LOCATION_OFF: {
    title: (name) => `${name}: location was switched off`,
    body: "Location was switched off in the phone's settings, so its position cannot be found.",
  },
  CONTENT_WORD: {
    title: (name, _zone, e) => `${name}: flagged word in ${appOf(e)}`,
    body: (_zone, e) => {
      const what = typeof e.word === 'string' && e.word.trim() ? `"${e.word.replace(/\*+$/, '')}"` : 'A word from your list';
      const quote = typeof e.excerpt === 'string' && e.excerpt.trim() ? `: “${e.excerpt}”` : '';
      return `${what} appeared in ${appOf(e)}${quote}.`;
    },
  },
  TIME_REQUEST: {
    title: (name) => `${name}: asks for more time`,
    body: (_zone, e) => {
      const what = e && typeof e.app === 'string' && e.app.trim() ? `for ${e.app}` : 'on the phone';
      const group = e && typeof e.word === 'string' && e.word.trim() ? ` (group ${e.word})` : '';
      return `Time ran out ${what}${group}. Tap to give extra time for today.`;
    },
  },
  DATA_SWITCH_BLOCKED: {
    title: (name) => `${name}: tried to switch off mobile data`,
    body: 'Someone tried to switch off mobile data or turn on flight mode and was asked for the parent PIN.',
  },
  CONTENT_IMAGE: {
    title: (name, _zone, e) => `${name}: possible adult image in ${appOf(e)}`,
    body: (_zone, e) => {
      const sure = typeof e.score === 'number' ? ` (the check was ${e.score}% sure)` : '';
      return `A picture that looks like adult content was on screen in ${appOf(e)}${sure}. The picture itself is not sent.`;
    },
  },
};

/** The app a content alert was seen in. */
function appOf(event) {
  return event && typeof event.app === 'string' && event.app.trim() ? event.app : 'an app';
}

/** The valid events of a reports/alerts document, as [{type, at, zone?, app?, word?, excerpt?, score?}]. */
function readEvents(data) {
  const events = data && Array.isArray(data.events) ? data.events : [];
  return events.filter((e) => e && typeof e.type === 'string' && typeof e.at === 'number');
}

/**
 * The events that are in the document now and were not there before, oldest first.
 * The child phone always writes its whole list, so a plain comparison is enough.
 */
function newEvents(before, after) {
  const known = new Set(readEvents(before).map((e) => `${e.type}|${e.at}`));
  return readEvents(after)
    .filter((e) => !known.has(`${e.type}|${e.at}`))
    .sort((a, b) => a.at - b.at);
}

/** "25 minutes ago", "3 hours ago", "2 days ago". */
function ago(ms) {
  const minutes = Math.round(ms / 60000);
  if (minutes < 60) return `${minutes} minutes ago`;
  const hours = Math.round(minutes / 60);
  if (hours < 24) return hours === 1 ? '1 hour ago' : `${hours} hours ago`;
  const days = Math.round(hours / 24);
  return days === 1 ? '1 day ago' : `${days} days ago`;
}

/**
 * Title and body for one alert, or null for a type this version does not know.
 *
 * @param event the whole event, for what the content alerts add (app, word, excerpt, score)
 */
function alertMessage(type, childName, atMillis, nowMillis, zone, event = {}) {
  const text = TEXTS[type];
  if (!text) return null;
  const name = childName || 'Child phone';
  const place = typeof zone === 'string' && zone.trim() ? zone : 'a zone';
  const age = nowMillis - atMillis;
  const extra = event || {};
  const plain = typeof text.body === 'function' ? text.body(place, extra) : text.body;
  const body = age > LATE_MS ? `${plain} This happened ${ago(age)}.` : plain;
  return { title: text.title(name, place, extra), body };
}

function unreachableMessage(childName, silentMs) {
  const name = childName || 'Child phone';
  return {
    title: `${name}: phone is not reachable`,
    body:
      `Nothing was heard from the phone since ${ago(silentMs)}. ` +
      'It may be switched off, without signal or cut off from the internet.',
  };
}

module.exports = { TEXTS, readEvents, newEvents, ago, alertMessage, unreachableMessage };
