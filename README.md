<div align="center">

# remio for Android

**Tasks, reminders, notes and a calendar on your own server. Native Android app.**

The Android client of [remio](https://github.com/lufigo/remio), a self-hosted Apple Reminders–style productivity app.
Built with Kotlin and Jetpack Compose, offline first, for phones, tablets and foldables.

[Google Play](https://play.google.com/store/apps/details?id=cz.remio.app) ·
[Latest APK](https://github.com/lufigo/remio-android/releases/latest) ·
[Documentation](https://lufigo.github.io/remio/docs/en/apps/android/) ·
[Server](https://github.com/lufigo/remio)

[![License: AGPL-3.0](https://img.shields.io/badge/license-AGPL--3.0-blue)](LICENSE)
[![Release](https://img.shields.io/github/v/release/lufigo/remio-android?include_prereleases)](https://github.com/lufigo/remio-android/releases)
[![Android 12+](https://img.shields.io/badge/Android-12%2B-3ddc84)](app/build.gradle.kts)

<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/01.png" height="420" alt="remio on an Android phone">&nbsp;
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/02.png" height="420" alt="remio on an Android phone">&nbsp;
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/03.png" height="420" alt="remio on an Android phone">

</div>

## Features

- **Tasks and reminders**: lists, smart lists, subtasks, tags, attachments, repeats and natural-language input. Reminders
  are exact alarms scheduled on the phone, so they fire offline; urgent ones ring like an alarm, even in silent mode.
  Tasks can also show in the device calendar.
- **Notes**: real-time collaborative editing with the same document model as the web (Yjs through
  [remio-core](https://github.com/lufigo/remio-core)), offline copies, comments, history, sharing, Markdown import and export.
- **Calendar**: agenda, day and month views, repeats and time zones, attendees and invitations, subscriptions and
  booking pages.
- **Sync**: offline first, live updates while the app is open and background sync otherwise. Push through Google (FCM)
  or, without Google services, through [UnifiedPush](https://unifiedpush.org/) (for example ntfy).
- **Made for every screen**: Material You dynamic colors, dark mode, two panes on tablets and on the inner screen of a
  foldable.
- **Accounts**: email and password or the OIDC provider your server offers; account deletion in the app.

## Install

- [Google Play](https://play.google.com/store/apps/details?id=cz.remio.app), updated automatically.
- The signed APK from [Releases](https://github.com/lufigo/remio-android/releases/latest); install new versions the same way.

The app needs a running [remio server](https://github.com/lufigo/remio#self-hosting): there is no hosted service. For
reliable reminders, allow notifications, exact alarms and unrestricted battery use, see the
[Android guide](https://lufigo.github.io/remio/docs/en/apps/android/).

## Build

```bash
git clone --recurse-submodules https://github.com/lufigo/remio-android.git
cd remio-android
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew :core:testDebugUnitTest :app:assembleDebug
```

You need:
- JDK 17 (the one bundled with Android Studio works) and the Android SDK (its path in `local.properties`).
- Rust from rustup; the version is pinned in `remio-core/*/rust-toolchain.toml`, with the targets
  `aarch64-linux-android` and `x86_64-linux-android`.
- `cargo-ndk` 4.1.2 and NDK 27.2.12479018.

Gradle builds the Rust libraries and the Kotlin bindings from `remio-core/` itself. A debug build talks plain HTTP
only to `localhost`; everything else is HTTPS.

## Project structure

| Path | Contents |
|---|---|
| `core/` | sync engine, network (Retrofit), local database (Room), notes and calendar on top of the Rust cores; unit tests run on the JVM |
| `app/` | UI in Jetpack Compose, Hilt, sign-in (AppAuth), reminders, push, device calendar |
| `remio-core/` | submodule [lufigo/remio-core](https://github.com/lufigo/remio-core): calendar core, Yjs bridge, shared test vectors |
| `fastlane/` | Google Play listing in English and Czech |
| `tools/` | development helpers (mock servers, icon index) |

To move `remio-core` to a newer commit: `git -C remio-core pull`, then commit the new pointer.

## Releases

A tag `vX.Y.Z` or `vX.Y.Z-beta.N` runs [`release.yml`](.github/workflows/release.yml): tests and lint, the owner's
approval, then the signed APK and AAB in a draft GitHub Release. The AAB goes to Google Play by hand. Version codes are
`XXYYZZNN`, where `NN` is the beta number and 99 for a final version.

## Contributing

Bug reports about the Android app are welcome in [Issues](https://github.com/lufigo/remio-android/issues). Server, web
and general questions belong in [lufigo/remio](https://github.com/lufigo/remio/issues), where the project documentation
and decisions live too. Changes to sync and recurrence always need a test.

## License

[GNU Affero General Public License v3.0](LICENSE) (`AGPL-3.0-only`) with an [exception](LICENSE-EXCEPTION.md) for
Firebase and Google Play services. The app is free on Google Play.
