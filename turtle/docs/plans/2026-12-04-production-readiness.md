# Production readiness: 4 December 2026

Where Turtle stands against "ship it" on every platform, what this pass changed, and what is left in
order. It builds on the [30 November audit](../specs/2026-11-30-audit/README.md) (232 findings) and
the [status handoff](2026-11-23-status.md); it does not repeat them.

## What this pass found and fixed

- **The 1 December work did not compile.** About 16,000 lines from 20 parallel worktrees were staged
  on `main` and marked "not built or run". Merging them left four type errors where one change met
  another:
  - `YourFinds` had no branch for the new `PlayPlace.PLAYLIST`. A playlist play is the listener's
    own choice, so it is not a find.
  - `SongWhys` had no branch for `Reason.RightNow`, which is now shelf-level, like Daily Mix.
  - `TurtleListening` was given `LibrarySync.saved`, which now wraps the tracks in `SavedSongs`.
  - Two `SongWhysTest` methods returned `runBlocking`'s value, so JUnit refused the class. One
    Listening screenshot test needed an explicit type.
  
  With those fixed everything compiles; see "Verified" below.
- **One new test deadlocked the whole test run.** `rightClickAndMoreOpenTheItemMenu` hung for 100
  minutes with no output. A Popular pick read its "More options" label with `stringResource` while
  it was composed during a wheel scroll. On JVM that call parks the thread until the string loads,
  and under the test dispatcher the load was queued behind the parked thread. `ShellExplore` already
  reads its labels once in the page (`ExploreLabels`) for this reason; the pick's label now goes
  through it too. `:turtle-ui` tests also have a 20 minute cap, so a hang fails the run.
- **Focus was lost when an overlay closed without an exit animation** (the reduced-motion path).
  `rememberOverlayFocus` read "the overlay has focus" in an effect, after the overlay was already
  detached. It now reads it while composing, so focus returns to the page.
- **Two queue tests looked for the page under the overlay queue**, which is now hidden from screen
  readers on purpose. They measure it through the unmerged tree instead.
- **Shell had no startup profile.** Upstream's `baseline-prof.txt` names only `com.metrolist` code,
  so on Android every Shell screen and every engine ran interpreted after install.
  `turtle/ui/src/androidMain/baselineProfiles/baseline-prof.txt` now ships in the `:turtle-ui` AAR,
  and AGP merges it into the app's profile with no hook line. (The KMP library plugin reads only that
  folder; a `baseline-prof.txt` beside it is ignored without a warning.)
  - Startup (`HSP`): theme, components, navigation, Home, mini player, Now Playing, the bridge.
  - Engines (`HSP`): taste, events, search.
  - Every other Shell screen: `HP`.

  Measured on the phone, the Shell rules do not change time to the first frame (see "On the
  phone"). They are kept because they are free, but any gain after the first frame (the first
  Infinity ranking, first scrolls) is unmeasured.
- **Song recognition had no way in from Shell.** Upstream ships it on Android, as do Metrolist,
  Apple Music (Shazam) and YouTube Music (hum to search). Shell's search field now shows an "Identify
  a song playing nearby" button while the field is empty. It opens upstream's `Screen.Recognition`,
  which asks for the microphone itself. Desktop registers no such route, so the button is hidden
  there. No hook line.

## Verified

On Windows, 4 Dec 2026, JDK 21:

