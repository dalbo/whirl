# Manual device checklist

Run on a real phone before tagging a release (PLAN.md §8). Debug builds install beside the release app as `au.howesthat.whirl.debug`. Note the build, the phone and its Android version, and the network (Wi-Fi or mobile data) with the result.

## v1.11 (new posts in notifications, docs/plans/notification-posts.md; find; review fixes, docs/reviews/2026-11-30-since-v1.7.md)
Pixel 9 Pro XL, Android 17, debug builds of main as the PRs merged (2026-11-30).
- [x] Compose 1.13: Watched, Forums, News, Drafts, the find bar and the page picker against screenshots of the old
  build. Rows within a dp or two; the find bar identical once it had its pill back; the page picker goes to page 25.
- [x] Find on page, both readers: "Last line" steps #17 → #34 → #37 with "Post 1 of 4"…; "three deep" (bottom half of
  #37) lands mid-screen. With the keyboard up the bar stays on screen and Next steps.
- [x] The poster's name: taps above and below it open the profile; further along the line under it, nothing.
- [x] Show new posts on, one per thread: a new reply arrived as a conversation (MessagingStyle) with the poster's name.
- [x] No re-post while the app is open or on a cold start; Show new posts turned off drops the posts; "+N earlier
  posts" in the sub text; the New posts marker; the archive filled from thread pages (GTA VI #6236–#6310).
- [ ] Lock screen, with the debug app's notifications set to hide sensitive content: the thread and its count only.
- [ ] Tap a notification with posts in flight mode: the thread opens from the cache.
- [x] Settings moved to `settings_v2`: `adb shell bmgr backupnow au.howesthat.whirl.debug`, uninstall, install (Auto
  Backup restores): theme, favourites, mutes and the key come back, and no setup screen. Then the same over a v1.10.3
  build, installed first and set up, to check the move from the old file.
  2026-12-01, Google's transport, the release PR's build: the four DataStore files came back byte for byte (sha256,
  key never printed) before the first start, and the first start left them as they were; Forums in Dark with both
  favourites, signed in as whirl-app, Watched loading. Then v1.10.3 (built from its tag) installed fresh with its
  data cleared, set up on the test account (Light, Laptops starred, checks every 30 minutes), and v1.11.0 installed
  over it: `settings_v2` held `theme`, `notify_interval`, `watched_notify` and `moved_from_legacy_settings`, the old
  `settings.preferences_pb` was 0 bytes, the key stayed in the account file; the screen was Light, Laptops starred,
  30 min chosen. Backed up and restored from there: byte for byte again, then "Allow notifications?" (Android does
  not restore the permission), as v1.9.
- [ ] Upgrade over v1.10.3 (built from its tag) with a notification showing: it is posted again once, silently, and
  never after.
- [ ] The scroll reader's "N newer posts are not in the archive yet" row, on a thread whose archive is more than 4
  pages behind (unit-tested only).
- [ ] TalkBack on the find bar (no "suggestions available") and on a conversation notification.

## v1.10 (post writer, docs/plans/post-writer.md; export and import, docs/plans/settings-backup.md Part 2)
Pixel 9 Pro XL, Android 17, Wi-Fi, debug builds of the PRs as they merged (2026-11-19 and 2026-11-20).
- [x] Upgrade straight from v1.8 (skipping v1.9): two favourite forums starred in v1.8 are still starred, and the
  database no longer has `favourite_forums`.
  2026-11-20: v1.8.0 built from its tag, set up on the test account, Desktops and Networking starred, then the current
  build installed over it: no setup screen, both favourites kept; `whirl.db` copied out with `run-as` is
  `user_version` 9, with `drafts` and without `favourite_forums`.
- [x] Settings › Backup › Export settings: the picker suggests `whirl-settings-<date>.json`; "Settings exported"; the
  file holds every setting, favourites and mutes, and no key, user id or name.
  2026-11-19: 29 settings, 2 favourites, 2 mutes; checked against the test key without printing it.
- [x] Import settings: the dialog lists what changes; nothing changes before Apply; Apply changes it and says
  "Settings imported". 2026-11-19: "General › Theme: Light → Dark". 2026-11-20, onto a fresh install: seven settings
  and "Muted threads: 2 added", then the notification prompt after a restore.
