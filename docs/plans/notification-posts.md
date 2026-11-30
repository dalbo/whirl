# Plan: new posts in watched-thread notifications

Status: **built** (2026-11-30: setting #190, posts #191, quiet in the app #189), for v1.11. Device checks in progress.

## Why
A watched-thread notification today says "3 unread posts" in a thread. Messaging apps show the messages themselves,
and a long-press or an expand reads them without opening the app. Whirl already knows which threads have new replies
and where you last read; it can fetch the newest page of each and show the new posts in the notification.

## What the user sees
- **Settings › Notifications › "Show new posts in notifications"**, off by default (see "The setting").
- **One notification per thread** (`NotifyStyle.PER_THREAD`): Android's messaging style. Title is the thread, each new
  post is a message: the poster's name, then the start of what they wrote (about 300 characters, Android trims the
  rest when collapsed). Oldest first, the newest few (see Limits). Expanded, it reads like a chat.
- **One notification for all** (`NotifyStyle.SUMMARY`): the inbox lines become "Thread — Poster: start of the post",
  one line per thread, for the newest post in each (six lines as now, then "+N more").
- **What the post text is**: `PostBody.plainText()` (v1.10.3) without quotes or attributions, so a reply shows its
  own words: a post that is only a quote shows "(quote)"; a spoiler shows as "(spoiler)", never its text.
- **Lock screen**: Android decides, as for messaging apps. The notification is private and carries a public version
  (`setPublicVersion`: the thread name and "N unread posts"). Android shows that version only when the lock screen is
  set to hide sensitive content, for all apps or for Whirl alone (its notification settings); with "Show all
  notification content", Android's default on Pixels, the posts show on the lock screen too. Seen on the phone
  2026-11-30 (`lock_screen_allow_private_notifications=1` showed the posts; Dallin then set the debug app to hide them).
- **Actions**: unchanged: Mark read, Unwatch and Don't notify. No quote or reply action (Dallin, 2026-11-30): Whirl
  cannot post, and the messaging style's inline reply is not offered.
- **Tapping** opens the thread at the first unread post as today, and opens it from the cache straight away, since the
  check stored the page it fetched.

With the setting off, or when a fetch fails, the notification is exactly today's.

## The setting
Off for now, with room to turn it on for everyone later without overriding anyone who chose.

Settings store only what differs from the default ("so a default changed in a later version reaches everyone who never
changed that setting", `writeSettings`). A plain boolean would lose an explicit "off" while the default is off, and a
later default of on would switch that person on. So the setting has three values:

```kotlin
enum class NotifyPosts { DEFAULT, ON, OFF }   // Settings.notifyPosts, stored as "notify_posts"
const val NOTIFY_POSTS_DEFAULT = false        // what DEFAULT means in this version
val Settings.showPostsInNotifications get() = when (notifyPosts) { DEFAULT -> NOTIFY_POSTS_DEFAULT; ON -> true; OFF -> false }
```

- `DEFAULT` is not stored (it equals `Settings()`), so everyone starts there and follows `NOTIFY_POSTS_DEFAULT`.
- The switch shows the resolved value; turning it on stores `ON`, turning it off stores `OFF`. Either is kept from
  then on, so changing `NOTIFY_POSTS_DEFAULT` to `true` later reaches only people who never touched it.
- Export and import carry it like any other enum (`SETTING_FIELDS`); a file from before it has no key, which import
  leaves alone. `DEFAULT` in a file is applied as `DEFAULT`.
- If this pattern is wanted again, `NotifyPosts` can become a general `Choice { DEFAULT, ON, OFF }`; not needed for one.

## How it works
In `WatchedNotifier.check()`, after `planAlert` and only when the setting is on:

1. For each thread in `plan.newIds` (the ones about to alert), in the order shown, up to **5 threads**:
   `ThreadPageRepository.load(id, LAST_PAGE, forumId)`. That is one page request, the same as opening the thread at
   its last page, and stores the page in the cache. A page fresh in the cache (`MaxAge.THREAD_PAGE`) is not fetched
   again.
2. Take the posts after `lastReadPost` on that page, newest last; the API's `unreadCount` says how many there are in
   all. Posts by me are left out when "ignore my own replies" is on, as the thread itself is.
3. Render: messaging style for per-thread, the new inbox lines for the summary. A thread whose fetch failed, or whose
   page has none of its unread posts (the thread moved on since the API call), renders as today.

Each fetch is guarded (`runCatching` per thread, a time limit for the whole step of about 20 s), so a slow or failing
page never delays or loses the alert: the check posts what it has. The check's own result and the check history are
unchanged; the history line gains "posts: 3 of 4 threads" so a failure is visible.

`sync()` (in-app changes between checks) never fetches: it reuses what the last check showed for threads still
showing, from a small in-memory map, or falls back to today's text.

### Limits
- **5 threads** per check get posts; the rest show as today. Most checks alert for one or two.
- **The newest 5 posts** per thread; with more unread, the summary text says "+N earlier".
- **One page** per thread: the last. If the unread posts start on an earlier page, only the ones on the last page show
  (with "+N earlier"); fetching more pages for a notification is not worth the traffic.
- Only on a check that alerts: no fetch for a thread already notified for that reply.

## Traffic and Whirlpool
Today the background check makes one API call (`get=watched`, which the API terms cover). This adds up to five page
requests per alerting check, from the phone, to the same pages the app opens in the foreground. At the 15-minute
minimum interval and a busy watched list, that could be 20 page loads an hour for one person, though usually far fewer.

- Off by default keeps it opt-in. Before turning the default on, ask Whirlpool's moderators (as `docs/plans/guest.md`
  proposes for public pages), and say so in the community post.
