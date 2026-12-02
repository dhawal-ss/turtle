# Architecture, fork maintainability, tests and CI

Audited at `463a5b79b`, 30 November 2026. Part of [the 30 November audit](../README.md).

## Summary

At HEAD 463a5b79b the module boundaries mostly hold. The engines import no java, Android or upstream packages, and every UI slot is wired and fails open. One gap remains: :turtle-ui depends on :shared directly, and 35 of its 42 files import upstream UI internals. So when upstream refactors, Shell has to change too, not just the bridge.

The largest open risk is fork drift. The daily sync has failed every day since 22 Nov, because the workflow's token lacks the `workflows` permission. Upstream main is now 638 commits and 776 files ahead. Most of those commits landed on 21 and 27 Nov, so the current daily rate is lower than the total suggests. An in-memory merge gives 7 conflicts. Some files also merge cleanly but will not compile: ArtistScreen's onItemClick and onVideoItemClick changed type, and LibraryContent's compactGrid parameter was removed. The merge would also quietly drop new upstream features, such as the Wrapped entry points and adding suggested songs to a playlist, because Shell's whole-screen slots replace those screens.

CI would catch none of this. Only the standalone engine build runs, and upstream CI is disabled. The hook guard fires only on PRs, and this repository never has any. 16 live ledger rows have no marker that a check could look for. Bridge tests run only on a release tag, and Shell tests never run in CI. Shell's largest pages and every phone-width layout but one have no tests. These are process and maintainability gaps that raise regression risk. They are not listener-visible defects at HEAD.

Platforms: iOS and iPadOS get no Turtle code, and an iOS build ships under upstream's name and bundle id. This is a documented pilot-scope deferral. macOS and Linux desktop builds already run Shell and the engines and keep their data in ~/.turtleplayer. What they lack is a Turtle package identity and a release job. Windows shares the same identity gap. The hook budget has 3 lines left, while open fixes and the true patch sizes exceed what the ledger records.

To move fast safely, the fork needs four things:

1. A turtle-verify job on every push that compiles both apps and runs the bridge and Shell suites.
2. An anchor-based check for hook presence and the hook budget, plus a slot-parity check that fails when upstream changes a replaced screen's parameters. The parity check should read the source signatures, because reflection cannot see @Composable parameter names.
3. A sync job with a token that can push workflow files, run daily, with one rolling PR that gets checks.
4. Hook budget freed through script plugins, then iOS targets for the engines, bridge and Shell. iOS also needs an umbrella framework module.

## Findings

### architecture-health-01 · critical · iOS/iPadOS cannot ship as Turtle, and macOS and Linux have no Turtle package identity or release job

- **Platforms:** ios, ipados, macos, linux
- **State:** MISSING
- **Reach:** Every listener on iPhone or iPad, since no build from this tree gives them Turtle features. macOS and Linux listeners can only build Turtle themselves. That build works, but it installs as Metrolist, uses the com.metrolist.desktop bundle and Flatpak ids, and has no release artifact. Windows listeners get Turtle under the Metrolist.exe and packageName identity.
- **Verification:** corrected (both verifiers).
  - Code verifier: "A stated target platform that cannot ship meets the rubric's critical bar for iOS/iPadOS", but the proposed fix would create a circular dependency, because :turtle-bridge and :turtle-ui already depend on :shared.
  - Reach verifier: the iOS half holds, but "desktopApp/build.gradle.kts:290 adds implementation(project(":turtle-ui"))", so macOS and Linux builds already run Shell. Their gap is packaging and release, which on its own rates high.

**Claim (corrected):** iOS and iPadOS cannot ship as Turtle. No Turtle module has an iOS target, and the iOS host starts Koin without Turtle. An iOS build is therefore stock Metrolist with Turtle strings swapped in by hook #44, under PRODUCT_NAME Metrolist and bundle id com.metrolist.MetrolistApp. This is a documented pilot-scope deferral (release.md:191), but it still leaves two target platforms with no Turtle build.

macOS and Linux desktop builds already include Shell and the engines and keep their data in ~/.turtleplayer. What they lack is a Turtle package identity (packageName, vendor, macOS bundleID, dockName, Flatpak app-id) and any job in turtle-release.yml. Windows has the same identity gap; only its zip is renamed.

The original claim said macOS and Linux could not get Turtle at all, that a Mac build would share Metrolist's preferences domain, and that the App Store was blocked. All three are wrong or moot: desktop builds include Shell, hook #67 moves app data to ~/.turtleplayer, and iOS ships as a sideloaded IPA.

