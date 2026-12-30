# Changelog

All notable changes to Advanced Manager are documented here.
Format follows [Keep a Changelog](https://keepachangelog.com/).

## [Unreleased]

### Added
- **Synced lyrics**: sidecar `.lrc`/`.srt` files next to a song are parsed and shown karaoke-style on the playback screen (current line highlighted, next line dimmed). Toggleable from the playback three-dot menu.
- **Listening statistics**: every played track now records a play count and last-played time (database v15). Library can be sorted by **Most played** and **Recently played**.
- **ReplayGain normalization**: embedded ReplayGain tags (Vorbis comments / ID3 TXXX) are applied through the loudness enhancer for consistent volume between tracks. Toggle in player settings.
- **Crossfade**: adjustable 0–12 second fade-out/fade-in between tracks (0 = gapless). Slider in player settings.
- **Publishing assets**: bilingual store listing texts (EN/FA), privacy policy and this changelog under `store-listing/`.

### Notes
- No build has been run for these changes yet (per maintainer instruction); first CI build will also compile-verify the shake-to-skip and player redesign work.
