# Technical references

Notes on the code Turtle inherits from upstream: how playback, caching, the desktop runtime and the
YouTube client behave, and what to watch for when you change them. Read the one for the area you are
touching. None of them is needed for a first change.

To build Turtle and send a change, start with [CONTRIBUTING.md](../.github/CONTRIBUTING.md). Turtle's
own code and rules are under [turtle/](../turtle/FORK.md).

These notes are upstream's and say "Metrolist" throughout. Some mention upstream's CI and packaging,
which Turtle does not carry; Turtle's checks are in the contributing guide.

| Area | Reference |
| --- | --- |
| Building, the code map, where a change goes | [Development](development.md) |
| Checks to run for each kind of change | [Checks](checks.md) |
| UI text and translations | [Strings](strings.md) |
| Desktop packaging, login, logs and runtime | [Desktop](desktop.md) |
| Desktop Native Image experiment and measurements | [Native Image experiment](desktop-native-image.md) |
| Artwork, animated covers and system colors | [Rendering](rendering.md) |
| Media menus, action ownership and platform differences | [Media menus](media-menus.md) |
| YouTube integration, pagination and live tests | [InnerTube](innertube.md) |
| Cache, downloads and storage safety | [Audio caching](audio-cache.md) |
| Crash recovery, saved reports and downgrade safety | [Crash recovery](crash-recovery.md) |
| Android service binding and startup | [Android startup](android-startup.md) |
| Device pairing and remote playback | [Device Connect](device-connect.md) |
| Shared rooms, codecs and invitation links | [Listen Together](listen-together.md) |
| Playback failures and automatic error skipping | [Playback errors](playback.md) |
| Audio processing and equalizer profiles | [Audio processing](audio-processing.md) |
| iOS Opus playback | [iOS Opus](ios-opus.md) |
| Release build bottlenecks, caching and compiler settings | [Build performance](build-performance.md) |
| Compatibility holds and build warnings | [Dependency updates](dependencies.md) |
| Restrictions on the embedded server | [Running without kotlin-reflect](kotlin-reflect.md) |
| Where test fixtures come from and how to regenerate them | [Test fixtures](test-fixtures.md) |
| Romanization, dictionary downloads and language detection | [Romanization](romanization.md) |
| Imported translation credits and revisions | [Translation attribution](translation-attribution.md) |

Turtle's release steps are in [turtle/docs/release.md](../turtle/docs/release.md) and its release
history in [turtle/docs/changelog.md](../turtle/docs/changelog.md).
