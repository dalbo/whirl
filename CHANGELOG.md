# Changelog

Release notes for each tag are taken from the matching `## vX.Y.Z` section below by the release workflow.

## v1.11.0
New posts in your notifications, Find on page that finds the words, and fixes from a full code review.
- New, and off unless you turn it on: Settings › Notifications › Show new posts in notifications. When a watched thread gets new replies, Whirl fetches its newest page and shows the posts in the notification: one per thread reads like a chat, with each poster's name and what they wrote (quotes left out, spoilers hidden); the single notification lists the newest poster in each thread. Tapping opens the thread straight away, even offline. Your lock screen shows the posts only if Android is set to show all notification content.
- Notifications stay quiet while Whirl is open: new replies arrive without sound or a pop-up, and reading a thread in the app only ever takes notifications away, never posts one again.
- Find on page: Next and Previous work again in the one-scroll reader, and count properly in pages. A match far down a long post is brought into view, not just the post's top. Find follows the reader's filter, and "Nothing on this page matches" no longer shows a placeholder.
- The one-scroll reader shows posts Whirlpool's archive has not caught up with yet, and says when the archive is too far behind.
- The poster's name is easier to tap.
- The keyboard no longer pushes the find bar off the screen.
- Writer: quotes of lists and tables are tidy, a pasted link no longer doubles its "https://", and the draft stays in step when it is open in two places.
- Backup: settings move to a new file, so an API key from before v1.9 can never be backed up without encryption.

## v1.10.3
Copy a post's text, and capitals in the post writer.
- A post's menu has Copy text, and Select text to copy just part of it. Quotes, lists and tables come out as readable text.
- The post writer now capitalises the start of each sentence and offers your keyboard's suggestions.

## v1.10.2
Swipe between Unread and All, and quotes that keep lists as quotes.
- In Watched threads, swipe sideways to move between Unread and All. Swiping right on Unread opens the menu.
- Quoting a post with a list, table or indented lines now quotes their text too, so they no longer read as your own list.

## v1.10.1
Copy and reply is easy to see in every colour style.
- In styles with a coloured top bar (Whirldroid and Whirlpool), the writer's Copy and reply and a thread's Draft button were drawn in nearly the same colour as the bar, and in Whirldroid's light colours they could not be seen at all. They now use the bar's own text colour, like the icons beside them.

## v1.10.0
Write your replies in Whirl, and keep your settings in a file.
- A post writer. Long-press a post and choose Quote to add it to your reply as "Name writes..." with their words (anything they were quoting is left out); quote as many posts as you like. Or choose Write a reply from a thread's ⋮ menu. Whirl never posts for you: Copy and reply copies your reply and opens Whirlpool's reply page, ready to paste, and when you come back Whirl offers to delete the draft.
- A formatting bar for bold, italic, links, forum and reply quotes, bulleted and numbered lists (nested too), spoilers and code, with the rest of Whirlcode under More, and undo and redo.
- Preview shows your reply as it will look on Whirlpool, tested against Whirlpool's own rendering, odd cases included. Swipe between Write and Preview; on a wide screen they sit side by side.
- Drafts save as you type, one per thread, and come back after the app is closed. Drafts in the menu lists them all, a Draft button shows in a thread that has one, and thread lists mark them with a pencil.
- Settings › Backup › Export settings saves your settings, favourite forums and muted threads to a file, and Import settings reads one back, showing what would change before anything does. Favourites and mutes are added, never removed. Your API key is never in the file, so it is safe to share.

