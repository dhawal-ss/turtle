<div align="center">

<img src="assets/ic_launcher-playstore.png" width="104" alt="Turtle's icon">

<h1>Turtle</h1>

<p>A modern music player that learns from what you play
</p>

<p>
<a href="#download">Download</a> ·
<a href="#what-you-get">What you get</a> ·
<a href="#updates">Updates</a> ·
<a href="#for-developers">For developers</a>
</p>

<p>
<a href="https://github.com/dhawal-ss/turtle/releases/latest/download/androidApp-release.apk"><img src="https://img.shields.io/badge/Android-APK-D4F55A?style=for-the-badge&logo=android&logoColor=white&labelColor=161616" alt="Download for Android"></a>
<a href="https://github.com/dhawal-ss/turtle/releases/latest/download/androidApp-release.apk"><img src="https://img.shields.io/badge/Android_TV-APK-D4F55A?style=for-the-badge&logo=android&logoColor=white&labelColor=161616" alt="Download for Android TV"></a>
<a href="https://github.com/dhawal-ss/turtle/releases/latest/download/Turtle-windows-x64-setup.exe"><img src="https://img.shields.io/badge/Windows-Installer-D4F55A?style=for-the-badge&logo=data%3Aimage%2Fsvg%2Bxml%3Bbase64%2CPHN2ZyB4bWxucz0iaHR0cDovL3d3dy53My5vcmcvMjAwMC9zdmciIHZpZXdCb3g9IjAgMCAyNCAyNCI%2BPHBhdGggZmlsbD0id2hpdGUiIGQ9Ik0wIDBoMTF2MTFIMHpNMTMgMGgxMXYxMUgxM3pNMCAxM2gxMXYxMUgwek0xMyAxM2gxMXYxMUgxM3oiLz48L3N2Zz4%3D&labelColor=161616" alt="Download for Windows"></a>
<br>
<a href="https://github.com/dhawal-ss/turtle/releases/latest/download/Turtle-macos-arm64.dmg"><img src="https://img.shields.io/badge/macOS-Apple_silicon-D4F55A?style=for-the-badge&logo=apple&logoColor=white&labelColor=161616" alt="Download for Macs with Apple silicon"></a>
<a href="https://github.com/dhawal-ss/turtle/releases/latest/download/Turtle-linux-x64.AppImage"><img src="https://img.shields.io/badge/Linux-AppImage-D4F55A?style=for-the-badge&logo=linux&logoColor=white&labelColor=161616" alt="Download for Linux"></a>
<a href="https://github.com/dhawal-ss/turtle/releases/latest/download/Turtle-ios.ipa"><img src="https://img.shields.io/badge/iPhone_%26_iPad-IPA-D4F55A?style=for-the-badge&logo=apple&logoColor=white&labelColor=161616" alt="Download for iPhone and iPad"></a>
</p>

<a href="https://ko-fi.com/H2N72BO3IY"><img src="https://ko-fi.com/img/githubbutton_sm.svg" height="36" alt="Support me on Ko-fi"></a>

<br><br>

<img src="turtle/docs/images/hero.png" alt="Turtle on two phones and a desktop: Home, the player, and Infinity Mix playing">

</div>

## What is this

Turtle plays YouTube Music. It builds mixes from your likes and skips, runs one endless queue you can
steer, and tells you why each song is there.

It's free and you don't need an account. Sign in to YouTube Music if you want your library and likes
in there. Skip it if you don't.