**Evidence:**
- turtle/engines/build.gradle.kts:16-20: single jvm { } target, with the comment "iOS targets are added once we build on macOS"
- turtle/bridge/build.gradle.kts:17,27 and turtle/ui/build.gradle.kts:17,27: only android { } and jvm("desktop")
- turtle/bridge/build.gradle.kts:46 and turtle/ui/build.gradle.kts:45-46: both depend on :shared
- shared/build.gradle.kts:292-301: iosArm64 and iosSimulatorArm64, framework "Shared"
- shared/src/iosMain/kotlin/com/metrolist/shared/MetrolistPlatform.kt:35-44: startKoin with no Turtle module
- iosApp/iosApp.xcodeproj/project.pbxproj:157 and iosApp/iosApp.swift:10,28: Xcode embeds only :shared
- iosApp/Configuration/Config.xcconfig:6-7 and Info.plist:7-8: Metrolist name and com.metrolist.MetrolistApp id
- desktopApp/build.gradle.kts:290: implementation(project(":turtle-ui")); desktopApp Main.kt:988 loads turtleAppModule
- desktopApp/build.gradle.kts:739,764-766,813,842: packageName, vendor, bundleID and dockName are all Metrolist's
- flatpak/com.metrolist.desktop.yaml:1: app-id com.metrolist.desktop
- turtle/bridge/src/commonMain/.../CrashResume.kt:89,92, DriveLog.kt:94,97, TurtleModule.kt:62,720: six expect declarations, with actuals only for Android and desktop
- .github/workflows/turtle-release.yml:182-185,276-279,321-322,337-339: only android and windows jobs; only the Windows zip is renamed
- turtle/HOOKS.md:90-91 (#67, #68), :129-134: 4 lines left (3 by the ledger sum); the desktop rename is deferred at about 20 lines
- turtle/docs/release.md:187,191: iOS is "Out of the pilot's scope"

**User impact:** iPhone and iPad listeners cannot get Turtle. Mac and Linux listeners have no published build, and a self-built one registers under Metrolist's ids.

**Fix:**

iOS:
1. Add iosArm64() and iosSimulatorArm64() to the engines, bridge and ui modules.
2. Add iosMain actuals for the six expects: a BundledSQLiteDriver database spec, driveLogSink returning null, and no-op crash resume.
3. Add a new umbrella framework module, for example :turtle-ios, that depends on :turtle-ui and exports :shared. Turtle's Koin module cannot be started from inside :shared, because that would be circular.
4. Switch the Xcode script and iosApp.swift to the umbrella framework.
5. Override the identity with `#include? "../../turtle/release/identity.ios.xcconfig"`, and change Info.plist:8 to $(PRODUCT_NAME).

Desktop: apply one script plugin that resets packageName, vendor, bundleID and dockName from turtle/branding.properties. Then add macos-latest and ubuntu-latest release jobs.

- Effort: XL
- Hook lines: at least 4 to 5, which exceeds the remaining budget, so the fix needs a budget decision first

### architecture-health-02 · medium · Upstream merge debt: 638 commits behind, 7 conflicts, and clean auto-merges that will not compile

- **Platforms:** all
- **State:** TURTLE
- **Reach:** No listener path is broken at HEAD. The compile breaks cost the developer who does the sync. Listeners are affected indirectly, because upstream fixes do not ship until the merge lands.
- **Verification:** corrected. The two verifiers disagree on severity; the final rating is medium.
  - Code verifier (medium): "Nothing is broken for a listener at HEAD", and the growth rate is "bursty, with 331 commits by committer date on 21 Nov".
  - Reach verifier (high): "git cherry shows all 632 non-merge upstream commits are absent", including listener-visible fixes for the macOS deadlock, the Android sign-in hang, Bluetooth resume and queue loss.
- **Original:** rated high, claimed growth of about 60 commits a day, and said ShellLibrary needed changes.

**Claim (corrected):** The fork has taken nothing from upstream since 0fe6709c9 (20 Nov). upstream/main (25a86237b, 30 Nov) is 638 commits and 776 files ahead (+44399/-13921). 41 of the 68 upstream files Turtle changed were also changed upstream. git merge-tree gives exactly 7 conflicts.

At least two cleanly merged files will not compile:
- In the merged ArtistScreen, onItemClick and onVideoItemClick are (String, YTItem) -> Unit, but ArtistPageSlot still declares (YTItem) -> Unit, and ShellArtist calls them with one argument.
- Upstream removed LibraryContent's compactGrid parameter, but hook #37 still passes it.

The commits are front-loaded: 331 landed on 21 Nov, and only 2 to 13 a day on 28-30 Nov. Missing upstream fixes include cebc487d1, 3403049bd, 4d9adbe9a, d9fecc255, db10fc94c and 19d746975. By FORK.md:54, the fork currently cannot cut a stable release, because its last upstream merge is more than 7 days old.

**Evidence:**
- git merge-base HEAD upstream/main = 0fe6709c9; git rev-list --count 0fe6709c9..25a86237b = 638; diff: 776 files
- git merge-tree --write-tree --name-only HEAD 25a86237b: conflicts in androidApp/build.gradle.kts, AndroidQueueCoordinator.kt, desktop Main.kt, DesktopQueueRadio.kt, PlayerState.kt, LoginDialog.kt and LibraryViewModel.kt
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/screens/ArtistScreen.kt:253 (hook #36); the merged tree has the new type at :224-225
- shared/src/commonMain/kotlin/com/metrolist/shared/turtle/TurtlePageSlots.kt:143-144 (still (YTItem) -> Unit), :189 (compactGrid)
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/screens/ShellArtist.kt:696,804,875: one-argument calls
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/screens/LibraryContent.kt:257 (hook #37); in the merged tree, compactGrid appears only on hook line 266; git log -S points to 25a86237b
- git cherry HEAD 25a86237b 0fe6709c9: 632 commits marked "+", 0 marked "-"
- turtle/FORK.md:54 (7-day rule); FORK.md:45 uses a sync/ branch, which contradicts turtle/AGENTS.md:30-34

**User impact:** Upstream YouTube and playback fixes do not reach listeners until someone does a large manual merge.

**Fix:** Merge upstream/main manually on main and resolve the 7 conflicts. Then fix the two compile breaks:
- Either change ArtistPageSlot's onItemClick and onVideoItemClick to (String, YTItem) -> Unit and update ShellArtist, or wrap the callbacks in hook #36 in place.
- Drop compactGrid from LibraryPageSlot and from hook #37. Shell never reads it.

Run :androidApp:assembleDebug, :desktopApp:compileKotlinJvm and both Turtle test suites. Then fix the sync token so later merges stay small. Also correct FORK.md's sync/ branch recipe.

- Effort: L
- Hook lines: 0

### architecture-health-03 · medium · Nothing in CI can tell a broken merge or a broken hook from a good one

- **Platforms:** all
- **State:** TURTLE
- **Reach:** The owner and maintainers, on every push to main. Listeners are affected only indirectly: tagged releases still compile both apps and run the bridge tests.
- **Verification:** corrected (both verifiers).
  - Code verifier: "turtle-release.yml gates on bridge tests and runs :androidApp:assembleRelease ... before the draft release", so released builds are checked. The "green sync PR" scenario cannot happen, because the sync fails before it opens a PR.
  - Reach verifier: "The rubric's 'high' needs a common path that is broken or a listener-visible bug", and this is a missing safety net, so medium.
- **Original:** rated high, said regressions reach listeners without any automated check, and listed 15 unmarked rows while calling them 16.

**Claim (corrected):** CI checks nothing beyond the standalone engine build.
- 'Turtle engines' runs on push to main, but its hook-ledger job runs only on pull_request, and the repository has never had a PR.
- CI, Nightly and Release are disabled_manually and use Blacksmith runners. Their last runs, on 21 to 24 Nov, were cancelled.
- Bridge tests run only on a v* release tag. Shell (:turtle-ui) tests never run in CI.
- check-hooks.sh exempts sync/upstream-* branches and only checks that HOOKS.md changed.
- 16 live ledger rows carry no 'HOOKS.md #N' marker in code: #2, #3, #5-#11, #24, #29-#31, #61, #66 and #72. They include the observePlayer and rankRadio hooks. #62 uses a different phrase.
- The daily sync fails before it opens a PR. Even a PR opened with github.token would trigger no checks. So upstream merges can only be done by hand on main, with no check at all.

**Evidence:**
- .github/workflows/turtle-engines.yml:3-6 (triggers), :13 (pull_request-only hook-ledger job), :39 (engines check only)
- turtle/scripts/check-hooks.sh:8-10 (sync branch exemption), :21 (passes when HOOKS.md changed)
- turtle/ui/build.gradle.kts:35: "CI runs only the engines"
- turtle/AGENTS.md:13 says "CI fails the PR otherwise", but gh pr list --state all returns nothing
- .github/workflows/ci.yml:20: Blacksmith runner; gh workflow list: CI, Nightly and Release are disabled_manually
- gh run view 46467994089 --log-failed: the push to upstream-mirror is rejected without the workflows permission
- .github/workflows/turtle-upstream-sync.yml:26,54
- .github/workflows/turtle-release.yml:8-10,180,238,322: tag-only bridge tests and app builds; no :turtle-ui tests
- MusicService.kt:517, PlayerState.kt:2051 and :3759, AndroidQueueCoordinator.kt:566, DesktopQueueRadio.kt:103 and StatisticsScreen.kt:231: hook lines with no marker
- @Test counts: engines 360, bridge 175, ui 54

**User impact:** Regressions in Shell, the bridge, the hooks or a hand-made merge reach the owner's sideloaded builds with no compile or test check.

**Fix:**
1. Add .github/workflows/turtle-verify.yml on ubuntu-latest, triggered on push and on PRs. It runs `:turtle-bridge:desktopTest :turtle-ui:desktopTest :desktopApp:compileKotlinJvm :androidApp:compileDebugKotlin` with -Djava.awt.headless=true.
2. Run check-hooks.sh against `${{ github.event.before }}` on push.
3. Add an Anchor column to HOOKS.md and a check-hook-anchors.sh script that also enforces the budget. Mark the 16 unmarked rows.
4. Exempt merge commits from upstream-mirror instead of exempting branches by name.
5. Give the sync job a token with the workflows and pull-requests permissions.
6. Add :turtle-ui:desktopTest to the release gate.

- Effort: M
- Hook lines: 0

### architecture-health-04 · medium · Whole-screen slot takeovers silently drop new upstream features, and nothing detects it

- **Platforms:** android, desktop. iOS is unaffected, because :turtle-ui does not ship there.
- **State:** UPSTREAM-HIDDEN
- **Reach:** No listener is affected at HEAD. After the merge that brings in 25a86237b, Android and desktop listeners would lose upstream's Wrapped entry points and the add-suggestion action on playlist pages, with no error.
- **Verification:** corrected (both verifiers).
  - Code verifier: upstream also opens Wrapped from "a December-only WrappedHomeCard passed through HomeContent's existing `header` lambda", which hook #22 already drops and which a new-parameter check would miss.
  - Reach verifier: "At HEAD, no listener on any platform has lost anything", and the suggestions list itself is already forwarded.
- **Original:** rated high, called the statistics button Wrapped's only entry point, said playlist suggestions are lost, and cited hooks #22-#37 as one range, though #24, #29, #31 and #32 are not screen takeovers.

**Claim (corrected):** Shell's early-return slot hooks (#22, #23, #25-#28, #34-#37, #49, #54 and #72) build their slots from a fixed argument list. Nothing compares those lists with upstream's signatures. In the pending upstream range, StatisticsScreen.kt and PlaylistContent.kt merge without conflicts:
- StatisticsScreen gains onOpenWrapped.
- PlaylistContent gains onAddSuggestion, isAddingSuggestion and suggestionFooter.

Hooks #72 and #34 forward none of these. Upstream's Wrapped also has Home entry points: a WrappedHomeCard and Android's onNavigateToWrapped. Shell's HomeSlot drops the `header` parameter, so the card would be lost too. Turtle replaced upstream's statistics on purpose and plans its own Wrapped (W14), so dropping upstream's Wrapped may be the right call. The defect is that nobody makes that call explicitly.

**Evidence:**
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/screens/StatisticsScreen.kt:231 (hook #72)
- shared/src/commonMain/kotlin/com/metrolist/shared/turtle/TurtleUiSlots.kt:258-268: StatisticsPageSlot has 3 fields
- git diff 0fe6709c9 25a86237b -- StatisticsScreen.kt: adds onOpenWrapped; it is set by androidApp StatsScreen.kt:131, desktopApp StatsScreen.kt:186 and MobileApp.kt:1332
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/screens/PlaylistContent.kt:173 (hook #34); in 25a86237b, PlaylistContent.kt:160-162 declares the new parameters
- 25a86237b androidApp PlaylistScreen.kt:824-826; turtle/ui/.../ShellCollection.kt:512-533
- 25a86237b WrappedHomeCard.kt:55-56, MobileApp.kt:1136-1140, MetrolistApp.kt:2494
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/screens/HomeContent.kt:213,217 (header is not forwarded)
- turtle/scripts/check-hooks.sh:8-11,21-27; turtle/FORK.md:49-54
- turtle/ui/src/commonMain/kotlin/app/turtleplayer/ui/TurtleUi.kt:42,51
- turtle/docs/specs/2026-11-22-paper-gap-review.md:502-505 (W14)

**User impact:** After the next merge, features upstream ships would simply be missing from Turtle, and nothing would flag it.

**Fix:** Add a slot-parity check. Kotlin-reflect cannot reference @Composable functions, and Java reflection sees only compiler-added parameters, so read the source instead. A check-slot-parity.sh script, or a desktopTest that reads the .kt source, extracts each replaced composable's parameter list. It compares that list with a checked-in manifest that records each parameter as forwarded or as dropped on purpose, with a reason. The check runs on sync merges and is not skipped for them. Then, during the merge, decide on onOpenWrapped, the suggestion callbacks and Home's header, and widen the owned slot classes in place.

- Effort: S
- Hook lines: 0

### architecture-health-05 · medium · Hook budget is down to 3 lines, and the ledger understates the real footprint

- **Platforms:** all
- **State:** TURTLE
- **Reach:** Developers and reviewers who do upstream merges or add hooks. There is no direct listener path.
- **Verification:** corrected. Code verifier: "the claim that the budget blocks the backup fix is undercut by the auditor's own 0-line fix", and #15 is understated rather than hidden. Severity stays medium.
- **Original:** said the budget stands between listeners and the backup fix, and that the stream-reader patch's risk is hidden.

**Claim (corrected):** The ledger's Lines column sums to 86 hook lines, so 3 lines remain under "under 90". HOOKS.md:129 still says 4, which went stale with #72.

The behavior patches add about 115 lines, comments included, against the ledger's "about 67":
- #15 is listed as ~46 lines but adds 80, 55 of them code.
- #17 is listed as 4 but adds 13.

12 added upstream lines exceed 300 characters, and each counts as one line. The longest, hook #30 in desktop/Main.kt, is 1,267 characters.

The Android backup exclusion can go into the already-applied #63 script at 0 hook lines. Only the iOS and desktop identity seams need new lines.

**Evidence:**
- turtle/HOOKS.md:22 (86), :24 (about 67), :129 (4 left)
- git diff --numstat upstream/main...HEAD: HttpRangeInputStream.kt 80/1, AndroidPlaybackPolicies.kt 11/1, AndroidQueueTransitions.kt 2/0
- git diff -U0: 12 added lines over 300 characters; desktop/Main.kt line at 1,267 characters
- androidApp/src/main/res/xml/backup_rules.xml:2-16 and data_extraction_rules.xml:3-32: no Turtle exclusions
- androidApp/build.gradle.kts:503: applies identity.android.gradle (#63)

**User impact:** Indirect. The ledger is the tool that keeps merges safe, and it no longer reflects the real coupling.

**Fix:**
1. Exclude Turtle's data from Android backup through build-type resource overrides in identity.android.gradle. Point them at copies of the backup rules that exclude turtle.db, its -wal and -shm files, and turtle-drive*.log. This costs 0 hook lines.
2. Use one apply line for the desktop identity.
3. Correct #15 and #17 in the ledger. Add a behavior-patch cap and a chars column, and enforce both in check-hook-anchors.sh.
4. Move hook #30's body into an owned file.

- Effort: M
- Hook lines: 0

### architecture-health-06 · medium · The upstream sync workflow is broken beyond its token, and a fixed token would still give an unverified PR

- **Platforms:** all
- **State:** TURTLE
- **Reach:** Every listener, indirectly. Upstream fixes arrive only through manual merges, and the release freshness gate never fires.
- **Verification:** confirmed. Code verifier: "Every defect is as stated." The failures now run from 22 to 30 Nov: 9 runs, with no success in the last 30.

**Claim:** The sync has failed on every scheduled run since 22 Nov. The default token cannot push upstream-mirror, because upstream added .github/workflows/pr-ai-disclosure.yml and that token has no workflows permission. A new token alone does not fix the workflow, which has four more defects:
- A PR created with GITHUB_TOKEN triggers no checks.
- `|| echo` turns every gh pr create failure into success.
- A new date-named branch each day opens a duplicate PR.
- A conflicted merge is committed with its markers by `git add -A`.

**Evidence:**
- gh run view 46467994089 --log-failed (30 Nov): "refusing to allow a GitHub App to create or update workflow ... without `workflows` permission"
- gh run list: every run from 22 to 30 Nov failed
- git ls-remote origin refs/heads/*: only main
- .github/workflows/turtle-upstream-sync.yml:18,26 (default token), :33 (date-named branch), :41 (commits conflicts), :50 (github.token), :54-55 (`|| echo`)
- .github/workflows/turtle-release.yml:115-118: exits 0 when upstream-mirror is missing

**User impact:** The workflow meant to keep YouTube fixes flowing has never delivered one, and the release gate that should catch this always passes.

**Fix:** Store a fine-grained PAT or App token with contents, pull-requests and workflows write permissions as TURTLE_SYNC_TOKEN. Pass it to checkout and as GH_TOKEN. Use one rolling sync/upstream branch and update its PR with `gh pr edit`. On a conflict, run `git merge --abort`, report the conflicted files and fail the job. Drop `|| echo`. Make the freshness gate fail unless TURTLE_ALLOW_STALE_UPSTREAM is set.

- Effort: S
- Hook lines: 0

### architecture-health-07 · medium · Shell is as coupled to upstream internals as the bridge

- **Platforms:** android, desktop, windows, macos, linux
- **State:** TURTLE
- **Reach:** Developers who merge upstream UI changes. Listeners are affected only if a miswired positional slot argument ships.
- **Verification:** corrected. Code verifier: the coupling is real, but the AGENTS.md rule "sits in the engines bullet", so the doc is ambiguous rather than flatly contradicted. The claim that this coupling is why merges get postponed is not supported: merges are not arriving because the sync workflow fails at its first push.
- **Original:** said AGENTS.md is plainly contradicted, and that this coupling is the main reason merges get postponed.

**Claim (corrected):** :turtle-ui depends on :shared directly (build.gradle.kts:45, documented in the header at :2). 35 of its 42 commonMain files import com.metrolist.shared beyond the model, turtle and generated.resources packages:

| Package | Imports |
|---|---|
| ui.settings | 26 |
| ui.playback | 23 |
| ui.components | 17 |
| ui.navigation | 15 |
| settings | 15 |
| ui.screens | 10 |
| ui.menu | 6 |
| state | 5 |
| viewmodels | 3 |

TurtlePageSlots.kt imports upstream screen types. Hook lines build slots positionally: LibraryContent.kt:257 passes about 36 arguments in a 686-character line. So upstream UI refactors break Shell as well as the bridge, and same-typed positional arguments can be miswired without a compile error.

**Evidence:**
- turtle/ui/build.gradle.kts:2,45
- grep '^import com.metrolist.shared' over turtle/ui/src/commonMain: 35 of 42 files
- shared/src/commonMain/kotlin/com/metrolist/shared/turtle/TurtlePageSlots.kt:18-22
- shared/src/commonMain/kotlin/com/metrolist/shared/ui/screens/LibraryContent.kt:257
- turtle/AGENTS.md:21-25

**User impact:** Every upstream UI refactor costs Shell work before a merge can land.

**Fix:** State the real rule in AGENTS.md: Shell may import only shared.model, shared.turtle and generated.resources. Add an import check with a grandfathered allowlist, and shrink it as screens move behind bridge-provided Source interfaces. Give same-typed slot fields wrapper types, or switch hook lines to named arguments when they are next edited.

- Effort: L
- Hook lines: 0

### architecture-health-08 · medium · Phone layouts and the largest Shell pages have no tests

- **Platforms:** android, desktop
- **State:** TURTLE
- **Reach:** Any change to the playlist, album, artist, lyrics, settings or menu pages, or to a phone layout, can regress without a failing test.
- **Verification:** corrected. Code verifier: the test gap is real, but "no CI job compiles it" needs nuance. The release and ci.yml workflows would compile the bridge's androidMain, but in practice neither has run: ci.yml runs were cancelled and the release workflow has never run.
- **Original:** counted 20 desktop-width shellShots calls and said flatly that no CI job compiles the bridge's androidMain.

**Claim (corrected):** Shell has 54 tests. 24 shellShots calls render the desktop frame at 1080-1400 dp, and only one renders at phone width (ShellMixDetailsShotTest.kt:246, 360x800). Upstream pages appear in the tests as stand-ins.

No test references any composable from these files:
- ShellCollection.kt (1,618 lines)
- ShellArtist.kt (1,042)
- ShellLyrics.kt (583)
- ShellSettingsTurtle.kt, ShellSettingsControls.kt and ShellSettingsPage.kt (1,879 together)
- ShellMenus.kt (377)

The bridge has no Android test source set, so DriveLog.android.kt (234 lines) and CrashResume.android.kt (60) are untested. On paper, a release tag or ci.yml would compile them. In practice neither has: ci.yml runs were cancelled while waiting for Blacksmith runners, and the release workflow has never run.

**Evidence:**
- turtle/ui/src/desktopTest: 54 @Test methods; ShellMixDetailsShotTest.kt:246 is the only 360 dp call
- turtle/ui/src/desktopTest/.../ShellFakes.kt:206; turtle/docs/plans/2026-11-23-status.md:14
- wc -l of the seven files; 0 test references to any of them
- turtle/bridge/src: androidMain, commonMain, desktopMain and desktopTest only
- .github/scripts/ci_paths.py:86-87; .github/workflows/turtle-release.yml:9-10,238

**User impact:** The pages listeners use most on phones can regress without any test failing.

**Fix:** Extend the headless harness. Add 360x800 dp tests that render the playlist, album, artist, Home and phone player pages from hand-built slot fakes, and assert semantics (title, play button, track rows, menu labels). Add a fontScale = 2 variant for each page.

- Effort: M
- Hook lines: 0

### architecture-health-09 · low · Oversized files and a global service locator in TurtleBridge

- **Platforms:** all
- **State:** TURTLE
- **Reach:** developer-only
- **Verification:** corrected. Code verifier: "The finding's chain from locator to no Koin to no tests is refuted by the fail-open getters and by the test that runs Koin with fakes."
- **Original:** rated medium, counted 8 oversized files, called the two ActionRow functions duplicates, and said the locator is why the large pages lack tests.

**Claim (corrected):** 13 Turtle production files exceed 700 lines: ShellCollection 1,618, ShellLibrary 1,404, TasteEngine 1,143, ShellArtist 1,042, ShellPlayer 996, ShellSettingsTurtle 873, ShellHome 873, InfinityMix 867, TurtleRuntime 817, ShellListening 798, ShellDesktop 784, TurtleModule 734 and ShellSearch 715.

TurtleBridge (TurtleModule.kt:167-714) is both the hook facade and a GlobalContext-backed locator, and Shell references it 82 times across 47 members. TurtleBridge.homeShelves (:533) has no callers. SectionTitle and SkeletonRows are duplicated in ShellCollection and ShellSearch. The two ActionRow functions differ in signature and purpose, so they are not duplicates.

**Evidence:**
- wc -l over turtle/**/src
- turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleModule.kt:167,174-181,533,552,714
- grep 'TurtleBridge\.' over turtle/ui/src/commonMain: 82 references, 47 distinct members
- ShellCollection.kt:1379,1438 and ShellSearch.kt:513,533 (duplicates); ShellCollection.kt:1094 vs ShellPlayerSheets.kt:530 (different)
- turtle/ui/src/desktopTest/.../ShellMixDetailsShotTest.kt:362: startKoin with fakes

**User impact:** Indirect. Large files make each change slower to review.

**Fix:** Split TurtleBridge into a thin hook facade and a ShellServices interface provided through a CompositionLocal. Split ShellCollection.kt. Move SectionTitle and SkeletonRows into ShellComponents.kt. Delete homeShelves. Add a soft line limit of 800 to the verify job's report.

- Effort: L
- Hook lines: 0

### architecture-health-10 · low · Ledger and guide drift: an owned file is unlisted, counts are stale, the module rule is ambiguous

- **Platforms:** all
- **State:** TURTLE
- **Reach:** developer-only
- **Verification:** corrected. Code verifier: "The drift is real but small". TurtleSettingsSlots.kt is mentioned in row #49, and the AGENTS.md rule is ambiguous rather than broken.
- **Original:** said both slot files are unlisted and that AGENTS.md misstates the rule.

**Claim (corrected):** HOOKS.md:119's owned-files list omits TurtlePageSlots.kt (+240) entirely. TurtleSettingsSlots.kt (+97) is mentioned only in passing, in row #49. status.md:29 says 85 hook lines are used, but the ledger says 86. HOOKS.md:129 says 4 lines are left, but 3 are. AGENTS.md:22's module rule sits in the engines bullet, while turtle/ui/build.gradle.kts:2 documents Shell's :shared dependency.

**Evidence:**
- turtle/HOOKS.md:22, :73, :119, :129
- git diff --numstat: TurtlePageSlots.kt 240/0, TurtleSettingsSlots.kt 97/0
- turtle/docs/plans/2026-11-23-status.md:29
- turtle/AGENTS.md:21-22 vs turtle/ui/build.gradle.kts:2,45

**User impact:** None directly. It makes merge mistakes on unlisted owned files somewhat more likely.

**Fix:** List both slot files in HOOKS.md:119. Have check-hook-anchors.sh print the current total and the lines left, and point the docs at that output instead of repeating numbers. Clarify AGENTS.md:21-22.

- Effort: S
- Hook lines: 0

## Strengths

- **Engine purity holds.** A grep for java, javax, android, androidx and com.metrolist imports in turtle/engines finds nothing, and the engines' commonMain uses no System, synchronized or String.format. So for the engines, adding iOS targets is a build change, not a rewrite.
- **Every slot is wired.** All 27 nullable slots in TurtleUiSlots.kt are set by Shell and read by an upstream hook, with no dead or orphaned slots. The fail-open contract holds: when Shell is absent, upstream renders.
- **No hook disappears in a merge.** In a simulated merge with upstream HEAD, Turtle-mention counts are identical at HEAD and in the merged tree for all 68 Turtle-touched files.
- **Turtle's database migrations are covered.** The database migrates by PRAGMA user_version through 8 steps in transactions (SqlitePlayEventStore.kt:48-122). Tests rebuild older versions and check that stored plays survive (SqlitePlayEventStoreTest.kt:84-218).
- **The test suite grew.** It went from 549 to 589 tests (engines 360, bridge 175, Shell 54). Shell's tests assert semantics, not pixels.
- **Newer screens are testable.** They use injected Source interfaces (ExploreSource, MoodsSource, ListeningSource).
- **Ledger arithmetic is honest.** The Lines column sums to exactly 86, and every budget raise is dated. TurtleReleaseTest and check-release-endpoints.sh pin the release identity.
- **Engine CI is fast.** Runs take 34 s to 1 m 40 s, so adding bridge and Shell jobs is affordable.

## Prior audit re-check

| Ref | Status | Note |
|---|---|---|
| code-health: [BLOCKER] Shell's entire UI is English-only | still-open | No values-* directories under turtle; the mixed-language UI correction still applies. |
| code-health: [BLOCKER] Android cloud backup carries the listening history and the drive log off-device by default | still-open | backup_rules.xml:3-15 and data_extraction_rules.xml:4-31 exclude nothing Turtle owns. A 0-hook-line fix is proposed in architecture-health-05. |
| code-health: [MAJOR] Only one CI workflow actually runs | still-open | CI, Nightly and Release are still disabled_manually. |
| code-health: [MAJOR] The daily upstream sync has failed on every run | still-open | Failed every day from 22 to 29 Nov; the fork is now 638 commits behind. |
| code-health: [MAJOR] The 7-day upstream-freshness release gate silently passes when upstream-mirror is missing | still-open | turtle-release.yml:115-118 unchanged; origin has only main. |
| code-health: [MAJOR] 206 of 549 Turtle tests never run on a pull request or a push | changed | Now 229 of 589 (bridge 175 and Shell 54 outside CI). |
| code-health: [MAJOR] Zero ktlint enforcement over Turtle Kotlin | still-open | No ktlint plugin in the engines build; status.md:12 still bans *Format. |
| code-health: [MAJOR] The hook ledger is enforced by nothing meaningful | still-open | check-hooks.sh unchanged and pull_request-only; 16 rows have no marker. |
| code-health: [MAJOR] The rebrand filter corrupts translated strings | still-open | Hook #44's blanket replace is unchanged. |
| code-health: [MAJOR] The Android updater's nightly endpoint still points at upstream | still-open | AppUpdateManager.kt:123 is unchanged and check-release-endpoints.sh:10 still allowlists it. |
| release-ops: [BLOCKER] No export or import of Turtle's own database | still-open | BackupRestoreManager.kt:169-178 still writes only settings and the upstream database. |
| release-ops: [MAJOR] Desktop migration is all-or-nothing per tree, never retries, no free-space check | still-open | DesktopDataMigration.kt unchanged since 09ae8be7. |
| release-ops: [MAJOR] The migration blocks startup before any window | still-open | Hook #70 is still the first line of main(). |
| release-ops: [MAJOR] Orphaned migration staging trees swept only while destination absent | still-open | DesktopDataMigration.kt unchanged. |
| release-ops: [MAJOR] The desktop cache tree is abandoned by the folder move | still-open | Hook #67 and the migration are unchanged. |
| release-ops: [MAJOR] Offline downloads are duplicated rather than moved | still-open | DesktopDataMigration.kt unchanged. |
| release-ops: [MAJOR] No CI job compiles Turtle's Android or desktop app, and the Shell UI tests never run in CI | still-open | turtle-engines.yml:29-39 unchanged. |
| release-ops: [MAJOR] The release build path has never been executed | still-open | No tags and no releases. |
| release-ops: [MAJOR] Every desktop install is offered pre-releases | still-open | DesktopUpdateManager.kt:128 still defaults to true. |
| release-ops: [MAJOR] The signing certificate is not pinned | still-open | turtle-release.yml:258-264 still only warns. |
| release-ops: [MAJOR] The drive log is always on and included in Android cloud backup | partly-fixed | 67fc92307 changed DriveLog.kt, but TurtleRuntime.kt:120 still starts it unconditionally and the backup rules still include it. |
| release-ops: [MAJOR] Crash reports go to upstream Metrolist's Sentry project | still-open | SentryManager.kt:56 still holds upstream's DSN. |
| release-ops: [MAJOR] The Android baseline profile covers the screens Shell replaced | still-open | baseline-prof.txt has 0 turtleplayer entries. |

## Refuted

None. Every finding survived verification, though most were corrected.
