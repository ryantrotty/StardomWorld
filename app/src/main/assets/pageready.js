(function(){
  // Tells the app when the top of this page is ready to be seen, so the transition screen between pages can lift then
  // instead of always after 5 seconds (2.70.0). The app still lifts it at 5 seconds if this never reports.
  // "Ready" means all of:
  //   - the page's own content has arrived and the app's styles are in
  //   - it is not a set page that is about to jump to its first match
  //   - the page translation (English mode) has been applied
  //   - the first screenful has stopped changing for 350 ms (where its cards, players and app blocks sit; 3.5.0)
  //   - the pictures in the first screenful have loaded, for which it waits at most 2.5 s from the start
  if (window.__tvPageReadyOn) return;
  window.__tvPageReadyOn = true;
  var H = window.AndroidHost;
  if (!H || !H.pageReady) return;
  var seq = window.__tvNavSeq || 0, t0 = Date.now(), lastSig = '', stableAt = 0, done = false, probes = {};
  var ja = document.cookie.indexOf('googtrans=/ja/ja') !== -1;

  function jumping() { return !!window.__tvRedirectingToMatch1 || document.documentElement.style.opacity === '0'; }
  function translated() {
    if (ja) return true;
    var sel = document.querySelector('select.goog-te-combo');
    return !(sel && sel.options && sel.options.length > 1) || sel.value === 'en';
  }
  // 3.5.0: only the first screenful counts. The whole page's height and card count kept changing as rows were added
  // below it (Recently Watched, the stats row, Watch Later, the next page of a long list), so the cover stayed up, or
  // hit its 4.8 s limit, with the top of the page long settled. Now: where each card, player and app block in the first
  // screen sits (a tall block counts only down to the bottom of the screen). A page with none of those (sign-in, a
  // plain site page) still goes by its height.
  var FOLD_SEL = 'a.tv-card, a.tv-thumbnail-link, .content-list-item, article, iframe, [id^="tv"]';
  // 3.6.8: the element behind each part of the signature, so a page that never settles can say what kept changing
  var sigEls = [], lastEls = [], lastChange = '', lastChangeMs = 0, waitOn = '';
  // 3.6.10: how often the check below ran, when it first ran, its longest gap and when it first got to the first screen
  // (a busy page runs it far less than every 120 ms), sent with a timed-out page
  var checks = 0, check1 = 0, lastCheck = 0, gapMax = 0, foldAt = 0;
  // 3.6.15: what kept the page's main thread busy before it was ready: long frames (long-animation-frame, with the
  // scripts behind them) or, on an older WebView, long tasks. Earlier ones too where the WebView keeps them (buffered).
  var LT = { kind: 'none', n: 0, block: 0, max: 0, src: {} };
  function ltSrc(u) {
    u = String(u || '');
    if (!u) return 'app';   // the app's own scripts (evaluateJavascript) have no address
    u = u.split('?')[0].split('#')[0];
    return u.slice(u.lastIndexOf('/') + 1).replace(/[^A-Za-z0-9._-]/g, '').slice(0, 30) || 'page';
  }
  function ltAdd(e, scripts) {
    if (done) return;
    var d = e.duration || 0;
    LT.n++; LT.block += Math.max(0, d - 50); if (d > LT.max) LT.max = d;
    if (scripts && scripts.length) scripts.forEach(function(s) { var k = ltSrc(s.sourceURL); LT.src[k] = (LT.src[k] || 0) + (s.duration || 0); });
    else if (!scripts) { var a = e.attribution && e.attribution[0], k2 = a && a.containerSrc ? ltSrc(a.containerSrc) : (a && a.name) || 'task'; LT.src[k2] = (LT.src[k2] || 0) + d; }
    else LT.src.layout = (LT.src.layout || 0) + d;   // a long frame with no script in it: style, layout and painting
  }
  try {
    var types = (window.PerformanceObserver && PerformanceObserver.supportedEntryTypes) || [];
    if (types.indexOf('long-animation-frame') >= 0) {
      LT.kind = 'loaf';
      new PerformanceObserver(function(l) { l.getEntries().forEach(function(e) { ltAdd(e, e.scripts || []); }); }).observe({ type: 'long-animation-frame', buffered: true });
    } else if (types.indexOf('longtask') >= 0) {
      LT.kind = 'lt';
      new PerformanceObserver(function(l) { l.getEntries().forEach(function(e) { ltAdd(e, null); }); }).observe({ type: 'longtask', buffered: true });
    }
  } catch (e) {}
  function label(el) {
    if (!el || !el.tagName) return '?';
    if (el.id) return '#' + el.id;
    var c = typeof el.className === 'string' ? el.className.trim().split(/\s+/)[0] : '';
    return el.tagName.toLowerCase() + (c ? '.' + c : '');
  }
  function sig() {
    var vh = window.innerHeight, list = document.querySelectorAll(FOLD_SEL), out = [], below = 0, i, r;
    sigEls = [];
    for (i = 0; i < list.length && out.length < 80; i++) {
      r = list[i].getBoundingClientRect();
      if (r.width <= 0 || r.height <= 0) continue;
      if (r.top >= vh) { if (++below > 24) break; continue; }
      below = 0;
      if (r.bottom <= 0) continue;
      out.push(Math.round(r.left) + ',' + Math.round(r.top) + ',' + Math.round(r.width) + ',' + Math.round(Math.min(r.bottom, vh)));
      sigEls.push(list[i]);
    }
    if (!out.length) return 'h' + document.documentElement.scrollHeight;
    return out.length + ':' + out.join(';');
  }
  function inFold(el) {
    var r = el.getBoundingClientRect();
    return r.width > 0 && r.height > 0 && r.bottom > 0 && r.top < window.innerHeight;
  }
  // true once a picture address has loaded or failed; starts loading it the first time it is asked about
  function loaded(url) {
    if (!url || url.indexOf('data:') === 0) return true;
    var p = probes[url];
    if (!p) {
      p = probes[url] = { ok: false };
      var im = new Image();
      im.onload = im.onerror = function() { p.ok = true; };
      im.src = url;
      if (im.complete) p.ok = true;
    }
    return p.ok;
  }
  function foldPictures() {
    var ok = true, n = 0, i, list = document.images;
    for (i = 0; i < list.length && n < 40; i++) {
      if (!list[i].src || !inFold(list[i])) continue;
      n++;
      if (!list[i].complete) ok = false;
    }
    list = document.querySelectorAll('.content-thumbnail-box-inner, a.tv-card [style*="background-image"], a.tv-thumbnail-link [style*="background-image"]');
    for (i = 0; i < list.length && n < 40; i++) {
      if (!inFold(list[i])) continue;
      n++;
      var m = (list[i].style.backgroundImage || '').match(/url\(['"]?(.*?)['"]?\)/);
      if (m && m[1] && !loaded(m[1])) ok = false;
    }
    return ok;
  }
  // 3.1.0: how long this page took, for the usage stats (AndroidHost.pagePerf, Metrics.kt "page_ready"): milliseconds
  // from the start of the page to the app's page being on screen (drawn_ms, app pages) and to the first screenful being
  // ready (ready_ms), the StarScope list read (scopestore.js), and the page's memory in use.
  var drawnAt = 0;
  function perf(timedOut) {
    if (!H.pagePerf) return;
    var o = { ready_ms: Math.round(performance.now()) }, P = window.__tvScopePerf;
    if (timedOut) {
      o.timed_out = true;
      // 3.6.8: what it was still waiting for, and what in the first screen changed last (and when, from the load start)
      if (waitOn) o.wait_on = waitOn;
      if (lastChange) { o.last_change = lastChange.slice(0, 60); o.last_change_ms = lastChangeMs; }
      o.checks = checks; o.check1_ms = check1; o.check_gap_ms = gapMax;
      if (foldAt) o.fold_at_ms = foldAt;
    }
    if (drawnAt) o.drawn_ms = drawnAt;
    if (P && P.how !== 'none') { o.scope_ms = P.ms; o.scope_kb = Math.round(P.kb); o.scope_read = P.how; if (P.cards) o.scope_cards = P.cards; if (P.why) o.scope_why = P.why; if (P.wait != null) o.scope_wait_ms = P.wait; if (P.build != null) o.scope_build_ms = P.build; }
    if (window.__tvInjMs != null) o.inj_ms = Math.round(window.__tvInjMs);   // 3.5.0: first to last script the app put in
    // 3.6.7: where the time before that went, in ms from the start of this page's load: inj_at (the app's first script
    // ran), html_ms (the site's page had arrived), dcl_ms (the page was read through: DOMContentLoaded finished)
    if (window.__tvInjT0 != null) o.inj_at = Math.round(window.__tvInjT0);
    // 3.6.11: the site's own work between the app's scripts (each lap in inj_top is now the script's own time), and how
    // the scripts went in when it wasn't at the page's first showing ("read": once read through, "load": at the end)
    if (window.__tvLapGap != null) o.inj_gap = Math.round(window.__tvLapGap);
    // 3.6.15: long frames or tasks before ready: kind, count, ms beyond 50 ms each, the longest, and the two sources
    // that took longest, "file:ms" ("app": the app's scripts; "layout": frames with no script)
    try {
      o.lt_kind = LT.kind;
      if (LT.n) {
        o.lt_n = LT.n; o.lt_block_ms = Math.round(LT.block); o.lt_max_ms = Math.round(LT.max);
        o.lt_top = Object.keys(LT.src).sort(function(a, b) { return LT.src[b] - LT.src[a]; }).slice(0, 2).map(function(k) { return k + ':' + Math.round(LT.src[k]); }).join(',');
      }
    } catch (e) {}
    // 3.6.17: which of the app's own views this is (the address keeps no query in the stats): the StarScope view
    // (tvscope's value: v, f, t, mt, ti, shows, …) or the name of the app's page parameter (tvtop, tvch, tvteam, …)
    try {
      var qs = new URLSearchParams(location.search), sv = qs.get('tvscope');
      if (!sv) ['tvtop', 'tvch', 'tvteams', 'tvteam', 'tvwr', 'tvask', 'tvcomm', 'tvfaction'].some(function(k) { if (qs.has(k)) { sv = k; return true; } return false; });
      if (sv && /^[A-Za-z0-9_]{1,16}$/.test(sv)) o.app_view = sv;
    } catch (e) {}
    if (window.__tvEarlyAt != null) o.early_ms = Math.round(window.__tvEarlyAt);   // 3.6.16: when the home's hiding style went in
    if (typeof window.__tvProbe === 'string') o.inj_probe = window.__tvProbe.slice(0, 20);   // 3.6.14
    if (window.__tvInjBy === 'read' || window.__tvInjBy === 'load') o.inj_by = window.__tvInjBy;
    try {
      var nv = performance.getEntriesByType && performance.getEntriesByType('navigation')[0];
      if (nv) { if (nv.responseEnd > 0) o.html_ms = Math.round(nv.responseEnd); if (nv.domContentLoadedEventEnd > 0) o.dcl_ms = Math.round(nv.domContentLoadedEventEnd); }
    } catch (e) {}
    // 3.6.3: the three slowest of those scripts, "name:ms" (laps the app marks after each script when usage numbers are on)
    try {
      var L = window.__tvLaps;
      if (L && L.length) {
        var top = L.slice().sort(function (a, b) { return b[1] - a[1]; }).slice(0, 3);
        o.inj_top = top.map(function (x) { return x[0] + ':' + Math.round(x[1]); }).join(',');
      }
    } catch (e) {}
    // 3.6.12: the menu script's three slowest start-up parts (marks inside it, with usage numbers on), "name:ms"
    try {
      var S = window.__tvSubs;
      if (S && S.length) o.menu_top = S.slice().sort(function (a, b) { return b[1] - a[1]; }).slice(0, 3).map(function (x) { return x[0] + ':' + Math.round(x[1]); }).join(',');
    } catch (e) {}
    // 3.6.12: the era page's StarScope sections drawn from the kept copy, of all it drew: "kept/all"
    try { var EM = window.__tvEraMemoN; if (EM && EM[0] + EM[1] > 0) o.era_memo = EM[0] + '/' + (EM[0] + EM[1]); } catch (e) {}
    // 3.6.12: the site's slowest script or style sheet that started loading before the page was read through, as
    // "host/file" (no query) and its ms: a page whose HTML arrived early but was read late waited on one of these
    try {
      var dclAt = o.dcl_ms || Infinity, worst = null;
      (performance.getEntriesByType('resource') || []).forEach(function (r) {
        if (r.startTime >= dclAt || !/^(script|link|css)$/.test(r.initiatorType)) return;
        if (!worst || r.duration > worst.duration) worst = r;
      });
      if (worst) {
        var u = String(worst.name).split('?')[0].split('#')[0].replace(/^https?:\/\//, ''), parts = u.split('/');
        o.slow_res = (parts[0] + '/' + (parts.length > 1 ? parts[parts.length - 1] : '')).replace(/[^A-Za-z0-9._\/-]/g, '').slice(0, 60);
        o.slow_res_ms = Math.round(worst.duration);
      }
    } catch (e) {}
    try { var m = performance.memory; if (m && m.usedJSHeapSize) o.heap_mb = Math.round(m.usedJSHeapSize / 1048576); } catch (e) {}
    try { H.pagePerf(seq, JSON.stringify(o)); } catch (e) {}
  }
  // 3.6.8: which part of the first screen changed: the first element whose place or size differs, or the count
  function noteChange(a, b) {
    var pa = a.split(':'), pb = b.split(':'), kind = 'move';
    if (pa[0].charAt(0) === 'h' || pb[0].charAt(0) === 'h') { lastChange = 'height'; lastChangeMs = Math.round(performance.now()); return; }
    if (pa[0] !== pb[0]) kind = 'count';
    var xa = (pa[1] || '').split(';'), xb = (pb[1] || '').split(';'), i = 0;
    while (i < xa.length && i < xb.length && xa[i] === xb[i]) i++;
    var el = sigEls[i] || lastEls[i];
    if (kind === 'move' && xa[i] && xb[i]) {
      var qa = xa[i].split(','), qb = xb[i].split(',');
      kind = (qa[2] !== qb[2] || qa[3] - qa[1] !== qb[3] - qb[1]) ? 'size' : 'move';
    }
    lastChange = label(el) + ':' + kind + ':' + i;
    lastChangeMs = Math.round(performance.now());
  }
  function finish(timedOut) {
    if (done) return;
    done = true;
    clearInterval(tm);
    perf(timedOut);
    try { H.pageReady(seq); } catch (e) {}
  }
  // 3.6.11: what the page waits for as it times out, looked at then (the last check's value could be seconds old on a
  // page too busy to check: two cold home pages said "style" with the style long in). "none": nothing by then.
  function waitNow() {
    if (document.readyState === 'loading' || !document.body) return 'loading';
    if (!document.getElementById('tv-app-style')) return 'style';
    if (jumping()) return 'jump';
    if (!translated()) return 'translate';
    var s = sig();
    if (!lastSig) return 'fold';
    if (s !== lastSig) { noteChange(lastSig, s); return 'fold'; }
    if (Date.now() - stableAt < 350) return 'fold';
    if (!foldPictures()) return 'pictures';
    return 'none';
  }
  function check() {
    var now = Date.now(), pn = Math.round(performance.now());
    checks++;
    if (!check1) check1 = pn;
    if (lastCheck && pn - lastCheck > gapMax) gapMax = pn - lastCheck;
    lastCheck = pn;
    if (now - t0 > 4800) { try { waitOn = waitNow(); } catch (e) {} finish(true); return; }
    if (document.readyState === 'loading' || !document.body) { waitOn = 'loading'; stableAt = 0; return; }
    if (!document.getElementById('tv-app-style')) { waitOn = 'style'; stableAt = 0; return; }
    if (jumping()) { waitOn = 'jump'; stableAt = 0; return; }
    if (!translated()) { waitOn = 'translate'; stableAt = 0; return; }
    if (!foldAt) foldAt = pn;
    var s = sig();
    if (s !== lastSig || !stableAt) {
      if (lastSig && s !== lastSig) noteChange(lastSig, s);
      lastSig = s; lastEls = sigEls; stableAt = now; waitOn = 'fold'; return;
    }
    if (now - stableAt < 350) { waitOn = 'fold'; return; }
    if (!foldPictures() && now - t0 < 2500) { waitOn = 'pictures'; return; }
    finish();
  }
  var tm = setInterval(check, 120);

  // App-drawn pages (2.70.1): they sit on a site address, so the site's own page is underneath until the app's page is
  // drawn over it. The app holds a plain cover over that moment and takes it away when this reports that the app's page
  // is on screen: the middle of the screen belongs to an app element (an id starting "tv"). Gives up after 3 s (the app
  // lifts the cover by itself before then).
  if (H.appPageDrawn) {
    var d0 = Date.now(), dm = setInterval(function() {
      var el = null;
      try { el = document.elementFromPoint(window.innerWidth / 2, window.innerHeight / 2); } catch (e) {}
      var hit = el && el.closest ? el.closest('[id^="tv"]') : null;
      if (hit || Date.now() - d0 > 3000) {
        clearInterval(dm);
        if (hit) { drawnAt = Math.round(performance.now()); try { H.appPageDrawn(seq); } catch (e) {} }
      }
    }, 50);
  }
})();
