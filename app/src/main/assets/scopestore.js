(function(){
  // The StarScope list, read once per page (3.1.0). Every script that needs the list (starcards, sitecards, shownames,
  // setorder, scopeplayer, card check) asks here, so a page reads it at most once, and only when something needs it.
  // The app keeps a compact copy of the list (AndroidHost.scopeListLoadC): about 45% smaller than the full list, so a
  // page reads, receives and unpacks far less. Unpacked, it gives exactly the cards of the full list:
  //  - z: 1 marks the compact form
  //  - A: each wrestler's search keys, kept once; a card's "p" refers to them by number (negative: the flag is true)
  //  - TP: the site's thumbnail address prefix; a card's "th" starting with "~" is TP + the rest
  //  - D / XD: values most cards share (empty text, null, 0, false) for the card and its "x" block; left out of the
  //    cards that have them, and put back here.
  // With no compact copy yet (or one older than the full list), the full list is read and a compact copy is written for
  // the next page. compact() here and scopeCompact() in MainActivity.kt make the same thing.
  if (window.__tvScopeStore) return;
  window.__tvScopeStore = true;
  var H = window.AndroidHost;
  var D0 = { sr: '', she: '', bl: '', ed: '', ss: null, vt: '', vtj: '', tn: null, tnj: null };
  var XD0 = { sg: '', sgj: '', c: '', r: 0, rc: 0, dk: false, cv: '', bk: '' };
  var TP0 = 'https://www.stardom-world.com/storage/generated/images/thumbnail/960x540/content-';
  var HEAD = { z: 1, D: 1, XD: 1, TP: 1, A: 1, map: 1, _w: 1, _b: 1, _id: 1 };   // 3.6.2: _w, _b, _id are the app's notes (scopeHead)

  // One card back to its full form (the header's D, XD, A and TP; see above).
  function fixer(c) {
    var D = c.D || {}, XD = c.XD || {}, A = c.A || [], TP = c.TP || '', dk = Object.keys(D), xk = Object.keys(XD);
    function one(e) { return typeof e === 'number' ? (e < 0 ? [A[-1 - e], true] : [A[e], false]) : e; }
    function side(sd) { return Array.isArray(sd) ? sd.map(one) : sd; }
    return function(v) {
      if (!v || typeof v !== 'object') return v;
      var i, k;
      for (i = 0; i < dk.length; i++) { k = dk[i]; if (!(k in v)) v[k] = D[k]; }
      if (v.x && typeof v.x === 'object') for (i = 0; i < xk.length; i++) { k = xk[i]; if (!(k in v.x)) v.x[k] = XD[k]; }
      if (Array.isArray(v.p)) v.p = v.p.map(side);
      if (typeof v.th === 'string' && v.th.charAt(0) === '~') v.th = TP + v.th.slice(1);
      return v;
    };
  }
  function headOnly(c) {
    var out = {};
    Object.keys(c).forEach(function(h) { if (!HEAD[h] && h !== 'n') out[h] = c[h]; });
    return out;
  }
  function expand(c) {
    if (!c || !c.z || !c.map) return c;
    var fix = fixer(c), m = c.map;
    for (var id in m) fix(m[id]);
    var out = headOnly(c);
    out.map = m;
    return out;
  }

  function same(a, b) { return a === b || (a == null && b == null); }
  function compact(c) {
    if (!c || !c.map) return '';
    var idx = {}, A = [], m = {};
    Object.keys(c.map).forEach(function(id) {
      var s = c.map[id];
      if (!s || typeof s !== 'object') { m[id] = s; return; }
      var v = {};
      Object.keys(s).forEach(function(k) { if (!(k in D0 && same(s[k], D0[k]))) v[k] = s[k]; });
      if (s.x && typeof s.x === 'object' && !Array.isArray(s.x)) {
        var x = {};
        Object.keys(s.x).forEach(function(k) { if (!(k in XD0 && same(s.x[k], XD0[k]))) x[k] = s.x[k]; });
        v.x = x;
      }
      var ok = Array.isArray(s.p) && s.p.every(function(sd) {
        return Array.isArray(sd) && sd.every(function(e) { return Array.isArray(e) && e.length === 2 && Array.isArray(e[0]) && typeof e[1] === 'boolean'; });
      });
      if (ok) v.p = s.p.map(function(sd) {
        return sd.map(function(e) {
          var key = JSON.stringify(e[0]), n = idx[key];
          if (n == null) { n = idx[key] = A.length; A.push(e[0]); }
          return e[1] ? -1 - n : n;
        });
      });
      if (typeof s.th === 'string' && s.th.indexOf(TP0) === 0) v.th = '~' + s.th.slice(TP0.length);
      m[id] = v;
    });
    var out = { z: 1, D: D0, XD: XD0, TP: TP0, A: A };
    Object.keys(c).forEach(function(h) { if (h !== 'map' && !HEAD[h]) out[h] = c[h]; });
    out.map = m;
    return JSON.stringify(out);
  }

  // ---- 3.4.0: cards one at a time ----
  // The app keeps the cards by video id (MainActivity.kt scopeIndexReady), so a page that only looks cards up (the video
  // page, home, Recently Watched, a show's row) asks for just those, and never receives or unpacks the whole list. The
  // list's map is a stand-in that fetches a card the first time it is asked for. Anything that goes through every card
  // (Object.keys, for…in, saving, a change) gets the whole list first, once, and from then on the stand-in is that list.
  var perf = { ms: 0, kb: 0, how: 'none', cards: 0 };
  window.__tvScopePerf = perf;
  var tried = false, HEADC = null, FIX = null, CACHE = {}, REAL = null, LAZY = null, MISSING = {};
  function headKey(h) { return h ? String(h.t) + '|' + String(h.s) + '|' + String(h.n) : ''; }
  function fetchCard(id) {
    if (CACHE.hasOwnProperty(id)) return CACHE[id] === MISSING ? undefined : CACHE[id];
    var t0 = Date.now(), raw = '';
    try { raw = H.scopeCardJson(id) || ''; } catch (e) { raw = ''; }
    var v;
    try { v = raw ? FIX(JSON.parse(raw)) : undefined; } catch (e) { v = undefined; }
    CACHE[id] = v === undefined ? MISSING : v;
    perf.ms += Date.now() - t0; perf.kb += raw.length / 1024; perf.cards++;
    return v;
  }
  // The whole list (map), read once. null when it can't be read.
  function wholeMap() {
    if (REAL) return REAL;
    var t0 = Date.now(), raw = '', L = null;
    try { raw = H.scopeListLoadC() || ''; if (raw) L = expand(JSON.parse(raw)); } catch (e) { L = null; }
    perf.ms += Date.now() - t0; perf.kb += raw.length / 1024; perf.how = 'compact';
    if (!perf.why) perf.why = why();
    raw = '';
    if (!L || !L.map) return null;
    REAL = L.map;
    // cards already handed out stay the same objects
    Object.keys(CACHE).forEach(function(id) { if (CACHE[id] !== MISSING && REAL[id]) REAL[id] = CACHE[id]; });
    CACHE = {};
    setTimeout(function() { keepExtras(REAL, HEADC); }, 1500);
    return REAL;
  }
  // 3.5.0: which code first needed the whole list, for the usage stats (page_ready scope_why): the first two function
  // names on the call stack outside this reader, newest first ("homeList<draw"). "nohead": the app had no cards by id.
  // 3.6.0: only the built-in Object.* calls are skipped; a method of an object (V8 calls it Object.find) is kept, as find.
  // A caller with no name at all is shown as @line:column of its script, so it can still be found.
  var OWN = /^(?:why|wholeMap|ownKeys|set|get|has|deleteProperty|defineProperty|getOwnPropertyDescriptor|keys|forEach|map|filter|some|every|reduce|Object\.(?:keys|values|entries|assign|ownKeys|set|get|has|deleteProperty|defineProperty|getOwnPropertyDescriptor|getOwnPropertyNames)|Reflect\.[a-zA-Z]+|Function\.keys|Array\.[a-zA-Z]+|Proxy\.[a-zA-Z]+|new [a-zA-Z]+)$/;
  function why() {
    var st = '', out = [], seenOwn = false, lim = Error.stackTraceLimit;
    try { Error.stackTraceLimit = 30; } catch (e) {}
    try { st = String(new Error().stack || ''); } catch (e) { st = ''; }
    try { Error.stackTraceLimit = lim; } catch (e) {}
    st.split('\n').forEach(function(l) {
      if (out.length >= 2) return;
      var m = /^\s*at\s+([^\s(]+)\s*\(/.exec(l);
      if (!m) {
        // an unnamed function: its place in its script ("at <anonymous>:449:30")
        var a = /^\s*at\s+<anonymous>:(\d+):(\d+)\s*$/.exec(l);
        if (a && seenOwn) out.push('@' + a[1] + '.' + a[2]);
        return;
      }
      if (/^(why|wholeMap)$/.test(m[1])) { seenOwn = true; return; }
      var f = m[1].replace(/^Object\.|^window\./, '');
      if (OWN.test(m[1]) || OWN.test(f)) return;
      out.push(f.replace(/[^A-Za-z0-9_.]/g, '_').slice(0, 36));
    });
    return out.join('<') || 'unknown';
  }
  var NUM = /^[0-9]+$/;
  // 3.6.2: every stand-in made on this page (an older one can still be held by a script after the list was read again)
  var PROXIES = typeof WeakSet !== 'undefined' ? new WeakSet() : null;
  function lazyMap() {
    var target = {};
    var px = new Proxy(target, {
      get: function(t, k) {
        if (REAL) return REAL[k];
        if (typeof k === 'string' && NUM.test(k)) return fetchCard(k);
        return Reflect.get(t, k);
      },
      has: function(t, k) {
        if (REAL) return k in REAL;
        if (typeof k === 'string' && NUM.test(k)) return fetchCard(k) !== undefined;
        return Reflect.has(t, k);
      },
      ownKeys: function() { var m = wholeMap(); return m ? Reflect.ownKeys(m) : []; },
      getOwnPropertyDescriptor: function(t, k) {
        if (REAL) { var d = Object.getOwnPropertyDescriptor(REAL, k); if (d) d.configurable = true; return d; }
        if (typeof k === 'string' && NUM.test(k)) { var v = fetchCard(k); return v === undefined ? undefined : { value: v, writable: true, enumerable: true, configurable: true }; }
        return undefined;
      },
      set: function(t, k, v) { var m = wholeMap(); if (m) m[k] = v; return true; },
      deleteProperty: function(t, k) { var m = wholeMap(); if (m) delete m[k]; return true; },
      defineProperty: function(t, k, d) { var m = wholeMap(); if (m) Object.defineProperty(m, k, d); return true; }
    });
    if (PROXIES) PROXIES.add(px);
    return px;
  }
  // The list ({ t, s, f, map, ... }) or null. force: read it again (a newer list was just saved).
  window.__tvScopeLoad = function(force) {
    if (!force && window.__tvScopeList && window.__tvScopeList.map) return window.__tvScopeList;
    if (!force && tried) return null;
    tried = true;
    HEADC = null; FIX = null; CACHE = {}; REAL = null; LAZY = null; XC = undefined;
    var t0 = Date.now(), raw = '', L = null;
    // the cards one at a time, when the app has them by id
    try { raw = (H && H.scopeHead && H.scopeCardJson) ? (H.scopeHead() || '') : ''; } catch (e) { raw = ''; }
    if (raw) {
      try { HEADC = JSON.parse(raw); } catch (e) { HEADC = null; }
      if (HEADC && HEADC.z) {
        // 3.6.2: how long the app's card index kept this page waiting (the lock, and building it), for the usage stats
        perf.wait = Number(HEADC._w) || 0; perf.build = Number(HEADC._b) || 0;
        FIX = fixer(HEADC);
        L = headOnly(HEADC);
        LAZY = L.map = lazyMap();
        perf.ms += Date.now() - t0; perf.kb += raw.length / 1024; perf.how = 'lazy';
        window.__tvScopeList = L;
        return L;
      }
      HEADC = null;
    }
    // otherwise the whole list, as before
    raw = '';
    try { if (H && H.scopeListLoadC) { raw = H.scopeListLoadC() || ''; if (raw) { L = expand(JSON.parse(raw)); perf.how = 'compact'; } } } catch (e) { L = null; }
    if (!L || !L.map) {
      L = null;
      try { if (H && H.scopeListLoad) { raw = H.scopeListLoad() || ''; if (raw) { L = JSON.parse(raw); perf.how = 'full'; } } } catch (e) { L = null; }
      // no compact copy yet: write one, so the next page reads that
      if (L && L.map && H && H.scopeListSaveC) { try { H.scopeListSaveC(compact(L)); } catch (e) {} }
    }
    perf.ms += Date.now() - t0; perf.kb += raw.length / 1024;
    if (L && L.map && !perf.why) perf.why = 'nohead';
    raw = '';
    if (L && L.map) { REAL = L.map; window.__tvScopeList = L; return L; }
    return null;
  };

  // ---- 3.4.0: summaries, so pages that only need these skip the whole list ----
  // Worked out once from the whole list by whichever page has it, kept by the app (scope_extra.json) with the list's
  // stamp (t | s | number of cards), and used by every page until the list changes:
  //  thru: each year's last logged date (starcards.js through()), over: show names in English (shownames.js),
  //  sets / dates: each show's cards by set and by date (scopeplayer.js), stats: the home page's numbers (homestats.js).
  function makeExtras(map) {
    var thru = {}, over = {}, sets = {}, dates = {}, sh = {}, m = {}, ti = {}, ppl = {}, n = 0, sx = {};
    Object.keys(map).forEach(function(id) {
      var v = map[id];
      n++;
      if (!v || typeof v !== 'object') return;
      var d = String(v.d || '');
      if (d.length === 10) { var y = d.slice(0, 4); if (!thru[y] || d > thru[y]) thru[y] = d; }
      if (v.she && v.sh) over[v.sh] = v.she;
      if (v.ss && v.ss.ne && v.ss.n) over[v.ss.n] = v.ss.ne;
      var sk = String(v.vs || v.sid || '');
      if (sk) (sets[sk] || (sets[sk] = [])).push(id);
      if (v.d) (dates[d] || (dates[d] = [])).push(id);
      // 3.6.10: a card whose show (starcards.js showsList) is not its set: listed under its show too
      var shw = String(v.ss && v.vs ? v.vs : (v.sid || ''));
      if (shw && shw !== sk) (sx[shw] || (sx[shw] = [])).push(id);
      var X = v.x;
      if (!X || X.k === 'segment') return;
      var k = X.m || id;
      m[k] = 1;
      if ((X.tv && X.tv.length) || (X.ti && X.ti.length)) ti[k] = 1;
      var sid = String(v.ss && v.vs ? v.vs : (v.sid || ''));
      if (sid && !/^(collection|extra)$/.test(String(v.sr || ''))) sh[sid] = 1;
      (v.p || []).forEach(function(sd) { (sd || []).forEach(function(pp) { if (pp && pp[0] && pp[0][0]) ppl[pp[0][0]] = 1; }); });
    });
    return { v: 1, n: n, thru: thru, over: over, sets: sets, dates: dates, sx: sx,
      stats: { sh: Object.keys(sh).length, m: Object.keys(m).length, ti: Object.keys(ti).length, ppl: Object.keys(ppl).length } };
  }
  function listKey(map, h) {
    if (h) return headKey(h);
    var L = window.__tvScopeList;
    return L ? String(L.t) + '|' + String(L.s) + '|' + Object.keys(map).length : '';
  }
  var XC;   // this page's summaries (undefined: not read yet)
  function readExtras(key) {
    try { var e = JSON.parse((H && H.scopeExtraLoad && H.scopeExtraLoad()) || 'null'); if (e && e.v === 1 && e.k === key) return e; } catch (e) {}
    return null;
  }
  function keepExtras(map, h) {
    try {
      if (!map || !H || !H.scopeExtraSave) return null;
      var key = listKey(map, h);
      if (!key) return null;
      var have = readExtras(key);
      if (have && have.sx) return have;   // 3.6.10: kept before sx: worked out again once
      var e = makeExtras(map);
      e.k = key;
      H.scopeExtraSave(JSON.stringify(e));
      return e;
    } catch (e) { return null; }
  }
  // The summaries for the current list, or null. Read from the app; worked out from the whole list (and kept) only when
  // the kept ones belong to an older list.
  window.__tvScopeX = function() {
    if (XC !== undefined) return XC;
    var L = window.__tvScopeLoad();
    if (!L || !L.map) return (XC = null);
    // your build changes the page's list in place as new matches come in; then the page works them out itself
    if (L.map !== LAZY && L.map !== REAL) return (XC = null);
    var key = HEADC && !REAL ? headKey(HEADC) : '';
    if (key) { XC = readExtras(key); if (XC) return XC; }
    var m = wholeMap() || REAL;
    if (!m) return (XC = null);
    XC = keepExtras(m, HEADC);
    return XC;
  };

  // 3.7.0: a page's own search results kept with the summaries (memo: { key: [ids in order] }), for pages that otherwise
  // go through every card each time (starcards.js results()). Only for this page's own list (m: the map the page holds);
  // they go with the list's stamp like the rest of the summaries. At most MEMO_MAX searches are kept (oldest go first),
  // and a result over MEMO_IDS cards isn't kept (that page reads the whole list anyway).
  var MEMO_MAX = 40, MEMO_IDS = 4000;
  function ownMap(m) {
    if (!m) return false;
    if (m === REAL && REAL) return true;
    return PROXIES ? PROXIES.has(m) : m === LAZY;
  }
  // the summaries for the current list without working them out (null when there are none yet)
  function extrasNow() {
    if (XC) return XC;
    var key = HEADC ? headKey(HEADC) : (REAL ? listKey(REAL, null) : '');
    if (!key) return null;
    var e = readExtras(key);
    if (e) XC = e;
    return e;
  }
  window.__tvScopeMemo = function(k, m) {
    try {
      if (!ownMap(m)) return null;
      var e = extrasNow(), ids = e && e.memo && e.memo[k];
      return Array.isArray(ids) ? ids : null;
    } catch (x) { return null; }
  };
  window.__tvScopeMemoPut = function(k, ids, m) {
    try {
      if (!ownMap(m) || !Array.isArray(ids) || ids.length > MEMO_IDS || !H || !H.scopeExtraSave) return false;
      var e = extrasNow();
      // no summaries for this list yet: work them out now (the page has just gone through the whole list)
      if (!e && REAL) { e = keepExtras(REAL, HEADC); if (e) XC = e; }
      if (!e) return false;
      var memo = e.memo || (e.memo = {}), order = e.memoOrder || (e.memoOrder = []);
      memo[k] = ids.map(String);
      var at = order.indexOf(k); if (at >= 0) order.splice(at, 1);
      order.push(k);
      while (order.length > MEMO_MAX) { delete memo[order.shift()]; }
      H.scopeExtraSave(JSON.stringify(e));
      return true;
    } catch (x) { return false; }
  };

  // 3.6.1: one card of the list, without reading the whole list (starcards.js checks that the kept list has the
  // wrestler data, once per page; it took the first of Object.keys(map), which made every page read every card).
  // Lazy list: the first card of the kept summaries' first date. undefined when that can't be told this way (the
  // caller then does what it did before).
  window.__tvScopeSample = function(L) {
    try {
      if (!L || !L.map) return undefined;
      var px = PROXIES ? PROXIES.has(L.map) : L.map === LAZY;
      if (!px) { for (var k in L.map) return L.map[k]; return null; }   // a plain list: its first card costs nothing
      if (REAL) { for (var k2 in REAL) return REAL[k2]; return null; }
      if (!HEADC) return undefined;
      // 3.6.2: any one card, named by the app's header (_id), else the kept summaries' first date
      if (HEADC._id) return fetchCard(String(HEADC._id)) || null;
      var e = XC || readExtras(headKey(HEADC));
      if (!e || !e.dates) return undefined;
      for (var d in e.dates) { var ids = e.dates[d]; if (ids && ids.length) return fetchCard(String(ids[0])) || null; }
      return null;
    } catch (x) { return undefined; }
  };
  // 3.6.2: many cards in one call (AndroidHost.scopeCards), for a page about to look up hundreds (Top Rated: about
  // 2,800 one at a time took 3–5 s). Cards already fetched are skipped. Nothing to do once the whole list is read.
  window.__tvScopeWarm = function(ids) {
    try {
      if (REAL || !HEADC || !FIX || !H || !H.scopeCards || !ids || !ids.length) return 0;
      var need = [], seen = {}, i;
      for (i = 0; i < ids.length; i++) { var id = String(ids[i]); if (!seen[id] && !CACHE.hasOwnProperty(id)) { seen[id] = 1; need.push(id); } }
      for (i = 0; i < need.length; i += 500) {
        var part = need.slice(i, i + 500), t0 = Date.now(), raw = '', o = null;
        try { raw = H.scopeCards(part.join(',')) || ''; o = raw ? JSON.parse(raw) : null; } catch (e) { o = null; }
        if (!o) return i;
        part.forEach(function(k) { var v = o[k]; CACHE[k] = v && typeof v === 'object' ? FIX(v) : MISSING; });
        perf.ms += Date.now() - t0; perf.kb += raw.length / 1024; perf.cards += part.length;
      }
      return need.length;
    } catch (e) { return 0; }
  };

  // 3.6.5: the ids of the cards that may pass a page's test, from the app (scopeIdsWith), already fetched, or null when
  // the page should go through the whole list as before. h.groups: lists of name keys (as the cards key their people),
  // a card needing one of each list; h.tv: title ids, a card needing one of them. m: the card map the page holds (only
  // this page's own stand-in qualifies). A page still runs its own test on each card: these are only the candidates.
  window.__tvScopeIdsWith = function(h, m) {
    try {
      if (h && h.dates) return idsByDate(h.dates, m);
      if (h && h.ids) return idsGiven(h.ids, m);
      if (REAL || !HEADC || !FIX || !H || !H.scopeIdsWith || !h || m !== LAZY) return null;
      var D = HEADC.D || {}, XD = HEADC.XD || {}, A = HEADC.A || [];
      // a card that leaves a field out takes the header's default: only safe while those defaults are empty
      if ((Array.isArray(D.p) && D.p.length) || (h.tv && h.tv.length && Array.isArray(XD.tv) && XD.tv.length)) return null;
      var groups = [], gf = [];
      function nsFor(want) {
        var ns = [];
        for (var n = 0; n < A.length; n++) { var a = A[n]; if (Array.isArray(a) && a.some(function(k) { return want[k] === 1; })) ns.push(n); }
        return ns;
      }
      (h.groups || []).forEach(function(g) {
        var want = {};
        g.forEach(function(k) { if (k) want[k] = 1; });
        groups.push(nsFor(want)); gf.push('');
      });
      // 3.6.8: h.units: [{ fa: faction id, keys: its listed members' keys }]. A card needs, for each, a wrestler listed
      // with that faction on it, or one who counts for it (listed with it on some card, or on its member list).
      if (h.units && h.units.length) {
        if (!H.scopeFaCarriers || (XD.fa != null && !(Array.isArray(XD.fa) && !XD.fa.length))) return null;
        for (var u = 0; u < h.units.length; u++) {
          // 3.6.9: the faction as the cards name it (its id and its full name)
          var tags = h.units[u].tags || [h.units[u].fa], want2 = {};
          for (var ti = 0; ti < tags.length; ti++) {
            var K = window.__tvScopeCarrierKeys(tags[ti], m);
            if (!K) return null;
            Object.keys(K).forEach(function(k) { want2[k] = 1; });
          }
          (h.units[u].keys || []).forEach(function(k) { if (k) want2[k] = 1; });
          groups.push(nsFor(want2)); gf.push(tags.map(String));
        }
      }
      if (!groups.length && !(h.tv && h.tv.length)) return null;
      var t0 = Date.now(), raw = H.scopeIdsWith(JSON.stringify({ g: groups, gf: gf, tv: h.tv || [] })) || '', ids = raw ? JSON.parse(raw) : null;
      perf.ms += Date.now() - t0;
      if (!Array.isArray(ids)) return null;
      window.__tvScopeWarm(ids);
      return ids;
    } catch (e) { return null; }
  };

  // 3.6.8: the name keys of every wrestler listed with faction id on some card ({ key: 1 }, each wrestler's first key, as
  // the faction rule keeps them), from the app; null when the page should work them out from the whole list.
  var CARRIERS = {};
  window.__tvScopeCarrierKeys = function(id, m) {
    try {
      if (REAL || !HEADC || !H || !H.scopeFaCarriers || m !== LAZY) return null;
      if (CARRIERS.hasOwnProperty(id)) return CARRIERS[id];
      var raw = H.scopeFaCarriers(String(id)) || '', ns = raw ? JSON.parse(raw) : null, A = HEADC.A || [], o = {};
      if (!Array.isArray(ns)) return null;
      ns.forEach(function(n) { var a = A[n]; if (Array.isArray(a) && a[0]) o[a[0]] = 1; });
      CARRIERS[id] = o;
      return o;
    } catch (e) { return null; }
  };
  // 3.6.11: h.dates { from, to } (dates as the cards give them, to optional): every card dated in that range, from the
  // kept summaries' cards by date, already fetched and in the list's own order (the era page's match list).
  function idsByDate(r, m) {
    if (REAL || !HEADC || !FIX || m !== LAZY) return null;
    var f = String(r.from || ''), t = String(r.to || '');
    if (!f) return null;   // undated cards could pass an open start: go through the whole list
    var e = window.__tvScopeX();
    if (REAL || !e || !e.dates) return null;
    var ids = [];
    Object.keys(e.dates).forEach(function(d) { if (d >= f && (!t || d <= t)) { var L = e.dates[d] || []; for (var i = 0; i < L.length; i++) ids.push(String(L[i])); } });
    if (ids.some(function(id) { return !/^\d{1,9}$/.test(id); })) return null;
    ids.sort(function(a, b) { return Number(a) - Number(b); });   // as Object.keys lists the whole list's ids
    window.__tvScopeWarm(ids);
    return ids;
  }
  // 3.6.14: h.ids: the cards a page kept from an earlier visit (with this list's stamp, __tvScopeKey), fetched and in
  // the list's own order. The page still tests each one.
  function idsGiven(list, m) {
    if (REAL || !HEADC || !FIX || m !== LAZY || !Array.isArray(list)) return null;
    var seen = {}, ids = [];
    for (var i = 0; i < list.length; i++) { var id = String(list[i]); if (!/^\d{1,9}$/.test(id)) return null; if (!seen[id]) { seen[id] = 1; ids.push(id); } }
    ids.sort(function(a, b) { return Number(a) - Number(b); });
    window.__tvScopeWarm(ids);
    return ids;
  }
  // 3.6.10: the ids of the cards that may be on show sid (its set's cards and those listed under it from another set,
  // from the kept summaries), already fetched and in the list's own order; null when the page should go through the
  // whole list as before. The page still groups them itself (starcards.js showsList).
  window.__tvScopeShowIds = function(sid, m) {
    try {
      if (REAL || !HEADC || !FIX || m !== LAZY) return null;
      var e = window.__tvScopeX();
      if (REAL || !e || !e.sets || !e.sx) return null;
      var seen = {}, ids = [];
      (e.sets[sid] || []).concat(e.sx[sid] || []).forEach(function(id) { id = String(id); if (!seen[id]) { seen[id] = 1; ids.push(id); } });
      if (ids.some(function(id) { return !/^\d{1,9}$/.test(id); })) return null;
      ids.sort(function(a, b) { return Number(a) - Number(b); });   // as Object.keys lists the whole list's ids
      window.__tvScopeWarm(ids);
      return ids;
    } catch (x) { return null; }
  };
  // 3.6.12: which list this page has ("t|s|n" from the app's header), for pages that keep what they drew from it
  // (eranew.js); "" when that can't be told or the page's list changes in place (your build)
  window.__tvScopeKey = function() {
    try {
      var L = window.__tvScopeList;
      if (!HEADC || !L || !L.map || (L.map !== LAZY && L.map !== REAL)) return '';
      return headKey(HEADC);
    } catch (e) { return ''; }
  };
  // 3.6.6: how many cards the list has, from the app's header, without listing them (null: count them as before)
  window.__tvScopeSize = function(m) { return m === LAZY && HEADC && HEADC.n != null ? Number(HEADC.n) : null; };

  // Your build saves each updated list: the full list (scopeListSave), then this compact copy for the pages.
  window.__tvScopeSaveCompact = function(c) {
    try { return !!(H && H.scopeListSaveC && H.scopeListSaveC(compact(c))); } catch (e) { return false; }
  };
  // The card map, for the scripts that only look cards up (same answer as before 3.1.0, from the one shared read).
  window.__tvScopeMap = function() {
    var L = window.__tvScopeLoad();
    if (L && L.map) return L.map;
    try { var c = JSON.parse(localStorage.getItem('tvVixCardsV4') || 'null'); if (c && c.map) return c.map; } catch (e) {}
    return null;
  };
})();