- [x] An unrelated JSON file says "This isn't a Whirl settings file." (2026-11-19.)
- [x] Import a file whose notification interval differs: the check's alarm moves. 2026-11-20: "Every 15 minutes →
  Every 30 minutes" moved the next check from +11 to +25 minutes; and back.
- [x] Quote three posts (one quoting someone else, one a list), add bold and a link, Preview, Copy and reply.
  2026-11-20: the inner quote left out, `d@llin` and `- item` lines written plainly, the preview as on the site; Copy
  and reply copied (Android's clipboard preview) and opened the reply page in Firefox. Not pasted or posted.
- [x] Process death in the writer (`am kill` in the background): the draft and the back stack come back. (2026-11-20.)
- [x] Back from the reply page: "Posted your reply? You can delete this draft." with Delete draft, which deletes it and
  closes the writer. (2026-11-20, after 8 and 15 seconds away.)
- [x] Formatting bar: icons; bullets → numbers → in a level gives `* `, `# `, `## `; no gap above the keyboard after
  Link → Cancel; swipe between Write and Preview, the keyboard hidden on Preview. (2026-11-20.)
- [x] The preview matches the site, odd cases included: Dallin's edge-case post (2026-11-25, reply 76935755) is a test,
  `WhirlCodeTest`.
- [ ] TalkBack: the Export and Import rows, the import dialog, the formatting bar, Drafts' Delete action.
- [ ] 200 % font and landscape in the writer.
- [ ] Two panes (tablet or emulator): quote from the thread while the writer is open beside it; nothing is lost.

## v1.9 (settings backup; docs/plans/settings-backup.md)
Upgrade over v1.8 first (install the v1.8 release, set a theme, star two forums, then install the new build): the key,
theme and favourites carry over.
2026-11-11, on the debug app (v1.8.0 built from the tag, set up on the test account, Dark, two favourites, then this
build over it): passed; the key and account moved to the account file and the favourites to the library file, no
setup, and the notification prompt showed (a fresh install had no permission). Then, on the debug app:
- [ ] `adb shell bmgr enabled` is true; `adb shell bmgr backupnow au.howesthat.whirl.debug` succeeds.
- [ ] `adb shell dumpsys backup` (or the transport's file list) shows the three `datastore/*.preferences_pb` files and no `whirl.db`.
- [ ] Uninstall, reinstall (`adb install`; Auto Backup restores on install): no setup screen; theme, palette and favourite forums back; the watched list fetches again.
- [x] After the restore, the check alarm is set (`adb shell dumpsys alarm | grep whirl`) and the first check alerts unread watched threads as after a fresh setup.
  2026-11-11 (Pixel 9 Pro XL, Android 17, test account): armed (`dumpsys alarm`), fired about 20:03 and alerted the one unmuted unread thread; the first check after the 2026-11-09 restore was not watched.
- [x] Settings › Backup says what is backed up; with the screen lock removed (only on a spare phone or emulator), it says nothing is backed up.
  2026-11-11: the screen-lock case only (no spare phone). It now names muted threads too; they are in the library store.
- [ ] An API 27 emulator: settings and favourites restore, setup asks for the key with the restored settings shown.
- [x] Notification permission after a restore (watched-thread alerts on): revoke it first if Android restored it
  (`adb shell pm revoke au.howesthat.whirl.debug android.permission.POST_NOTIFICATIONS`, and note whether it came back
  by itself). On start, "Allow notifications?" shows once: Allow grants it; Not now (or tapping outside) and a restart
  do not show it again; Settings › Notifications still offers "Notifications are blocked".
  2026-11-11, Pixel 9 Pro XL, Android 17, Wi-Fi: the permission was not granted after the earlier restore (Android did
  not restore it); the prompt, Allow, Not now and the restart all as above. The "blocked" line not rechecked.
- [x] Key rejected: `tools/phone/break-key.sh`, open Whirl, refresh Watched. The red banner "Whirlpool did not accept
  your API key" sits under the status bar (icons readable) and stays over every screen; nothing signs out. "Enter a
  new key" opens the key step over the app: Cancel and back return to the same screen; the real key passes, the
  banner goes, an open list showing the key error fetches again by itself, and settings, favourites and mutes are as
  before (a key for another account clears the cached lists, as signing in always has). Then the same in landscape.
  2026-11-11, same phone: all of it, landscape too; Watched and Forums fetched again by themselves.
- [ ] Key field: the password manager offers to save the key after Log in (2026-11-11: Bitwarden offered), and offers to fill it in the key step
  (setup on a fresh install, or "Enter a new key").
- [x] Mute: a watched thread's row menu and thread menu offer Don't notify; the row shows a crossed-out bell; the next
  check leaves it out of the notification (summary and per thread); a per-thread notification's Don't notify removes
  it at once; Notify again brings it back on its next reply; unwatching it and refreshing Watched › All forgets the mute.
  2026-11-11: the check left out two muted unread threads (summary and per thread); the notification's Don't notify cleared both notifications and muted the thread; row menu Notify again and Don't notify with the bell. The thread menu's Don't notify too. Not run: Notify again on the next reply, unwatch forgets the mute.
- [x] Data Saver on (Whirl not unrestricted), or Whirl's own Background data off: Settings › Notifications shows "Checks wait for Wi-Fi"; tapping it
  opens Whirl's data usage setting; allowing unrestricted data and coming back hides the note.

## v1.8 (archive reader)
  2026-11-11: the debug app had background data off already; the note showed, opened Whirl's data usage page, and went once background data was allowed (put back after).
- [ ] Settings › Threads › Read threads as one scroll: a watched thread opens at its first unread post (also when that post was hidden); a long thread opens at its newest posts; ⋮ › Read in pages / Read as one scroll keeps the post at the top.
- [ ] Load earlier posts keeps your place; the bar shows "Archive page N of M" with its dates; a gap divider where a post was hidden.
- [ ] Posts by OP / moderators / reps / a poster (from pages too): results from the loaded posts, Search earlier pages with progress and Stop, Show all posts returns to the post. Reps show their company.
- [ ] Reopen a thread read before: posts show at once; a few new posts appear below without moving you.
- [ ] Drag the scroll bar on an 800-post page and a 20-post page: smooth, the bubble shows the post number, a fast drag does not freeze; the Back gesture still works away from the thumb.
- [ ] TalkBack through Load earlier and the filter header; rotate and kill the process (`adb shell am kill`) mid-thread: it reopens at the same post; offline, a cached thread opens with "Offline: showing saved posts".

## v1.0 (polish)
**TalkBack** (Settings → Accessibility → TalkBack; or hold both volume keys if the shortcut is on)
- [ ] Watched, a forum and a thread: every button is read with a name (menu, back, search, refresh, more options, previous/next part).
- [ ] On a thread row, a forum and a post, swipe up then right (or three-finger tap) → Actions lists the long-press menu entries, and choosing one works.
- [ ] Section headers (forum names in Watched/Popular, sections in Forums, days in News, Settings sections) are read as headings; swiping up/down with "Headings" navigation jumps between them.
- [ ] A watched row with unread posts reads "N unread posts".
- [ ] Swiping to the next page of a forum or thread announces "Page N of M"; the Go to page slider reads "Page N of M" as it moves.

**Large text and display size** (Settings → Display → Font size at maximum, Display size at maximum)
- [ ] Watched, Forums, a forum with groups, a thread with a moderator note and parts, News, Settings and About: no text cut off or overlapping; names in post headers stay readable.
- [ ] A watched-thread notification at maximum font size still shows the title and the buttons.

**Colours**
- [ ] Settings → Use wallpaper colours off: Whirl's blue scheme; on: the wallpaper's. Quotes stay blue/brown and readable in light and dark either way.

**Landscape**
- [ ] Rotate on Watched, a forum, a thread, Settings: nothing cut off; the thread's posts sit in a centred column; the back arrow lines up with other screens; swipe pages and pull to refresh still work; rotating keeps the page you were on.

## v0.2 (actions and notifications)
**Watch actions** (use a thread you are happy to watch, e.g. `3pxj858k`)
- [ ] Long-press a thread in a forum: Watch → "Thread watched · Undo"; Undo, then pull to refresh Watched (All): not there. Watch again and let the snackbar go: it appears in Watched (All).
- [ ] Watched: long-press → Unwatch → Undo puts the row back in place; Unwatch without Undo removes it for good (refresh after 15 s).
- [ ] Watched (Unread): Mark as read moves the thread out of Unread; with "back to list after marking read", Mark as read in the thread view returns to Watched.
- [ ] "Mark as read when opened": opening an unread thread from Watched marks it read.
- [ ] Offline (`cmd connectivity set-package-networking-enabled false <pkg>`): an action rolls back with "Could not …".

**Notifications**
- [ ] Settings → turn alerts on: Android asks for permission; refusing leaves them off; "blocked" line asks again or opens the system settings.
- [ ] With unread watched threads, a check posts one notification (title, "N new replies in M threads" or the thread's title, inbox lines, Mark read / Unwatch). Tapping opens Watched.
- [ ] The same replies do not alert again; a new reply does. Nothing unread cancels it.
- [ ] Mark read / Unwatch buttons remove the notification and update Watched.
- [ ] Dozing (v1.7.1): app in the background, screen off, `adb shell dumpsys deviceidle force-idle deep`; the alarm still starts a check about one interval after the last (`dumpsys batterystats --history | grep WatchedCheckWorker` shows an expedited `*job*e/` run while `device_idle=full`), and only one check runs. `dumpsys deviceidle unforce` afterwards. After a reboot the fallback's first run sets the alarm again.
- [ ] Changing the interval keeps one scheduled job and one alarm (`dumpsys jobscheduler | grep WatchedCheckWorker`, `dumpsys alarm | grep CHECK_WATCHED`).

**Other**
- [ ] Forum overflow → New thread in browser opens the new-thread form (logged in to Whirlpool in the browser).
- [ ] "Dark at night": set Night starts (Settings → Theme) a minute or two from now; the theme switches while the app is open. The times show in the phone's 12/24-hour format.

## v0.1 (read-only parity)
**Start**
- [ ] Fresh install: setup wizard → API key → "Logged in as NAME (#ID)" → theme → lands on the start screen chosen in Settings (default Forums).
- [ ] Drawer shows Industry news, Recent, Latest activity, Watched, Popular, Forums, Settings, About; About links open in the browser.
- [ ] Change the start screen in Settings, relaunch: the app opens there.

**Lists**
- [ ] Forums: sections load; long-press adds/removes a favourite (Favourites section at the top); a private forum (Feedback, Private Messages) opens in the browser.
- [ ] Forum (e.g. Choosing an ISP): swipe between pages; "Page N of M" picker jumps; group picker on a forum with groups (Desktops, forum 7); sticky/closed/moved/deleted rows look right; search icon searches within the forum.
- [ ] Watched: Unread and All tabs; "N unread" in the title; unread counts.
- [ ] Recent (may be empty), Latest activity, Popular (forum sections) load; tapping a section header opens the forum.
- [ ] Long-press a thread row: jump to last post, open in browser, go to forum.
- [ ] Pull to refresh everywhere; "Updated N ago" shows.

**Thread view**
- [ ] Opens at page 1 from a forum; at the last read post from Watched; at the last page from Recent (unless set to the top).
- [ ] Swipe pages; first/last/go-to page; last page of a very long thread.
- [ ] Quotes: tap an attribution for a post on the same page (scrolls) and on an earlier page (moves there via the reply locator).
- [ ] Links in posts: thread, forum, user, whrl.pl open in the app; other links in the browser; spoilers reveal on tap.
- [ ] Moderator note (thread `9nznpky9`, last page) and parts links (sticky `3mnkq4v9`); hidden posts show the reason.
- [ ] Filters: my posts, moderators, reps; long-press a post → that user's posts, user info, reply in browser.
- [ ] Post text size setting changes the text.
- [ ] Airplane mode: a page opened before still shows, with "Updated N ago"; a new page shows the error with Retry and Open in browser.

**Other**
- [ ] Industry news grouped by day; an article opens in the browser.
- [ ] Search from Forums (site-wide); Next/Previous on a common term.
- [ ] User profile from a post.
- [ ] Deep links: enable under App info → Open by default, then open `https://forums.whirlpool.net.au/thread/3pxj858k` from another app; `adb shell am start -a android.intent.action.VIEW -d <url>` works too.
- [ ] Dark theme and light theme.
- [ ] Repeat a few list and thread loads on mobile data (Cloudflare).
