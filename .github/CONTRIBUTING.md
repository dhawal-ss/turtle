# Contributing to Turtle

Thanks for wanting to help. Bug fixes, features, docs and bug reports are all welcome, and you don't
need permission to send a fix. For something big, [start a discussion](https://github.com/dhawal-ss/turtle-player/discussions)
first so you don't build something that can't be merged.

## Getting it to build

You need Git and JDK 25 (25.0.5.1 or newer; the build checks and tells you if yours is older).
The Android app also needs the Android SDK, and the iPhone app needs a Mac with Xcode 26. No API
keys or accounts are needed to build or run anything.

```sh
git clone --recursive https://github.com/dhawal-ss/turtle-player
cd turtle-player

./gradlew :desktopApp:run               # run the desktop app, the quickest way to try a change
./gradlew :androidApp:assembleDebug     # phone, tablet and TV app (installs next to a release build)
bash turtle/scripts/build-ios.sh        # the IPA, on a Mac
```

The first build downloads a lot and takes a while. Later ones are much quicker.

## Where things are

Turtle's own code is in [`turtle/`](../turtle):

```
turtle/
  engines/   search and recommendations, plain Kotlin with no Android or UI in it
  bridge/    the one module that talks to upstream code
  ui/        Shell, Turtle's design: components and every screen
  site/      the pages at dhawal.org/turtle
  docs/      changelog, privacy policy, release steps
```

Everything outside `turtle/` is upstream code: the project Turtle started from, which still gets
merged in now and then. Playback, the YouTube Music client, downloads and the database live there.

## Changing upstream code

You're allowed to. The only catch is that every line changed outside `turtle/` can conflict the
next time upstream is merged, so:

- If the change can live in `turtle/` and be called from one line in the upstream file, do it that
  way. [`turtle/HOOKS.md`](../turtle/HOOKS.md) has plenty of examples.
- If the right fix really is in an upstream file, make it there and say so in the PR.

The check called `hook-ledger` will list the upstream files your PR touches. On a pull request
that's a note for me, not a failure: I add the ledger entry when I merge, so you don't have to
learn how it works.

## Tests

```sh
./gradlew -p turtle/engines check                               # engines, quick, any JDK 21 or newer
./gradlew :turtle-bridge:desktopTest :turtle-ui:desktopTest     # bridge and screens
```

If you change how search or recommendations behave, add or update a test in `turtle/engines`.
Those are plain unit tests and run in seconds. Screens have tests too, but for a UI change a
screenshot in the PR is the most useful thing you can add. Upstream code doesn't need new tests.

## Sending a pull request

- Branch from `main` and open the PR against `main`.
- One thing per PR is easiest to review. Say what it changes and how you tried it.
- Any clear commit message is fine. I use [Conventional Commits](https://www.conventionalcommits.org)
  (`fix(turtle-ui): ...`) and may tidy the title when merging.
- The `Turtle verify` checks run on every PR: engine tests, bridge and screen tests, and a desktop
  and Android compile. On your first PR GitHub waits for me to approve the run. If a check fails
  on something that looks unrelated to your change, say so and I'll look.
- AI tools are fine. Run what they write before you send it.

I read everything, but this is a one-person project, so a reply can take a few days.

## A few things that will get a PR sent back

- Listening history stays on the device. Anything that sends data anywhere has to be off by
  default and written up in the [privacy policy](../turtle/docs/privacy.md).
- No code from Namida, no MusicBrainz genre or tag data, and nothing that scrapes Spotify. These
  are licence problems, not taste.
- Words people read go in the string resources, not in code, and are written plainly. No sales
  talk.
- Listen Together and a DJ mode were tried and dropped. Please don't bring them back without
  talking first.

## More reading

- [Working on the fork](../turtle/FORK.md): layout, branches, pulling in upstream
- [House rules](../turtle/AGENTS.md): how code, tests and writing are done here, also what AI
  coding tools read
- [Release steps](../turtle/docs/release.md)
- [Technical references](../docs/README.md) for the code Turtle inherits: playback, caching, the
  desktop runtime, the YouTube client

## Licence

Turtle is [GPL-3.0](../LICENSE). By sending a pull request you agree your change is under the same
licence.
