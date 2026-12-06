# Working on the Turtle Player fork

Turtle Player is a fork of [Metrolist](https://github.com/MetrolistGroup/Metrolist) (GPL-3.0). We
inherit playback, platforms and YouTube resilience from upstream, and own search,
recommendations and design. Our code lives beside upstream, never inside it.

## Layout

```
turtle/
  engines/          Standalone Gradle build, pure Kotlin Multiplatform (commonMain only)
    core/           :turtle-core    TrackKey, TrackMeta, TextNormalizer, TitleCanonicalizer
    events/         :turtle-events  PlayEvent log, ListeningSessionTracker, history importers
    search/         :turtle-search  Fuzzy, lyrics and merged search with intent detection
    taste/          :turtle-taste   Candidate generation, ranking, exploration, surfaces
  bridge/           :turtle-bridge  Our seams on upstream APIs: SQLite event store, player observer, Koin module
  ui/               :turtle-ui      Shell: the Turtle design system (tokens, fonts, components) and screens
  site/             The web pages (home and privacy policy), plain HTML
  docs/             Changelog, privacy policy, release steps, README images
  scripts/          Build, release and CI helpers (hook-ledger guard, upstream prune, icons, site)
  HOOKS.md          Every line changed in an upstream file
  upstream-removed.txt  Upstream files and folders we do not keep
  AGENTS.md         Rules for humans and agents working on our code
```

The engines build on their own, without the Android SDK, so their tests are fast:

```
./gradlew -p turtle/engines check
```

## Branches and remotes

| Name | Meaning |
| --- | --- |
| `upstream` remote | `MetrolistGroup/Metrolist` |
| `origin` remote | `dhawal-ss/turtle-player` |
| `upstream-mirror` | Tracks `upstream/main` untouched. Never commit to it. |
| `main` | Ours. Contributors send pull requests into it (`.github/CONTRIBUTING.md`). No force pushes. |

## Merging upstream

Automated daily by `.github/workflows/turtle-upstream-sync.yml`, which needs the repository secret
`TURTLE_SYNC_TOKEN` (see `turtle/docs/release.md`). It updates `upstream-mirror`, merges upstream
into one rolling `sync/upstream` branch and opens or updates a single PR into `main`, which runs
Turtle verify. The bot force-pushes `sync/upstream`, so never commit on it. Conflicts that are only
about files we do not keep or have replaced (see below) it settles by itself. On any other conflict
the job fails, lists the conflicted files in its run summary and pushes nothing; merge by hand on
`main` instead:

```
git fetch upstream
git checkout main
git merge upstream/main
bash turtle/scripts/prune-upstream.sh
```

`prune-upstream.sh` removes the upstream files we do not keep (`turtle/upstream-removed.txt`),
which every merge brings back or stops on, and keeps our own copy of the files we replaced
(`README.md`, `docs/README.md`, the funding file, the issue and pull request templates). Run it
whether or not the merge stopped: it stages what it does, commits nothing, and lists any conflict
that is left for you. Then commit: `git commit` finishes a merge that stopped, `git commit --amend
--no-edit` adds to one that went through. A new workflow of upstream's is removed and added to the
list as well, so nothing of upstream's starts running here.

The hook guard (`turtle/scripts/check-hooks.sh`) skips upstream merge commits (a second parent with
no `turtle/` tree) and upstream's own commits, so the merge needs no `HOOKS.md` row; conflict
resolutions inside it are not checked by the guard, so review them against `HOOKS.md`.

1. Conflicts can only happen at the lines in `HOOKS.md`. Re-apply the hook on top of upstream's
   new code; the owner listed in `HOOKS.md` reviews. Before committing the merge, list what Turtle
   still changes in upstream's files and read it against the ledger, file by file:
   `git diff --cached --numstat --diff-filter=d upstream/main -- . ':!turtle' ':!.github/workflows/turtle-*'`
   (`--diff-filter=d` leaves out the files we deleted on purpose).
   When upstream reshapes the code around a hook, look for a smaller hook: on 5 Dec 2026 upstream
   folded four fallbacks into one function and #67 went from four lines to one.
2. If upstream refactored an API we use, fix it in `:turtle-bridge` only. Engines never import
   upstream code.
3. Run `./gradlew -p turtle/engines check` plus the app builds and playback canaries. The app
   builds need the Java version upstream's root `build.gradle.kts` asks for (25.0.5.1 or newer
   since 5 Dec 2026; it refuses older ones); the engines build on their own and do not.
4. When upstream adds an alternate app icon, add its colourway to `turtle/scripts/TurtleIcons.java`
   and run it (HOOKS.md #47), so no picture of upstream's ships under Turtle's name. Then dry-run
   `turtle/scripts/build-ios.sh`: its text replacements stop with a message when upstream moved
   the lines they patch.
5. Stable releases are cut only from commits whose upstream merge is at most seven days old.

## What the repository does not carry

Only what Turtle needs to build, ship and be worked on is in here.

- Upstream's store listing, its packaging for other package managers (AUR, Flatpak, Nix), its
  release tooling, its workflows and its user docs are deleted. `turtle/upstream-removed.txt` is the
  list. Upstream's technical notes about the code we inherit stay in `docs/`; some of them still
  mention upstream's CI, which is not here.
- Plans, design notes, audits and status write-ups are working papers and are kept outside the
  repository. What a change needs to explain itself goes in the code, the commit message,
  `HOOKS.md` or the changelog.

## Contributing back

Turtle is improved here first; nothing has to go upstream before it lands. A generic fix (a crash,
parsing, performance) is welcome at Metrolist as well, following their `AGENTS.md`. Features on
their rejected list (other playback backends, new-music notifications, audio visualizers, custom app
icons) stay in our modules and are never proposed upstream.

## License

GPL-3.0, same as upstream. Credit Metrolist in About and the README, publish all source, and
check every model, dataset and font license before shipping (no Namida code; MusicBrainz genres
and tags are non-commercial, so we derive our own).
