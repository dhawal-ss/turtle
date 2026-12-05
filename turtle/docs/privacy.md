# Turtle privacy policy

Last changed: 4 December 2026. This page covers Turtle Player on Android and desktop (Windows, macOS
and Linux). Turtle is built on Metrolist, a YouTube Music client; where a feature is Metrolist's, this
page says so.

## The short version

- Turtle has no server of its own. Its developer receives nothing from your copy of the app: no
  account, no analytics, no listening data.
- Turtle's own listening history (what Infinity, Steer, Your listening and the mixes on Home learn
  from) never leaves your device.
- Turtle does talk to other services to play music: YouTube Music above all, lyrics providers, and
  GitHub to check for updates. Each is listed below, with what is sent and how to stop it.
- Crash reports are off unless you turn them on, and then go to Metrolist's Sentry project, not to
  Turtle.

## What stays on this device

- **Turtle's database (`turtle.db`).** Every play with its time, whether you skipped or finished it,
  likes, Not interested and Never play, your taste profile, the co-listening graph Turtle learns from
  radio pages, your artist picks, kept shelves and the state of Infinity. On Android it is in the
  app's private data. On desktop it is in Turtle's data folder: `%LOCALAPPDATA%\TurtlePlayer` on
  Windows, `~/.turtleplayer` on macOS and Linux.
- **Metrolist's library database.** Your library, playlists, Metrolist's own play history and
  downloads, in the same places.
- **The Android drive log.** `files/turtle-drive.log` and `turtle-drive.1.log` in the app's private
  data, together at most about 6 MB, with the oldest part deleted as it grows. It records playback
  events and device signals (screen on or off, charging, Bluetooth and audio devices, network, and why
  the app last closed) so playback problems in the car can be diagnosed. It is never sent anywhere;
  you would have to copy it off the phone yourself. Desktop has no drive log.
- **The desktop migration log.** `data-migration.log` under Turtle's desktop data folder records the
  one-time copy of Metrolist's data on first start: which folders were copied, not their contents.

Turtle's database is not part of Metrolist's backup (Settings, Backup and restore), so a backup file
you make or share holds none of it.

## Your controls

- **Pause listening history** (Settings, Privacy): songs you play are not recorded or used to learn
  your taste. Likes, playlist adds and Not interested still count, because you chose them.
- **Clear listening history** (Settings, Privacy): deletes every play Turtle has stored, imported
  history included.
- **Remove from your listening** (Your listening): deletes one song's plays.
- **Reset taste** (Settings, Recommendations): recommendations start over from your next play.
  Nothing is deleted, so you can undo it.
- **Not interested** and **Never play** (song menus): keep a song or artist out of your mixes and
  radio.
- **Uninstall** (Android) or **delete Turtle's data folder** (desktop) removes everything listed above.

Exporting and importing Turtle's own data are not available yet.

## What leaves the device, and to whom

