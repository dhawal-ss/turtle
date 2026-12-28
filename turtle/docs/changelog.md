# Turtle changelog

What changed in each Turtle release, newest first. Changes that come from upstream aren't repeated
here.

If you're cutting a release: it needs a `## <version>` section here that matches `version` in
`turtle/branding.properties`. The release workflow refuses to publish without one, `TurtleReleaseTest`
checks it on every test run, and the section's text becomes the release notes. So write it for the
people downloading, the way you'd tell a friend what's new ("How we write" in `turtle/AGENTS.md`).

## 0.1.6

For Windows again. The other apps are the same as 0.1.5 with a new number.

- **Windows has an installer.** Get `Turtle-windows-x64-setup.exe`. It puts Turtle in the Start menu
  and in Windows' list of installed apps, with a normal uninstall, and doesn't ask for admin rights.
  Turtle still updates itself after that. The zip is still there if you'd rather have a folder you can
  move around.
- **Restart now works.** When an update was ready and you pressed Restart, the window could close while
  Turtle kept running where you couldn't see it. Then the update couldn't go in, and you stayed on the
  old version without being told. Turtle closes properly now, and gives up waiting after 15 seconds.

Things to know:

- On 0.1.3, 0.1.4 or 0.1.5, don't use the Restart button to get this one, because the old button can
  still hang. Close Turtle with the X, wait ten seconds and open it again. If it's still the old
  version, restart the computer, or end Turtle in Task Manager, and try once more.
- Going from the zip to the installer keeps your library and settings. Install it, check that
  everything is there, then delete the old folder. If you made your zip copy portable with
  `portable.txt`, its data stays in that folder and the installed Turtle won't see it.
- Uninstalling leaves your library and settings in `%LOCALAPPDATA%\TurtlePlayer`. Delete that folder if
  you want them gone too.
- Turtle isn't signed, so Windows may say it doesn't know the publisher. Windows Defender also blocked
  the 0.1.5 zip on one of our computers. Its files scanned clean once unpacked, so we think that was a
  false alarm. If Defender stops this version for you, please tell us.
- Intel Macs stay on 0.1.3.

## 0.1.5

A small one, for Windows. The other apps are the same as 0.1.4 with a new number.

- **The Windows taskbar says Turtle.** If you updated in the same folder as an older version, a
  right-click on the taskbar icon could still say Metrolist. Windows remembers a program's name by
  where it is and doesn't look again. Turtle now clears the old name when it starts.

Things to know:

- If the taskbar still shows the old name the first time, close Turtle and open it again. If that
  doesn't help, please tell us.
- Everything new in 0.1.4 is in here too, so have a look at those notes if you skipped it.
- Intel Macs stay on 0.1.3.

## 0.1.4

Mostly about what happens when the internet goes away.

- **The queue tells you what plays offline** on Android and desktop. Open Up next and it says how many
  of the coming songs are on this device. Tap that line to see which ones need a connection. On
  Android you can download the rest from there, and if nothing is downloaded yet there's a small
  download button at the top of the queue.
- **On desktop, a queue keeps going without internet.** It used to stop at the first song that wasn't
  on your computer. Now it goes on to the next one that is. If there isn't one, it waits up to two
  minutes and starts when the internet is back.
- **Music doesn't start by itself hours later.** If your phone or computer went to sleep while a song
  was waiting for the internet, it could start playing when you woke it. After two minutes it stays
  paused now, asleep or not. The player says "Lost the connection", and Play tries again.
- **On desktop, songs no longer load and then stay silent.** If the first address for a song didn't
  work, Turtle got another one but never pressed play on it.
- **A damaged download doesn't stop the music.** Turtle streams that song instead, or goes on to the
  next one when you're offline. It also tells you which download is damaged, with a button to download
  it again. The old file stays until the new one is there and plays.
- **A song that loses the internet halfway doesn't leave you in silence.** After about 10 seconds
  Turtle goes on to the next song that's on your device. If there isn't one, it waits like before.
  Podcasts always wait, so you don't lose your place.
- **You can see that a song is waiting, and stop it.** The play button shows Pause while Turtle waits
  for the internet. It used to show only a spinner.
- **On Android, a song that was waiting for the internet starts when it's back.** It used to stay
  silent until you pressed play. It waits two minutes, and if you press pause it stays paused. If you
  start something in another app meanwhile, Turtle stays quiet too.
- **On Android, the player stays put when you change the text size** or switch between light and dark.
  If it was open, it used to vanish, bar and all, until you restarted Turtle.
