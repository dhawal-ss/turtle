# Turtle Player agent guide

This guide covers everything under `turtle/` and overrides the root `AGENTS.md` for that code.
For upstream files (everything outside `turtle/`), the root `AGENTS.md` still applies, plus the
hook rules below.

The product and engineering plan is the source of truth for what we build and why. It and the other
planning notes (plans, audits, the status handoff) are the owner's working papers and are kept
outside the repository, which holds only what Turtle needs to build, ship and be worked on.

## Fork discipline

- Build features in our modules under `turtle/`. Never edit upstream files to add behavior.
- When an upstream file must change, keep it to a one-line call into our code and add a row to
  `turtle/HOOKS.md` in the same PR. CI (Turtle verify) fails a push to `main` otherwise. Budget:
  122 hook lines, none free (last raised on 22 Dec 2026 for Turtle's name on desktop and Linux's start; the ledger
  records each raise and the running total; reconcile with the owner before adding one). Release identity lives in
  `turtle/branding.properties` and `TurtleRelease`; see `turtle/docs/release.md`.
- Upstream files Turtle does not use (store listings, other packaging, upstream's CI and user docs)
  are deleted and listed in `turtle/upstream-removed.txt`. After an upstream merge run
  `bash turtle/scripts/prune-upstream.sh` so they stay gone (`FORK.md`). Don't add planning or design
  documents to the repository.
- A pull request from a contributor may touch upstream files without a ledger row: on a PR the guard
  only notes which ones. Add the row yourself, on their branch before merging or straight after, so
  `main` stays green. GitHub's community files (README, security policy, contributing guide, funding,
  issue and PR templates) are ours and need no row; `HOOKS.md` lists them.
- Write hook lines with fully qualified names (`com.metrolist.shared.turtle.TurtleUiSlots...`)
  instead of adding imports: one line per hook keeps the budget and merge conflicts small.
- UI takeovers go through `shared/.../turtle/TurtleUiSlots.kt` (a file we own): add a nullable
  slot there, call it from upstream in one line, and set it from `:turtle-ui`.
- Engines (`turtle/engines/*`) are pure Kotlin `commonMain`: no `java.*`, no Android, no upstream
  imports. Only `:turtle-bridge` may depend on upstream (`:shared`).
- Engines expose seams as interfaces (`OnlineSearchProvider`, `RecommendationSource`,
  `PlayEventStore`, ...). The bridge implements them. When upstream refactors, only the bridge
  changes.
- Inject `Clock` and `Random` so engine behavior is deterministic under test.

## Branches

All work happens on one local branch, `main`. Don't create feature branches or extra worktrees for ongoing work.

If a session needs isolation, merge its result into `main` straight away and delete the branch. Work left on side branches has been lost from builds, and fixed twice.

Before starting, check `git branch` and `git worktree list`. Anything other than `main` should be merged, not worked on. Commit and push only when the owner asks.

## Tests

Unlike upstream, our engines are tested thoroughly: they are pure logic and the product depends
on their quality.

- Unit tests for engine behavior, written against public APIs, not implementation details.
- Golden sets: the search golden query set and the recommendation offline replay. A regression of
  more than 2% on their metrics blocks the merge.
- Parsers (history imports, model packs) get fixture tests from real, reduced files.
- Do not add tests for upstream code; follow the root `AGENTS.md` there.

## Strings, privacy, licenses

- No user-facing strings in engines. Engines return typed reasons and enums; the UI localizes
  them through upstream's shared string resources.
- Listening history stays on device. Anything sent off-device is opt-in and documented.
- No Namida code. No MusicBrainz genre or tag data (non-commercial license). Check every model,
  dataset and font license before shipping.
- We never scrape Spotify; imports read only files the user downloads themselves.

## How we write

Everything people read about Turtle should sound like a person wrote it. That covers the README,
release notes, the changelog, issues, discussions, PR text and the words in the app. The owner set
this on 5 Dec 2026 and it applies to the whole repo.

- Say what the thing does and skip the pitch. No "seamless", "powerful", "blazing fast", "elevate",
  "unlock" or "reimagined", no taglines, no exclamation marks to sound excited.
- Write it the way you'd tell a friend who uses the app. Short sentences, normal words, contractions
  are fine.
- Be straight about what doesn't work yet. "The Mac build isn't signed, so right-click and choose
  Open the first time" is better than pretending it's polished.
- Go easy on formatting. No emoji headings, no bold on every other phrase. A feature list is fine
  when each line says something real.
- Don't pad. No intro that restates the title, no closing summary, no "we're excited to".
- Release notes and the changelog say what changed, in the order people will notice it.
- In issues and discussions: answer the question, say what you tried or what you need from them, be
  friendly, stop.
- Turtle has its own identity. Say once that it is a fork of Metrolist and thank the Metrolist team
  (the README's Thanks section does), and leave it at that. Elsewhere write "upstream" when the code
  needs naming, and name Metrolist only where a fact needs it, such as who receives crash reports in
  the privacy policy. The owner set this on 5 Dec 2026.
- Don't oversell it.

## Commands

```
./gradlew -p turtle/engines check                 # all engine tests
./gradlew -p turtle/engines :turtle-search:jvmTest  # one module
./gradlew :turtle-bridge:desktopTest :turtle-ui:desktopTest  # bridge and Shell tests
# :shared and :desktopApp tests read your own settings unless XDG_DATA_HOME, XDG_CONFIG_HOME, XDG_STATE_HOME
# and XDG_CACHE_HOME point somewhere else: set all four to scratch folders before running them.
bash turtle/scripts/check-hooks.sh origin/main     # hook-ledger guard (HEAD: uncommitted work only)
bash turtle/scripts/test-check-hooks.sh            # the guard's self-test
bash turtle/scripts/check-release-endpoints.sh     # updaters point at Turtle's releases
```

## Commits

Conventional Commits with a `turtle` scope for our code, for example
`feat(turtle-search): typo-tolerant library index`.
