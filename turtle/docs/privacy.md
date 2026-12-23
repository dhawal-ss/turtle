# Turtle privacy policy

Last changed: 6 December 2026. This covers Turtle on Android, Android TV, iPhone and iPad, Windows,
macOS and Linux. The same policy is at https://dhawal.org/turtle/privacy/, which is the page the app
opens.

## The short version

- Turtle has no server. I get nothing from your copy of the app: no account, no analytics, no
  listening data.
- What Turtle learns from your listening (for Infinity Mix, Steer, Your listening and the mixes on
  Home) isn't sent anywhere by Turtle. The one exception is Android's own app backup, if it's on
  for your phone; see "What stays on your device".
- Turtle does talk to other services to play music: YouTube Music above all, lyrics providers, and
  GitHub to check for updates. Each one is listed below, with what is sent and how to stop it.
- Turtle sends no crash reports. Metrolist, the app Turtle is forked from, can send them to its
  developers' Sentry project; Turtle switches that off and hides the switch.

## What stays on your device

- **Turtle's database (`turtle.db`).** Every play with its time, whether you skipped or finished it,
  likes, Not interested and Never play, your taste profile, what Turtle learns from radio pages about
  which songs go together, your artist picks, saved shelves and the state of Infinity Mix. On Android
  and iOS it is in the app's private data. On desktop it is in Turtle's data folder:
  `%LOCALAPPDATA%\TurtlePlayer` on Windows, `~/.turtleplayer` on macOS and Linux.
- **The library database.** Your library, playlists, downloads and the player's own play history, in
  the same places.
- **The Android drive log.** `no_backup/turtle-drive.log` and `turtle-drive.1.log` in the app's
  private data, together at most about 6 MB, with the oldest part deleted as it grows. Android's own
  backup and phone-to-phone transfer skip that folder. It records playback
  events and device signals (screen on or off, charging, Bluetooth and audio devices, network, and why
  the app last closed) so playback problems in the car can be diagnosed. It is never sent anywhere;
  you would have to copy it off the phone yourself. Other platforms have no drive log.
- **The desktop migration log.** If Metrolist was already on the computer, Turtle copies its library,
  settings and sign-in into its own folder on first start. `data-migration.log` in Turtle's data
  folder records which folders were copied, not what was in them.

Turtle's database is not part of the library backup (Settings, Backup and import), so that backup
file holds none of it. Turtle's own backup (Settings, Turtle data) does: it saves your plays, votes,
taste and Turtle settings to a file you choose. That file stays on the device unless you move it.

Android's own backup is a different thing. Today `turtle.db` and the library database are included
in it, so if your phone backs up apps to your Google account, or you move to a new phone with
Android's transfer, your plays and taste go along. That backup is tied to your account and, on
Android 9 and later with a screen lock, encrypted so Google can't read it, but it does leave the
phone. Turn off app backup in Android's settings if you don't want that.

## Your controls

- **Pause listening history** (Settings, Privacy, or "Don't save what I play for now" in the player's
  menu): songs you play are not recorded or used to learn your taste. Likes, playlist adds and Not interested still count, because you chose them.
- **Clear listening history** (Settings, Privacy): deletes every play Turtle has stored, imported
  history included, and what it learned from them, so recommendations start over. What you chose
  stays: likes, playlists, artist picks, hidden songs and artists, and the Infinity Mix's tuning.
- **Remove from your listening** (Your listening): deletes one song's plays.
- **Reset taste** (Settings, Recommendations): recommendations start over from your next play.
  Nothing is deleted, so you can undo it.
- **Not interested** and **Never play** (song menus): keep a song or artist out of your mixes and
  radio.
- **Uninstall** (Android, iPhone, iPad) or **delete Turtle's data folder** (desktop) removes
  everything listed above.
- **Back up Turtle data** and **Restore from a backup** (Settings, Turtle data): copy Turtle's
  plays, taste and settings to a file you choose, or bring them back from one.

## What leaves your device, and where it goes

