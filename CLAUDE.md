# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

Spicy Lyrics Plus is a fork of Spicy Lyrics Mobile (called Spicy Player until 0.9.1; the code's package still uses the old name). It is an Android (Kotlin + Jetpack Compose) lyrics app for music playing in *another* app. It has no library and no playback service of its own. It reads the other app's MediaSession through a notification-listener grant, fetches lyrics from many online sources, and draws them with a word-synced renderer and animated backgrounds. Application ID: `com.behnoud.spicylyrics`. The app module is `:app` with namespace `com.tx24.spicyplayer`. `:core` is a plain JVM Kotlin module (no Android SDK) holding the sources, blends, Spotify matching, TTML/LRC parsing, lyric models, romanization, translation and the lyric clock, in the same packages; `:app` depends on it, and a desktop app can too. Code in `:core` logs through `platform/CoreLog`, which `NextLyricsBackend` sends to logcat.

Code comments describe what the code does, not where it was ported from. Credits live in `THIRD_PARTY_NOTICES.md` and the README. Spicy Lyrics as a lyrics *source* (its API, provider, key) is fine to name. `PublicDocsTest` keeps `CLAUDE.md` and `docs/` free of provenance notes.

## Commands

Windows / PowerShell (use `./gradlew` from Git Bash):

```
.\gradlew.bat assembleDebug testDebugUnitTest :core:test lintDebug      # full check (from README)
.\gradlew.bat :core:test --tests "com.tx24.spicyplayer.lyrics.spicy.parser.TtmlLyricsParserTest"
.\gradlew.bat testDebugUnitTest --tests "*ScrollManagerTest.some test name*"
.\gradlew.bat installDebug
```

- `native/` is a Rust crate (the `spicy_native` JNI library: the haptics' song-audio analysis, the background blur, the lyrics for music nearby and reading the screen behind the control centre). `buildRustLibs` builds it for each ABI into the APK when `cargo` and an NDK are present (CI requires them; elsewhere it's skipped with a warning), and `buildRustHost` runs its tests and builds it for the computer before the unit tests. Every native function has a Kotlin twin with the same results (`nearby.rs` has none: its option needs the library; nor has `screen.rs`: Android's own copy and filter stand in), and `NativeParityTest` compares them: change both together and bump `VERSION` in `native/src/lib.rs` with `EXPECTED_VERSION` in `nativecore/SpicyNative.kt`.
- Unit tests are plain JVM JUnit4. Provider, parser, blend and clock tests live in `:core` (`:core:test`) and need no Android SDK; the rest are in `:app` (`testDebugUnitTest`), where `unitTests.isReturnDefaultValues = true` turns Android logging and clock calls into no-ops. XML parsing in tests uses kxml2.
- The live-network tests skip themselves unless you opt in: `RUN_SPICY_LYRICS_PROVIDER_TEST=1` (also needs `SPICY_LYRICS_CLIENT_KEY` in the environment) and `RUN_AMLL_NETWORK_TEST=1`. `RUN_MOTION_COVER_TEST=1` checks that the Apple Music animated-cover lookup still works. `RUN_SPOTIFY_CANVAS_TEST=1` checks that the Spotify Canvas lookup service still answers. `RUN_ALL_SOURCES_TEST=1` asks every source for a few well-known songs and prints a table (run with `--info`); use it to check which APIs still work.
- `SPICY_LYRICS_CLIENT_KEY` is read from a git-ignored root `.env` into `BuildConfig`. It must be a publishable `sl_pk_` key, never a secret `sl_sk_` key. Users can override it in Settings → Sources.

## More docs

Read these only when the task calls for them:

- `docs/architecture.md`: before working inside a layer (session tracking, backend, sources, normalisation, rendering, UI).
- `docs/settings.md`: before adding or changing a setting.
- `docs/releases.md`: when asked to make a release. Tagged builds produce signed APK GitHub prereleases, and they double as the changelog.

## Architecture

The data flows through five layers. `docs/architecture.md` has the detail for each; read it before working on one.

1. **Session tracking**: `playback/`, reading the other app's MediaSession and keeping the lyric clock.
2. **Lyrics backend**: `lyrics/NextLyricsBackend.kt`, which holds the providers, the caches and the source preferences.
3. **Source selection**: `network/data/`, covering source ranking, Spotify matching and blends.
4. **Normalisation**: TTML, LRC or plain text become renderer `Line`/`Word` models.
5. **Rendering**: `lyrics/spicy/canvas/`, the word-synced renderer. Backgrounds are in `kawarp/` and `ui/background/`.

The UI is split across these places:
- `MainActivity.kt` is the lyrics screen (class `LyricsActivity`; the name `MainActivity` is the default launcher alias, so pinned icons survive the icon choice).
- `ui/nowplaying/` holds the header, and `ui/controls/` the controls.
- `shade/` is the control centre in place of the phone's shade: `shade/ui` draws it from a plain model (no Android classes, so it can be rendered on a computer), `shade/system` is the accessibility service, windows, tiles and notifications behind it.
- `nearby/` recognizes music playing in the room and publishes it as a session of the app's own, so every surface follows it.
- `ui/settings/` holds settings.

The design tokens and glass live in `ui/theme/SpicyTokens.kt` and `ui/components/` (`Spicy*` components). New chrome uses those, not Material defaults.

Rules that apply even without the detail doc:
- Bump `CACHE_VERSION` whenever matching, conversion or TTML layout changes. Otherwise stale cached lyrics keep being served.
- The Spotify matching heuristics are settled, so don't re-tune them without cause.
- Judge smoothness on a release build (R8-minified; `assembleRelease` signs with the debug key locally). Debug builds are a separate app, `com.behnoud.spicylyrics.debug` named "Spicy Lyrics Plus Debug".
- TTML is first-class: word timing never gets flattened to LRC.
- New Spicy Lyrics Mobile releases come in through `tools/upstream_sync.sh` (see `docs/releases.md`), never by copying files over. Resolve its conflicts so that every Plus change stays.

## Renderer conventions learned the hard way

- Effect sizes (blur, glow) scale by lyric text size relative to 56px desktop lyrics, **not** by screen density.
- Compose keeps a `TextLayoutResult`'s last shadow. Always pass `Shadow.None` and draw glow as a separate pass.
- For visual bugs, capture the device screen (e.g. `adb shell screenrecord`) and measure pixels before theorising. Do not drive the phone with `adb input` or launch intents on it.