| Recipient | What is sent | When | Default | How to stop it |
| --- | --- | --- | --- | --- |
| **YouTube and Google** (`music.youtube.com`, `googlevideo.com`, `ytimg.com`) | Your searches and search suggestions; requests for Home, Explore and Browse pages, artists, albums and playlists; the audio and artwork you play; your Google sign-in cookies when you are signed in. Turtle itself also asks YouTube for radio and related songs, seeded by songs you play, to build its mixes, radio and co-listening graph | Whenever you use the app | On: Turtle plays music from YouTube Music | Sign out of your Google account in the app to stop sending it. Without YouTube the app cannot play streamed music |
| **Lyrics providers**: Lyprio, BetterLyrics (`boidu.dev`), lrc.red, Unison, LRCLIB, KuGou, SimpMusic (for music videos) and YouTube | The song's title, artist, album, length and YouTube video id | When lyrics are shown or fetched for the playing song | On, except Paxsenix, which Turtle turns off | Settings, Lyrics, Lyrics sources: switch off any provider |
| **Project Gutenberg** (`gutenberg.org`, a free library of books out of copyright) | The title of the audiobook, as a search of its catalogue, and a request for that book's text. Nothing about you is in it, but Project Gutenberg sees your IP address, as with any web request | When you open Read along on an audiobook | On | There is no switch yet: it happens only when you open Read along on an audiobook |
| **AI lyric translation** (OpenRouter, OpenAI, Anthropic, Google, DeepL, Google Translate and others you add) | The lyric text to translate | Only after you set up translation, with your own key where the service needs one | Off | Settings, Lyrics: turn translation off |
| **Metrolist's Sentry project** (crash reports) | Crashes, errors, performance data and playback details, such as which track was playing. Sign-in details are removed first. Metrolist's developers receive them, not Turtle | When something goes wrong, only if you turned crash reports on | Off | Settings, Privacy: turn crash reports off |
| **GitHub** (update check) | A request to `api.github.com/repos/dhawal-ss/turtle-player` for Turtle's releases. Nothing about you is in it, but GitHub sees your IP address and the app's user agent, as with any web request. Updates download from `github.com` | When the app checks for updates, usually when it starts | On (Metrolist's default) | Turtle's settings do not show Metrolist's "Check for updates" switch yet, so it cannot be turned off from Turtle today. Block the app's network access to stop it |
| **Last.fm, ListenBrainz** | What you play, with times (scrobbles) | Only after you sign in to them | Off | Settings, Integrations: sign out or turn scrobbling off |
| **Discord** (Rich Presence) | The song you are playing, shown on your Discord profile | Only after you connect Discord | Off | Settings, Integrations: turn it off |
| **SponsorBlock** (`sponsor.ajay.app`) | The video id of what you play, to skip marked segments | Only if you turn it on | Off | Turn it off where you turned it on |
| **Animated artwork and canvas sources** (YouTube, Spotify canvas, Apple Music), **Apple Music artist images** | The song or artist you are looking at | Only if you turn them on | Off | Turn them off where you turned them on |
| **Return YouTube Dislike** (`returnyoutubedislikeapi.com`) | Nothing. The song Details sheet Turtle inherits from Metrolist would send this service the id of the song you are looking at, to show like and dislike counts. It has no setting, so Turtle stops the request before it leaves the device and the counts are not shown | Never | Refused | Nothing to do |
| **Deezer and Spotify playlist import** | The playlist you import; for Spotify, your Spotify session while the import runs | Only while you use the importer | Not used unless you open it | Don't use it. Turtle forgets the stored Spotify session at every start |

**Device Connect and casting** talk to devices on your own network only.

**Signing a TV in from your phone** sends your YouTube sign-in (the same cookies the phone itself
uses) from the phone to the TV, across your own network and nowhere else. It is sealed so that only
the TV whose code you scanned can read it. It happens only when you scan the code on the TV, see
the same four digits on both screens, and press Sign in the TV on the phone; Cancel sends nothing.
The TV then has YouTube confirm the sign-in, as it would for one typed on the TV. While its code is
on screen, ten minutes at most, the TV answers one port on your network; the page it serves there
holds nothing about you. Android 17 asks before Turtle on the phone may reach devices on your
network, and Turtle asks for that only at this step.

**Car lights and silent updates** are two Android features Turtle inherits from Metrolist. Both are
off until you turn them on, and both add entries to the list of permissions Android shows for the
app. Car lights sends colours taken from the playing song's artwork to a Bluetooth light controller
in your car, and looks for that controller with a Bluetooth scan; on Android 11 and older, Android
only allows such a scan with the location permission, and Turtle does not read your location.
Installing updates without a prompt uses Android's own permission for that, or root or Shizuku if
you choose one of them; the update still comes from Turtle's GitHub releases.

Turtle never sends its listening history, taste profile, co-listening graph or drive log to anyone.

## Sign-in details and keys

Your YouTube sign-in, Last.fm, ListenBrainz and Discord sessions, translation API keys and the
Spotify session are stored on the device, encrypted where the platform allows: Android's Keystore on
Android, Windows' per-user encryption on Windows, the Keychain on macOS and the Secret Service on
Linux. They are sent only to the service they belong to.

## Deleting your data

- Turtle's listening history: Settings, Privacy, Clear listening history.
- Everything on the device: uninstall on Android, or delete Turtle's data folder on desktop
  (`%LOCALAPPDATA%\TurtlePlayer`, or `~/.turtleplayer`).
- What other services hold (your YouTube history, scrobbles, crash reports in Metrolist's Sentry) is
  kept by them under their own policies; delete it with them.

## Changes and questions

This file's history in the repository is the record of every change to this policy. Ask questions in
the repository's GitHub issues: https://github.com/dhawal-ss/turtle-player/issues.
