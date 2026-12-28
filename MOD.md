# Jauden mod

Personal Japanese-search and offline-library mod based on Auden v2.5.0
(`abc7a7fd0422fb445bd061179e81737f0d6b3360`), itself a BitChord derivative.
Licensed under GPL-3.0, as upstream.

## Identity

- Display name: **Jauden**
- Production application ID: `dev.jauden.app`
- Development application ID: `dev.jauden.app.dev`
- Version: `2.5.0-jauden2` (versionCode 60)
- Auden's release updater is disabled because its APKs cannot update this
  separately signed package.

## Signing

The personal mod uses a fixed signing key so new builds install over old
ones. Following the owner's explicit instruction, the keystore is stored in
the source tree as base64 text at `app/mod-signing.keystore.b64` and decoded
into `app/build/mod-signing.keystore` by the `decodeModKeystore` Gradle task.
Anyone with the source can sign with this key. It is a personal-build
identity, not a public-distribution identity.

## Changes

### Japanese song search

- Added `JapaneseTrackMatcher`, an independent identification layer for
  NFKC width folding, hiragana/katakana folding, spacing and punctuation
  variation, romaji variants, credit/package cleanup, and Live / Remix /
  Acoustic-style version comparison.
- YouTube Music search sends the typed query first. Only a weak Japanese
  first page earns kana, spacing and romaji variant searches, merged and
  re-ranked under the original query.
- Addon search, including Qtide-backed catalogues, uses the same
  original-first expansion, recording-level de-duplication and re-ranking.
  The first answer is shown before spelling expansions finish, each addon
  publishes independently, and complete non-empty answers are cached in
  memory for five minutes.
- Local library and offline search use the same matcher, so kana, spacing,
  full-width text and romaji can find the same local recording.

### Japanese lyrics search

- Lyrics queries keep version markers while removing credits and upload
  packaging, and normalise Japanese width and artist spacing.
- For non-Latin tracks, Apple's public iTunes Search API is asked for the
  US catalogue spelling. The alias is accepted only within three seconds
  of the playing duration and with matching version markers.
- Providers receive the Japanese spelling first; on a miss they receive the
  English alias, then one kana/spacing variant.
- LRCLIB fuzzy hits must now match by title plus artist or near-identical
  duration, with matching version markers, instead of being chosen by
  duration alone.
- KuGou keywords no longer strip Live / Remix-style parentheticals.
- LRC Red / Bini candidate matching now folds NFKC, kana and Japanese
  version markers.

### Offline lyrics and local library

- Existing local files discover same-stem `.ttml`, `.lrc` and `.lrc.txt`
  sidecars without needing a download record.
- Sidecar decoding supports UTF-8 and Shift_JIS, plain LRC, enhanced
  word-timed LRC and TTML.
- Synced sidecar or embedded lyrics finish the lookup offline. Plain local
  lyrics remain visible as a fallback while online sources look for synced
  words.
- Album/playlist/folder lyrics batch import first recognises stored,
  sidecar and embedded lyrics, skips tracks that already have enough, and
  remembers online misses for seven days.
- Existing Auden local-library management, metadata repair, duplicate audit,
  local playlists, offline search and per-song lyrics provider variants are
  retained.

## Build

The phone app requires JDK 17+, Android SDK platform 37, NDK and CMake
3.22.1. The intended personal build is:

```sh
./gradlew :app:assembleProdRelease
```

CI hard-gates the Jauden-focused unit tests and the production APK build.
The full upstream unit-test suite runs only when manually requested. At the Auden
base commit that suite has 25 known failures: every locale is missing 71
newer string keys, and ReplayYearModel and DJ tests fail. Those upstream
failures are reported but do not block the personal APK.

A successful build proves compilation and packaging only; playback, Qtide
search, lyrics providers and local-file access still need device
verification.