- Requests go through the existing client (same headers, cookies and Cloudflare handling); 429 or maintenance from the
  site stops the step for this check (`WhirlpoolError`), and the next check tries again.

## Martin's report first
**Done another way (2026-11-30):** while the app is in the foreground, a check posts silently and a sync only takes
away (a summary whose list would change goes; a read thread's own notification goes), never re-posts. Whatever the
cause on his phone, opening Watched can no longer post. The rest of this section is the original note.

Martin (Whirl thread, reply 76937234) sees a notification when he opens Watched after reading a thread. This plan
rewrites the same rendering code, so step 1 is to understand it (his phone, style and Check history; a reproduction
here with a showing notification and a read in the app), and fix it if it is ours: likely `setSilent`'s group trick on
an update, or a re-post racing a cancel (`render` reads `activeNotifications` right after `cancelAll`).

## Steps (PRs)
1. **Martin's notification**, once understood. Its own PR, possibly a 1.10.x patch.
2. **The setting**: `NotifyPosts`, `SETTING_FIELDS`, Settings › Notifications switch, export/import, tests
   (`SettingsRepositoryTest`: an explicit OFF survives a default of true; DEFAULT is not stored).
3. **Fetch and text**: the fetch step in `check()` with its limits and time limit; `PostBody.notificationText()` (plain
   text without quotes, spoilers as "(spoiler)", trimmed); tests with fixture pages (a thread with 3 unread on its last
   page; unread starting on an earlier page; a failure).
4. **Render**: messaging style (per-thread) and the new inbox lines (summary), the public version for the lock screen,
   `sync()` reuse. Robolectric tests on the built notifications (`ShadowNotificationManager`): messages, names, order,
   "+N earlier", public version, fallback.
5. **Device checks** (`docs/device-checklist.md` v1.11): watch a busy thread with the test account, wait for an alert
   in each style; expand it; the lock screen hides posts when set to hide sensitive content (and shows them when not); tap opens from cache in flight mode; turn the setting off and on;
   a failing fetch (flight mode after the API call is hard: use a thread whose page is private) still alerts.

## Not in this
- A quote or reply action (Dallin: not needed).
- Conversation shortcuts (Android's Conversations section and bubbles need a shortcut per thread): possible later.
- Avatars: Whirlpool has none; the messaging style shows initials.
