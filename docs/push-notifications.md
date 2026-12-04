# Notifications for parents

Parents can get a notification on their phone when something happens on a child's phone,
without opening the app.

## How it works now: the parent's phone watches by itself

Since version 0.8.0 nothing is needed on the server, and the free Firebase Spark plan is
enough. When a parent switches notifications on, the app starts a small background service
on that phone. It stays connected to the family's data and shows a notification when a
child's phone reports an alert.

What to expect:

- A small permanent notification, "Parental Control is active", stays in the status bar while this
  is on. Android requires it for an app that keeps running. You can hide it: long-press it
  and switch off the category **Background service**. The alerts themselves use another
  category and stay visible.
- When the parent's phone lies unused for a long time, Android may pause its network to save
  battery, and an alert then shows up when the phone is picked up. To avoid that, on the
  parent's phone open **Settings > Apps > Parental Control > Battery** and choose
  **Unrestricted**. The Notifications card has a button that opens this page.
- After a restart of the phone the service starts again by itself. If you ever force-stop
  the app, open it once to start it again.
- For Google Play: the service is declared as a "special use" foreground service. When the
  app goes to review, Play Console asks what it is for. The answer is in
  `AndroidManifest.xml` next to `AlertWatchService`.

Nothing has to be set up. Go to "What gets sent" and "Switch notifications on" below.

## The other way, parked for now: push from the server

The rest of this page describes sending the notifications from Firebase with Cloud Functions
instead. That needs no background service and no permanent notification on the parent's
phone, and it is more reliable while the phone is idle, but it needs the Blaze plan. The code
for it is complete and stays in the repository (`functions/`). To use it later: do steps 1
to 3 below, then set `SERVER_PUSH` to `true` in `data/PushRepository.kt` and release a new
app version.

No passwords, keys or secrets are needed anywhere. The functions run inside your Firebase
project and are allowed to send notifications for it automatically.

## What gets sent

A parent switches these on per phone, in the settings (the gear on the home screen) under **Notifications**:

- **Alerts from the children's phones**: mobile data cut off, connected again, uninstall
  protection switched off, accessibility permission switched off, a protected settings screen
  opened, wrong parent PIN, parent PIN used.
- **Phone not reachable** (off unless you switch it on): nothing was heard from a child's
  phone for an hour.

Good to know: a phone that is cut off from mobile data cannot tell anyone until it is online
again. So "mobile data was cut off" arrives when the phone reconnects, and says how long ago
it happened. "Phone not reachable" is the one that tells you while the phone is still cut
off. It cannot tell a cut-off phone from one that is switched off, has no signal or is asleep
at night, so expect it to fire in those cases too.

## 1. Switch the Firebase project to the Blaze plan (server push only)

Cloud Functions only run on the pay-as-you-go plan, called Blaze.

1. Open <https://console.firebase.google.com> and choose the project `parental-control-574fb`.
2. At the bottom of the left menu, next to **Spark**, choose **Upgrade**.
3. Choose **Blaze**, then pick or create a billing account. This asks for a payment card.
4. When it offers a **budget alert**, set one, for example 5 EUR. It only sends you an email
   when the month's cost passes that amount. It does not stop anything.

What it costs: for one family this stays inside the free amounts that Blaze includes every
month (2 million function runs; this app uses about 3,000 a month for the reachability check
plus one per alert). Notifications themselves are free. Expect 0, at most a few cents for
storing the function's files.

## 2. Install the Firebase tools on your computer (server push only)

1. Install Node.js 22 (LTS) from <https://nodejs.org>.
2. In a terminal:

   ```
   npm install -g firebase-tools
   firebase login
   ```

   `firebase login` opens the browser. Sign in with the Google account that owns the
   Firebase project.

## 3. Deploy (server push only)

In a terminal, in the folder of this repository, on the latest `main`:

```
git pull
cd functions
npm install
cd ..
firebase deploy --only functions,firestore
```

This puts three things on Firebase:

- the two functions, `alertPush` and `unreachablePush`
- the security rules from `firestore.rules`, which now let a parent's phone register for
  notifications
- one database index from `firestore.indexes.json`

The first deploy takes a few minutes and may ask questions:

- **Enable APIs** (Cloud Functions, Cloud Build, Artifact Registry, Cloud Run, Eventarc,
  Cloud Scheduler, Pub/Sub): answer yes.
- **How many days to keep container images**: answer `1`. This keeps storage cost at zero.
- If it stops with an error about a permission or a "service agent" on the very first try,
  wait five minutes and run the same `firebase deploy` command again. Google needs a moment
  to set up new services, and the second run goes through.

When it is done, **Build > Functions** in the Firebase console lists `alertPush` and
`unreachablePush`.

Run the same `firebase deploy` command again whenever the `functions/` folder or
`firestore.rules` changes.

## 4. Switch notifications on

On each parent's phone, with app version 0.8.0 or newer:

1. Open the app. Tap the gear at the top right of the home screen and find the **Notifications** card.
2. Switch on **Alerts from the children's phones** and answer **Allow** when Android asks.
3. Switch on **Phone not reachable** as well if you want it.


## 5. Try it

With a parent PIN set for the child: on the child's phone open **Settings > Apps > Parental
Control**. The PIN pad appears, and within a few seconds the parent's phone shows
"protected settings were opened". This alert is sent at most once every 10 minutes.

## If something does not arrive

- On the parent's phone, check that Android allows notifications for Parental Control, and
  that the **Alerts** category is not silenced.
- Check that "Parental Control is active" is shown in the status bar (unless you hid it). If not,
  open the app once.
- Set the app's battery use to **Unrestricted**, see above.
- With server push: **Build > Functions > Logs** in the Firebase console shows each run and
  any error.
- The functions run in the region `europe-west1`. To change it, edit the `region` line near
  the top of `functions/index.js` and deploy again.
