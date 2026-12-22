# Walk Points (Sétappont)

The Hungarian name is a pun: *séta* (walk) + *app* + *pont* (point). The technical identifiers (package name
`hu.ulpifex.setapont`, repository and APK file name) are unchanged since the first version.

[Magyar változat](README.md)

A step counter for Android, **designed for people with low vision and for grandparents**: big text, strong
contrast, few buttons, TalkBack labels. Steps earn points, and the points open new levels in
[Mahjong Nagyi](https://github.com/X1wer/Mahjong-Nagyi) and [NagyAnyaCsavar](https://github.com/X1wer/NagyAnyaCsavar).
It was made for a grandmother, so that walking and playing help each other.

> **Download:** the signed APK is on the [releases page](https://github.com/X1wer/Setapont/releases/latest)
> (`Setapont-<version>.apk`). It will also be in the [RepoShelf](https://github.com/X1wer/reposhelf) catalogue.
> GitHub Actions only tests and builds a **debug APK**; release signing happens outside the repository.

## Features

- **Today:** today's steps in big numbers, a thick bar towards the daily goal (3,000 steps by default, adjustable),
  estimated distance.
- **Points:** **1 point for every 1,000 steps**, **+2 points** for reaching the daily goal. The balance and the history
  ("For steps +3", "Daily goal reached +2", "Mahjong Nagyi: levels 41–50 −1") are shown in the app.
- **In the games:** **1 point = 10 new levels** in Mahjong Nagyi or NagyAnyaCsavar. The games give 2 new levels a day
  without points (without Walk Points, only those). Points are spent only after the player says yes.
- **Chart:** bar chart of the last 7 or 30 days with the daily goal; total, average, best day; list by day.
- **Achievements and streak:** how many days in a row the goal was reached, the longest streak, 16 achievements.
- **Notification** when the daily goal is reached, can be switched off.
- **Permanent notification with today's steps:** a big number also when collapsed ("1,150 / 3,000 steps") and a bar;
  the number's colour goes from red through orange to green as the goal gets closer (readable on light and dark
  notification shades).
- **Gift points:** points given by hand in the settings (for example when someone cannot walk for a while).
- Three text sizes, light and dark (black and yellow) colours. Hungarian and English (follows the phone's language;
  from Android 13 the app language can be set separately).
- Fully offline: **no internet permission**, no ads, analytics or account. Steps and points stay on the phone and are
  excluded from backups.

## How does it count?

- **With the step sensor** (`Sensor.TYPE_STEP_COUNTER`): the phone's sensor counts the steps itself; the app only
  reads the total now and then. This is the most accurate and the most economical way; most phones have it.
- Since Android 9 an app in the background gets no sensor data at all, so Walk Points runs a **foreground service
  with a quiet, permanent notification** (type "health"). It uses almost nothing: the sensor batches steps for up to
  5 minutes and an inexact alarm asks for them every 15 minutes, so the processor can sleep in between. This way the
  goal notification comes on time and steps land on their own day.
- **Restart:** the counter starts from zero when the phone restarts; Walk Points recognises this (`BOOT_COUNT`, the
  uptime, or the counter going back), and it reads the counter once more before shutdown.
- **Midnight:** the sensor hands over every batch with time stamps, so late-arriving steps from before midnight go
  to the previous day.
- **In a bus or a car:** the phone can take the bumps of a vehicle for steps. Walk Points therefore counts only steps
  with a regular walking rhythm: the step detector also gives the time of every step, and when the times between 8
  steps in a row are not alike (the bumps of a bus come at random), they are not counted. In simulations slow, uneven
  walking passed completely and most random bumps were dropped. It can be switched off in the settings.
- **Without a step sensor:** it counts with the **accelerometer** (25 samples a second, with its own step detector: a
  step is a peak in the acceleration, and counting starts only after 8 regular steps in a row, so picking up the phone
  is not a step). This uses more battery; if the phone has a "significant motion" sensor, measuring pauses after
  3 quiet minutes and resumes on movement. It can be switched off in the settings.

## The games and the points

Walk Points offers the games an exported `ContentProvider` (`hu.ulpifex.setapont.points`) that serves only Mahjong
Nagyi and NagyAnyaCsavar: every call checks the caller's package name and signing certificate. Spending is atomic and
the same purchase is never booked twice. The games check Walk Points' signature too. Details (in Hungarian) and the
client class to copy into the games: [INTEGRACIO.md](INTEGRACIO.md),
[client/…/SetapontClient.kt](client/hu/ulpifex/setapont/client/SetapontClient.kt).

## Requirements

Android 7.0 (API 24) or newer. Portrait only. Tried on Android 9 and Android 17 emulators (the emulator has no step
sensor: there the accelerometer path and simulated steps were tried).

## Installation

1. Download `Setapont-<version>.apk` from the [releases page](https://github.com/X1wer/Setapont/releases/latest).
2. Open it on the phone; if asked, allow "Install unknown apps".
3. On first start, after "Let's start!", allow **physical activity** and **notifications**.
4. The icon is labelled **Walk Points** (Hungarian: Sétappont).

Verify the APK with the `SHA256SUMS` file next to the release. The signing certificate's SHA-256 fingerprint:
`97c630e1a245c6c5244cb21278edd528aba760f8af6a6a969a07dd987376a593`

## Building

- JDK 21 (e.g. Android Studio's bundled JBR), Android SDK 37.
- Tests and debug APK: `./gradlew testDebugUnitTest assembleDebug`
- Instrumented tests (on a running emulator, with the debug APKs): `app` – `RepositoryTest`; `probe` –
  `ProviderContractTest` (the points provider from another app, through the games' client).
- Release APK: `./gradlew :app:assembleRelease` – signed only with the `RELEASE_KEYSTORE_FILE`,
  `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD` environment variables; without them the APK
  stays unsigned.
- Debug build only: step simulation at the bottom of the settings, or with adb:
  `adb shell am broadcast -a hu.ulpifex.setapont.debug.ADD_STEPS -n hu.ulpifex.setapont/.debug.DebugStepsReceiver --ei steps 1000`

## Licence

[GPL-3.0](LICENSE). The icon and all graphics are original and part of the source code.
