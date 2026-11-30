# Handoff: working on Whirl

Whirl is an Android client for the Whirlpool forums, a Kotlin/Compose rewrite of Whirldroid. Read this file, then
`PLAN.md` (what Whirlpool does and what the app is for), then the current plan in `docs/plans/`. How each phase was
built and what it decided is in `docs/history.md`; read it when a "why" is not answered here.

## Where things are
| Path | What it is |
|---|---|
| `PLAN.md` | Target features (from Whirldroid 2.14.12), verified Whirlpool behaviour, architecture, decisions (§5) |
| `docs/plans/` | The plans since v1.3 (`v1.3.md` also covers v1.4; v1.5 had none) |
| `docs/history.md` | How each phase and release was built and what it decided, up to v1.9.0 |
| `fixtures/api/`, `fixtures/html/` | Real API responses and **raw** pages (no key inside); `fixtures/README.md` |
| `tools/capture/` | Headed Playwright captures, the only way past Cloudflare from this machine |
| `docs/device-checklist.md` | The phone pass before each release |
| `docs/play-console.md`, `docs/fdroid/`, `docs/community.md`, `site/` | Google Play steps and answers; F-Droid metadata; Whirlpool post drafts; GitHub Pages |
| `fastlane/metadata/android/en-AU/`, `en-US/` | Store listing; en-US is a copy of en-AU (CI diffs them) |
| `docs/styles.md`, `core/ui/src/main/assets/layouts/`, `palettes/` | Settings › Layout and Colours (`StylesTest` checks contrast) |
| `app/version.properties` | The version; bumped in each release PR, checked against the tag, read by F-Droid |

## Hard rules
1. **Thread IDs are strings** (`3rvvvlwj`). Parsing them as integers is a bug.
2. **Parse the raw fixtures** (`fixtures/html/*.html`), never `fixtures/html/rendered/` (after JavaScript ran). The live
   site serves `span.pages[data-pages]` and inline `var thread_pages = N;`, which JavaScript rewrites.
3. **Whims are gone.** "Private Messages" is forum 1 and opens in the browser.
4. **Skip `#watchbar`** (a hidden `.notebar.marker` in `#replylist`). Moderator notes are `#top_notebar_public`;
   multi-part links `.notebar.parts`.
5. **API quirks:** dates `yyyy-MM-dd'T'HH:mm:ssxx` (`+1000`, no colon); titles HTML-escaped; `WATCHED.UNREAD` is an
   int, `THREADS.UNREAD` a boolean; always pass `watchedmode`.
6. **This machine cannot reach Whirlpool** (Cloudflare blocks curl, desktop OkHttp and headless browsers). Captures go
   through `tools/capture/` (headed Playwright); live checks run on Dallin's phone. Unit tests never touch the network.
7. **The API key** is in `~/.config/whirldroid/apikey` (mode 600), and the test account's (`whirl-app`, the one the
   phone's debug app uses) in `~/.config/whirldroid/testapikey`: read them in scripts, never print, log or commit them.
   Same for `~/.config/whirldroid/release.jks` and `release-signing.env`.
8. **Releases come only from the tag-driven workflow** (`release.yml`; PLAN.md §6). Never publish a local build. A
   release PR bumps `app/version.properties`, adds `## vX.Y.Z` to CHANGELOG.md and
   `fastlane/metadata/android/en-AU/changelogs/<versionCode>.txt` (≤500 characters), copied to `en-US`. Ask Dallin
   before tagging. `v0.*` tags are GitHub pre-releases, `v1.*` "Latest". A tag reaches Play's alpha track;
   `promote.yml` (run on main, by hand) moves it to production (`docs/play-console.md` §8). Ask Dallin before promoting.
9. **`main` is protected:** branch, PR, green CI on an up-to-date branch, squash merge. Merge only when Dallin says so
   in the session. Tags are pushed from a commit on `main`.
10. **No Whirlpool web session in the app** (no login, cookies, posting or site AJAX) until Whirlpool's moderators
    approve in writing; posting, private forums and PMs open in the browser. **Whirl stays free**: the API terms
    forbid revenue.
11. **Ask Dallin** before changing a decision in PLAN.md §5 (package `au.howesthat.whirl`, MIT licence, the name
    "Whirl") or anything else already decided there.
12. **`reference/`** (git-ignored: Whirldroid 1.8.12 source, 2.14.12 decompiled) has an unknown licence: read it for
    behaviour, never copy from it.

