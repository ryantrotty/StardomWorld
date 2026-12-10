# Changelog

All notable changes to this project. Versions match `versionName` in `app/build.gradle.kts`.

## 3.7.0

Pages on a Fire TV Stick now open in about 1–2 seconds instead of around 7, the home page in about 3.5 seconds on first load instead of 9.5, and the app no longer runs out of memory and reloads pages.
- **StarScope results pages remember what they found:** a results page (championship and title-tag lists, match types, Ask StarScope's words and venues, wrestler and team pairings) went through every card each time it opened. On a Fire TV that read the whole list, about 0.7 s (page_ready scope_why "results<renderScope", 3 of 6 My page visits in a 9 Dec Fire TV session). The ids it finds are now kept with the list's summaries, so the next visit fetches just those cards in one go. They go with the list (a new list starts again), a match type's also go with the match types file, at most 40 searches are kept (oldest go first), and a search over 4,000 cards isn't kept (assets/starcards.js results(), assets/scopestore.js __tvScopeMemo).

## 3.6.17

- **Usage stats:** each page says which of the app's own views it is (`app_view`: the StarScope view such as `v`, `t` or `mt`, or the app's page parameter), only the kind and never its values. My page still reads the whole StarScope list (0.8 s) for some views; this says which ones, so only those that don't need every card can be changed (docs/USAGE_METRICS.md).

## 3.6.16

- **The schedule is kept ready in the app.** Every ask for it used to read and merge the downloaded and bundled schedules, the daily file and the roster file again; the first one after a start also read the whole daily file (a cold home's live tiles waited 0.99 s, a warm one 0.16 s, and the show-names script asks on every page). It is now worked out once, kept until one of those files or the PPV shows bought here change, and worked out in the background at start.
- **The site's home rows are hidden before the site's page is read**, where the WebView can (document-start scripts, from the new `androidx.webkit` library, the app's first). The site's own code then sets up its home rows already hidden (its jQuery work took up to 1.9 s with them showing) and their pictures aren't asked for. On a WebView without the feature the style goes in with the app's scripts, as before. Usage stats: `early_ms` (docs/USAGE_METRICS.md).

## 3.6.15

- **Usage stats: what keeps a page busy.** Each page now records its long frames (or, on an older WebView, long tasks) before it was ready: how many, how long they blocked, the longest, and which scripts they came from, the site's files told apart from the app's own (`lt_kind`, `lt_n`, `lt_block_ms`, `lt_max_ms`, `lt_top`). On home pages most of the time is now the site's own work (a cold start: 2.7 s between the app's scripts, which took 0.9 s of their own).
- **Correction to 3.6.13:** outside a live show's window the live tiles read no sizes from the page, so their 2 s in a 3.6.12 cold start was not a forced layout. Their first run is now timed in parts (the schedule read, the first date and time formatting, the tiles: `lSched`, `lIntl`, `lTiles` in `menu_top`) before anything about them is changed again. They stay where 3.6.13 put them, after the app's scripts (docs/USAGE_METRICS.md).

## 3.6.14

- **Faction pages read fewer cards on later visits.** Its filters need every one of the faction's matches, so the page can't keep its drawn sections the way the era page does. Instead it keeps which cards are its unit matches, with the list's stamp and the factions file, and on the next visit reads only those, not every candidate (Cosmic Angels: 3,462 cards in 0.8 s each visit). Each card is still checked; the first visit after a list or factions change reads the candidates as before.
- **Usage stats:** the styles lap now times only the styles script. `inj_probe` records what the app's early-script checks saw before the scripts went in (a warm home's scripts still came 2 s after its page had been read) (docs/USAGE_METRICS.md).

## 3.6.13

- **Faster cold start of the home page:** two steps that read sizes from the page now wait until all the app's scripts are in: the live tiles' first check (added in 3.6.9) and the header's first pass in the styles step. Each made the browser lay out the whole page in the middle of the scripts, with more styles still to come (a cold start: 2.0 s in the menu script, most of 1.6 s in styles). The page is now laid out once, after the scripts. The app's style sheet still goes in at the same moment; the header logo and the live tiles settle a moment later, behind the loading cover on a cold start.
- **Usage stats:** time marks inside the styles step (`sCss`, `sRest`, `sDom`, in `menu_top`) (docs/USAGE_METRICS.md).

## 3.6.12

- **Era pages are kept between visits.** The StarScope sections (top rated, rivalries, must-see shows, wrestlers, tag teams, factions, the era in numbers) are kept on the TV and drawn from there until the card list, the day, the language or the data they come from changes. A revisit reads none of the era's cards (era 5: 4,240 cards, about 1.1 s) and works nothing out; the first visit after a change draws them as before. Same sections, same markup.
- **Usage stats, to find what still slows a cold start:** the styles lap now times only its own work. The menu script marks its start-up parts (`menu_top`). Each page names the site's slowest file that loaded before the page was read through (`slow_res`, `slow_res_ms`): one home's HTML had arrived at 1.4 s but was read only at 8.2 s. Era pages say how many sections came from the kept copy (`era_memo`) (docs/USAGE_METRICS.md).

## 3.6.11

- **The era page no longer reads the whole StarScope list** (about 1.3–1.7 s). Its match list (every card in the era's dates) now comes from the kept summaries' cards by date, and each card is still checked against the era's dates. With this, 3.6.10's must-see shows also use only their own cards.
- **The app's scripts no longer wait for the whole page when its first showing is missed.** They normally go in when the page first shows. When that never came, they waited until every picture had loaded (a home page's scripts started at 7.6 s, its HTML had arrived at 1.2 s). The app now looks every 200 ms from the start of each load and puts them in as soon as the page has been read through.
- **Usage stats:** each script's lap (`inj_top`) is now its own time, and the site's own work between the scripts is counted apart (`inj_gap`). A page that times out reports what it was waiting for at that moment (`wait_on`, now with `none`). `inj_by` says when the scripts went in if not at the first showing (docs/USAGE_METRICS.md).

## 3.6.10

- **Faster first home page after a start:** the app's wrestler, title and faction lookup is now built only after the first page says it is ready (or 10 s after the start), so it no longer competes with that page. In 3.6.9 it ran during the first home page, whose menu and styles took 1.0–1.7 s, slower than in 3.6.8. A wrestler, team, title or faction page opened before then starts the build at once.
- **The era page's must-see shows no longer read the whole StarScope list** (about 1.3–1.5 s). Each show is drawn from its own cards, found through the kept summaries (cards by set, plus a new list of cards whose show is another set's), in the same order and grouped the same way as before. If the summaries on the TV were kept before 3.6.10, the first era page reads the whole list once and keeps them again.
- **Usage stats:** a page that times out also sends how often its readiness check ran (`checks`), when it first ran (`check1_ms`), its longest gap (`check_gap_ms`) and when it first reached the first screen (`fold_at_ms`) (docs/USAGE_METRICS.md).

## 3.6.9

- **Fix: faction matches were badly undercounted** (era rivalries, faction pages, opponent factions). The sheet lists each wrestler's faction by its name ("Donna Del Mondo (DDM)"), and the faction rule compared it with the faction's id ("donna-del-mondo"), so a side with factions listed never counted. Both now count. Expected era rivalry counts, from today's published list: Queen's Quest v Oedo Tai 18 (was 1), STARS v Oedo Tai 44 (0), Donna Del Mondo v Cosmic Angels 86 (3), NEO GENESIS v HATE 96 (3), Mi Vida Loca v EXV 17 (1). A faction page's rival factions are kept by id again.
- **The first wrestler, team, title or faction page after a start no longer waits for the app's lookup** (3.7 s in 3.6.8): it is now built in the background, right after the card index, without holding the list.
- **Home: the live row's tiles appear with the grid** (next live show, PPV, the show after), instead of at the menu's next 1.5 s tick one at a time, which kept the top of the home page changing (3.6.8's `last_change`: `#tv-live-wrap`).

## 3.6.8

- **Faction pages and the era page's faction-against-faction lists no longer read the whole StarScope list** (about 0.8 s each). The faction rule counts a wrestler for a faction when the match lists her with it, or when she is listed with it on some other card or on its member list. The app now also keeps which cards list each faction and who has been listed with it (`scopeFaCarriers`), so these pages look only at the cards where the faction could have a side. Each page still applies the same rule to every one of those cards.
- **Usage stats:** a page that times out now says what it was still waiting for (`wait_on`: loading, style, jump, translate, fold or pictures) and what in the first screen changed last (`last_change`, e.g. `#tvsh:size:3`, with `last_change_ms`), to find what keeps the home and wrestler pages from settling (docs/USAGE_METRICS.md).

## 3.6.7

- **Fix: the StarScope list was saved again on every start, even with nothing new.** When the background update check found no changes ("StarScope up to date"), the page still saved the whole list. That rewrote both list files, made the app rebuild its card index, and made the next page that needs the kept summaries read the whole list. Now nothing is saved in that case; the check's time is kept (`tvVixCardsChecked`), so the next check still waits its 30 minutes.
- **The wrestler page's career tabs read only her cards** (`scWrestler`, the last whole-list read on that page: about 1 s).
- **Usage stats:** `page_ready` adds `inj_at` (when the app's first script ran), `html_ms` (when the site's page had arrived) and `dcl_ms` (when the page had been read through), all in ms from the start of the page's load, to see where a slow first page's time goes (docs/USAGE_METRICS.md).

## 3.6.6

- **More pages read only their own StarScope cards:** each reign's title matches on a championship page, the Title Matches and Tag League tabs of a tag team page, the era page's wrestler-against-wrestler lists, and the wrestler page's debug line (it counted every card just to write "list on this TV: N videos"; the count now comes from the app). 3.6.5 had left these going through the whole list (0.8–1.4 s).
- **The menu loads lighter, mostly just after the app starts** (1.1–1.4 s then, against 0.15 s later): to see which titles have a lineage page it read about 20 whole lineage files through the bridge, and now asks the app yes or no (`lineageHas`). The faction and past-wrestler lists, which the app rebuilt from its files on every request (the menu asks three times as it loads, and other pages too), are kept until the roster file changes. Nothing on screen changes.

## 3.6.5

- **Fix: the home page redrew about a hundred cards nobody sees.** `sitecards.js` turned every site video card into a StarScope card, including the site's own home rows, which the app hides and replaces with its own (0.56 s per home page, 1.3–2.5 s just after start). Those are now left as they are. The cards it does draw are fetched from the app in one call, instead of one call per card.
- **Wrestler, tag team and championship pages no longer read the whole StarScope list** (about 0.8 s each, and the memory for 4.6 MB). The app now keeps which cards have which wrestlers and titles (built once per list, the first time a page asks: `scopeIdsWith`), and these pages look only at those cards (`__tvScopeIdx.find` with a hint). Each page still checks every card with its own test, so it finds the same matches. The faction, era and StarScope list pages still read the whole list for now.

## 3.6.4

- **Fix: My Favorites took about 4.2 s to draw its cards.** The app's own pictures (wrestler photos and cut-outs, faction logos, show posters, the star background) went to the page as text inside its HTML. A cut-out is about 440 KB, and each wrestler card has a photo and a cut-out, all passed and decoded while the page waited. The app now gives the page a short address (`/__tvpic/…`) and serves the picture from the app when the page asks, like any other picture. Same pictures; they can appear a moment after their card. This also helps Tag Teams, the wrestler pages, the Eras page, the menu (faction logos and the Wrestlers spotlight) and the schedule's posters.
- **The card index no longer needs the list read at start:** it now keeps only where each card sits in the compact list (from the positions file, now in bytes) and reads a card from the file when a page asks for it. At start the index is ready without reading the 4.6 MB list, and it takes far less memory (about 9 MB less). The first start after the update does one full build to write the new positions file.
- **Usage stats:** a `scope_index` event for each index build: `kind` (`fast` from the positions file, `full` through the whole list), `build_ms`, `cards` and `since_start_ms` (docs/USAGE_METRICS.md).

## 3.6.3

- **Fix: the first page after the app starts waited 3.5–5 s for its StarScope cards.** The page waited for the app to finish building its card index (a walk through the whole 4.6 MB list, slow just after start). Now the page waits at most 0.7 s, then reads the list itself, and that read no longer waits for the build.
- **The card index builds fast at start:** each build now keeps where every card sits in the list (`scope_list_c.idx`, next to the list). The next start cuts the cards out from those positions instead of reading through the whole list. It checks the positions first and falls back to the full read if they don't match.
- **Usage stats:** `page_ready` adds `inj_top`, the three slowest scripts the app put into the page as `name:ms` (to find what makes My Favorites take 6.5 s) (docs/USAGE_METRICS.md).

## 3.6.2

- **Fix: Top Rated got slower in 3.6.1.** It looked up about 2,800 StarScope cards one at a time (3–5 s, sometimes past the 4.8 s limit). The cards of every date it will look up are now fetched in one go, 500 per call (`window.__tvScopeWarm`, the app's `scopeCards`).
- **Fix: the event category page still read the whole list.** The one-card check of 3.6.1 gave up when the page held an older stand-in for the list; it now recognises those, and the app's header names one card (`_id`) to look at.
- **Usage stats:** `page_ready` adds `scope_wait_ms` and `scope_build_ms`, to see why the first page after the app starts waits for its cards (docs/USAGE_METRICS.md).

## 3.6.1

- **Fix: every page still read the whole StarScope list.** A check in `starcards.js` that runs on every page (does the kept list have the wrestler data?) listed every card just to look at the first one, which made the one-card-at-a-time reading of 3.4.0 fall back to the whole list (about 4.6 MB, about 0.8 s on Google TV) on every page. It now looks at one card without the rest (`assets/scopestore.js` `__tvScopeSample`); found with 3.6.0's `scope_why` (`@1587.42`).

## 3.6.0

Fewer scripts per page, and Top Rated fast again.
- **Page-only scripts stay on their pages:** the faction page, the Eras page (both its scripts), Recently Watched's page, the filter bar (searches and categories) and the event bar (categories) now go only into the pages they serve; each one used to be read on every page and stop at once. Tag Teams (`teams.js`), Community (`community.js`) and Top Rated (`toprated.js`) also share a few things with every page (menu shelves, match icons, the Eras page's rows): other pages now get just that shared part. About 340 KB less script on most pages (of about 1.1 MB).
- **Top Rated took over 20 s:** the filter bar's Video counts look up all 625 matches, and each look-up went through the whole StarScope index (about 7,300 cards). Now a match only looks at the logged videos of its own date (the kept summaries' cards by date, or one pass over the index for the whole page). Same videos found as before.
- **Usage stats:** `scope_why` sent `unknown` in 3.5.0 (it skipped every object method, such as the index's own look-ups). It now keeps those, and sends `@line.column` for a caller with no name.

## 3.5.0

Lighter pages, from the performance sweep: the top five fixes.
- **Home banners at TV size:** the site's home banners are 8000 x 2549 pictures (a 22 MB PNG and a 5 MB JPEG, about 78 MB each once drawn), and the hero showed them full size, changing slide every 5 s. The app now fetches each banner once, keeps a copy at most 2000 px wide in its cache (rechecked with the site after 12 hours) and hands the page that. Same picture and shape.
- **The site's trackers left out:** Microsoft Clarity (it records every change to the page, the app's own included), Google Tag Manager, Analytics and the ad tags get an empty answer from the app, and reCAPTCHA is left out of the home page only (sign-in, sign-up and every other page keep it). PPV and other outside pages are untouched.
- **The cover lifts when the top of the page is ready:** the page-ready check watched the whole page's height and card count, so rows added further down (Recently Watched, the stats row, Watch Later, the next page of a long list) kept the transition cover up, often to its 4.8 s limit. It now watches only the first screenful.
- **Home rows hidden first:** the style that hides the site's own home rows (the app draws its own) now goes in before anything else, instead of with the app's style sheet about 1 MB of script later, so their hundred-odd thumbnails are mostly never asked for.
- **Thumbnails at TV size:** on screens up to 1920 pixels wide, card pictures set by the app (StarScope rows, team and title histories, the home rows) use the site's 640 x 360 thumbnail instead of 960 x 540: half the download, under half the memory.
- **Usage stats:** `page_ready` adds `scope_why` (the code that first needed the whole StarScope list) and `inj_ms` (time from the first to the last script the app put in), and `ready_ms` now means the first screenful (docs/USAGE_METRICS.md).

## 3.4.1