Turtle also has a page at [dhawal.org/turtle](https://dhawal.org/turtle/).

## Download

Use the buttons at the top, or pick a file from the
[latest release](https://github.com/dhawal-ss/turtle/releases/latest). Each release has a
`SHA256SUMS` file if you want to check your download.

| | File | Good to know |
| --- | --- | --- |
| Android 7 or newer | `androidApp-release.apk` | Open the APK and allow the install. |
| Android TV, Google TV | the same APK | Sideload it (the Downloader app or `adb install` both work). TVs get their own layout, made for a remote. |
| Windows 10 and 11 | `Turtle-windows-x64-setup.exe` | Run it. No admin rights needed. It isn't signed, so Windows may say it doesn't know the publisher. If you'd rather not install anything, `Turtle-windows-x64.zip` is the same app in a folder. |
| macOS 15 or newer | `Turtle-macos-arm64.dmg` (Apple silicon only) | It isn't signed, so macOS blocks it the first time. Open it once, then go to System Settings, Privacy & Security, and click Open Anyway. |
| Linux, x64 | `Turtle-linux-x64.AppImage` | `chmod +x` it, then run it. |
| iPhone and iPad, iOS 15 or newer | `Turtle-ios.ipa` | Unsigned. Install it with SideStore, AltStore or whatever sideloading tool you already use. It isn't on the App Store and won't be. |

Some of these have had more use than others. Android, Android TV and Windows have had the most
testing. The Mac and Linux builds come out of CI and haven't been used much. The iPhone build starts
fine in Apple's simulator and hasn't been run on a real phone yet, so expect rough edges there.

## What you get

<table>
<tr>
<td align="center" width="25%"><img src="turtle/docs/images/phone-home.png" alt="Home, with quick picks and Made for you mixes"></td>
<td align="center" width="25%"><img src="turtle/docs/images/phone-now.png" alt="The player"></td>
<td align="center" width="25%"><img src="turtle/docs/images/phone-queue.png" alt="The queue, each song tagged with why it is there"></td>
<td align="center" width="25%"><img src="turtle/docs/images/phone-explore.png" alt="Explore, with moods and genres"></td>
</tr>
<tr>
<td align="center"><b>Home</b><br>Mixes built from what you play</td>
<td align="center"><b>Now playing</b><br>More like this, less like this</td>
<td align="center"><b>Up next</b><br>Every song says why it's there</td>
<td align="center"><b>Explore</b><br>Moods, genres and charts</td>
</tr>
</table>

- **A Home that's yours.** Pick a few artists when you start, or just listen for a while. Home fills
  up with mixes built around them.
- **Infinity Mix.** One endless queue. You choose the moods and genres, and how adventurous it gets,
  from "mostly stuff I know" to "all new". Change your mind and the queue changes within a song.
- **It tells you why.** Songs in the queue carry a small tag: new, a favourite, chill, and so on.
- **Thumbs that do something.** "Less like this" skips the song and steers the mix away from it.
- **Search that forgives typos**, and looks through your library and YouTube Music at once. It finds
  albums by name and artist too.
- **It keeps going offline.** The queue shows which songs are on your device. Lose the internet and
  Turtle plays those, then carries on with the rest when it's back.
- **The usual things too:** synced lyrics, podcasts and audiobooks, downloads for offline, casting,
  and a bunch of themes (Nord, Catppuccin, Dracula, Gruvbox, Tokyo Night and a few more, plus one
  that takes its colour from the cover art).

What Turtle learns about your taste stays on your device. The things that do go over the network
(YouTube Music itself, lyrics lookups, the update check) are all listed on the
[privacy page](https://dhawal.org/turtle/privacy/).

### On a computer

<img src="turtle/docs/images/desktop-queue.png" alt="The desktop app: Home, the player bar, and the queue with each song tagged with why it is there">

### On a TV

<table>
<tr>
<td width="50%"><img src="turtle/docs/images/tv-home.png" alt="Home in the TV layout"></td>
<td width="50%"><img src="turtle/docs/images/tv-now.png" alt="The player in the TV layout"></td>
</tr>
</table>

The TV app is kept simple on purpose: find something, play it, and have it look good from the couch.

## Updates

Turtle checks this repo's releases for a new version when it starts. What happens next depends on
where you run it:

- **Android and Android TV:** the first update asks once for Android's permission to install apps.
  After that updates install on their own when nothing is playing (Android 12 and newer). Settings,
  Updates turns that off.
- **Windows, macOS and Linux:** it downloads the update in the background, checks it against
  GitHub's checksum and installs it when you close Turtle, or right away with Restart now.
- **iPhone and iPad:** it tells you and links to the release. Install the new IPA with the same tool
  you used the first time.

Everywhere except the TV there's also **Settings → About Turtle → Get the latest version**, which
opens the newest release.

What changed in each version is in the [changelog](turtle/docs/changelog.md).

## For developers

Turtle's own code is in [`turtle/`](turtle). Everything outside it is upstream code.

```
turtle/
  engines/   search and recommendations, plain Kotlin with no Android or UI in it
  bridge/    the one module that talks to upstream code
  ui/        Shell, Turtle's design: components and every screen
  site/      the pages at dhawal.org/turtle
  scripts/   build and CI helpers
  docs/      changelog, privacy policy, release steps
  HOOKS.md   every line changed in an upstream file, and why
```

What keeps upstream merges painless: features go in `turtle/`, and an upstream file ideally gets
just a one-line call into our code, written down in `HOOKS.md`.

Want to send a change? [CONTRIBUTING.md](.github/CONTRIBUTING.md) has the build steps, what the checks
mean, and what happens to a pull request. Pull requests are welcome.

To build it you need JDK 25 and, for the Android app, the Android SDK.

```sh
git clone --recursive https://github.com/dhawal-ss/turtle
cd turtle

./gradlew :androidApp:assembleDebug     # phone, tablet and TV app
./gradlew :desktopApp:run               # run the desktop app
./gradlew -p turtle/engines check       # engine tests, quick, no Android SDK needed
./gradlew :turtle-bridge:desktopTest :turtle-ui:desktopTest
bash turtle/scripts/build-ios.sh        # the IPA, on a Mac with Xcode 26
```

More reading:

- [Working on the fork](turtle/FORK.md): layout, branches, pulling in upstream
- [House rules](turtle/AGENTS.md): how code, tests and writing are done here
- [Release steps](turtle/docs/release.md)

Found a bug? [Open an issue](https://github.com/dhawal-ss/turtle/issues). Have an idea or a
question? [Start a discussion](https://github.com/dhawal-ss/turtle/discussions).

## Support

Turtle is free and stays free. If it ends up being your everyday player and you feel like buying me
a coffee, there's a [Ko-fi](https://ko-fi.com/H2N72BO3IY).

## Thanks

Turtle is a fork of [Metrolist](https://github.com/MetrolistGroup/Metrolist). Thank you to the
Metrolist team for their work.

Licensed under [GPL-3.0](LICENSE).