- **What you press counts while music moves to another device.** If you pressed pause before the move
  was done, the music could start anyway, or play on both. Skipping and jumping to a spot in the song
  now end up on the right song too, and picking this device again calls the move off. A move that
  goes wrong halfway is much less likely to end with both devices playing.
- **Tuning a mix leaves your own songs alone** after you close and reopen Turtle too, and songs you
  moved stay where you put them.
- **Search finds albums by name and artist**, and a remix or live version when you type its name. A
  Japanese song typed in Latin letters, like "yoru ni kakeru", comes first now instead of songs that
  only look similar.
- **Long words on Home's mix cards stay in one piece**, with large text and without. On small phones
  with large text, the Infinity card takes up less of the screen.
- **Right-to-left languages:** numbers and song titles in English no longer come out in the wrong
  order.
- **The old name is gone from a few more places:** the microphone and network questions on iPhone and
  iPad, the window and menu entry on Linux, the shared download folder on Android, and the names of
  backups, logs and pictures you save. They say Turtle now. What you saved or downloaded before still
  works.

Things to know:

- **No more updates for Intel Macs.** 0.1.3 is the last version for them. It keeps working, but
  Turtle won't offer a newer one. Macs with Apple silicon still get every update.
- We tested moving music between devices with two simulated ones, not with a real phone and computer
  yet. If a move goes wrong, tell us which devices they were.
- On Linux, if you pinned Turtle to your dock or taskbar, pin it again after this update. On a Mac,
  macOS may ask again if Turtle can look for devices on your network.
- Discord still shows the old name in places. Turtle needs its own Discord app for that.
- The iPhone and iPad file can show up about half an hour after the others.
- It's built on the same upstream code as 0.1.3, from 5 December 2026.

## 0.1.3

The first update since 0.1.0. Music on TVs doesn't stop by itself any more, the desktop app is
quicker, and a lot of small things got fixed.

