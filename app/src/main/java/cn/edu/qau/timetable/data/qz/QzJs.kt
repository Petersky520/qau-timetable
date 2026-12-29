package cn.edu.qau.timetable.data.qz

/**
 * 注入到 WebView 的 JS。
 *
 * 注意：这里刻意不用 jQuery / 模板字符串 / `$`，因为在 Kotlin 原始字符串里
 * `$` 会触发插值。`\u0001` 保持字面量，交给 JS 自己转义 —— 这正是我们想要的
 * 语义分隔符（见 [QzTableParser.TITLE_SEP]）。
 */
object QzJs {

    /** 定义 window.__qauExtract(kind)、__qauTerms() 与 __qauFetchTerm(spec)。 */
    val EXTRACT_FN: String = """
(function () {
  if (window.__qauExtract && window.__qauFetchTerm) { return; }

  function norm(s) {
    return (s || '').replace(/\u00a0/g, ' ').replace(/[ \t\u3000]+/g, ' ').trim();
  }

  function hasTitle(node) {
    if (!node.getElementsByTagName) { return false; }
    var els = node.getElementsByTagName('*');
    for (var i = 0; i < els.length; i++) {
      var t = els[i].getAttribute && els[i].getAttribute('title');
      if (t) { return true; }
    }
    return false;
  }

  function isHidden(n) {
    try {
      if (n.style && n.style.display === 'none') { return true; }
      var st = window.getComputedStyle(n);
      return !!(st && st.display === 'none');
    } catch (e) { return false; }
  }

  // DOMParser 解析出的文档没有渲染盒，innerText 会退化成 textContent（丢掉 <br> 换行）。
  // 这里显式把 <br> 与块级标签边界转成换行。
  function detachedText(node, timetable) {
    var parts = [];
    function walk(n) {
      for (var i = 0; i < n.childNodes.length; i++) {
        var c = n.childNodes[i];
        if (c.nodeType === 3) { parts.push(c.nodeValue || ''); continue; }
        if (c.nodeType !== 1) { continue; }
        if (timetable && isHidden(c)) { continue; }
        var tag = c.tagName ? c.tagName.toLowerCase() : '';
        if (tag === 'br') { parts.push('\n'); continue; }
        var block = (tag === 'div' || tag === 'p' || tag === 'li' || tag === 'tr');
        if (block && parts.length && parts[parts.length - 1] !== '\n') { parts.push('\n'); }
        walk(c);
        if (block && parts.length && parts[parts.length - 1] !== '\n') { parts.push('\n'); }
      }
    }
    walk(node);
    return parts.join('');
  }

  // 把单元格内容拆成若干「行」；带 title 的元素编码成 title + \u0001 + text
  function cellText(td, timetable) {
    if (!hasTitle(td)) {
      var useInner = (typeof td.innerText === 'string') && (!td.ownerDocument || td.ownerDocument === document);
      var raw = useInner
        ? ((td.innerText !== undefined && td.innerText !== null) ? td.innerText : (td.textContent || ''))
        : detachedText(td, timetable);
      var lines = raw.replace(/\r/g, '\n').split('\n');
      var out = [];
      for (var i = 0; i < lines.length; i++) {
        var t = norm(lines[i]);
        if (t) { out.push(t); }
      }
      return out.join('\n');
    }

    var acc = [];
    function walk(node) {
      for (var i = 0; i < node.childNodes.length; i++) {
        var n = node.childNodes[i];
        if (n.nodeType === 3) {
          var t = norm(n.nodeValue);
          if (t) { acc.push(t); }
        } else if (n.nodeType === 1) {
          var tag = n.tagName ? n.tagName.toLowerCase() : '';
          if (tag === 'br') { continue; }
          // 青农同一格的简版和详版会同时留在 DOM，网页只显示其中一份。
          // 直接遍历隐藏版会把两份内容拼接，导致第二门课串到第一门课的周次。
          if (timetable && isHidden(n)) { continue; }
          var title = n.getAttribute ? n.getAttribute('title') : null;
          var txt = norm(n.innerText !== undefined && n.innerText !== null && (!n.ownerDocument || n.ownerDocument === document)
            ? n.innerText : (n.textContent || ''));
          if (!txt && n.children && n.children.length) { walk(n); continue; }
          if (title && txt) {
            acc.push(title + '\u0001' + txt);
          } else if (n.children && n.children.length) {
            walk(n);
          } else if (txt) {
            acc.push(txt);
          }
        }
      }
    }
    walk(td);

    var res = [];
    for (var i = 0; i < acc.length; i++) {
      if (acc[i] !== res[res.length - 1]) { res.push(acc[i]); }
    }
    return res.join('\n');
  }

  // 把 <table> 摊平成等长二维数组。
  //   rows  —— rowspan/colspan 用复制填充，保证每个位置都有文本；
  //   spans —— 只在锚点记录 rowspan（这一格纵向占几行），其余为 0。
  // "一门课占几小节"必须以 spans 为准，不能靠"相邻文本相同就合并"：
  // 强智如果在跨节的每一格里都写了节次（第1节 / 第2节），文本就不同，
  // 靠文本合并会把一门两节的课裂成两个单节。
  function flatten(table, timetable) {
    var grid = [];
    var spanGrid = [];
    var trs = table.rows;
    for (var r = 0; r < trs.length; r++) {
      if (!grid[r]) { grid[r] = []; }
      if (!spanGrid[r]) { spanGrid[r] = []; }
      var c = 0;
      var cells = trs[r].cells;
      for (var k = 0; k < cells.length; k++) {
        var cell = cells[k];
        while (grid[r][c] !== undefined) { c++; }
        var rs = cell.rowSpan || 1;
        var cs = cell.colSpan || 1;
        var text = cellText(cell, timetable);
        for (var i = 0; i < rs; i++) {
          var rr = r + i;
          if (!grid[rr]) { grid[rr] = []; }
          if (!spanGrid[rr]) { spanGrid[rr] = []; }
          for (var j = 0; j < cs; j++) {
            grid[rr][c + j] = text;
            spanGrid[rr][c + j] = (i === 0 && j === 0) ? rs : 0;
          }
        }
        c += cs;
      }
    }
    var width = 0;
    for (var r2 = 0; r2 < grid.length; r2++) {
      if (grid[r2] && grid[r2].length > width) { width = grid[r2].length; }
    }
    var rows = [];
    var spans = [];
    for (var r3 = 0; r3 < grid.length; r3++) {
      var row = [];
      var spanRow = [];
      var g = grid[r3] || [];
      var sg = spanGrid[r3] || [];
      for (var c2 = 0; c2 < width; c2++) {
        row.push(g[c2] === undefined ? '' : String(g[c2]));
        spanRow.push(sg[c2] === undefined ? 0 : sg[c2]);
      }
      rows.push(row);
      spans.push(spanRow);
    }
    return { rows: rows, spans: spans };
  }

  function dayScore(rows) {
    var keys = ['星期一','星期二','星期三','星期四','星期五','星期六','星期日','周一','周二','周三','周四','周五','周六','周日'];
    var n = 0;
    for (var r = 0; r < rows.length && r < 6; r++) {
      for (var c = 0; c < rows[r].length; c++) {
        for (var k = 0; k < keys.length; k++) {
          if (String(rows[r][c]).indexOf(keys[k]) >= 0) { n++; }
        }
      }
    }
    return n;
  }

  function examScore(rows) {
    var keys = ['课程名称','课程名','考试时间','考试日期','考场','座位','准考证'];
    var n = 0;
    for (var r = 0; r < rows.length && r < 2; r++) {
      for (var c = 0; c < rows[r].length; c++) {
        for (var k = 0; k < keys.length; k++) {
          if (String(rows[r][c]).indexOf(keys[k]) >= 0) { n++; }
        }
      }
    }
    return n;
  }

  function extractFromDoc(doc, kind) {
    var tables = doc.getElementsByTagName('table');
    if (!tables.length) {
      return { ok: false, error: '页面上没有找到任何表格' };
    }
    var timetable = kind === 'kb';
    var exam = kind === 'exam';
    var best = null, bestData = null, bestScore = -1;
    for (var i = 0; i < tables.length; i++) {
      var data = flatten(tables[i], timetable);
      var rows = data.rows;
      if (rows.length < 2) { continue; }
      var score = rows.length;
      if (timetable) { score = dayScore(rows) * 1000 + rows.length; }
      else if (exam) { score = examScore(rows) * 1000 + rows.length; }
      if (score > bestScore) { bestScore = score; best = tables[i]; bestData = data; }
    }
    if (!bestData) {
      return { ok: false, error: '表格太小，无法解析' };
    }
    var headers = bestData.rows.length ? bestData.rows[0] : [];
    return {
      ok: true,
      kind: kind,
      url: location.href,
      headers: headers,
      rows: bestData.rows,
      rowspans: bestData.spans
    };
  }

  window.__qauExtract = function (kind) {
    try {
      return JSON.stringify(extractFromDoc(document, kind));
    } catch (e) {
      return JSON.stringify({ ok: false, error: String(e) });
    }
  };

  // ------------------------------------------------------------ 多学期课表

  function normTerm(s) {
    if (!s) { return null; }
    var t = String(s);
    var m = t.match(/(\d{4})\s*[-\u2013\u2014\uFF0D]\s*(\d{4})\s*[-\u2013\u2014\uFF0D]\s*([1-3])(?!\d)/);
    if (m) { return m[1] + '-' + m[2] + '-' + m[3]; }
    m = t.match(/(\d{4})\s*[-\u2013\u2014\uFF0D]\s*(\d{4})\s*\u5B66\u5E74?\s*\u7B2C?\s*([\u4E00\u4E8C\u4E24\u4E09]|[123])\s*\u5B66\u671F/);
    if (m) {
      var v = m[3];
      var idx = (v === '\u4E00' || v === '1') ? '1' : ((v === '\u4E8C' || v === '\u4E24' || v === '2') ? '2' : '3');
      return m[1] + '-' + m[2] + '-' + idx;
    }
    return null;
  }

  function optLabel(opt) {
    return opt.text || opt.textContent || opt.innerText || '';
  }

  function termOptionsOf(select) {
    var opts = select.options || [];
    var out = [];
    for (var i = 0; i < opts.length; i++) {
      var o = opts[i];
      var label = optLabel(o);
      var val = (o.getAttribute && o.getAttribute('value') !== null) ? o.getAttribute('value') : (o.value || '');
      var name = normTerm(val) || normTerm(label);
      if (name) { out.push({ name: name, value: String(val || name), label: norm(label) || name, selected: !!o.selected, index: i }); }
    }
    return out;
  }

  function findTermSelect(doc) {
    var selects = doc.getElementsByTagName('select');
    var best = null, bestCount = 0;
    for (var i = 0; i < selects.length; i++) {
      var s = selects[i];
      var items = termOptionsOf(s);
      var attr = String((s.getAttribute && (s.getAttribute('name') || '')) + ' ' + (s.id || '')).toLowerCase();
      if (items.length > bestCount || (best === null && items.length > 0 && attr.indexOf('xnxq') >= 0)) {
        best = s;
        bestCount = items.length;
      }
    }
    return best;
  }

  function selectedTermInDoc(doc) {
    var s = findTermSelect(doc);
    if (s) {
      var items = termOptionsOf(s);
      for (var i = 0; i < items.length; i++) {
        if (items[i].selected) { return items[i].name; }
      }
      var byVal = normTerm(s.value);
      if (byVal) { return byVal; }
      if (items.length && typeof s.selectedIndex === 'number' && s.selectedIndex >= 0) {
        for (var j = 0; j < items.length; j++) {
          if (items[j].index === s.selectedIndex) { return items[j].name; }
        }
      }
    }
    try {
      var u = new URL(location.href);
      var fromUrl = normTerm(u.searchParams.get('xnxq01id') || '');
      if (fromUrl) { return fromUrl; }
    } catch (e) {}
    return null;
  }

  function isLoginDoc(doc, urlStr) {
    var u = String(urlStr || '').toLowerCase();
    if (u.indexOf('logon') >= 0 || u.indexOf('/login') >= 0 || u.indexOf('logindo') >= 0) { return true; }
    var inputs = doc.getElementsByTagName('input');
    for (var i = 0; i < inputs.length; i++) {
      var t = String((inputs[i].getAttribute && inputs[i].getAttribute('type')) || '').toLowerCase();
      var id = String((inputs[i].getAttribute && inputs[i].getAttribute('id')) || '').toLowerCase();
      if (t === 'password' || id === 'pd') { return true; }
    }
    return false;
  }

  window.__qauTerms = function () {
    try {
      if (document.querySelector && document.querySelector('input[type="password"], #pd')) {
        return JSON.stringify({ ok: false, code: 'LOGIN', error: '请先登录教务系统' });
      }
    } catch (e) {}
    try {
      var select = findTermSelect(document);
      var current = selectedTermInDoc(document);
      if (select) {
        var items = termOptionsOf(select);
        var terms = [];
        var seen = {};
        for (var i = 0; i < items.length; i++) {
          if (seen[items[i].name]) { continue; }
          seen[items[i].name] = true;
          if (items[i].selected) { current = items[i].name; }
          terms.push({ name: items[i].name, value: items[i].value, label: items[i].label });
        }
        var param = (select.getAttribute && select.getAttribute('name')) || select.id || 'xnxq01id';
        var form = select.form || null;
        if (!form) {
          var p = select.parentNode, depth = 0;
          while (p && depth < 12) {
            if (p.tagName && String(p.tagName).toUpperCase() === 'FORM') { form = p; break; }
            p = p.parentNode; depth++;
          }
        }
        var action = location.href;
        var method = 'GET';
        var extra = {};
        if (form) {
          var act = (form.getAttribute && form.getAttribute('action')) || location.href;
          try { action = new URL(act, location.href).href; } catch (e1) { action = act; }
          method = String((form.getAttribute && form.getAttribute('method')) || 'GET').toUpperCase();
          var inputs = form.getElementsByTagName ? form.getElementsByTagName('input') : [];
          for (var k = 0; k < inputs.length; k++) {
            var inp = inputs[k];
            var type = String((inp.getAttribute && inp.getAttribute('type')) || '').toLowerCase();
            var name = (inp.getAttribute && inp.getAttribute('name')) || '';
            if (type === 'hidden' && name && name !== param && name !== 'xnxq01id' && name !== 'zc' && name.indexOf('jx0415zbdiv_') !== 0) {
              extra[name] = inp.value || (inp.getAttribute && inp.getAttribute('value')) || '';
            }
          }
        }
        return JSON.stringify({ ok: true, current: current, terms: terms, param: param, action: action, method: method, extra: extra });
      }
      var fallbackTerms = [];
      if (current) { fallbackTerms.push({ name: current, value: current, label: current }); }
      return JSON.stringify({ ok: fallbackTerms.length > 0, current: current, terms: fallbackTerms, param: 'xnxq01id', action: location.href, method: 'GET', extra: {} });
    } catch (e) {
      return JSON.stringify({ ok: false, error: String(e) });
    }
  };

  function decodeHtml(buf, contentType) {
    var charset = '';
    var m = String(contentType || '').match(/charset\s*=\s*["']?([a-zA-Z0-9\-_]+)/i);
    if (m) { charset = m[1].toLowerCase(); }
    if (!charset && buf && buf.byteLength) {
      try {
        var headBytes = new Uint8Array(buf.slice(0, Math.min(2048, buf.byteLength)));
        var head = new TextDecoder('iso-8859-1').decode(headBytes);
        var hm = head.match(/charset\s*=\s*["']?([a-zA-Z0-9\-_]+)/i);
        if (hm) { charset = hm[1].toLowerCase(); }
      } catch (e) {}
    }
    if (charset.indexOf('gb') >= 0) {
      try { return new TextDecoder('gb18030').decode(buf); } catch (e2) {}
    }
    var text = new TextDecoder('utf-8').decode(buf);
    if (text.indexOf('\uFFFD') >= 0) {
      try {
        var alt = new TextDecoder('gb18030').decode(buf);
        if (alt.indexOf('\uFFFD') < text.indexOf('\uFFFD')) { return alt; }
      } catch (e3) {}
    }
    return text;
  }

  function canonicalOrName(v, fallback) {
    return /^\d{4}-\d{4}-\d$/.test(String(v)) ? String(v) : fallback;
  }

  window.__qauFetchTerm = async function (req) {
    var spec = (typeof req === 'string') ? JSON.parse(req) : req;
    var name = spec.name;
    var param = spec.param || 'xnxq01id';
    var baseUrl = spec.pageUrl || location.href;
    var extra = spec.extra || {};
    var candidates = [];
    if (spec.value) { candidates.push(String(spec.value)); }
    if (candidates.indexOf(String(name)) < 0) { candidates.push(String(name)); }

    function buildGet(v) {
      var u = new URL(spec.action || baseUrl, baseUrl);
      try {
        var pageParams = new URL(baseUrl, location.href).searchParams;
        var ves = pageParams.get('Ves632DSdyV');
        if (ves && !u.searchParams.get('Ves632DSdyV')) { u.searchParams.set('Ves632DSdyV', ves); }
      } catch (e0) {}
      for (var k in extra) {
        if (Object.prototype.hasOwnProperty.call(extra, k) && !u.searchParams.has(k) && k !== 'zc') {
          u.searchParams.set(k, extra[k]);
        }
      }
      u.searchParams.set(param, v);
      if (param !== 'xnxq01id') {
        u.searchParams.set('xnxq01id', canonicalOrName(v, name));
      }
      // 不传 zc（教学周过滤参数），保证返回整学期课表而不是某一周。
      u.searchParams.delete('zc');
      return u.href;
    }

    function buildPost(v) {
      var u = new URL(spec.action || baseUrl, baseUrl);
      try {
        var pageParams = new URL(baseUrl, location.href).searchParams;
        var ves = pageParams.get('Ves632DSdyV');
        if (ves && !u.searchParams.get('Ves632DSdyV')) { u.searchParams.set('Ves632DSdyV', ves); }
      } catch (e0) {}
      var body = new URLSearchParams();
      for (var k in extra) {
        if (Object.prototype.hasOwnProperty.call(extra, k) && k !== 'zc' && k !== param && k !== 'xnxq01id') {
          body.set(k, extra[k]);
        }
      }
      body.set(param, v);
      if (param !== 'xnxq01id') {
        body.set('xnxq01id', canonicalOrName(v, name));
      }
      return { url: u.href, body: body.toString() };
    }

    var attempts = [];
    var preferPost = String(spec.method || 'GET').toUpperCase() === 'POST';
    for (var i = 0; i < candidates.length; i++) {
      var v = candidates[i];
      if (preferPost) {
        attempts.push({ type: 'POST', v: v });
        attempts.push({ type: 'GET', v: v });
      } else {
        attempts.push({ type: 'GET', v: v });
        attempts.push({ type: 'POST', v: v });
      }
    }

    var lastError = '抓取失败';
    for (var a = 0; a < attempts.length; a++) {
      var at = attempts[a];
      try {
        var url = at.type === 'GET' ? buildGet(at.v) : buildPost(at.v).url;
        var opts = { method: at.type, credentials: 'include', redirect: 'follow' };
        if (at.type === 'POST') {
          opts.headers = { 'Content-Type': 'application/x-www-form-urlencoded; charset=UTF-8' };
          opts.body = buildPost(at.v).body;
        }
        var resp = await fetch(url, opts);
        if (!resp.ok) { lastError = 'HTTP ' + resp.status; continue; }
        var buf = await resp.arrayBuffer();
        var html = decodeHtml(buf, resp.headers && resp.headers.get ? resp.headers.get('content-type') : '');
        var doc = new DOMParser().parseFromString(html, 'text/html');
        if (isLoginDoc(doc, resp.url || url)) {
          return JSON.stringify({ ok: false, code: 'LOGIN', error: '登录已失效，请先在网页中登录教务系统', termName: name });
        }
        var retTerm = selectedTermInDoc(doc);
        if (retTerm && retTerm !== name) {
          lastError = '教务返回的是 ' + retTerm + ' 而非 ' + name;
          continue;
        }
        if (spec.strictTerm && !retTerm) {
          lastError = '页面无法确认学期归属';
          continue;
        }
        var ex = extractFromDoc(doc, 'kb');
        if (!ex.ok) { lastError = ex.error || '未找到课表表格'; continue; }
        return JSON.stringify({
          ok: true,
          kind: 'kb',
          url: String(resp.url || url),
          termName: name,
          termValue: String(spec.value || at.v),
          headers: ex.headers,
          rows: ex.rows,
          rowspans: ex.rowspans
        });
      } catch (e) {
        lastError = String((e && e.message) ? e.message : e);
      }
    }
    return JSON.stringify({ ok: false, error: lastError, termName: name });
  };
})();
""".trimIndent()

}