## Commands
- Full check, as CI runs it: `./gradlew :app:lintDebug test assembleDebug` (CI runs the three as parallel jobs, and a
  PR that changes only Markdown, `docs/` or `site/` skips them; the required check `build` sums them up) (2–12 minutes; a `:core:ui` change reruns
  every module's tests). The daemon is pinned to JDK 17 (`gradle/gradle-daemon-jvm.properties`; `~/.jdks`).
- Versions: `gradle/libs.versions.toml` (check Maven before adding a library). Conventions: `build-logic/convention`
  (`whirl.jvm.library`, `whirl.android.library` with one Robolectric SDK in `build-logic/robolectric/`,
  `whirl.android.compose`, `whirl.serialization`, `whirl.hilt`, `whirl.android.feature`). Kotlin warnings are errors.
- Captures: `tools/capture/` (`npm run public`, `npm run actions`; see its README). Store graphics:
  `tools/store-graphics/make_icon.py` is the icon's single source.

## Modules
| Module | What it holds |
|---|---|
| `:core:model` | `ThreadId`, `WhirlpoolError`, list/thread/post models, `PostBody`, `TextQuery`, `WatchAction`, `WhirlpoolSite` |
| `:core:scraper` | Pure JVM parsers for the raw pages (`ThreadListParser`, `ThreadPageParser`, `PostBodyParser`, `UserProfileParser`, `WhirlpoolTime`). `ArchivePageParser` (v1.8: `/archive/` pages, parts, exact page mapping). `SearchResultsParser` and `ForumIndexParser` are kept for later |
| `:core:whirlcode` | Pure JVM, for the post writer (`docs/plans/post-writer.md`): `WhirlCode.toHtml` (WhirlCode to the site's HTML, for the preview; tested against the test post and the wiki through `PostBodyParser`), `WhirlCode.fromBody` (a parsed post back to WhirlCode; round-trips 2,586 of the 2,591 fixture posts, the rest listed in `FromBodyTest`), `Quote.of` |
| `:core:network` | `WhirlpoolApi`, `WhirlpoolWeb`, `WhirlpoolUrls`; main-safe (bodies read on IO), Cloudflare detection, retries |
| `:core:database` | Room **v9** (v9: the post writer's `drafts`), schemas in `core/database/schemas/`; hand-written migrations in `MIGRATIONS` |
| `:core:data` | Repositories, `SettingsRepository` (DataStore), `Refresher`, `WatchedRepository` + `WatchQueue`, dispatchers |
| `:core:ui` | Theme, styles, `PostBodyView`, find bar, `ListScreenState`, `ListPaneRoute` |
| `:core:notifications` | Watched-thread check (`CheckAlarm` during Doze, WorkManager fallback), `WatchedNotifier`, notification buttons |
| `:feature:*` | `setup`, `settings`, `threadlist` (all thread lists, search), `forums`, `thread`, `news`, `user`, `writer` (the post writer, v1.10); each owns its routes |
| `:app` | Hilt, `MainActivity` (setup until `setupDone`), Navigation 3 (`TopLevelBackStack`, `WhirlApp`), snackbars |

## Notes for the code
- **Routes** are `NavKey`s and must be listed in `RouteSerializers` (`app/navigation/Routes.kt`). Thread lists
  implement `ListPaneRoute` to sit beside a thread in two panes, which need the setting and a window of at least
  600 × 480 dp, wider than tall with "Only in landscape" (`windowDirective` in `WhirlApp.kt`).
- **Dispatchers** are injected (`@IoDispatcher`, `@DefaultDispatcher`). Parsers run in `parseOrDrift` (off Main;
  unexpected exceptions become `WhirlpoolError.Drift`).
- **Room:** a new version needs a migration and a `MigrationTest` case; build once so the schema JSON exists before
  the test can see it.
- **Settings:** one table (`SETTING_FIELDS`, `SettingsRepository.kt`); only values that differ from the default are
  stored. A new setting is a field in `Settings` and a row in the table (a test checks they match). The API key, the
  account and `setup_done` live in a separate `account` DataStore (v1.9), so the settings file holds nothing secret
  and can be backed up (`docs/plans/settings-backup.md`); never put anything secret in the settings store.
- **Watched threads and account switches** (v1.7, docs/plans/v1.7.md §11.2):
  - `WatchedRepository` has the lists; `WatchQueue` makes, stores, sends and undoes actions; `WatchedStore` holds
    what both share. Lock order: `sending`, then `mutex`, then the database transaction; every section under
    `mutex` is one transaction.
  - `WatchQueue.switchAccount(change, clear)` is the only way to sign out or switch accounts: it stops the sender
    after the row it is sending, forgets the queue (waiting actions end as `SendResult.Dropped`), runs `change`, then
    bumps `AccountGeneration` and clears the account's data in one transaction.
  - Any new account-scoped fetch stores through `AccountGeneration.fetchAndStore`, so an answer from before a switch
    is dropped and fetched once more for the new account.
  - On a failed send only membership of the lists (and Mark as read's read position) goes back, then both lists are
    refetched unless it was a network, Cloudflare or rate-limit failure. Undo restores the whole snapshot.
    `deleteOrphans()` keeps threads a queued action names. The backstop worker's chain is at most two runs long.
  - Private-forum lists (`ForumThreadsRepository`) are not account-guarded: deferred to v1.8.
- **Tests** (Robolectric for Room, DataStore and Compose): clear view models and join their jobs before
  `Dispatchers.resetMain()`; `advanceUntilIdle` skips `backgroundScope`; never open two DataStores on one file. A bug
  fix's test is shown failing with the fix reverted (PR descriptions of #112–#114 show the form).

## The phone
Dallin's Pixel 9 Pro XL (Android 17) over the Windows adb
(`/mnt/c/Users/dalli/AppData/Local/Android/Sdk/platform-tools/adb.exe`, APK paths through `wslpath -w`); wireless
debugging reconnects by its mDNS name once paired. Debug builds install as `au.howesthat.whirl.debug`. Offline without
dropping adb: `cmd connectivity set-chain3-enabled true` and
`set-package-networking-enabled false au.howesthat.whirl.debug` (turn both back). The phone locks often: ask Dallin to
unlock it rather than changing its settings. It stays one pane in landscape (448 dp tall); two panes are checked in
unit tests. Per-release checks: `docs/device-checklist.md`. `tools/phone/` taps by label, picks from long-press menus
and lists the debug app's stored key names (never values); its tap scripts refuse when Whirl is not in front (calls
and chat bubbles pop up).

## Open ideas
- **v1.8: the archive reader** (released 2026-11-09; `docs/plans/v1.8.md`, history in `docs/history.md`): still to
  check on the phone are §7's TalkBack, process-death and offline items. Follow-ups: a moderator view of whole-thread
  search (the note in `docs/play-console.md` mentions it), "tap a filtered post to see it in context".
- **v1.9: settings backup** (released 2026-11-11; `docs/plans/settings-backup.md`, history in `docs/history.md`).
  Not checked: the API 27 emulator, password-manager fill.
- **v1.10: post writer, and settings export and import** (release PR 2026-11-25; plans `docs/plans/post-writer.md`,
  `docs/plans/settings-backup.md` Part 2; history in `docs/history.md`). Not checked on the phone: TalkBack, 200 % font,
  landscape, two panes (`docs/device-checklist.md` v1.10). Ideas from it: quoting a selection, styling as typed, a
  length counter once the reply box's limit is known, a new thread from the writer (plan §9).
- **Notifications with the posts** (idea, 2026-11-12): today a check makes one API call (`get=watched`) and never
  loads a thread page. Fetching the page with the first unread post would let a notification expand to the next
  unread post or the recent posters' names, let mute become a filter (only these users, only when OP or a moderator
  posts, ...), and make the thread open instantly and offline from the notification. What we know:
  - The site has no ETag or Last-Modified, ignores `If-Modified-Since` (200 every time, `cf-cache-status: DYNAMIC`;
    checked on a thread page 2026-11-12), and a page is about 90 KB before compression. The API is the change
    detector instead: fetch a page only when a watched thread's last post date moved, and only the page holding the
    new posts.
  - Page fetches go through the website (Cloudflare), unlike the API, and a background check cannot show a challenge;
    a failed fetch must fall back to today's notification.
  - Keep the behaviour the same on mobile data and Wi-Fi when it changes what you see or what alerts you (filters,
    expanded text); only cache-and-speed extras (more pages, offline copies) may wait for Wi-Fi. Data Saver and the
    background-data restriction already hold the whole check back.
  - Unknown: how many threads people watch and how often they alert, so the data cost per day.
- **Guest mode** (idea, `docs/plans/guest.md`): browse public pages with no API key. Ask the moderators first.
- Waiting on others: Whirlpool's moderators (gates the community posts, `docs/community.md`, and the F-Droid merge
  request, `docs/fdroid/`).
- **v1.11 so far**: Compose 1.13 (#185: BOM 2026.11.01, AGP 9.5.2, `compileSdk` 37.1 via `Sdk.COMPILE_MINOR`). The find
  bar's field is a `TextField` styled as the search pill (the new `SearchBarDefaults.InputField` needs a
  `SearchBarState` and tells TalkBack "suggestions available"); the page picker uses `SliderState`; `ListItem` takes
  its headline as `content`. Checked on the phone against screenshots of the old build; TalkBack on the find bar not yet.
- **Open**: Martin's report (Whirl thread, reply 76937234) of a notification on opening Watched. Sync after reading in
  the app only re-posts what is showing, silently; suspects are the silent re-post showing as new on some phones
  (NotificationCompat's silent group), or a check that fell due as the app opened. Waiting on his phone and settings.
- Housekeeping: targetSdk 37 before August 2027; Google developer verification (2027). Reproducibility is checked
  automatically after each release and on build-changing PRs (`docs/fdroid/README.md`).
- Small: the poster's name is a tap target under 48 dp; find scrolls to the post, not the match; linked images; an
  app widget.
- Unknowns:
  - `get=recent` when not empty: assumed to have the `THREADS` shape; the Recent screen must cope with it failing as
    `Drift`.
  - The markup of a deleted post and of a post with an image: when one is found, add its URL to
    `tools/capture/public.json` and run `npm run public` (the parser tolerates a `replyblock` without `.date`).
  - Where whrl.pl short links lead (none seen in a post; the app falls back to the browser).
  - Reply `?action=reply&t=` and edit `?action=edit&e=` are 2.14.12's URLs, never opened logged in (`reply&t=` exists).
    New thread `?action=newthread&f=` is verified (2026-10-21).
