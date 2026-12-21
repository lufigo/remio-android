# remio for Android

Kotlin and Compose client of [remio](https://github.com/lufigo/remio): tasks, notes and the calendar, offline first
(D-047). Project documentation, decisions and the server are in [lufigo/remio](https://github.com/lufigo/remio).
Install from [Google Play](https://play.google.com/store/apps/details?id=cz.remio.app) or the APK from
[Releases](https://github.com/lufigo/remio-android/releases/latest).

```sh
git clone --recurse-submodules https://github.com/lufigo/remio-android.git
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew :core:testDebugUnitTest :app:assembleDebug
```

Needs Rust (version pinned in `remio-core/*/rust-toolchain.toml`, targets `aarch64-linux-android` and
`x86_64-linux-android`), `cargo-ndk` 4.1.2 and NDK 27.2.12479018. `remio-core/` is the
[lufigo/remio-core](https://github.com/lufigo/remio-core) submodule (calendar core, Yjs bridge, shared test vectors). Move it
with `git -C remio-core pull` and commit the new pointer.

Releases: the tag `vX.Y.Z` (or `vX.Y.Z-beta.N`) runs `.github/workflows/release.yml`: tests, the owner's approval, signed
APK and AAB in a draft GitHub Release. Tags are created only with the owner's consent.

License: AGPL-3.0 with the exception in `LICENSE-EXCEPTION.md`.