| Recipient | What is sent | When | Default | How to stop it |
| --- | --- | --- | --- | --- |
| **YouTube and Google** (`music.youtube.com`, `googlevideo.com`, `ytimg.com`) | Your searches and search suggestions; requests for Home, Explore and Browse pages, artists, albums and playlists; the audio and artwork you play; your Google sign-in cookies when you are signed in. Turtle also asks YouTube for radio and related songs, seeded by songs you play, to build its mixes and radio | Whenever you use the app | On: Turtle plays music from YouTube Music | Sign out of your Google account in the app to stop sending it. Without YouTube the app cannot play streamed music |
| **Lyrics providers**: Lyprio, BetterLyrics (`boidu.dev`), lrc.red, Unison, LRCLIB, KuGou, SimpMusic (for music videos) and YouTube | The song's title, artist, album, length and YouTube video id | When lyrics are shown or fetched for the playing song | On, except Paxsenix, which Turtle turns off | Settings, Lyrics, Lyrics sources: switch off any provider |
| **Project Gutenberg** (`gutenberg.org`, a free library of books out of copyright) | The title of the audiobook, as a search of its catalogue, and a request for that book's text. Nothing about you is in it, but Project Gutenberg sees your IP address, as with any web request | When you open Read along on an audiobook | On | There is no switch yet: it happens only when you open Read along on an audiobook |
| **AI lyric translation** (OpenRouter, OpenAI, Anthropic, Google, DeepL, Google Translate and others you add) | The lyric text to translate | Only after you set up translation, with your own key where the service needs one | Off | Settings, Lyrics: turn translation off |
| **Crash reports** (Metrolist's Sentry project) | Nothing. Turtle turns crash reporting off in every build, including for anyone who turned it on in an earlier test build | Never | Off, no switch | Nothing to do |
| **GitHub** (update check) | A request to `api.github.com/repos/dhawal-ss/turtle` for Turtle's releases. Nothing about you is in it, but GitHub sees your IP address and the app's user agent, as with any web request. Updates download from `github.com` | When the app starts, then at most once an hour while it runs | On | There is no switch for it in Turtle's settings yet. Block the app's network access to stop it |
| **Last.fm, ListenBrainz** | What you play, with times (scrobbles) | Only after you sign in to them | Off | Settings, Integrations: sign out or turn scrobbling off |
| **Discord** (Rich Presence) | The song you are playing, shown on your Discord profile | Only after you connect Discord | Off | Settings, Integrations: turn it off |
| **SponsorBlock** (`sponsor.ajay.app`) | The video id of what you play, to skip marked segments | Only if you turn it on | Off | Turn it off where you turned it on |
| **Animated artwork and canvas sources** (YouTube, Spotify canvas, Apple Music), **Apple Music artist images** | The song or artist you are looking at | Only if you turn them on | Off | Turn them off where you turned them on |
| **Return YouTube Dislike** (`returnyoutubedislikeapi.com`) | Nothing. The song Details sheet would send this service the id of the song you are looking at, to show like and dislike counts. It has no setting, so Turtle stops the request before it leaves the device and the counts are not shown | Never | Blocked | Nothing to do |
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

**Car lights** is an Android feature that is off until you turn it on. It sends colours taken from
the playing song's artwork to a Bluetooth light controller in your car, and looks for that
controller with a Bluetooth scan; on Android 11 and older, Android only allows such a scan with the
location permission, and Turtle does not read your location.

**Updates install by themselves.** On Android this needs Android's permission to install apps, which
Android asks you for the first time Turtle installs an update (or root or Shizuku, if you choose one
of them); Settings, Updates turns it off. On Windows, macOS and Linux Turtle downloads the update in
the background and installs it when you close the app. Every update comes from Turtle's GitHub
releases and is checked against GitHub's checksum (on Android, also against Turtle's signing key)
before it is installed.

Turtle never sends its listening history, taste profile or drive log to anyone.

## Sign-in details and keys

Your YouTube sign-in, Last.fm, ListenBrainz and Discord sessions, translation API keys and the
Spotify session are stored on the device, encrypted where the platform allows: Android's Keystore on
Android, Windows' per-user encryption on Windows, the Keychain on macOS, iPhone and iPad, and the
Secret Service on Linux. They are sent only to the service they belong to.

## Deleting your data

- Turtle's listening history: Settings, Privacy, Clear listening history.
- Everything on the device: uninstall on Android, iPhone or iPad, or delete Turtle's data folder on
  desktop (`%LOCALAPPDATA%\TurtlePlayer`, or `~/.turtleplayer`).
- What other services hold (your YouTube history, scrobbles) is kept by them under their own
  policies; delete it with them.

## This website

The pages at dhawal.org/turtle are separate from the app. The site's host, Cloudflare, counts page
views with its Web Analytics, which Cloudflare says uses no cookies and doesn't follow people from
site to site. The download buttons go to GitHub. Nothing on the site knows what you do in the app.

## Changes and questions

Every change to this policy is in this file's history in the repository. Questions go in the
repository's issues: https://github.com/dhawal-ss/turtle/issues.