## v1.9.0
Your settings come with you to a new phone, and mute for watched threads.
- Android's backup now keeps Whirl's settings, favourite forums and muted threads, and your API key. The key goes up only end-to-end encrypted with your screen lock, so on a new phone Whirl starts signed in, in your theme, with your favourites. Cached threads and posts are never backed up: a new phone fetches them again. Settings › Backup says what this phone backs up.
- Mute a watched thread: "Don't notify" in its menu, or on its notification. It stays in Watched, marked with a crossed-out bell, but never notifies. "Notify again" turns it back on.
- If Whirlpool stops accepting your API key, a banner says so, with "Enter a new key". Whirl never signs you out by itself, and your settings, favourites and mutes stay.
- After moving to a new phone, Whirl asks once for permission to show notifications, since Android does not carry it over.
- Password managers offer to save the API key, and to fill it in on another phone.
- Settings is split into pages: General, Notifications, Threads, Recent threads, Watched threads and Backup.
- Settings › Notifications says "Checks wait for Wi-Fi" when Data Saver, or Whirl's own background data setting, holds back the watched-thread check on mobile data.

## v1.8.0
Read a whole thread as one scroll, and filter it in the app.
- Settings › Threads › "Read threads as one scroll" opens threads from Whirlpool's archive as one list of up to 800 posts, instead of pages of 20. "Load earlier posts" and "Load later posts" bring in the 800 before or after. Any thread can switch from its ⋮ menu ("Read as one scroll" / "Read in pages") and keeps your place.
- Posts by me, by the OP, by moderators and by reps, and a post's "Posts by … in this thread", now filter in the app instead of opening the browser. They start with the posts loaded; "Search earlier pages" looks further back through the thread, about a page a second, with Stop.
- Find in the scroll view offers "Search earlier pages" too, to search the whole thread.
- The scroll bar can be dragged: while it shows, press it and drag to move through a long thread, with the post number beside it. Also in pages.
- Threads you have read before open at once from the saved copy while Whirl checks for new posts, and a few new posts are added without downloading the whole archive page again.
- Reps' posts show their company ("ISP Representative · Leaptel").

## v1.7.1
Watched-thread notifications on time, and lists that start at the top.
- Watched-thread notifications arrive close to the interval you chose, even while the phone sits idle. Android's Doze used to hold the check back for an hour or more, so a notification often turned up only when you picked the phone up or opened Whirl. The check is now started by an alarm Android lets through Doze, with the old schedule kept as a backup.
- Watched › All opens at the top again, instead of partway down where the Unread tab was.
- A new search, a search's next or previous page, another group of a forum, and another number of days in Recent all start at the top of the list.

## v1.7.0
Fixes and speed-ups, before the archive reader in v1.8.
- Watched threads with new posts open with the first unread post at the top of the screen, just under the "New posts" line, as asked for by a tester (it used to be a little further down). When the last post you read ended a page, the thread opens on the next page.
- Pages are fetched and read off the main thread, and each page of posts is read once, so the app stays smooth while a page loads.
- Forums stays on its page after Back from a thread, instead of going back to the first.
- Tapping a spoiler always reveals that spoiler.
- "Updated N ago" keeps counting while the screen is open.
- Pull to refresh on News and Forums works while they are still loading.
- Watched: a thread marked read no longer flickers back for a moment; signing out or switching accounts while a list is refreshing no longer shows the old account's list; and a watch action that fails to send no longer brings back an older copy of the list.
- Two settings changed at once no longer undo each other, and a tap straight after opening a screen uses your settings.

## v1.6.1
- Undo now lasts 5 seconds instead of 10. Settings › Watched threads › "Undo time" sets it to 3, 5, 7 or 10 seconds.

## v1.6.0
Asked for by testers in the Whirl thread.
- Find on page: a thread's ⋮ › "Find on page" (or Ctrl+F or `/` with a keyboard) highlights every word you type in the page's posts and their posters' names. The arrows step through the matching posts ("Post 2 of 7"). Spoilers are not searched, so a highlight never gives one away.
- Watched: ⋮ › "Mark all as read" marks every unread thread read at once, with Undo. While Find in list is filtering, it marks only the threads shown ("Mark 3 shown as read").
- Undo after Watch, Unwatch and Mark as read now lasts 10 seconds, and an action is kept until Whirlpool has it: if the app is closed or offline, it is sent later in the background instead of being lost.
- Settings › Watched threads › "Offer Undo": turn it off to send Watch, Unwatch and Mark as read straight away, so the browser and other devices see them at once. Mark all as read always offers Undo.
- A thin scroll indicator shows where you are in a page of posts while scrolling, and fades when you stop.

