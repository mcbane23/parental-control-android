'use strict';

// Push notifications for parents. See docs/push-notifications.md for how to deploy.
//
//  - alertPush runs when a child phone writes families/{f}/devices/{c}/reports/alerts and
//    sends one notification per new alert.
//  - unreachablePush runs every 15 minutes and tells the parents who asked for it when a
//    child phone has not reported for an hour.
//
// A parent phone that wants notifications stores its FCM token in
// families/{f}/pushTokens/{token} -> uid, alerts, unreachable, updatedAt (data/PushRepository.kt).

const { onDocumentWritten } = require('firebase-functions/v2/firestore');
const { onSchedule } = require('firebase-functions/v2/scheduler');
const { setGlobalOptions } = require('firebase-functions/v2');
const logger = require('firebase-functions/logger');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore, FieldValue, Timestamp } = require('firebase-admin/firestore');
const { getMessaging } = require('firebase-admin/messaging');
const { newEvents, alertMessage, unreachableMessage } = require('./messages');

// Where the functions run. Any region works; pick one close to the family.
setGlobalOptions({ region: 'europe-west1', maxInstances: 5 });

initializeApp();
const db = getFirestore();

/** The app shows notifications on this channel (push/PushService.kt). */
const CHANNEL = 'alerts';
/** A phone that reconnects after a long time does not flood the parents. */
const MAX_PER_WRITE = 5;
/** Child phones report every 2 minutes while they are awake and online. */
const SILENT_MS = 60 * 60 * 1000;

const DEAD_TOKEN_CODES = new Set([
  'messaging/registration-token-not-registered',
  'messaging/invalid-registration-token',
  'messaging/invalid-argument',
]);

/** The tokens of the family's parents who switched on [setting] ("alerts" or "unreachable"). */
async function tokensFor(familyRef, setting) {
  const snapshot = await familyRef.collection('pushTokens').get();
  return snapshot.docs.filter((doc) => doc.get(setting) === true);
}

async function childName(familyRef, childUid) {
  const member = await familyRef.collection('members').doc(childUid).get();
  return member.get('name') || '';
}

/** Sends one notification to every token and forgets tokens that no longer exist. */
async function send(tokenDocs, message, data) {
  if (tokenDocs.length === 0) return;
  const response = await getMessaging().sendEachForMulticast({
    tokens: tokenDocs.map((doc) => doc.id),
    notification: message,
    data,
    android: {
      priority: 'high',
      notification: { channelId: CHANNEL, tag: data.tag },
    },
  });
  await Promise.all(
    response.responses.map((result, index) => {
      if (result.success) return null;
      const code = result.error && result.error.code;
      if (DEAD_TOKEN_CODES.has(code)) return tokenDocs[index].ref.delete();
      logger.warn('A notification was not sent', { code });
      return null;
    }),
  );
}

exports.alertPush = onDocumentWritten(
  'families/{familyId}/devices/{childUid}/reports/alerts',
  async (event) => {
    const before = event.data.before.exists ? event.data.before.data() : null;
    const after = event.data.after.exists ? event.data.after.data() : null;
    const fresh = newEvents(before, after).slice(-MAX_PER_WRITE);
    if (fresh.length === 0) return;

    const { familyId, childUid } = event.params;
    const familyRef = db.collection('families').doc(familyId);
    const tokens = await tokensFor(familyRef, 'alerts');
    if (tokens.length === 0) return;

    const name = await childName(familyRef, childUid);
    const now = Date.now();
    for (const alert of fresh) {
      const message = alertMessage(alert.type, name, alert.at, now, alert.zone, alert);
      if (!message) continue;
      await send(tokens, message, {
        kind: 'alert',
        type: alert.type,
        childUid,
        tag: `${childUid}-${alert.type}`,
      });
    }
  },
);

exports.unreachablePush = onSchedule('every 15 minutes', async () => {
  // Only families where a parent asked for this notification are looked at.
  const asked = await db.collectionGroup('pushTokens').where('unreachable', '==', true).get();
  const families = new Map();
  for (const doc of asked.docs) {
    const familyRef = doc.ref.parent.parent;
    if (!familyRef) continue;
    if (!families.has(familyRef.path)) families.set(familyRef.path, { familyRef, tokens: [] });
    families.get(familyRef.path).tokens.push(doc);
  }

  const now = Date.now();
  const cutoff = Timestamp.fromMillis(now - SILENT_MS);
  for (const { familyRef, tokens } of families.values()) {
    const silent = await familyRef.collection('devices').where('lastSeen', '<', cutoff).get();
    for (const device of silent.docs) {
      // Once per silence. The phone's next report replaces the whole document, which
      // removes this mark again.
      if (device.get('unreachableNotifiedAt')) continue;
      const lastSeen = device.get('lastSeen').toMillis();
      const name = await childName(familyRef, device.id);
      await send(tokens, unreachableMessage(name, now - lastSeen), {
        kind: 'unreachable',
        childUid: device.id,
        tag: `${device.id}-UNREACHABLE`,
      });
      await device.ref.update({ unreachableNotifiedAt: FieldValue.serverTimestamp() });
    }
  }
});