- **Music on the TV doesn't stop after a few minutes.** When nobody touched the remote for a while,
  the TV started its screensaver, and some TVs (TCL's, at least) pause whatever is playing when that
  happens. Now Turtle keeps the screen on while something is playing. Pause it and the screensaver
  comes back on the TV's usual timer.
- **A song that won't play gets skipped** instead of stopping everything. If three in a row fail, or
  the internet drops, it still stops. If you liked it the old way, turn off "Skip to the next song
  on error" in Settings, Playback & audio.
- **Deleted plays stay deleted.** After clearing your history, a play could come back the next time
  Turtle started. Clearing now also forgets what Turtle learned from those plays. Your likes,
  playlists and artist picks stay.
- **Queue edits work properly on desktop.** Dragging songs around could do nothing at all. Clearing
  a long queue is one step now, and Undo puts everything back. If a change can't be made, Turtle
  says so.
- **Quicker on Windows.** On our test PC Turtle opens in about 1.4 seconds instead of 2.7, uses
  about a quarter less memory when idle, and starts the first song in about half a second instead
  of 1.6.
- **Fewer gaps and lost taps on desktop.** About a third of song changes had a fifth of a second of
  silence in them. Pressing Pause while a song was still loading did nothing. A crossfade could fade
  to silence if the next song was slow. Those are fixed.
- **Jumping far ahead in a song on desktop** drops you back where you were much less often. It can
  still happen when YouTube refuses the request, and then Turtle tells you.
- **Better on slow connections.** On desktop the next song used to download over the one you're
  hearing. Now it waits its turn. If the next song fails to load, Turtle tries it once more.
- **Songs from an imported playlist file play on Windows.** They didn't start at all before.
- **Search keeps up with your typing**, also in big libraries. Offline, it no longer misses a
  downloaded song because too many others matched first.
- **Search says why it's empty**: offline, no answer, or hidden by your own blocks. Downloads show
  what's waiting, paused or failed, and you can retry only the failed ones.
- **Don't save what I play for now** is in the player's menu, for when a friend picks the music or
  you play rain sounds all night. The queue shows it's on, and it stays on until you turn it off.
- **Large text and right-to-left languages work better.** Words aren't cut in the middle, the
  player's menu scrolls on small phones, and swipes and arrows go the right way.
- **It's called Turtle on Windows and Mac too.** On Windows the taskbar icon was a blank white
  square. Now it's the turtle, and the file's properties and Task Manager say Turtle. On a Mac, the
  app in the DMG is `Turtle.app`, and the menu bar and the question about finding devices on your
  network say Turtle.
- **Less work on phones and TVs.** While a song plays, Home redraws about a quarter as often as it
  did.
- Turning off "TV layout" doesn't hide the mini player any more.
- On Linux, Turtle no longer starts itself twice each time you open it.

Things to know:

- This is the first time Turtle updates itself. On Android it asks once for permission to install
  apps.
- On a TV, the screen stays on for as long as music plays. Leave something playing all night and
  the TV stays on all night.
- If 0.1.0 is already on your Mac, the update fixes the menu bar, but the app's file keeps its old
  name. To get `Turtle.app`, drag the app from the new DMG into Applications and delete the old
  one. Your library and settings stay either way.
- Nobody has used Turtle on a real Mac, Linux PC, iPhone or iPad yet. The Mac app gets started once
  on a test Mac before each release, and the iPhone app in Apple's simulator. If something is off,
  tell us.
- Nothing is signed for Windows or Mac, so the first-start warnings from 0.1.0 still apply.
- Last.fm sign-in still fails. It needs a key from Last.fm that Turtle doesn't have yet.
- The Discord status still says Metrolist. Turtle needs its own Discord app for that.

## 0.1.0

The first release. There are builds for Android, Android TV, Windows, macOS, Linux, and iPhone and
iPad (sideloaded).

What's in it:

- **Home built from your listening.** Pick a few artists when you start, or just play music, and
  Home fills up with mixes made around them.
- **Infinity Mix.** An endless queue you can steer. Pick moods and genres, set how adventurous it
  gets, and it changes within a song. It starts right away from your own music and picks up where it
  left off after a restart.
- **Reasons.** Songs on Home and in the queue say why they're there.
- **Search** that forgives typos and ranks your library and YouTube Music together. It leaves out
  what you blocked, shows library matches as you type, and sticks to songs you can actually play
  when you're offline.
- **Radio that knows you.** Autoplay and Start radio lean toward your taste, and skip songs and
  artists you marked Not interested.
- **A new look everywhere.** Home, Search, Library, Explore, playlists, albums, artists, podcasts,
  the player, the queue, lyrics, menus and settings, plus a set of themes to pick from.
- **A TV layout** for Android TV and Google TV, made for a remote. You can sign in by scanning a code
  with your phone.
- **Explore** has every mood and genre YouTube Music offers.
- **Your listening.** A page for Turtle's own history, where you can remove single plays or clear
  the lot.
- **Queue.** Play next and Add to queue can be undone, and every row has its own menu.
- **Turtle data backup.** Settings, Turtle data saves your plays, taste and Turtle settings to a
  file, and restores them on another device.
- **Updates.** Turtle updates itself. On Android and Android TV the first update asks once for
  Android's permission to install apps; after that, updates install on their own when nothing is
  playing (Android 12 and later; Settings, Updates turns this off). On Windows, macOS and Linux it
  downloads the update in the background, checks it against GitHub's checksum and installs it when
  you close Turtle, or straight away with Restart now. iPhone, iPad, and desktop copies that can't
  update themselves get a notice once per version with a button to the releases page, and you can
  close it. Settings also has a "Get the latest version" row.
- **Playback fixes.** Music no longer stalls in the car, prefetching doesn't hold up the song it's
  loading, the play button shows when a song is still loading, a song that gets stuck mid-play is
  skipped with a message instead of hanging, and less runs in the background with the screen off.
- **Privacy.** What Turtle learns from your listening stays on your device. Paxsenix lyrics are off
  unless you turn them on, Turtle sends no crash reports (it switches off Metrolist's), and Settings and first run
  link to the [privacy policy](https://dhawal.org/turtle/privacy/).

Things to know:

- Windows is a zip you unpack. There's no installer yet, and the app isn't signed, so Windows may
  warn you the first time: choose More info, then Run anyway.
- Turtle is a fork of Metrolist 14.1.0 (their code as of 5 December 2026). Thank you to the
  Metrolist team for their work. If Metrolist is on your computer, Turtle copies its library,
  settings and sign-in into its own folder on first start and leaves the originals alone.
- The Mac and Linux builds aren't signed, and nobody has run them on a real Mac or Linux PC yet. On
  a Mac, right-click the app and choose Open the first time. The app in the DMG is still named
  `Metrolist.app`; it's Turtle inside, and the name gets fixed in a later release.
- The iPhone and iPad build has only been run in Apple's simulator so far.
- Last.fm scrobbling isn't set up in this release yet, so signing in to Last.fm fails.
- If you had a Turtle test build on Android, its history doesn't carry over, because the app id
  changed (`turtle/docs/release.md` has the details).