## v1.5.2
Posts now show every kind of Whirlpool formatting, checked against a test post using every code on the Whirlcode page.
- Nested lists show under their item; they were missing, as a tester noticed.
- Reply quotes (`>`) nest, with a bar beside them and the site's colour for each level; an indent (`:`) is indented rather than coloured as a quote.
- Subscript and superscript, small and serif text, and the grey alternate quote.
- Tables show as a grid, with a header row and each cell's alignment, instead of running together on one line.
- Horizontal rules show as a line.

## v1.5.1
Tester feedback from tablets and foldables.
- Threads beside the list now works on unfolded phones such as the Galaxy Z Fold: it starts at 600 dp wide instead of 840 dp. On narrower windows the list takes a little under half the width.
- Settings › General › "Only in landscape", under "Threads beside the list", keeps a tablet held upright to one pane.
- The panes are separated by a thin line instead of a wide bar, which showed white in dark themes.
- Forums shows as a list beside an empty pane, like the other lists.
- A thread's ⋮ menu has "Watched threads", to get back to Watched without backing out of every screen.
- Threads opened at their last page (Recent, jump to last post, ⋮ › Last page) now land on the newest post, as on Whirlpool.

## v1.5.0
- Watched threads: a "New posts" line marks where the unread posts start, like the orange line on Whirlpool, as asked for by a tester. It stays put after the thread is marked read, and also shows when a watched thread is opened from Recent, a link or elsewhere. The page picker (tap the title) gains "First unread post (page N)".
- Settings › Notifications › "Check history": the last 20 background checks for watched-thread replies (when each ran, how long after the one before, what it found, and whether it notified), with what can delay them: battery use, app standby, Battery Saver, Data Saver, and whether notifications are allowed. The share button sends it as text, to paste into the Whirl thread when notifications seem late. It contains no thread titles or account details.
- Checks now run in the last few minutes of each interval instead of anywhere in it, so on a phone that is awake they are about one interval apart.

## v1.4.1
- About: "Whirl on Whirlpool" opens Whirl's thread in the app, and "Google Play" opens Whirl's Play Store page, to rate or share it.

## v1.4.0
Tablets and other wide screens, as an experiment.
- Settings › Layout › "Threads beside the list (experimental)": on tablets, unfolded phones and other wide windows (at least 840 dp wide and 480 dp tall), a thread opens next to the list it came from, with its row highlighted. Choosing another thread replaces it; Back steps back through threads you reached by links, then to the list. Watched, Recent, Latest activity, Popular, a forum, search results and a user's page work this way. Off by default; phones, including in landscape, are unchanged.
- Under the hood, the app moved to Navigation 3, which makes the side-by-side layout possible. Nothing else should look or behave differently; if a notification opens Watched while you are deep in another part of the app, Back now returns to where you were.

## v1.3.0
Find in list, asked for by a tester.
- A search icon on Watched, Recent, Latest activity, Popular, a forum's threads, Forums and Industry news filters what the list shows as you type: every word must appear in the thread title or the forum or group name (case and accents ignored). Forums also matches section names; Industry news matches titles, sources and summaries. On a forum it filters the page you are on.
- "Search Whirlpool for …" under the box searches the site for the same words: within the forum on a forum page, site-wide elsewhere. On Forums and a forum page this replaces the old search icon.
- On Watched's Unread tab, when nothing unread matches, "Show N in All" switches to All with the same filter.
- The filter stays while you open a thread and come back; the back arrow or Back clears it.
- With a keyboard: Ctrl+F or / opens it, Esc closes it.

