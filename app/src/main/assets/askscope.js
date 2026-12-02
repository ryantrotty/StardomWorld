(function(){
  // Ask StarScope (3.2.0, your build): /mypage?tvask=1, drawn on the app's empty page.
  // Voice first: the page opens listening (the TV's own speech screen, AndroidHost.askVoice). What was heard goes to the
  // sheet's script (vi_ask), where Gemini turns it into a query: what to count or list, and for whom. The answer is then
  // worked out here, from the StarScope list this TV already keeps and the title histories, so every number is the
  // index's own and nothing is asked of the video site. If Gemini can't be reached, a small phrase reader here has a go.
  // The question goes into the address (&q=), so Back from a wrestler or results page shows the answer again without
  // listening again. The debug block at the bottom stays on screen.
  // 3.2.1: the app listens itself (no system speech screen), so the words are typed out on the page as they're heard
  // and the question is asked as soon as they stop; if voice fails, the box opens with the keyboard (its mic works too)
  // and a Search button. Every voice step goes into the debug block, which Down can reach.
  if (window.__tvAsk) return;
  var H = window.AndroidHost;
  if (!H || !H.askOn || !H.askOn()) return;
  var Q = null; try { Q = new URLSearchParams(location.search); } catch (e) {}
  if (!Q || location.pathname !== '/mypage' || !Q.get('tvask')) return;
  window.__tvAsk = true;
  var ja = document.cookie.indexOf('googtrans=/ja/ja') !== -1;
  function T(en, jp) { return ja ? jp : en; }
  function esc(t) { return String(t == null ? '' : t).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;'); }
  function norm(s) { return String(s || '').normalize('NFKC').toLowerCase().replace(/[\s・·.．★☆_-]+/g, ''); }
  function parse(t) { try { return JSON.parse(t); } catch (e) { return null; } }
  function dateText(d) {
    var m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(d || '');
    if (!m) return d || '';
    if (ja) return m[1] + '年' + (+m[2]) + '月' + (+m[3]) + '日';
    return ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'][+m[2] - 1] + ' ' + (+m[3]) + ', ' + m[1];
  }
  // English show names, the same way the StarScope cards and Shows page name them (assets/shownames.js).
  function showEn(v) {
    var n = v.ss ? (v.ss.ne || v.ss.n) : (v.she || v.sh), raw = v.ss ? v.ss.n : v.sh;
    if (ja) return raw || n || '';
    if ((v.ss ? v.ss.ne : v.she)) return n;
    try { if (window.__tvShowName) return window.__tvShowName.en(String(raw || ''), v.d, true) || raw; } catch (e) {}
    return raw || '';
  }
  function u(base, params) { return base + Object.keys(params).filter(function(k) { return params[k] != null && params[k] !== ''; }).map(function(k) { return '&' + k + '=' + encodeURIComponent(params[k]); }).join(''); }

  var TEL = '<span style="color:#FFFFFF;display:inline-flex"><svg width="40" height="40" viewBox="0 -16 64 64" aria-hidden="true"><g transform="rotate(-32 24 20)"><rect x="9" y="15" width="24" height="10" rx="1.5" fill="currentColor"/><rect x="3" y="17.5" width="6" height="5" rx="1" fill="currentColor"/><path d="M33 12.5H40V27.5H33Z" fill="currentColor"/><ellipse cx="40" cy="20" rx="4.5" ry="8.5" fill="#0B1118" stroke="currentColor" stroke-width="1.4"/></g><path d="M23 25L14 45M25 25L34 45M24 25V44" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" fill="none"/><path fill="#F4C242" d="M52 -14Q52 -4 62 -4Q52 -4 52 6Q52 -4 42 -4Q52 -4 52 -14Z"/><path fill="#F4C242" d="M40 -12Q40 -7.5 44.5 -7.5Q40 -7.5 40 -3Q40 -7.5 35.5 -7.5Q40 -7.5 40 -12Z"/><path fill="#F4C242" d="M58 8Q58 11 61 11Q58 11 58 14Q58 11 55 11Q58 11 58 8Z"/></svg></span>';   // 3.2.4: the three-star cluster
  var MIC = '<svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="9" y="3" width="6" height="11" rx="3"/><path d="M5 11a7 7 0 0 0 14 0M12 18v3M9 21h6"/></svg>';
  var EXAMPLES = ja
    ? ['最も多く王座を獲得した選手は？', '最も多くタッグを組んだ2人は？', '沖縄の大会を見せて', 'AEWの試合をすべて見せて']
    : ['Who is the most decorated champion?', 'Which two people have teamed the most?', 'Show me all shows from Okinawa', 'Show me all AEW matches'];

  // ---- the StarScope list and what's built from it once per page
  function scopeMap() { try { return window.__tvScopeMap ? window.__tvScopeMap() : null; } catch (e) { return null; } }
  var IDX = null;
  function idx() {
    var map = scopeMap();
    if (!map) return null;
    if (IDX && IDX.map === map) return IDX;
    var people = {}, alias = {}, byMatch = {}, list = [];
    Object.keys(map).forEach(function(id) {
      var v = map[id], X = v && v.x;
      if (!X || X.k === 'segment' || !Array.isArray(v.p)) return;
      var mk = String(X.m || id), had = byMatch[mk];
      // One entry per match (English commentary is a second video of the same match): keep one with a picture,
      // the Japanese one where both have one.
      if (had) { if ((!had.v.th && v.th) || (had.v.lg === 'en' && v.lg !== 'en' && v.th)) { had.id = id; had.v = v; } return; }
      var sides = v.p.map(function(sd, si) {
        return sd.map(function(p, pi) {
          var keys = (p && p[0]) || [], main = keys[0] || norm(((v.s || [])[si] || [])[pi]);
          if (!main) return '';
          keys.forEach(function(k) { if (k && !alias[k]) alias[k] = main; });
          if (!alias[main]) alias[main] = main;
          var o = people[main] || (people[main] = { key: main, names: {}, n: 0 });
          var shown = ((v.s || [])[si] || [])[pi];
          if (shown) o.names[shown] = (o.names[shown] || 0) + 1;
          return main;
        }).filter(Boolean);
      });
      var m = byMatch[mk] = { mk: mk, id: id, v: v, sides: sides, d: String(v.d || '') };
      list.push(m);
    });
    list.forEach(function(m) { var seen = {}; m.sides.forEach(function(sd) { sd.forEach(function(k) { if (!seen[k]) { seen[k] = 1; people[k].n++; } }); }); });
    Object.keys(people).forEach(function(k) {
      var o = people[k], best = '', bn = -1;
      // The wrestler's own name (her first search key) wins over a billed name used on more cards (Kairi over Kairi Hojo).
      Object.keys(o.names).forEach(function(nm) { var sc = o.names[nm] + (norm(nm) === k ? 1e6 : 0); if (sc > bn) { bn = sc; best = nm; } });
      o.name = best || k;
    });
    // Older ring names listed as "aka" in the past wrestlers list (Kairi Hojo for Kairi), which the title histories use.
    try {
      ((parse(H.pastWrestlersJson ? H.pastWrestlersJson() : '') || {}).past || []).forEach(function(w) {
        var main = w && (alias[norm(w.search)] || alias[norm(w.name)]);
        if (main) (w.aka || []).forEach(function(x) { var k = norm(x); if (k && !alias[k]) alias[k] = main; });
      });
    } catch (e) {}
    IDX = { map: map, people: people, alias: alias, matches: list };
    return IDX;
  }
  function nameOf(k) { var I = idx(), p = I && I.people[k]; return p ? p.name : k; }
  function wrHref(k) { return '/mypage?tvwr=' + encodeURIComponent(nameOf(k)); }
  // A spoken name to a wrestler in the index: exact (any of her spellings), then part of a name, then the closest
  // spelling (letter pairs), the wrestler with more matches winning a tie.
  function bigrams(s) { var o = {}; for (var i = 0; i < s.length - 1; i++) o[s.substr(i, 2)] = (o[s.substr(i, 2)] || 0) + 1; return o; }
  function dice(a, b) {
    if (a.length < 2 || b.length < 2) return a === b ? 1 : 0;
    var A = bigrams(a), B = bigrams(b), n = 0, t = 0, k;
    for (k in A) { t += A[k]; if (B[k]) n += Math.min(A[k], B[k]); }
    for (k in B) t += B[k];
    return 2 * n / t;
  }
  function resolve(name) {
    var I = idx(); if (!I || !name) return null;
    var k = norm(name);
    if (!k) return null;
    if (I.alias[k]) return I.alias[k];
    var best = null, bs = 0;
    Object.keys(I.alias).forEach(function(a) {
      var main = I.alias[a], n = (I.people[main] || {}).n || 0, s = 0;
      if (k.length >= 3 && (a.indexOf(k) >= 0 || (a.length >= 4 && k.indexOf(a) >= 0))) s = 0.9;
      else s = dice(k, a);
      s += Math.min(n, 400) / 40000;   // a tie goes to the busier wrestler
      if (s > bs) { bs = s; best = main; }
    });
    if (bs >= 0.62) return best;
    // 3.2.2: then by sound, for names speech gets wrong ("Mackie ito" for Maki Itoh): c and ck as k, no h, no doubled
    // letters, no vowels; the busier wrestler wins.
    function phon(t) { return String(t).replace(/ck/g, 'k').replace(/c/g, 'k').replace(/h/g, '').replace(/(.)\1+/g, '$1').replace(/[aeiouy]/g, ''); }
    var pk = phon(k), pb = null, pn = -1;
    if (pk.length >= 3) Object.keys(I.alias).forEach(function(al) { var main = I.alias[al], n = (I.people[main] || {}).n || 0; if (/^[a-z]+$/.test(al) && phon(al) === pk && n > pn) { pn = n; pb = main; } });
    return pb;
  }

  // ---- title histories (the lineage files, as the wrestler pages read them)
  var BELTS = ['world', 'wonder', 'goddess', 'artist', 'highspeed', 'future', 'newblood', 'iwgp', 'strong', 'kawaii'];
  function lineages() {
    var out = [];
    BELTS.forEach(function(b) { var L = parse(H.lineageJson ? H.lineageJson(b) : ''); if (L && L.reigns) out.push(L); });
    return out;
  }
  function beltName(L) { return ja && L.ja ? L.ja : String(L.title || L.id).replace(/\s+Championship$/i, '').replace(/^(.*) of Stardom$/i, '$1'); }
  // Every reign, credited to each champion (a tag or trios reign counts for each of them), keyed by the index's
  // wrestler where the name is known there (so Kairi Hojo and Kairi are one), else by the name itself.
  function reignTable(title) {
    var tab = {};
    lineages().forEach(function(L) {
      if (title && L.id !== title) return;
      var canon = {};
      Object.keys(L.alias || {}).forEach(function(main) { (L.alias[main] || []).forEach(function(x) { canon[norm(x)] = main; }); });
      (L.reigns || []).forEach(function(r) {
        String(r.champ || '').split(/\s*(?:&|,|\/)\s*/).forEach(function(nm) {
          nm = String(nm).trim(); if (!nm) return;
          var main = canon[norm(nm)] || nm, I = idx(), k = (I && I.alias[norm(main)]) || norm(main);
          var o = tab[k] || (tab[k] = { key: k, name: I && I.people[k] ? I.people[k].name : main, n: 0, by: {}, inIdx: !!(I && I.people[k]) });
          o.n++; o.by[beltName(L)] = (o.by[beltName(L)] || 0) + 1;
        });
      });
    });
    return tab;
  }
  function byText(by) { return Object.keys(by).sort(function(a, b) { return by[b] - by[a]; }).map(function(t) { return t + ' ' + by[t]; }).join(' · '); }

  // ---- the questions it can answer
  function sideOf(m, k) { for (var i = 0; i < m.sides.length; i++) if (m.sides[i].indexOf(k) >= 0) return i; return -1; }
  function twoOnTwo(m) { return m.sides.length === 2 && m.sides[0].length === 2 && m.sides[1].length === 2; }
  function inYear(m, y) { return !y || m.d.slice(0, 4) === String(y); }
  function newest(a, b) { return String(b.d).localeCompare(String(a.d)); }
  function pairKey(a, b) { return a < b ? a + '|' + b : b + '|' + a; }
  var COMP = { stargp: ['5star-gp', /5\s*★?\s*star/i, '5★STAR GP'], cinderella: ['cinderella', /cinderella/i, 'Cinderella Tournament'], tagleague: ['tag-league', /tag\s*league|goddess/i, 'Tag League'] };
  function compKey(c) { c = norm(c); if (/5star|gp|grandprix|star/.test(c)) return 'stargp'; if (/cinderella/.test(c)) return 'cinderella'; if (/tag|league|goddess/.test(c)) return 'tagleague'; return ''; }
  function titleKey(t) {
    var k = norm(t); if (!k) return '';
    if (BELTS.indexOf(k) >= 0) return k;
    var M = { red: 'world', world: 'world', white: 'wonder', wonder: 'wonder', goddess: 'goddess', artist: 'artist', trios: 'artist', highspeed: 'highspeed', future: 'future', newblood: 'newblood', iwgp: 'iwgp', strong: 'strong', kawaii: 'kawaii' };
    for (var w in M) if (k.indexOf(w) >= 0) return M[w];
    return '';
  }
  function partnerMode(q) { return q.mode === 'tag' ? 'tag' : 'team'; }
  function pairCounts(test, pairsOf) {
    var I = idx(), c = {};
    I.matches.forEach(function(m) { if (!test(m)) return; var seen = {}; pairsOf(m).forEach(function(p) { var k = pairKey(p[0], p[1]); if (!seen[k]) { seen[k] = 1; c[k] = (c[k] || 0) + 1; } }); });
    return c;
  }
  function samePairs(m, mode) {
    var out = [];
    if (mode === 'tag' && !twoOnTwo(m)) return out;
    m.sides.forEach(function(sd) { if (sd.length < 2) return; for (var i = 0; i < sd.length; i++) for (var j = i + 1; j < sd.length; j++) if (sd[i] !== sd[j]) out.push([sd[i], sd[j]]); });
    return out;
  }
  function oppPairs(m) {
    var out = [];
    for (var a = 0; a < m.sides.length; a++) for (var b = a + 1; b < m.sides.length; b++) m.sides[a].forEach(function(x) { m.sides[b].forEach(function(y) { if (x !== y) out.push([x, y]); }); });
    return out;
  }
  function top(c, n) { return Object.keys(c).sort(function(a, b) { return c[b] - c[a]; }).slice(0, n || 10).map(function(k) { return { k: k, n: c[k] }; }); }
  function tied(rows) { return rows.filter(function(r) { return r.n === rows[0].n; }); }
  function joinNames(list) { return list.length < 3 ? list.join(T(' and ', 'と')) : list.slice(0, -1).join(', ') + T(', and ', '、') + list[list.length - 1]; }
  function cardsOf(list) { return list.slice().sort(newest).map(function(m) { return { id: m.id, v: m.v }; }); }
  function promoText(v) { var X = v.x || {}; return norm([v.sh, v.she, v.sr, v.e, X.c, (X.ti || []).join(' '), (X.tv || []).join(' '), v.ss ? v.ss.n + ' ' + (v.ss.ne || '') : '', v.vt].join(' ')); }

  function answer(q, vids) {
    var I = idx();
    if (!I) return { say: T('StarScope list not loaded yet', 'StarScopeのリストを読み込み中'), sub: T('Try again in a moment.', 'しばらくしてからもう一度お試しください。') };
    var n = Math.max(3, Math.min(+q.n || 10, 20)), mode = partnerMode(q), a = q.a ? resolve(q.a) : null, b = q.b ? resolve(q.b) : null, R = { notes: [] };
    if (q.a) R.notes.push('a: "' + q.a + '" → ' + (a ? nameOf(a) + ' (' + a + ')' : 'not found'));
    if (q.b) R.notes.push('b: "' + q.b + '" → ' + (b ? nameOf(b) + ' (' + b + ')' : 'not found'));
    function needName(x, said) { return !x ? { say: T('I couldn\'t find "' + said + '" in StarScope', '「' + said + '」はStarScopeに見つかりません'), sub: T('Try saying the name another way.', '別の言い方でお試しください。'), notes: R.notes } : null; }
    var intent = q.intent, tk = titleKey(q.title), y = /^\d{4}$/.test(String(q.year || '')) ? String(q.year) : '';
    if (intent === 'top_champions') {
      var tab = reignTable(tk), rows = Object.keys(tab).map(function(k) { return tab[k]; }).sort(function(x, z) { return z.n - x.n || String(x.name).localeCompare(String(z.name)); }).slice(0, n);
      if (!rows.length) return { say: T('No title histories found', '王座の記録が見つかりません'), notes: R.notes };
      var t0 = tied(rows), what = tk ? beltName(lineages().filter(function(L) { return L.id === tk; })[0] || { title: tk }) + ' ' : '';
      R.say = t0.length > 1 ? T(joinNames(t0.map(function(r) { return r.name; })) + ' are tied for the most ' + what + 'reigns: ' + rows[0].n + ' each', joinNames(t0.map(function(r) { return r.name; })) + 'が' + what + '最多' + rows[0].n + '回で並んでいます')
        : T(rows[0].name + ' has the most ' + what + 'title reigns: ' + rows[0].n, rows[0].name + 'が' + what + '最多' + rows[0].n + '回の戴冠');
      R.sub = T('Total reigns across ' + (tk ? 'that title\'s' : 'every') + ' title history; a tag or trios reign counts for each champion.', 'タッグ・トリオの戴冠はそれぞれの選手に数えます。');
      R.rows = rows.map(function(r) { return { name: r.name, detail: byText(r.by), n: r.n, unit: T(r.n === 1 ? 'reign' : 'reigns', '回'), href: '/mypage?tvwr=' + encodeURIComponent(r.name) }; });
      return R;
    }
    if (intent === 'current_champion') {   // 3.2.2: the reign with no end in each title history
      var now = [];
      lineages().forEach(function(L) {
        if (tk && L.id !== tk) return;
        var cur = (L.reigns || []).filter(function(r) { return !r.end; }).slice(-1)[0];
        if (cur) now.push({ L: L, r: cur });
      });
      if (!now.length) return { say: tk ? T('No current champion on record for that title', 'その王座の現王者は記録にありません') : T('No current champions on record', '現王者の記録がありません'), notes: R.notes };
      var one = now.length === 1 ? now[0] : null;
      R.say = one ? T(one.r.champ + ' is the current ' + beltName(one.L) + ' champion', one.r.champ + 'が現' + beltName(one.L) + '王者') : T('Current champions', '現王者');
      if (one) R.sub = T('Since ' + dateText(one.r.won) + (one.r.defCount != null || one.r.defences ? ' · ' + (one.r.defCount != null ? one.r.defCount : (one.r.defences || []).length) + ' defences' : ''), dateText(one.r.won) + 'から');
      R.rows = now.map(function(x) {
        var names = String(x.r.champ).split(/\s*(?:&|,|\/)\s*/), k = resolve(names[0]);
        return { name: beltName(x.L), detail: x.r.champ + ' · ' + T('since ', '') + dateText(x.r.won) + T('', 'から'), n: '', unit: '', href: names.length === 1 && k ? wrHref(k) : '/mypage?tvch=' + encodeURIComponent(x.L.id) };
      });
      return R;
    }
    if (intent === 'first_match') {   // 3.2.2: her first logged match (or latest, n = -1)
      var e0 = needName(a, q.a); if (e0) return e0;
      var hers = I.matches.filter(function(m) { return sideOf(m, a) >= 0 && m.d.length === 10; }).sort(function(x, z) { return String(x.d).localeCompare(String(z.d)) || ((+x.v.n || 0) - (+z.v.n || 0)); });
      if (!hers.length) return { say: T('No matches found for ' + nameOf(a), nameOf(a) + 'の試合が見つかりません'), notes: R.notes };
      var latest = +q.n < 0, pick = latest ? hers[hers.length - 1] : hers[0];
      R.say = latest ? T(nameOf(a) + '\'s latest match in StarScope: ' + dateText(pick.d), nameOf(a) + 'の最新の試合：' + dateText(pick.d)) : T(nameOf(a) + '\'s first match in StarScope: ' + dateText(pick.d), nameOf(a) + 'の最初の試合：' + dateText(pick.d));
      var shn = showEn(pick.v);
      R.sub = [shn, ja ? (pick.v.vnj || pick.v.vn) : pick.v.vn].filter(Boolean).join(' · ') + T(' (the earliest match logged; Stardom World doesn\'t have every show).', '（記録上の最初の試合）');
      R.cards = [{ id: pick.id, v: pick.v }];
      R.rows = [{ name: T('Open ' + nameOf(a) + '\'s page', nameOf(a) + 'のページを開く'), detail: '', n: '', unit: '', href: wrHref(a) }];
      return R;
    }
    if (intent === 'top_rated') {   // 3.2.2: the Top Rated list (Cagematch ratings, top_matches.json), matched to its video in the index
      var TM = (parse(H.topMatchesJson ? H.topMatchesJson() : '') || {}).matches || [];
      if (q.a) { var e6 = needName(a, q.a); if (e6) return e6; }
      var picks = TM.filter(function(m) {
        if (y && String(m.d).slice(0, 4) !== y) return false;
        if (a && !(m.s || []).some(function(sd) { return sd.some(function(nm) { return resolve(nm) === a; }); })) return false;
        return true;
      }).sort(function(x, z) { return (z.r || 0) - (x.r || 0); }).slice(0, n);
      if (!picks.length) return { say: T('No top rated matches' + (y ? ' in ' + y : '') + (a ? ' with ' + nameOf(a) : ''), '該当する高評価の試合はありません'), sub: T('The Top Rated list holds Cagematch 8.50+ matches with 25+ votes.', 'Top RatedはCagematch 8.50以上・25票以上の試合です。'), notes: R.notes };
      function videoOf(m) {
        if (m.u) { var mm = /\/contents\/(\d+)/.exec(m.u); if (mm) return '/contents/' + mm[1]; }
        var ks = (m.s || []).map(function(sd) { return resolve(sd[0]); });
        var hit = I.matches.filter(function(x) { return x.d === m.d && ks.every(function(k) { return k && sideOf(x, k) >= 0; }) && (ks.length < 2 || sideOf(x, ks[0]) !== sideOf(x, ks[1])); })[0];
        return hit ? '/contents/' + hit.id : '';
      }
      R.say = T('Top rated matches' + (y ? ' of ' + y : '') + (a ? ' with ' + nameOf(a) : ''), (y ? y + '年の' : '') + (a ? nameOf(a) + 'の' : '') + '高評価の試合');
      R.sub = T('Cagematch ratings, from the Top Rated list.', 'CagematchのTop Ratedリストから。');
      R.rows = picks.map(function(m) { return { name: (m.s || []).map(function(sd) { return sd.join(' & '); }).join(' vs '), detail: dateText(m.d) + (m.v ? ' · ' + m.v + T(' votes', '票') : ''), n: '★ ' + Number(m.r).toFixed(2), unit: '', href: videoOf(m) }; });
      return R;
    }
    if (intent === 'reigns_of') {
      var e1 = needName(a, q.a); if (e1) return e1;
      var tb = reignTable(tk)[a] || { n: 0, by: {} };
      R.say = T(nameOf(a) + ' has ' + tb.n + ' title ' + (tb.n === 1 ? 'reign' : 'reigns'), nameOf(a) + 'の戴冠は' + tb.n + '回');
      R.sub = byText(tb.by);
      R.rows = [{ name: T('Open ' + nameOf(a) + '\'s page', nameOf(a) + 'のページを開く'), detail: '', n: '', unit: '', href: wrHref(a) }];
      return R;
    }
    if (intent === 'top_partners') {
      var pc = pairCounts(function(m) { return inYear(m, y) && (!a || sideOf(m, a) >= 0); }, function(m) { return samePairs(m, mode).filter(function(p) { return !a || p[0] === a || p[1] === a; }); });
      var pr = top(pc, n);
      if (q.a) { var e2 = needName(a, q.a); if (e2) return e2; }
      if (!pr.length) return { say: T('No team matches found', 'チームの試合が見つかりません'), notes: R.notes };
      var kind = mode === 'tag' ? 't' : 'p';
      function pairRow(r) {
        var ks = r.k.split('|'), other = a ? (ks[0] === a ? ks[1] : ks[0]) : null, nm = a ? nameOf(other) : nameOf(ks[0]) + ' & ' + nameOf(ks[1]);
        return { name: nm, detail: '', n: r.n, unit: T(r.n === 1 ? 'match' : 'matches', '試合'), href: u('/mypage?tvscope=' + kind, { a: ks[0], b: ks[1], n: nameOf(ks[0]) + ' & ' + nameOf(ks[1]) }) };
      }
      var how = mode === 'tag' ? T('in 2 v 2 tag matches', '2対2のタッグマッチで') : T('on the same side', '同じ側で');
      var tp = tied(pr);
      if (a) R.say = T(nameOf(a) + '\'s most frequent partner ' + how + ' is ' + joinNames(tp.map(function(r) { var ks = r.k.split('|'); return nameOf(ks[0] === a ? ks[1] : ks[0]); })) + ': ' + pr[0].n + ' matches', nameOf(a) + 'の最多パートナー（' + how + '）は' + joinNames(tp.map(function(r) { var ks = r.k.split('|'); return nameOf(ks[0] === a ? ks[1] : ks[0]); })) + '：' + pr[0].n + '試合');
      else R.say = T(joinNames(tp.map(function(r) { var ks = r.k.split('|'); return nameOf(ks[0]) + ' & ' + nameOf(ks[1]); })) + (tp.length > 1 ? ' are tied' : ' have teamed the most') + ' ' + how + ': ' + pr[0].n + ' matches', joinNames(tp.map(function(r) { var ks = r.k.split('|'); return nameOf(ks[0]) + '＆' + nameOf(ks[1]); })) + 'が最多（' + how + '）：' + pr[0].n + '試合');
      R.sub = (mode === 'tag' ? T('Counting straight 2 v 2 tag matches only.', '2対2のタッグマッチのみ数えます。') : T('Counting any match where they were on the same side.', '同じ側にいた試合をすべて数えます。')) + (y ? ' ' + y : '');
      R.rows = pr.map(pairRow);
      return R;
    }
    if (intent === 'top_opponents') {
      var e3 = needName(a, q.a); if (e3) return e3;
      var oc = pairCounts(function(m) { return inYear(m, y) && sideOf(m, a) >= 0; }, function(m) { return oppPairs(m).filter(function(p) { return p[0] === a || p[1] === a; }); });
      var orr = top(oc, n);
      if (!orr.length) return { say: T('No matches found for ' + nameOf(a), nameOf(a) + 'の試合が見つかりません'), notes: R.notes };
      var to = tied(orr);
      R.say = T(nameOf(a) + ' has faced ' + joinNames(to.map(function(r) { var ks = r.k.split('|'); return nameOf(ks[0] === a ? ks[1] : ks[0]); })) + ' the most: ' + orr[0].n + ' matches', nameOf(a) + 'の最多対戦相手は' + joinNames(to.map(function(r) { var ks = r.k.split('|'); return nameOf(ks[0] === a ? ks[1] : ks[0]); })) + '：' + orr[0].n + '試合');
      R.sub = T('Any match with them on opposite sides.', '敵側にいた試合をすべて数えます。');
      R.rows = orr.map(function(r) { var ks = r.k.split('|'), o = ks[0] === a ? ks[1] : ks[0]; return { name: nameOf(o), detail: '', n: r.n, unit: T(r.n === 1 ? 'match' : 'matches', '試合'), href: u('/mypage?tvscope=v', { a: a, b: o, n: nameOf(a) + ' vs ' + nameOf(o) }) }; });
      return R;
    }
    if (intent === 'head_to_head' || intent === 'together') {
      var e4 = needName(a, q.a) || needName(b, q.b); if (e4) return e4;
      var vsM = intent === 'head_to_head', hits = I.matches.filter(function(m) {
        if (!inYear(m, y)) return false;
        var sa = sideOf(m, a), sb = sideOf(m, b);
        if (sa < 0 || sb < 0) return false;
        if (vsM) return sa !== sb;
        return sa === sb && (mode !== 'tag' || twoOnTwo(m));
      });
      var singles = hits.filter(function(m) { return m.sides.length === 2 && m.sides[0].length === 1 && m.sides[1].length === 1; }).length;
      R.say = vsM ? T(nameOf(a) + ' and ' + nameOf(b) + ' have faced each other ' + hits.length + ' times' + (hits.length ? ' (' + singles + ' singles)' : ''), nameOf(a) + 'と' + nameOf(b) + 'の対戦は' + hits.length + '試合（シングル' + singles + '）')
        : T(nameOf(a) + ' and ' + nameOf(b) + ' have been on the same side ' + hits.length + ' times', nameOf(a) + 'と' + nameOf(b) + 'は' + hits.length + '試合で同じ側');
      if (!vsM) R.sub = mode === 'tag' ? T('2 v 2 tag matches only.', '2対2のタッグマッチのみ。') : T('Any match on the same side.', '同じ側にいた試合すべて。');
      R.cards = cardsOf(hits);
      R.all = u('/mypage?tvscope=' + (vsM ? 'v' : (mode === 'tag' ? 't' : 'p')), { a: a, b: b, n: nameOf(a) + (vsM ? ' vs ' : ' & ') + nameOf(b) });
      return R;
    }
    if (intent === 'wrestler') {
      var e5 = needName(a, q.a); if (e5) return e5;
      var mine = I.matches.filter(function(m) { return sideOf(m, a) >= 0 && inYear(m, y); }).sort(newest), dated = mine.filter(function(m) { return m.d.length === 10; });
      R.say = T(nameOf(a) + ': ' + mine.length + ' matches in StarScope', nameOf(a) + '：StarScopeに' + mine.length + '試合');
      mine = dated.concat(mine.filter(function(m) { return m.d.length !== 10; }));
      if (dated.length) R.sub = T('First ' + dateText(dated[dated.length - 1].d) + ' · latest ' + dateText(dated[0].d), '最初 ' + dateText(dated[dated.length - 1].d) + '・最新 ' + dateText(dated[0].d));
      R.rows = [{ name: T('Open ' + nameOf(a) + '\'s page', nameOf(a) + 'のページを開く'), detail: '', n: '', unit: '', href: wrHref(a) }];
      R.cards = cardsOf(mine);
      return R;
    }
    if (intent === 'most_matches') {
      var mc = {};
      I.matches.forEach(function(m) { if (!inYear(m, y)) return; var seen = {}; m.sides.forEach(function(sd) { sd.forEach(function(k) { if (!seen[k]) { seen[k] = 1; mc[k] = (mc[k] || 0) + 1; } }); }); });
      var mr = top(mc, n);
      var tm = mr.length ? tied(mr).map(function(r) { return nameOf(r.k); }) : [];
      R.say = mr.length ? T(joinNames(tm) + (tm.length > 1 ? ' are tied for' : ' has') + ' the most matches' + (y ? ' in ' + y : '') + ': ' + mr[0].n, joinNames(tm) + 'が最多' + (y ? '（' + y + '年）' : '') + '：' + mr[0].n + '試合') : T('No matches found', '試合が見つかりません');
      R.rows = mr.map(function(r) { return { name: nameOf(r.k), detail: '', n: r.n, unit: T('matches', '試合'), href: wrHref(r.k) }; });
      return R;
    }
    if (intent === 'shows_place' || intent === 'matches_place') {
      var place = String(q.place || '').trim(), vs = {}, useV = Array.isArray(vids) && vids.length, pk = norm(place);
      (vids || []).forEach(function(x) { vs[x] = 1; });
      var atPlace = I.matches.filter(function(m) {
        if (!inYear(m, y)) return false;
        if (useV) return !!vs[String(m.v.vid || '')];
        return pk && norm([m.v.vn, m.v.vnj].join(' ')).indexOf(pk) >= 0;   // no venue ids (phrase reader): the venue's name
      });
      if (intent === 'matches_place') {
        R.say = T(atPlace.length + ' matches in ' + place, place + 'で' + atPlace.length + '試合');
        R.cards = cardsOf(atPlace);
        if (useV) R.all = u('/mypage?tvscope=pl', { a: place, b: vids.join(','), n: T('Matches in ', '') + place + T('', 'の試合') });
        return R;
      }
      var shows = {};
      atPlace.forEach(function(m) {
        var v = m.v, sid = String(v.ss && v.vs ? v.vs : (v.sid || ''));
        if (!sid || /^(collection|extra)$/.test(String(v.sr || ''))) return;
        var s = shows[sid] || (shows[sid] = { sid: sid, d: m.d, name: showEn(v), venue: (ja ? (v.vnj || v.vn) : v.vn) || '', first: null, n: 0 });
        s.n++;
        if (!s.first || (+v.n || 99) < (+s.first.n || 99)) s.first = v, s.firstId = m.id;
      });
      var sl = Object.keys(shows).map(function(k) { return shows[k]; }).sort(newest);
      R.say = T(sl.length + (sl.length === 1 ? ' show' : ' shows') + ' in ' + place + (y ? ' in ' + y : ''), place + (y ? '（' + y + '年）' : '') + 'の大会は' + sl.length);
      if (useV) R.sub = T(vids.length + (vids.length === 1 ? ' venue' : ' venues') + ' matched.', vids.length + '会場が該当。');
      R.rows = sl.slice(0, 12).map(function(s) { return { name: s.name, detail: [s.venue, dateText(s.d)].filter(Boolean).join(' · '), n: s.n, unit: T('matches', '試合'), href: '/contents/' + s.firstId }; });
      if (useV && sl.length) R.all = u('/mypage?tvscope=shows&sh=1', { spl: place, svid: vids.join(','), sy: y });
      return R;
    }
    if (intent === 'matches_promotion') {
      var pw = norm(q.promotion);
      if (!pw) return { say: T('Which promotion?', 'どの団体ですか？'), notes: R.notes };
      var ph = I.matches.filter(function(m) { return inYear(m, y) && promoText(m.v).indexOf(pw) >= 0; });
      R.say = T(ph.length + ' ' + q.promotion + ' matches in StarScope', q.promotion + 'の試合はStarScopeに' + ph.length);
      R.sub = T('Matches whose show, series, title or event mentions ' + q.promotion + '.', '大会名・シリーズ・王座に「' + q.promotion + '」を含む試合。');
      R.cards = cardsOf(ph);
      R.all = u('/mypage?tvscope=q', { a: q.promotion, n: T(q.promotion + ' matches', q.promotion + 'の試合') });
      return R;
    }
    if (intent === 'title_matches') {
      if (q.a) { var e7 = needName(a, q.a); if (e7) return e7; }
      if (!tk && !a) return { say: T('Which title?', 'どの王座ですか？'), notes: R.notes };
      var th = I.matches.filter(function(m) { var tv = (m.v.x || {}).tv || []; return inYear(m, y) && (tk ? tv.indexOf(tk) >= 0 : tv.length > 0) && (!a || sideOf(m, a) >= 0); }), Lt = lineages().filter(function(L) { return L.id === tk; })[0];
      var tn = tk ? (Lt ? beltName(Lt) : tk) + ' ' : '';
      R.say = a ? T(nameOf(a) + ' has had ' + th.length + ' ' + tn + 'title matches', nameOf(a) + 'の' + tn + '王座戦は' + th.length + '試合') : T(th.length + ' ' + tn + 'title matches', tn + '王座戦は' + th.length + '試合');
      R.cards = cardsOf(th);
      if (!a) R.all = u('/mypage?tvscope=ti', { a: tk });
      return R;
    }
    if (intent === 'competition') {
      var ck = compKey(q.comp), C = COMP[ck];
      if (!C) return { say: T('Which tournament?', 'どの大会ですか？'), notes: R.notes };
      var ch = I.matches.filter(function(m) { var X = m.v.x || {}; return inYear(m, y) && (X.cv ? X.cv === C[0] : C[1].test(X.c || '')); });
      R.say = T(ch.length + ' ' + C[2] + ' matches' + (y ? ' in ' + y : ''), C[2] + (y ? '（' + y + '年）' : '') + 'は' + ch.length + '試合');
      if (y) R.sub = T('All shows every year on the next page; pick ' + y + ' in its Year filter.', '次のページは全年度です。年フィルターで' + y + 'を選んでください。');
      R.cards = cardsOf(ch);
      R.all = u('/mypage?tvscope=mt', { a: ck });
      return R;
    }
    return { say: T('I couldn\'t work that one out', 'その質問にはまだ答えられません'), sub: T('Try one of the examples below.', '下の例をお試しください。'), notes: R.notes, examples: true };
  }

  // ---- the phrase reader, for when Gemini can't be reached
  function localQuery(text) {
    var t = String(text || '').trim(), l = t.toLowerCase(), m;
    if (/decorated|most (title )?reigns|most championships|most titles|最も多く王座|最多戴冠/.test(l)) return { intent: 'top_champions', title: titleKey(l) };
    if ((m = /how many (?:title )?reigns (?:has|does|did) (.+?)(?: had| have)?\??$/.exec(l))) return { intent: 'reigns_of', a: m[1] };
    if ((m = /how many (?:championships|titles|belts|title reigns) (?:has|does|did) (.+?) (?:hold|held|have|had|win|won)\??$/.exec(l))) return { intent: 'reigns_of', a: m[1] };
    var yr = (/\b(19|20)\d\d\b/.exec(l) || [''])[0];
    if (/(current|reigning|who holds|who has the)/.test(l) && /champ|title|belt/.test(l)) return { intent: 'current_champion', title: titleKey(l) };
    if ((m = /(?:when was |what was )?(.+?)(?:'s|s)? (first|debut|latest|last|most recent) match/.exec(l))) return { intent: 'first_match', a: m[1].replace(/^(when was|what was|show me|show)\s+/, ''), n: /latest|last|recent/.test(m[2]) ? -1 : 0 };
    if (/top rated|best rated|highest rated|best matches|top matches/.test(l)) return { intent: 'top_rated', year: yr };
    if ((m = /how many (?:(\w+) )?title matches (?:did|has|does) (.+?)(?: have| had)?\??$/.exec(l))) return { intent: 'title_matches', title: titleKey(m[1] || ''), a: m[2] };
    if ((m = /(?:who|which).*(?:has|have) (.+?) (?:teamed|tagged) with (?:the )?most/.exec(l))) return { intent: 'top_partners', a: m[1], mode: /tag/.test(l) ? 'tag' : 'team' };
    if (/(teamed|tag team|tagged|partners?|タッグ|組んだ)/.test(l) && /most|最も|最多/.test(l)) return { intent: 'top_partners', mode: /\btag(ged|ging)?\b|tag ?team|タッグ/.test(l) ? 'tag' : 'team' };   // tag, tagged, tag team: 2 v 2; teamed: any side
    if ((m = /(.+?) (?:vs\.?|versus|against) (.+?)\??$/.exec(l))) return { intent: 'head_to_head', a: m[1].replace(/^(show me |show |matches |all )+/, ''), b: m[2] };
    var PROMO = /\b(aew|roh|cmll|njpw|new japan|wave|sendai girls|sendai|swa|tjpw|ice ?ribbon|marigold)\b/.exec(l);
    if (PROMO) return { intent: 'matches_promotion', promotion: PROMO[1].toUpperCase().replace('NEW JAPAN', 'NJPW') };
    if ((m = /shows? (?:from|in|at|held in) (.+?)\??$/.exec(l))) return { intent: 'shows_place', place: m[1].replace(/\b\w/g, function(c) { return c.toUpperCase(); }) };
    if ((m = /matches? (?:from|in|at|held in) (.+?)\??$/.exec(l)) && !/^(19|20)\d\d$/.test(m[1].trim())) return { intent: 'matches_place', place: m[1].replace(/\b\w/g, function(c) { return c.toUpperCase(); }) };
    if (/5 ?star|grand prix/.test(l)) return { intent: 'competition', comp: 'stargp', year: (/\b(20\d\d)\b/.exec(l) || [])[1] || '' };
    if (/cinderella/.test(l)) return { intent: 'competition', comp: 'cinderella', year: (/\b(20\d\d)\b/.exec(l) || [])[1] || '' };
    if (/tag league/.test(l)) return { intent: 'competition', comp: 'tagleague', year: (/\b(20\d\d)\b/.exec(l) || [])[1] || '' };
    if (/most matches/.test(l)) return { intent: 'most_matches', year: (/\b(20\d\d)\b/.exec(l) || [])[1] || '' };
    var tt = titleKey(l); if (tt && /match/.test(l)) return { intent: 'title_matches', title: tt };
    if ((m = /^(?:show me |open |go to )?(.+?)(?:'s page| page)?$/.exec(l)) && resolve(m[1])) return { intent: 'wrestler', a: m[1] };
    return { intent: 'unknown' };
  }

  // ---- the page
  var S = { status: 'idle', heard: Q.get('q') || '', res: null, dbg: [], vlog: [], typing: false, live: '', msg: '' };
  var root = null;
  function css() {
    return '<style>#tvask{position:fixed;inset:0;z-index:99000;background:#0B1118;overflow:auto;box-sizing:border-box;padding:28px 40px 40px;font-family:Arial,Helvetica,sans-serif;color:#FFFFFF}' +
      '#tvask .hd{display:flex;align-items:center;gap:14px;margin-bottom:22px}#tvask .bar{display:block;flex:none;width:10px;height:36px;background:#F4C242}#tvask .wm{font-size:30px;font-weight:900;letter-spacing:1px}#tvask .wm b{color:#F4C242;font-weight:900}' +
      '#tvask .ctl{display:flex;align-items:center;gap:14px;margin-bottom:22px}' +
      '#tvask .bt{display:inline-flex;align-items:center;gap:10px;height:52px;padding:0 22px;border-radius:10px;border:2px solid rgba(255,255,255,.45);background:transparent;color:#FFFFFF;font:700 19px Arial,Helvetica,sans-serif;outline:none;text-decoration:none;box-sizing:border-box}' +
      '#tvask .bt:focus{background:#FFB347;border-color:#FFB347;color:#1A1A1A}' +
      '#tvask .st{font-size:17px;font-weight:700;color:#9AA6B4}#tvask .st.on{color:#F4C242}#tvask .st.er{color:#FF7A66}' +
      '#tvask .qf input{height:52px;width:640px;box-sizing:border-box;padding:0 16px;border-radius:10px;border:2px solid #3B4656;background:#172029;color:#FFFFFF;font:600 20px Arial,Helvetica,sans-serif;outline:none}#tvask .qf input:focus{border:3px solid #F4C242}' +
      '#tvask .hq{font-size:22px;font-weight:700;color:#C9D2DC;margin-bottom:10px}' +
      '#tvask .say{font-size:30px;font-weight:900;line-height:1.25;margin-bottom:8px}#tvask .sub{font-size:17px;font-weight:600;color:#9AA6B4;margin-bottom:20px}' +
      '#tvask .rows{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:10px 24px;margin-bottom:24px}' +
      '#tvask a.rw{display:flex;align-items:center;gap:16px;min-height:60px;padding:8px 18px;border-radius:12px;background:#161F2A;border:2px solid #2A323C;color:#FFFFFF;text-decoration:none;outline:none;box-sizing:border-box}#tvask a.rw:focus{border-color:#F4C242;background:#172029}' +
      '#tvask .rk{flex:none;width:34px;font-size:22px;font-weight:900;color:#F4C242}#tvask .rn{flex:1 1 auto;min-width:0}#tvask .rn div:first-child{font-size:21px;font-weight:700;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}#tvask .rd{font-size:14px;font-weight:600;color:#9AA6B4;margin-top:3px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}#tvask .rc{flex:none;font-size:18px;font-weight:700;color:#C9D2DC}' +
      '#tvask .gr{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:24px;align-items:stretch;margin-bottom:22px}#tvask a.c{display:block;background:#161F2A;border-radius:8px;overflow:hidden;text-decoration:none;outline:none}#tvask a.c:focus{outline:3px solid #F4C242;outline-offset:2px}#tvask .im{aspect-ratio:16/9;background:#172029 center/cover no-repeat}' +
      '#tvask .ex{display:flex;flex-wrap:wrap;gap:12px;margin:6px 0 24px}#tvask .ex .bt{height:44px;font-size:17px;border-radius:20px}' +
      '#tvask .dbg:focus{outline:none;border-color:#F4C242}#tvask .dbg{margin-top:12px;outline:none;background:#0F151C;border:2px solid #2A323C;border-radius:12px;padding:12px 16px;font-size:13px;color:#FFFFFF;line-height:1.5;word-break:break-all}#tvask .dbg b{display:block;color:#F4C242;font-size:13px;font-weight:800;letter-spacing:.14em;margin-bottom:4px}#tvask .dbg span{color:#9AA6B4}#tvask .dbg .er{color:#FF7A66}</style>';
  }
  function statusText() {
    if (S.msg) return S.msg;
    return { idle: S.heard ? '' : T('Press Ask and say your question', '「質問」を押して話してください'), wait: T('Starting the microphone…', 'マイクを準備中…'), listen: T('Listening… speak now', '聞いています…どうぞ'), think: T('Thinking…', '考え中…'), done: '', err: '' }[S.status] || '';
  }
  function draw(focusKey) {
    if (!document.body) return;
    if (!root) { root = document.createElement('div'); root.id = 'tvask'; root.className = 'notranslate'; root.setAttribute('translate', 'no'); document.body.appendChild(root); }
    var r = S.res, h = css();
    h += '<div class="hd"><span class="bar"></span>' + TEL + '<span class="wm">' + T('ASK ', '') + 'STAR<b>SCOPE</b>' + T('', 'に質問') + '</span></div>';
    var listening = S.status === 'listen' || S.status === 'wait';
    h += '<div class="ctl"><button type="button" class="bt" data-f="1" data-k="mic">' + MIC + '<span>' + esc(listening ? T('Stop', '停止') : S.heard ? T('Ask again', 'もう一度質問') : T('Ask', '質問')) + '</span></button>';
    h += S.typing ? '<form class="qf" data-k="qf" action="#"><input type="text" data-f="1" data-k="in" enterkeyhint="search" autocomplete="off" placeholder="' + esc(T('Type or use the keyboard mic', '入力またはキーボードのマイク')) + '" value="' + esc(S.heard) + '"></form><button type="button" class="bt" data-f="1" data-k="go">' + esc(T('Search', '検索')) + '</button>'
      : '<button type="button" class="bt" data-f="1" data-k="type">' + esc(T('Type instead', '入力する')) + '</button>';
    var stt = statusText(); h += '<span class="st' + (listening || S.status === 'think' ? ' on' : '') + (S.msg ? ' er' : '') + '">' + esc(stt) + '</span>';
    h += '</div>';
    if (listening || S.live) h += '<div class="hq">' + (S.live ? '“' + esc(S.live) + '…”' : '&nbsp;') + '</div>';
    else if (S.heard) h += '<div class="hq">“' + esc(S.heard) + '”</div>';
    if (r) {
      h += '<div class="say">' + esc(r.say || '') + '</div>';
      if (r.sub) h += '<div class="sub">' + esc(r.sub) + '</div>';
      if (r.rows && r.rows.length) h += '<div class="rows">' + r.rows.map(function(x, i) {
        var rank = r.rows.length > 1 ? '<span class="rk">' + (i + 1) + '</span>' : '';
        return (x.href ? '<a class="rw" data-f="1" data-k="r' + i + '" href="' + esc(x.href) + '">' : '<a class="rw" style="opacity:.75">') + rank + '<span class="rn"><div>' + esc(x.name) + '</div>' + (x.detail ? '<div class="rd">' + esc(x.detail) + '</div>' : '') + '</span>' + (x.n !== '' ? '<span class="rc">' + esc(x.n) + ' ' + esc(x.unit) + '</span>' : '') + '</a>';
      }).join('') + '</div>';
      if (r.cards && r.cards.length) {
        var C = window.__tvStarCard;
        h += '<div class="gr">' + r.cards.slice(0, 8).map(function(x, i) {
          var v = x.v;
          return '<a class="c" data-f="1" data-k="c' + i + '" href="/contents/' + esc(x.id) + '"><div class="im' + (C ? C.enCls(v) : '') + '"' + (v.th ? ' style="background-image:url(\'' + esc(v.th) + '\')"' : '') + '>' + (C ? C.en(v) : '') + '</div><div class="tvsc-host">' + (C ? C.html(v) : esc(v.e)) + '</div></a>';
        }).join('') + '</div>';
      }
      if (r.all) h += '<div class="ctl"><a class="bt" data-f="1" data-k="all" href="' + esc(r.all) + '">' + esc(T('See all with filters', 'フィルター付きですべて見る') + ((r.cards && r.cards.length) ? ' (' + r.cards.length + ')' : '')) + ' ▸</a></div>';
    }
    if (!r || r.examples) h += '<div class="ex">' + EXAMPLES.map(function(x, i) { return '<button type="button" class="bt" data-f="1" data-k="x' + i + '">' + esc(x) + '</button>'; }).join('') + '</div>';
    h += '<div class="dbg" tabindex="0" data-f="1" data-k="dbg"><b>DEBUG</b>' + (S.vlog.length || S.dbg.length ? S.vlog.concat(S.dbg).map(function(l) { return '<div' + (l.er ? ' class="er"' : '') + '><span>' + esc(l.k) + ':</span> ' + esc(l.v) + '</div>'; }).join('') : '') + (S.vlog.length || S.dbg.length ? '' : (S.dbg.length ? S.dbg.map(function(l) { return '<div' + (l.er ? ' class="er"' : '') + '><span>' + esc(l.k) + ':</span> ' + esc(l.v) + '</div>'; }).join('') : '<div><span>' + esc(T('Nothing asked yet', 'まだ質問はありません')) + '</span></div>')) + '</div>';
    root.innerHTML = h;
    // The keyboard's Search key reaches the page in different ways on different TVs (submit, an Enter key, or only the
    // box changing when the keyboard closes): each one asks, once per question.
    var qf = root.querySelector('form.qf'), inp = qf && qf.querySelector('input');
    if (qf) qf.addEventListener('submit', function(e) { e.preventDefault(); typed('submit'); });
    if (inp) {
      ['keydown', 'keyup', 'keypress'].forEach(function(t) { inp.addEventListener(t, function(e) { if (e.keyCode === 13 || e.keyCode === 66 || e.key === 'Enter') { e.preventDefault(); typed(t); } }); });
      inp.addEventListener('change', function() { typed('change'); });
      inp.addEventListener('input', function() { S.heard = inp.value; });
    }
    var f = focusKey && root.querySelector('[data-k="' + focusKey + '"]');
    if (!f) f = root.querySelector(r && (r.rows || r.cards) ? '[data-k="r0"],[data-k="c0"]' : '[data-k="mic"]') || root.querySelector('[data-f]');
    if (f) try { f.focus({ preventScroll: true }); } catch (e) { f.focus(); }
  }
  function dbg(k, v, er) { S.dbg.push({ k: k, v: v, er: !!er }); }
  function vlog(k, v, er) { S.vlog.push({ k: k, v: v, er: !!er }); if (S.vlog.length > 14) S.vlog.shift(); }
  var lastTyped = '', lastTypedAt = 0;
  function typed(how) {
    var inp = root && root.querySelector('form.qf input'), v = inp ? inp.value.trim() : '';
    if (!v) return;
    if (v === lastTyped && Date.now() - lastTypedAt < 3000) return;   // the same question from submit and Enter both
    lastTyped = v; lastTypedAt = Date.now();
    S.vlog = []; vlog('typed', how);
    S.typing = false; run(v, 'typed');
  }

  // ---- asking
  var asking = 0;
  // Gemini's query for each question, kept on this TV (the newest 100), so asking again needs no call.
  var CKEY = 'tvAskCacheV1';
  function cacheGet(text) { try { var c = JSON.parse(localStorage.getItem(CKEY) || '{}'); return c[norm(text)] || null; } catch (e) { return null; } }
  function cachePut(text, r) {
    try {
      var c = JSON.parse(localStorage.getItem(CKEY) || '{}'), k = norm(text);
      c[k] = { query: r.query, vids: r.vids || null, model: r.model || '', t: Date.now() };
      var ks = Object.keys(c).sort(function(a, b) { return (c[b].t || 0) - (c[a].t || 0); });
      ks.slice(100).forEach(function(x) { delete c[x]; });
      localStorage.setItem(CKEY, JSON.stringify(c));
    } catch (e) {}
  }
  var vT0 = 0;
  function listen() {
    S.status = 'wait'; S.live = ''; S.msg = ''; S.typing = false; S.vlog = []; S.dbg = []; vT0 = Date.now();
    vlog('voice', 'start');
    draw('mic');
    try { H.askVoice(ja ? 'ja' : 'en'); } catch (e) { voiceFailed(String(e && e.message || e)); }
  }
  function stopListening() {
    try { H.askVoiceStop && H.askVoiceStop(); } catch (e) {}
    vlog('voice', 'stopped by Stop');
    if (S.live) { var t = S.live; S.live = ''; run(t, 'voice (stopped)'); return; }
    S.status = 'idle'; draw('mic');
  }
  // Voice didn't work: open the box with the keyboard, whose own mic types the question in, and say why.
  function voiceFailed(why) {
    vlog('voice failed', why, true);
    S.status = 'idle'; S.live = ''; S.typing = true;
    S.msg = why === 'no speech heard' || why === 'no match' ? T('Didn\'t catch that. Press Ask to try again, or use the keyboard mic.', '聞き取れませんでした。もう一度「質問」を押すか、キーボードのマイクをお使いください。')
      : T('Voice isn\'t working here (' + why + '). Use the keyboard mic or type.', '音声入力が使えません（' + why + '）。キーボードのマイクか入力をお使いください。');
    draw(why === 'no speech heard' || why === 'no match' ? 'mic' : 'in');
  }
  function liveLine() { var el = root && root.querySelector('.hq'); if (el) el.textContent = S.live ? '“' + S.live + '…”' : '\u00a0'; }
  window.__tvAskVoice = function(ev, detail) {
    var ms = vT0 ? ' · ' + (Date.now() - vT0) + ' ms' : '';
    if (ev === 'partial') { S.live = detail; liveLine(); return; }
    vlog('voice ' + ev, (detail || '') + ms);
    if (ev === 'perm') { S.msg = T('Allow the microphone on the TV\'s prompt', 'テレビの画面でマイクを許可してください'); draw('mic'); return; }
    if (ev === 'ready') { S.status = 'listen'; S.msg = ''; draw('mic'); return; }
    if (ev === 'end') { var st = root && root.querySelector('.st'); if (st) st.textContent = T('Got it…', '確認中…'); }
  };
  window.__tvAskHeard = function(text, err) {
    var ms = vT0 ? ' · ' + (Date.now() - vT0) + ' ms' : '';
    if (text) { vlog('voice heard', text + ms); S.live = ''; S.msg = ''; run(text, 'voice'); return; }
    if (S.status !== 'wait' && S.status !== 'listen') { vlog('voice', (err || 'ended') + ms); return; }
    voiceFailed((err || 'nothing heard'));
  };
  function run(text, how) {
    var my = ++asking, t0 = Date.now();
    S.heard = text; S.res = null; S.status = 'think'; S.dbg = []; S.msg = ''; S.live = '';
    dbg('heard (' + how + ')', text);
    try { history.replaceState(null, '', '/mypage?tvask=1&q=' + encodeURIComponent(text)); } catch (e) {}
    draw('mic');
    // 3.2.3: the phrase reader goes first. When it understands the question and every name in it, the answer is
    // worked out here at once, with no call at all (a place still asks the sheet for its venues, without Gemini).
    // Otherwise Gemini; its query for a question is kept on this TV, so asking the same thing again is instant.
    var lq = localQuery(text), sure = lq.intent !== 'unknown' && (!lq.a || !!resolve(lq.a)) && (!lq.b || !!resolve(lq.b));
    var placeQ = lq.intent === 'shows_place' || lq.intent === 'matches_place', cached = cacheGet(text), timer = 0;
    function finish(r, why) {
      if (my !== asking) return;
      my = -1; clearTimeout(timer);
      var q = r && r.ok && r.query ? r.query : null, from;
      if (r && r.tried && r.tried.length) dbg('models tried', r.tried.join(' · '));
      if (r && r.local) { q = r.query; from = r.local; }
      else if (q && sure) from = 'phrase reader on this TV, venues from the sheet' + (r.ms ? ' · script ' + r.ms + ' ms' : '');
      else if (q) { from = 'Gemini ' + (r.model || '') + (r.ms ? ' · script ' + r.ms + ' ms' : ''); cachePut(text, r); }
      else { q = lq; from = 'phrase reader on this TV (' + (why || (r && r.error) || 'no query') + ')'; dbg('Gemini', why || (r && r.error) || 'no query', true); }
      dbg('query', JSON.stringify(q));
      dbg('from', from);
      if (r && r.vids) dbg('venues matched', r.vids.length ? r.vids.join(', ') : 'none');
      var I = idx();
      var res = answer(q, r && r.vids);
      (res.notes || []).forEach(function(n) { dbg('name', n); });
      dbg('list', I ? Object.keys(I.map).length + ' videos · ' + I.matches.length + ' matches · ' + Object.keys(I.people).length + ' wrestlers' : 'not loaded', !I);
      dbg('result', (res.rows ? res.rows.length + ' rows' : '0 rows') + ' · ' + (res.cards ? res.cards.length + ' matches' : '0 matches') + (res.all ? ' · all: ' + res.all : ''));
      dbg('time', (Date.now() - t0) + ' ms in all');
      S.res = res; S.status = 'done';
      draw();
    }
    if (cached) { finish({ ok: true, local: 'kept from an earlier Gemini answer on this TV (' + (cached.model || '') + ')', query: cached.query, vids: cached.vids }, ''); return; }
    if (sure && !placeQ) { finish({ ok: true, local: 'phrase reader on this TV (instant, no Gemini)', query: lq }, ''); return; }
    timer = setTimeout(function() { if (my === asking) finish(null, 'no answer from the sheet after 30 s'); }, 30000);
    window.__tvAskReply = function(id, txt) { if (id === 'ask' + my) finish(parse(txt), ''); };
    var body = { action: 'vi_ask', q: text, lang: ja ? 'ja' : 'en' };
    if (sure && placeQ) body.query = lq;
    try { H.askSync('ask' + my, JSON.stringify(body)); } catch (e) { finish(null, String(e && e.message || e)); }
  }

  // ---- keys: arrows move to the nearest item that way; Left with nothing there opens the menu; OK presses
  function focusables() { return root ? Array.prototype.slice.call(root.querySelectorAll('[data-f]')) : []; }
  function nearest(from, dir) {
    var a = from.getBoundingClientRect(), ax = a.left + a.width / 2, ay = a.top + a.height / 2, best = null, bs = Infinity;
    focusables().forEach(function(el) {
      if (el === from) return;
      var b = el.getBoundingClientRect(), bx = b.left + b.width / 2, by = b.top + b.height / 2, dx = bx - ax, dy = by - ay, main, off;
      if (dir === 'l') { if (b.right > a.left + 2) return; main = -dx; off = Math.abs(dy); }
      else if (dir === 'r') { if (b.left < a.right - 2) return; main = dx; off = Math.abs(dy); }
      else if (dir === 'u') { if (b.bottom > a.top + 2) return; main = -dy; off = Math.abs(dx); }
      else { if (b.top < a.bottom - 2) return; main = dy; off = Math.abs(dx); }
      if ((dir === 'l' || dir === 'r') && off > Math.max(a.height, b.height)) return;   // Left and Right stay on the row
      var s = main + off * 2;
      if (s < bs) { bs = s; best = el; }
    });
    return best;
  }
  window.addEventListener('keydown', function(e) {
    if (!root || e.defaultPrevented || document.documentElement.classList.contains('tv-sm-open') || document.getElementById('tv-fp-pop')) return;
    var c = e.keyCode, ae = document.activeElement, dir = { 37: 'l', 38: 'u', 39: 'r', 40: 'd' }[c];
    if (!ae || !root.contains(ae)) { if (dir || c === 13 || c === 23) { e.preventDefault(); var f0 = root.querySelector('[data-f]'); if (f0) f0.focus(); } return; }
    if (ae.tagName === 'INPUT' && (c === 37 || c === 39)) return;   // the cursor in the box
    if (c === 13 || c === 23) {
      if (ae.tagName === 'INPUT') { e.preventDefault(); e.stopImmediatePropagation(); typed('Enter'); return; }
      e.preventDefault(); e.stopImmediatePropagation();
      var k = ae.getAttribute('data-k') || '';
      if (k === 'mic') { if (S.status === 'listen' || S.status === 'wait') stopListening(); else listen(); return; }
      if (k === 'type') { S.typing = true; S.msg = ''; draw('in'); return; }
      if (k === 'go') { typed('Search button'); return; }
      if (k === 'dbg') return;
      if (/^x\d$/.test(k)) { run(EXAMPLES[+k.slice(1)], 'example'); return; }
      if (ae.href) location.href = ae.href;
      return;
    }
    if (!dir) return;
    e.preventDefault(); e.stopImmediatePropagation();
    var n = nearest(ae, dir);
    if (!n && dir === 'l') { if (window.__tvOpenMenu) window.__tvOpenMenu(); return; }
    if (!n && dir === 'u') { root.scrollTop = 0; return; }
    if (!n && dir === 'd') { root.scrollTop += 300; return; }   // the bottom of a long debug block
    if (n) { try { n.focus({ preventScroll: true }); } catch (e2) { n.focus(); } n.scrollIntoView({ block: 'nearest' }); }
  }, true);

  window.__tvAskTest = { answer: answer, localQuery: localQuery, resolve: resolve, idx: idx };   // for checking off the TV

  // ---- start: answer the question in the address again (Back), else listen straight away
  var started = false;
  function start() {
    if (started || !document.body) return;
    started = true;
    if (S.heard) { if (idx()) run(S.heard, 'address'); else { draw(); window.addEventListener('tvscopelist', function once() { window.removeEventListener('tvscopelist', once); run(S.heard, 'address'); }); } }
    else { draw('mic'); setTimeout(listen, 300); }
  }
  if (document.body) start(); else document.addEventListener('DOMContentLoaded', start);
})();