| Check | Result |
| --- | --- |
| `./gradlew -p turtle/engines check` | Passes |
| `:turtle-bridge:desktopTest` | 413 tests, 0 failures (364 before the podcast and audiobook work; 21 are the QR encoder and the TV sign-in exchange) |
| `:turtle-ui:desktopTest` | 278 tests, 0 failures (238 before podcast video and read along; 19 are the TV focus, page-memory, rail, scroll and Explore-category tests; 8 are the TV sign-in page and the phone's confirm screen) |
| `:androidApp:assembleBenchmark` (release build type, R8, debug-signed) | Builds; 19.2 MB APK |
| Shell profile in the APK | 16 rules merged; 6,345 Turtle classes and methods in the compiled profile after R8, up from 617 |
| Install and first launch on the phone (CPH2655, Android 16) | Installs as `app.turtleplayer.benchmark`; cold start 317 ms to the first frame; no crash; first-run setup completes |

Not verified: the desktop app was not launched, and see "Not checked" below for the phone.

## On the phone

CPH2655, Android 16, the release-type build installed over adb, signed in, 4 Dec 2026.

**Works:**

- First-run setup, then Home with Made for you and the Infinity Mix card.
- Search, with the new Identify button; it opens upstream's recognition screen, which asks for the
  microphone.
- Your listening and Your taste (period chips, taste corners with More and Less of this).
- The Infinity Mix builder and Steer. Turning Steer from Balanced to Adventurous changed the aim
  from 48% to 29% favourites at once and re-drew Up next.
- Playback started within a few seconds of Start Infinity Mix; Next and Pause work.
- Now Playing shows the reason under the song ("From your favourites"); every queue row carries
  one ("New · Hip-hop").
- Explore, with the Charts row.

**Cold start** (`am start -W`, time to the first frame, six runs each, median):

| Build state | Median | Runs (ms) |
| --- | --- | --- |
| No profile compiled (how a sideloaded APK runs at first) | 480 ms | 510 474 484 483 477 469 |
| Upstream and library profiles only | 380 ms | 386 396 372 430 363 374 |
| With the Shell rules as well | 372 ms | 366 369 371 373 378 390 |

A compiled profile cuts cold start by about 22%. The Shell rules add 8 ms at most, which is inside
the noise. A sideloaded install only gets the profile compiled once Android's background dexopt has
run (idle and charging, usually overnight), so day-one launches are the 480 ms case.

**Found:**

1. **Fixed.** Opening the Search tab brought the keyboard up at once, over the tab bar and half of
   Browse all. Upstream's search screen asks for focus when it opens and when it returns from
   results (`SearchScreen.kt`, `hasRequestedInitialFocus`), and Shell's field carried that focus
   requester. On a phone the requester is now parked on an empty box, so the field takes focus from
   a tap, Tab or a screen reader, as in Spotify, Apple Music and YouTube Music. No hook line; a new
   test covers it. Confirmed on the phone.
2. **Fixed.** In the Infinity Mix builder, Start Infinity Mix sat under about 40 chips. The picks now
   scroll above a pinned action row. Confirmed on the phone.
3. First-run setup is upstream's design (blue, a different logo), not Shell's.
4. Step 2 of setup offers to "Help improve Turtle" by sending diagnostics to Sentry. The DSN in
   `SentryManager.kt` is upstream Metrolist's, so a Yes sends Turtle users' crash reports to another
   project. This is audit rank 3 and an owner decision; it should be settled before v0.1.0.

**Not checked:** landscape Now Playing (needs the phone's rotation setting changed), Turtle data
backup and restore, Don't learn from this, Right now, Your finds, the See all pages, and Replay with
real history (this install has no plays yet).

## Later the same day: icon, themes button, podcasts and audiobooks

Owner requests, 4 Dec 2026.

- **One icon on every platform: "Seek".** A turtle (dome and head) walking a progress bar, lime on
  near-black. `turtle/scripts/TurtleIcons.java` draws every file from one set of paths: the Android
  launcher, monochrome and notification vectors, the eight alternate icons in Settings, the TV
  banner, the desktop `logo.svg`, `.png`, `.ico` and `.icns`, the store images and the nine iOS app
  icons. Run `java turtle/scripts/TurtleIcons.java` from the repo root to redraw them. Upstream's 16
  `app_icon_*.webp` files are deleted, and `turtle-release.yml` no longer runs upstream's icon
  action, which would paste the tile shrunk onto a black circle. Logged as HOOKS.md #47; no hook
  line.
- **The themes button moved to the phone's top bar**, beside History and the account, and left the
  Music / Mixes / Podcasts chip row. The bar is upstream's, so this cost one hook line (HOOKS.md
  #73). Desktop keeps the button in the chip row; it has no such bar. (With #74 for the TV, below,
  88 of 90 were used on 4 Dec; the last 2 went to the iOS app on 5 Dec, #75 and #76.)
- **Podcasts are organised around shows people know.** YouTube Music's own podcast landing is
  topic shelves of loose episodes and its chart is mostly daily news clips, so neither gives a
  "popular shows" shelf. `SpokenCatalog` names 32 headline shows and 16 categories of 12 shows each
  (Comedy, True crime, News, Society, Business, Technology, Sports, Health, Science, History,
  Education, Film and TV, Music, Fiction, Kids, Spirituality). Each name is looked up on YouTube
  Music by search and matched on its title; a found show is remembered for 14 days, a missing one
  for a day. The page now has a chip per category (a grid of the named shows, then whatever search
  adds), a Popular shows shelf and New from popular shows.
- **Audiobooks come from YouTube's own search, and lead with known titles.** YouTube Music's video
  search, which the tab used, barely holds full readings: of 24 well-known classics it had a whole
  reading of two (the rest were ambience mixes, single chapters and clips). YouTube's search, limited
  to videos over 20 minutes, had all 24. `YouTubeVideos` runs that search through upstream's InnerTube
  client, signed out, with no upstream edit. Each category opens with full readings of named
  public-domain books, picked by title: a whole reading before a "Part 1", one naming the author
  before one that does not, then YouTube's own order; a single chapter, a later part or a
  hashtag-stuffed clip is never picked. The category's own search follows, then chapter playlists.
  Four categories are new: Romance, Horror, Business, Philosophy. On the phone, Popular now opens
  with Pride and Prejudice (10 h 24 min), The Great Gatsby, The Adventures of Sherlock Holmes and
  Dracula, and a book found this way plays.
- **Podcast episodes play with their video on Android; music never does.** Upstream already
  resolves and draws video behind one sticky switch (`Settings.videoViewerVisible`, read when a queue
  item is requested). `ShellPodcastVideo` sets it per queue: on before an episode starts, off before
  music does, so an episode with video shows it where the cover is and one without plays as audio
  with no message. Now Playing has a Video button beside the sleep timer for episodes; the choice is
  remembered. No hook line. Checked on the phone: an episode of This Past Weekend played its video,
  the button turned it off and on, and playback carried on. Not done: desktop (upstream draws video
  in `desktopApp`, so Shell needs one hook line to reach it), full-screen and landscape video, and
  iOS, where upstream has no video at all.
- **Read along: an audiobook's or podcast's words follow the narration.** In Now Playing the
  Lyrics button becomes Read along (a book glyph) when spoken word plays. A podcast episode shows
  what upstream's lyric sources find, which is YouTube's captions word by word. A book goes
  straight to `TurtleTranscript`, because upstream's caption reader asks for the word-timed format
  and stops at 5,000 caption events and 4 MiB, so a long reading came back as "No lyrics for this
  song". `TurtleTranscript` asks for the compact caption format (start, length, text), which keeps
  a book of about 35 hours under the same download cap, and joins the short caption fragments into
  passages: to the end of a sentence where the captions have punctuation, at a pause or a short
  paragraph's length where they do not. The passage being read is lit, the pane follows it, a tap
  jumps there, and the text is set in a reading size instead of a song line's. No hook line and no
  new outside service: the text comes from the same upload that is playing. Checked on the phone
  with A Study in Scarlet (4 h 37 min).
  - The words are YouTube's captions, so their quality is the upload's: that reading has automatic
    captions with no punctuation and a few misheard names. Real book text for public-domain
    titles would need another source (Project Gutenberg), which is the owner's call.
  - An upload with no captions says so ("No text for this one"). The Pride and Prejudice reading
    at the top of Popular (10 h 24 min) is one: YouTube lists no captions for it. Captions that
    are listed but do not arrive say "The text didn't load" with a Try again button instead, so
    the two cases are not confused.
  - Not checked: desktop (same code path, through the lyrics panel), and a book longer than five
    hours that does have captions.
- **A book out of copyright reads from its own text (Project Gutenberg).** The owner approved
  this new outside service on 4 Dec 2026 ("if it's free and available to everyone": it is a free
  library with no account or key). `GutenbergText` searches its catalogue (the OPDS feed it
  publishes for reading apps) by the book's title, read out of the upload's ("Pride & Prejudice by
  Jane Austen - Full AudioBook | ..." is "pride and prejudice"), and reads the plain-text edition
  once per book. `BookAlign` then sets the text to the captions' timing: runs of four words that
  occur once in the book and once in the captions pin the two together, and each passage starts
  when the captions reach its first word. So the pane shows real paragraphs, punctuation and
  names, still lit and followed and still tappable, under a line that says "Text from Project
  Gutenberg".
  - The alignment is also the check that the text is this reading. Another book, translation or
    retelling pins almost nothing and the pane keeps the captions. What the reading skips (front
    matter, notes, the cuts of an abridgement) is left out.
  - An upload with no captions has nothing to time the text by. The text is still shown when the
    upload names the book's exact title and its author, opened as far into the book as the
    listener is into the recording, with a line saying it does not follow the reading.
  - What goes out: the book's title, as a search, and a request for its text. It is in
    `turtle/docs/privacy.md`. There is no switch for it yet; it happens only when Read along is
    opened on an audiobook.
  - Checked against the live library from the desktop: the five readings at the top of Popular
    all find their text, and the whole of Pride and Prejudice (128,000 words) aligns in about
    0.13 s. That check found the catalogue's own text link redirecting to plain http, which the
    app refuses; the file is now asked for at its https address.
  - Checked on the phone. A Study in Scarlet (automatic captions): the pane shows the book's text
    where the captions had "barers", "my wand" and "Jael bullet" (the Berkshires, Maiwand, a
    Jezail bullet), the passage being read is lit, and a tap jumps there. The Great Gatsby and
    Pride and Prejudice (no captions): the book's text, opened near the listener's place, with the
    line saying it does not follow. Pride and Prejudice's first load failed and Try again
    worked; a dropped connection is now tried twice before saying so. That edition draws
    "Chapter I." into an illustration, so the text opened in its preface; the heading is now
    kept, and a text shown without captions starts at the first chapter.
- **Home has four tabs: All, Music, Podcasts, Audiobooks.** The owner dropped Mixes on 4 Dec 2026;
  the Music tab already showed every mix.
- **Test builds for every platform.** `.github/workflows/turtle-builds.yml` (started by hand)
  builds the Android APK (which is also the Android TV app), the Windows zip, macOS DMGs for Apple
  Silicon and Intel, and a Linux AppImage, and attaches them to the run. It has not run yet: it
  needs this work pushed. iOS is not in it, because `turtle-bridge` and `turtle-ui` have no iOS
  target, so an IPA built today would be upstream's screens under Turtle's icon.

All 190 show names were checked against YouTube Music search, signed out, from the US: 190 found
after 25 were renamed to the titles YouTube Music uses or swapped for shows it carries. Availability
differs by country and account, so a shelf can be a few shows short elsewhere. On the phone the
Comedy category showed its named shows in order.

## Android TV: a lean app of its own

Two rounds on 4 Dec 2026. The first run on the owner's TCL Google TV (Android 11, 32-bit, 1080p,
which the app sees as 960 by 540 dp) drew this verdict: "it just seems like as if the phone was
landscape mode and on the tv. It needs to be more easier to navigate on the tv." The direction that
followed: the TV is "an extremely lean app with only the most necessary stuff", something that
plays music, podcasts and audiobooks "while looking cool in the background", "made specifically
for tvs". So the TV is not the phone with a rail. It has fewer pages, fewer buttons, and a player
that turns into a picture when left alone.

Nearly all of it is inside `turtle/` and keyed off upstream's `LocalIsTv`, so phones, tablets and
desktop are unchanged. It cost one hook (#74, the floating buttons) and one amendment to an
existing one (#73, the themes button), both below. The **TV layout** switch (Settings,
Recommendations) forces it on any Android device, which is how it is tested on an emulator.

What the first run on the set showed:

- A playlist page was the phone's: the cover filled the screen, and Down from the top landed on
  the mini player, so the song list could not be reached with the remote at all.
- Now Playing opened with nothing focused, and the arrow keys did nothing you could see.
- Upstream's first-run setup takes the remote's keys but draws no focus mark, so you cannot see
  which button OK will press. That screen is upstream's; it is not fixed.

### How the remote moves (`components/ShellTv.kt`, `ShellNavigation.kt`)

- **The rail is on every page.** Top to bottom: **Playing** (the cover, moving while it plays;
  opens the player), **Home**, **Search**, **Library**, **Explore**, then at the foot **Log in**
  (only while signed out) and **Settings**. Upstream's wide layout also lists History and
  Statistics as tabs; the TV keeps three of upstream's (`tvTabs`) and adds Shell's Explore. The
  first cut had no Explore; the owner asked for it back the same day ("so we can browse
  everything").
- **Home's top bar is in reach.** The owner wanted it kept ("we can change themes and log in
  there"). Up from the top of Home lands on the themes button, Right goes on to History and the
  account, Down goes back to where Home was, Left to the rail. The bar is upstream's: Shell's
  handle on it is the themes button, which hook #73 now lets Shell put a modifier on. Down from
  any of upstream's buttons is caught on the way (`rememberTvRailFocus`), because the bar sits
  over the page and nothing under it counts as "below" it. Library's bar has only upstream's
  account button and Shell has no handle on it, so it stays out of reach there; the account is
  reached from Home.
- **No floating buttons.** Upstream forces "New playlist" (Library) and identify-a-song (Search)
  to show on a TV, where the remote could not reach them. Hook #74 moves every floating button
  out of view through the one inset they are all placed by.
- **The rail and the page are two focus groups.** Right from the rail goes into the page, to the
  control focus was last on. Left at the page's left edge goes back to the rail entry you came
  from. Up, Down and Right stop at an edge; they do not wander to whatever else is on screen.
  `Modifier.tvPage()` is on the root of every Shell page; `TvFocusTest` walks the model.
- **A page remembers where you were.** Every Shell button (`shellPressable`) tells its page when
  it takes focus, under an id that is the same when the page is built again, so the page can find
  that button after it has been away (`TvPage`, `tvRemembered`; `TvPageMemoryTest`). Whatever
  brings focus back into a page goes there: Back from a page that was opened from it, Back from
  the player, Right from the rail, Down from Home's top bar. Explore keeps its memory outside the
  composition, because it is taken down while another page covers it. Three things were learned
  the hard way and are noted in the code: Compose's own `focusRestorer` cannot do this job on a
  page that is a list (it hands focus to the list's first row and cancels any other request); a
  mix opens inside Home's slot, so nothing about navigation changes when it closes and the return
  has to hang on the Back key itself; and after a Compose focus search is redirected Android runs
  its own and picks the nearest control, so the rail handles Right as a key.
- **Back at a page's top level goes to the rail.** With nothing left to close, Back moves focus to
  the rail entry for that page instead of dropping it. Back at Explore's top level closes Explore.
- **Text fields and sliders are not remembered** (they are not `shellPressable`); a page whose
  last control was one of those is entered at its first control.
- **No mini player.** A bar across the bottom sat between the remote and every list. Upstream's
  sheet would still paint an empty band there, so the TV registers a one-point surface with it.
- **Focus follows the page.** Opening a page or pressing a rail entry moves focus into the page.
  Closing the player returns focus to what opened it: the rail's Playing entry, or the page a
  song was picked on.
- **Picking a song opens the player.** A song that starts within two and a half seconds of an OK
  press opens Now Playing; one that starts by itself (the next in the queue) leaves the page alone.
- **Lists scroll by Shell's rule.** Android TV moves every focused control to a point 30% down a
  list, which pushed a page's header under the top bar the moment Play took focus. `TvBringIntoView`
  leaves a control alone while it is in view with 72 dp to spare and otherwise scrolls only that
  far, so the next row is always showing. The emulator does not have the 30% rule; only the set
  showed it.
- **Layers hold the remote.** The queue, lyrics and sheets take focus when they open and keep the
  arrow keys inside. A sheet's body used to be an invisible focus stop (a no-op `clickable` that
  swallowed taps), which left the Infinity sheet unreachable; it now swallows taps without being
  focusable.
- **Text fields let go.** A text field keeps the arrow keys for its cursor, which traps a remote.
  Search's field releases Down and Up always, and Left when it is empty.
- **The focus mark** is a 3 dp lime ring with a dark ring inside it, so it also shows on lime
  buttons (Play, the selected rail entry). Round buttons get a round ring. Cards with a caption
  under the cover (Home rows, the mix cards, Explore) get 6 dp of room inside the ring on a TV
  (`tvRingRoom`), so it goes round the caption instead of through it.
- **Navigation labels are Inter**, on the rail, the bottom bar and the TV alike. The rail used the
  mono face, which is for index labels, tags and time codes; the owner called it out as off-design.
- **Settings sliders** move with Left and Right (Home and End jump to the ends) on every platform.

### What the TV leaves out

This list is a reading of "only the most necessary stuff", not the owner's own list; it is theirs
to change.

| Place | On the TV | Left out |
| --- | --- | --- |
| Home | The tabs, the tiles, the rows | The artist-picks card; loading more rows near the end |
| Playlist, album | Side-by-side header (cover 168 dp), Play (focused), Shuffle, Infinity; rows show the song's length | Smart Shuffle, Save, Download, Edit, Add, More, find-in-list, sort; row menus and long-press |
| Artist | Play (focused), Shuffle, Radio, Infinity | Follow, More, row menus |
| Library | Chips and tiles | Search, sort |
| Search | The field, results, the vibe chips | The identify-a-song button; the browse tiles (Explore is on the rail) |
| Explore | Everything the phone's has: Charts, every mood and genre, new releases, popular picks, top albums, community playlists. A tile opens Shell's own category page (`ShellExploreCategory.kt`): YouTube Music's sections as rows of cards | Upstream's category page, which gives a remote no focus mark; long-press menus are still there |
| Settings | Theme, Recommendations, Playback and audio, Content and language, About | Every other page (still in the registry, so links to them work); the settings search field |
| Now Playing | See below | Add to playlist, Less like this, devices, the More menu, the Steer dial, the close button (Back closes) |
| Queue | What is playing and what is next; OK jumps to a song | Clear, remove, reordering |

### Now Playing on a TV (`screens/ShellTvPlayer.kt`)

- Its own layout: the cover on the left at up to a third of the width, on a wash of the cover's
  colour; "Playing from", the title at 34 sp and the artist on the right; under them the seek bar,
  one row of transport (play and pause, previous, next, shuffle, repeat) and one of the rest
  (like, or the Infinity thumbs; lyrics or read-along; queue). Podcasts and audiobooks add their
  spoken-word controls.
- **It rests.** After 12 seconds without a key while something plays, the controls fade and a thin
  progress line is all that is left under the title. Any key brings them back, and that key does
  nothing else, so waking the screen never pauses the music.
- The whole picture drifts a few points every 90 seconds, so nothing burns in.
- Focus starts on play and pause and comes back to it when a layer closes. Upstream's sheet clears
  focus in the frame it settles, so the frame counts focus losses and asks again.

### Signing in from a phone (`screens/ShellTvSignIn.kt`, bridge `TvPairing.kt`)

Typing a Google password with a remote is the worst part of a TV app, so the rail's Log in opens
Turtle's own page instead of upstream's. 0 hooks, no new dependency.

- **On the TV:** a QR code, three steps, a four-digit check code and the TV's address. The code
  holds `http://<the TV's address>:<port>/#<secret>`. "Use the remote instead" opens upstream's
  sign-in as before. Back, or any rail entry, closes the page.
- **On the phone:** the camera opens a small page that the TV serves. The page holds no secret;
  it reads the one in the link and hands it to Turtle (`turtle-tv://signin`, `TvSignInActivity`
  in `:turtle-ui`'s own manifest). Turtle shows the account, the TV's address and the same four
  digits, and sends nothing until "Sign in the TV" is pressed.
- **What crosses the network:** the YouTube session (cookie, visitor data, data-sync id, account
  index), sealed with AES-256-GCM under a key derived from the secret in the code. It goes from
  the phone straight to the TV over the home network and nowhere else. The TV checks it with
  upstream's `AuthManager`, saves it, and answers yes or no, sealed the same way.
- **Limits:** the listener binds only the TV's private address, lives for 10 minutes, stops at
  the first sign-in or when the page closes, and withdraws the code after 5 requests that do not
  open. The phone only accepts a literal private IPv4 address. Each showing makes a new secret.
  The session is never logged.
- **The parts:** the protocol and its state are common code (`TvPairing.kt`); sockets and
  crypto are in a new `jvmSharedMain` source set that Android and desktop share; the QR encoder
  (`QrCode.kt`: byte mode, level M, versions 1 to 10) is our own, checked against the published
  tables and against a reader written in the test. `privacy.md` describes the transfer.
- **Android only on the phone side.** An iPhone has no Shell yet, so it cannot be the sender.

### What was checked, and where

On the owner's TCL set, with `adb shell input keyevent` standing in for the remote, sixth to eighth builds
(the set was free again late on 4 Dec; its address had changed, `adb mdns services` finds it):

- The rail: Playing, Home, Search, Library and Settings, the ring, the labels in Inter.
- Home: tabs, tiles and rows take focus and show it; the list scrolls by Shell's rule.
- The restore dialog at launch ("Continue playback?"): Left and Right move between its buttons.
- A Turtle mix page (Weekly discovery): opens on Play with the whole header showing, Down walks
  the songs. A YouTube playlist page was walked on the sixth build only, where the 30% rule still
  clipped its header; it has not been looked at again since the scroll fix.
- Picking Play or a song opens Now Playing by itself, and Back from it puts focus back in the
  page (on its Play button, not on the row that was picked). Focus in the player is on play and
  pause, the arrows move it, OK toggles. It rests after 12 seconds and OK wakes it with the music
  still playing.
- The queue: rows only, no Clear, remove or handles; Back returns to the player.
- Search: the field takes the ring and brings up the TV's keyboard, a letter typed there shows
  results as you type, Back closes the keyboard, Down leaves the field. No browse tiles.
- Library: chips and tiles, no search or sort; a tile opens its page.

On the MuMu emulator (Android 15, set to 1920 by 1080 at 320 dpi, TV layout forced), third to
sixth builds: the rail, Home, a playlist page, Now Playing and its resting mode, the queue (then
still with the phone's controls), Search without the keyboard, Library, Settings (five pages, no
search field, Left returns to the rail) and the Infinity sheet (opens on Start; Up and Down walk
the chips and the dial). The seventh and eighth builds were not run on the emulator.

On the set again, thirteenth build (the one with Explore, the top bar and no floating buttons):

- The rail lists Playing, Home, Search, Library, Explore, Log in and Settings.
- Up from the top of Home lands on the themes button, Right walks to History and the account,
  Down returns to the "All" chip.
- Explore opens from the rail with focus on Charts. The Energize tile opens Shell's category page
  ("Pop bangers", "Dance club beats", "Hip-hop energy") with its first card focused; a card
  (Feeling Epic EDM) opens its playlist page.
- Two faults seen there and fixed since: Back from that playlist landed on the row's first card,
  and the ring cut through the captions.

On the emulator, fourteenth to twenty-first builds (the set was in use, so the page memory was
built and checked here only). On the twenty-first:

- Explore: Energize, then the third card of the second row, then its playlist. Back lands on that
  card with the scroll where it was; Back again lands on the Energize tile; Back again closes
  Explore and focus is on the Home card it was on before.
- Home: OK on the "Un Año" tile starts it and opens Now Playing; Back lands on that tile.
- Right from the rail's Home entry lands on the card focus was last on, not the first chip.
- Library opens with focus in the page and no "New playlist" button; Search opens on its first
  vibe chip with no identify button.
- The captions of Home's and Explore's cards sit inside the ring.
- Settings: in Recommendations, Left from the "TV layout" row goes to the page list and Right
  comes back to that row with the scroll where it was.

On the eighteenth to twentieth: Back from a Turtle mix (Weekly discovery) lands on the card that
opened it; Back at Home's top level moves focus to the rail's Home entry; Up to the themes button
and Down returns to the chip that was left.

On the twenty-second to twenty-fourth, the phone sign-in: Log in on the rail opens the page with
a code and focus on "Use the remote instead"; the listener answers the page with 200, a made-up
session with 403 and any other path with 404, and nothing listens on loopback; a `turtle-tv://`
link opens the confirm screen, which on the signed-out emulator says to sign in on the phone
first, and a malformed link is refused; Back closes the page and focus is on the rail's Log in
entry; after Back, and after Settings is picked from the rail with the page open, the port
refuses connections; each showing has a new port and code; "Use the remote instead" opens
upstream's sign-in (not read or typed into) and Back leaves it.

The emulator is not a TV underneath. With the layout forced on, upstream wraps the page in a
focusable box that holds focus when a page lets go of it; on a real set focus falls to whatever
Android finds first. The Back handling was written so as not to depend on either, but it has only
been seen on the emulator.

Not checked anywhere: lyrics and read-along on the TV layout, the artist page, podcast and
audiobook pages, and Back out of a Settings page. For the phone sign-in: no camera has read the
code (the encoder is checked only against the tables and our own reader), no session has
crossed between two real devices (the tests use loopback and a made-up session; the emulator is
signed out and behind NAT), the phone's confirm screen has been seen only in the screenshot
tests, and Android 17's local-network prompt has not come up. Not checked on the set, only on
the emulator: Settings, the Infinity sheet, and everything from the fourteenth build on.

Known and open:

- Library's top bar repeats the page's title and its account button cannot be reached (Shell has
  no handle on it); the account is reached from Home's bar. The back arrow and menu on upstream's
  detail pages are drawn but out of reach; Back does the back arrow's job.
- Signing in from a phone is built but not proven with a real account: it needs the owner's
  phone (signed in, with this build) and the TV on the same network. Until a camera has read the
  code, the QR encoder is the likeliest thing to be wrong.
- Signing out on a TV goes through the account button on Home's top bar (upstream's menu); that
  path has not been walked.
- Pages that are upstream's own have no focus mark: whatever a Home row's "see all" opens, and
  upstream's browse category (the TV no longer sends anyone there from Explore). Focus sits
  unseen on their back arrow; Back still leaves.
- The restore dialog and other dialogs mark focus with Material's dim fill, not Turtle's ring.
- Long-press menus on Home and Explore tiles still open.
- At launch focus starts on Playing when something is loaded, not on Home.
- Home rows show about four and a half 168 dp tiles; a TV could show more, smaller ones.
- Search's empty state is the field and four vibe chips; it could offer more to pick from.

## iPhone and iPad: where it stands (5 December)

The owner asked for the iOS app next, for iPhone and iPad. Nothing for iOS can be compiled on the
owner's Windows machine (Kotlin/Native builds iOS targets only on a Mac), so the port moves through
GitHub's Mac runners. The repository is public, so those runs cost nothing, but they need the work
pushed.

What is true today:

- **The targets exist.** The engines, `:turtle-bridge` and `:turtle-ui` now declare `iosArm64` and
  `iosSimulatorArm64`. Android and desktop still build and their tests pass with them declared.
- **The engines are portable, checked.** With an iOS target present their shared code compiles as
  truly common code on any machine (`compileCommonMainKotlinMetadata` in `turtle/engines`). It found
  one JVM-only call (`putIfAbsent` in `HistoryLens.kt`), now replaced.
- **The bridge and Shell are probably portable, not checked.** The same compile cannot run for them
  because upstream's `:shared` fails it on its own (calls that exist on the JVM and on iOS but not
  in strict common code). A text search of their 40,000 shared lines for the usual JVM-only calls
  found nothing. Only a Mac build settles it.
- **98% of Turtle is shared code.** What an iPhone needs written for it is the counterpart of 16
  `expect` declarations in the bridge (about 1,270 lines exist for Android and desktop): the
  database file and driver, backup pickers, crash resume, the drive log, reduce-motion, and the TV
  sign-in's sockets and cipher.
- **Most of Shell's entry points are already on the iPhone's path.** The iPhone app's root is
  upstream's `MobileApp` (`shared/ui/mobile`), which uses the shared Home, Search, Player, Settings
  and navigation, and those are where the slots for Home, Search, Now Playing, navigation, the
  pages, dialogs, colours and type are consulted. The mini player, the Home top-bar action and the
  hidden floating buttons are consulted only in `androidApp`.

Pushed on 5 December (the owner's go-ahead), and what each step's state is:

1. **iOS counterparts for the 16 declarations** (`turtle/bridge/src/iosMain`): written, 0 hooks.
   The database, reduce-motion and the backup pickers are real; crash resume and the drive log do
   nothing, as on desktop, because both answer Android's process rules. For the TV sign-in an
   iPhone is only ever the sender, so it has the cipher, digest, random source and client, and no
   listener. CommonCrypto gives Kotlin AES but not GCM, so `AesGcm.kt` implements the mode over
   the system's block cipher; on the JVM it is held to NIST's vectors and to the JVM's own
   `AES/GCM`, both directions (6 tests). None of the iOS files had been compiled when written.
2. **A Mac job** (`.github/workflows/turtle-ios.yml`, 0 hooks): compiles the bridge and Shell for
   the simulator and runs the engine tests there, on every push that touches `turtle/`.
3. **The framework that carries Turtle**: `:turtle-ui` builds it (no new module, so no
   `settings.gradle.kts` line). It keeps upstream's name, `Shared`, and exports `:shared`, so the
   app's Swift compiles unchanged. `TurtleIos.kt` loads Turtle's Koin module after upstream's
   start and attaches the listening log to the iOS player. 0 hooks.
4. **The app itself** (`turtle/scripts/build-ios.sh`, 0 hooks): copies `iosApp/` into `build/`,
   and in the copy points Xcode at Turtle's framework and entry and sets the name (Turtle), the
   id (`app.turtleplayer`, as on Android) and the version from `branding.properties`. Each edit
   names the exact text it expects and stops the build when upstream has moved it. Its edits were
   dry-run on Windows against a stand-in for `xcodebuild`; it has not run on a Mac.

Still to do:

5. The Mac job compiles the bridge and Shell for the simulator and passes the engine tests there
   (5 Dec). Its app build is a second job: the release link for devices ran out of memory on the
   7 GB Apple Silicon runner after 49 minutes, so it runs on GitHub's 14 GB Intel Mac. Not yet
   seen to finish. The first try there ran 139 minutes in the link, printed nothing, and was
   stopped by the job's 150 minute limit. The second, with a heartbeat
   (`turtle/scripts/ci-heartbeat.sh`), showed what the link is: one whole-program pass over the
   app and every library, which ran out of Java heap (10.5 GB) after 52 minutes, in the
   call-graph step after devirtualization. No library caches were built. Upstream's
   `gradle.properties` sets the compiler's option (`kotlin.native.binary.enableReleaseBinaryCache`),
   but the Gradle plugin (2.4.21, read from its bytecode) hands the compiler its cache folders
   for a release link only when its own property, `kotlin.internal.native.enableReleaseBinaryCache`,
   is set, and nothing sets that. Upstream's own job takes 18 minutes on a larger paid Mac.
   Two ways were then tried side by side, both with compact object headers (JDK 25). Setting
   the plugin's property in the runner's own Gradle properties, so each library is compiled on
   its own and the last pass covers only the project's modules, **built the app**: run
   47542627322 linked in 21 minutes from nothing, peaked under 8 GB, and `build-ios.sh` ran to
   the end on a Mac for the first time (its checks of the id, version, name, URL scheme,
   local-network text and arm64 all passed), leaving a 34 MB `Turtle.ipa`. Upstream's
   whole-program way with an 85% heap was stopped unfinished after 55 minutes. The job keeps
   the first way. Its cost: nothing is optimised across libraries, which the whole-program link
   does; how that feels on a device is unmeasured. That run linked twice (the link step passed
   an empty source revision and Xcode's Gradle step took the commit's), which is fixed.
   A third job builds a debug app for the simulator and starts it on an iPhone and an iPad
   (`turtle/scripts/ios-smoke.sh`): it fails unless the app is still running after 30 seconds
   and keeps a picture of each screen. It has run (5 Dec, commit 971d689eb): on an iPhone 17 Pro
   and an iPad Pro 13-inch simulator Turtle starts, stays running, starts its runtime and shows
   its own first screen ("Welcome to Turtle", step 1 of 3, on Shell's near-black with the lime
   button), read from the pictures as text by `turtle/scripts/ios-screen-text.swift`. The first
   run quit at launch because an unsigned simulator app cannot use the keychain upstream's
   settings need, so the simulator build is signed to run locally; the second logged a failed
   like-watcher at start on the iPhone (a Compose state read too early), now retried
   (`SettledSnapshotFlow`), and the job fails on any `[Turtle] ERROR` line. Nothing past the
   first screen has been driven, and no real iPhone or iPad has run it.
   (An earlier note here said the first link was slow because it was building library caches;
   the heartbeat showed that was wrong.)
6. Done on 5 Dec with the owner's yes, and the budget's last two lines: Shell's mini player
   (#75, upstream's shared `MiniPlayer`, which only the iOS root calls) and the taste ranking of
   radio pages (#76, `IosPlaybackController`, through a slot because `:shared` cannot see the
   bridge). Neither has run on a device.
7. Written on 5 Dec, 0 hooks, not run on a device: the phone's half of the TV sign-in.
   `build-ios.sh` adds the `turtle-tv` URL scheme and the local-network usage text to the copy
   of the app and routes its links through `turtleOpenUrl` (`TurtleIos.kt`), which shows the
   shared confirm screen (`PhoneTvSignIn`) for a TV's link and passes every other link to
   upstream. iOS asks about the local network itself, at the first connection, and that
   connection fails until the question is answered, so the iOS sender connects again for up to
   20 seconds; nothing is sent before a connection is made.
8. iPad. Upstream's project already builds for both families. Shell has a phone layout, a
   desktop layout and a TV layout; an iPad would get the phone layout stretched. It needs its own
   decision (the desktop's sidebar layout is the nearest fit) and a simulator screenshot pass.
9. Turtle's own update notice for iOS: written on 5 Dec, 0 hooks, tested on the desktop (8 tests
   of the check, 2 of the dialog, with a picture), not run on a device. `TurtleUpdateCheck`
   (bridge) asks GitHub for Turtle's latest release at most once an hour, at start, and offers it
   only when it is newer than the installed app and carries an `.ipa`, so a release without an
   iOS build is never offered to an iPhone. `ShellUpdateNotice` says so once per version in
   Shell's dialog and opens only Turtle's releases page. It sits with Shell's navigation, so it
   needed no upstream line. `TurtleIos.kt` still keeps upstream's iOS notice switched off at
   every start: that one reads Metrolist's releases. As on Android and desktop, there is no
   switch for the check in Turtle's settings yet (`turtle/docs/privacy.md`).
   Still to do: the release job for the IPA (`turtle-release.yml` has no iOS job, so today no
   release carries an `.ipa` and the notice stays silent). It waits for the app build above to
   be seen working.
10. A device check: the owner sideloads the IPA on an iPhone and an iPad.

A finding along the way: the Kotlin/Native compiler builds iOS code on any host when no C interop
is involved, so `./gradlew -p turtle/engines check` on Windows or Linux now compiles the engines and
their tests for iOS too. That is how a JVM-only call in a test (`HashMap.merge`) was caught by
Turtle verify. The bridge and Shell depend on `:shared`, whose interop needs Xcode, so they still
need the Mac.

Not possible on iOS as sideloaded: CarPlay, in-app updates.

The first run of `turtle-builds.yml` (5 Dec) built the Android APK, both macOS DMGs and the Linux
AppImage. The Windows zip failed upstream's release check: Turtle's modules passed upstream's whole
SQLite jar on to the desktop app, beside the one-platform copy the app packs itself. Both modules
now leave that jar out, as `desktopApp` does. None of these builds has been installed and tried.

What the Mac has said so far (5 Dec): the engines pass their tests on the iOS simulator. The
bridge's first compile found a JVM-only Koin call in shared code (`GlobalContext`, now
`KoinPlatform`) and a socket function Kotlin's iOS bindings lack (`inet_pton`). Crash reports on
iOS follow the owner's earlier decision for Android and desktop: upstream's opt-in reporting is
unchanged, so a listener who turns it on reports to upstream's project.

## Upstream merged (5 December)

`main` now holds upstream Metrolist up to `77b33c2f1`, 940 commits, merged locally as `2367d81a0`.
What it changed for Turtle:

- **The build needs Java 25.0.5.1 or newer** (upstream's root build file refuses older ones) and
  Gradle 9.9.2. CI installs the newest Java 25 itself. The engines still build on Java 21.
- **Hooks: 87 of 90 after the merge, 89 since #77 and #78** (below). Upstream folded `XdgUtils`' four
  fallbacks into one function, so #67 went from four lines to one. 14 upstream files conflicted;
  each kept its hook as one line.
- **Icons.** Upstream added eight alternate icon sets drawn with Metrolist's mark.
  `turtle/scripts/TurtleIcons.java` now draws all 16 alternates with Turtle's mark and removes the
  artwork they shipped with. `FORK.md` lists this as a merge step.
- **A new off-device request, refused.** Upstream's song Details sheet asks
  `returnyoutubedislikeapi.com` for like and dislike counts, with no setting. Turtle's rule is that
  anything sent off the device is opt-in, so `RefusedHosts` (bridge, 0 hooks) stops the request in
  the shared HTTP client. The counts are not shown.
- **New Android permissions**, for upstream's car lights (Bluetooth scan; location on Android 11
  and older) and prompt-free update install (also root or Shizuku). Both features are off by
  default. `privacy.md` describes them.
- **Portable mode** (upstream's `portable.txt` beside the launcher): Turtle's desktop data migration
  is skipped there, so a portable copy takes nothing from the computer's own folders.

Checked on the merged tree, on Windows with Java 25.0.5.1: the engines' checks, the bridge's 438
and Shell's 280 desktop tests, the desktop app's compile and the Android debug build. On an Android
15 emulator the debug build went through first run, showed Shell's Home, and played a song with the
radio ranked by Turtle ("ranked 49 of 49 candidates"). The Windows desktop app started on an empty
data folder and showed Shell's Home. The iOS build script's patches apply in a dry run.

Not checked: the iOS compile of the merged tree (the Mac runs it after a push), packaged desktop
builds, a signed-in session, the phone and the TV.

What the first push to GitHub found, and the fixes (all the same day):

- **Desktop FFmpeg.** Upstream's desktop build stops in CI unless its `desktop-ffmpeg` action ran
  first. Turtle verify's desktop job and the Windows, macOS and Linux test builds failed on it. The
  action now runs in every Turtle job with a desktop Gradle task (`release.md`, "Desktop FFmpeg").
  The Windows jobs also deleted the whole `dist` folder, the FFmpeg jar with it; they now delete
  only the old zip.
- **The iOS widget.** Upstream's new Now Playing widget is a second bundle inside the iOS app, and
  Xcode refuses it when its id does not start with the app's. `build-ios.sh` now gives the widget
  Turtle's id, name, version and an app group of Turtle's own, and checks them in the built app.
- **Android's own theme (#77, #78).** The Android app has a theme file of its own, apart from the
  one desktop and iOS share, and it had no Turtle hook. First run and every upstream Android page,
  sheet and dialog took the wallpaper's colours and the system font. Two hook lines, with the
  owner's yes, give it Shell's palette and type. Seen on the emulator: the six first-run steps,
  the account sheet and upstream's Car lights page.

Left for later, none of it new breakage:

- Upstream's new album filter for Liked and Library is not passed to Shell's Library.
- Upstream labels the gradient icon "Gradient dark"; Turtle's is the lime ground.

## Feature parity

Spotify, Apple Music and YouTube Music features, checked against upstream code and Shell entry
points on 4 Dec 2026. "Upstream" means Metrolist ships the feature and Shell reaches it through
upstream's settings registry or a route.

| Feature | Turtle | Note |
| --- | --- | --- |
| Endless personal radio with reasons | **Ahead** | Infinity Mix, Steer dial, a reason on every added song |
| Daily mixes, discover weekly, daylist | Yes | Made for you, Weekly Discovery with memory, Right now |
| Year-round recap | **Ahead** | Replay by month and year, "On this day", Your finds |
| Taste controls | **Ahead** | Your taste page, Don't learn from this, Not interested |
| Synced lyrics, translation, romanisation | Upstream | Shell shows synced lyrics; one-tap translate chip still to do (audit research-apple-music-02) |
| Offline downloads | Yes | Header download toggles in Shell |
| Gapless, crossfade, normalisation, EQ, AutoEq | Upstream | Normalisation and gentle crossfade defaults await owner decision 10 |
| Sleep timer, playback speed | Yes | |
| Cast, DLNA, hand-off to own devices | Upstream | Shell exposes the Devices panel; Google Cast is Android only |
| Scrobbling (Last.fm, ListenBrainz), Discord | Upstream | Through settings |
| SponsorBlock-style non-music skip | Upstream | |
| Song recognition | Yes (Android) | Added in this pass |
| Widgets, Android Auto | Upstream | Auto shows upstream's tree, not Infinity (audit platform-mobile-05, about 3 hook lines) |
| Shared lyric cards, share a recap | No | Needs a platform share hook |
| Collaborative playlists, social feed | No | Listen Together was scrapped on purpose |
| Translated UI | No | Shell is English only (audit rank 22, L) |
| iOS, iPadOS | No | Plain Metrolist today. Targets declared on 5 Dec; see "iPhone and iPad: where it stands" |
| macOS and Linux downloads | No | No release jobs (audit ranks 2 and 25) |

## What the FOSS field teaches

From a survey of about 35 open-source players (Metrolist, OuterTune, Kreate, SimpMusic, RiPlay,
Echo Music, Spotube, Gramophone, Auxio, Finamp, Feishin, Pear Desktop, Nuclear and others):

- **Playback breakage is every YouTube client's top issue** (403s, "Video unavailable", stops after
  about a minute). The healthy projects try several InnerTube clients in order, mint PO tokens, keep
  downloads playable through outages and show diagnostics in the app. Public Piped and Invidious
  instances are no longer a reliable fallback. Turtle inherits upstream's PO-token and SABR code, so
  the daily upstream merge (audit rank 23) is a production requirement, not hygiene. It is blocked on
  the `TURTLE_SYNC_TOKEN` secret.
- **Speed techniques worth copying:**
  - A baseline profile plus a Macrobenchmark startup test in CI (Gramophone). This pass adds the
    profile; the benchmark is still to do.
  - Cache resolved stream URLs until shortly before they expire.
  - Keep the HTTP/2 connection warm, so the next song skips the TLS handshake (Kreate).
  - Avoid Media3's `PreloadConfiguration`, which stalled the track change (Kreate). Turtle already
    uses its own prefetch.
- **Projects die of maintainer load** (ViMusic, RiMusic, Sonixd archived; BlackHole deleted). Turtle's
  low hook budget, CI anchor check and engine test suite are the right defence. Keep them.
- **Most requested features across those trackers:** Cast, a dislike or block-artist button, offline
  scrobble queueing, widgets and official F-Droid or IzzyOnDroid presence. Turtle has the first two
  (Cast upstream; Not interested and muted artists), so IzzyOnDroid (audit release-distribution-11)
  is the cheap win.
- **Licences.** Copy code only from GPL-3, MPL-2.0, MIT or Unlicense projects. AGPL projects (Spotube,
  Nuclear, Muffon) would bring network terms. Namida, Echo (brahmkshatriya), PixelPlayer, Harmonoid
  and Harmony Music are ideas only.

## A desktop crash seen in the field

`hs_err_pid28572.log` (1 Dec 2026, Windows, after 3 h 36 min of play) is a native crash in
`skiko-windows-x64.dll` under `Direct3DRenderer.flushFrame` → `DirectContext.flushAndSubmit`. It is
in Compose's renderer, not Turtle code, and is likely a lost D3D device: a driver reset, sleep and
resume, or a display change. Two follow-ups:

1. The launcher passes `-XX:ErrorFile=$USERPROFILE/...` unexpanded, so crash files land in whatever
   folder the app was started from. This one was in the repository root. This is the same launcher
   line as audit rank 9 (desktop JVM boots twice).
2. Watch for a repeat. If it recurs, try `-Dskiko.renderApi=OPENGL` as a launcher option on Windows,
   and check the Compose and Skiko release notes for D3D device-lost handling before the next upstream
   merge.

## Order to production

Only the owner can unblock these three (from the audit's decisions):

1. **Release secrets.** Add `TURTLE_SYNC_TOKEN` and commit `turtle/release/signing-cert.sha256`
   from the offline key. Without them there is no upstream sync and no v0.1.0.
2. **The hook budget.** None remain (93 of 93 since the owner's raise of 5 Dec for first run's
   privacy link, #80 and #81. Before that, 90 of 90: the 5 Dec upstream merge gave back three, two went
   to the Android app's own theme the same day, and the last one to the owner's Ko-fi line in
   `.github/FUNDING.yml`; before the merge the last 2 had gone to the iOS mini player and radio
   ranking). The next hook needs a raise or a line given back. The iOS app
   itself cost 0, by building from a changed copy of upstream's Xcode
   project. Linux and Android Auto still need lines. The audit's
   recommendation is to move code into owned overlays first, then raise the cap to about 125 for
   platform reach and trust only.
3. **Signing spend.** An Apple Developer ID for notarised macOS builds, and Azure Trusted Signing or
   an OV certificate for Windows.

Engineering, in order, with 0 hook lines unless stated:

1. Finish the phone check (see "Not checked" above).
2. Commit it in reviewable slices, one per feature, and run Turtle verify.
3. Tag v0.1.0 for Android and Windows once the secrets exist: a signed APK and zip, then IzzyOnDroid
   and Obtainium.
4. ~~Merge upstream~~ Done on 5 Dec (940 commits; see "Upstream merged"). Not pushed until the owner
   says so.
5. A Macrobenchmark cold-start test in CI. Cold start is 372 ms with a compiled profile and 480 ms
   without; the target is 300 ms, and the Shell rules alone will not get there.
6. The one-tap lyrics translation and romanisation chip.
7. Translation pipeline (Weblate) for Shell's strings.
8. The iOS port, then macOS, Linux and the Windows installer, as the budget allows.