## v1.2.0
Tester feedback from the Whirl and Whirldroid threads.
- Recent threads: pick how far back to look ("Last 7 days") at the top of the screen, now up to 365 days. The setting moved there from Settings.
- Watched-thread notifications follow what you do in the app: a thread read, marked read or unwatched in Whirl leaves the notification straight away, and it goes once nothing is unread. A dismissed notification only comes back for a new reply.
- Settings › Notifications › Notification style: one notification for all watched threads (as before), or one per thread, grouped, each with its own Mark read and Unwatch. Tapping a thread's notification opens that thread; only threads with a new reply make a sound.
- Settings › Notifications › "Keep the notification up until its threads are read": tapping the notification opens Watched without removing it.
- "Open threads in the browser" is now "Open public forum threads in the browser"; private forum threads always open in the browser.
- The Cloudflare block message mentions that it happens more often outside Australia or on a VPN.

## v1.1.3
- With "Screen animations" off, swiping back no longer animates either: the back gesture's own animation (the page shrinking into a card over the previous screen) is turned off too.

## v1.1.2
- "Posts by me", "Posts by OP", "Posts by moderators", "Posts by reps" and a post's "user's posts" open the filtered page in your browser. Whirlpool shows filtered views only to signed-in users, and Whirl does not sign in to the site, so in the app they always showed "This page needs a Whirlpool login".
- Fixed: trying one of those filters marked the thread's forum as private, and from then on every thread in that forum opened in the browser. Forums marked this way are cleared once when you update.

## v1.1.1
- "Mark as read when opened" marks a watched thread read however it is opened, not only from Watched and only when Watched's saved list showed unread posts. Since v1.1.0 that list can be minutes old, and reading in Whirl does not move your read position on Whirlpool, so threads could stay unread on the site.
- The "Mark as read" button at the end of a watched thread is hidden when "Mark as read when opened" is on.

## v1.1.0
Tester feedback from the Whirlpool thread, and a choice of looks.
- Settings › Layout and Colours: the Classic layout or Cards (rounded cards, boxed quotes, tinted unread rows; design by Jkill), with colours from your wallpaper (the default), Whirl blue, Whirlpool (the website's indigo and greys), Whirldroid, or Silver & ember (design by Jkill). These replace "Use wallpaper colours"; if you had it off, you get Whirl blue.
- A "Mark as read" button at the end of the last page of a watched thread, for when auto mark as read is off.
- "Posts by OP" in the post filter, for catching up on long threads.
- Watched refreshes once each time you open the app or come back to it, no longer after every thread (slow on older phones and connections).
- "Screen animations" setting: turn off the fade between screens.
- "Open Whirlpool pages in the browser app": replies, private forums and "Open in browser" open in your browser instead of a tab inside Whirl.
- Layouts and colours are JSON files in the app (`docs/styles.md`), each checked for 4.5:1 text contrast in light and dark.

## v1.0.1
- Report a post to Whirlpool's moderators from its long-press menu (opens Whirlpool's report form in your browser), and report a concern to the developer from About. Whirl's child safety standards are published at https://dalbo.github.io/whirl/child-safety/.

