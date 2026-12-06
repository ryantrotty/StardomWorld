(function(){
  // StarScope in numbers on the home page (3.2.5): a row of five tiles at the very bottom, the same as an era page's
  // stats row but for everything logged: shows, matches, title matches, title changes and wrestlers. Worked out from
  // the StarScope list this TV already keeps and the title histories; nothing is asked of the site. The row is a
  // .tv-grid-row of .tv-card tiles, so the home page's own Up / Down / Left / Right moves through it.
  if (window.__tvHomeStats) return;
  var p = location.pathname;
  if (!(p === '/' || p === '/index.html' || p === '')) return;
  var H = window.AndroidHost;
  if (!H || !H.scopeOn || !H.scopeOn()) return;
  window.__tvHomeStats = true;
  var ja = document.cookie.indexOf('googtrans=/ja/ja') !== -1;
  function T(en, jp) { return ja ? jp : en; }
  function parse(t) { try { return JSON.parse(t); } catch (e) { return null; } }
  function esc(t) { return String(t == null ? '' : t).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;'); }
  // Stardom's own belts, as the era pages count title changes.
  var BELTS = ['world', 'wonder', 'goddess', 'artist', 'highspeed', 'future', 'newblood'];
  var NUM = null;
  function numbers() {
    if (NUM) return NUM;
    // 3.4.0: the counts from the kept summaries (assets/scopestore.js), without the whole list, when they belong to it
    var SX = null; try { SX = window.__tvScopeX ? window.__tvScopeX() : null; } catch (e) { SX = null; }
    if (SX && SX.stats) return (NUM = rows(SX.stats.sh, SX.stats.m, SX.stats.ti, SX.stats.ppl));
    var map = null;
    try { map = window.__tvScopeMap ? window.__tvScopeMap() : null; } catch (e) { map = null; }
    if (!map) return null;
    var sh = {}, m = {}, ti = {}, ppl = {};
    Object.keys(map).forEach(function(id) {
      var v = map[id], X = v && v.x;
      if (!X || X.k === 'segment') return;
      var k = X.m || id;
      m[k] = 1;
      if ((X.tv && X.tv.length) || (X.ti && X.ti.length)) ti[k] = 1;
      var sid = String(v.ss && v.vs ? v.vs : (v.sid || ''));
      if (sid && !/^(collection|extra)$/.test(String(v.sr || ''))) sh[sid] = 1;
      (v.p || []).forEach(function(sd) { sd.forEach(function(pp) { if (pp && pp[0] && pp[0][0]) ppl[pp[0][0]] = 1; }); });
    });
    NUM = rows(Object.keys(sh).length, Object.keys(m).length, Object.keys(ti).length, Object.keys(ppl).length);
    return NUM;
  }
  function rows(nsh, nm, nti, nppl) {
    var ch = 0;
    BELTS.forEach(function(b) { var L = parse(H.lineageJson ? H.lineageJson(b) : ''); ch += ((L && L.reigns) || []).length; });
    return [
      [nsh, T('Shows', '大会'), '/mypage?tvscope=shows&sh=1&all=1'],
      [nm, T('Matches', '試合'), ''],
      [nti, T('Title matches', 'タイトルマッチ'), '/mypage?tvscope=ti&a=*any&n=' + encodeURIComponent(T('All championship matches', 'すべての王座戦'))],
      [ch, T('Title changes', '王座移動'), ''],
      [nppl, T('Wrestlers', '選手'), '']
    ];
  }
  function fmt(n) { return Number(n).toLocaleString('en-US'); }
  function rowHtml(N) {
    return '<div class="tv-grid-row tv-hst-row" style="display:grid;grid-template-columns:repeat(5,minmax(0,1fr));gap:24px;padding:12px 10px;margin:0 -10px;">' +
      N.map(function(a) {
        var inner = '<b style="display:block;font-size:26px;font-weight:900;color:#FFFFFF;line-height:1.05;">' + fmt(a[0]) + '</b><span style="display:block;margin-top:3px;font-size:12px;font-weight:800;letter-spacing:.1em;color:#F4C242;text-transform:uppercase;">' + esc(a[1]) + '</span>';
        var st = 'display:block;background:#121922;border:2px solid #2A323C;border-radius:12px;padding:10px 14px;text-decoration:none;font-family:Arial,Helvetica,sans-serif;';
        return a[2] ? '<a class="tv-card tv-hst" tabindex="0" href="' + esc(a[2]) + '" style="' + st + '">' + inner + '</a>'
          : '<div class="tv-card tv-hst" tabindex="0" style="' + st + '">' + inner + '</div>';
      }).join('') + '</div>';
  }
  // At the end of the home rows, below Watch Later. Rows the page adds later go in above it (they're inserted after
  // the row before them), so it stays last.
  function place() {
    var grid = document.getElementById('tv-test-grid');
    var first = grid && grid.querySelector('.tv-grid-row:not(#tv-live-row):not(.tv-hst-row)');
    if (!first || !first.parentElement || !first.parentElement.parentNode) return false;
    var host = first.parentElement.parentNode, el = document.getElementById('tv-home-stats');
    if (el && el.parentNode === host && !el.nextElementSibling) return true;
    var N = numbers();
    if (!N) return false;
    if (!el) {
      el = document.createElement('div');
      el.id = 'tv-home-stats';
      el.className = 'notranslate';
      el.setAttribute('translate', 'no');
      el.style.cssText = 'margin-bottom:35px;';
      el.innerHTML = rowHtml(N);
    }
    if (el.contains(document.activeElement)) return true;
    host.appendChild(el);
    return true;
  }
  var tries = 0;
  (function tick() {
    tries++;
    if (window.__tvRest && window.__tvRest()) { setTimeout(tick, 1500); return; }
    place();
    if (tries < 40) setTimeout(tick, tries < 10 ? 500 : 1500);   // the rows arrive over the first few seconds
  })();
  window.addEventListener('tvscopelist', function() { NUM = null; var el = document.getElementById('tv-home-stats'); if (el && !el.contains(document.activeElement)) { el.parentNode.removeChild(el); place(); } });
})();
