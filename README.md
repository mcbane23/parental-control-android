# parental-control-android

Parental control application for Android phones. One app with two modes: a parent dashboard
and a protected child mode.

## Status

Step 2 of the plan, the project backbone, is in place:

- Kotlin, Jetpack Compose and Material 3
- Firebase sign-in (Google for parents, anonymous for child phones)
- Families, with a main parent who can give other parents full control
- Pairing a child phone by scanning the QR code it shows (or typing the code under it), and
  inviting a second parent with a one-time code

Step 3 has started:

- The child phone counts app usage and reports it to the family
- Usage is kept per day for five weeks, so parents can look back at earlier days and at
  the apps used on each of them
- Parents set a daily limit, per-app limits and blocked apps from their phone
- Apps can be put in groups that share one daily limit: a default group for every app, extra
  groups with their own (usually larger) limit, and "always allowed". Each group has its
  own time, so using one up does not lock the others
- A parent fills a group by ticking its apps in one list, instead of moving them one by one
- The child phone enforces them with an accessibility service, also when offline
- An app that is not allowed is covered at once by a full-screen message that names the app,
  its group and the limit, and stays covered however often it is opened again

- The child phone shares its location from a foreground service, and parents see it on an
  OpenStreetMap map with a refresh button

- With "Keep mobile data on", the child phone locks its apps while mobile data is switched
  off or flight mode is on. It never does so on Wi-Fi, on a device without a SIM, or when
  there is simply no signal. Phone calls and Settings stay reachable. While mobile data is
  on and a parent PIN is set, the Mobile data and Flight mode buttons of the quick settings
  and their rows in Settings (mobile networks, SIM manager, flight mode) are covered and
  ask for the PIN; Wi-Fi stays usable. Once data is off they are free again, so it can be
  switched back on. Voice assistants, the power menu and pulling the SIM are not caught.
- Uninstall protection: the app is a device admin app (with no admin powers), so Android
  refuses to uninstall it. The accessibility service covers the settings screens about the
  app itself (app info, uninstall, device admin, accessibility, permissions) with a PIN pad
  for the parent PIN, which a parent sets from the dashboard. The pad accepts the PIN as soon
  as its last digit is typed and then goes away, leaving the screen that was asked for open.
  The right PIN opens those screens for 5 minutes.
- Zones: a parent draws up to 10 round zones per child phone on the map (home, school),
  100 to 1000 m in radius. The child phone compares each position with them and records an
  alert when it enters or leaves one. A crossing counts only when two positions in a row
  agree, so a single jump of the position raises nothing. Zones live in
  `settings/zones` of the child phone, which the existing security rules already cover.
- The child phone records alerts (zones, cut off, protection switched off, wrong PIN) and
  parents see them on the child's page.

- The child's notifications: once a parent has switched on notification access on the child
  phone (an optional setup step), a notification listener (`NotificationWatchService`) notes
  the app, title and text of what arrives and keeps the latest 200 in `reports/notifications`.
  Parents read them on the child's "Notifs" tab and switch off the apps they are not
  interested in (`settings/notifications`); those are then not collected at all. Both
  documents fall under the existing security rules.

- Notifications: a parent can switch on notifications on their own phone, for the alerts
  above, separately for a child phone that has not reported for an hour, and for the
  notifications the children receive ("Notify this phone"). The parent's
  phone watches the family's data itself with a foreground service (`AlertWatchService`),
  so nothing runs on a server. The other way, two Cloud Functions in `functions/` that send
  them through Firebase Cloud Messaging, is complete but parked, because it needs the
  Firebase Blaze plan. See [docs/push-notifications.md](docs/push-notifications.md).

- Deleting an account: "Delete account and data" at the bottom of Settings, after choosing
  the Google account once more. The main parent's family is deleted with it, for everyone:
  what the child phones reported, the rules, zones and PIN, the members and the notification
  entries. Another parent only leaves the family. A child phone whose family is gone lets go
  by itself: no limits, no uninstall protection, no location sharing. The same can be asked
  for by email on the page in `docs/delete-account/`, which GitHub Pages serves for the Google
  Play listing. Needs the current `firestore.rules` published.

### Demo

"Try the parent demo" on the first screen opens the parent dashboard with a made-up family:
two children with usage, limits, a location and alerts. Every switch and button works, but
the demo lives in memory only (`data/Demo.kt`). It never reads from or writes to Firebase and
needs no sign-in. A bar at the bottom shows that the demo is running and has "Exit demo".

Limits of the protection, since the phone is not factory reset or set up over USB: starting
the phone in safe mode stops every installed app, and a factory reset removes the app. The
parents notice both because the phone stops reporting.

### Google Play declarations

When the app goes to review, the accessibility declaration has to say that the service is
used to block apps and to keep a child from removing the app, on behalf of a parent. Google
Play allows this for parental control apps. The device admin use needs the same explanation.

## Building

1. The Firebase config `app/google-services.json` is in the repository. [docs/firebase-setup.md](docs/firebase-setup.md) describes how the Firebase project was set up.
2. Open the project in Android Studio and run the `app` configuration, or run `./gradlew assembleDebug`.

Requires JDK 17 and Android SDK 36. Minimum Android version is 9 (API 28).

## Releases

The version lives in `app/build.gradle.kts` (`versionName` and `versionCode`). When a change
to `versionName` reaches `main`, GitHub builds the app, signs it with the private upload key
and publishes it twice:

- as a GitHub release named `v<versionName>`, with the APK and the AAB attached
- to the internal testing track of Google Play, where the family phones get it as a normal
  Play update

Raise `versionCode` at the same time, because Google Play accepts each number only once.

[docs/play-release.md](docs/play-release.md) describes the one-time setup: the upload key,
the GitHub secrets, the app in Play Console and the testers. The phones install the app from
Play, because Play Protect blocks installing this APK from a file.

Debug builds are still signed with the debug key in `keystore/debug.keystore`, so a local
build works without any secret. A debug build and a Play build cannot replace each other on
a phone, because their signatures differ.

The test build that runs on pull requests uploads nothing to GitHub.

## Layout

- `app/src/main/java/.../data` holds the Firebase access and data models.
- `app/src/main/java/.../ui` holds the Compose screens.
- `app/src/main/java/.../push` watches for alerts and shows notifications on a parent's phone.
- `functions` holds the parked Cloud Functions for server push (Node.js).
- `firestore.rules` holds the database security rules. `firebase.json` and
  `firestore.indexes.json` let the Firebase CLI deploy the rules, one index and the functions.