- **Build fix:** the new one-card call is named `scopeCardJson` (the name `scopeCard` was already the video page's StarScope card call), so 3.4.0 now builds.

## 3.4.0

Leaner pages, from the 3.1.1 usage stats: every page still spent about 0.9 s reading the whole StarScope list, Fire TV pages took about 7 s to settle and the home page was the slowest of all.
- **StarScope cards one at a time:** the app now keeps the StarScope cards by video id between pages (built once per list, in the background at start and after each update). A page gets the list's header and asks for just the cards it looks up, so the video page, home and Recently Watched no longer receive or unpack the whole list. Anything that goes through every card (wrestler, team, title, match type and Shows pages, saving a list) still gets the whole list, once, as before (assets/scopestore.js).
- **Kept summaries:** each year's last logged date, show names in English, each show's cards (by set and by date) and the home page's StarScope numbers are worked out once from the whole list and kept with the list's stamp. The video page's Up next / card order (scopeplayer.js), show names (shownames.js), the complete-years checks (starcards.js) and the home page's numbers (homestats.js) use them, so they no longer need the whole list. When the list changes, the next page that has the whole list works them out again.
- **Home page, Recently Watched:** public builds read the site's My page for Recently Watched on every home visit (sometimes loading it in a hidden frame). Now the saved row is used when no video page was opened since it was read and it is under 30 minutes old, and when it is read, it waits 2.5 s so the first screenful draws first. Your build (from the sheet) is unchanged.
- **Usage stats:** `page_ready`'s `scope_read` is `lazy` when the page only needed some cards (`scope_cards`: how many); `compact` now means the page needed the whole list (docs/USAGE_METRICS.md).

## 3.3.0

Top Rated Matches: 625 matches, a filter bar, and no dead ends.
- **Down to 7.50:** the list now holds every Stardom match rated 7.50+ with 25+ votes on Cagematch (was 8.50+): 625 matches, up from 128. Read from Cagematch's Stardom match guide on 1 Dec 2026, so the ratings and vote counts of the first 128 are refreshed too. New matches by era: Genesis 7, Threedom 14, Draft Years 23, Arena Boom 279, New Horizons 174. Matches on Stardom shows with other promotions' wrestlers are kept. Match types for the new rows are worked out from the line-ups (singles, tag, 6/8/10/12-person, 3- and 4-way, tag and trios ways); stipulations only on the original 128. Maki Ito is shown as Maki Itoh.
- **Filter bar** under Overall / By era / By match type, the same bar as the other match lists: Wrestler (MOST MATCHES and A–Z), Year, Rating (9.00+, 8.50–8.99, 8.00–8.49, 7.50–7.99), Video (has a video / no video) and Sort (Top rated, Newest, Oldest), each choice with its count. Up from the bar goes back to the chosen era tile or match type, Down to the first match.
- **Rows 40 at a time:** the next 40 are drawn as focus nears the end ("40 of 625 shown"), so a long list opens quickly.
- **Fix: a match with no video couldn't be reached.** Text-only rows didn't take focus, so in By match type → Special rules → Handicap (one match, no video) Down from the chip went nowhere. Every row now takes focus; OK does nothing on a row with no video.
- Videos for big matches: a match with 6 or more names finds its StarScope video when three in four names match (was every name), since a guest's spelling can differ between Cagematch and the index.
- Era pages (the All N matches tile), the Matches menu's count and Ask StarScope's top rated answers read the same, longer list.

## 3.2.5

- **StarScope in numbers on the home page:** a row of five tiles at the very bottom, under Watch Later, like the stats row at the bottom of each era page but for everything logged: shows, matches, title matches, title changes (Stardom's own belts, as on the era pages) and wrestlers. Worked out on the TV from the StarScope list and the title histories; no site calls. Down from the last row reaches it (look C ring, like the other home tiles); Shows opens every show, Title matches every championship match. Every build where StarScope is on (assets/homestats.js).
- **Ask StarScope:** the debug block is gone from the page. Voice problems still show in the status line.

## 3.2.4

Ask StarScope icon.
- **On the search row:** the Ask StarScope entry is now an icon button at the right end of the menu's search row (no text), so the menu has one row fewer again. Up from the menu's first entry lands on the icon, not the search box (which opens the keyboard as soon as it has focus); Up again, or Left, goes to the box; Right from an empty box (or with the cursor at the end) comes back to the icon. Focus: the search box's gold border. The menu still opens on the same first entry.
- **New icon, three-star cluster (option A):** the white telescope with a large gold sparkle and two small ones, like the AI-mode marks on many sites. It's the menu button, the Ask StarScope page header and the StarScope page header (the small telescope on show cards is unchanged).

## 3.2.3

Ask StarScope answers fast again: the TV goes first, Gemini only when needed.
- **Phrase reader first:** when it understands the question and finds every name in it, the answer is worked out on the TV at once, with no call to the sheet or Gemini (most questions, including all the examples). A place ("shows from Okinawa") still asks the sheet for its venues, without Gemini (about a second).
- **Gemini only for the rest:** questions the TV can't read, or names it can't find ("02 line"). Its query for each question is kept on the TV (the newest 100), so asking the same thing again is instant.
- **Gemini itself faster (sheet script, redeploy it):** the model that answered last time is tried first (kept 6 hours), so failing models stop costing a round trip each time; thinking is turned down on every model. The debug block now lists each model tried with its status and time.
- The sheet gets 30 s to answer (was 20 s).
- Phrase reader: "how many championships did … hold" (reigns); "tag" and "tagged" mean 2 v 2 tag matches, "teamed" any match on the same side.
- Debug "from" says which way each answer came: phrase reader (instant), kept Gemini answer, Gemini (model and time), or venues from the sheet.

## 3.2.2

Ask StarScope: Gemini fixed, and more questions.
- **Gemini answered nothing (sheet script):** Gemini refused the question format because one of its choices was blank ("mode … cannot be empty"), so every question fell back to the phrase reader. Fixed in `scripts/video_index_log.gs`; **redeploy the script** (new version of the existing deployment).
- **New questions:** who holds a title now (one title, or every title); a wrestler's first (or latest) logged match, with that match's card; top rated matches (the Top Rated list's Cagematch ratings), optionally for a year or a wrestler, each opening its video; a wrestler's title matches ("how many title matches did Hazuki have").
- **Names by sound:** when spelling doesn't match, names are also matched by how they sound (c and ck as k, no h, no vowels), so "Mackie ito" finds Maki Itoh even without Gemini.
- **Phrase reader:** "matches in 2024" is a year, not a place; it also knows the new questions above.
- **English show names** in answers (shows in a place, first match), the same as the StarScope cards and Shows page.
- A ranked row with nothing to open (a top rated match with no video yet) is shown dimmed and isn't focusable.

## 3.2.1

Ask StarScope fixes, after the first try on the TV.
- **Voice is now heard in the app:** the system speech screen opened but its words never came back. The app now runs the TV's speech recognizer itself, so your words are typed out on the page as you speak and the question is asked as soon as you stop. Press **Stop** (the Ask button while listening) to ask with what has been heard so far. The first time, the TV asks to allow the microphone. The microphone permission is in your build only (`app/src/privatevoice`, merged when the private branding folder is there); public builds never ask for it.
- **When voice doesn't work**, the page says why and opens the text box, so the keyboard's own mic (which already works) can be used. "Didn't catch that" keeps focus on Ask to try again.
- **Typed or keyboard-mic questions now search:** a **Search** button sits next to the box, and the keyboard's Search key works however the TV sends it (submit, Enter, or the box changing when the keyboard closes), asked once per question.
- **Debug block reachable:** Down reaches it (gold border on focus) and keeps scrolling to its end. It now also lists every voice step with its time: which recognizer, microphone ready, speech started and ended, what was heard, or the error.

## 3.2.0

Ask StarScope (your build): ask a question out loud and get the answer from the index.
- **Menu entry "Ask StarScope"** (telescope icon) right under the search box. One press opens its page (`/mypage?tvask=1`, app-drawn) and starts listening with the TV's own voice input (the system speech screen, so nothing to hold down and no microphone permission). Also: Ask again, Type instead, and four example questions.
- **How it answers:** what was heard goes to the sheet's script (new `vi_ask` action), where Gemini (no Google Search) only turns it into a query: what to count or list and for whom, with misheard names matched to the sheet's wrestler names. The TV then works the answer out from its own StarScope list and the title histories, so every number is the index's. Nothing is asked of the video site. If Gemini can't be reached, a small phrase reader on the TV has a go.
- **Questions it knows:** most title reigns ("most decorated" = total reigns; a tag or trios reign counts for each champion), one wrestler's reigns, most frequent partners (tag team = 2 v 2 matches only; team = on the same side in any match), most frequent opponents, head to head, together, a wrestler, most matches (optionally a year), shows or matches in a place, matches with another promotion (AEW, ROH…), title matches, and tournament matches.
- **Answers:** a one-line answer and a note on what was counted, then a ranked list (links to wrestler pages and to pair or rivalry results) or the first 8 StarScope match cards with "See all with filters ▸" (the usual results page with its filter bar). Shows in a place list the shows and open the Shows page filtered to those venues.
- **Back** from any link shows the same answer again without listening again (the question is kept in the address, `&q=`).
- **Debug block** at the bottom stays on screen: what was heard, the query, Gemini model or phrase reader, how each name was matched, venues matched, result counts and time.
- New results pages (from Ask StarScope's links): `tvscope=p` (two wrestlers on the same side in any match), `tvscope=q` (show, series or title text, such as AEW), `tvscope=pl` (venues); the Shows page takes `spl` and `svid` (a place and its venue ids).
- **Sheet script:** redeploy it for `vi_ask`. It uses the existing `GEMINI_API_KEY`; `GEMINI_ASK_MODEL` in the script properties can pick a model (default gemini-2.5-flash-lite, then gemini-2.5-flash).

## 3.1.1

- **No focus glow on Google TV either:** the soft blurred glow around the gold focus ring, dropped on Fire TV in 3.1.0, is now gone on every TV. The ring, its lift and the hero's solid ring stay (docs/DESIGN.md, Focus looks).

## 3.1.0

Lighter, faster pages, mainly for Fire TV sticks (a 3.0 tester found pages slower to respond and scrolling hitchy; usage stats showed Android ending the page's process for low memory on StarScope builds).
- **StarScope list, compact and read once:** every page used to read the whole StarScope list (about 8 MB) from the TV's storage and unpack all of it, once for each script that needed it. The app now also keeps a compact copy (about 4.5 MB: each wrestler's search names kept once, the thumbnail address prefix and the empty values most cards share left out). One shared reader (assets/scopestore.js) reads it once per page, only when a script asks, and unpacks it to exactly the same cards. Public builds make the compact copy when the published file is downloaded; your build makes it each time it saves a new list. A TV with no compact copy yet reads the full list once and writes one.
- **Page-only scripts only on their pages:** the championship history page (lineage.js), wrestler page (wrestler.js) and set order card (setcard.js) scripts now go only into their own pages. Every other page used to read about 95 KB of script it never ran.
- **Smoother scrolling on StarScope pages:** loading pictures by row used to make the page lay itself out again for every card on each focus move. It now measures all the cards once, then changes the pictures.
- **Fire TV focus without the glow:** on Fire TV, the gold focus ring keeps its look and lift but drops the soft blurred glow around it, which had to be repainted on every move (docs/DESIGN.md, Exceptions). Google TV is unchanged.
- **First pages after a new install:** the app learns its empty page for app-drawn pages as soon as the first site page's markup is in, instead of a second after it finishes loading. So the next app page no longer shows the site's page (and the loading screen) first.
- **Usage stats, page speed:** a new `page_ready` event per page with how long it took to be drawn and ready, the StarScope list read (time, size, compact or full) and the page's memory. Every event now also carries the TV's total memory (`ram_mb`, `low_ram`). README and docs/USAGE_METRICS.md updated.

## 3.0.2

Kairi is one wrestler everywhere.
- Her name is now **Kairi** (was "Kairi Hane (KAIRI)") on her page, in the Wrestlers menu's Past list and on her 2022–23 match cards. The site search still uses KAIRI, so My Favorites keep her.
- **Kairi Hojo** (and Kairi Hane (KAIRI), Kairi Sane, Hojo Kairi, 宝城カイリ) open her page instead of "Wrestler not found": Eras Top wrestlers, rivalries, and any other link with an older name. These names are listed as `aka` in past_wrestlers.json; another wrestler can be given an `aka` list the same way.
- Her render shows wherever one of those names is used (Eras Top wrestlers, rivalry cards, title reign cards): the app looks up the picture under her main name when the billed name has none.
- Her page also counts title reigns and StarScope matches recorded under any of those names.
- Any name the sheet merged into another wrestler (talent `merged_into`) opens that wrestler's page.
- Sheet (done directly, no script change): her talent name is Kairi; her 2012–17 participant rows have role `billed`, so those cards still say Kairi Hojo; aliases added for Kairi Hane (KAIRI) and Kairi Sane. TVs pick these up with their next full StarScope list (daily); public builds with the next publish.
- Card check (iPhone): 宝城カイリ reads as Kairi.

## 3.0.1

- **Fix: searching from the menu did nothing on app-drawn pages** (Tag League, wrestler, team, faction, title, Eras and the other pages the app draws itself). Those pages have no site search form for the menu to borrow, so the menu's own box was used, and nothing listened for Enter on it. The box now sits in its own small form: Enter or the keyboard's Go key opens the site's search for what was typed. On site pages the site's own box works as before.

## 3.0.0

Major release 3.0: every match catalogued with rich match cards, complete wrestler & team histories, real show line-ups and filters that show match counts.
- **Every match, properly labelled:** New match cards everywhere with tournament, block, round, date and English titles.
- **Watching:** Redesigned player controls, running order card below player, reverse order playback, TV screensaver support.
- **Wrestlers:** Rebuilt wrestler pages with header, tab counts, career timeline, year chips, and Current/Past/Guests menu.
- **Tag Teams & Factions:** Tag Teams section grouped by era, side-by-side Tag League page, home pages for current & former factions.
- **Championships & Matches:** Title history pages with reign timelines & records, Matches menu for every match type, Top Rated Matches.
- **Filters & Navigation:** Single filter bar on every match list with counts, 5 Stardom eras, cleaner faster home page, and flyout menu.
- **Under the hood:** Smooth long lists, background activity pill, low-memory recovery, anonymous stats toggle.

## 2.132.1

- Home, public builds: no next-live, after-that or PPV tiles under the banner (without the show posters they were plain text boxes). A show that is live right now still gets its live card. Your build is unchanged.
- Home, all builds: no Return to Top button at the bottom of the page.

## 2.132.0

StarScope for public builds: everything that reads StarScope now follows the StarScope switch instead of "your build", so public builds get it once the published file says `"public": true` (the script's `STARSCOPE_PUBLIC`). Logging, sheet sync, translated captions, debug output, era picks and private images stay yours only.
- Public builds, once switched on: the one match card everywhere (sitecards.js), app-drawn faction and era pages (no site page underneath), Matches, Championships and Shows-by-year menus from the index, complete years (complete-career wrestler pages, complete team, title and faction histories, the filter bar).
- The published file (about 9 MB) is split once per download into the card list and the roster, in the background. Pages read the list from the app's list file; it is no longer parsed and handed to each page whole, which was heavy for Fire TV. The app no longer keeps the whole file in memory.
- A new install downloads the StarScope file first, in the background during the launch splash ("Getting StarScope" in the status pill), instead of after the schedule, roster and titles. A page already open asks for the list again once it is there.
- Sheet script: the public file keeps each card's last change to the day, not the time. Save the script (the daily publish uses it); the next publish rewrites the file once.
- Includes 2.131.1 and 2.131.0.

## 2.131.1

- Fix: the video page's card row heading still had a telescope and a "7 logged" count. It now reads "7 matches · show order".
- Menu: the entries fill the menu's height again (spare height shared evenly between them, as before 2.131.0, which grouped them in the middle), and are a touch bigger again: 28 px, 52 high.
- Includes 2.131.0.

## 2.131.0

Release tweaks (your build): one filter bar, menu and player clean-up.
- One filter bar over every match grid drawn from the index (`window.__tvScopeFilter`, assets/starcards.js): the old drop-down bar's look, filled from StarScope, every choice showing how many matches it leaves and only offering what is in the list on screen. Long lists (wrestlers, teams, venues, opponent factions) open on MOST MATCHES with an A–Z tab. Nothing is asked of the site.
  - Match type pages: Championship, Wrestler, Team or faction, Year, Show, Venue, Tournament, Sort. The Match type shelf also offers StarScope rules the Matches menu has no room for (No DQ, Loser's haircut, Strap match, Mixed martial arts, Sparring session).
  - All championship matches: Championship, Match type, Wrestler, Year, Show, Venue, Sort.
  - A title page's All matches opens every championship match with that title's chip already chosen.
  - Faction pages (faction matches and a member's matches): Year, Match type, Championship, Opponent faction, Sort. It replaces the old keyword bar there, which searched the site.
  - Pair and rivalry results get the bar too. The match count moves from the title to the bar.
- Title page: no STARSCOPE pill between the champion box and All matches. Faction page: no STARSCOPE badge under the facts.
- Main page and the Home flyout: a video not logged yet shows an English title in English (Japanese words translated, the rest left out; a match whose names were all Japanese reads as the match type and the show). A whole show in one clip reads FULL SHOW, the short show name, the series bottom left (Goddess League for Tag League shows) and the date bottom right. Recently Watched, Watch Later and New in the Home flyout show the StarScope names. "Video rows on the site" is now Featured, and its Japanese row names are turned into English.
- Shows: Latest shows is one row of three with All ▸, which lists every show with the Year, Venue, Complete and Sort chips. The Shows page keeps its own address when redrawn.
- Top Rated Matches: a match with no confirmed address in top_matches.json is found in StarScope (same date, every wrestler), so it gets its Watch button. The page draws again once the list arrives.
- Wrestlers: joke names from one-off shows are inactive in the sheet's talent tab (all the Super Strong Stardom Machines, Zombies A–C, Reapers A–C, The Grim Reaper, both Sexy Dynamite Princesses, Captain Stardom), so they leave the Wrestlers menu and search; their matches keep the billed names. The filter bar's wrestler list uses the same names.
- StarScope: the global nav entry is off (`SCOPE_NAV` in the menu script brings it back; the page, flyout and card check are untouched). Menu entries are slightly bigger (27 px, 48 high) and sit together, centred in the menu's height.
- Player: the StarScope telescope is off on both bars (`PLAYER_TELESCOPE` in MainActivity brings it back; the logger is still in the app).
- Fix: on the video page's card rail each logged card showed its names twice (the one-card script and the rail both drew a block). The rail's own block is the one kept.

## 2.130.1

- Fix: the era page's Top rated row showed cards with no picture that couldn't be reached. The row took the five best-rated matches of the era from top_matches.json, but in the early eras most of them aren't on Stardom World (Genesis & the Idols: none of its 7; Threedom: the top 4 of 31), so they were drawn as cards with no picture and no link, and the All N matches tile sat off screen where focus couldn't reach it. The row now shows the five best-rated matches that have a logged video, then the All N matches tile, which still lists every match. An era with none on the site shows just the tile.
- Includes 2.130.0.

## 2.130.0

App-drawn only, phases 5 to 7 (your build): home, My Favorites, Recently Watched and the first two eras.
- Home, Recently Watched page, My Favorites: the video cards on the Recently Watched page (`tvrecent`) and in My Favorites (watch later, favourite matches and videos, playlists) are now StarScope cards too, like the home rows (2.126.0).
- Fix (2.126.0): on the home and related rows the new card text sat against the card's edges (the card's own title box padding was turned off along with its line limit). Each card's own title box now stays in place, hidden, with the StarScope block drawn after it at the StarScope card's padding. Other scripts that read a card's title (favourites, Watch Later, set order) read the original title as before.
- Eras: Genesis & the Idols and Threedom & the Rebuild get StarScope versions (eras.json `scope`, picks drafted by Claude for Ryan to approve).
  - Genesis & the Idols (2011 to Mar 2015): reigns Nanae Takahashi (World 1), Yuzuki Aikawa (Wonder 1), Natsuki Taiyo (High Speed 5), Yuzuki Aikawa & Yoko Bito (Goddess 1). Rivalries Takahashi vs Aikawa, Shirai vs Taiyo, Yoshiko vs Yasukawa, Shirai vs Takahashi. Must-see shows: the first show (Jan 23 2011), The Highest 2013 and Yearend Stars 2011. No faction picks (the era's units aren't in factions.json), so it keeps its own faction tiles.
  - Threedom & the Rebuild (Apr 2015 to Mar 2018): reigns Io Shirai (World 7), Kairi Hojo (Wonder 8), Mayu Iwatani (High Speed 12), Io Shirai & Mayu Iwatani (Goddess 8). Rivalries Shirai vs Iwatani, Shirai vs Hojo, Shirai vs Storm, Queen's Quest vs Oedo Tai. Must-see shows: Galaxy Stars 2017, 5★STAR GP 2017 in Nagoya and the 5★STAR GP 2016 final. Factions Queen's Quest, Oedo Tai, STARS.
- The Eras page is drawn on the app's empty page in your build (no site search underneath).
- Data, outside the app: ROH Bound By Honor 2019 Night 2's Women of Honor title match (Mayu Iwatani) is tagged ROH Women's World, so ROH lists 2 matches.
- Includes 2.129.0 back to 2.125.0.

## 2.129.0

App-drawn only, phase 4 (your build): Shows from StarScope show cards.
- Shows menu: All Shows, then each brand (5★STAR GP, All Star Grand Queendom, Cinderella Tournament … Year-End Climax), A to Z, then a new ALL SHOWS BY YEAR block (2026 to 2011) in the shelf. The upcoming shows column stays as it is.
- Shows page (`/mypage?tvscope=shows&sh=1`): the StarScope Shows poster cards under a plain "Shows" title, with no StarScope header or tabs.
  - All Shows is a landing page: Latest shows (the six newest), then a row per brand with its three newest shows, the brand's show count and an All ▸ link. Brands are ordered by their newest show.
  - A brand (`&sb=`) or a year (`&sy=`) lists all of its shows with the usual Year, Venue, Complete and Sort chips. The title reads the brand, or "Shows of 2024".
  - A show's brand comes from its name, matched against the Shows list (event_filters.json), with Japanese spellings for Cinderella, Golden Week, Year-End, Triangle and New Year Dream. Collections and extras stay out.
- Years menu: a complete year now opens that year on the Shows page instead of the StarScope page.
- Includes 2.128.0, 2.127.0, 2.126.0 and 2.125.0.

## 2.128.0

App-drawn only, phase 3 (your build): Championships and match types from the index.
- Matches menu: every match type (Single match, Tag team, the 3-, 4-, 5- and 6-Ways, 6- to 14-person, Battle royal, Cage, Gauntlet, High Speed, Ladder, Rumble, Handicap, Championship, 5★STAR GP, Cinderella, Tag League) opens a list of StarScope cards from the index instead of a site search. Types come from the number of sides and wrestlers, the logged special rules and the tournament tags. Newest first, 48 cards at a time (the next 48 load as focus reaches the last rows).
- Championships menu: titles with a lineage page keep it (their title matches already come from the index). Any championship match, Other title matches, CMLL Japan, POP, Regina di WAVE, ROH, Sendai Girls and SWA now open their title matches from the index by title tag. AEW and RPW have no tagged title matches yet, so they keep the site search.
- The results page heading uses the menu entry's own name, with the match count.
- Sheet script: each card now carries all of its logged special rules (`sp`), so Battle royal, Gauntlet, Rumble and Handicap are found exactly. Until the script is redeployed those types fall back to the card's event line.
- Includes 2.127.0, 2.126.0 and 2.125.0.

## 2.127.0

App-drawn only, phase 2 (your build): wrestlers, tag teams and factions from the index.
- Wrestlers: every wrestler with logged matches gets the full career page (from 2.125.0, now that 2011 to 2016 are complete years): StarScope cards by year, counts on the tabs, partners, rivals and factions, spoilers included. No site search on these pages except shows newer than the last logged one.
- Tag teams: a team whose partner has no debut date on file now counts from the first complete day, so every two-member team gets the complete team history (every straight 2 v 2 match together) instead of site searches.
- Factions: the faction page is drawn on the app's empty page instead of on top of a site search, since its unit matches all come from the index (every faction now falls in the complete years). Public builds keep the site page.
- The pair and rivalry results page (from the era and faction pages' top pairs) has the page title's gold bar instead of the telescope.
- Includes 2.126.0 and 2.125.0.

## 2.126.0

App-drawn only, phase 1 (your build): one match card, and no StarScope branding outside StarScope's own pages and the player.
- One match card everywhere (new assets/sitecards.js): site video cards in search results, category pages, the home page rows (Recently Watched and Watch Later included) and the related row under the player are now drawn as the StarScope card: picture, then event, names and footer with the date. The card size and focus look don't change. A video the index doesn't have (an extra, a show not logged yet, a set) keeps its own title in the same block, in the names type, with its date moved to the footer. The cards redraw once the StarScope list arrives.
- StarScope branding removed from regular pages: no telescope button on the wrestler and team filter rows, no telescope after names in the Wrestlers lists, no "STARSCOPE · EVERY MATCH…" badge on wrestler and team pages, and the title page's count reads "on Stardom World". The StarScope menu entry, its shelf and page, card check and the player's telescope stay.
- Includes 2.125.0 (phase 0: earliest match on career pages, series in the export, no collections or extras in Shows).

## 2.125.0

App-drawn only, phase 0 (your build). Every year is now logged, so the index can stand in for the site everywhere.
- Wrestler pages: a wrestler with no debut date on file now gets the full career page too, starting from her earliest logged match. When that first match isn't her debut (not tagged as one and not on her debut date), the section, its card and the career strip read **Earliest Stardom World Match** instead of Debut. The small print under the career block no longer says "StarScope".
- StarScope Shows (and the Years pages built on it) leave out what isn't a show: sets the sheet marks as a collection (Kairi Collection) or an extra (interviews).
- Sheet script: each card now carries its show's series (`sr`: other-promotion, collection, extra). Redeploy the script for it to reach the app.
- Data, outside the app: roster.json now lists 2011 to 2016 as complete years (all of 2011 to 2026), with a StarScope refresh so each TV pulls the whole list again. The sheet has POP and Regina di WAVE title tags (3 matches).

## 2.124.3

- Fix: the launch check's message still ran out unseen. The page is drawn behind the launch splash (and behind the transition screen or the cover over an app-drawn page), so 2.124.2 counted it as shown while it was hidden. The app now tells the pill whether the page is covered (`covered` in the status), and a finished message waits until the page can be seen before its time starts.

## 2.124.2

- Fix: the background activity pill missed the launch check. The schedule, roster and titles check runs as the app opens and usually finishes before the first page is drawn, so its 4 to 10 second message had run out by the time a page could show it. A finished message now counts its time from when a page first shows it (the app remembers that across pages); one left unseen for 2 minutes is dropped.
- Includes 2.124.1 (no picture date on StarScope cards).

## 2.124.1

- StarScope match cards no longer show the date on the picture (top right): the card's footer already has it. Applies to complete-career wrestler pages, complete team histories and complete title histories. Site cards (matches not logged yet) keep the picture date, since they have no footer.

## 2.124.0

- Background activity pill: a small status pill in the top right (gold telescope, 14 px text) shows when the app is fetching or saving something out of sight, so you can tell when new data has arrived.
  - **Schedule, roster and titles check** (when the app comes to the front, at most every 6 hours, and on the first launch of a new version): "Checking schedule, roster and titles…", then "Updated roster: pages use it as they open" (gold border) or "…up to date". Pages already drawn keep what they had.
  - **StarScope list** (your build, on any page load: changes at most every 30 minutes, the whole list once a day or when the roster file's `starscope.refresh` is newer): "Checking StarScope for changes…" or "Downloading the full StarScope list…", then "StarScope updated: N changes saved", "Full StarScope list saved: N videos" or "StarScope up to date", once the list is merged and saved on the TV.
  - **Saves to the sheet**: match, new name, thumbnails, venue, favorites and team matches show "Saving…" then "Saved…". Quick reads (Recently Watched, Log next, the name library) stay silent.
  - Running tasks are kept by the app, so a task started on one page still shows on the next. Finished messages stay 4 s (no change), 10 s (something changed) or 15 s (a failure, red border), with the time. A task with no answer after 2 minutes is dropped.
  - Never focusable; hidden while a video plays, in full screen and under the reminder toast; sits below the PAGE chip on long lists.
- Includes 2.123.0 (SWA World in Championships).

## 2.123.0

- Championships: SWA World added to the Other Promotions group (menu and filter bar), after Sendai Girls. It searches "SWA", keeps titles that contain SWA (half- or full-width ＳＷＡ), and searches the full-width spelling once more when the first runs out. No lineage page (the belt has no lineage file), so it opens the filtered match list like AEW and CMLL.

## 2.122.1

- Fix: the StarScope video player page (title with show, date and venue, the telescope tag, the bell button and The card row) was missing for logged videos since 2.121.3. That version moved the StarScope list into the app's files and removed the page's storage copy, but the player still read the page's storage. `starcards.js` now shares the list it loads (`__tvScopeList` / `__tvScopeMap`), and the player, set order (match-number direction), TV card check and English show names (`name_en`) read it from there, falling back to the app's file.

## 2.122.0

- English version cue: a logged English video (match_videos version "en") shows the player bar's EN box in the lower right of its thumbnail on every StarScope card, on site cards for logged videos (wrestler, team, title pages), and on a show card when the whole show is in English. The sheet script sends the new `lg` field; one full list refresh (shape 7) picks it up.

## 2.121.5

- Complete tag team histories and complete title histories draw their logged matches as StarScope video cards (event, names, footer), like complete-career wrestler pages. Matches not logged yet keep the site's card.

## 2.121.4

- Kawaii of Kawaii: the daily file still carried the old start date (2026-07-02) and replaced the built-in lineage (2026-02-07), so the reign's date range left out the Feb 7 defence and the page showed 0 videos. A lineage file marked `"pinned": true` now keeps its reigns unless the daily file has more of them; `kawaii.json` is pinned.

## 2.121.3

- The StarScope list is now kept in the app's own files instead of the page's storage, which was too small for it. Saves had been failing silently, so every page started from an old copy (or none) and flipped 10–15 seconds later when the sheet replied, then went back to the old copy on the next visit. One more full refresh (shape 6) fills the new file; after that pages open on the current list straight away.
- Wrestler, title and faction pages redraw when a newer list arrives and their decision changes (a 2018–2019 debut now switches to the complete career page; a title redraws only when its logged title matches change).

## 2.121.2

Fixes for 2.121.1 (complete histories through 2018).
- Complete years no longer drop to 2024–2026: the roster file is now downloaded to a temporary file and moved into place, a failed read keeps the last good copy, and the last complete-years list is remembered. A page that read the roster file mid-download fell back to 2024–2026, which hid the telescopes for 2019–2023 debuts (Suzu Suzuki) and kept older factions, titles and wrestlers off their complete pages.
- StarScope list: one full refresh on every TV (shape 5), so the 2018 sweep's merges, billed names, tags and title links reach the TVs' copies; another full refresh whenever the roster file's `starscope.refresh` is newer than the last one. A list too big to save is no longer silently dropped: the old copy is cleared first, then it is saved without the site's own titles if needed; the outcome shows in the debug blocks.
- Faction pages: cards load 24 at a time with More (the whole history drawn at once crashed the app), drawn as StarScope cards. A side counts as the faction's when nobody on it carries another faction and more than half (at least two) are members, counting wrestlers known for the faction from other logged matches or factions.json. On-screen debug block says why the page is or isn't a complete history.
- Title pages: drawn again once the StarScope list is ready, so a complete title (Future of Stardom) flips without a revisit; the debug block's first line gives the decision and the logged title-match count.
- Eras top rated: a logged match found by date and names now wins over top_matches' own video id, so the card keeps its picture and opens the StarScope video page.
- StarScope Shows (and Recent, Top, All): drawn again when the newer list arrives, so 2018 from the Eras timeline lists every 2018 show.
- Wrestler pages: the debug block starts with the complete-career decision (complete years, first day, debut).

## 2.121.1

- **Kawaii of Kawaii: date fixed** (from `fix/kawaii-date`, 2.119.2, which was never merged). The one match on record, Maki Itoh vs Aya Sakura at Supreme Fight 2026 in Osaka, is now dated 7 Feb 2026 (it was 2 Jul 2026, day and month swapped). The reign's days count from 7 Feb and the lineage starts there, so the complete title history page (2.121.0) shows the right reign length. In the sheet, the match (m8318) carries the title tag `kawaii`.
- **Not taken from `fix/stardom-debut-label`:** the wrestler-page label stays "Debut", and the roster debuts are unchanged until all 15 years are logged.

## 2.121.0

StarScope now has every year from 2018 to 2026, so these pages fill in from it (private builds, as before). Nothing more is asked of the site; most of these pages now ask it less.

- **Wrestler pages, Years and title histories: nothing to change.** They read the complete years from the roster file, which now lists 2018. Complete-career pages now include anyone whose debut is in 2018 or later, for example Utami Hayashishita, Hina, Rina, Yuna Mizumori, Mei Seira and Suzu Suzuki. Every title reign since 1 Jan 2018 loads from StarScope instead of searching the site. The 2018 Years entry opens StarScope Shows.
- **Tag team pages: complete team history.** When both wrestlers debuted in 2018 or later, All Tag Matches lists every straight 2 v 2 match they had together from StarScope, with no site search and no saved team list. Each tab shows its count, and the title row carries "STARSCOPE · EVERY MATCH TOGETHER". Shows after the last logged one appear once they're logged.
- **Faction pages: complete faction history.** For a faction founded in 2018 or later (STARS, J.A.N., Tokyo Cyber Squad, Donna Del Mondo, Cosmic Angels, God's Eye, Club Venus, NEO GENESIS, HATE, Empress Nexus Venus, Mi Vida Loca, Itoh Respect Gundan), the faction home lists every unit match from StarScope, with no site search. The header adds FIRST UNIT MATCH and UNIT MATCHES, and two new rows show TOP PAIRS (most 2 v 2 matches together) and RIVAL FACTIONS (most unit matches against). Choosing a member shows that member's unit matches from StarScope, instead of one site search per member. Members stay the ones in factions.json.
- **A unit match is read from the sheet's faction column.** A side counts as a faction's when two or more of its wrestlers carry that faction and nobody on it carries another. So a 2018 STARS side counts even though factions.json lists today's STARS. Faction rivalries on the era pages and the StarScope "vs" lists use the same rule, with the old member-list test kept for sides with no faction data.
- **Title pages: complete title history.** Future of Stardom (since 2018), IWGP Women's, STRONG Women's, NEW BLOOD Tag Team and Kawaii of Kawaii started inside the complete years. Their pages carry "STARSCOPE · EVERY TITLE MATCH", All matches opens StarScope's list of that title's matches (new: /mypage?tvscope=ti&a=<title id>), and a RECORDS row shows most defences, longest reign, most reigns and the number of title matches. STRONG's defences on NJPW shows are counted from the lineage file, not listed.
- **Eras: the latest three eras use StarScope.** The Draft Years (Apr 2018 to 16 Oct 2019) and Arena Boom (17 Oct 2019 to Feb 2024) get the New Horizons layout: dominant reigns read from the lineage files, top rated matches as StarScope cards, rivalry match counts, three must-see shows as posters, top tag teams and the era in numbers. The era page now takes an end date (`scope.to` in eras.json), so a past era counts only its own matches, reigns and title changes, and shows no NOW tag.
  - Draft Years picks: Kagetsu's World reign, Momo Watanabe's Wonder reign, Hazuki's High Speed reign, Momo & Utami's Goddess reign. Rivalries: Momo vs Io Shirai, Kagetsu vs Mayu Iwatani, STARS vs Oedo Tai, Arisa Hoshiki vs Tam Nakano. Shows: the 5★STAR GP 2018 final, the 2019 Draft, Midsummer Champions 2018.
  - Arena Boom picks: Utami's World reign, Saya Kamitani's Wonder reign, AZM's High Speed reign, Giulia & Syuri's Goddess reign. Rivalries: Giulia vs Tam Nakano, Utami vs Syuri, Donna Del Mondo vs Cosmic Angels, AZM vs Starlight Kid. Shows: ALL STAR DREAM CINDERELLA (Budokan 2021), DREAM QUEENDOM 2022, ALLSTAR GRAND QUEENDOM 2023.

## 2.120.0

- **iPhone card check: Japanese names on reference cards.** Muse copies names as billed, and before 2021 the official pages are Japanese only. Many older wrestlers have no Japanese spelling in the library, so card check offered 花月 as a "new wrestler" when she's Kagetsu. Now a built-in list of Japanese ring names (Kagetsu, Hina, Rina, Momo Watanabe, Utami Hayashishita, Leo Onozaki, Session Moth Martina, Andras Miyagi, Arisa Hoshiki and others) gives these names their English one before anything is matched. The roster file's new `jaNames` (`{"Japanese": "English library name"}`) adds names or changes them without a build.
- **The Japanese spelling is learned.** When the list matches a name, the reference card also offers that spelling as hers (ticked), so the library knows it next time, on the TV too.
- **Japanese-only names are never added on their own.** A name the list and the library don't know is still shown, but left **unticked** with a ⚠. After Apply, tap her on the match card to pick who she is. Tick it only if she's really new.
- **Names in quotes are matched.** A billed name such as "セッションモス"マルティナ is matched without the quotes.
- **Two wrestlers run together are split.** 吏南●妃南 becomes two people. In an N-way match listed with too few sides, they become separate sides, so 2019-11-17's 4WAYバトル has its four.
- **Match types in English** on the reference card's line-ups: 4WAYバトル → 4-Way Match, and the faction names Queen's Quest, Oedo Tai, Tokyo Cyclone, Donna Del Mondo and Cosmic Angels. "ＳＴＡＲＳｖｓ大江戸隊" gets a space around vs. These words are also used in English match titles on the TV.

## 2.119.1

- **Docs: no segment rule for Muse.** Muse gathers the official card results, not the site's video list, so its "segments" wouldn't reliably match videos. The instruction for Muse to list segments in the running order is dropped. Card check never needed it: it pairs reference matches with match videos and sets segment videos aside on the site's side. No code change.

## 2.119.0

- **iPhone card check: reference cards no longer shift after a segment.** Muse's cards (2019–2021) leave out greetings, speeches and ceremonies, and card check paired matches by number. So a segment video ahead of the matches put every line-up after it one match off (2020-09-28 Korakuen, Itsuki Hoshino's speech). Reference matches now line up with the show's match videos only. A video counts as a segment when it's marked or saved as one, or when its title says so (挨拶, スピーチ, Speech, Greeting, Ceremony…) and the site gives no line-up of two sides. A segment keeps its place when the card is reordered.
- **Counts that still differ are flagged, not filled.** The Reference card button shows "⚠ 6 v 7" and the sheet explains. Only matches whose wrestlers the site names are paired. Mark the segment and open it again, or fill the rest by hand.
- **Check logged shows against the reference cards**, on a year's list under "Reference cards: N shows". It uses the StarScope list already on the phone (no site calls). It lists matches whose saved wrestlers sit on another match of the card, matches with no one from the card, and shows whose match counts differ. Shifted shows come first. Tap one to open it.
- **Edit line-up on any match card.** It used to appear only on cards with no line-up. It now shows on every match not saved yet, whether the line-up came from the site, Gemini or a reference card. Tap a wrestler to remove her, add or move people, then Use this line-up. **Clear line-up** puts a wrongly filled card back to needing a look, with its reference tags dropped, so the reference card can fill it again.
- **Fixing matches already logged from a thumbnail.** Edit line-up also shows on matches logged from a thumbnail (never on ones logged while watching). After a change, the card is ready to Confirm again, and saving replaces the saved people and tags. This is how to correct the shifted 2021 matches the check finds.

## 2.118.3

- **Complete-career pages: choosing a filter goes to the results.** Picking a choice under More, or opening a matches tab (Singles Matches, Championship and so on), now puts focus on the first match card instead of leaving it on the filter or tab row.
- **More: new Match type filter.** Singles, Tag team, Six-person tag or Multi-person, each with its match count. It sits after Partner, which stays in the row on every tab except Singles Matches.

## 2.118.2

- **The New Horizons era page with StarScope is back in the build.** The era work (2.110.0 to 2.111.2: StarScope era page, must-see shows, top-rated matches as StarScope cards, English-version double counting) was never merged into main, so builds from main showed the old era page. It's merged here.

## 2.118.1

- **Fix: favorite star spacing in the Wrestlers menu.** On rows with the StarScope telescope, the ★ was pushed away from the name. It now sits on the name, as on every other row.
- **Fix: debut card picture.** The debut card's thumbnail never loaded, because only the match grid was watched for pictures. Every StarScope card on the page is watched now.
- **More shows StarScope's filters on the page** instead of opening the site's search. The filters are Partner, Opponent, Team or faction, Year, Tournament, Title and Sort (Newest, Oldest, Top rated). Each opens its choices, with a count each, in a row underneath. Choosing one redraws the cards. With a filter or sort set, All Matches is one grid instead of rows by year.
- **Singles Matches tab** after All Matches, with its count.
- **No StarScope button** on these pages: the page is StarScope already.
- **Partners and rivals show a picture.** It loads just after the page: the cut-out over the Tag League circles' colour and glow, else the photo, else initials.
- **Factions and match types** each span both columns.

## 2.118.0

- **Complete-career wrestler pages.** A wrestler whose debut falls in StarScope's run of complete years (2022–2026 now) has every match in the index, so her page is drawn from it. Shows after the last logged one still come from the site's newest page. It applies by itself to anyone whose roster debut date is in a complete year, future debuts included. What's new on those pages:
  - **Title row:** a STARSCOPE · EVERY MATCH SINCE DEBUT badge.
  - **Debut:** her debut match as a StarScope card, with her intro segment noted when it's logged.
  - **Career strip:** up to eight milestones, newest on the left. Debut, first title match for each belt, homecoming, her best knockout run (Cinderella semifinal and so on) or her latest league year, factions joined, and her latest title match. Spoilers allowed.
  - **Top partners and rivals:** partners by 2 v 2 matches together; rivals by any match on opposite sides, "N matches (M singles)". Each row opens that wrestler's page.
  - **Factions:** a strip from each match's faction, with one- or two-match blips folded in. **Match types:** a bar of multi-person, tag, 6-person and singles.
  - **Matches:** a count on every tab (All Matches, Championship, 5★STAR GP, Cinderella, Tag League), StarScope cards instead of the site's, and on All Matches year chips that jump to a year, with one row heading per year. A match counts once even with two videos; both videos stay listed. Pictures load near the screen and are let go far from it.
  - A line saying what StarScope covers, up to the last logged show.
- **Wrestlers menu:** a gold telescope after each current wrestler whose page is a complete career. Past and Guests no longer show the telescope or match count.
- Built on 2.117.0 (reference cards, bulk venues). **Sheet script:** each card now carries every wrestler's faction (`fa`) and the match's moments (`mo`). The TV asks for the whole list once to pick them up. Paste `scripts/video_index_log.gs` into Apps Script and deploy a new version; without it the faction strip and homecoming are left out.
## 2.117.0

- **iPhone card check: reference cards.** For years Muse has researched (2021 and earlier), card check reads `cards/<year>.json` from the `cards-data` branch, once per year while it's open (a GitHub request, not the site). The year list says "Reference cards: N shows" when the year has one.
- **Reference card button** on a show whose date is in the file, first in the row beside Reverse order and Ask Gemini. When two shows share the date, it picks by venue, then name, then wrestlers in common. If it still can't tell, there's one button per show ("Reference: …").
- It opens in the AI answer sheet, already read, with the same approvals as Gemini: running order, line-ups for matches the site gave none, new wrestlers and spellings, and the venue when the show has none. Segments in the file aren't used for line-ups.
- **New tick: match type, title, tournament, round and block** for each match it can pair (two or more wrestlers in common, else the same place when the counts agree). They feed the logger's suggestions for those matches when you confirm. Logged matches keep their own tags.
- The reference card's gaps show at the top of the sheet. Gemini stays available for anything the file leaves empty.
- indexpanel.js: the logger's tag suggestions also read card check's reference line (`rec.ref`). Nothing changes on the TV unless card check set it.
- docs/REFERENCE_CARDS.md: the file Muse writes. The full workflow is in the Project doc "Muse reference cards workflow (2021 and earlier)".
- Built on 2.116.0. No sheet script change. iPhone card check: published to GitHub Pages (cc.js, indexpanel.js).

## 2.116.0

- **iPhone card check: Fill venues for a whole year list.** A **Fill venues · N shows without one** button above a year's show list collects every show on the list (as filtered, from the shows read so far) that has no venue saved and whose venue on the site isn't in the library. Shows whose site venue already matches the library are left alone, since they fill in by themselves.
- **Two ways to ask:** **Ask Gemini** sends them through the sheet script, up to 15 shows per request; **Copy the prompt** (or Copy prompt 1 of N for a long list) puts the same question on the clipboard for Gemini or any other AI, then **Paste an answer**, one part at a time. No site calls either way.
- **No guesses.** The prompt asks for a venue only when a source names it for that show on that date, never one worked out from the town in the title. An answer with no venue or no source is shown as left out and can't be saved.
- **You check before anything's saved.** Each show gets a row. A venue already in the library comes ticked under its library name. A new venue comes **unticked**: the AI's short name is in an editable box, with its full name, Japanese name, city and prefecture and source underneath. Fix the name, then tap to tick it. Typing a name that's already in the library offers that venue instead. **Save N venues** saves each one for its show (vi_show_venue, as the venue line does); two shows at the same new venue make one venue.
- **New venues get their place:** country, prefecture and city (English and Japanese) from the confirmed answer fill the venues tab's empty cells; nothing already there is overwritten.
- Show tiles show a venue saved from the phone.
- **Sheet script: `cc_venue_place`**, allowed with the card check key. **Redeploy** the sheet script (without it, venues still save, just without city and prefecture, and card check says so).
- Built on 2.115.2 (merged from main). Nothing changes on the TV. iPhone card check: published to GitHub Pages (cc.js).

## 2.115.2

- **Fix: segments lost their type when saved.** In the sheet, match_tags' tag_group column had a strict dropdown with no "segment" in it, and participants' role column had none for "billed". The sheet script's write threw partway through the row. That left a tag row holding only the match id, and the rest of the save (changes log, aliases, rating) never ran. It has happened to every segment card check has saved so far. The sheet script now handles a dropdown that refuses a value: it adds the value to the list, sets the dropdown to warn instead of refuse, and writes again. In the sheet itself, those dropdowns (tag_group, role, talent/team/faction, result, result_type, version) now list segment and billed and only warn.
- Sheet script change: paste `scripts/video_index_log.gs` into Apps Script and deploy a new version. No app or card check change. Built on 2.115.1.

## 2.115.1

- **Fix: Confirm did nothing on a segment with no names.** The logger's People step still wanted at least one person in a segment, so card check's quick save stopped there without a word (Korakuen Nov. 2023, match 2). A segment with nobody in it now counts as ready and saves.
- Built on 2.115.0. iPhone card check: published to GitHub Pages (indexpanel.js). No sheet script change beyond 2.115.0.

## 2.115.0

- **Segments with nobody in them.** A greeting or segment with only the company's President in it (who isn't indexed) can now be saved with no names: in iPhone card check, Segment… → pick the type → **Use as segment, no names**. A card whose title reads as a segment but names no one in the library is offered as one ("Looks like a segment: Greeting · no wrestler in it"). The TV's logger allows it too. Nothing about it shows on StarScope cards, Shows or the published index: it only marks the video as done, in its place on the card.
- **Segments don't count toward a show's matches.** Show tiles now read "**5 of 7 matches logged · 1 segment**" and "**✓ All 7 matches logged · 1 segment**": a logged segment (named or not) comes off the show's total instead of counting as a match, so a show reads complete once every match is in and every segment is marked. Started / Logged / Not started and Next show follow the same count.
- **New segment type: Greeting (挨拶)**, added to the sheet's lists tab (keywords `greeting|ご挨拶|挨拶`).
- **Sheet script:** a segment saves with an empty line-up (a match still needs two sides); a nameless segment is never linked to another match as a second version; `vi_cards` sends the nameless segments apart as `blank` (video → set), since they have no card. **Redeploy** the sheet script.
- Built on 2.114.0. iPhone card check: needs publishing to GitHub Pages (cc.js, indexpanel.js).

## 2.114.0

- **iPhone card check: Watch later button** beside Watch on every match card. A tap adds the video to the TVs' Watch Later list (top of the list); on the TVs within a minute through favorites sync. It then reads **✓ Watch later**; tap again to take it out. The list is read from the sheet once when card check starts, so the button knows what's already there. Sheet requests only, no site calls.
- **Sheet script: `cc_later`**, allowed with the card check key. It only lists, adds or removes `later:` items in the favorites tab; the card check key still can't read or change any other favorite. **Redeploy** the sheet script.
- **New stipulation: Indian Strap match (インディアン・ストラップ・マッチ).** Added to the sheet's lists tab with the keywords `Indian\s*Strap|Strap\s*Match|ストラップ`, so cards with it in the site's title show it under Suggested and get it on save. Card check picks it up the next time it loads the library.
- Built on 2.113.0. iPhone card check: published to GitHub Pages (cc.js).

## 2.113.0

- **iPhone card check: a show already logged in another order opens in the saved order.** When the site lists a show's matches the other way round (backstage comments first, the trainee greeting last) and the matches were logged in the real order, the card used to open as listed with every match marked "logged as 8, save as 1" and a Confirm all that would have saved the wrong order over the right one. Reverse order then lined it up with the sheet, so there was nothing left to confirm, which looked like the confirm option had gone. Now such a show opens in the saved order ("· as saved in StarScope"); with some matches not logged yet, only when the saved ones are exactly the list reversed. Reverse order still flips it either way. Shows whose order you already chose on the phone keep it.
- **Card order line says what it means for the sheet:** "✓ Saved in this order: nothing to confirm", or in amber how many logged matches are saved in a different order and that Confirm all would renumber them.
- **Year lists: All / Logged / Started / Not started.** A row of filter chips under the years, each with its count. It filters the shows already read from the site's list (no extra site calls); Load more shows reads the next page as before. Next after logging follows the filter: on Not started it skips started shows, on Started it skips unstarted ones. The filter is remembered.
- Built on 2.112.0. No sheet script change, nothing changes on the TV. iPhone card check: published to GitHub Pages (cc.js).

## 2.112.0

- **iPhone card check: venues suggested from the show's title.** 2023 show titles name a place but no venue ("STARDOM in WARABI", "in OSAKA-RINKAI", "～スターダム郡山大会～"), so card check read no venue for them. When a show has no venue, the venue box now lists up to five library venues for the places in the title ("From the title: Warabi"): a venue with the place in its name first, then one in that city, then that prefecture. Venues used more often in the index come first among equals, and each shows its city and prefecture when the library has them. Tap one to set it for the whole show, as with Pick from list. The same list shows under Change venue until you start typing.
- **Ask Gemini: venue.** A new button in the venue box asks Gemini for the venue only (not the order or line-ups). The question names the title's places and the library venues there, so a known venue comes back under its library name. The answer opens in the usual AI answer sheet to apply. It also works from Change venue on a show that already has one.
- TV: indexpanel.js gets the lookup card check uses (venuesNear); nothing changes on the TV's screens.
- Built on 2.111.3 (Next show fix). No sheet script change. iPhone card check: needs publishing to GitHub Pages (cc.js, indexpanel.js).

## 2.111.3

- **Fix: iPhone card check, no Next after logging a show.** Next show is picked from the year's list kept on the phone. When the phone's storage filled up (2.108.1 clears space so a venue save fits), that list was among the first things cleared, so the Next button disappeared, which showed up working through 2023. Now:
  - Next uses the year's list already on screen when the phone's copy is gone.
  - When space is needed, other shows' pages are cleared first, oldest first; the year lists only if that isn't enough.
  - When the shows loaded so far run out, the button reads **Next: load more 2023 shows** (one request for the site's next 20, then straight on to the next show). When the year is done, **Next: 2023 is done, on to 2022** opens that year's list.
- Built from main (2.108.1); no TV or sheet script change. iPhone card check: **needs publishing to GitHub Pages** (cc.js).

## 2.111.2

- **Fix: every match twice on a show's card row when the show also has an English version.** English-commentary videos are attached to the Japanese match in the sheet (so a match is logged once), but the video page's card row, Up next and previous / next found a show's matches by the match's show, so they picked up the English videos too: AGQ 2024 listed each match twice, and so did the other shows with both versions (Dream Queendom 2025, the 2025 and 2026 shows logged in both languages). The card row now goes by the video's own set, so the Japanese show lists only Japanese videos and the English show only English ones, one per match.
- **Fix: New Horizons era page counts.** Rivalry counts, wrestlers' match counts, top tag teams, faction unit matches and the era picks counted a match once per video, so a match with both versions counted twice. They now count each match once (the rivalry results page lists each match once too).
- The sheet is unchanged: Japanese and English shows stay separate shows there, as before.

## 2.111.1

- **New Horizons era page, must-see shows:** Dream Queendom 2025 is out; All Star Grand Queendom 2024 is added at the end. The three are now All Star Grand Queendom 2025, Dream Queendom 2024, All Star Grand Queendom 2024. Picks only, in `eras.json`.

## 2.111.0

- **New Horizons era page: top rated matches as StarScope cards.** The five top rated matches now use the StarScope video card (picture, then the gold event line, names and footer with the date), the same card as on the StarScope pages, in a sideways row like the title pages' reign rows: four across, 24 apart, scrollbar hidden, gold ring focus. The Cagematch rating sits top right in the StarScope Top badge (★ 9.55). The fifth match and **All N matches in this era** are reached by scrolling right; the tile is the row's last card. A top match not in StarScope keeps the same card layout from top_matches.json (names and date).
- **Moving in the row:** Left and Right go along the row first and scroll it so the focused card is in view; Left on the first card opens the menu. Up and Down only land on cards that can be seen, so focus never jumps to a card scrolled out of view.
- **Must-see shows back to one row of three:** Dream Queendom 2025, All Star Grand Queendom 2025, Dream Queendom 2024. The second row (5★STAR GP 2024 final, The Conversion 2024, All Star Grand Queendom 2024) is removed from `eras.json`.

## 2.110.2

- **New Horizons era page: six must-see shows, two rows of three** (the StarScope Shows grid), newest first: Dream Queendom 2025, All Star Grand Queendom 2025, Dream Queendom 2024, 5★STAR GP 2024 final, The Conversion 2024, All Star Grand Queendom 2024 (now logged). Picks only, in `eras.json`; the cards come from StarScope.

## 2.110.1

- **Fix: the bottom of the New Horizons era page couldn't be reached.** The era in numbers (and the era picks list) have nothing to focus, and Down only moved between focusable tiles, so the page stopped at the factions and rising stars. Down from the last tiles now scrolls to the very bottom; Up brings focus back into view, then moves up as usual.
- Sheet: the AGQ 2024 English set's name lost a stray quote (`ALLSTAR GRAND QUEENDOM 2024 (English)`).

## 2.110.0

- **New Horizons era page:**
  - **Top tag teams** (new, your build): the four pairs who teamed most often in straight 2 v 2 matches in the era, by StarScope (today Natsuko Tora & Ruaka 47, Sakura Aya & Sayaka Kurara 40, AZM & Miyu Amasaki 38, Hazuki & Koguma 35), under Top wrestlers. Each tile shows the two renders on one star sky, the team name when the index has one, and the count; OK opens StarScope's list of their matches together.
  - **Renders on the title reign cards:** the featured champion's cut-out (both partners for a tag team) on the right of each card, under the text.
  - **Faction rivalries show only the two faction logos**, no wrestler.
  - **The era in numbers moved to the very bottom.** The All N shows link under Must-see shows is gone.
  - Mayu Iwatani vs Sareee (AGQ 2024, 9.21) still has no thumbnail: it isn't in StarScope (the AGQ 2024 videos aren't in the site's 2024 category), so there's no picture to use until that match is logged.

## 2.109.1

- **Fix: the New Horizons era page took several seconds before it answered.** The cut-outs, faction logos and star field (large pictures) were all read before the page could be used, and the StarScope list was gone through once per tile. The page now draws first with initials and reads the pictures one at a time afterwards, and the list is gone through once per drawing.
- **Title reigns back to the four featured cards.** No list of every champion, no Artist and NEW BLOOD cards, and no match thumbnail behind the cards. Holder, reign number, days and defences still come from the lineage files (NOW when the featured reign is still held).
- **Rivalry cards: no match thumbnail.** The two cut-outs (faction logos for factions) stand on the star field only.
- **Must-see shows: exactly the StarScope Shows cards.** The poster styles were left out when the page drew before StarScope's list had loaded, so the cards came out unstyled. They now get the Shows page's styles and its grid (three to a row), with an All N shows bar under them.
- **Top rated thumbnails:** a match whose top-rated address isn't the logged copy (Kamitani vs Tam, Career vs Career) now takes the picture from the logged copy, dated or not. Mayu Iwatani vs Sareee (AGQ 2024) has no logged video, so it stays without one.
- **The new parts are kept out of page translation** ("233 little bit in this era", "TITLE MATCH").

## 2.109.0

- **New Horizons era page, StarScope version** (new `assets/eranew.js`, era 5's new `scope` block in `eras.json`). Only picks are written by hand now; everything else is looked up when the page opens.
  - **Title reigns from the lineage files (every build):** the featured reign's holder, reign number, days and defences are read, not typed, and every other reign in the era is a pill, newest first, with the champion now marked NOW (Suzu Suzuki, Hanan, Yuna Mizumori, AZM & Miyu Amasaki today). Artist and NEW BLOOD get slim cards with their pills.
  - **Factions from factions.json (every build):** HATE, Neo Genesis, Mi Vida Loca and Cosmic Angels with their members, formed and disbanded years. The old stale lines (Suzu in Neo Genesis, Tam in Cosmic Angels, EXV as current) are gone, and the fallback rivalries and shows were corrected too (Mei Seira vs Suzu and Mi Vida Loca vs EXV in, Dream Queendom 2024 instead of Grand Queendom 2024).
  - **When 2024, 2025 and 2026 are all StarScope complete years (your build):** a stat strip (shows, matches, title matches, title changes, wrestlers); the featured reign cards show the thumbnail of the match where the reign was won; Top rated becomes five thumbnail tiles; Defining rivalries become cut-out cards over the key match's thumbnail with "N matches (M singles) · date range", counting every match with the two on opposite sides (Mi Vida Loca vs EXV kept to Apr 2025 – 7 Feb 2026); Must-see shows are StarScope poster cards (Dream Queendom 2024, Grand Queendom 2025, Dream Queendom 2025) plus All N shows; wrestler and rising-star tiles get cut-outs, era match counts, debut or first title, and belts held in the era; factions get a unit match count; an era picks list (singles met most often) sits at the bottom. Until StarScope's list has loaded the page draws the plain version, then redraws once.
- **StarScope results for two names** (`assets/starcards.js`): `/mypage?tvscope=v&a=&b=` lists every match with the two wrestlers on opposite sides, `tvscope=f` every match between two factions (a side of two or more, all members); both take `from` and `to`. The rivalry cards open these.
- **2024 is a StarScope complete year** in your build (built-in default now `[2024, 2025, 2026]`), so title histories, the Tag League, tournament and Championship tabs read 2024 from the index too.
- Sheet (no script change): 2024 clean-up done on 20 Nov (dates for 64 shows and 272 matches, Dream Queendom 2024 re-dated, segment tags restored, Yamagata and Chiba card numbers, other-promotion series, show names, 23 venues). The shows' `updated` was set so the TVs get the new dates with the next list.
## 2.108.1

- **Fix: iPhone card check, the venue didn't stay set.** Applying a venue (from the AI answer or Pick from list) saved it to the sheet, but card check kept it only in the phone's storage, and a write that didn't fit there failed without a word, so the card went back to "Venue not read". The venue is now also kept in memory for the session, and a write that doesn't fit first clears the lists card check reads again anyway (other shows' pages, the year lists, then the StarScope list) and tries again. If it still won't fit, the venue line says so.
- **Other promotions' show lines are read.** Sets named like `2024年2月23日新日本プロレス『THE NEW BEGINNING in SAPPORO』北海道立総合体育センター 北海きたえーる` now give their date, show name and venue (they read as "Date not read" / "Venue not read"). A show page kept from earlier picks the venue up the next time it opens. Also used by the TV's match page reader.
- Built on 2.108.0, so Match… (type a line-up yourself) stays: 2.107.3 was built from main and its publish had taken Match… off the phone. 2.107.3 is replaced by this version.
- iPhone card check: **published to GitHub Pages** (cc.js, videoindex.js, indexpanel.js from 2.108.0). No sheet script change.

## 2.108.0

- **iPhone card check: type a line-up yourself.** A card the site gives no line-up for (a trainee sparring session, a debut, a match with only a title) now has **Match…** beside Segment…. It opens a sheet with Side 1 and Side 2 (+ Side for up to four): search the library and tap to add, or type a name and **Add as a new wrestler** (added to the library at once, as with fixing a name). Adding to an empty side moves on to the next empty side, so a singles card is two taps. **Use this line-up** makes the card ready; Confirm saves it like any read card. The card shows "People · entered by you" and **Edit line-up** until it's saved.
- **New stipulation: Sparring session (公開スパーリング).** Added to the sheet's lists tab with the keywords `sparring|スパーリング`, so cards with that in the site's title show it under Suggested and get it on save. Its card headline reads "Sparring session" (the label isn't given a second "match").
- **Already logged:** the two sparring sessions in the index (m6502 and m8948, Akira vs Yuria) were given the tag in the match_tags tab.
- Sheet script: **redeploy** (headline wording only). iPhone card check: **published to GitHub Pages** (cc.js, indexpanel.js).

## 2.107.2

- **Fix: StarScope Shows cards opened "page not found".** On the Shows page (all years and each year), every show card after the first linked to `stardom-world.com/1`, `/2`, `/7`... instead of its first match: the card list was built with `map(showCard)`, which passed each card's position in the list as its link. Each card now opens its first logged match again. Found with the 2.107.1 panel, which is removed again.

## 2.107.1

- **Debug (your build): "page not found" shows where it came from.** Some StarScope show cards (2024 shows, among others) open the site's "page not found" while the same videos play from search and from a plain link. When the site answers "page not found", a panel stays on screen with the address asked for, the referrer, the last StarScope card opened (its link and kind) and the last six pages in this tab, so it can be photographed and the bad link traced. Your build only; nothing changes elsewhere.

## 2.107.0

- **English show names you type.** The shows tab gets column K, `name_en` (header added). When filled, it's the show's English name everywhere StarScope names a show in English (Shows cards, the player's title, card rows, card check lists), ahead of the schedule and the word list. Empty keeps the automatic name; Japanese mode unchanged.
  - The sheet script sends it with the StarScope list (cards' `she`, and `ss.ne` for a video from another set); `shownames.js` reads it from the list the TV or phone already keeps (no extra request).
- Sheet script: **redeploy.** iPhone card check: **published to GitHub Pages** (shownames.js).

## 2.106.2

- **Fix: tag team pages list only 2 v 2 matches from StarScope.** The telescope results (and whether the telescope button shows at all) and the index matches on the Tag League and Championship tabs counted any match with both partners on the same side, so 6- and 8-woman tags, 3-way tags and rumbles came in. Now only two sides of two count. Wrestler pages are unchanged.

## 2.106.1

- **Fix: words split over two lines on StarScope show cards** ("in HACHI / NOHE", "SEND / AI", "MATS / UMOTO"). The site's stylesheet breaks words anywhere (set for Japanese text); the StarScope pages now wrap English between words everywhere (titles, venues, main event, highlights). A single word longer than the line can still break so nothing overflows. Japanese text wraps as before.

## 2.106.0

- **2025 is a StarScope complete year (your build).** With every 2025 show logged and dated, the built-in complete years are now 2025 and 2026, so 2025 gets what 2026 has had since 2.97.0, with no new requests to the site:
  - Wrestler and tag team pages: the Tag League, 5★STAR GP, Cinderella and Championship tabs take 2025 matches from the index. A wrestler or team whose debut or first date is 2025 or later needs no site search on those tabs.
  - Title histories: reigns from 2025 on use the index.
  - Years: 2025 opens StarScope Shows for 2025 (every show as a poster card) instead of the site's year category.
  - Video pages: 2025 videos get the StarScope card row and Up next.
- The roster file's `starscope.completeYears` still overrides this (not set at the moment). Shows from other promotions (WAVE, Sendai Girls) stay in the index and show up in 2025's Shows; they never match a Stardom tournament or title.

## 2.105.0

- **StarScope Shows: each video set is its own show.** A match can carry videos from two sets (Japanese and English commentary). The Shows list used to file every video under the match's show, so an English set linked to the Japanese matches vanished as a show. Now a video published in another set than its match's show is listed under its own set's show (name and venue from that set's row in the shows tab), and the player's title shows that show too. The match itself stays one row in the sheet.
  - The sheet script adds `ss` (the set's show: name, venue) to such cards.
  - English sets logged with their own copies of the matches (the 2025 English shows) are unchanged.
- **Billed names (look-alikes).** A participant with role `billed` is shown under the name as billed (Shin・Saori Anou, Kuro・Saori Anou, Shin・Natsupoi) while linked to the wrestler who played it (Sakura Hirota), so her pages count the match. The logger keeps that mark when the match is saved again; picking another wrestler for that slot clears it.
- Sheet (19 Nov): X'mas NIGHT 2025 fixed: all 8 matches on the Japanese show (8135) numbered 1 to 8; the English set (8103) linked to all 8 as English versions (two missing links added: 8097, 8100). WAVE NAMI☆1 (6475) dated 1 Jan 2025. Natsu & Saori 10th anniversary rumble: the three look-alikes linked to Sakura Hirota with role `billed`. AWARD 2024 shows moved to 25 and 26 Jan 2025, Yamagata GP 2024 show to 2024-08-25, KOCHI 2025 to 2025-06-27, the 7 English 2025 shows dated with their Japanese twins.
- Sheet script: **redeploy.** iPhone card check: **published to GitHub Pages** (indexpanel.js).

## 2.104.0

- **Venue locations.** The venues tab gains `country`, `prefecture_ja`, `city`, `city_ja` and `area` (after `note`), and `prefecture` now holds the English prefecture (or state / province) for every venue. Filled from a Gemini lookup, checked by hand; names kept as the app's own (Gemini's building names weren't used).
  - The library (`vi_lib`) gives each venue `c`, `pj`, `ci`, `cj`, `a`; the StarScope list (`vi_cards`) and the published file add a `venues` map (location once per venue) and each card its venue id (`vid`). Nothing on screen changes yet.
- **2025 index clean-up (sheet only, 19 Nov).** Backups of the tabs touched are in `bak_*_1119`.
  - Dates: 22 shows with no date got theirs from their matches; NEW BLOOD 18 to 21, ANJO, the unit league final and AGQ 2025 (6831) dated with their matches; two matches dated a year late (KOBE Aug. no. 8, SENDAI Nov. no. 6) corrected.
  - AGQ 2025 (only its English set exists) named and dated as the show.
  - Shows from other promotions (WAVE, Sendai Girls) tagged `series` = `other-promotion`, dated.
  - Empty duplicate show rows 8078 and 9080 merged into 8120 and 9195.
  - About 15 show names cleaned (venue tacked on, brackets, HTML codes, English-set wording).
  - Venues: 8 duplicates merged (Chateraise Sapporo, FACE Shinjuku, TKP Chiba x2, YouTree, Boat Race Shimonoseki, Act City Hamamatsu, Yume Messe Miyagi, Shiga) and their shows repointed; names cleaned (prefixes, rooms, sponsors) with the old lines kept as 41 venue aliases; HACHIOJI 2025 moved to Tokyo Tama Mirai Messe and the HAMAMATSU Tag League final given Hamamatsu General Industrial Exhibition Hall (both new).
  - Wrestlers merged: Asuka Gouda into Asuka Goda, Kyuusei into Kyusei Ninja Ranmaru, Act into Act Yasukawa, Oscita into Osita.
- Sheet script: **redeploy.** Every show's `updated` was set to now, so the TV and phone take the changes on their next StarScope list.

## 2.103.1

- **Fix: iPhone card check couldn't add a new wrestler under her English name.** "Add as a new wrestler" always used the site's spelling, so a Japanese-only billing (マゼラティ) went into the library as her English name, and typing "Mazzerati" in the search box didn't change that.
  - What you type in the search box is now offered as "Add as a new wrestler", with the site's spelling (and its other-language spelling) saved as her aliases so she is matched next time.
  - The site's-spelling option says when it's Japanese only.
- **Matched names can be changed.** Tapping a ✓ name on a match not yet logged opens the same picker (showing who it is now), to choose someone else or add a new wrestler. When the spelling still finds the old wrestler in the library (it's her own name), the pick counts for that match.
- Sheet: the library entry added as マゼラティ (tp1795116946557) now reads Mazzerati, with マゼラティ as its Japanese name.
- iPhone card check: **published to GitHub Pages** with this version. No sheet script change.

## 2.103.0

- **Card check: Japanese-only match titles in English.** Older videos (2025 and earlier) have no English title on the site, so card check listed them as "6人タッグマッチ", "CMLL日本女子選手権試合" and so on. The usual match-title words are now turned into English for display: Singles Match, Six-/Eight-/Ten-Woman Tag Match, 3-Way Match, Battle Royal, Championship, Title Match, Japan Women's, Rookie Introduction, rounds and finals, plus the show words (tournaments, blocks, venues).
  - Anything the list doesn't know stays in Japanese (nothing is dropped).
  - The roster file's new `matchWords` adds or changes words without a build (docs/ROSTER.md).
  - Display only: saves, the line-up reading and the Gemini prompts keep the site's own title. Japanese mode is unchanged.
  - TV card check and iPhone card check both use it (shared `shownames.js`).
- iPhone card check: **publish to GitHub Pages** with this version (shownames.js and cc.js changed). No sheet script change.

## 2.102.2

- **Fix at the source: league matches saved without their tournament.** The site titles 5★STAR GP league matches "BLUE STARS-B Official Matches" / "RED STARS-A 公式戦": the block's keywords matched, but the tournament's ("Stars Official", "スターズ公式") didn't, so card check, the logger and the phone suggested the block and round but no competition.
  - The lists tab's 5★STAR GP keywords now also match "STARS-B Official" and "STARS-A 公式" (changed in the sheet, no redeploy needed for that part).
  - Card check, the TV logger and the phone logger fill in the competition from the block (the lists tab's parent) whenever a block is suggested or picked without one.
  - The sheet script's safety net (2.102.1) now reads the parent from the lists tab instead of a fixed rule; the TV's own copy of that rule is gone, so the Competition field is the one source.
  - The sheet was repaired: 125 matches with a block and no competition (2024 and 2026 5★STAR GP league matches, four 2025 Tag League matches) got their competition row, marked source "repair".
- Sheet script: **redeploy.** iPhone card check and the phone logger: published to GitHub Pages with this version.

## 2.102.1

- **Fix: 5★STAR GP and Tag League tabs missing most 2026 league matches (since 2.98.0).** Many league matches were logged with their block (Blue/Red Stars, Blue/Red Goddesses) and round but no tournament, so only the knockout rounds (which have the tournament) counted. A block now names its tournament: Blue/Red Stars are 5★STAR GP, Blue/Red Goddesses are Tag League.
  - The sheet script fills the tournament in from the block for the StarScope list and the published file, so those league cards also read "5★STAR GP 2026" / "Tag League 2026" instead of "Singles match" / "Tag team match".
  - Saving a match with a block and no tournament now adds the tournament too.
  - The TV does the same with a list from an older script, as long as it has the block.
- Sheet script: **redeploy.** The TV picks the fix up with the whole list once a day; a full list is asked for on the first open after installing this build.

## 2.102.0

- **Log a show: New on the site (your build).** Shows in the home page's New row with nothing logged yet get their own list, first in StarScope's Log a show (and open by default while there are any), so 2026 stays complete as new shows come in.
  - Read from the New row the home page already drew (kept on the TV each time the home page opens): no extra request to the site.
  - Each card opens card check; its Next show goes on through the same list.
  - A show leaves the list as soon as one of its matches is logged (it then shows under Started until it's finished).
  - Only videos the New row links with their show are listed; a video the site lists on its own (no show) can't open card check and is left out.

## 2.101.0

- **2026 under Years & Eras opens StarScope's Shows (your build).** The 2026 year in the Years menu, on the All Years & Eras page and on the era timeline opens StarScope's Shows filtered to 2026: every show as a poster card (main event picture, date, venue, highlights). It's drawn from the StarScope list, so the year page makes no request to the site. Other years still open the site's year page.
  - The Year filter on Shows can be changed or cleared there as usual, and the page's address keeps the year.
  - Any year added to the roster file's complete years (docs/ROSTER.md) does the same.

## 2.100.0

- **2026 videos follow their show's card (your build).** The player already offered Up next at the end; for a video in a complete year it now goes by the show's card in StarScope (match numbers) instead of the row the site put under the player.
  - Up next, the player's previous / next buttons and the end of the video all use the same order, so they're right however the video was opened: from a wrestler or team page, a search, Recently Watched or a title history, not only from the show's page.
  - Opened away from its show, the row under the player becomes the show's card (the site's cards for that show, with match numbers, Now playing and Up next), titled with the show's name; View All opens the show.
  - The Japanese and English-commentary versions of a show are separate shows in StarScope, so each keeps to its own.
  - Older years are unchanged: the site's row decides, as before.

## 2.99.0

- **Title histories: 2026 reigns from StarScope (your build).** Choosing a reign takes that title's logged matches inside the reign from the StarScope list, as the same video cards.
  - When the win and every defence on record fall in a complete year up to the last logged show, the whole reign comes from the index: nothing is searched, and the videos show at once (no OK needed to load them).
  - A reign with a defence after the last logged show, or one that started before 2026, still runs its searches as before; the index's matches are shown first and the search adds the rest.
  - The debug block says how many came from StarScope and whether the site was searched.

## 2.98.0

- **Tag League, 5★STAR GP, Cinderella and Championship tabs: 2026 from StarScope (your build).** The tabs take a complete year's matches from the StarScope list and show them as the site's normal cards, in the same places, so nothing looks different; the site's search only looks for the rest.
  - Team pages: **Tag League** and **Championship**. Wrestler pages: **5★STAR GP**, **Cinderella**, **Tag League** and **Championship**.
  - No search at all when everything the tab can hold is in complete years: a Tag League team whose only league is 2026, a team the roster file dates from 2026 ("since"), a wrestler whose debut is in 2026.
  - When the schedule has a Stardom show after the last logged one, the newest page of the search is still read, and only videos after that show are kept.
  - Otherwise the search runs as before for the earlier years; a complete year's videos it finds are left out (the index already gave them). A tab now usually stops after one page on opening, since the index fills its first rows.
  - 5★STAR GP comes from the tournament itself, so STARS members' matches no longer depend on the BLUE STARS search words for 2026.
  - The debug panel says how many matches came from StarScope and what the site was still asked for.

## 2.97.0

- **StarScope complete years (your build).** A year whose every show is logged can stand in for the site's search on pages limited to that year. 2026 is the first; the roster file's `"starscope": {"completeYears": [...]}` changes the list (docs/ROSTER.md). This version adds the groundwork only; the pages that use it follow in the next versions.
  - A complete year counts up to its latest logged show. Stardom shows on the schedule after that day (not logged yet) are still looked for with the site's search.
  - The StarScope list now carries each match's tournament, block and title ids and the site's title, so those pages can show the site's normal cards from it. The TV asks for the whole list once to pick them up.
- Sheet script: `vi_cards` sends `x.cv` (tournament), `x.bk` (block), `x.tv` (title ids), `vt` / `vtj` (the site's title, when the video is in the videos tab). **Redeploy the script** before installing this build.

## 2.96.5

- **Fix: a show's date from a typo'd month and day.** When the site's show name ends with the full date in brackets, that date is used ("12・26『… GRAND QUEENDOM 2026』Yokohama Arena (2026/04/26)" was read as 26 December). Same reader on the TV and the iPhone; the iPhone also corrects shows it had already kept.

## 2.96.4

- **iPhone card check: Ask Gemini on a match card.** A match that needs a look has its own Ask Gemini button (orange, first on the card). It asks about that match only: the show, date, venue, the match's place and title, and the site's line-up with the names card check couldn't place. The answer's names are offered as before; when its sides hold a different number of people than the site's (two names run together, a missing "&"), the whole line-up is offered as a replacement instead.

## 2.96.3

- **Fix: a name matched in English showed as Japanese and "not in the library"** once the Japanese line-up was used (2.96.2): the English spellings now pair up name for name both ways (TV logger and iPhone). The sheet also has Ami Sohrei's Japanese name (壮麗亜美) now.
- **iPhone card check: Gemini is asked only what's missing.** Every match goes in as one short line for the running order; only the names it couldn't place, the line-ups the site didn't give, and the venue if unknown are asked about. The button says what it will ask ("Ask Gemini: order + 1 name"), or "Check order with Gemini" when nothing is missing. The answer gives the order as "same", "reversed" or a list, so the order is confirmed or fixed outright instead of guessed from overlapping names; matches are tied back by their number in the list. Copy AI prompt sends the same focused question.
- **AI answers:** a wrestler already in the library whose site spelling can't be an alias is offered as "used for this match only", not as a new wrestler.

## 2.96.2

- **Fix: two wrestlers read as one when the English line-up misses an "&"** ("Natsupoi & Aya Sakura Sayaka Kurara"). When the Japanese line-up has the same sides and more names, it is used instead (TV logger and iPhone card check); the English spellings still fill in where the counts match.
- **iPhone card check:** Fix a name offers "Aya Sakura + Sayaka Kurara · Two wrestlers run together: split into 2" when the spelling holds two library names.

## 2.96.1

- **Fix: the match type was read as part of the first name.** A description that puts the title and line-up on one line ("Singles Match Yuna Mizumori vs Anne Kanaya", "シングルマッチ 水森由菜 vs 金屋あんね") is now split after the last match word (Match, Fall, Battle, マッチ, 勝負…), so the first name is just "Yuna Mizumori". Same reader on the TV and the iPhone; the iPhone reads its cards again (old readings dropped).
- **iPhone card check:** picking the right wrestler for a spelling the sheet won't keep as an alias now uses her for that match anyway (the card can be confirmed); only the alias isn't saved.

## 2.96.0

- **Segments: non-match moments on the card can be logged.** Types: Retirement, Homecoming, Debut, Return, Award, Announcement (the `segment` list in the sheet's lists tab; add more there). A segment is the people in it plus its type: no sides, no result, never counted in a record.
- **iPhone card check:** a card with no line-up whose title names a segment type and wrestlers shows "Looks like a segment: Retirement · Saki Kashima" with **Yes, a segment**. Any card not yet logged has **Segment…** (pick the type, add or remove people). A marked card is "ready · segment" and saves with Confirm / Confirm all.
- **TV logger:** a SEGMENT · NOT A MATCH group at the top of the Match step. With one picked, Competitors needs only one person, Finish says a segment has no result, and the card preview shows the type. Picked by itself from the title only when the page has no line-up.
- **StarScope:** a segment's card shows its type where the event goes and "Segment" underneath; a Segments filter on All matches; segments show on wrestler pages but not as team matches.
- **Sheet script:** a save with a segment tag takes one side and no result; the list gives segments kind `segment` with their type. **Redeploy the script.**

## 2.95.0

- **Aliases must read as one name.** The sheet script refuses a spelling as a person's alias when it has a comma, slash, "&", "vs" or a leading number, match words (Match, Tournament, Round, 戦…), more than three words, or another person's name inside it. This stops misread lines like "2, Moneyball Tournament 1st Round Giulia" or "Itsuki Aoki Akira Kurogane" from being saved. Covers proposals (Fix a name, AI suggestions), auto-approved proposals (a refused one is marked rejected with the reason) and aliases sent with a save. **Redeploy the script.**
- **iPhone card check:** AI suggestions no longer offer such spellings as aliases; Fix a name shows the sheet's reason if one is refused.
- **TV logger:** picking the right person for a misread billed name no longer sends that name as an alias.
- Sheet cleanup (data only): two bad aliases removed; duplicate venues merged (Niigata Duo Cerezo → Duo Cerezo, Ryoguku Sumo-Hall → Ryogoku Kokugikan, EBARA WAVE Arena Ota → Ota City General Gymnasium, Aichi Chunichi Hall → Chunichi Hall, Aimesse Yamanashi Hall A → Aimesse Yamanashi) with their shows moved and aliases added.

## 2.94.0

- **iPhone card check saves a card in one request, in the background.** Confirm / Confirm all no longer save match by match (a read and a save each, plus a list refresh). The logger builds each save on the phone without reading the sheet (collect mode, venue from the Venue line), card check sends the whole card as one `vi_save_many`, shows "Saving to the sheet…" and lets you carry on; the sheet splits it into its tabs. Turned-down matches show the reason; one changes-only list refresh at the end.
- **Sheet script:** `vi_save_many`; each tab is read once per request and kept in step with its own writes (single saves on the TV get quicker too); a save marked `keep` for a match already logged only links the video (another version) and leaves its people, results and tags alone. **Redeploy the script.**
- **The card at the top of a show:** venue first, then each match's state, Confirm all and Next. Only matches that need a look are shown as cards (tap a row to open one, or Show all cards); when all are ready, no cards or pictures load.

## 2.93.0

- **iPhone card check: the card's order.**
  - The show header says which match is match 1 and how the order was set; **⇅ Reverse order** turns the card round (kept with the show on the phone).
  - The AI answer checks the order by the wrestlers: each match with two or more known wrestlers (logged ones by their saved names) is found in the answer. Same order: "✓ The answer has the matches in this order." Reversed or shuffled: "Reverse the card" / "Put the matches in the answer's order" to approve; line-ups from the answer then follow that order.
  - The prompt asks the AI to check the running order (opener 1, main event last; the site sometimes lists a show backwards) and lists logged matches with their names.
  - A logged match whose saved number no longer fits its place shows "Saved as match N" and **Save as match M**; Confirm all re-saves them. The logger takes card check's place for the match number when asked to (`reorder`).

## 2.92.3

- Sheet script, Ask Gemini: each model that doesn't answer is reported with Google's own message (a "not found" came back for a model the key can call). Models tried after `GEMINI_MODEL`: `gemini-2.5-flash`, `gemini-flash-latest`, `gemini-3.5-flash`, `gemini-2.5-flash-lite`. **Redeploy the script.**

## 2.92.2

- Sheet script, Ask Gemini: when no model answers, the error lists every model tried and why (not found / no quota), and the Gemini models the key can call, to put in `GEMINI_MODEL`. **Redeploy the script.**

## 2.92.1

- **iPhone card check, AI answers: line-ups for matches the site gave none.** Older shows' descriptions often carry no line-up the reader understands, so most matches had no names and the answer had nothing to fill. Each such match now gets "Match N line-up → …" from the answer (by its place on the card when the answer has as many matches as the site), and every wrestler in it the library doesn't know is offered as a new wrestler. Applied: new wrestlers first, then the line-ups (kept on the phone for Confirm), so a confirmed match saves with them.
- Sheet script, Ask Gemini: a model the key has no quota for (429) now falls back to the next model, as one it doesn't know (404) did; `gemini-2.5-flash-lite` is the last try. **Redeploy the script.**

## 2.92.0

- **iPhone card check: help from an AI for what the site doesn't say** (docs/CARDCHECK_PHONE.md).
  - A show header at the top: the name in English and as the site writes it, and the date.
  - **Copy AI prompt:** the show's name, date, venue and card, with unknown names marked, asking for the card from reliable sources as a JSON block. **Paste AI answer** reads it back.
  - **Ask Gemini:** the same through the sheet script (`vi_ai`), Gemini API with Google Search grounding; the key (`GEMINI_API_KEY`) stays in the script properties. Its sources are listed under the suggestions.
  - The answer becomes suggestions to approve, each untickable: a library wrestler for an unknown name (the site's spellings become her aliases), a new wrestler (with her Japanese name and the site's spellings), the venue (from the library or new, set for the whole show). Nothing is saved until Apply.
- Fix: "Match 1 of 9" was drawn in the site's text colour (black) on the phone.
- Sheet script: `vi_ai` (allowed with the card check key). Add `GEMINI_API_KEY` to the script properties, then **redeploy the script**.

## 2.91.9

- **iPhone card check, show lists:** each show's state in words: "Not started" (grey), "3 of 10 logged" (gold), "✓ All 10 logged" (green); "0 logged" read like a logged tag. The date and venue sit on their own line under the name. A year's shows run newest first by show date (the site lists them by when each was put up), and Next follows the same order.

## 2.91.8

- **iPhone card check: year lists.** The mobile search page reads its shows from `/user_api/contents` with `search[type]=set`, `search[category_ids][]=<year>`, `sort=di_s`, `order=d` (from the page report). The year chips now read that list, 20 shows a page, newest first; **Load more shows** reads the next page. Years kept empty on the phone before are dropped.

## 2.91.7

- **Fix (iPhone card check): every match "Couldn't read this page (HTTP 404)".** 2.91.4's fallback took video cards from elsewhere on the mobile show page (the site's newest videos, not the show's matches) and then asked for them as the show's match pages. It's gone: a show page without match links is always read from the show's own list (2.91.6). Show lists the phone kept from before are dropped.

## 2.91.6

- **iPhone card check reads shows from the site's own match list.** The mobile show page has no match links; it loads them from `/user_api/set/<id>/contents` (seen in the page report). Card check now asks that list once (all matches, `size=60`), and each entry's description already holds the line-up in both languages, so the matches are read from it with the TV's reader and no match page is opened: two requests per show (the show page and its list) instead of one per match.
- The year lists on the phone still need the mobile list's address: the page report on an empty year will show it.

## 2.91.5

- **iPhone card check: Copy page report.** The iPhone is sent the site's mobile layout, with no links to the matches (show 6962: 10 article cards, no video links; the desktop page has 24). When a show page or a year's list can't be read, a **Copy page report** button copies what the phone received as text (size, title, user agent, the first article cards as tags and attributes, attributes and inline scripts that name contents / set / video; query strings left out), to paste to Claude so the mobile layout can be read.
- A year whose list came back empty is read again next time instead of being kept for a day.

## 2.91.4

- **iPhone card check: show pages the phone is sent differently.** When a show page doesn't link its matches as `/set/<id>/contents/<video>`, the videos are read from the page's own article cards (related rows left out). When still nothing is found, what the phone received stays on screen: the address it ended on, the HTTP status, size, title, article cards, match links, scripts and the first video links.
- "Change the card check link" only shows for key problems, not for every error.

## 2.91.3

- **iPhone card check: setup check on screen.** When the sheet turns the key down, card check asks the script (`cc_ping`, answered without a key) and shows what it sees, kept on screen: the script version running at that address, whether `CARDCHECK_KEY` is found and its length, the length of the key typed on the phone, and whether they match (exactly, apart from spaces, apart from capitals, or it's the main key). Neither key is ever shown or sent back.
- Sheet script: keys are compared without surrounding spaces. **Redeploy the script.**

## 2.91.2

- **Fix (iPhone card check): setup.** The link box went empty after an error, so what was pasted couldn't be checked. Setup is now two boxes, kept as typed: the web app address (the phone logger's link works as it is; anything after `/exec` is left out) and the card check key. ⚙ reopens them with the address filled in.

## 2.91.1

- **Fix (iPhone card check): a wrong card check link could not be changed.** The link is now checked with the sheet as card check starts; a wrong one says what the sheet answered ("bad key", …) with **Change the card check link**, and the ⚙ button at the top opens the setup box at any time (Cancel keeps the old link).

## 2.91.0

- **Card check on the iPhone** (Safari bookmark; docs/CARDCHECK_PHONE.md). Tap the bookmark on any stardom-world.com page and card check opens over it as its own app: Started or a year's shows (Load more shows reads the next page only when tapped), a show's card as a feed of thumbnails, the Venue line (set once per show), people with ✓ / ?, Confirm and Confirm all, then Next for the next show in the list. It reads the site's pages from the phone, one at a time, 2 s apart, only for the cards you scroll to.
  - Fix a name: tap a ? name, search the library and pick her (the site's spelling becomes her alias) or add her as a new wrestler.
  - Runs the TV's own scripts underneath (match page reader, library, matching, faction pre-fill, the save), published beside it on GitHub Pages (`cardcheck/`, `scripts/publish_cardcheck.sh`).
- Sheet script: **`CARDCHECK_KEY`**, a second key for logging only (library, get, save, propose, cards, suggest, thumbs, translate, show venue). Add it in the script properties, then **redeploy the script**.
- Fix (TV): saving in the logger no longer throws away the TV's kept StarScope list. Since 2.88.0 the list is asked for by changes, and a missing copy turned every save in card check into a request for the whole list.
- Logger kit: wrestler search (`talents`), used by the phone's Fix a name.

## 2.90.1

- **Year list shows every show again.** 2.90.0's hiding of fully logged shows is undone: it read further pages of the year by itself, which would add calls to the site as more shows are logged. Fully logged shows are listed and marked complete, as before. The per-page counts (English and Japanese pages) stay.

## 2.90.0

- **Log a show, by year: English and Japanese pages counted on their own.** A match belongs to the show it was first logged from, so when both the English commentary page and the Japanese page of a show were logged, one of them showed "0 logged". Each show page now counts its own videos: from the page as card check read it, and from the page each video was saved from (new: saves send it, the sheet keeps it in `match_videos.set_id`, the cards carry it as `vs`).
- **Fully logged shows are left out of the year list.** When a page of the year leaves fewer than six shows, the next page is read by itself, one page at a time, 1.5 s apart.
- Sheet script: `match_videos.set_id` (added by itself) and `vs` on the cards. **Redeploy the script.**

## 2.89.0

- **Venue line in card check: see, set and save the show's venue in one place.** Every match (and the end of the card) shows a Venue line under the show's name: the venue with "✓ set for the show" or "✓ matched in the library", or the site's spelling in orange when it isn't known.
  - Left from Confirm reaches it. **Translate & add** (Japanese spellings) translates and opens a box with the English name to check or edit; **Pick from list** opens the same box empty; **Change** reopens it on a set venue. As you type, up to four venues from the library are offered ("Use this venue: …"), and "Save as a new venue: …" adds one (with the site's Japanese spelling kept as its Japanese name).
  - Choosing one saves it **to the show, once**: every match already logged shows it, every match saved after it gets it, and the site's spelling becomes an alias of the venue, so the next show there matches on its own. No match has to be opened or saved again for it.
  - The end of the card's warning now points to the Venue line.
- Sheet script: `vi_show_venue`; the shows tab gains an `updated` column (added by itself), so a show's venue reaches the TVs with the changes-only list. **Redeploy the script.**
- docs/DESIGN.md: card check's venue line and end of the card, with the venue line's smaller buttons as a recorded exception.

## 2.88.0

- **StarScope list: only what changed, one request at a time.** The TV used to ask the sheet for the whole StarScope list whenever its copy was 30 minutes old, and again after every save in card check, so a 10-match show rebuilt and sent the whole list 10 times; a slow or failing list was asked for again on every page.
  - The TV keeps the sheet's time of its last copy and asks only for what changed after it (matches saved or rated since, and the rest of their shows); the answer is merged into the copy it has, and cards the sheet no longer has are dropped. The whole list once a day, or when there's no copy.
  - After a save, card check asks for just those changes. Confirm all asks once at the end.
  - One request at a time across pages: while one is out, nothing else asks; a save made meanwhile asks once the answer is in.
  - After a failure, a pause before the next try (30 s, doubling up to 10 minutes). Try again on the error screen skips it.
- Sheet script: `vi_cards {since}`. **Redeploy the script.** An older script still works with this build (it just sends the whole list).

## 2.87.1

- **Fix: StarScope pages blank, StarScope filter button gone (since the 2.85.0 sheet script).** The sheet's card list read the teams and factions tabs again for every match with more than four wrestlers (every 6- and 8-person tag, since 2.85.0's multi-person names), four reads per match. With more shows logged, the list took longer than the app's 30 s wait, so no cards came and every StarScope page stayed blank. The tabs are now read once per list. **Redeploy the script** (this fixes 2.86.0 too, no new build needed).
- A StarScope page whose list doesn't come now says so on screen, with the reason and Try again, instead of staying blank.

## 2.87.0

- **Translate a Japanese venue.** When a match's venue isn't in the library and the site writes it in Japanese, the logger's Match tab shows **Translate & add** beside it: Google's translator (through the sheet script, new action `vi_translate`) puts an English name in the box to check or edit, and Send adds the venue. The proposal box for a new venue also has a **Translate to English** button. The new venue keeps both names: the English one you sent and the site's Japanese spelling, so later shows at that venue match it on their own.
- **Confirm all at the end of the card.** In card check, ▼ past the last match opens the end of the card: every match with its state (ready, logged, needs a look, not read yet) and **Confirm all (N)**, which saves the ready ones one after another, reading any unread match pages first (still one at a time, 2 s apart). A match whose names aren't all known is skipped and marked; Stop ends the run. A warning shows when the show's venue isn't in the library yet. When every match is logged, the Show logged panel opens as before.
- Sheet script: `vi_translate`, and a new venue proposed in English with the site's Japanese name keeps that name as `name_ja`. **Redeploy the script.**

## 2.86.0

- **Faction pre-filled from its members.** In the logger (and so in card check's Confirm & next), a side of two or more gets its Faction filled in when every wrestler on it is in the library and all of them are members of one faction in the factions file (the roster's, with its remote updates) at the match's date: the faction's founded to disbanded years, so a 2021 match can get Oedo Tai or Queen's Quest and a 2026 one H.A.T.E. or STARS. Only when exactly one faction fits, and only factions that are also in the sheet's factions tab (matched by name). A line-up that names its faction, "(STARS)", still wins; a side with a tag team (exact members in the teams tab) shows the team, as before; a match already saved keeps what was saved.
- **Card check shows it** above each side in its summary: "FACTION · STARS" or "TEAM · …", exactly what will be saved.
- **Multi-person cards:** a team or faction name stands for a side of two or more only; a lone wrestler on a side keeps her own name.

## 2.85.0

Built on 2.84.7. Needs the new sheet script (deploy a new version) for team names on multi-person cards.

- **Card check's Next show follows where you came from.** Opened from a year on Log a show: the next older show of that year that isn't fully logged, newest to oldest, then on into the year before (from the year pages the TV keeps; if it doesn't have the next page yet, that year's list opens). From Watched, not logged or Started: the next show in that list. The button names it: **Next: Tag League in Takasaki · 8 Nov**. Card check addresses now carry `&from=` (next, started, y2026).
- **StarScope pictures by row, loaded and let go.** On every StarScope page (Recently added, Top rated, All matches, Shows, Log next, Log a show, and a wrestler's or team's StarScope results): the first two rows at once, then always the row after the one with focus and the one before it; a row two or more above the focus drops its pictures and gets them back when it is one row above again. The wrestler/team results page used to load every picture at once.
- **Wrestler and tag team StarScope results are now every logged match** with that wrestler (or both partners on one side), the same as the StarScope page's wrestler filter; no longer only the ones the site's search would miss.
- **Multi-person StarScope cards** (more than two sides, or more than four wrestlers) try, in order, until the names fit: each side's team or faction name where it has one and its wrestlers where not; the same in smaller type (15 px); surnames for the sides without a team name (one-word ring names unchanged), normal then smaller; then "…". Up to three sides get a line each. The sheet now gives a team or faction name per side wherever a side has one (it used to give them only when every side had one, and only for 3+ sides); the logger's Preview card follows the same rules.

## 2.84.7

Built on 2.84.6. Sheet script only; nothing changes in the app.

- **`repairThumbSources()`** (run once from the Apps Script editor): card check saves made before the 2.83.0 script was deployed were marked "panel", as if logged while watching. It marks a match "thumb" when none of its videos was ever opened on a TV (no row in "videos") and none has a bell or end time; anything opened or timed is left as it is. Each change goes in "changes" (source "repair"), and it says how many it marked. Running it again changes nothing more.

## 2.84.6

Built on 2.84.5.

- **Pictures for card-check matches come back without reopening each show.** 2.84.4 only filled a missing picture when you opened that show in card check again. Card check keeps every show page it has read on the TV, pictures included, so now, whenever the StarScope list loads, any logged match with no picture gets it from those saved pages, sent to the sheet in one call; at most once an hour, and nothing is asked of the site. Shows card-checked on another TV fill in from that TV.

## 2.84.5

Built on 2.84.4.

- **Home is lighter while it sits there.** The site's own banner slider was hidden but kept running underneath, rotating out of sight and holding every one of its pictures, and the home page was searched every second, for as long as it was open, for that banner's slides. Now the slides are read until they have stayed the same for three checks in a row (30 s at most); then the site's slider is stopped (slick, Swiper or Owl, whichever it is) and taken off the page with its pictures, and the search stops. Our banner keeps rotating the slides it read, every 5 s, as before.

## 2.84.4

Built on 2.84.3. Needs the new sheet script (deploy a new version).

- **Pictures for shows logged with card check.** StarScope takes a match's picture from the sheet's "videos" tab, which only has videos you have opened; a match logged with card check was never opened, so its card and its show's poster had none. Card check now saves the picture with the match (new `thumb` column in match_videos, its heading added by the script), and StarScope uses it when "videos" has nothing.
- **Matches already logged without one** get theirs the next time you open their show in card check: the pictures come from the show page card check has already read, sent to the sheet in one call (`vi_thumbs`), so nothing more is asked of the site.
- **The StarScope button** (only what the site would miss) now also knows what the page of a card-check match says (new `site_text` column), so those matches aren't shown as missed when their names are in the site's text.

## 2.84.3

Built on 2.84.2.

- **"busy" when saving.** A save waits up to 25 s for the sheet's lock and then answers "busy". Every time the logger opened it also re-read the name library, and that read took the same lock, so in card check (an open and a save for each match) the two often met. Now: the script only locks a library read when there are approved proposals to apply (`scripts/video_index_log.gs`, needs the new deployment); in card check the logger re-reads the library at most every 10 minutes; and a "busy" save tries again by itself, up to three times (after 3, 6 and 9 s), saying so under the buttons.
- **Preview in card check's panel.** Its two cards now sit side by side at half width with the list under them, and Down from the tabs / Up from the buttons scroll any tab that has nothing to select and doesn't fit (also in the logger on a video page).

## 2.84.2

Built on 2.84.1.

- **Card check's Match type** showed the site's own title for the match ("◦Prologue Fight 1 - High Speed Championship Match"), which is only read, never saved, so it wasn't in Edit details to change. It now shows the type StarScope gives the match from its people, by the logger's rules: Singles match, Tag team match, 3-Way Battle and so on. The site's title is still there, on its own greyed **Site title** row, and the Suggested row wraps instead of cutting off.
- Titles that start with ◦ or • lose that mark, like the ◆ ● ○ marks already were.

## 2.84.1

Built on 2.84.0.

- **Card check venue.** The summary showed "? 高知・[CHRES] セリーズ体育館" while the logger showed Kochi Cerise Gymnasium: the site writes this show's venue as 高知・［CHRES］セリーズ体育館 but the venues tab has 高知・セリーズ（CHRES）体育館, so the straight match failed; the logger only had it because the show's venue was already saved. The summary now takes the venue the sheet already has for the show (from any logged match of it), and failing that matches with the bracketed part left out on both sides.
- **No more words split across lines** in card check (DATE showing "20 / 26", "THE T / ITLE"): the label column is narrower in the Match and Show boxes, values stay on one line (the venue may wrap), and "Suggested from the title" is now "Suggested".

## 2.84.0

Built on 2.83.0 (card check). Version code 529, past 528 on fix/login-lands-on-mypage.

- **Card check without the overlay.** Confirm & next saves without showing the logger: the button reads Saving…, then the next match comes up. Edit details and Add result & rating open the logger's tabs (Preview, Competitors, Match, Finish, Confirm) inside card check's right panel, as a solid panel, with the large thumbnail still on the left; Back closes them. A name not in the library on Confirm opens Competitors there too, and a save that fails shows the panel with the reason.
- The logger on a video page is unchanged (it still floats over the player).

## 2.83.0

StarScope card check (private builds with StarScope logging), the StarScope menu group, and Community in Matches. Built on main (2.80.3); the 2.81.0 and 2.82.0 script branches (reading the site from the sheet script) are not used: the site blocks the script.

- **Card check** (`assets/cardcheck.js`, new page `/mypage?tvscope=check&set=<id>`): log a show's card from its thumbnails and line-ups without playing anything. The show page is read once (kept a day); each match page is read one at a time as you reach it, plus the next one, at least 2 s apart. Nothing goes to the sheet's watch history. Left: the thumbnails large, ▲ ▼ moves between matches. Right: the watched line (from Log next's history), the people (✓ when the name is in the library, ? when not), match order, the site's match type, what the title suggests, and the show's date and venue. **Confirm & next** saves straight away when every name is known, otherwise the logger opens on People. **Edit details** and **Add result & rating** open the logger (Card / Finish) for that match; **Watch this match** opens the video page (no set page). A finished show gets a summary with Next show to log.
- **Logger** (`assets/indexpanel.js`): can open for a card-check match (no bell button, no Save-and-next), and saves those as `source: "thumb"`. On video pages nothing changes. `__tvIndexKit` gives card check the same library and name matching.
- **Video page reader** (`assets/videoindex.js`): set up on every page so card check can read fetched match pages (`__tvVixRead`); a video page's own reading and sending are unchanged.
- **StarScope page, Log a show tab**: Watched, not logged (Log next's list), Started (shows with some matches logged) and Year (the site's own show list for that year, a page at a time: the next page only when the last row has focus, each page kept a day). Every card opens card check.
- **Menu**: StarScope takes Community's place above My Favorites. Its flyout keeps the StarScope band from the Community flyout, then Log a show: up to four watched shows still to log, All shows to log, and By year (the four newest years, Earlier). The Community group is gone: **Most watched** and **Most favorited** are links in the Matches flyout beside Top rated (no Top 10 list or pictures, so opening the menu asks nothing of the site). Match types are unchanged.
- **Sheet script** (`scripts/video_index_log.gs`): `vi_save` takes `source: "thumb"`; a match already logged while watching keeps `panel`, and watching and saving a thumb match makes it `panel`. StarScope cards carry `x.tb` (1 for a thumb entry).

## 2.80.3

- Version code jumps to 526, past the builds already installed on the TVs (a local build had reached 525), so this branch installs over them. Nothing else changes.

## 2.80.2

- Tag League page: the Points check line is gone again (the points showed once the build was cleaned), and a team on 1 point reads "1 pt".

## 2.80.1

- Tag League page: a "Points check" line under the team count (stays on screen) shows which points years the page was given, this year's source and date, and how many teams matched, to find out why the points don't show on the TV.

## 2.80.0

Built on 2.79.3, so it includes everything up to there.

- **Tag League points:** the Tag League page shows each team's total points at the right of its row, sorted highest first in each block, with "Points as of <date>" under the team count. No numbers (and the old order) when the year has none.
- The points come with the daily file (`league.tag.<year>`, written by Muse like the schedule; see `docs/LEAGUE_POINTS.md`), so the app asks no site for them. The app has the totals after night 6 (15 Nov 2026) built in; the daily file's copy is used once it is as new or newer.

## 2.79.3

- **Phone logger no longer runs a timer on a video you've left.** The TV's playback notes to the sheet were sent once and never retried, so when the sheet was busy (a video opening sends several sheet calls at once) the note was lost: the phone then never heard that you left a video or started the next one, and kept counting on the old one. Now a note that doesn't get through is kept and sent again (after 3, 6, 12, 20, then every 30 s), one send at a time, and leaving a video sends anything still waiting along with the stop note. While a video plays on, the TV also sends a short "still playing" note once a minute. The phone (`scripts/starscope_phone.html`, also on the Pages site) shows **No word from the TV** after 2½ minutes without a note while it thought the video was playing, stops the timer at the last known place, and won't place a Bell or Finish tap in that state. Nothing changes on the TV screen. Both TVs need this build. No new requests to the video site; about one small sheet call a minute while a video plays.

## 2.79.2

Includes 2.79.1 (live row second tile, early PPV shows, roster `ppv` section) and 2.78.1 (Home shelf Recently Watched, no match number on StarScope video cards, phone Save check).

- **English show names in StarScope** (player title bar, Shows cards, Log next): the site names shows in Japanese only, and leaving out the Japanese in English mode gave names like "16 in MATSUYAMA-EHIME". Now a show on the schedule (same date; the city decides when there are two that day) takes the schedule's English name: the full one on the player ("The 16th Goddesses of Stardom Tag League Tournament in Matsuyama-Ehime"), the short one on cards ("Tag League Matsuyama-Ehime"). Older shows have the usual Japanese words turned into English first (第16回 → 16th, ゴッデス・オブ・スターダム → Goddesses of Stardom, タッグリーグ戦 → Tag League, レッドスターズ → Red Stars, venues and cities, full-width letters), then whatever is still Japanese is left out. The roster file's new `showWords` section adds or changes words with no new build (`docs/ROSTER.md`). Japanese mode is unchanged. No new requests.

## 2.79.1

- **Roster file `ppv` by date:** a key can now be a Japan-time date (`"2027-02-11": {}`) as well as an event id, so a PPV show can be marked before it is on the schedule. It applies to the Stardom show(s) on that day once they appear; an event id key wins over a date key.

## 2.79.0

Home page live row: two tiles, and PPV shows before Stagecrowd lists them.

- **Second tile:** when there is no PPV show to show, the slot beside the next-live tile now shows the live show after it (gold, same size and look, labelled **AFTER THAT · in …**). It steps aside as soon as a PPV tile has something to show.
- **PPV shows can be marked early.** A show marked as PPV but with no Stagecrowd page yet gets the PPV tile with its poster, **PPV · ON SALE SOON** and "Not on Stagecrowd yet". Its details page keeps the reminder and the playback test / sign-in steps; Buy and Watch appear once its page is known. A show with a known sale start now says "Sale opens …" instead of the sale end.
- **Roster file `ppv` section** (`docs/ROSTER.md`): mark a show as PPV, fill in its Stagecrowd details, or take a wrong mark off, with no new build. The daily file's own `ppv` entries still work the same and are merged first.
## 2.78.1

- **Fix: Recently Watched in the menu's Home shelf fell behind.** The shelf showed the sheet's list as last read (from the last home page visit), so videos watched since then were missing until the home page was opened again. Now each video page you open goes first on the TV's own list at once (kept beside the sheet's copy for a day, until the sheet has it), and the shelf, the home row and the Recently Watched page all read the two together. If the sheet's fresh list arrives while the shelf is open, the column is redrawn (unless it has focus). No new calls to the site or the sheet.
- **StarScope video cards:** no match number (Match x/y) under the names any more, everywhere the cards appear. Show cards, the card rail's running-order badge and the player's title bar keep theirs.
- **Phone logger, "Load failed" on Save:** the save had gone through, only the answer was lost on the way back. When that happens the page now reads the match back from the sheet and shows Saved if it's there with the same people; otherwise it says to tap Save again (safe to repeat). Copy `scripts/starscope_phone.html` to `starscope/index.html` on `gh-pages` (and the Apps Script `phone` file) for it to take effect; the Apps Script itself is unchanged.

## 2.78.0

- **Home shelf in the menu:** Main page on top, then three columns with the first three videos of **New**, **Recently Watched** and **Watch Later** (picture and title, plus View all), then **Video rows on the site**: every row the site's home page has, in three columns. Opening it asks nothing of the site: New and the row list are kept from the last home page visit, Recently Watched from the sheet (your build) or the home page's copy, Watch Later from My Favorites.
- Recently Watched stays on the home page as before (banner, live / PPV row, New, Recently Watched, Watch Later).

## 2.77.0

A lighter home page.

- The home page now draws the banner, the live / PPV row, the **New** row, then Recently Watched and Watch Later. The site's other rows (the big shows, years, English Commentary and so on) are no longer drawn there: that was a dozen rows of pictures the TV loaded and kept in memory on every visit to the home page.
- The menu's **Home** list still has every row the site's home page has, with its View All address, kept up to date on each home page visit. It comes from the same page load, so it costs no request of its own.
- Fix: the menu's Home list and the saved copy of the home page's account rows were both kept under the same storage name, so each could wipe the other (the Home list then fell back to five fixed rows). They now have their own names.

## 2.76.0

StarScope 3.0, first steps: reading StarScope no longer needs the private sheet. Nothing changes in your build, and public builds stay as they are until you switch StarScope on for them.

- **Three switches instead of one** (`docs/STARSCOPE_PUBLIC.md`): reading StarScope (cards, Shows, the player's fight card, card rail and Skip Entrances, Wrestlers Current / Past / Guests), logging (the logger, the phone link, Log next), and private sync (favorites, team lists, Recently Watched, the video log). Your build has all three, from the sheet. Other builds can now have reading.
- **The published StarScope file.** Builds without the sheet download `starscope.json` from GitHub with the schedule check (at most every six hours, with ETag; the last good copy is kept) and show StarScope from it, but only when the file says `"public": true`. StarScope's scripts are now in every build and stay out of sight until then. Log next stays in your build only, since it comes from your watch history.
- **Apps Script:** `publishStarscope()` writes the file to a GitHub repository (only when something changed), `setupPublishTrigger()` runs it daily, and `vi_public` shows the file without publishing it. The file holds the cards and the Wrestlers list, never a result, and nothing from your watch history, favorites or devices. Setup: create the `starscope-data` repository, a token limited to it, and three script properties, as in `docs/STARSCOPE_PUBLIC.md`. Then paste the script and publish a new version.
- README: the privacy note mentions the StarScope download.

## 2.75.0

- **Long lists (windowed scroll):** every card now knows which page of the list it came from. Once more than four pages are loaded, the pictures of cards more than two pages away from the one in view are let go: the card keeps its place, size and title, as a light placeholder, and its picture comes back as soon as it is near again. A long scroll no longer piles up hundreds of pictures in the TV's memory. A **PAGE chip** at the top right shows the page in view from page 2 on (grey "PAGE", gold number; hidden while the menu is open).
- **Home page:** the next-live / live tile and the PPV tile (or the next two live shows) now sit on a row of their own under the banner, with no heading. The first row of videos starts on the next line with only its videos and its heading. Up and Down move through it like any other row. The row disappears when there is no tile to show. Tile sizes are unchanged.
- **Video pages:** the site's own "Related Videos" label no longer shows above the rows under the player (it slipped through on pages with The card row).

## 2.74.1

Housekeeping, nothing changes in the app.

- A Python cache file that had been committed by mistake is removed, and such files are now ignored.
- README: "How it works" describes the app as it is now (asset scripts, bundled and downloaded data, docs), not a single file.

## 2.74.0

The app's layout timers rest when the page can't be seen. Nothing changes on screen.

- While a video plays full screen, or the app is in the background, these stop doing their work: the page-wide layout pass, the home grid and banner refresh, the banner rotation, the live and Up next tiles, the search-form sweep, and the category tab filter. They pick up again within a second when the page is back. The player's own timers (auto next, controls, stall check, keep-awake, StarScope) are not touched.
- The page-wide layout pass ran every 0.3 s on every page for as long as it was open. Now it runs every 0.3 s for the first 8 seconds while the page settles, then whenever the page changes (at most once a frame), with a check every second as a safety net.
- The player-focus check (every 0.15 s) no longer runs while the app is in the background.

## 2.73.0

Less work for the TV on every page load. Nothing changes on screen.

- The app's page scripts (about 1 MB in all) went into every page twice: when the page first showed and again when it finished loading. Each script already ignored the second copy, but the TV still had to read it. Now the second round only happens if the page doesn't have them yet (for instance when the first-show step was skipped).
- The script files are read from the app once and kept, instead of being read again (twice) on every page.
- The app's style script is built once (per language) instead of re-reading and re-encoding the logo and 28 KB of styles on every page.

## 2.72.1

- Tag team pages (private builds): videos from the team's saved list in the sheet open again, and the Menu button offers them for Favorites, Watch Later and playlists again. The sheet keeps only each video's number, title and picture, so those cards had an empty link: OK reloaded the team page and Menu found no video. The address is now built from the video's number.
- The Favorites pop-up from a team page video shows the match title alone (it took every word on the card, badges and date included).

## 2.72.0

Recently Watched from the private sheet, and fixes from the 2.70.1 TV test.

- **Recently Watched from the sheet (private builds).** The Recently Watched page, the Recently Watched row on My Favorites and the home page row now read the sheet's `videos` tab (newest first) instead of downloading the site's My page: one fewer request to the site on every home page and My Favorites visit. The list now covers what was opened in your private build, not what was watched on a phone or computer. A video opened again with nothing new on its page now updates its "last seen" in the sheet (at most every 10 minutes per video), so rewatches move to the front; before, a video was only written again after 30 days. Public builds read My page as before.
- **My Favorites and Recently Watched use the app page shell (private builds),** so the site's My page no longer shows behind them, and they use less memory. On the TV test, opening a video from My Tag Teams ran the TV out of memory (error report "PageProcessGone"), and the 2.68.9 recovery reopened the page you were on; that was the video "returning" to the team page.
- **Adding a video to the site's Favorites works from tag team pages, wrestler pages, My Favorites and the other app pages.** The site's favorites call isn't on My page, so it failed there. When it is missing, the app now opens a small site search page once in a hidden frame and uses the call from it.
- **Public builds:** the plain cover over My Favorites and Recently Watched now stays up to 6 seconds (was 2), until the app's page is drawn, so the site's My page no longer shows on a slow TV.
- **If the sheet can't answer** (no connection, or the script not updated yet), these pages fall back to the site's My page as before.
- **Apps Script:** new `vi_recent` and `vi_seen` actions. Paste `scripts/video_index_log.gs` into the sheet's Apps Script and publish a new version (Deploy > Manage deployments > Edit > Version: New version). Until then the app uses My page.

## 2.71.0

App page shell: six kinds of app-drawn page no longer load the site's My page underneath.

- Tag Teams, team pages, wrestler pages, Top Rated, championship pages and StarScope used to open `/mypage?tv...`, download the site's My page and draw over it. The app now answers those addresses itself with an empty dark page. The address is the same, so sign-in, saved data and Back work as before. One fewer request to the site per page, the page opens without waiting for the site, and there is no site page to flash.
- The shell includes the site's own style sheets and its own page translator, taken from the last real site page (`assets/shelllearn.js`), so the app's pages look the same and Japanese video titles are still turned into English. On a first launch, until a site page has been seen, the real My page is used as before.
- Side menu on these pages: the account name and its links are the ones remembered from the last real site page. A plain link opens its address; anything else (such as Log out) opens the site's My page, where it can be chosen.
- Adding a video to the site's Favorites from one of these pages opens the site's My page once in a hidden frame and uses the site's own call from it.
- Not changed, still on the real page (with the 2.70.1 cover): My Favorites and Recently Watched (they read the viewing history from My page), Community (it reads the site's search results), faction pages, Eras and Events.
- `SHELL_ON` and `SHELL_TRANSLATE` in MainActivity switch the shell, or its translator, off.

## 2.70.1

- App-drawn pages no longer show the site's own page (the Japanese My page, or a search page) for half a second before the app's page appears. Since 2.70.0 they have no transition screen, which uncovered that moment. The app now holds a plain cover in the page colour from the instant the site's page would show until the app's page is drawn over it (2 seconds at most), so the order is: the page you were on, a brief plain dark screen, the app's page. No wand and no Up next strip.

## 2.70.0

The transition screen between pages (not the app's loading screen) now follows the page instead of a fixed 5 seconds.

- Pages the app draws itself get no transition screen at all: My Favorites, Tag Teams and team pages, Top Rated, wrestler pages, championship pages, StarScope, Recently Watched, faction pages, Eras, Events and Community.
- Every other page: the screen lifts as soon as the first screenful is ready (`assets/pageready.js`): content in, the app's styles on, the English translation applied, the layout still for 350 ms, and the pictures in view loaded (it waits at most 2.5 s for pictures). A page that loads quickly, such as one opened before, shows it only briefly: at least 0.4 s, with a 0.3 s fade.
- It never stays longer than before: 5 seconds is still the limit, and PPV pages keep the fixed 5 seconds.
- A set page that jumps to its first match keeps the screen up through the jump.

## 2.69.0

One shared gate for every request the app's own scripts make to Stardom World (`assets/sitegate.js`). Nothing changes on screen.

- All of these now go through it: faction pages, championship pages, tag team pages, the extra searches behind category tabs, the next page of a long list, the menu's Top 10 and the Recently Watched read. One request at a time, at least 1.2 seconds apart, also across page changes.
- When the site answers 403, 429 or 503, every one of them stops for 10 minutes. Before, only faction, championship and tag team pages did; long lists and category tabs carried on.
- Long lists: a failed load of the next page now waits before trying again (10 seconds, doubling up to 5 minutes) instead of trying every second, and an error page is no longer read as the end of the list.
- Category tabs: a refusal ends the extra searches for that visit.

## 2.68.10

Safety settings of the built-in browser; nothing changes on screen.

- Certificate problems are no longer waved through on a real TV or Firestick: the page is not loaded. Before, only the PPV site was protected, so on an untrusted network the Stardom World sign-in could be read. The Android Studio emulator still proceeds (not on the PPV site). A TV whose date is badly wrong will now show the browser's error page until its clock is fixed.
- An https page can still show http pictures but can no longer run http scripts.
- Pages can only be granted protected video playback, never the camera or microphone (the PPV site already had this rule).
- Private builds: requests to the private sheet (video log, favorites sync, StarScope, the phone link) are only accepted while a Stardom World page is showing, not from Stagecrowd or an outside page.
- The browser can no longer read files on the TV (the app's own bundled pages are unaffected).

## 2.68.9

- The app no longer closes when the TV ends the page's process (usually low memory, for example after a very long list). It rebuilds itself and reopens the page that was showing; a second failure within a minute opens the home page, a third closes the app. Each time is sent as an error report ("PageProcessGone") with the page name, in builds with usage stats on.
- Leaving the app (Home, another app, TV off) now pauses the page: its video, its timers and, in private builds, the favorites sync checks. Everything carries on when the app is opened again. An overlay drawn over the app, such as a voice assistant, changes nothing.

## 2.68.8

- Translated captions are private builds only again. In public builds the captions button now only switches the player's own captions on and off (it says so when a video has none), and no build without the private branding folder calls the translator, for captions or for Japanese Home row titles. The switch for this existed but nothing checked it. Private builds are unchanged: Off, English, 日本語.

## 2.68.7

- StarScope cards: 3- and 4-way matches now use the same names as the match type list. Three teams of two is "3-Way Tag Battle" (was "3 teams of 2"); also 3-Way Battle, 3-Way Trios, 4-Way Battle, 4-Way Tag Battle, 4-Way Trios (3WAYタッグバトル etc. in Japanese). Five or more sides say "5-Way", and sides of different sizes or more than three per side keep "N teams of N". Same on the StarScope results, the logger's Card tab and the Apps Script cards.
- Same fix as 2.67.1, but built on the StarScope phone branch (2.68.6), so the phone logger keeps working. 2.67.1 was based on main, which doesn't have the phone link yet.
- Apps Script: kind() changed. Paste the script from this branch and publish a new version.

## 2.68.6

- StarScope phone logger now covers what the TV's logger does:
  - Competitors: tap a name for Pick the right name, Propose new, Move to side N or a new side, Remove. Each side gets Team (two or more people; worked out from the members like the TV, or picked, or proposed) and Faction (picked or proposed). Entry and elimination order, folded under the sides.
  - Match: venue (picked or proposed; a site spelling matched by hand is remembered), date with Day / Month / Year − and + and Back to the page date, as well as match number, title, competition, round, block and stipulation.
  - Finish: the result by name ("Momo Watanabe wins", a team's name when it has one) instead of Side 1 / Side 2, how it ended, and who got the fall (which sets the winner, as on the TV). Moments folded, the ones that give the result away only after Show result. The rating shows the average and how many ratings.
  - Name picker: wrestlers on this show and the ones you picked lately come first, everyone else as you type.
- Bell and Finish buttons each fill half the row.
- Not on the phone: the TV's Preview and Confirm screens and Save and next match (the TV decides what plays next; the phone follows it after a save).
- Copy scripts/starscope_phone.html to the gh-pages branch (done for this version); no Apps Script change.

## 2.68.5

- StarScope home screen icon fills its tile: larger icons (180, 192, 512 and 1024 px) and a web app manifest on the GitHub Pages copy, so iOS no longer shrinks it onto a white square. Remove the old icon and add it again to pick this up.

## 2.68.4

- StarScope phone logger now lives on GitHub Pages too (gh-pages branch, starscope/index.html, the same file as scripts/starscope_phone.html), with the telescope home screen icon. It talks to the sheet in the background the way the TV does, so Google's "Sorry, unable to open the file at this time" page can't appear, and it opens full screen from the home screen.
- The phone link is pasted once and kept on the phone; ?reset to paste a new one. The page holds no link and no key.
- Apps Script: a new pb_now action (what the TV is playing), for the Pages logger. Paste the script and publish a new version. The Apps Script page (?p=phone&k=…) still works as before.

## 2.68.3

- docs/STARSCOPE_PHONE.md: add the launcher to the home screen before pasting the link (afterwards it opens the logger straight away). No app changes.

## 2.68.2

- StarScope launcher for the iPhone home screen (telescope icon instead of a letter): a small page on the gh-pages branch, served by GitHub Pages at /starscope/. It holds no link and no key: you paste the phone link once, it stays on that phone, and the icon opens the logger from then on. ?reset to change the link. No app changes.

## 2.68.1

- StarScope phone page: no longer drifts around when dragged. The scale is fixed (no pinch zoom), the page only scrolls up and down, and the Match number row wraps instead of running past the screen edge.
- Browser tab icon: the StarScope telescope (scripts/starscope_icon.png, read from main once merged). iPhone home screen icons can't be set from an Apps Script page, so the home screen still shows a letter.
- Apps Script: paste the script and publish a new version (the phone HTML file changed too).

## 2.68.0

- StarScope on the phone (private builds): log the match the TV is playing from your iPhone. A web page served by the sheet's own Apps Script (no app to install): add it to your home screen. It shows what's on the TV and where it is, the competitors (names from the library, a search picker, Propose new), match number, title, competition, round, block, stipulation, the result (hidden until Show result) and your rating. Save sends the same thing the TV's logger saves.
- Bell and Finish are taps. The TV now sends the sheet a short note whenever playback changes (the page opening, play, pause, a seek or skip, buffering, speed, the end, leaving the page), with its clock time and the video position. The phone turns a tap into a place in the video from the last note before it, about 3 seconds after the tap so late notes are in. −1 s / +1 s to nudge.
- Notes only go out when something changes (quick skips go as one), never while the video just plays on, and only to the sheet. The new "playback" tab keeps the current video and the one before it; older notes are wiped when a new video starts.
- Ratings from the phone count as the TV's (same device), so they don't add a second vote. Finish, moments and the fall saved on the TV are kept when the phone saves.
- Apps Script: paste the script, add an HTML file named "phone" with scripts/starscope_phone.html, and publish a new version. See docs/STARSCOPE_PHONE.md for the phone link.

## 2.67.0

- StarScope Log next (private builds): a fifth tab on the StarScope page, "Log next · N", listing the shows you've watched but not finished logging, from the sheet's video log. Shows you've started logging come first, then the most matches watched, the most plays and the most recently watched. Dai Zero Time matches and backstage comment clips don't count, and fully logged shows never appear.
- Each show uses the same card as the Shows tab. What's logged is filled in; the rest is left as empty bars (main event, highlights). Watched-but-not-logged matches get a dashed gold square, and a line above the card says how many you watched, how many plays and when you last watched.
- OK on a card opens the first watched match that isn't logged, with the StarScope logger already open.
- Apps Script: a new read-only call (vi_suggest), no lock. Paste the script and publish a new version; until then the tab says Loading…. The answer is kept on the TV for 10 minutes.

## 2.66.1

- StarScope Shows: every show card now ends with the same row. Card size known: one square per match as before. Card size not logged: squares up to the highest logged match, then a "?". No match numbers at all: "7 logged · no match numbers yet" in the same place. A match numbered past the card size (5★STAR GP 2016, Match 7 of 6) now counts the card as that big instead of showing 0/6.
- StarScope page (Shows, Recently added, Top rated, All matches): pictures load a row at a time. The first two rows load straight away, and the next row loads when a card in the row above it gets focus, so a long page no longer asks for every thumbnail at once.

## 2.66.0

- StarScope Shows (private builds): a fourth tab on the StarScope page, and a "Shows ›" pill next to Recently added, Top rated and All matches in the Community menu. Every show with a logged match gets a poster card: the main event's picture, the date as a stamp, the venue, a telescope count (matches logged / on the card), the main event, up to three highlights (title matches, then finals and semis, then special rules such as Mixed Martial Arts, then tournament matches, then the opener) and the card as numbered squares (logged, missing, main event).
- Newest first, the latest fully logged show leads, wide, with its whole running order. Filters: Year, Venue, Complete only; sort Newest, Oldest or Most logged.
- A show whose main event isn't logged yet uses its highest logged match ("Match 9 of 10 · main event not logged"). A show with no card size shows how many matches are logged and no squares. The show's date is the one most of its matches have.
- OK on a show opens its first logged match, so it plays on in card order.
- Apps Script: vi_cards also sends each video's match, round, special rules and dark-match flag. Paste the script and publish a new version; until then shows still appear, but a match logged with more than one video counts twice and the highlights only find titles and tournaments.

## 2.65.2

- StarScope cards: a match logged with a rule that isn't already the kind of match (Mixed Martial Arts, Ladder, Cage, Loser's Haircut, No Disqualification) now says so. With no tournament or title, the rule is the card's heading ("Mixed Martial Arts match"), with the kind of match underneath unless it is singles. Under a tournament or title it goes in the footer ("Ladder match · Final"). Gauntlets, battle royals, rumbles and handicaps are unchanged, and High Speed isn't repeated under the High Speed title. Same rules in the Apps Script (vi_cards) and the logger's Card preview.
- Paste the script and publish a new version; TVs pick the new cards up within 30 minutes, or straight away after saving a match.

## 2.65.1

- StarScope player: no Japanese in the English title line or the row heading. The show's Japanese subtitle (〜しらんけどスターダム〜) is left out in English; Japanese keeps the whole name.
- StarScope player: the tiles in the card row use the same StarScope card as the StarScope pages (event, names, match number), in the same fonts, sizes and places. Only the date is left off, since the page already shows it.
- StarScope player: Skip entrances (the jump, and the Skip entrance offer) only when the video starts from the beginning. It now watches the first 2 seconds of playback before deciding, so a video that resumes part way, even one that shows 0:00 for a moment first, is left where it is.

## 2.65.0

- StarScope player (private builds), for videos logged in StarScope:
- Player bar: a bell button after Next, in the bar under the picture and in full screen. Up / Down on it picks Off, Skip entrances or Bell to bell in the same pop-up as the skip sizes; the choice is kept on this TV. OK on it jumps to 8 s before the bell. It is grey when the video has no bell time, outline when Off, filled for Skip entrances, filled with an arrow for Bell to bell.
- Skip entrances: when a logged video starts from the beginning, it jumps to 8 s before the bell, once per page. Never on a video that resumed part way, and never again after you seek back. A card on the full screen video shows the match and "OK to watch them" for 8 s (OK goes back to 0:00).
- Off: while the entrances play, the card shows the match with "OK · Skip entrance". A logged video with no bell time shows the match for 10 s.
- Bell to bell: at the match's end mark, an Up next card (bottom right) names the next match and counts down 5 s, then plays it (from 8 s before its bell). OK plays it now, Back stays on this match.
- Title above the player: match number, show, date and venue on a gold line above the names, with the event and a STARSCOPE mark on the right. Never the result.
- Row under the player: when the show is in StarScope it reads "Show · The card", opens at the match that is playing, and the tiles get MATCH numbers, Now playing / Up next / Not logged tags and the names in place of the site's title.
- Set order: two or more StarScope match numbers in a set now decide which way it runs (the set card says "Order from StarScope match numbers"). Your own Reverse Order choice still wins.
- The Apps Script's vi_cards now also sends the show, venue, bell and end times. Paste the script and publish a new version; until then the bell stays grey and the title has no show or venue. The TV fetches the StarScope list again once (new cache name).

## 2.64.0

- Wrestlers menu: three tabs, Current, Past and Guests, each with an icon and how many names it holds. Left and Right move between the tabs and show each list, Down goes into the names. Current keeps the portrait spotlight; Past and Guests have none and spread over five columns.
- Private builds: the sheet's talent tab decides who is where. The app's own lists stay the base, the sheet moves a name between them (Hazuki to Current, Yoko Bito to Past) and adds the names the app doesn't have; other names for the same person (HZK, Azumi) are left out. Past and Guests names show a small telescope with the number of StarScope matches they are in.
- Opening the menu checks the sheet again (at most once a minute) without waiting for it: the menu draws from the list kept on the TV and redraws in place, same tab and same name focused, if the sheet's list has changed. Public builds, and a private build before its first answer, show Current | Past as before.
- The Apps Script has a new read-only call (vi_roster) with no lock, so it never answers "busy". Paste the script and publish a new version; until then the Guests tab does not appear.

## 2.63.3

- StarScope logger: picking a different wrestler for someone already in the match now also replaces the name saved with her (the sheet's billed_name). It used to keep the first text, so a placeholder or a wrong first pick stayed in that column even though the right wrestler was saved. Saving again still replaces the whole match, as before.

## 2.63.2

- Community menu: the Top 5 shows the most favorited videos again. Opening the Community page (Most watched, All time) was saving its list over the menu's Top 5; now only the Most favorited, All time list does. The old saved list is dropped.
- Community menu: StarScope card names are 16 px and stop at two lines in the menu (the StarScope page still shows them in full), so the Top 5 and the Most watched / Most favorited links fit on screen.

## 2.63.1

- Community menu: the StarScope cards show the whole picture (16:9) instead of a strip cut from the middle.
- Community menu: Recently added, Top rated and All matches are plain menu buttons (dark, gold border when focused); none is orange any more.
- Community menu: the StarScope telescope and wordmark are a button to Recently added, and Down from Open Community lands on it.
- Community menu: the Top 5 is three columns: the #1 picture, then 2 to 5 and View all, then Most watched and Most favorited. The By year, Collections and Build a chart links are gone from the menu (they are still on the Community page). Everything fits without scrolling.
- StarScope page: Back closes an open filter list instead of leaving the page.
- StarScope pages: Left in the open menu puts the menu away; it used to reopen straight away.

## 2.63.0

Private builds only:
- StarScope page, drawn by the app: `/mypage?tvscope=recent`, `top` or `all`. Header with the telescope, wordmark, tagline and how many matches and wrestlers are logged; tabs Recently added (newest saves first), Top rated (average stars, with a ★ 4.7 · 3 badge), All matches. All matches has the main filters (All, Singles, Tag, Multi-team, Title matches, Tournaments) and, under More, Wrestler, Team or faction, Year, Tournament, Title, Rating and Sort. Every filter is built from what has been logged in StarScope: a main filter only shows when some match fits it, a More filter only when it has values, and each list shows only the values left by the other filters, with how many matches each has. D-pad moves to the nearest button or card; Left from the left edge opens the menu; Back closes a filter list.
- Community menu: a StarScope band at the top with links to Recently added, Top rated and All matches and the three newest StarScope matches as cards; the Top 5 (with the #1 picture) and the chart links sit below as before.
- Top rated counts a match from 1 rating for now (one TV); this should go up to 3 when StarScope is public.
- The Apps Script has changed (the card list carries what the page and filters need); paste it and publish a new version. Until then the page is empty.

## 2.62.3

Private builds only:
- StarScope logger, Match step: new MATCH ON THE CARD line under the date, the match number and the show's total, each with − and + (0 is the dark match). It starts from what was saved, else the show's video list, else the page; it is what is saved, and it fills the Match number tick on Preview and the card.
- Tagline: "Map all the Stars in the World".

## 2.62.2

Private builds only:
- StarScope logger header: the tagline is back beside the wordmark, now "Map all of the Stars in the World"; the video's title and the date and show line under it are gone, so the tabs sit right under the wordmark.
- After Save (or Looks right · Save), the logger shows Saved for a moment and closes by itself. If the save fails it stays open with Not saved and the reason.

## 2.62.1

Private builds only:
- StarScope cards, big matches: more than two sides (or a gauntlet, battle royal or rumble) show team or faction names when every side has one, otherwise the first wrestler of each side and how many more ("Saya Iida +2 · Lady C +2 · …"), at most four sides then "+N more teams"; never more than four lines, and names only wrap between words. The kind of match says what it is: "6-team gauntlet · 3 per team", "6 teams of 3", "10-woman battle royal", "2-on-3 handicap"; under a tournament or title it goes in the footer. Same on the StarScope results and in the logger.
- Logger: Card is now Preview; the tagline next to the wordmark and the video number and version in the facts line are gone; the logger sits lower, clear of the page title behind it; the panel is darker at the top and clearer towards the bottom (74 % → 46 % → 10 %).
- The Apps Script has changed; paste it and publish a new version.

## 2.62.0

Private builds only:
- StarScope logger reorganised as a flow, keeping every field: it opens on the Card (the site's card now beside the StarScope card, and what was found in the video), then three steps, Competitors, Match and Finish, then Confirm. Each step shows a gold tick once it has what it needs, and they can be done in any order. The bell button stays first, as before.
- Competitors: the sides as before, with entry and elimination order folded under them (was on Marks).
- Finish: result, finish and fall as before, then Moments folded (was its own tab) and a star rating out of 5.
- Confirm: one line each for Competitors, Match, Finish (result hidden) and the bell times, each with Change, next to the new card; Save and Save and next match.
- Header shows the StarScope wordmark and "Help everyone find every match."
- Star ratings: your own rating is kept per device, and the logger shows everyone's average and how many ratings there are. New ratings tab in the sheet.
- The Apps Script has changed; paste it and publish a new version.

## 2.61.0

Private builds only:
- StarScope logger: new Card tab, last in the row. It shows the video's card as the site shows it now (picture and the site's title) next to the StarScope card made from what has been filled in so far (event or title, the wrestlers with vs, block and round, match number and date: the same card as the StarScope results), and a short Filled in list (names, event or title, block or round, match number, date) with a gold tick for each part that is done. It changes as the other tabs are filled in.

## 2.60.2

Private builds only:
- StarScope logger: the save button reads Save (was Looks right, save). Pressing it shows Saving… then Saved (Linked for another version of a match already logged) on the button itself, back to Save after 3 seconds, instead of a line of text under the buttons. If it fails the button reads Not saved and the reason stays under the buttons.

## 2.60.1

Private builds only:
- StarScope logger about 20 % more see-through: the panel fades from 55 % at the top to 16 % at the bottom (was 68 % throughout), so the names on the video's on-screen graphics show through the lower part; the dim over the whole screen fades out towards the bottom; buttons and text boxes 48 % (62 % focused); pop-ups 69 %.

## 2.60.0

Private builds only:
- StarScope logger: buttons and the text boxes are see-through too, a little darker than the panel (black at 60 %, 78 % when focused) so they still stand apart from it. Chosen chips (orange) stay solid.

## 2.59.13

- Main was merged with 2.59.11 under the 2.59.12 number, so the measurement lines were still in it. This takes them out (the 2.59.12 change), from main.

## 2.59.12

- Private builds: the measurement lines under the player bar are removed (2.59.11 confirmed the bar now meets the picture).

## 2.59.11

- Bar under the picture: it now sits on the page itself, placed exactly under the picture, with a bar-sized space kept in the page so the rows below stay where they were. The 2.59.10 measurements showed the bar's top 12 px was not covered but cut off: the bar lived inside one of the site's boxes, which starts 12 px lower and hides anything above its edge.

## 2.59.10

- Bar under the picture: drawn on top of the site's boxes around the player. Those boxes reach about 12 px below the picture and were painted over the top of the bar, which is the page-coloured strip between picture and controls. The black extension added in 2.59.5 is removed (it never showed).
- Private builds: the measurement lines now look just below the bottom of the picture as well, to confirm.

## 2.59.9

Private builds only:
- Under the player bar, a few lines of measurements for now: what is on screen just above the bottom of the player (where the strip shows) and the boxes around the player, to photograph.

## 2.59.8

- Video page: the whole picture shows. The site's box around the player is shorter than the player and was cutting off its bottom; it no longer hides any of it, and the control bar sits right under the full picture (moving down when it needs to, not only up).

## 2.59.7

- Bar under the picture: lines up with where the picture is actually cut off. The player's wrapper on the site is shorter than the player and hides the bottom of it, so the bar was sitting under the hidden part, with a strip of page between. It now moves up to the wrapper's edge.

## 2.59.6

- Design notes only: the player bar's #020305 is recorded in docs/DESIGN.md. No change in the app.

## 2.59.5

- Bar under the picture: its black now reaches up behind the bottom of the picture, and the player frame itself is black, so no grey page colour shows between the picture and the controls. The bar is solid #020305 (the same colour its 80 % black gave on the navy page).

## 2.59.4

- Bar under the picture: 52 high (was 64), so the icons and time sit right under the picture. The measurements showed the bar already touching the picture; the space seen was the bar's own empty top, which the icons (smaller than the old boxed words) left showing. The measurement line from 2.59.3 is gone.

## 2.59.3

- Full screen bar: the dark backing now fades in from clear at the top instead of being one solid band, so the picture shows above the controls.
- Captions: the choices line that appeared when the button was pressed (2.59.2) is gone; the box still reads EN or JA.
- Bar under the picture: if the player shows the video letterboxed inside a taller frame, the bar now lines up with the bottom of the picture rather than the frame. Private builds show a line of measurements under the bar for now, to photograph if a gap is still there.
- Menu, Wrestlers, PAST: no spotlight on this tab (past wrestlers have no photos), so the names use five columns. Private builds also list everyone the match index knows who is not a current wrestler (names added through StarScope), and their wrestler pages open.

## 2.59.2

- Full screen bar: the telescope (Index) shows again, and the skip buttons no longer show "-30s" / "+30s" text beside their icons after the skip size changes.
- Captions button: the box reads EN or JA while those captions are on (CC when off or showing the player's own), and pressing it shows every choice above the bar for a moment with the current one in gold: Off, English, 日本語.
- The bar under the picture keeps checking that it sits right against the picture, so a page that moves after it has loaded no longer leaves a gap.

## 2.59.1

- Community menu: the Top 5 is now Most Favorited, all time (was Most Watched), and View all opens the all-time Most Favorited chart.

## 2.59.0

- Video player controls are icons instead of words, under the picture, in full screen and on PPV shows: no box around a button; the icon is white and turns gold when focused. Skip back and forward show their skip size inside the arrow; quality and speed show the current setting as a small badge; captions (full screen) fill in when on, and on PPV shows the same box reads EN or JA for the commentary.
- New Previous and Next buttons (not on PPV shows): they open the video before or after this one in the list under the player, the same list the automatic next video uses. They are always there and grey out when there is no video that way, so nothing moves.

## 2.58.2

- Video options pop-up on wrestler pages: Up and Down move through its buttons again instead of being taken by the page behind it. The same fix is on tag team, Top Rated, championship lineage and StarScope results pages.

## 2.58.1

- Video options on a card in a show's video list (under the player): Add to Favorites now adds that video to the site's Favorite Videos (it was sending the show's number instead), and the menu offers Favorite Matches for a single video instead of Favorite Shows.

## 2.58.0

- Google TV's own screensaver (ambient mode) can now start while the app is idle. The app keeps the screen on only while a video or PPV stream plays, and for 30 seconds after it stops or pauses; after that the TV's usual screensaver timer applies.

## 2.57.0

Private builds only:
- Logger additions (+ and Propose new) skip approval: the name, venue, team, faction or option goes into the library at once and is filled in where you asked for it. They are still recorded in `proposals`, marked applied with the note "owner build". Other senders still wait for approval.
- The Apps Script has changed; paste it and publish a new version.

## 2.56.2

Private builds only:
- StarScope results: Left from the first column opens the slide-out menu, and the menu keeps its own keys while open.

## 2.56.1

Private builds only:
- StarScope button: an older saved match list no longer hides it for up to 30 minutes, and a page that keeps changing can no longer hold it back.

## 2.56.0

Private builds only:
- StarScope button (the telescope) at the end of the quick filter bar on wrestler and tag team pages. It appears only when you have logged matches the site's search would miss, and opens them newest first in the StarScope card design. Team results need both partners on the same side.
- The Apps Script has changed; paste it and publish a new version.

## 2.55.1

Private builds only:
- Video cards across the app are back to the site's titles and date badges. The StarScope card design is kept for the StarScope filtered results only.

## 2.55.0

Private builds only:
- StarScope video cards: a logged video shows its event, the wrestlers, then block, round, match number and date, instead of the site's title. Results are never shown; videos not logged are unchanged.
- The Index panel saves a video's place in its set, for Match 3/10.
- The Apps Script has changed; paste it and publish a new version.

## 2.54.1

Private builds only:
- Index panel picker: the N tab opened the # list, so wrestlers starting with N could not be found.

## 2.54.0

Private builds only, Index panel:
- Team and Faction buttons on each side of the People tab. Known partners fill in the team; the page's bracket fills in the faction. Choose another, none, or propose a new one with +. A new team proposal keeps its partners.
- The Apps Script has changed; paste it and publish a new version.

## 2.53.0

Private builds only, Index panel:
- The result moved to the Finish tab with how it ended and who got the fall, behind one Show result button. Choosing who got the fall sets the winning side.
- Propose buttons are now a + button.

## 2.52.1

Private builds only:
- The telescope no longer appears in the full screen bar on pay-per-view pages, which have no Index panel.

## 2.52.0

Private builds only, Index panel:
- Bell button first on the panel, focused as soon as it opens and usable while the rest loads: press at the start and end of the match. The time comes straight from the player and is kept on the TV until saved.
- Remote arrows now follow the screen's rows, top to bottom, on every tab and pop-up.
- The name, venue and option lists refresh each time the panel opens, so sheet changes appear without waiting an hour.

## 2.51.0

Private builds only:
- The telescope is also in the full screen bar. Pressing it leaves full screen and opens the Index panel over the video, which keeps playing.

## 2.50.0

Private builds only, Index panel:
- "+ Propose new" on every Match, Finish and Moments list, and in the wrestler and venue pickers, with a text box using the TV keyboard. Proposals appear as choices once approved in the sheet.
- Match tab: venue for the show, matched automatically from the site's text and changeable from the list; date control for when the page is wrong. A corrected date stays through later saves.
- The panel is see-through, so the video stays visible behind it.
- The Apps Script has changed; paste it and publish a new version.

## 2.49.0

Private builds only, Index panel:
- New tabs beside People: Match (title, competition, round, block, stipulation), Finish (how it ended, who got the fall), Moments, and Marks (bell and match end from the player position, entry and elimination order for matches with three or more sides).
- Match details are pre-picked from the video title, and those not looked at are saved as suggestions.
- Finish, and moments that give away the result, stay hidden behind Show result.
- The Apps Script has changed; paste it and publish a new version.

## 2.48.0

Combines every line of work so one build has it all: the public wrestler pages and Titles & tournaments branch (its own 2.47.1), and the match index, Star Watcher telescope, portrait G, star backdrops and schedule fixes. The version code is above every earlier build so it installs as an update.

## 2.47.2

- The nightly GitHub schedule job no longer runs on its own. The Muse daily file carries the schedule; the job can still be started by hand.

## 2.47.1

- Nightly GitHub schedule job: when the site's schedule pages can't be read or show no events, it keeps the last good schedule, finishes without failing and leaves a warning saying why. The Muse daily file is what's keeping the schedule current while the site's English pages are gone.

## 2.47.0

Includes the 2.45.0 match index, 2.46.0 and the debut and Tag League faces branch, which had also been numbered 2.45.0.

Private builds only:
- Star backdrop behind wrestler portraits on wrestler pages, tag team pages, My Favorites (wrestlers and tag teams) and Tag League rows. Portrait sizes and page layouts are unchanged. The 38 px Tag League circles use the night sky colour and glow, without individual stars.
- A wrestler without a transparent cut-out keeps the photo shown before.

## 2.46.0

Private builds only:
- The Index button under the player is now a Star Watcher telescope on a tripod, aimed at one star.
- Menu Wrestlers spotlight: the wrestler is shown in a realistic star field with warm light behind her. Her face and upper body stay sharp and she fades out in a circle, with no box around the picture.
- The photo script now also makes transparent cut-outs (wcut_<name>.png). A wrestler without one keeps her dark-backdrop photo inside the same fade.

## 2.45.0

Private builds only:
- Index button in the bar under the player opens a panel showing who the page says is in the match, side by side. Each name is checked against the approved library in the sheet. Partners share a side; any number of sides.
- D-pad only: OK on a name changes, moves or removes it, or proposes a new one. No typing. Results stay hidden until opened. "Save and next match" walks through a whole show.
- Saving writes to the sheet's new match tabs. The same people on the same date link together as versions of one match (English commentary, digest).
- Video page reader: Japanese line-ups without spaces around VS, 《Champion》 and <Challenger> marks, full-show descriptions, English date lines, English Commentary pages and show names with a sponsor's year are now read correctly. Pages also record their version (jp, en, digest).
- The Google Apps Script has new actions; paste it and publish a new version (docs/MATCH_INDEX.md).












## 2.47.1

- Titles & tournaments in every build: the Championship, 5★STAR GP, Cinderella Tournament and Tag League match types in the Matches menu, the tabs on tag team pages and on the search-page wrestler view, belt and year categories and single-match searches (no whole-show sets) are no longer private-only. The checks behind them (title rules, debut, title records) run in every build.
- Debug panels (category tabs, team and wrestler pages) and the sheet logging stay in private builds only (new AndroidHost.debugOn()).

## 2.47.0

- Wrestler pages (all builds): every wrestler link opens the app-drawn wrestler page with its tabs (All Matches, Championship, 5★STAR GP, Cinderella Tournament, Tag League, More), single matches only and the debut and title-record checks. The debug panel and the sheet logging stay in private builds.
- Wrestlers menu spotlight (all builds): the three columns and the portrait on the right are in public builds too, with initials instead of the private photos. The debut date now shows under the faction name.
- Matches menu: the era cards under TOP RATED are gone (they no longer fit with Titles & tournaments); Overall and By match type stay, and the Top Rated page still has By era.

## 2.46.2

- Splash logo: transparent background, so it sits on the navy splash instead of in a black box. The generic logo here; the private build's logo (branding-private, not in git) was converted the same way on the build machine. All builds.

## 2.46.1

- One background colour everywhere: the app-drawn pages' navy (#0B1118) replaces black on the reskinned site pages (search results, show and video pages, sort bar, footer, page title band, player bar), the sign-in page, the loading screen between pages, the splash and behind a loading page. Black stays only behind full-screen video. All builds.
- Private builds: every wrestler link opens the app-drawn wrestler page (Wrestlers shelf and list, My Favorites, the member buttons on team pages); the test entry is gone. More on that page still opens the site's search with the full filter bar. Public builds keep the search page for now.

## 2.46.0

Private builds only, test:
- New app-drawn wrestler page, tried from one entry first: "Rian · new page (test)" at the top of the Wrestlers shelf (and the Wrestlers list) opens `/mypage?tvwr=Rian`. The app draws the whole page like a tag team page: the same header (photo, faction, debut, titles, favorites), the category tabs, and one grid of the app's own video cards with dates. The search page wrestler pages are unchanged.
- Each tab runs its searches in the background, 3 s apart, with the 7-day saved copies tag team pages use, and keeps a video only when it passes the tab's title rule and the wrestler checks (debut; Championship: their title record). The extra 5★STAR GP search ("5★STAR") joins the same list, newest first. On opening a tab it reads pages until there are 8 videos or 3 pages; after that one page at a time as focus reaches the last row or the More tile.
- More opens the site's search for the wrestler with the full filter bar showing. Debug panel under the grid and each page sent to the sheet (page "wrestler-app").

## 2.45.3

- Wrestler pages: one left edge for everything, like tag team pages. The header (faction, titles, MATCHES, tabs) and the category debug panel now line up with the first video showing, measured on the page, instead of copying the filter bar's margin (the bar is hidden behind More with the tabs, and the site's grid is inset from the header's block). Re-measured as videos load; a focused, enlarged card isn't measured. All builds.

## 2.45.2

- Design reference: the two Tag League block colours are listed as tokens in docs/DESIGN.md and the design audit (no app change beyond the version).

## 2.45.1

- Wrestler pages with the category tabs: the header and tabs line up with the videos again. While the filter bar was hidden behind More it was measured with no position, and it and the header got the first video's whole distance from the screen edge, so the header sat to the right of the videos. The bar is only lined up while it shows, and only to a video that is showing. All builds (the private build shows the tabs).
- Tag League page: the Blue Goddesses and Red Goddesses headers are blue and red (bar and name). All builds.
- Private builds, category tabs: an undated video's upload date is now read from the thumbnail however the site draws it (inline style, a style set later, or an image), and the card waits up to 2.5 s for its thumbnail before it is judged. When no upload date can be read the card is kept and logged as "[no upload date]" in the debug panel and the sheet.

## 2.45.0

- Wrestler pages: a DEBUT fact (date) after FACTION, from the debuts list (the roster file now has 40 wrestlers' official debut dates). All builds.
- Tag League page: each row shows the two wrestlers' circles (photos in private builds, initials otherwise), like the team page. All builds.
- Video cards no longer dim or lift under a resting pointer. A card could stay darkened while not in focus (the same cause as the dimmed menu row fixed in 2.15.2); focus is shown by the gold ring only. All builds.

## 2.44.5

Private builds only, fixes 2.44.4:
- The checks now run on the first page of a wrestler's category tab too. In 2.44.4 the first page was judged before the wrestler page's record had loaded, so none of it was checked.
- Championship tab: an undated title match (old numbered titles, English commentary copies) is kept only when one of the wrestler's matches for that belt is in the 45 days before the video was uploaded (upload date from the thumbnail address).

## 2.44.4

Private builds only (wrestler and tag team category tabs):
- Championship tab on wrestler pages: a title match is kept only when it is on the wrestler's record in that belt's title history (won, defended, or challenged, a day either side). An undated one is kept when they have some match for that belt on record. Titles without a history in the app (CMLL, POP and so on) are kept only when the title names them. NEW BLOOD tag has no full defence list, so those stay.
- The wrestler's record now includes their challenges (the match where they took the belt, and defences against them), and tolerates an extra word in a name in the title history ("Rian Hinata" in the daily file).
- New `debuts` list (bundled, and the roster file can add more): category-tab videos dated before a wrestler's debut are left out. Undated ones are judged by a year in the title, then by the upload time in the thumbnail address. Team pages use the later debut of the two. Rian's debut is set (30 Mar 2024).
- Team Championship tab: an undated Goddess of Stardom title match is left out when the pair has no Goddess title match on record.
- Why each card was left out is shown in the debug panel and sent to the sheet.
- Fixed name typos in the bundled Artist and Future title histories (Kikyo Furusawa, Rian).

## 2.44.3

Private builds only:
- Championship lineage pages: "All … matches" now opens the same belt search as the Championships menu (site category for World, Wonder, High Speed and IWGP; keyword plus the title rule for the rest) with single matches only, so whole-show sets and LIVE items no longer appear.
- Lineage reign lookups, wrestler links (menu current and past, My Favorites, team member buttons), faction home links and the team "more tag matches" link all ask the site for single matches only.

## 2.44.2

- Category debug panel (private builds) moved below the video grid, after Back to top, on search result pages; it was between the filters and the videos. It still shows the same lines and still writes each search to the sheet's debug tab. Tag team pages already had it below the grid.
## 2.44.1

From the 2.44.0 test and the sheet's debug rows (AZM, Rina, Suzu Suzuki & Mei Seira, Momo Watanabe & Utami Hayashishita).

- Extra searches' results (5★STAR for the GP tab and the like) go in their own grid right after the site's list, with the same look. Added into the site's list, they were dropped when the site redrew it: Rina's 5★STAR GP 2026 final was found (it's in the sheet) but never showed.
- Back to top: centred, and only shown when more than four videos are showing (search pages and team page tabs).
- After choosing a filter: the page opens just above the MATCHES header with the control that was used focused, that filter button if it came from the filter bar, else that tab. It stops adjusting once you move.
- Rules (also in the roster file): Championship leaves out tournament matches billed as a "Championship Match" (CINDERELLA TOURNAMENT 2026 ~Championship Match~) and anything 5★STAR GP; 5★STAR GP leaves out "special single matches" on GP shows.
- Team pages: whole-show uploads ("2021/11/14_第11回…タッグリーグ戦～最終戦") never count as a team's match (they were showing on the Tag League tab). The Tag League tab's debug row lists only what goes in that row; title matches its search finds are noted as going to All Tag Matches.
## 2.44.0

Private builds only. Uses the site's own search filters (found by Ryan): q[type] (single video or set) and q[category_id] (one per search, together with the keywords).

- Every search the app makes (filter bar, wrestler and category tabs, extra searches, menu searches, tag team pages) adds q[type]=single, so sets (whole shows) are left out by the site instead of after loading. The title rule for date_underscore show videos stays for older uploads posted as single videos.
- Championship filter: World of Stardom (31), Wonder of Stardom (32), High Speed (33) and IWGP Women's (43) search the site's category for that belt (championships.json "category") instead of the belt's words, so the list is that belt's title matches exactly. Other belts keep their words and title rules.
- Year filter: searches the site's category for that year (2026 = 51 … 2011 = 3, match_types.json siteCategories) instead of adding the year as a word. When a belt category is already in use, the year goes back to being a word (one category per search).
- No flash at the end of narrowed lists: a card stays invisible (its place kept) until the title rule has judged it, and new cards are judged as soon as they arrive.
- After choosing a filter or a tab, the new page opens at MATCHES with that tab (or the filter bar) focused, instead of at the top of the page.
- Back to top: a button after the last video on search result pages (Down from the last row reaches it once every page is in) and after a finished grid on tag team page tabs.
- Wrestler pages: Down from the tabs goes to the first video that is showing (it could pick a hidden one and get stuck, as on Starlight Kid's Championship tab).
- Championship rule: "next challenger team" matches (次期挑戦チーム決定) are left out too.
## 2.43.3

From the first rows in the sheet's debug tab (Saya Kamitani, BMI2000, wing★gori). Private builds only.

- Category rules (`match_types.json`; also sent to 2.43.x builds through the roster file):
  - Whole-show videos are left out of every category: titles that start with a date and an underscore ("2021/9/20_5★STAR GP 2021", "2021/11/14_第11回 ゴッデス・オブ・スターダム～タッグリーグ戦～最終戦") or say Day-1 / Day-2.
  - Cinderella needs "Cinderella Tournament" / シンデレラ・トーナメント: CINDERELLA SUMMER TOUR, Road to TOKYO DREAM CINDERELLA and its 前哨戦 were being kept.
  - 5★STAR GP leaves out anything mentioning Cinderella.
- Team pages: Tag League rounds without "tag" in the title (ブルーゴッデス代表決定… 決勝トーナメント) now count as 2-on-2; they were left out of the Tag League tab.
- Team Championship tab: a dated Goddess of Stardom title match is kept only if the title history has this pair in it on that date: as champions, as challengers (another champion's defence against them) or in the match where they lost the belts. Matches of the right belt but other teams were being kept (search words match any video naming both wrestlers). NEW BLOOD tag has no defence list, so those stay. "Title matches on record" now counts their challenges too.
## 2.43.2

- Flashing at the end of narrowed lists: cards that don't fit the title rule are now hidden instead of removed. The site's own list code was putting the removed cards back and the filter took them out again, over and over (no requests, just redrawing). Hidden cards stay put, so nothing is redrawn; the page loader still skips them when it checks for repeats.
- Category debug line now starts with "Site searches on this page: N", counting every search request the app makes on that page (the page's own load not counted), so a loop would show as a climbing number.
## 2.43.1

- Videos flashing at the end of a category list: the title filter removed cards that didn't fit, which left the page short, so the page loader fetched the next page, and the next, about once a second without end. While a list is narrowed by title (category tabs and the match types with title rules), the next page now loads only after a key press, one page per press.
- Wrestler pages: Up from the first row of videos goes back to the tabs when the filter bar is hidden behind More (it was trying to reach the hidden filter bar and stopped).
- Category debug line: shows the sheet status from the start ("sending after the searches", then "sent to the sheet" or the sheet's error), and is sent once the extra searches are done rather than after 12 s. "bad action" means the Apps Script still needs the updated version published.
## 2.43.0

Private builds only (public builds unchanged).

- Match categories: a new "Titles & tournaments" Match type group, `private: true` in `match_types.json`: Championship, 5★STAR GP, Cinderella Tournament, Tag League. Each has its search words and title rules, set from the Category probe results:
  - Championship: "Championship"; title must say championship / 選手権 / title match; next-challenger matches (挑戦者決定) left out. Goddess and NEW BLOOD tag are marked as tag belts.
  - 5★STAR GP: "STARS", then "5★STAR" merged in; STARS faction members search "BLUE STARS", then "RED STARS" and "5★STAR" (the faction name would match every STARS video). A title with STARS alone never counts.
  - Cinderella: "Cinderella". Tag League: "Goddess", with an official / block / tournament / final word, and not a title match.
  - Public builds don't see the group (left out when match types are read). The roster file can change any match type's fields without a new APK (`"matchTypes": {"<id>": {...}}`).
- Wrestler pages: tabs under MATCHES: All Matches · Championship · 5★STAR GP · Cinderella Tournament · Tag League · More. A tab opens the filter bar's own address for that match type, so paging, Back and the extra searches work as before. The filter bar is hidden until More is pressed (or when another filter is set); Down from the tabs goes to the first video, Up from the first row of videos comes back to the tabs. Menu: the Matches list gains the group too.
- Tag team pages: tabs All Tag Matches · Championship · Tag League · More (More opens the search page with the filter bar for the pair). One grid; only the open tab searches. The 2-on-2 rule now keeps tag title matches (Goddess and NEW BLOOD tag titles have no "tag" in them, which is why BMI2000's title matches were missing). Championship searches "A B Championship" and keeps tag title matches where the two were partners.
- Debug: category tabs show what was kept and left out on screen, and the Championship tabs compare against the title matches on record. Every search on a category tab is also written to the private sheet's new "debug" tab (`dbg_put`); `python3 scripts/video_index_pull.py --debug` downloads it. Paste the updated `scripts/video_index_log.gs` into Apps Script and publish a new version first.
## 2.42.2

- Removed the temporary Category probe (button on wrestler and tag team pages, its results panel, and `assets/catprobe.js`). Match categories stay as they are for now. Keeps the 2.41.1 drop-down fix.
## 2.42.1

- Category probe on tag team pages: its results now appear right under the team's buttons (before Titles Held) instead of at the very bottom of the page, below both match rows, where they couldn't be reached with the remote. The button is no longer run through the page translator (it showed as "Category Halve").
## 2.42.0

- Temporary: Category probe (all builds), to settle the search words and title rules for the coming match categories (Championship, 5★STAR GP, Cinderella, Tag League) before they're built. A "Category probe" button on wrestler pages (after the faction buttons) and tag team pages (after Add to My Favorites); nothing runs until it's pressed.
  - Wrestler pages run 8 searches: the name alone, then with Championship, 選手権, 5★STAR, STARS, Cinderella, シンデレラ and Goddess. Tag team pages run 5: both names, "A Tag Team B", with Championship, "A Goddess B", and with Tag League.
  - Page 1 of each, one at a time, 3 seconds apart; answers kept 7 days, so pressing again costs nothing. Stops if the site asks for a pause.
  - The panel stays on screen: per search, the videos found, whether there are more pages, counts by candidate rule (CH, 5★, CIN, TL, MULTI, TAG, SGL?) and each title with its tags; then the title matches on record from the title histories (reigns won and defences, by date) and which of them turned up in these results.
  - New file `assets/catprobe.js`.
## 2.41.1

- Filter bar drop-downs (Wrestler, Competitors, Match type and the rest, and the Tournament Archives filter bar): when a list would not fit below its button, the page first scrolls so the bar sits near the top of the screen, then the list opens below it. Before, on a long page such as a wrestler page with Titles Held above the matches, the bar sat near the bottom and the list was cut off after one row. Back closes the list and scrolls the page back; switching between drop-downs keeps the first position. Pages where the list already fits don't move.
## 2.41.0

- Tag League (Goddesses of Stardom Tag League), marked with a new feathered wings icon (gold line, drawn in the code, so public and private builds alike):
  - Tag Teams shelf: a "Tag League 2026" bar under All Tag Teams (team count, blocks, dates), and wings at the right edge of this year's entrants.
  - Menu list (non-shelf menu): a Tag League entry under Tag Teams.
  - All Tag Teams: a Tag League chip after the belt chips (opens the Tag League page), and a TAG LEAGUE tag (×n for several years) on every entrant's row.
  - New Tag League page (`/mypage?tvteams=1&league=<year>`): the Blue and Red Goddesses blocks side by side, years newest on the left, last year's winners tagged. No searches.
  - Team page: wings beside the team name and the block and year in the line under it; a separate TAG LEAGUE MATCHES row (wings instead of the gold bar) above Tag Matches. The Tag League search runs first; the Tag Matches search follows 5 seconds later. Each row has its own More. The league row shows for entrants, and for any other team once a Tag League match turns up. Goddess title matches go in the Tag Matches row.
  - With your sheet, a Tag League search this TV finished in the last 14 days isn't repeated (its matches come back with the saved list); `tvTeamLeagueV1` remembers where it got to. Match rule version 5.
- Roster file: new `tagLeague` section (per year: name, dates, winners, blocks with their teams), merged over a bundled one; see `docs/ROSTER.md`. A pair in a block that isn't a team yet is added as one.

## 2.40.4

- Team pages: Goddess results first. The Tag League search ("A Goddess B") now runs first, and when its pages run out the page goes straight on to page 1 of the "Tag Team" search, so a team's first view is still two searches, 3 seconds apart. More carries on from there.
- The Tag Matches grid shows Goddess matches (Red/Blue Goddess official matches, ゴッデス公式戦 and 公式リーグ戦, ゴッデス・オブ・スターダム tag league and title matches) before the rest, including matches already saved to your sheet; each group keeps the order it was found in.
- Match rule version raised to 4 (each team searches again from page 1 once per TV).

## 2.40.3

- Team pages: a second search for Tag League matches. The first search ("A Tag Team B") never returns Tag League official matches, because their videos don't say "Tag Team" (Trouble Friends: 6 videos, all 6- and 8-person tags, while the filter bar's Starlight Kid with Maki Itoh shows the 11/03 Red Goddess Official Match). After the first search's pages run out, the page searches "A Goddess B" and keeps its 2-on-2 matches the same way. It runs straight away when nothing was kept yet, otherwise More carries on into it. One page at a time, 3 seconds apart, only while the team page is open. The debug panel shows "next: Tag League search …".
- Match rule version raised to 3, so saved team lists are searched again from page 1 once per team on each TV and pick up the Tag League search.

## 2.40.2

- Team pages: a match list saved to your sheet under the old 2-on-2 rule is searched again from page 1, once per team on each TV. Before, a team whose Tag League matches had been thrown away (Trouble Friends: "saved list from your sheet: 0 matches") kept showing that saved list and was not searched again for 14 days. Saved matches stay; new ones are added without repeats, and More carries on page by page as usual. One search per team, only when its page is opened.
- The rule has a version number (`TM_RULE` in `teams.js`, now 2) to raise whenever the tag team title rule starts keeping more titles; each TV remembers per team which version it last searched with (`tvTeamRuleV1`).

## 2.40.1

- Tag League matches count as tag team matches. Goddesses of Stardom Tag League official matches are titled "Red Goddess Official Match" / "Blue Goddess Official Match" (レッド/ブルーゴッデス公式戦) with no "tag" in the title, so the 2-on-2 title rule left them out: team pages showed 0 tag matches (Trouble Friends: 6 found, 0 kept) and the filter bar's Match type: Tag team hid them. The tag team rule in `match_types.json` (and the built-in copy in `teams.js`) now also accepts "Goddess Official" / ゴッデス公式. No extra searches: the same results are kept instead of thrown away.

## 2.40.0

- Roster file now covers factions, faction members and past wrestlers as well as tag teams, so all of them can change without a new APK (same download, same `roster-data` branch). See `docs/ROSTER.md`.
  - `factions.remove` (faction ids), `factions.set` (whole faction entries: replaces one with the same id in place; a new current faction goes before the former ones) and `factions.members` (per faction id: `add` and `remove` members).
  - Current Wrestlers is still everyone in the current factions, Unaffiliated included, so a member change shows up in the menu, the filter bar's wrestler lists and the wrestler pages. Moving someone is a remove in one faction and an add in another.
  - `past.add` and `past.remove` change the past wrestlers list (menu PAST tab and the filter bar).
- The menu's PAST tab now reads `past_wrestlers.json` (with the roster changes) instead of its own copy in the code; the copy stays as a fallback. A member's `ja` name in either file is used for the Japanese menu.
- The roster line on All Tag Teams now also counts faction, member and past wrestler changes.

## 2.39.0

- Roster file: tag teams can now be added or hidden without a new APK. The app downloads `roster.json` from the new `roster-data` branch at its schedule check (at most every six hours, one small GitHub request with an ETag; never the Stardom sites) and merges it with `assets/tag_teams.json`: `add` (new teams, the roster's entry wins for a pair already listed), `remove` (pairs to hide, either order), `spell` and `factionNames`. The last good copy stays if a download fails. See `docs/ROSTER.md`.
- All Tag Teams: a grey line under the team count says which roster file the TV is using (date, how many added and removed), or that it is still on the built-in list. The page note now says the list includes other current teams.
- Build workflow: the `roster-data` branch is skipped like `schedule-data`, so editing the roster never starts an APK build.
- First roster file: the 2026 Goddesses of Stardom Tag League teams not already in the app (15 teams; FWC, BMI2000 and Sakurara were already there from the title histories).

## 2.38.0

- Usage stats and error reports in every build: the PostHog key is now in `gradle.properties`, so the GitHub test builds and community builds report too (before, only builds with `branding-private/posthog.properties`).
- Account menu: new entry **Anonymous usage stats: On / Off** (OK switches it in place; remembered on that TV). Off stops page views and error reports and drops anything still waiting to be sent. Only shown in builds with a PostHog key.
- README: new Privacy section saying what is sent (pages and time on them, app version, TV model, language, crashes and app script errors), what isn't (account, email, sign-in, payment), and how to switch it off.
- docs/USAGE_METRICS.md: switching it off, and leaving your own builds out of the numbers.

## 2.37.0

- Error tracking with PostHog (free tier): app crashes are saved the moment they happen and sent the next time the app opens, and errors in the app's own page scripts (menus, factions, eras, player controls and the rest) are sent as they happen. Each comes with its stack trace, the page it happened on, build type, TV model and app version, and shows up in PostHog's Error tracking. The site's own script errors are left out. Each distinct error is sent once per run, at most 20 a run. Only when a PostHog key is set; see `docs/USAGE_METRICS.md`.
- New past wrestler: Takumi Iroha (彩羽匠), in the menu's past wrestlers and the filter bar's wrestler lists.
- New tag team: Spark Rush (Takumi Iroha & Sareee), in the New Horizons era. Its matches are searched by the two names ("Takumi Iroha Tag Team Sareee"), not the team name.

## 2.36.0

- Usage metrics with PostHog (free tier): unique visitors, every page viewed, time on each page, entry and exit pages and session length, shown in PostHog's Web analytics dashboard. Off until a PostHog project key is set in `branding-private/posthog.properties` (your builds only) or `tvhub.posthogKey` in `gradle.properties` (every build); see `docs/USAGE_METRICS.md`.
- Anonymous: a random id per install, no account or sign-in data, no person profiles. Talks only to PostHog, never to stardom-world.com or Stagecrowd. Events are sent together (every 30 seconds, at 20 events, and when the app goes to the background).
- The app's own pages get readable names (`/app/faction/<name>`, `/app/era/<era>`, `/app/my-favorites`, …); query strings are dropped, and Stagecrowd pages keep only their path.
- New file `Metrics.kt` (no extra library); MainActivity reports each address change, key presses (to keep a session alive), and the app going to the background and coming back.

## 2.35.2

Private builds only.

- Wrestler photos no longer have a white backdrop: every copy shows the wrestler on a dark fade, #2A323C at the top to #0F151C at the bottom, everywhere a photo appears (wrestler pages, tag teams, My Favorites, the menu spotlight). The white was too bright on a TV next to the dark app.
- `scripts/make_wrestler_spots.py` cuts the wrestler out with the macOS subject cut-out (new `scripts/wrestler_cutout.js`, the same one Photos uses to lift a subject; macOS 14 or later), lays her over the fade and saves the 480 × 720 JPEG. It keeps sheer and white parts of outfits that a simple remove-the-white approach cut away. A photo where it finds no subject keeps its original backdrop and the script names it. It remembers the fade it last used and remakes the copies when it changes; `--all` remakes every copy. All 47 took 12 seconds; the copies are 4.2 MB.

## 2.35.1

Private builds only.

- Every wrestler photo in the app (wrestler pages, tag team pages and cards, My Favorites, the menu spotlight) now comes from the small copies (`wspot_<name>.jpg`), falling back to an original `wrestler_<name>` file only when there is no copy. The originals no longer need to be in the app.
- The copies are 480 × 720 (were 360 × 540), so the 300 × 450 spotlight stays sharp on a 1080p TV; all 47 are 3.4 MB.
- `scripts/make_wrestler_spots.py` reads originals from `branding-private/wrestler-photos/` (outside `res/`, not packed into the app) as well as `res/drawable-nodpi/`, accepts names with or without `wrestler_`, remakes a copy when its original is newer or it is the wrong size, and `--move-originals` moves the old files out of `res/` (nothing is deleted).

## 2.35.0

Private builds only (public builds keep the four text columns).

- Menu Wrestlers shelf: the names sit in three columns and a spotlight on the right follows focus: the wrestler's photo (300 × 450), name (★ when in My Favorites), current faction, and in gold the title they hold now and their reigns and defences across every title history. Past wrestlers (no photos) show initials and "Past wrestler". The shelf is 1000 wide and about 650 tall, so all 47 current names fit without scrolling.
- The spotlight uses small copies of the photos (360 × 540, 2 MB for all 47 instead of 26 MB), made by the new `scripts/make_wrestler_spots.py` into the private folder (`wspot_<name>.jpg`); without a copy it falls back to the full photo. New bridge call `AndroidHost.wrestlerSpot(name)`, new asset `wrspot.js`.
- The picture waits 120 ms after focus lands, so holding an arrow down doesn't load every photo on the way.

## 2.34.0

- Set order for everyone: the whole-list order rule, the set order card (FIRST / LAST, Reverse Order, 12 s countdown) and the Reverse Order tile in a set's video row, private-only since 2.32.0, are now in public builds too. The old first-and-last-title rule from 2.8.5 is gone.

## 2.33.0

Private builds only, as 2.32.0.

- Set order card keeps focus: the player bar's Play/Pause button took focus when the bar was built and again after the autoplay retry, so the card's button could not be reached. Until you press a key, focus stays on Reverse Order. Autoplay itself is unchanged; only the focus move waits.
- From the card, Down goes to the player bar, and Up from the player bar goes back to the card while it is on screen.
- Reverse Order tile: on a set's video pages, the set's video row starts with a Reverse Order tile (⇅, "Starts with: <match>"), so the order can be turned around after the card has gone. It restarts the set from the other end and is remembered for that set, like the card's button.
- The card's progress track uses the 4 px corner from the design scale (it was 2 px).

## 2.32.1

Private builds only, as 2.32.0.

- Set order card: one button, **Reverse Order** (it was Play other way and Stay here). The top match is tagged FIRST and the second LAST (it was NOW 1/N). The countdown to full screen is 12 seconds while the card shows (it was 8).

## 2.32.0

Private builds only for now (builds with the `branding-private` folder); public builds keep the 2.8.5 rule and have no card.

- Sets start at the opening match more reliably. Before, the app judged a set's order from its first and last titles only, so a set like 3・15 CINDERELLA TOURNAMENT (a tag match at the top, a semifinal at the bottom) started with the main event. Now every match counts: title matches, tournament finals, semifinals and earlier rounds weigh toward the main event, 【ダイゼロタイム】 / 第0試合 toward the opener, and the half of the list with the bigger matches is the end of the show. When nothing tells them apart (house shows, league nights), the lowest video number is taken as the opener. Checked against 35 sets on the site.
- Set order card: after a set page opens its first match, a card at the bottom left of the player shows the match now playing (1 of N), the one the set ends on, and how the order was decided (match titles, video numbers as a guess, or your choice). It stays up during the countdown to full screen, which is 8 seconds instead of 5 while the card shows.
  - **Play other way** (focused) starts the set from the other end. The choice is kept for that set on this TV.
  - **Stay here** cancels full screen and keeps the player inline.
  - Up goes to the player, Down to the video row; the card goes away when full screen starts.
- New file assets/setcard.js; assets/setorder.js gains the new rule.

## 2.31.2

- Wrestler pages: Left at the left edge of the header opens the menu, as it does from the video grid.
- Wrestler pages: the page title is the wrestler's name on every wrestler page, as on tag team pages. Before, it read "Search: …" unless the address exactly matched a menu link (for example, after choosing filters or arriving from a faction page).

## 2.31.1

- Wrestler pages: the gold focus border now shows and stays on the header's buttons and belt cards. The site puts the header inside its article, where the app's card style removed the border from anything focused, so focus flashed grey and vanished.
- Wrestler pages: the page translator no longer works on the header (it writes its own English or Japanese), so its grey highlight no longer covers TITLES HELD on load.

## 2.31.0

- Wrestler pages get a header like the tag team pages, above the filter bar (new assets/wrestler.js):
  - **Picture:** a photo in private builds, initials in public ones.
  - **Facts:** current faction, first title year, and total reigns and defences across every title history (Stardom titles plus IWGP Women's and STRONG).
  - **Buttons:** Add to My Favorites / In My Favorites, then their current faction and any past factions, each opening that faction's page.
  - **TITLES HELD:** two per row, newest first, with partners for tag and trios reigns; each opens that reign on its title page.
  - **MATCHES:** the filter bar and the search results, as before.
  - Shown for any wrestler on the roster or the past wrestlers list, including when filters are applied. The Menu button on the header adds or removes the favorite.
- Menu: the last three entries are now Community, My Favorites, then your account name, with the divider above Community.

## 2.30.3

- Tag Teams menu: Down from All Tag Teams now goes to My Tag Teams (it skipped to New Horizons), and Up from the era headers comes back through My Tag Teams. Menu shelves now treat a wide bar above or below as straight up or down when it spans the item you're on; other shelves move as before.
- Tag Teams menu: a 10 px gap between the All Tag Teams and My Tag Teams bars, so their outlines no longer touch.

## 2.30.2

- Menu: spare height is now spread evenly between all the entries (and above the logo and below Community), instead of collecting around the logo. If the entries don't fit, the menu still scrolls from the top.

## 2.30.1

- My Favorites: the Goddess / NEW BLOOD tag is removed from the tag team cards.
- Menu: every entry, down to Community and the language toggle, now fits on screen without scrolling (checked at 1280 x 720 when signed in). Items are 44 high (were 54) with less space between them; the text size is unchanged. The logo is 18% smaller (36 high, was 44), the language toggle is 17% shorter (40 high, was 48) with 17px labels (were 20px), and the divider and panel padding are trimmed.

## 2.30.0

- Tag teams can be added to My Favorites, the same way as wrestlers.
  - The Menu button adds or removes a team on its Tag Teams menu row, its All Tag Teams tile, or the top of its team page. Team pages also have an "Add to My Favorites" button, which reads "In My Favorites" once the team is added.
  - Favorite teams get a gold ★ in the Tag Teams menu and on All Tag Teams. The Tag Teams menu has a new "My Tag Teams" bar.
  - My Favorites has a new FAVORITE TAG TEAMS row under Favorite Wrestlers, with pair cards: both members' photos (initials in public builds), the team name and members. Past 8 teams a View All tile opens the full list (`/mypage?tvfav=teams`). Menu on a card removes it.
  - The My Favorites menu has a Tag Teams row under Wrestlers.
- Favorites sync (private builds) carries tag teams too. Paste scripts/video_index_log.gs into Apps Script and deploy a new version; until then, the sheet skips team favorites and everything else syncs as before.

## 2.29.6

- Filter bar, Match type: cards that slipped past the match-type filter are now filtered too. On "Momo Watanabe, Tag team, With Utami Hayashishita" this left 6-person tag matches and whole shows on screen.
  - A card whose title hadn't been filled in yet was kept and never checked again. It is now checked once its title is there.
  - Cards that progressive loading adds as bare `<article>` cards (as the team pages already read them) are checked as well. Their empty column is removed too.

## 2.29.5

- Sheet script: reads (tm_get, tm_export, fav_since) no longer wait for the sheet's lock, so a team page can read its list while something else is writing. Writes wait up to 25 s and then answer "busy", instead of failing with Apps Script's "Lock timeout" error. Paste scripts/video_index_log.gs into Apps Script and deploy a new version.
- Team pages: matches the sheet couldn't take are kept on the TV for that team, shown on the next visit, and sent with the next sheet read. The lines under the grid say "sheet busy, kept on this TV" and later "sent N matches kept on this TV".

## 2.29.4

- Team pages: a member whose title history name isn't on the roster now uses the roster name of one of the history's other spellings ("alias" in the lineage files). Rice or Bread now searches "Hanako Tag Team Waka Tsukiyama" (it searched "Wakana Tsukiyama" and found no videos). Its member button opens the Waka Tsukiyama search too.
- The video index side check also accepts those other spellings.

## 2.29.3

- Team pages search the same words as the filter bar's "Wrestler: A, Match type: Tag team, Competitors: B" (for example "Natsuko Tora Tag Team Ruaka"), using the Wrestler filter's names from factions.json. Before, BMI2000 searched "Natsuko Toura Ruaka Tag Team", a spelling the site's search doesn't match well, so most of its tag matches were missed. The "Natsuko Toura" spelling is removed from tag_teams.json; other spellings there are tried second.
- The member buttons on a team page open the same search as the Wrestler filter.
- Team match lists: the sheet now returns each row's search words (tm_get). A team saved with other words keeps its saved matches and searches page 1 of the new words once. Paste scripts/video_index_log.gs into Apps Script and deploy a new version; with the old script, saved places are used as before.

## 2.29.2

- Team pages: with no tag matches to show yet, the Tag Matches section works like a championship reign. A plain grey line says what to do ("Press OK on More tag matches to search the next page"), "Looking for tag matches..." while the first search runs, or "No 2-on-2 tag matches were found" once every page is searched. The dashed box is gone. The header reads "looking for videos" or "none found yet" in place of "0 tag matches".

## 2.29.1

- Team pages: member initials are no longer translated by the page translator ("NT" became "Windows NT" on the BMI2000 page). The circles also clip any text that is too long.
- Team pages: when a search page keeps no 2-on-2 matches, the More tag matches tile now shows, instead of a "Searching…" box that never finished. The tile stays in place, and keeps focus, while the next page loads.
- Team match lists: a saved row with no matches yet, whose search has moved past page 1, is read from the sheet instead of searching page 1 again.

## 2.29.0

- Team match lists (private builds with the log set up): each tag team's 2-on-2 matches are saved to a new `teammatches` tab in the private Google Sheet (docs/TEAM_MATCH_LISTS.md).
  - A team page reads its saved list first and shows it straight away, so a team already searched on any of your TVs needs no site search. "More tag matches" carries on from where the last search stopped.
  - Every searched page adds its matches to the team's row. A list older than 14 days gets its newest page searched once more, with new matches going first.
  - Saved matches go through the same 2-on-2 rule and video index side check as fresh ones.
  - Public builds search as in 2.28.4.
- The sheet's script has three new actions (tm_get, tm_put, tm_export): paste scripts/video_index_log.gs into Apps Script and deploy a new version.
- `python3 scripts/video_index_pull.py --teams` downloads every team's list for analysis.
- Favorites sync and team lists now share one request helper in the app (no change in behaviour).

## 2.28.4

- Team pages make far fewer site searches. The first search runs only when the Tag Matches section is on screen, and fetches one page; each press of "More tag matches" fetches one more. The other spelling and the team name are searched only when a search finds no videos at all. Searches are at least 3 seconds apart, and results are kept for 7 days. Opening a team page now makes 1 search, where BMI2000 made 8 before.
- Tag match rule: a title must also say tag ("Tag Team", "タッグ"), so videos such as "English" or a show's anniversary set no longer get through. Full-width letters and digits are read as plain ones, so "４ＷＡＹタッグ" counts as a 4-Way and is left out. The same applies to the filter bar's "Tag team" match type.

## 2.28.3

- Team pages: the header facts (MEMBERS, FACTION, FIRST TITLE, REIGNS, DEFENCES) have their sizes and spacing back; 2.28.2 dropped their styles by mistake when removing Title Matches.

## 2.28.2

- All Tag Teams page: the Goddess and NEW BLOOD filter chips have a small belt icon and a little more space before them, so they read as championship filters rather than eras.
- Team pages: the Title Matches section is removed; Titles Held is followed by the tag matches.

## 2.28.1

- Tag Teams fix: the section couldn't read the eras, factions, match types or its own settings on the TV (it called those app functions with an extra argument, which Android refuses). So the menu shelf had no era columns, the All Tag Teams page had no era chips, and team pages didn't narrow their matches to 2-on-2. All three work now. As a safeguard, team pages also carry their own copy of the 2-on-2 rule.
- All Tag Teams page matches the concept: one row of square-cornered chips (All with its count, the eras by short name, Goddess, NEW BLOOD), borderless team rows, and a team count under the list.

## 2.28.0

- Tag Teams: a new menu group after Factions.
  - Its shelf has "All Tag Teams" on top, then one column per era, newest on the left, each with its newest champion teams and "+N more".
  - The teams are the 39 pairs that have held the Goddess of Stardom or NEW BLOOD Tag Team belts, built from the title histories, so a new champion team appears by itself.
  - A pair known only by its faction shows the two names with the faction underneath.
- All Tag Teams page: every team A to Z in three columns, with filter chips (All, each era, Goddess, NEW BLOOD) and CHAMPIONS / GODDESS ×n / NEW BLOOD tags.
- Team page:
  - The members, their faction, first title, reigns and defences, and member and faction buttons.
  - Titles held: each belt, with dates, days held and defences, opening that reign's lineage page.
  - Title matches: every title win, defence and loss.
  - Tag matches: found by searching both members' names with "Tag Team" (the site's spelling first, then the title-history spelling and the team name if needed). Only 2-on-2 matches are kept (the 2.27.2 title rule). Where the video index has the match, only those with the two on the same side are kept, marked TEAMMATES. The searches and counts stay on screen below the grid.
- assets/tag_teams.json holds the era dates, faction-only pair names, the site's spellings (for example "Natsuko Toura") and any extra teams.

## 2.27.2

- Match type "Tag team" now means 2-on-2 only. The site's search for "Tag Team" also returns 6-, 8-, 10-, 12- and 14-person tag matches, 3-Way tag battles and trios, because their titles contain the same words; those are now taken out of the results by their titles (English and Japanese), including pages loaded later by scrolling. Plain "Tag Team Match" titles and tag title matches (for example NEW BLOOD Tag Team Championship Match) stay. The bigger matches are still under their own match types (6-person, 8-person and so on).

## 2.27.1

- Favorites sync: PPVs the app has seen play (its own "owned" setting) are now shared too, alongside the ones marked bought by hand. Each PPV counts only until its replay window ends, as on My Favorites: an expired PPV isn't sent, and once one expires it's marked removed in the sheet and cleared from every TV.
- The sheet's script accepts the new item kind: paste scripts/video_index_log.gs into Apps Script and deploy a new version.

## 2.27.0

- Favorites sync (private builds with the log set up): favorites, show reminders and owned PPVs are shared between TVs through a new `favorites` tab in the same Google Sheet (docs/FAVORITES_SYNC.md). The main TV sends its set once from the Account menu ("Send this TV's favorites to sync", OK twice); other TVs take that copy on their first start, then every change is sent within a few seconds and picked up by the others when the app starts and every minute. One row per item, the newest change wins, removals are kept so they don't come back, and offline changes wait until the TV is back online.
- My Favorites page: a small status line next to the title ("Synced 2 min ago", "Sync waiting: …", or "Not synced: …" in red).
- The sheet's script (scripts/video_index_log.gs) has three new actions; paste it into Apps Script and deploy a new version.

## 2.26.1

- Video index: the on-screen panel on video pages is removed. The app still reads each video page, keeps a copy on the TV and sends it to the private log in the background; the last send result is kept on the TV (localStorage tvVideoIndexLast).
- Video index: when the log answers with a web page instead of its usual reply, the result keeps only the page's text (for example "Script function not found: doPost").

## 2.26.0

- Video index, step 2 (private builds only): with a log address in branding-private/video_index.properties, the app sends each video page's record to a private Google Sheet (scripts/video_index_log.gs, set up as in docs/VIDEO_INDEX_LOG.md). The app sends it, not the page, so the address and key never appear in the page or the public repo. A video is sent again only when what was read has changed (or after 30 days), at most 300 a day, and only public page facts are sent.
- The panel heading reads VIDEO INDEX · LOG with the result ("sent: added to the log", "sent: row updated", "already in the log", or "not sent: …" in red). Without a log address it stays a dry run and nothing leaves the TV.
- The sheet keeps one row per video (newest copy, first and last seen, times seen) and checks the key and the record's shape before writing. scripts/video_index_pull.py downloads every row for analysis.

## 2.25.1

- Video index dry run (private builds): the reader now follows the page's own layout (a Japanese block, then an English block, each a title line and its line-up) instead of guessing by language, so these formats read correctly:
  - line-ups split over two lines ("Momo Watanabe & Saya Kamitani" / "vs Rina Yamashita & Akira Kurogane");
  - dates at the start of titles (2026/10/04 and 6.14.2015) and on their own line (2026年10月4日);
  - a mark before the title (◆);
  - Japanese titles written only in Latin letters ("3、COSMIC ANGELS vs DDM");
  - brackets: one after a side is its team ("[COSMIC ANGELS]"), one after a wrestler is a note ("Tam Nakano: free agent");
  - full-width digits and letters.
- Show names like "10・4『STARDOM in SHIZUOKA 2026 Oct.』静岡・ツインメッセ静岡" give the date (year from the name or the title), the show and the venue.
- The panel shows a single Date row (from the title, a date line or the show) and a Notes row; title-only pages show their panel after about 3 seconds.

## 2.25.0

- Video index, step 1 (private builds only, nothing is sent): on every video page the app reads the page's own facts (no extra request) and shows them in a debug panel under the match description: video and set number, match number or the date in older titles, English and Japanese titles, both line-ups split into sides, the show and its date (from the set the video belongs to), tags, access and the thumbnail address. Missing values show in red. The latest copy per video is kept on the TV (up to 3,000 videos) for a later step; no account, cookie or viewer details are read.

## 2.24.1

- Championships menu: the IWGP Women's and STRONG Women's cards are now the same width as the Stardom cards (the row under the Stardom grid uses the same two columns), and the text-only Other Promotions list sits under the right column.
- Daily job: docs/NJPW_LINEAGE_CHECKS.md says how to keep the two New Japan lineages current from Wikipedia, with Cagematch for defence details, written to daily.json like the Stardom titles.

## 2.24.0

- Championships: IWGP Women's and STRONG Women's now get the full Stardom treatment. Each has its own lineage page (reign strip newest on the left, current champion, every reign's title win and defences with date, opponent, venue and event, and the reign's videos), and the menu's New Japan block shows them as lineage cards with the belt, the champion, the reign number, days held and defences.
- Lineage data: IWGP Women's (6 reigns, 20 defences, since 20 Nov 2022) and STRONG Women's (8 reigns, 22 defences, since 21 May 2023), from Wikipedia's reign lists with every defence from Cagematch; the counts agree.
- Lineage page: the line under the strip names the promotion ("New Japan" for these two; "Stardom" for the rest).
- Private builds: belt pictures for both titles (the STRONG picture's white background was made transparent).

## 2.23.7

- Schedule refresh: the first time a new version of the app runs, it fetches the schedule straight away instead of waiting up to six hours, so a new build shows the latest schedule on its first start.
- Schedule refresh: the check also runs when you come back to the app (it used to run only on a full start, which Google TV rarely does). It still downloads at most once every six hours.
- Schedule refresh: both the daily file (Muse) and the schedule file (GitHub schedule job) are read each time, and the one updated most recently is used. Before, the GitHub schedule was only read when the daily file failed, so a fix made by the GitHub job did not reach the app until Muse had run too. PPV shows from the app's own list are still added to whichever schedule is used.

## 2.23.6

- Schedule: only Stardom's own shows are listed. The daily schedule update now reads each show's colour box on the official calendar (purple "game", blue "other teams join", green "event") and marks only "game" shows as Stardom's; the app already hides the rest. Before, it only looked for the words "other organization" on the show's page, so shows like GXW DOJO and the Maid Cafe event got through.
- Schedule: match cards are read again. The official card pages changed layout around 3 November (each wrestler's name became its own heading), so no card was found for any show after that. The update reads the new layout (the old one still works) and skips placeholder matches where every name is "X". Names from the fighter list no longer pick up the "VIEW DETAIL" hover text.
- Schedule: a Stardom show within three weeks that has no card yet is checked every day until its card appears (it was only checked in the last 7 days). Other promotions' shows are not checked for a card. The log warns when a card page is read but no matches are found.
## 2.23.5

- Eras page, Dominant title reigns: the space is now inside the black box, so the belt and text no longer touch its edge; the black box is wider (less grey around it) and has rounded corners. The site's own row style was pulling the text out to the edge; the card no longer uses it.
- Eras page, Dominant title reigns: a focused card shows only the gold border (the extra outline, glow and lift from the app-wide card style are off here).

## 2.23.4

- Matches: Multi-person now also lists 10-person, 12-person and 14-person, and Special rules lists Handicap, in the menu shelf, the filter bar's Match type drop-down and the Top Rated by match type page. Each has its own dot icon. The 32-person handicap gauntlet in Top Rated is now filed under Handicap.
- Top Rated Matches: rank numbers and scores are kept out of the page translation, so ranks such as 21 to 25 and 123 show as numbers instead of words. The same fix applies to the Eras page's Top rated rows.
- Eras page: more space between sections.
- Eras page, Dominant title reigns: more space inside each card so the text no longer runs to the edge; the belt picture has no box behind it and is 10% larger.

## 2.23.1

- Eras page: the "All N matches in this era" row no longer has an OPEN button (the whole row is the link).

## 2.23.0

- Eras page: new "Top rated matches" section between Dominant title reigns and Defining rivalries. It shows that era's five best-rated matches (same rows as the Top Rated page: WATCH button and whole-row link when a video exists, text only when not) and a final "All N matches in this era" row that opens the Top Rated page for that era. All five eras; local data, no requests.
- toprated.js now loads before the Eras page script and exposes shared row code and styles (`__tvTopRows`, `__tvTopRow`) used by both pages.

## 2.22.6

- Menu: the group title is "Years" (was "Years & Eras"). The shelf heading and the All Years & Eras page keep their names.

## 2.22.5

- Top Rated Matches: a match with a video is a link in full (the whole row is the focus target and OK plays it) and shows an orange WATCH button; no thumbnails. A match without a video has no button and cannot be focused or clicked. Up and Down skip text-only rows and scroll over them.
- The page lists every match (it stopped at 25 before).

## 2.22.4

- Top Rated Matches: 72 of the 128 matches now have a confirmed video address, so those rows are links (thumbnail area with WATCH NOW, OK plays the video). The other 56 stay text only. Thumbnails are still the dark placeholder until picture addresses are added ("th" in assets/top_matches.json).

## 2.22.3

- Top Rated Matches: the fine print under the title reads "Fan voted ratings from Cagematch.net, as of November 2026".

## 2.22.2

- Top Rated Matches: Up and Down move through the match rows one at a time (Left and Right were moving between rows). Left on a row opens the menu; Right on a row does nothing.

## 2.22.1

- Top Rated by era: the era tiles run newest on the left, like the Eras page and the championship strip. DESIGN.md now states the rule for any timeline.

## 2.22.0

- Matches: the menu group is "Matches" (was Match Types). Its shelf shows all match types in three keylined columns (4-Way now sits before 5-Way & 6-Way) with a compact Top Rated block below: Overall, By match type and one card per era.
- Top Rated Matches page (`/mypage?tvtop=overall|era|type`): 128 Stardom matches rated 8.50+ with 25+ Cagematch votes, from assets/top_matches.json. A match with a video address ("u") shows a thumbnail and a WATCH NOW strip and plays on OK; the rest stay text only. Match type icons use only the design colours.

## 2.21.7

- Filter bar: the Location drop-down is full width again (it was squeezed to a narrow strip at the right, breaking venue names mid-word) and scrolls if it is taller than the screen.

## 2.21.6

- Faction home: a watchdog retries a first load that never finished and moves on to the next spelling if the grid is still short (Itoh Respect Gundan sometimes stayed empty on the first visit). It stops after about 20 seconds or when a screen is filled.

## 2.21.5

- My Favorites: the Itoh Respect Gundan logo shows (white artwork sat on a white tile). factions.json has a new optional "plate": "dark" for a faction like this.
- Faction home: when a faction's first search has few or no videos, it now goes on to the next spelling by itself until about a screen is filled. Itoh Respect Gundan runs two names, then the next pair, then the third pair, so FACTION MATCHES is no longer empty.
- Wrestlers menu: Current and Past are a segmented switch (one rounded track, the chosen one filled orange, focus is the gold border).

## 2.21.4

- Years menu: the five era header cards are all the same height (76px). The menu group title reads Years & Eras.

## 2.21.3

- Eras page: rivalry tiles show how many videos the search found and the years they cover, from the daily file (eras.info). Nothing shows until Muse has checked the search.

## 2.21.2

- era_link_keys.py: wider searches carry a `parent`. Muse checks a wider search only when the tile search came back 0 (about 60 checks plus a few, four nights at 15 a night).

## 2.21.1

- Eras link checks: an empty search never removes a tile any more. Wrestler tiles widen to the first name, shows widen to all years (then the year page), rivalries to the first wrestler. Greyed-out tiles are gone.
- era_link_keys.py also lists the wider searches (90 keys). The Muse job checks each key once, 15 a night, never again.

## 2.21.0

- Eras page: the whole timeline is flipped. Newest era is on the left (era chips, timeline bar, year chips), "now" is at the left end and 2011 at the right.
- New All Years & Eras page (page A): five bands, newest era first, each with its years and an Open era page tile.
- Years menu (sub nav B): five era columns, each headed by the era (OK opens its page) and listing its years newest first, with an All Years & Eras bar on top. Replaces the Era Test row.

## 2.20.1

- Eras page: opens on Era 1 (was Era 2). Descriptor text no longer wraps early (the width cap is gone). Eras 1, 3, 4 and 5 have their own emblems. Faction logos sit on the tile with no box and are larger. The High Speed card is titled "High Speed Championship" and is excluded from page translation. Year chips under the timeline run newest first.

## 2.20.0

- Eras 1, 3, 4 and 5 are built (header, title reigns with deep links, rivalries, top wrestlers, rising stars, factions, shows). Reign numbers, days and defences come from the lineage files. Era 1's three factions have no faction page, so their tiles run a plain search.

## 2.19.3

- Eras page: faction logos now show. The site-header logo swap matched any class containing "logo" and replaced the faction images with the STARDOM mark; the tile class is renamed.

## 2.19.2

- Champions (lineage) page: the MATCHING DEBUG block and the SEARCH summary line are hidden (one switch, SHOW_DEBUG in lineage.js, brings them back).
- Eras page: faction logos sit on a dark tile (several are white artwork and were invisible on white).

## 2.19.1

- Eras page: compact layout so Defining rivalries fits on screen (descriptor text 20% smaller, smaller emblem and chips, shorter belt cards and rivalry thumbnails). The year chips moved out of the era box and sit under the timeline, between the era's dates.
- Era chip numerals no longer get translated to "one, two, three" (marked do-not-translate).
- Title reign cards and the other-champion chips now open that reign (the lineage page accepts "tvrn=<reign number>" and loads its videos), not the current champion.
- Rivalry tiles search the two names only (the year made the searches come back empty).
- Arrow keys: Up and Down now go to the nearest tile straight above or below before looking sideways.
- Empty searches can be unlinked: the daily file may carry eras.counts (see docs/ERA_LINK_CHECKS.md); an empty show falls back to its year page, an empty rivalry to the first wrestler's search, an empty wrestler is greyed out. Year-End Climax 2016 is marked as empty by hand.

## 2.19.0

- New Eras page, first cut: Years menu > Era Test (a full-width row above the year list). It shows the five eras as a chip row with a timeline underneath, and Era 2 (Threedom & the Golden Rebuild) is filled in. Left and Right on the chips change era; the other four say "not built yet".
- Era 2 sections, top to bottom: era box (with the year chips for 2015 to 2018 inside it), Dominant title reigns (World and Wonder cards, open the lineage page), Defining rivalries (3 tiles, one search each: two names plus a year), Top wrestlers (4) and Rising stars (4), Impactful factions (open the faction pages, logos in private builds), Must-see shows (4, one search each: show plus year).
- Content is in the new assets/eras.json and is hand-written from the era notes (shows and rivalries for all five eras, rising stars for all five; only Era 2 is drawn so far), not checked against the site. Era 2 has 3 shows and 3 rivalries as listed in the notes. Nothing loads when the page opens.

## 2.18.5

- Wrestler / Competitors tabs: tighter lines (15px text, 6px padding, as the old columns had) so the lists are about 480px tall at 1280x720 and stop short of the bottom of the screen; the flyout is also capped to the space below the filter bar and scrolls if it ever needs more.
- Side-nav Wrestlers menu matches: CURRENT and PAST tabs (47 and 34 names), tighter 15px lines, 4 and 3 columns, shelf 860px wide. Down from a tab enters the list; Up from the top of a list returns to the open tab.

## 2.18.4

- Filter bar Competitors / Wrestler drop-downs: CURRENT and PAST are now two tabs under the All / Any row (CURRENT opens first, or PAST when the chosen wrestler is a past one). Focusing a tab shows its list; Down from the All row lands on the open tab; Up from the top of a list returns to it. The lists run in more columns (5 and 4), so the flyout is about 590px tall instead of 730px and nothing is cut off.

## 2.18.3

- Wrestlers menu: the PAST column now also lists members of former factions who are not current wrestlers (same list as the filter bar), in two columns; the shelf is wider.

## 2.18.2

- Filter bar Competitors / Wrestler drop-downs: back to two alphabetical lists like the Wrestlers menu: CURRENT (members of current factions, 3 columns) and PAST (the past-wrestlers list plus members of former factions who are not current, 2 columns). The faction columns, which made it too wide, are gone.
- Championship pages: when a team's search finds nothing, each member is now searched alone, then their other spellings (NEW BLOOD: "Furusawa Kian" added for Kikyo Furusawa), one search at a time.

## 2.18.1

- Former faction match searches: Oedo Tai "Oedo", Queen's Quest "Quest", Tokyo Cyber Squad "TCS", Donna Del Mondo "DDM" first and then "Donna" once the DDM results run out.

## 2.18.0

- The app now downloads the daily file (daily.json on the daily-data branch, published once a day by the Muse job) at most every six hours and uses its schedule and its championship lineages. The schedule-only download is the fallback if the daily file cannot be read, and the lists built into the app are the last fallback.
- A lineage from the daily file is used only when it is complete and has at least as many reigns as the one built into the app, so a newer app is never set back by an older file. The newest schedule wins as before; PPV shows still come from the built-in list.
- Faction logos (private build) show on the current and former faction menu cards and on the faction pages.

## 2.17.3

- Former faction cards in the Factions menu show the faction logo (private build with the logo file) in the same place as the current ones; without a logo file the card keeps its blank space so the heights match.

## 2.17.2

- Factions use "Captain"/"Captains" everywhere (menu and faction pages); "Past leaders" is gone. Former faction menu cards follow the current ones: name, "Captains: ... · N members", and the years as the last line in the Titles held size. All faction cards are now as tall as the tallest, so the two columns line up.

## 2.17.1

- Former factions: every past leader is now also in the clickable member list (Jungle Kyona was missing from J.A.N., and leaders were missing on six others). Former faction menu cards are the same height as the current ones and show a "Past leaders" line. J.A.N. matches now search "Jungle".

## 2.17.0

- Past factions: Oedo Tai, Queen's Quest, Tokyo Cyber Squad, Donna Del Mondo, Club Venus, Empress Nexus Venus and J.A.N. have pages. The Factions menu shows them in a Former factions list beside the current ones (years, notable members; no logos). Their pages show formed and disbanded years, Past Leaders and notable members; no titles held. Former factions' members are not added to Current Wrestlers.
- Faction match searches for the former factions: "(Oedo Tai)", "(Queen's Quest)", "Donna", "Club", "(E neXus V)"; Tokyo Cyber Squad and J.A.N. return no results on the site and may show an empty list.

## 2.16.6

- NEW BLOOD lineage: new champions Meni☆Mani (Kikyo Furusawa & Rian) won on Oct 20, 2026 at Korakuen Hall, Tokyo, beating Sakurara (Sakura Aya & Sayaka Kurara) in 16:32; Sakurara's reign ended at two defences. Reign 6 starts with no defences listed.

## 2.16.5

- Faction matches search the faction name in brackets, which is how the site's video descriptions list it: (STARS), (Cosmic Angels), (God's Eye), (H.A.T.E.), (NEO GENESIS). This leaves out the 5 Star Grand Prix, so the STARS exclusion list is gone. Mi Vida Loca searches "loca". Itoh Respect Gundan keeps its member searches.

## 2.16.4

- Factions submenu: the logo area on each card is larger (80 x 58, was 64 x 48) so tall logos such as Mi Vida Loca show bigger. It fits inside the height the three text lines already need, so cards without a Titles held line grow only slightly.

## 2.16.3

- Faction matches showed old results (STARS with 5 Star Grand Prix, H.A.T.E. with one video): the TV keeps each faction's first page for 12 hours, and the copy saved by the earlier version had been cut down by the old title rule. The saved copy now has a new name, so the old one is ignored, and the STARS exclusions also apply to any saved copy.

## 2.16.2

- Faction matches now trust the site's own search, which also reads video descriptions (that is why God's Eye matches have generic titles). The title-must-contain-the-name rule is gone.
- STARS: cards whose title has 5★STAR, RED STARS, BLUE STARS, STAR GP or Grand Prix are left out (the 5 Star Grand Prix blocks).
- Itoh Respect Gundan: searches Maki Itoh + Kikyo Furusawa, then Maki Itoh + Rian, then Kikyo Furusawa + Rian, each only when you reach the end of the one before (the site has no OR). Mi Vida Loca adds Suzu Suzuki + Rina Yamashita the same way. The Japanese extra spellings are removed.

## 2.16.1

- Factions submenu: header reads "Current factions"; the private build shows each faction's logo at the left of its card; the line reads "Titles held: ..."; the favourite star now sits on the faction name's line; Unaffiliated is no longer listed (its page still works from My Favorites).
- Faction home video cards follow the thumbnail card rule (15/700, up to 4 lines) so the third and fourth lines are no longer cut off. This also applies to a member's video grid.
- Faction matches: a name counts only as a whole word, with an exclude list, so STARS no longer picks up 5STARS Grand Prix. Other spellings (for example the Japanese name) are searched only when you scroll to the end of the main results; nothing extra loads on page open.
- `factions.json` gains `exclude` and `alts`.

## 2.16.0

- Faction pages have a home screen. A new "Faction home" row tops the member list (also where the page opens). It shows a larger logo, founded year, captain, member count, the titles the faction holds now (belt, holder, reign, day count and defences; each opens that title's lineage page) and a grid of faction matches: videos with the faction name in the title. Choosing a member shows their videos as before; "Faction home" returns.
- The Factions menu entry now opens the faction's own search instead of its first member's, so the home grid uses the page that has just loaded: no extra request. A later page loads only when you scroll down.
- Unaffiliated has no home page, only its member list.
- The Factions submenu shows each faction as a card: name, captain, member count and titles held.
- `factions.json` gains `founded`, `captain`, `search`, `match` and `home` per faction. Titles held come from the lineage files, not the site.

## 2.15.2

- Championships submenu: Down from "All championship matches" goes to the first card (World of Stardom) instead of jumping to AEW; Right does nothing there and Left closes the shelf.
- Submenu items no longer dim when the pointer rests over them. The leading suspect for the long-standing dimmed row is a stale pointer position hovering one item while the site's own hover styling dims it. The menu and shelf now ignore hover dimming and tap highlights.

## 2.15.1

- Championships submenu fits the screen without scrolling. The eight Stardom cards are now two columns of four. Below them, New Japan sits on the left and Other Promotions on the right in two columns.

## 2.15.0

- Championships submenu is now two columns. Column 1 lists the eight Stardom titles with lineage pages (World, Wonder, Goddess, Artist, Future, High Speed, NEW BLOOD, Kawaii) as compact cards: belt, title, current champion or team, reign number, day count and defences. A vacant title shows "Vacant" and the last champion. Column 2 lists New Japan above Other Promotions as plain items (no lineage treatment yet). "All championship matches" stays on top.

## 2.14.5

- NEW BLOOD Tag lineage page: videos were all skipped because the Japanese titles read "NEW BLOODタッグ選手権試合" with no space. The title words now include that spelling.

## 2.14.4

- Kawaii of Kawaii page: Maki Itoh, one defence on record (vs Aya Sakura, Jul 2, 2026). A reign with no known title win shows its first recorded match instead, and the LINEAGE line reads "1 reign" with no years until a full year has passed.

## 2.14.3

- Lineage page searches now use the same words as the filter bar: High Speed searches "High-Speed Championship", and a title with other names in championships.json (alts) searches each of them too.

## 2.14.2

- Lineage pages for the tag and trios titles: Goddess of Stardom (37 reigns), Artist of Stardom (37 reigns) and NEW BLOOD Tag Team (5 reigns, defence counts only). A team shows its team name with its members, the strip is labelled with team names, and the video search tries every member of the team first and then the first member alone.

## 2.14.1

- Lineage pages for Future of Stardom (14 reigns) and High Speed (28 reigns, from the 2009 NEO era), with every title win and defence. The Championships menu opens them.

## 2.14.0

- Wonder of Stardom lineage page: all 26 reigns with every title win and defence, same layout as World of Stardom. Championships menu entries open a lineage page for any title that has a lineage file.

## 2.13.7

- Lineage page: about 20% more space above and below the lineage strip, its year labels and the video row heading.

## 2.13.6

- Lineage page made more compact so the whole video row fits on screen: the line above the champion box and the summary line below it are gone, and that information now sits on the LINEAGE header ("Stardom · Singles · Since Jul 24, 2011 · 22 reigns · 15 years · longest reign 602 days (Nanae Takahashi)"). The REIGN line above the video row is removed. The navigation hint lives in the top right and shows from the moment the page opens (also on the all-matches button). Spacing is tighter and the belt is a little smaller.

## 2.13.5

- Lineage page: the champion box at the top follows the reign chosen on the strip (name, days, defences, win, and how it ended: lost to whom, or vacated).
- The strip now runs newest to oldest, current champion first and focused; Right goes back in time, Left goes forward (Left on the current reign still opens the menu). Year ticks are reversed to match.
- The reign's match facts (win and defences) moved below the video row, under "Matches in this reign".
- The all-videos button reads "All World of Stardom Championship matches" and is as wide as the champion box.
- Fewer site requests: the per-year searches are gone (they found nothing the plain search missed), so a reign costs one search of up to three pages. Videos load by themselves only for the current champion and for reigns already saved on the device; for any other reign press OK to load them. Moving along the strip makes no requests.

## 2.13.4

- Lineage page redesigned around what the site actually has. The win and each defence are now plain fact rows (date, opponent, venue, PPV), not video cards. Below them is one video row, built like the app's other video rows (22/700 heading with gold bar, four cards across, scrolls sideways): every World of Stardom championship match the search finds for that champion.
- Videos dated inside the reign come first and carry a THIS REIGN tag; the rest follow, newest first. Cards show the gold date badge (a "~" before the date means it was estimated from the video number). No more per-match pairing, so nothing depends on opponent names.
- Debug block lists every video in the row with its date and where the date came from, plus what was skipped and why.

## 2.13.3

- Lineage page: each reign is searched once per year it covers, the same way the filter bar does it ("Suzu Suzuki World of Stardom 2026/"), then once with the champion's name alone for anything still missing. Videos appear as each search comes back instead of after all of them.
- Videos whose title has no date (for example "【English Commentary】World of Stardom Championship Match") are placed by their video number, which grows with time, between dated videos. They only appear under "More from this reign", marked "About <date>", and never take a title-win or defence slot.
- Debug block lists every search made and, for cards it cannot place, their video number.

## 2.13.2

- Lineage page video matching rewritten after TV testing: the search results were right but every card was rejected because titles do not contain the champion's name. A video now belongs to a reign when it is for the championship (English or Japanese title) and its date falls inside the reign. The date is read from the title, e.g. "(2026/06/20)" or "2026/06/30 ...", falling back to the upload date.
- A video dated the same day as the title win or a defence fills that card; every other video inside the reign is listed under "More from this reign" with its date.
- Search stops paging once a whole page is older than the reign. The search summary and debug block now say why each card was skipped (wrong championship, outside the reign, no date).

## 2.13.1

- Lineage page: Down now scrolls the page when nothing focusable is below, so the debug block can be reached. A search summary (the search used, cards read, cards with the champion, matches, and the first titles on the page) now sits right under the video cards.
- Video matching is looser: a name matches when all its words appear in any order; a search with no results is retried with the champion's name alone; a video that names the champion and challenger but not the championship counts if it was uploaded within 90 days after the match.

## 2.13.0

- New World of Stardom lineage page (Championships menu, World of Stardom card). Shows the current champion, a strip of all 22 reigns (width = days held) and, for the reign you pick, the title win and each defence as video cards. Left and Right move between reigns; Down opens the videos.
- Videos are found with one keyword search per reign (champion plus title name), kept on the device, and matched to the title win and defences by the challenger's name. Matches that cannot be tied to a listed fight appear under "More from this reign". A matching debug block at the bottom of the page lists what was searched and matched.
- The Championships menu shelf now has a World of Stardom card with the current champion and the reign day count, and each group lists its titles in two columns. The belt picture is shown only in builds with the private branding folder (res/raw/belt_world).
- Lineage data (22 reigns, 105 defences) is bundled in assets/lineage/world.json; opening the page makes no request.

## 2.12.0

- My Favorites: "My Faction" is now a row of faction bands with the logo on a white tile. One faction fills the width, two take half each, three to six take a third each (two rows). You can keep up to six favorite factions (Menu button on a faction in the Factions list adds or removes it); an existing single favorite carries over.
- My Favorites: "My Reminders" now shows paper tickets with a stub. A PPV you have watched on this TV appears first, with the days left and the replay end time in your local time (red in the last 24 hours); then your show reminders. If there is only one, the next show without a reminder fills the second place. OK opens the show's page.
- The app now remembers which PPV replays have played here (it records a replay that has run for 5 seconds), and keeps the replay address it played for shows that had none.

## 2.11.10

- Stagecrowd video page: it no longer leaves full screen by itself after about 25 seconds. The app's "video never started" watchdog could not read Stagecrowd's player, took a playing show for a stuck one, and closed full screen. It is now skipped on Stagecrowd pages, and on any page that cannot report its play state.
- Auto full screen is more reliable: if the first try after 8 seconds is refused it tries again (up to three times, 3.5 seconds apart), waits a little longer before sending the OK press, and never toggles full screen back out.

## 2.11.9

- Favorites: wrestler cards now have a plain dark frame. When focused, the whole frame turns solid gold, lifts slightly and glows, so the selected card is easy to see.
- Shows menu: Left and Right now go straight across a row (the featured shows' Remind me and Details buttons) before looking above or below, so they no longer jump down to the next show's bell.
- Account menu: new "Instructions" link opens the first-run guide again from the language choice. Its last button reads "Done" and "Close" instead of heading to the login page, and it returns to the page you were on.

## 2.11.8

- Colour tidy-up: 18 near-duplicate greys and navies (for example #222, #333333, #0B0F14, #121A24) now use the app's standard greys and navies. Differences are a few shades at most. Warm tinted fills (login focus, favorites, PPV tile) are kept and recorded in the design spec.

## 2.11.7

- Colour: two accents instead of four. Gold #F4C242 for borders, rings, glows and text; orange #FFB347 for fills. The video-card ring and the login and first-run yellow are now gold, and the first-run pill, its pictures and the focused login button are orange. The login button no longer has a halo in its second code path either.

## 2.11.6

- Focus: one highlight everywhere. The catch-all focus rule is now a single gold outline (it was an orange outline plus a red halo), the login buttons lose their gold halo (fill and white border stay), and the faction cards use a gold border without the soft glow.

## 2.11.5

- Schedule: added STARDOM NEW YEAR DREAM 2027 (Jan 3, Yokohama Budokan) with doors and start times.

## 2.11.4

- Schedule: added STARDOM DREAM QUEENDOM 2026 (Dec 29, Ryogoku Kokugikan) with its poster (private builds only).
- Daily schedule job now also reads Stardom's PPV news category, so a new PPV show gets its price, sale dates, archive end and purchase link filled in automatically. Not yet run against the live site.
- A downloaded schedule that has a PPV show but lacks some of its details now gets the missing ones from the bundled copy.

## 2.11.3

- Stagecrowd video page: the language button now reads "Language: English" or "Language: 日本語" (it showed "CC: Off" because the page's flag for the app was sent as a number, which the app does not read as true). Pressing it switches the commentary and the label follows. Until you pick one it shows Japanese, which is what their page starts on.

## 2.11.2

- Stagecrowd video page: sizes now follow the app's other video pages. Their page is laid out narrower than the 1440 px the app uses elsewhere, which made the bar and its buttons look too big; the bar's text, buttons and spacing are now scaled to match, and the picture is 60% of the screen width, starting about 7% down.

## 2.11.1

- Stagecrowd video page: their page can come up in Japanese (英語実況 / 日本語実況 for the commentary, シアターモード for theater mode). The language button, the theater toggle and the dark/light switch are now found in either language, and the info column is found from its tab bar, so it hides either way.

## 2.11.0

- Stagecrowd video page now uses the same control bar as the app's other video pages, under the picture: time, progress, play, skip back / forward (Up / Down on them picks the skip size), mute, speed, language and full screen. Their own control bar is hidden and nothing else on the page can take focus, so the D-pad cannot wander into their controls. Full screen has focus first, the 8 second auto full screen is kept, and leaving full screen puts focus back on it. The three buttons above the player are gone.
- The language button (English / 日本語) stands in for the captions button, in this bar and in the full screen overlay on these pages, since their player has no captions to offer. The full screen overlay itself is unchanged and still shows in full screen.
- The picture is about two thirds of the screen width, centred, as large as fits above the bar, like the app's other video pages.

## 2.10.25

- Stagecrowd video page: Full screen, English and 日本語 are back above the player (Down goes to the player, Up from the player or its control bar returns to them). Still 30% smaller, and auto full screen is unchanged.

## 2.10.24

- PPV details page: once the show is over the "Your time" column and the "Show over" line are gone (the venue time stays). The heading is now the purple PPV chip with the status chip beside it. The step number sits on the same line as the step title. The match card now lists the participants for each match (from the official card, English names; subject to change).
- Stagecrowd video page: buttons are about 30% smaller and sit below the player (Up goes to the player, Down comes back to the buttons). After 8 seconds on the replay or live page it goes to full screen by itself, once; because browsers only allow that after a key press, the app sends an OK key press while Full screen has focus if the direct request is refused (new bridge call ppvPressOk).

## 2.10.23

- Stagecrowd video page: removed the yellow key-debug line.
- Home page, step 4: the pay-per-view show gets its own tile next to the next-live tile. It reads PPV · ON SALE SOON, PPV · ON SALE (price and sale end), PPV · LIVE NOW (red border, "Watch live"), or PPV · REPLAY ("Watch until Nov 15"), and disappears when the replay ends. Pressing it opens the show's details page, where the four steps and the Watch button are. The next-live tile now skips pay-per-view shows, so it keeps showing the next regular show.

## 2.10.22

- Stagecrowd video page: found why the commentary buttons could not be reached. The page script was being loaded twice, so there were two overlapping button rows, and the D-pad code was walking the hidden one. The whole script now runs only once per page.

## 2.10.21

- Stagecrowd video page: fixed a stray `+ +` in the button styles (introduced in 2.10.20) that dropped all of them, so the row showed as plain pink text. A small yellow line at the bottom left shows the last key pressed and what had focus, to find why the commentary buttons were not reachable.

## 2.10.20

- Shows menu: removed the temporary PPV playback-test link from the bottom of the list (the test is still step 1 on the details page).
- Stagecrowd video page: Full screen, English and 日本語 now sit in one row above the player, centred. Left/Right walk the row, Down goes to the player, Up from the player or its control bar returns to the row. The row takes focus first, and again when leaving full screen. Their logo header is hidden and the player is centred.

## 2.10.19

- Stagecrowd video page: the English / 日本語 buttons are now created once and kept. Their page re-draws its own controls often, and the old code rebuilt ours each time, which dropped the D-pad focus and made them unreachable. Their theater icon is hidden along with its label.

## 2.10.18

- Shows menu: tiles shrink to fit their content (no empty gap above the buttons), so more of the Past shows list is on screen.
- Stagecrowd video page: the commentary choice is limited to one English and one 日本語 button. Before, every element on the page that mentioned "commentary" got its own button, which produced the garbled strip.

## 2.10.17

- Stagecrowd video page: now uses their real markup. The light/dark switch is hidden by its own class, and their information tab bar is recognised under either name (Streaming or Distribution information) so the right-hand column hides reliably.

## 2.10.16

- Shows menu: show titles are cut to two lines so the Upcoming and Past tiles stay the same size with no big gap.
- Stagecrowd video page: their right-hand column, the theater toggle, the light/dark switch and the clickable logo are hidden. One column of buttons on the right in the app's style: Full screen (main action) and the commentary choice (English / 日本語). Up/Down walk the column, Left returns to the player, Up from the player's control bar or Right from the player goes to Full screen. Everything else on the page is made unfocusable so no hidden control can take focus.

## 2.10.15

- Show details page: step 3 is one Buy button that opens the phone QR screen. Buttons now have a single gold outline when focused (no double ring).
- Shows menu: the Upcoming and Past tiles are the same height, with buttons along the bottom.
- Stagecrowd video page: Full screen and Theater mode buttons restyled (dark, single gold focus), test report only on the test page, cookie banner and language chip hidden on every Stagecrowd page.

## 2.10.14

- Stagecrowd "Login is required" page (when Watch is pressed while signed out): dark look, gold Log in button, form-order focus and no test report, like the sign-in pages. Any Stagecrowd page using the same simple layout gets the same treatment.

## 2.10.13

- Stagecrowd player: the app's own full screen controls (play, skip, mute, speed, captions) now drive their video, and show its time and state. Before, only Exit full screen worked.
- Their player's control bar no longer traps the D-pad: Up from a bar button moves to our Full screen button, Down goes back to the video.
- Test report and the Full screen / Exit theater buttons only show on the player and test pages, not on their show page or cart pages.
- Back from a Stagecrowd page (or from the Buy on your phone code) now returns to the show's details page, not the page underneath. Back on the code closes the code first.
- Sign-in: the login page's D-pad order now reaches the register button (a hidden duplicate was taking its place), and the error line no longer overlaps the password label. If "Return to the original page" does nothing, the page goes where it would have gone by itself.

## 2.10.12

- PPV, step 3: Buy opens Stagecrowd's show page on the Purchase tab with the precautions tick box selected, then the cart, card and confirmation pages get the same dark look, gold action button and form-order D-pad focus as sign-in. The test report is hidden on all of them.
- New "Buy on your phone" button next to Buy: a full-screen QR code of their show page, with three short steps. Back closes it. (QR code library: qrcode-generator by Kazuhiko Arase, MIT license, bundled as assets/qrcode.js.)
- Watch now opens the replay's own address when the replay is up, and their Viewing page tab otherwise.
- Safety: while you are in a Stagecrowd session, a page on any other site (a bank's card-security check) gets no certificate leniency and none of the Stardom World scripts, and the top bar shows its padlock and address. The session ends when a Stardom World page opens.
- Forgot-password link on their login page shows one line of text instead of two overlapping.

## 2.10.11

- Stagecrowd: after signing in, their "Login is complete" page presses "Return to the original page" by itself, so you land back on the show page. That page also gets the dark look and no test report.

## 2.10.10

- The tag line on schedule cards and the details page (the purple PPV tag and its state, and the "NEXT LIVE" tag) was hidden by the site-wide rule that hides anything with "tag" in its class name. Renamed so it shows.
- PPV cards no longer show Remind me once the show is live, on replay or ended.

## 2.10.9

- Stagecrowd registration: their "Back to top" button after the email is sent now says "Back to the show" and returns to the show instead of their home page.

## 2.10.8

- Stagecrowd sign-in and registration: styled with their real page classes (buttons, titles, labels, links), a gold Log in / Send button, and the two "register" links on the login page now count as one stop in the D-pad order.

## 2.10.7

- Stagecrowd sign-in, registration and password pages: dark look to match the app, a gold main button, and a D-pad order that follows the form (fields, tick boxes, then the button) instead of jumping to the cookie banner and language chip. Up and Down step through the form, OK ticks a box, and focus starts on the first field. Their cookie banner is answered once with Reject All and then stays hidden; their language chip is hidden on these pages.

## 2.10.6

- Stagecrowd pages: the gold focus ring is now drawn on the visible button, link or checkbox label that holds the focus, also where their own styling hid it.

## 2.10.5

- Stagecrowd sign-in and registration pages: the on-screen test report is hidden there so it no longer covers the form and cookie banner.

## 2.10.4

- PPV steps go to the right place on Stagecrowd: Sign in opens their login page (which links to registration, and returns to the show page); Buy opens the show page on its "Purchase tickets" tab; Watch opens it on the "Viewing page" tab.

## 2.10.3

- PPV details page: one button per step (Run the test, Sign up / sign in, Buy, Watch); the "I've bought it" switch is gone. The buttons on this page now have a single gold focus outline instead of two.

## 2.10.2

- PPV: the Crimson Nightmare show was not appearing because the downloaded schedule (which has no PPV shows) replaced the bundled one. PPV shows from the bundled file are now added to the downloaded schedule.

## 2.10.1

- PPV, step 2: pay-per-view shows (sold and streamed by Stagecrowd) appear in the schedule with a PPV tag and a state taken from the dates alone: not on sale yet, on sale, live, replay, replay ended. The Shows menu shows a PPV card (with Watch replay while the replay is up) as the first box of Past shows, and the show details page gets a four step row: test playback, sign up or sign in, buy, watch. "I've bought it" is a switch you set yourself.
- The first PPV show (Crimson Nightmare, Oct 29) is in the bundled schedule. Its poster ships inside the app (private builds only).
- Stagecrowd pages: Back always returns to the show; a Full screen button and an Exit theatre button appear once a video is on the page; the test report shrinks to the corner.

## 2.10.0

- PPV, step 1 (private builds): Shows menu, Past shows column, "PPV TEST (TEMPORARY)": opens Stagecrowd's free playback test page inside the app. Stagecrowd pages run without any of the Stardom World scripts, with a thin bar on top (what Back does, and the padlock and address of the page), a visible D-pad focus ring, and a test report that stays on screen (page, video state, Widevine and codec support, errors).
- Stagecrowd pages never get past certificate errors, and only get protected-media (DRM) permission, not camera or microphone.

## 2.9.13

- Captions: the CC button always looks for captions first, also on a show that was live and is now on demand (it still uses the live-style player address, which 2.9.9 wrongly treated as "still live"). If the video has none, it says "Closed captions not available for this video".

## 2.9.12

- Live shows: the live player sends no end event when a broadcast stops (confirmed on a real show). While the live show's video page is open, the app now treats 90 seconds with no playback-time updates (and not paused) as the broadcast being over, and clears the LIVE states. If the time starts moving again it undoes that. The 3-hour limit still applies when the page isn't open.

## 2.9.11

- Schedule panel (Shows menu): while the first show is live its card gets a red pulsing LIVE NOW badge and a red "Watch live" button that opens the show's video page (the LIVE list if the page isn't known yet). Remind me and Details stay.

## 2.9.10

- Live shows: the Shows menu chip, the schedule panel card, the show details page and the "up next" transition screen all switch to a red LIVE NOW while the show is on (from the listed start, up to 3 hours).
- The show counts as over when the player reports it finished (20+ minutes after it was seen playing); otherwise it ends 3 hours after the start. The next show then takes over everywhere.
- Show details: shows with no match card yet say "Match card not announced yet".

## 2.9.9

- Captions: the CC button explained that live streams have no captions (replaced in 2.9.13 by a check for captions on every video).

## 2.9.8

- Live card: the tile is only redrawn when its text changes (about once a minute) instead of every 1.5 seconds, which also stops the poster being re-decoded each time.

## 2.9.7

- Live card: the status line (Next live / Stream is up / Started 12 min ago) moved from over the artwork to a dark label beside the LIVE chip at the top, so it is always readable.

## 2.9.6

- Live card: if the stream is already playing a few minutes before the listed start time, the tile says LIVE NOW straight away instead of "Starts in 1M".

## 2.9.5

- Live card: the grey testing line is gone.
- Each show now gets its own poster (the one under its title on the official schedule page) instead of one poster per month. The daily schedule update picks them up, the app downloads each once (small, kept on the device, removed when the show is over), and the poster appears wherever the app shows one. Until a show's own poster has downloaded, the month's poster is used.

## 2.9.4

- Schedule: the Tag League in Takasaki (Nov 8) now shows its match card on the show page. Other shows will get theirs as the official site posts them.

## 2.9.3

- Video pages: the focus outline on the first card of a related row is no longer cut off on its left. The page's own container clipped it, so the rows now sit a few pixels inside it (heading and cards stay aligned).

## 2.9.2

- Live tile: one gold outline when focused instead of two (the tile's own border is hidden while the focus outline shows).
- Video pages: cards in the related rows no longer grow on focus, so the first card's left edge isn't clipped by the row.

## 2.9.1

- Fixed the left edge being cut off: the video page's carousel was left in the site's own centred layout (huge cards) when a set didn't need reversing, so it is now always laid out like the others; the wide live tile no longer grows on focus, which clipped its left side.
- Fixed the View All tile in the New row being the wrong size while the live tile is shown.

## 2.9.0

- Live card: from 60 minutes before a show until 3 hours after it starts, the home page's "Next live" tile and the site's own stream card become one 16:9 tile (stream thumbnail, poster inset, title, time, venue). It shows STARTS IN (before), STARTING, then LIVE (red, pulsing) once the player reports play, or 15 minutes after the start. OK opens the player. Afterwards the normal cards come back.
- A card counts as the live show only if it is tagged [LIVE] and matches the scheduled show by name or Japan date. If the site's card isn't posted yet, the plain Next live tile stays.
- Testing aid: a small grey line on the tile shows state, card id, whether the player confirmed, and minutes to/from start.

## 2.8.5

- Sets now play in show order whichever way the site lists them. Nighter-style sets (listed in show order) start at the top match and play down the card; PPV-style sets (main event listed first, opener last, 【ダイゼロタイム】 matches at the bottom) start at the opener and play up. The direction is read from the match titles, not the video IDs, which run either way.

## 2.8.4

- Community: video titles are left to the page's English translation (they were shown in the site's Japanese), and the translated titles are kept for the Favorites pop-up and the menu's Top 5. The menu's Top 5 shows the site's own wording until the Community page has been opened once.

## 2.8.3

- Community menu shelf follows the other shelves: "Open Community" is the first link, the columns line up at the top, and the Top 10 became a Top 5 (large #1, then #2 to #5 on two lines each) ending in a "View all Top 10" link.
- Showing chips on a chart now have an x (subject and month/year); OK on one removes it. Clear all is still there.
- Pick a year no longer loads a chart: it shows the year strip with nothing selected (no request), and the chart opens when you choose a year. "More years..." in the menu does the same.

## 2.8.2

- Community, This month: searches the date as it is written at the start of match titles (2026/10), instead of 2026.10.

## 2.8.1

- Community menu shelf: the Top 10 now has its own styling on every page (ranks beside the titles on one line each, large #1 picture), instead of only on the Community page.

## 2.8.0

- Community is now a page: Most watched / Most favorited, This month / This year / All time / Pick a year (with a year strip, 2026 back to 2011), a large #1 with #2 to #4 beside it and #5 to #10 below (the large layout needs at least 3 results; fewer show as a plain row).
- Each chart is one search address (the site's own sort by plays or favorites plus a keyword) and opens with one request; nothing else is fetched. No play or favorite counts are shown.
- "This month" searches for the show's date at the start of the title (written 2026.10 by default). The page prints the words it searched for; if the site writes dates another way, change MONTH_FMT at the top of assets/community.js.
- Collections at the bottom of the page and on their own "See all" page: Places (venues), Shows and Titles & match types, from the lists the filter bars already use. OK opens the most watched; the Menu button opens the most favorited.
- A "Showing" row (place, metric, window) with Clear all appears when a collection is open; the year strip sits below it.
- Rank movement (up, down, new) since your last visit, kept on the device.
- Menu button on a chart video offers Favorites / Watch Later, like everywhere else.
- Community menu shelf: Top 10 most watched of all time on the left (large #1, then #2 to #10; kept from the last visit and refreshed at most once a day), with the page, windows, years, collections and Build a chart on the right.
- "Build a chart" opens the site's most-played list with the usual filter bar (Sort, Match type, Championship, Competitors, Show, Location, Year).

## 2.7.1

- My Favorites rows: the first tile is no longer clipped on the left.
- Pressing Right on the last tile of a row wraps round to the first tile.

## 2.7.0
- Home page: the site's "My Favorites" row under Recently Watched is replaced by your Watch Later row (the same list as on the My Favorites page; View All opens it). The app no longer loads the site's favorites page in the background when the home page opens.
- My Favorites overview: "My Faction" and "My Reminders" headings above the sticker and the tickets.
- Highlighted video tiles on the My Favorites pages and Recently Watched use the same gold outline and glow as the home page.
- Menu panel: Recently Watched shows a count once the My Favorites overview has read your history (Favorite Videos has none, because the count would need a request to the site).

## 2.6.1
- My Favorites menu panel: "Open My Favorites" only shows the gold highlight when it is the highlighted row, and rows that were opened before (such as Wrestlers) are no longer drawn dim. Visited links on the My Favorites pages are kept at full brightness too.

## 2.6.0
- Playlists can be named: "+ New playlist" (from a video's Add to a Playlist list) asks for a name with a text box that opens the TV keyboard, suggesting "Playlist 1, 2, ..." which you can keep. Press OK on the box to type; Enter saves once you have typed, or move Down to Save.
- Rename a playlist: Menu button on its tile on the My Favorites page opens Rename playlist and Remove playlist.

## 2.5.0
- My Favorites menu panel redesigned: "Open My Favorites" on top, then Collections (Wrestlers with photos in private builds, My Faction with its logo, Matches, Shows, each with a count), Lists (Watch Later, Recently Watched, Playlists, Favorite Videos, then your playlists by name) and your next three reminders (OK opens the event page).
- My Favorites pages: the Menu button on a video (Watch Later, Matches, Shows, or inside a playlist) now opens the same choices as anywhere else: add it to the other lists or remove it from this one. Wrestlers, factions, reminders and whole playlists still remove straight away.
- The first tile on the sub pages is no longer dimmed (the app's general highlight rule was fading it).
- The overview shows "+N more" beside the two reminder tickets when more are set.

## 2.4.2
- My Favorites and Recently Watched pages: the highlighted tile has a single gold border. The app's general focus ring (an outline plus glow) was drawing a second one on top.

## 2.4.1
- Menu: My Favorites sits under the account name and shows only when signed in.
- My Favorites page: the bottom hint bar is gone (the hint is at the top right), so the last row is no longer covered, and there is more room below it.
- Recently Watched page: tiles now use the home page card style (size, font, four-line titles) and are no longer cut off at the bottom.
- Focus: one gold ring around a highlighted tile (the second, glowing ring is gone).

## 2.4.0
- My Favorites: video tiles now match the home page (same size, font and four-line titles), and the last row is no longer cut off at the bottom of the overview and sub pages.
- Factions menu: just the faction names in one short list (no scrolling). Menu button on a name picks your one favorite faction; wrestlers are added from the Wrestlers list.
- New rows and pages: Playlists, Favorite Matches and Favorite Shows (View All opens the full page). The Menu button on a video now offers Add to Favorites, Add to Watch Later, Add to Favorite Matches (or Favorite Shows for a show / video set) and Add to a Playlist (pick one or start a new one, named Playlist 1, 2, ...). It also works while watching a video.
- On the My Favorites page the Menu button removes the highlighted item, including a whole playlist or a video inside one.

## 2.3.0
- New "My Favorites" section in the menu (replaces My Videos): Overview, Favorite Wrestlers, Watch Later, Recently Watched and the site's Favorite Videos.
- My Favorites page: your one favorite faction as a round sticker, your reminders as tickets, favorite wrestlers as cards, then Watch Later and Recently Watched in the same rows as the home page (four across, View All at the end). Private builds show wrestler photos (res/drawable-nodpi/wrestler_<name>.jpg or .png in the private branding folder) and faction logos; other builds show initials and the faction name.
- Menu button in the Wrestlers and Factions lists: on a wrestler it adds or removes a favorite; on a faction name it picks your one favorite faction (choosing another replaces it). A toast confirms each change, and favorites show a star.
- Menu button on a video card now shows a small choice: Add to Favorites (the site's list, as before) or Add to Watch Later.
- On the My Favorites page the Menu button removes the highlighted wrestler, faction, Watch Later video or reminder.

## 2.2.7
- Shows menu: the Remind me and Details buttons (and the show rows and bells) get the gold focus outline again.

## 2.2.6
- Event page: the match card has no title and sits higher, with slightly tighter boxes, so the last row is no longer cut off.

## 2.2.5
- Match card: the Japanese card is read from the Japanese page (no /en/, underscore after the date, e.g. /event/20261101_korakuen/; only the first dash changes, so korakuen-2 stays as it is). Where that page lists fewer matches, the rest show in English. The Nov 1 card now has its Japanese names bundled.

## 2.2.4
- Event page: the menu now opens over the show page and Back closes only the menu, so you stay on the show.
- Match card: wrestler names come from the site's English fighter list (the card itself shows machine-romanised names), and the daily job also reads the Japanese card for kanji names and match types, used when the app is in Japanese.
- Match card (private build only): one line break per match, after the first "vs".

## 2.2.3
- Event page: an "UPCOMING SHOW" header, the title now wraps on whole words, and the menu tab shows on the left like other pages.
- Event page: the match card is two columns so it fits without scrolling. The first show (Nov 1) has its card bundled with the app; the daily job reads the rest from each show's Matchups page and keeps team mates together.

## 2.2.2
- Home: the Next Live tile is now a wide card with the poster at the left and the details beside it (private builds). Public builds show a normal tile with a countdown instead of artwork.
- Shows menu: Upcoming Shows is wider and show names are kept on whole words.
- Gold show times now include the time zone, for example "10:30 PM EDT".
- Past wrestlers: Saki Kashima added.

## 2.2.1
- Event page: Back now closes it (it no longer leaves the app), and Left from the first button opens the global menu.
- Event page: a text match card (match type and who faces whom, no photos) appears once the site lists it. The daily job reads it for shows within 7 days.
- Shows menu: the Past Shows side is wider so show names stay on whole words; the Upcoming side is a little narrower.

## 2.2.0
- Schedule: the Shows menu now has two sides. Upcoming Shows (left) has a Next Live tile and the four shows after it, each with a bell; Past Shows (right) has All Shows and the shows list in two columns. A gold "NEXT 1D 3H" pill sits next to Shows in the main menu.
- Times are shown in your device's time zone, with the Japan time (JST) beside them.
- Event page: opens from a tile or row. Pick a reminder (15 minutes before, at start, 1 hour before, day before); press the same one again to clear it.
- Reminders show as a toast at the top right while the app is open.
- Home page: the Next Live tile is the first card of the first row.
- Loading screen between pages: an "Up next" line along the bottom when the next show is within 7 days (not on the launch splash).
- Poster art is only fetched and shown in builds that have the private branding folder; public builds show text only.
- The list comes from assets/schedule.json and is refreshed at most every six hours from the schedule-data branch, which a daily GitHub job (scripts/update_schedule.py) keeps up to date.

## 2.1.5
- Menu is in alphabetical order: Championships, Factions, Match Types, Shows, Wrestlers, Years. A divider then sets the account link apart as the last item, with a gold person icon.
- My Videos and Community now sit below the account name (still their own menu items). When signed out, the menu shows only "Log in" and neither appears.

## 2.1.4
- Special rules match type: Rumble added (list sorted A to Z).
- Menu: the Shows list now starts with "All Shows", shown above the columns. "All championship matches" also sits above the columns, and "Other title matches" is no longer listed in the menu (it is still in the filter bar).

## 2.1.3
- Championships are grouped, in the menu and in the Championship filter: Stardom (IWGP Women's removed, Kawaii of Kawaii added, with Cutest of Cute results included), New Japan (IWGP Women's, STRONG Women's) and Other Promotions (AEW, CMLL, POP, Regina di WAVE, ROH, RPW, Sendai Girls).
- For the short promotion names (AEW, CMLL, POP, ROH, RPW) the app removes search results whose title does not contain the name as a word. Other names for the same title are searched once and added to the list.

## 2.1.2
- Brings together 2.1.0 (menu lists A to Z, faction names open their faction pages, version number under the language toggle) and 2.1.1 (match types).
- Menu: no more red glow above and below the gold outline on the highlighted item.
- Menu: "Current Wrestlers" is now "Wrestlers", with a Past column next to the current ones, and the separate "Past Wrestlers" entry is gone, so the menu is one row shorter.
- Filter bar: past wrestlers have their own column in the Wrestler and Competitors lists.

## 2.1.1
- More specific match types, in the Match type filter and in a new Match Types entry in the menu, both laid out as a shelf with headings: Singles & tags, 3-Way, 4-Way, 5-Way & 6-Way, Multi-person and Special rules.
- 3-Way and 4-Way are split into Battle, Tag Battle (Tag Team matches included) and Trios, and each shows only its own videos. The site's search finds the shared words, so the app takes out titles that do not belong, including pages added as you scroll.
- New: 5-Way (5Way and Five Way included), 6-Way, Ladder, Gauntlet and High Speed. 8-person now includes 8-man videos.
- Other spellings (5Way, Five Way, 6Way, Six Way, 8-man) are searched once each, one after the other (1.3 s apart), and added to the list.
- Choosing a filter from a page opened by the menu no longer repeats the menu's own search word in the keyword.

## 2.1.0
- Menu, Shows: listed A to Z like the Show filter's drop-down (All tournaments stays on top), reading down each column.
- Menu, Championships: same order as the Championship filter (Any championship match, then A to Z, Other title matches last).
- Menu, Factions: each faction's name is now a link to its faction page.
- Faction pages: if the filter bar is ever missing above the video grid, it is put back.
- A small grey version number sits under the language toggle in the menu, in the space that was already there.

## 2.0.9
- Same as 2.0.7 (video starts quickly, keeps your place, video row on set pages, focus recovery) with the temporary on-screen player line turned off.

## 2.0.7
- When the player has to be loaded again, it now keeps your place: the video that had resumed where you left off (for example at 5:00) used to jump back to 0:00 after the reload. The app reads the position first, then starts the new load at that time.

## 2.0.5
- First video of a page sat on the spinner for about 15 seconds: in the recording the picture only appeared after the player was loaded again. The app now loads the player again after 5 seconds if it is still at 0:00 (Play is still requested at 1.5 s), and once more at 16 seconds if needed. A video that has played, or that you paused, is left alone.

## 2.0.4
- Videos now get a Play request straight away (1.5 s and 4 s after the page opens, if still at 0:00) instead of waiting about 8 seconds; the player reload follows at 14 s. A video that has played, or that you paused, is left alone.
- Pages of a video inside a set (the address contains /set/...) now get the same video row as the main page: same cards, one-by-one Left/Right, a View All tile at the end, and Up to the player. They were showing the site's own row before.

## 2.0.3
- On some video pages the remote could not get back up to the player buttons because keyboard focus had landed on a plain page block. An arrow key now treats that as lost focus: Up/Left/Right go to the player bar, Down goes to the first video in the row.

## 2.0.2
- A video that never starts on a page (spinner forever, before full screen): after 8 seconds the app asks the player to play, after 18 seconds it loads the player again (once), after 40 seconds it asks once more. Videos that have played, or that you paused, are left alone.
- Down from the player bar now finds the video row on set pages too (it only looked for one kind of card before), and ignores anything above the bar.

## 2.0.1
- Video that never starts: the automatic switch to full screen now waits until the picture is really moving (a bare "play" signal can arrive while the video is still loading). If a video still sits at 0:00 in full screen, the app asks it to play after 10 seconds, and after 25 seconds leaves full screen and loads the player again (once).
- After leaving full screen the remote could stop reaching the related videos (arrow keys only scrolled the page). The app now takes keyboard focus back to the page, and if focus is ever nowhere the arrow keys put it back: Down goes to the first related video, the others to the player's button bar.
- Temporary: a small black line at the bottom-left of the screen shows the player's state (full screen, focus, last player signal, time) so a photo shows what happened if it goes wrong again. It stays on screen, including in full screen.

## 2.0.0
- Release 2.0.0: Redesigned TV navigation with slide-out side menu, Factions and roster explorer, advanced match/event filters, universal TV player control bar with quality selector and 30s/60s seeking, poster-style onboarding guide, and restyled TV login page.

## 1.3.135
- Cookie card: the grey "Choose one to continue" line (which showed with a light highlight) is gone, and text on the card can no longer be selected.
- After the cookie banner is answered, anything of it still stuck to the bottom edge of the screen (an empty strip or bar) is put away.

## 1.3.134
- Cookie banner: when the site shows its cookie banner (found by its Allow / Deny buttons, on any page), a large card in the new look appears above it with the same two choices, Deny and Allow all, with Deny selected. Left/Right switches, OK answers. Pressing a button presses the site's own button, so the answer is the site's real answer. If no banner appears, nothing is shown.
- Log in page: the logo drawn over the top is gone, and so is the grey status line at the bottom.

## 1.3.133
- Log in page: everything now fits on screen. The empty space at the top is gone, and the heading, fields, buttons and the two links are a little smaller and closer together.
- The Japanese heading "ログイン。" is marked as not to be translated, so it no longer turns into "Log in." in English.

## 1.3.132
- Log in page: the site's top bar holds its own small login form, and the styling was being applied to that one instead of the real form. It now picks the real form (the password field outside the top bar), and the top bar stays hidden. The top bar's "New registration" link is no longer brought back.

## 1.3.131
- Fixed: the login page styling in 1.3.130 also ran on the Home page (which has a hidden login form), bringing the site's old header back and adding the sparkles and status line. It now only runs on the login page.

## 1.3.130
- Log in page: the look is now also set directly on each element, because the site's own rules were out-ranking the style sheet. It re-applies as the page settles and when the focus moves. The site's top bar (categories, search, log in, language) is hidden on this page, and boxes around the form lose their frames. The two helper links stay. The grey status line at the bottom now also shows the scale values.

## 1.3.129
- Favorite guide picture: the toast with the heart now pops up over the video grid, not over a full-screen video.
- Guide captions are always one line (the text shrinks to fit), so the full-screen text no longer changes between one and two lines, in English or Japanese.

## 1.3.128
- First-run guide pictures are animated, like the pointer screen: Move around (the red focus box travels over the cards), Menu (the menu slides out, then the sub-menu flies out of it), Favorite (a toast pops up with the heart in it, replacing the heart over the video), Full screen (the video control bar slides up) and Language (the switch slides to the other side).
- Full screen text is now "Down for controls. Left/Right skips. Back exits."
- Log in page: the styling is applied even if the form appears late or sits at another address (it now finds the page by its password field and retries for about ten seconds). The site's two links under the form ("If you are unable to log in", "Register here") are kept. A small grey status line at the bottom of the login page shows what ran, so a photo can show what happened.

## 1.3.127
- First-run guide: the language-switch screen now comes right after the menu screen (4 of 7), with the text "Language switch at bottom of the menu." The full-screen screen is last and reads "In full screen press down for controls." then "Left/Right to skip. Back to exit." on two lines (the caption box is a little wider so the text stays full size).
- Log in page: closer to the mock-up using styling only, no change to the form itself: dotted background, sparkles, bilingual field labels (EMAIL ・ メール, PASSWORD ・ パスワード), a yellow glow around the selected Log in button, and the site's own boxes made transparent.

## 1.3.126
- First-run guide redesigned in a bold poster style: black background, a Japanese headline with a short English line, one yellow caption, and a TV and remote drawn in a yellow frame (a wrestling match on the TV where it fits). Order is unchanged: language screen first, then seven guide screens.
- Buttons are pills in the existing order, Skip to log in, Back, Next, with Next selected by default (yellow). The welcome screen has Skip to log in and Next; the last screen has Back and Log in. The splash logo stays where it is on the language and welcome screens.
- The pointer screen is now an animated demonstration: the app's own wand pointer moves to a "verify you are human" box while OK is held, and the box gets ticked. The pictures are small web pages in assets/guide.
- Log in page restyled to match: a yellow Japanese heading, white-outlined fields and pill buttons (Log in is yellow when selected). The explanatory line is hidden.
- Not built on a device yet: please check text sizes and the pictures on the TV.

## 1.3.125
- Slide-out menu: Left on a top-level menu row (with no list or drop-down open) now closes the menu, like Right and Back. Inside a list beside the menu, Left steps back to the menu row first.
- First-run guide: the menu screen now explains the lists that open beside the menu, that Left steps back and closes the menu, and the current section names (Home, Factions, Wrestlers). Its picture shows a list opened beside the menu. English and Japanese.

## 1.3.124
- Home list: any row name still in Japanese after the known names are applied is now translated to English once (one short translation request per new name, then remembered), so new or unusual rows no longer stay Japanese. The first time a new row appears it may take a few seconds to turn English.

## 1.3.123
- Language switch menu reopening made sturdier: it keeps trying for a few seconds, covers a page that reloads or rebuilds itself while translating, and stops once the menu is closed.

## 1.3.122
- Switching language from the slide-out menu: the menu now comes straight back (with the language switch selected) as soon as the reloaded page appears, instead of leaving you on the bare page. The page reloads and translates behind it.

## 1.3.121
- Home list: championship rows (IWGP Women's, World of Stardom, Wonder of Stardom, High Speed) and decade rows like "2020s" now show English names. The Home flyout is slightly wider so long titles fit.

## 1.3.120
- The shelf menu is now the only slide-out menu; the Left-key switch to the classic menu is gone.
- Home list now shows English names (it was showing the Japanese names the home page uses). The app learns both names for each row as the home page loads.
- Current and Past Wrestlers flyouts are wider so long names like Utami Hayashishita stay on one line.

## 1.3.119
- Home in the slide-out menu now opens a list instead of going straight to the main page, in both menu styles. The list starts with "Main page", then the categories the main page features.
- Shelf menu: every section now opens as a flyout. Added Home, Championships, Factions (columns of members per faction), My Videos, Community and the account menu. Current Wrestlers is now plain alphabetical columns with no factions, like Past Wrestlers.

## 1.3.118
- Trial: shelf menu. In the slide-out menu, Shows, Years, Current Wrestlers and Past Wrestlers now open as a panel to the right of the menu instead of an inline list. Right or OK opens it, arrows move between entries, OK goes there, Left from the first column or Back returns to the menu row. Current Wrestlers is a column per faction; Past Wrestlers is alphabetical columns. Home, Championships, Factions, My Videos and Community stay inline.
- Press Left on any top-level menu row to switch between the shelf menu and the classic inline menu; a short note at the bottom says which one is showing. The choice is remembered, so the two can be compared side by side before one is picked.

## 1.3.117
- Slide-out menu: the house icon and logo row at the top is now also a drop-down. OK still opens the main page; Right opens or closes a list under it of the rows the home page itself shows (New, Big Match and so on). The app notes those rows each time the home page loads (no extra request) and keeps the last list, so it follows whatever the site features; until the first visit it shows the five known ones.
- Shows now means the big shows only: "All tournaments", then the same list as the Show filter. Each opens a search for that show with the Show chip set and the tournament bar on top. Big Match, English Commentary, LIVE & On-demand and the 5★STAR GP special feature live under Home.

## 1.3.116
- Year pages (2011–2026) now use the match filter bar with the year already set as a chip, instead of the tournament bar.
- Show and Location drop-downs added to the match filter bar (search results, championship pages, year pages), same lists as the tournament bar. These add the show or venue name to the keyword search, so combined with a wrestler or match type they only find videos whose title or description names that show or venue.
- Faction pages: once a member is chosen, a filter bar (Sort, Match type, Championship, Competitors, Show, Location, Year) sits above their videos. Picking a filter opens a search for that member with the filter applied and the member as the first chip. Left from the first pill goes back to the member list; Up from the first row of videos goes to the bar.

## 1.3.115
- The in-page control bar (play, -/+, mute, quality, speed, full screen) is now also built on event (set) pages that have a player, not only on single-video pages. It still only appears when the page has the player.

## 1.3.114
- The championships added to the side menu now open with the championship as the removable chip and the wrestler pill left on "Wrestler" (any wrestler), instead of treating the championship as the search subject.
- The four older championship pages (IWGP Women's, World of Stardom, Wonder of Stardom, High Speed) now show the same filter bar as the search pages (Wrestler, Sort, Match type, Championship, Competitors, Year) with their championship chip already set. Changing anything there opens a keyword search for that championship.
- Removed the Probe (the menu entry and all its code).

## 1.3.113
- Side menu, Championships: the four site pages stay, and the filter bar's other championships are added under them (Artist, Future, Goddess of Stardom, NEW BLOOD Tag Team, Any championship match, Other title matches). These open a keyword search with the filter bar on top.

## 1.3.112
- Show list: added All Star Grand Queendom, New Year Dream, Spring Vacation, Supreme Fight, The Conversion and To the World (found with the Big Match probe); Dream Queendom now searches "DREAM QUEENDOM" so it no longer also catches All Star Grand Queendom.

## 1.3.111
- Probe on a category page (Big Match, English Commentary, LIVE & On-demand, 5★STAR GP special): reads that category's pages one at a time, 1.2 s apart (at most 12), and lists the show names found in quotes in the titles with how many times each appears, so more shows can be added to the Show list. Run it from the menu's Probe entry while on the Big Match page.
- The Tournament Archives bar (Sort, Location, Show, Year) now also appears on category pages such as Big Match, English Commentary, LIVE & On-demand and the 5★STAR GP feature, replacing the site's sort row there. The four championship pages keep the site's own layout.
- The Show drop-down is now a three-column shelf, so a long list no longer runs off the bottom of the screen.

## 1.3.110
- Filter bars (wrestler search pages and Tournament Archives): the drop-down row and the "Showing" chip row now line up with the left edge of the first video thumbnail.
- 5★STAR GP show now searches "5★STAR".
- Location names are marked as not to be auto-translated (a prefecture was showing up as "Clean"/"Cleaner" on one TV).

## 1.3.109
- Tournament Archives bar: the page's sort row is now a Sort drop-down (Newest, Oldest, Most played, Most favorited) like the wrestler filter bar, and the old row is hidden.
- City and Venue are merged into one Location drop-down shelf: prefectures as gold headings with their venues underneath, in columns. Picking a prefecture searches the prefecture name; picking a venue searches the venue.
- Show: 5★STAR GP now searches "GP" (the old "STAR GP" matched poorly). Added NEW BLOOD and Queens Dynasty; added Toyohashi and Toyota Gosei venues under Aichi.

## 1.3.108
- Tournament Archives gets a filter bar: City, Venue, Show and Year. Each is a fixed list (kept in assets/event_filters.json, edit freely: the name you see and the word searched for), so opening one loads nothing; picking one adds the word to the site's keyword search and opens the results (one request), with a "Showing" row of removable chips and "Clear all". Clearing everything returns to the plain archive page.
- Year on its own searches for the year, which also finds match clips from that year, not only events; picking a city, venue or show with it narrows it to events.
- Probe: on the Tournament Archives page (or its filtered results) it now runs nine one-off test searches to check how events are titled and what a year search returns.

## 1.3.107
- The first pill in the filter bar is now the page's main subject: "Wrestler: Syuri". It opens the faction shelf; picking another wrestler switches the whole page to them and keeps any match type, championship, competitor and year already set. "Any wrestler" clears the subject. On a keyword search that is not a known wrestler it reads "Search: ..." and works the same way.
- The "Showing" row starts with the subject as a highlighted chip (no x on it), followed by the removable filter chips.

## 1.3.106
- Filter bar: the sort now says "Newest" (the site's own order) instead of "Default", and the Default row is gone. Newest no longer adds any sort setting to the address, so clearing every filter gives the plain search page.
- A "Showing" row of chips appears under the drop-downs for each filter in use (press OK on a chip to remove it), with "Clear all" at the end. Down from the bar goes to the chips, then the videos; Up from the first row of videos goes back to the chips.
- Competitors shelf: names no longer wrap onto two lines; factions run alphabetically left to right and wrestlers alphabetically within each faction.
- Championship list is alphabetical (Any championship match first), and the last row is now "Other title matches".

## 1.3.105
- Search pages (wrestler pages and keyword searches) get a filter bar in place of the sort row: Sort, Match type, Championship, Competitors and Year. Every list is fixed, so opening one loads nothing; each choice adds words to the search and opens that result page (one request, like any list), and more results load as you scroll as before.
- Match type: Single match, Tag team, 3-way, 6-person, 8-person, 8-man, Battle royal, Cage match.
- Championship: any championship match, the individual titles as written in the video titles, and an "Other" row for the older "Title Match" wording.
- Competitors: a shelf with a column per faction (same list as the Factions pages).
- Year: 2026 back to 2011. Finds titles that start with the date, so a few older clips without a date in the title are not found.
- "Clear filters" appears when any filter is set. Up from the first row of videos returns to the bar; Down from the bar goes to the videos. Back closes an open drop-down.

## 1.3.104
- Probe, round 3: on a search or category page it lists the page's own search form fields and runs nine one-off test searches, 1.2 seconds apart (year, a third word, venue, search inside a category), to see which filters can be done through the web address alone.

## 1.3.103
- Probe, round 2: on a search page it now only runs the follow-up tests (which list-data address filters by keyword, whether match videos carry a description in the list data, and how the search treats two names, "Cage", "Battle Royal", "Singles" and "Title Match") and shows the results compactly.

## 1.3.102
- Probe: also reads the site's list data on every page, lists links to sets (events), and on a search page tries three test searches (two names, "Tag Team", "Steel Cage").

## 1.3.101
- The Probe button is now in every build (including the public test build), not just your own, while the data is being checked.

## 1.3.100
- A "Probe" button next to the language switch in the side menu. It lists, on screen, everything the current video page or list page and the site's data address say about the videos (tags, categories, descriptions, data fields), paged with Left and Right, to find out what could be filtered on. Back closes it.

## 1.3.99
- Menu: a little less space around the logo at the top, so the whole list fits above the language switch without scrolling.
- Menu: Current Wrestlers now lists everyone in the factions list, alphabetically (Japanese names are kept where the app already had them).
- Home page: the Most Watched and Most Favorited rows are removed (the Community menu entries stay).
- Recently Watched (menu entry and the row's new View All tile) now opens a video grid page like My Favorites, built from the viewing history already on the My page, with no extra request. The My page link in the account section is unchanged.

## 1.3.98
- Faction pages: fixed the faction logo showing the Stardom header logo instead (the app's header-logo swap was catching it).

## 1.3.97
- Faction pages now open with no wrestler selected: the right side shows the faction name and a prompt to choose a wrestler. Videos are requested only when you pick a member. The results of the page the app just opened are kept quietly, so the first member in the list loads instantly if chosen.
- Faction logos now come from the private branding folder (res/drawable-nodpi/faction_logo_<name>.png) instead of the wrestling site, so nothing is fetched from their site. Builds without those files show text.

## 1.3.96
- Menu: Factions now sits above Current Wrestlers.
- Faction pages: faction names no longer break in the middle of a word, the member count is gone, and in builds that show logos the logo is centered at the top of the left side with the faction name below it (laid out the same as in public builds).

## 1.3.95
- New Factions entry in the side menu, listing STARS, COSMIC ANGELS, God's Eye, NEO GENESIS, HATE, Mi Vida Loca, Itoh Respect Gundan and Unaffiliated. A faction page keeps its members in a list on the left; pressing OK or Right on a member loads that member's videos into a grid on the right, loading more pages as you move down. Left from the grid returns to the member list, and Left from the list opens the main menu.
- Only one request is made at a time, a second apart, and each member's first page is remembered on the TV for 12 hours so reopening one costs nothing. If the site asks for slower access, loading pauses for ten minutes.
- The faction names live in app/src/main/assets/factions.json (edit it when members change). Faction logos show only in builds with the private branding folder; other builds show text.

## 1.3.94
- Full screen: Left and Right now skip 30 seconds per press (60 seconds while held or with the fast-forward / rewind keys), instead of 10 and 30.

## 1.3.93
- Skip size: the -/+ buttons (in full screen and under the picture) now skip 30 seconds by default. Press Up or Down while one of them is selected to choose 10s, 30s, 1m, 5m, 10m or 30m (a small list shows the choice and both buttons change their label); OK then skips by that amount. Nothing needs to be held down.

## 1.3.92
- Full screen: the button bar is now the same compact one-row design as the bar under the picture (time, slim progress bar, smaller buttons), so it covers less of the picture.
- The bar under the picture no longer shows the captions button; captions (EN / 日本語) are only offered in full screen, where they are drawn.

## 1.3.91
- Video pages: closed the gap between the picture and the control bar, removed the thin grey outlines around the player and the bar, and asked the player to hide its own control bar (controls=0) since the page's bar replaces it. If the player ignores that for live events, its bar will still show.

## 1.3.90
- Video pages: fixed the new control bar being cut off (it now sits just above the related videos instead of inside the player's clipping box), and focusing the bar (on load, after full screen, or coming up from the row) now scrolls to the top of the page so the title and the top of the picture are never cut off.

## 1.3.89
- Video pages: a compact control bar under the picture (time, progress, then Pause, -10s, +10s, Mute, CC, quality, speed, Full screen), styled like the full screen bar. Keyboard focus now lives on these buttons instead of inside the player frame: Left/Right stop at the ends (Left before Pause opens the menu), Down goes to the first related video, Up from the first related row comes back to the bar. This fixes getting stuck or lost in the player's own controls. The progress bar is display only; skip with -10s / +10s.
- The bar and the full screen bar share one button list, one set of labels and one set of actions, so changing a control changes both. After leaving full screen, focus returns to the Full screen button.
- Captions: the CC button cycles Off / EN / 日本語 as in full screen; the app's own captions are drawn in full screen.

## 1.3.88
- Video pages: the related-videos rows are now built exactly like the main page rows (same cards, sizes and View All tile) and use the main page's navigation: Right/Left move one video at a time and focus follows the row, Up/Down move between rows and to the player. The site's own carousel stays in the page hidden because play-next reads it. This replaces the 1.3.87 tile.
- Leaving full screen now re-lays out the player so the picture no longer sits shifted down and right with its edges cut off.
- Pressing Left at the player's Play button stops there instead of jumping to hidden controls in the top corner of the player.

## 1.3.87
- Video pages: the related-videos row now ends with a "View All" tile (same look as the main page rows) and the small "View all" text link above the row is hidden. The tile is skipped by auto-play-next.
- Includes everything in 1.3.86, 1.3.85 and 1.3.84.

## 1.3.86
- Video pages: the player now sits lower, under a title bar with the video's name (gold marker, large white text). The menu stays on the side tab: press Left on the first related video to open it (Left inside the player still rewinds). The edge tab is shown on video pages again.
- Up from the player no longer sends focus to the hidden old header (which lost focus); with nothing above the player it now stays put. Down only leaves the player when there is a video to land on.
- Up from the first row of related videos now goes straight to the player.
- Includes everything in 1.3.85 and 1.3.84.

## 1.3.85
- Intro screens: a new "The menu" screen after "Moving around" explains how to open the menu (Left on the first video of a row or list), how to close it (Right or Back) and what is inside, with a small drawing. The language screen now points to the menu's language switch instead of the old header button. (New installs only; no "what's new" logic for people who already saw the intro.)
- Includes everything in 1.3.84 (the left slide-out menu).

## 1.3.84
- New left slide-out menu replaces the site's top header on every page. Press Left on the first card of any row or list to open it, Right (or Back) to close it. It holds: search, Home with the logo, Shows, Championships, Years (current year back to 2011), Wrestlers (opens the search box), My Videos (Recently Watched, My Favorites; signed in only), Community (Most Watched, Most Favorited), then your account (or Log in) and the EN / 日本語 switch at the bottom. Groups open one at a time.
- A slim arrow tab on the left edge shows the menu is there, and "Press Left for the menu" appears on the first three launches of the home page (it stops once the menu has been opened).
- Left on the home banner opens the menu (Right still changes slides). Long titles in the menu wrap at spaces, never inside a word.
- The account is now a drop-down in the list like the others (My page, Log out, ...), the language switch is a full-width pill at the very bottom (reached with Down), and Wrestlers is split into Current Wrestlers and Past Wrestlers, each name opening a search for that wrestler.
- Menu search: OK on the search box now opens the on-screen keyboard, and a blue microphone at the right end of the box starts voice search (press Right from the box to reach it).
- Menu: more room around the logo, slightly larger text, and the list sits centred in the space so it spreads evenly if items are added.
- Every destination page (shows, championships, years, wrestlers, My Videos, Community, search results) now starts with a title in the home-row style: gold bar and large white text, lined up with the first video card.
- Menu in Japanese mode: Shows, Championships, My Videos, Community and wrestler names now show in Japanese (the site's own category names), and the page titles follow. The 2020 entry in Years now opens the site's correct page.
- The blue microphone beside the menu's search box stays as an icon only: it is not selectable and does nothing (the keyboard's own microphone key does the job).
- Account name and links in the menu now get translated (they come from the hidden header, which the translator skips) and the English is remembered so the next opening shows it at once.
- Menu search: uses the site's own search box (and the page's tidy-up that hides stray search boxes now leaves the menu alone) (the one the old header had, which opens the keyboard properly), moved into the menu while it is open; the blue microphone beside it starts voice search. The logo sits evenly between the search box and the first item. "New" is the first entry in Shows (it opens whatever the home page's New row sends its View All tile to).
- Sort bar on listing pages (Registration date / Number of plays / Number of favorites / Price): larger text, centred, evenly spaced, with one arrow after each label that no longer overlaps the text.
- The home page content now starts higher, since the header is gone.

## 1.3.83
- Home page: a new "Most Favorited" row (the site's most-favorited videos, first 12, then a "View All" tile for the full list sorted by favorites) is added as the last of the new rows.
- The "Favorites" row is now titled "My Favorites" (English).
- Row order under "NEW" is now: Recently Watched, Most Watched, Favorites, Most Favorited. Each row lands in its correct place whichever finishes loading first.

## 1.3.82
- Home page: a new "Most Watched" row (the site's most-played videos, first 12) sits below Favorites and above Tournament Archives, followed by a "View All" tile that opens the full list sorted by plays. It is shown to everyone, signed in or not. It loads with one small request (no hidden page) shortly after the page appears, and its last-known contents are saved so it is in place from the first paint on later visits.

## 1.3.81
- Home page, signed in: "Recently Watched" is now row 2 and "Favorites" row 3, directly under "NEW". Their last-known contents are saved on the device and drawn with the page, then refreshed in the background, so they are in place from the first paint after the first visit. If a row arrives late, the highlighted card stays where it is on screen.
- Signing out clears the saved copies.

## 1.3.80
- Home page, signed in: a "Favorites" row below "Recently Watched" shows the first 12 favorites, followed by a "Show All" tile that opens the Favorites page when there are more.
- "Recently Watched" is left out entirely when the viewing history is empty, without the background page load used before.

## 1.3.79
- Home page: signed-in viewers get a "Recently Watched" row as the last row (above Return to Top), built from the Viewing history on the site's My Page. It looks like the other rows. Signed-out viewers, or an empty history, show nothing extra.

## 1.3.78
- Home page: the banner and rows no longer shift while the page loads or when you come back to it from another page. The site's own banner and rows are hidden from the first paint, and the grid is held at a fixed distance from the top every frame while the header settles.
- The Categories box shows the same gold focus ring as the other highlighted items instead of a red one.

## 1.3.70
- Video listing pages: Up/Down now moves one video at a time and scrolls it into view (a card is a single stop, so it no longer takes several presses).
- Adding a video to favourites outside the Favorites page now only shows the toast; the card and thumbnail are left untouched. The Favorites page keeps its dimming and toast on removal.
- The large advanced-search block at the bottom of video listing pages is hidden, so it no longer flashes up while more videos load. The header is unchanged.

## 1.3.69
- Under the hood: Added groundwork for translated closed captions. The feature is off in public builds for now, so the CC button behaves as before.

## 1.3.64
- Full-screen player bar: new quality button (cycles Auto and the available resolutions, e.g. 1080p / 720p) and a shorter speed button that just shows the rate (1.0x).

## 1.3.66
- Home row titles are bold.

## 1.3.65
- Home video rows: row titles use the site's header style (gold bar, white Arial text) instead of gold lettering, and each row ends with a "View All" box that opens that row's full list.

## 1.3.68
- Caption debug panel: also handles live-event embeds (vimeo.com/event/...) by reading the embed page for the video's config link.

## 1.3.67
- Full-screen player: pressing the CC button now also shows a caption debug panel (the player's caption tracks, how many caption lines it reports, and whether the player's caption files can be read). It hides after a few seconds or when another button is pressed.

## Unreleased
- Repository cleanup for sharing: generic placeholder artwork, optional private branding folder, README,
  license, contributing guide, issue/PR templates and automatic APK builds.

## 1.3.63
- Hero banner: 5% smaller (95% width) instead of 10%; its focus glow now matches the video thumbnails (same ring and glow size).

## 1.3.62
- Home hero banner: 10% smaller and centred instead of full width, with rounded corners; the gold focus ring now wraps the rounded edge. Banner images still come from the live site as before.

## 1.3.61
- Header: Favorites stays on one line; the category box is now the same width as the search box, reads CATEGORIES (カテゴリー) and has its arrow in a box on the right, like the search button. Removed the temporary position note.

## 1.3.60
- Header cleanup: logo moved to half its previous distance from the left edge; search and category boxes share the same top and height; Favorites, the account name and the language switch are centred vertically on them; account names longer than 8 characters before "-san" are shortened with an ellipsis.

## 1.3.59
- Account menu: fixed the account name disappearing from the header (the whole account block was being hidden instead of just its panel), and removed the false "menu not found" note when signed out.

## 1.3.58
- Account menu: the account name (a plain label on the site, not a link) is now made focusable and is what opens the menu list; Left from the language switch lands back on it.

## 1.3.57
- Account menu: hide the site's whole dropdown panel (not just the list inside it), using the markup of the site's account menu.

## 1.3.56
- Account menu: more flexible detection of the site's menu. Temporary: if it still cannot be found while signed in, a short note lists what the header contains.

## 1.3.55
- Account menu: it no longer drops down by itself. Press OK on your account name to open the menu as a list in the middle of the screen (same as the category list), move with Up/Down, OK to choose, Back to close.

## 1.3.54
- Header: Right from the account menu now reaches the language switch (it was stuck inside the account menu), and Left from the switch goes back to the account.

## 1.3.53
- Language switch: smaller text and box; grey outline when idle and gold with a glow when focused (previously the other way round).
- The page no longer scrolls sideways when focus reaches the far right of the header, which exposed the right edge of the hero banner after switching language.

## 1.3.52
- Header language button is now a two-position switch (EN | 日本語) in the same gold style as the language screen, with the active language filled in gold.

## 1.3.51
- Fire TV: the header's category list now opens as an app list with a clearly lighter highlight on the focused row and no radio buttons, matching the Sony TV. Other devices are unchanged.

## 1.3.50
- Sign-in check: starts as soon as the page begins loading and checks every second for up to 10 seconds. If it still cannot tell, the app loads the main page instead of the guide.

## 1.3.49
- Signed-in launches no longer open the guide by mistake on slow devices: the sign-in check now starts as soon as the page is mostly drawn and is given 25 seconds before the app gives up.

## 1.3.48
- Language screen: the buttons were being squeezed off the bottom of the screen, so the prompt is now a single line.

## 1.3.47
- Language: the guide now starts with a choice of English or 日本語 (your device language is pre-selected). The choice is saved and used everywhere: the guide, the login page, the site, the language button and the full screen controls. Until a choice is made the app follows the device language.

## 1.3.46
- Japanese: when the TV is set to Japanese, the guide slides and buttons, the restyled login page, the full screen control bar and on-screen messages appear in Japanese. Other languages stay English.

## 1.3.45
- Log in from the guide: the guide now fades straight onto the login page in whatever state it is in (no waiting for a ready signal, no timed fallback, no timing note).

## 1.3.44
- Log in from the guide: shows "Opening log in..." while the login page finishes, no longer waits a fixed 7 seconds if the page's own ready signal is missed, and shows a temporary timing note to find where the time goes.

## 1.3.43
- New start sequence: splash logo alone, sign-in check, then either the loading bar under the logo and the main page (signed in) or the guide with the logo in the same place (signed out). The login page loads quietly behind the guide so "Log in" opens it without a wait. After signing in: transition screen, then the main page (no second splash). Backing out goes through the transition screen to the signed-out main page.

## 1.3.42
- Start: the splash logo is always on screen first. When signed out, the guide takes over from the splash with the logo in exactly the same place.
- Login: the site's own login page, restyled to match the guide (colours, fonts, sizes, gold focus highlight, Down/Up between email, password, Log in and Continue without logging in). The earlier built-in login screen is gone, so the site's own checks, errors and retries apply. Back leaves to the normal signed-out start.

## 1.3.41
- Signed-out experience now shows every time the app starts signed out (not just once), and a signed-in person who was signed in last time goes straight to the splash.
- The login is now part of the guide: a native screen in the same colours and fonts with large fields, a clear gold highlight, Down/Up through email, password and Log in, and the on-screen keyboard's Enter moves on or submits. Sign-in is carried out on the site's own login form in the background, so the site's error messages are shown and you can retry. If the site asks for a human check, its own login page opens instead.
- Back from the login screen (or "Continue without logging in") goes to the normal signed-out main page.

## 1.3.40
- Start: until the guide has been seen, the app shows a plain black screen while it checks whether you are signed in (up to 8 seconds), then shows the guide (signed out) or the splash (signed in).
- The guide's "seen" flag was reset so everyone who tried the earlier test builds sees it again.

## 1.3.39
- First-run guide now opens straight away (no splash first) for anyone who is not signed in, with the site loading quietly behind it; signed-in people skip it.
- Login page restyled for the TV: no header, larger gold-and-black fields, first field focused, Down/Up move between the fields and the button, Enter submits. Failed attempts and retries still work as on the site.
- More reliable sign-in detection on slower devices (Fire TV).

## 1.3.38
- First-run guide for people who are not signed in: six short slides (moving around, favorites, cursor mode, full screen and autoplay, language) with a Skip button, shown once. It leads to the login page; after signing in the splash plays and the signed-in home page loads.

## 1.3.37
- Full screen started from the player's own full-screen button: its controls now fade after 8 seconds (the countdown starts and the player gives up keyboard focus).

## 1.3.36
- Full screen on every device: Down opens the on-screen button bar, Up/Down no longer reach the player (they could leave its controls stuck on screen).

## 1.3.35
- Clean-up: removed the unused Fire TV experiments (page-stretch full screen, diagnostics). Fire TV keeps: no forced hardware layer, page kept laid out behind the full-screen video, layer size fix, and the on-screen button bar. Nothing here changes other devices.

## 1.3.34
- The Fire TV full-screen size nudges no longer run on other devices, so the Sony TV behaves exactly as before.

## 1.3.33
- The full-screen button bar is shown on Fire TV only; other devices keep the player's own controls.

## 1.3.32
- Full screen: Down opens the app's own button bar (play/pause, -10s, +10s, mute, captions, speed, exit) with time and progress; Left/Right move, OK presses, Up or Back closes it.

## 1.3.31
- Full screen player buttons: no more flicker, and focus now moves through every button instead of bouncing between the first two.

## 1.3.30
- Full screen: press Down to reach the player buttons (Left/Right move between them, OK presses, Up or Back returns to skipping). Removed the Fire TV size message.

## 1.3.29
- Fire TV: keep the page at full size behind the full-screen video so the video is laid out for the whole screen.

## 1.3.28
- Fire TV: back to the system full screen, no forced hardware layer on the page, and the full-screen video is forced to fill the screen. Shows the app version on launch.

## 1.3.27
- Fire TV: no automatic full screen for now (it showed the video small, then black); the video stays in the page.
  Shows a one-time message with the screen and WebView details so full screen can be fixed properly.

## 1.3.26
- Fire TV page full screen: sized from the visible window in pixels, no frame background, page overflow left alone.
  Shows a short "FS ..." debug message when entering full screen (temporary, for diagnosing a black picture).

## 1.3.25
- Fire TV: video "full screen" now stretches the player over the whole page instead of using the system full-screen
  mode, which left the picture in the top-left corner. Remote keys, controls and Back work the same.

## 1.3.24
- Fire TV: full screen video now fills the screen instead of sitting in the top-left corner (the player is nudged to
  re-measure itself after entering full screen).

## 1.3.23
- Page transition overlay: displays a black background with a looping wand cursor animation (4s) ending in a sparkle burst, shown for 5 seconds on every page load to seamlessly mask CSS/layout rendering in the background.

## 1.3.22
- Launch splash shows a gold progress bar under the logo with the wand riding its tip. When the page is ready the
  bar fills, bursts into sparkles, and only then does the splash fade out.

## 1.3.21
- Home hero banner is no longer dimmed when focused; focus is shown by the outline only.

## 1.3.20
- Video player controls automatically hide after 8 seconds without input, or immediately when focus or cursor moves off the player.
- Fullscreen player handles Left/Right (seek 10 s, 30 s held), OK/Media Play-Pause (toggle play/pause) directly and auto-fades controls after 8 seconds.

## 1.3.18
- User account names in the header display on a single line without wrapping.
- Language toggle button is right-justified to accommodate longer user account names.

## 1.3.17
- Header fits on a single row (logo, search, category menu, account buttons). The Favorites button only
  shows when you are signed in.

## 1.3.16
- Hold OK for about half a second to turn the on-screen cursor on or off, so human-verification boxes
  and other mouse-only controls can be clicked. A quick press still works as a normal OK.

## 1.3.15
- Restored remote Options button (`Menu`, `Info`, `Yellow`) to add or remove focused video cards to/from Favorites with Toast confirmation.
- Removed version number and branch badge from the launch splash screen.
- Added clear custom artwork branding specifications to documentation.

## 1.3.12
- Card titles wrap at word boundaries instead of splitting words.

## 1.3.11
- Sub-pages use the same four-column card grid and gaps as the home page.

## 1.3.10
- Sub-pages use the same 1440 px width and 24 px side margins as the home page.

## 1.3.9
- Next video plays automatically when one ends; full screen exits at the end of the list.

## 1.3.8
- D-pad can navigate the video player's buttons and move out of the player.

## 1.3.7
- Gold focus ring around the whole video card on sub-pages, matching the home page.

## 1.3.5
- Rotating hero banner built from the site's live slides.

## Earlier
- Fixed 1440 px desktop layout, English by default, splash screen, header and cursor tweaks, https login fix,
  Stardom-style launcher banner and icon.
