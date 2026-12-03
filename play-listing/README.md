# Google Play listing graphics

Play Console > Grow users > Store presence > Main store listing > Graphics

- App icon                    icon-512.png                  (512x512, 32-bit PNG)
- Feature graphic             feature-graphic-1024x500.png  (1024x500, PNG without alpha)
- Phone screenshots           phone-screenshots/            (6 files, 1080x1920, upload in number order)
- 7-inch tablet screenshots   tablet-screenshots/           (5 files, 1920x1080)
- 10-inch tablet screenshots  tablet-screenshots/           (the same 5 files)

phone-screenshots-no-caption/ holds the same phone screens without the caption on top,
in case you prefer plain screens. Use one phone folder or the other, not both.

The screenshots are rendered mock-ups of the app's real screens with the made-up demo
family (Mia and Leo). They are not captures from a device, and the map is a drawing.
Google recommends real captures: you can replace any of them with a screenshot taken
on a phone in the app's demo mode.

## Changing the app name or the texts
In source/: edit config.json (appName, tagline, captions), then run

  npm install
  node build.js

It needs Node.js and Playwright with Chromium (npm install playwright; npx playwright install chromium).
The new files appear in source/out/.