## v1.0.0
First stable release: polish, accessibility and large screens on top of v0.2.
- New icon: a speech bubble with a spiral, also on the splash screen and in notifications, with a themed-icon version for Android 13+.
- Bigger text: a new "Text size" setting (Normal, Large, Larger, Largest) scales all of Whirl's text on top of Android's font size, and posts at the "Normal" post text size are 17 sp again, as in Whirldroid (they were 14 sp, smaller than "Smaller"). The post sizes "Large" and "Larger" were labelled the wrong way round.
- Watched threads refresh every time you open the app or come back to the list (it used to show the saved list for up to 10 minutes until you pulled to refresh).
- Fixed: the moderator note kept a pale orange background with hard-to-read links in some colour schemes; it now uses the theme's colours.
- A thread split into many parts shows one row (previous part, "Part N of M" with a list of every part, next part) instead of a button per part.
- "Dark at night" now has settings for when the night starts and ends (they could not be changed before; 22:00 to 07:00).
- TalkBack: a thread's, forum's or post's long-press menu is also offered under TalkBack's actions; unread badges read as "N unread posts"; section headers are headings; swiping pages announces the new page; the page slider reads "Page N of M".
- Large text: post headers keep the poster's name readable (the user group moved to the line below), and the notification interval choices wrap instead of running off screen.
- Landscape and large screens: posts keep a readable width (centred, at most 640 dp wide) and the thread's top bar no longer doubles the camera-cutout margin.
- "Use wallpaper colours" setting (Android 12+, on by default): turn it off for Whirl's own blue colours.
- Quotes of other posters use a darker brown in light theme and a lighter one in dark theme, so they meet the 4.5:1 contrast guideline (Whirldroid's single brown fell just short on both).
- The status bar icons follow Whirl's theme, so they stay visible when Whirl is dark and the phone is light (and the other way round).

## v0.2.1
- Fixed: opening a Whirlpool thread link from another app did nothing while a thread was already showing in Whirl.
- Whirl no longer declares the foreground-service permission it never used.
- Privacy policy published at https://dalbo.github.io/whirl/privacy/ (no data is collected by the developer; the app talks only to Whirlpool).

## v0.2.0
Actions and notifications.
- Watch, mark as read and unwatch from a thread's long-press menu and from the thread view's menu. Each shows "Undo" for a few seconds; nothing is sent to Whirlpool until the Undo offer closes, and a failure puts things back and says so.
- Watched-thread notifications: checked in the background at the interval you choose (15 minutes to 24 hours), they list your unread watched threads and alert once per new reply. "Mark read" and "Unwatch" act on the listed threads; tapping opens Watched. Honours "ignore my own replies". Turning them on asks for notification permission (Android 13+); a blocked state says so and leads to the system settings. Sound and vibration are set per channel in Android's notification settings.
- "Mark as read when opened" and "back to the list after marking read" (Watched settings) now work.
- "New thread in browser" on forum screens.
- "Dark at night" switches theme at the start and end of the window while the app is open.

## v0.1.0
First usable release: read-only parity with Whirldroid 2.14.12. Watching, marking read, notifications and posting from the app come in v0.2; posting and private forums open in your browser.
- Navigation drawer (Industry news, Recent, Latest activity, Watched, Popular, Forums, Settings, About); the start screen setting picks where the app opens. Latest activity (site-wide, from the API) is new and can be the start screen.
- About screen with the version, source code and issue tracker links.
- Thread lists: Latest activity, Recent (honours the history length and "ignore my own replies"), Watched (Unread/All tabs), Popular, and forum pages with swipeable pages, a page picker and a group selector. Sticky, closed, moved and deleted threads are marked; unread threads (from the API) are bold. Long-press a thread to jump to its last post, open it in the browser or go to its forum. Private forums list through the API and open threads in the browser.
- Forums screen with a Favourites section (long-press a forum to add or remove it). Private forums are marked and open in the browser.
- Thread view: swipe between pages, jump to the first, last or any page; posts are rendered natively with coloured quotes, tap-to-reveal spoilers and lists. Tapping a quote goes to the quoted post, on another page if needed. Links to Whirlpool threads, forums, users and whrl.pl open in the app. Filter by your posts, moderators, reps or one user; long-press a post to reply or edit in the browser, see the poster, or see their posts. The post text size setting applies. Thread pages are cached for reading offline (the last 50 opened).
- Industry news, grouped by day; articles open in the browser.
- Search thread titles across Whirlpool (from Forums) or within a forum or group (from the forum's search button).
- User profiles: about lines and recent activity.
- Whirlpool links (threads, forums, users, archive) can open in Whirl: turn them on under App info → Open by default. Whirldroid's old thread links work too.

## v0.0.2
- Pipeline proof (v0.0.1's run failed at the signature check; nothing was published from it).

## v0.0.1
- Empty app that proves the tag-driven signed release pipeline. Not useful yet.
