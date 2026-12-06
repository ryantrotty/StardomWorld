# Usage metrics (PostHog)

The app can send anonymous usage events to [PostHog](https://posthog.com) so its **Web analytics** dashboard shows
unique visitors, page views, time on page, entry and exit pages, and session length. The code is
`app/src/main/java/com/example/tvhub/Metrics.kt`; there is no extra library.

Metrics are **off** until a PostHog project key is set, so a build without a key sends nothing.

## Turning it on

1. Make a free PostHog Cloud account and a project. Copy the project key (starts with `phc_`) from
   Project settings → General. Note whether the project is in the US or EU region.
2. Put the key in one of these places:
   - **Your own builds only:** `branding-private/posthog.properties` (git-ignored):
     ```
     key=phc_yourkey
     host=https://us.i.posthog.com
     ```
     Use `host=https://eu.i.posthog.com` for an EU project. `host` can be left out for US.
   - **Every build, including the GitHub test builds and community builds:** add
     `tvhub.posthogKey=phc_yourkey` (and `tvhub.posthogHost=…` for EU) to `gradle.properties`.
     A PostHog project key can only send events, not read them, so it is meant to sit inside apps,
     but anyone could copy it from the public repo and send junk events to your project.
3. Build and open a few pages. Events show up under **Activity** within a minute, and in **Web analytics**
   (pick the `stardom-world.com` domain if asked).

Since 2.38.0 the key is in `gradle.properties`, so every build reports (US project). A key in
`branding-private/posthog.properties` overrides it for your own builds.

## Switching it off on a TV

Menu > **Account > Anonymous usage stats: On / Off**; OK switches it. Off drops anything still waiting to be sent,
stops page views and error reports, and is remembered on that TV. The entry is only there in builds with a key.

## Leaving your own use out

Your own builds are tagged `build_type = private` (they have the `branding-private` folder; nobody else's do). The
PostHog project's **"Filter out internal and test users"** rule excludes `build_type = private`, and is on by default
for new charts, so community numbers don't include your TVs. Untick it on a chart to see your own use. Your Firestick
runs the public test build, so it is excluded by its device id (`distinct_id`), added to the same rule once it has
reported.

## What is sent

Only to the PostHog host. Never to stardom-world.com or Stagecrowd, and no extra page loads.

| Event | When |
| --- | --- |
| `$pageview` | The WebView moves to a new address (a reload of the same page is not counted again). |
| `$pageleave` | The app goes to the background (Home, TV off, another app). |
| `page_ready` | 3.1.0: once per page, when its first screenful is ready (assets/pageready.js). |

Each event carries:

- `distinct_id`: a random id made on first launch, so one visitor = one TV or Firestick install. No account,
  email or sign-in data. Person profiles are not created (`$process_person_profile` is false).
- `$session_id`: a new session after 30 minutes with no page change or key press, or after 30 minutes away.
- `$pathname`, `$current_url`, `$host`: a readable page name (below). Query strings are dropped.
- `$prev_pageview_pathname`, `$prev_pageview_duration`: the page before and how many seconds it was on screen.
  This is where **time on page** comes from. Time in the background is not counted.
- `page_section` (home, video, faction, era, …), `search_term` on search pages, `build_type` (private or public),
  `device_kind` (Fire TV or Google TV), `app_language` (the app's EN / JA switch), app version, Android version
  and TV model.
- 3.1.0: `ram_mb` (the TV's total memory) and `low_ram` (Android's own low-memory-device flag).

`page_ready` adds (3.1.0), to compare page speed across versions and TVs:

- `ready_ms`: milliseconds from the start of the page to its first screenful being ready (`timed_out` when the
  page never settled and the 4.8 s limit was used); `drawn_ms`: to the app's own page being on screen (app pages).
- `app_drawn`: whether the page is one the app draws itself.
- `scope_ms`, `scope_kb`, `scope_read`: reading the StarScope list on that page (time, size, `compact` or `full`;
  missing when the page didn't need it). 3.4.0: `lazy` when the page only asked for the cards it needed, one at a
  time (`scope_cards`: how many); `compact` then means the page needed the whole list.
- `heap_mb`: memory the page's scripts use.
- 3.5.0: `ready_ms` now waits only for the first screenful to stop moving (where its cards, players and app blocks
  sit), not the whole page's height, so rows added further down no longer hold it back: compare 3.5.0+ with earlier
  versions with that in mind. `scope_why`: when the page needed the whole list, the code that first asked for it (the
  first two function names, newest first, such as `homeList<draw`; `nohead` when the app had no cards by id).
  3.6.0: methods of an object are no longer skipped (3.5.0 sent `unknown` for them), and a caller with no name is
  sent as `@line.column` of its script.
  3.6.2: `scope_wait_ms` (how long the page waited for the app's card index: another thread building or saving the
  list) and `scope_build_ms` (how long the page's own call spent building it; 0 when it was ready).
  `inj_ms`: milliseconds from the first to the last script the app put into the page.
  3.6.3: `nohead` also when the app was still building the index after 0.7 s (the first page after start; the page
  then reads the whole list itself, `scope_read` `compact`).
  `inj_at`, `html_ms`, `dcl_ms` (3.6.7): ms from the start of the page's load to the app's first script, to the site's
  page having arrived (navigation responseEnd) and to DOMContentLoaded finishing. With `ready_ms` they split a slow
  page into the site's own loading and the app's work.
  `wait_on`, `last_change`, `last_change_ms` (3.6.8, only with `timed_out`): what the page was still waiting for
  (`loading`, `style`, `jump`, `translate`, `fold`: the first screen kept changing, `pictures`), and the first-screen
  element that changed last as `element:kind:index` (element: `#id` or `tag.class`; kind: `count`, `size`, `move`, or
  `height` for a page with no cards), with when it changed (ms from the start of the load).
  `checks`, `check1_ms`, `check_gap_ms`, `fold_at_ms` (3.6.10, only with `timed_out`): how many times the readiness
  check ran (it is meant to run every 120 ms), when it first ran, its longest gap between two runs, and when it first got
  as far as the first screen (all ms from the start of the load). Few checks or a long gap: the page was too busy to look.
  3.6.11: on a timeout `wait_on` is what the page waited for at that moment (it was the previous check's, which could be
  seconds old), and `none` means nothing: the page had settled but was too busy to check in time.
  `inj_gap` (3.6.11, with usage numbers on): ms of the site's own work that ran between the app's scripts. From 3.6.11
  each `inj_top` lap is that script's own time; before, that work was counted in the lap of the script before it.
  `inj_by` (3.6.11): how the app's scripts went in when not at the page's first showing: `read` (the page had been read
  through, the app looks every 200 ms) or `load` (the end of the load). Left out for the usual first showing.
  3.6.12: the `styles` lap also carries its own start mark (before, it still included the site's work before it).
  `menu_top` (3.6.12, with usage numbers on): the menu script's three slowest start-up parts, `name:ms` separated by
  commas. Each part is the time since the mark before it, in the order the script runs: `mSetup`, `mSched`, `mLive`,
  `mNames`, `mCss` (the menu's style sheet), `mBuild`, `mRoster`, `mCues` (the marks sit in sideMenuJs, MainActivity.kt).
  3.6.13: the styles step adds `sCss` (the app's style sheet going in), `sRest` (the rest of that script) and `sDom`
  (its first header pass, now run once all the scripts are in), and `menu_top` lists the three slowest of all marks.
  3.6.14: the `styles` lap's start mark now goes in with the styles script itself (3.6.12's separate mark still caught
  the site's work in between).
  `inj_probe` (3.6.14): the app's checks for a page that has been read through (3.6.11) before its scripts went in, as
  `sent/answered:first:last`. Each answer is three characters: readyState (`l` loading, `i` interactive, `c` complete),
  scripts already in (`1`/`0`), and whether the page's address matched the one the load started with (`1`/`0`). For
  example `9/2:l01:i01`: 9 checks sent, 2 answered (the page was too busy for the rest).
  `lt_kind`, `lt_n`, `lt_block_ms`, `lt_max_ms`, `lt_top` (3.6.15): what kept the page's main thread busy before it was
  ready. `lt_kind`: `loaf` (long animation frames, with the scripts in them), `lt` (long tasks, an older WebView) or
  `none` (neither recorded). Then how many there were, their time beyond 50 ms each added up, the longest, and the two
  sources that took longest as `file:ms`: a script's file name, `app` for the app's own scripts (they have no address),
  `layout` for long frames with no script (style, layout, painting); with `lt`, the task's container or `task`.
  3.6.15: `menu_top` can also list the home live tiles' first run in parts: `lSched` (the schedule read), `lIntl` (the
  first date and time formatting) and `lTiles` (the tiles).
  `early_ms` (3.6.16, home page): ms from the start of the load to the style that hides the site's own home rows. A few
  ms: it went in before the site's page was read (the WebView's document-start scripts); about `inj_at`: with the app's
  scripts, as before 3.6.16 (a WebView without that feature).
  `app_view` (3.6.17): which of the app's own views the page is, since the address in the stats keeps no query: the
  StarScope view (`tvscope`'s value, such as `v`, `f`, `t`, `mt`, `ti`, `shows`) or the name of the app's page parameter
  (`tvtop`, `tvch`, `tvteams`, `tvteam`, `tvwr`, `tvask`, `tvcomm`, `tvfaction`). Only the kind, never its values.
  `slow_res`, `slow_res_ms` (3.6.12): the site's slowest script or style sheet that started loading before the page was
  read through (DOMContentLoaded), as `host/file` without its query, and how long it took to load.
  `era_memo` (3.6.12, era pages): of the StarScope sections the page drew, how many came from the kept copy, `kept/all`
  (for example `8/8`: none of the era's cards were read).
  `inj_top` (3.6.3): the three slowest of those scripts, `name:ms` separated by commas (for example
  `favorites:5200,starcards:310,teams:90`); names are the asset file without `.js`, or the app's script without `Js`.
  Sent only while usage numbers are on, which is also when the app marks the laps.

## scope_index (3.6.4)

One event each time the app builds its StarScope card index (at start, and after each new list):
- `kind`: `fast` (from the positions kept by the last build, `scope_list_c.idx`) or `full` (a pass through the whole
  compact list, which also writes a new positions file).
- `build_ms`: how long the build took. `cards`: how many cards it holds.
- `since_start_ms`: how long after the app's process started the build finished (the first page waits at most 0.7 s
  for it; later than that, the page reads the whole list itself: `scope_why` `nohead`).

## Error tracking

Errors go to PostHog's **Error tracking** as `$exception` events, with the same anonymous id, page name, build type,
TV model and app version as the page views. Free tier: 100,000 exceptions a month.

- **App crashes:** the error and its stack trace are saved on the TV the moment the app crashes and sent the next
  time it opens (`$exception_level` fatal). Frames in the app's own code are marked as app frames.
- **Page script errors:** a small hook in every page (`errorHookJs` in MainActivity) passes script errors and
  unhandled promise rejections to `AndroidHost.reportJsError`. Only errors from the app's own injected scripts are
  sent: they run without a web address (`<anonymous>` in the stack). The site's and Stagecrowd's own script errors
  are left out. Each distinct error is sent once per app run, at most 20 a run (10 per page).
- Errors are only collected when a PostHog key is set.

## Page names

The app's own pages ride on site addresses with `tv…` markers; they get `/app/…` names:

| Address | Page name |
| --- | --- |
| `/mypage?tvfav=1` / `?tvfav=wrestlers` | `/app/my-favorites` / `/app/my-favorites/wrestlers` |
| `/mypage?tvrecent=1` | `/app/recently-watched` |
| `/mypage?tvteams=1` / `?tvteam=<id>` | `/app/tag-teams` / `/app/tag-team/<id>` |
| `/mypage?tvtop=<kind>[&e=<era>]` | `/app/top-rated/<kind>[/<era>]` |
| `?tvch=<belt>` / `&tvrn=` / `&tvb=` | `/app/championship/<belt>` / `…/reign` / `/app/championship-videos/<belt>` |
| `&tvfaction=<name>` | `/app/faction/<name>` |
| `&tvera=0` / `&tvera=<era>` | `/app/years-and-eras` / `/app/era/<era>` |
| `&tvcomm=1[&tvcw=<w>]` / `&tvcomm=coll` | `/app/community[/<w>]` / `/app/community/collections` |
| `&tvev=1[&tvsh=<show>]` | `/app/events` / `/app/show/<show>` |
| `&tvmt=<type>` | `/app/match-type/<type>` |
| `/contents/search?q[keyword]=…` | `/search` (the words go in `search_term`) |
| Stagecrowd (PPV) pages | `/ppv/<path>` on host `stagecrowd.live`, path only |
| Any other site page | its path, e.g. `/contents/12345` for a video |

When a new app page is added with a new `tv…` marker, add it to `appPage()` in `Metrics.kt` and to this table.

## Sending

Events wait in memory and go out together in one request: 30 seconds after the last page change, at 20 events,
and when the app goes to the background. If the network is down they are kept (newest 300) and sent next time.
PostHog's free tier is 1 million events a month; a page change is one event.
