const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { join } = require('node:path');
const { test } = require('node:test');
const { runInNewContext } = require('node:vm');

const kotlin = readFileSync(join(__dirname, '../../main/java/cn/edu/qau/timetable/data/qz/QzJs.kt'), 'utf8');
const extractor = kotlin.match(/val EXTRACT_FN: String = """([\s\S]*?)"""/)[1];
const separator = '\u0001';
const divider = '---------------------';

function text(value) {
  return { nodeType: 3, nodeValue: value, textContent: value };
}

function element(tagName, childNodes, { title = null, display = 'block' } = {}) {
  const children = childNodes.filter((child) => child.nodeType === 1);
  return {
    nodeType: 1,
    tagName,
    childNodes,
    children,
    display,
    textContent: childNodes.map((child) => child.textContent).join(''),
    getAttribute(name) { return name === 'title' ? title : null; },
    getElementsByTagName() {
      return children.flatMap((child) => [child, ...child.getElementsByTagName('*')]);
    },
  };
}

function extractCell(displayBrief) {
  const tag = (title, value) => element('FONT', [text(value)], { title });
  const br = element('BR', []);
  const brief = element('DIV', [
    text('有机化学'), br, tag('周次(节次)', '13-15(周)'), text('(必修)'), br,
    tag('教室', '城阳A505'), br, text(divider), br,
    text('科学史'), br, tag('周次(节次)', '16(周)'), text('(必修)'), br,
    tag('教室', '城阳A107'),
  ], { display: displayBrief ? 'block' : 'none' });
  const detail = element('DIV', [
    text('有机化学'), br, tag('老师', '王老师'), br, tag('周次(节次)', '13-15(周)(必修)'), br,
    tag('教室', '城阳A505'), br, text(divider), br,
    text('科学史'), br, tag('老师', '刘老师'), br, tag('周次(节次)', '16(周)(必修)'), br,
    tag('教室', '城阳A107'),
  ], { display: displayBrief ? 'none' : 'block' });
  const table = {
    rows: [
      { cells: ['节次', '星期一'].map((value) => element('TH', [text(value)])) },
      { cells: [element('TD', [text('第6,7节')]), element('TD', [brief, detail])] },
    ],
  };
  const window = { getComputedStyle: (el) => ({ display: el.display }) };
  runInNewContext(extractor, {
    window,
    document: { getElementsByTagName: () => [table] },
    location: { href: 'https://example.test/timetable' },
  });
  const extracted = JSON.parse(window.__qauExtract('kb'));
  assert.equal(extracted.ok, true, extracted.error);
  return extracted.rows[1][1].split('\n');
}

test('imports each course with its own weeks and room when the detailed timetable is visible', () => {
  assert.deepEqual(extractCell(false), [
    '有机化学', '老师' + separator + '王老师', '周次(节次)' + separator + '13-15(周)(必修)',
    '教室' + separator + '城阳A505', divider,
    '科学史', '老师' + separator + '刘老师', '周次(节次)' + separator + '16(周)(必修)',
    '教室' + separator + '城阳A107',
  ]);
});

test('uses the current visible version when the school shows the brief timetable', () => {
  assert.deepEqual(extractCell(true), [
    '有机化学', '周次(节次)' + separator + '13-15(周)', '(必修)',
    '教室' + separator + '城阳A505', divider,
    '科学史', '周次(节次)' + separator + '16(周)', '(必修)', '教室' + separator + '城阳A107',
  ]);
});

test('selects the exam table over a taller filter form table when extracting exams', () => {
  const row = (cells) => ({
    cells: cells.map((value) => element('TD', [text(value)])),
  });
  const filterTable = {
    rows: [
      row(['学年学期', '2026-2027-1']),
      row(['校区', '全部']),
      row(['考试类别', '期末']),
      row(['课程性质', '全部']),
      row(['查询条件', '按学期']),
    ],
  };
  const examTable = {
    rows: [
      { cells: ['序号', '课程名称', '考试时间', '考场', '座位号'].map((v) => element('TH', [text(v)])) },
      row(['1', '高等数学A', '2027-01-05 14:00-16:00', '教1-101', '23']),
    ],
  };
  const window = { getComputedStyle: () => ({ display: 'block' }) };
  runInNewContext(extractor, {
    window,
    document: { getElementsByTagName: () => [filterTable, examTable] },
    location: { href: 'https://example.test/kwgl/kscx_ksxx' },
  });
  const extracted = JSON.parse(window.__qauExtract('exam'));
  assert.equal(extracted.ok, true, extracted.error);
  assert.deepEqual(extracted.headers, ['序号', '课程名称', '考试时间', '考场', '座位号']);
  assert.equal(extracted.rows.length, 2);
  assert.equal(extracted.rows[1][1], '高等数学A');
});

function optionNode(value, text, selected = false) {
  return {
    value,
    text,
    textContent: text,
    selected,
    getAttribute(name) { return name === 'value' ? value : null; },
  };
}

function selectNode(name, options, selectedIndex) {
  return {
    id: name,
    value: options[selectedIndex] ? options[selectedIndex].value : '',
    selectedIndex,
    options,
    getAttribute(attr) { return attr === 'name' ? name : null; },
  };
}

function timetableDoc(termCode, courseName, { password = false } = {}) {
  const courseCell = element('TD', [text(courseName), element('BR', []), text('1-16周'), element('BR', []), text('教1-101')]);
  const table = {
    rows: [
      { cells: ['节次', '星期一'].map((value) => element('TH', [text(value)])) },
      { cells: [element('TD', [text('第1,2节')]), courseCell] },
    ],
  };
  const select = selectNode('xnxq01id', [
    optionNode('2025-2026-1', '2025-2026-1', termCode === '2025-2026-1'),
    optionNode('2024-2025-2', '2024-2025-2', termCode === '2024-2025-2'),
    optionNode('2024-2025-1', '2024-2025学年第一学期', termCode === '2024-2025-1'),
  ], termCode === '2025-2026-1' ? 0 : termCode === '2024-2025-2' ? 1 : 2);
  const inputs = [];
  if (password) {
    inputs.push({ getAttribute: (k) => (k === 'type' ? 'password' : k === 'id' ? 'pd' : null) });
  }
  return {
    getElementsByTagName(tag) {
      if (tag === 'table') return [table];
      if (tag === 'select') return [select];
      if (tag === 'input') return inputs;
      return [];
    },
  };
}

test('discovers timetable terms from the semester dropdown with selected current term', () => {
  const select = selectNode('xnxq01id', [
    optionNode('2025-2026-1', '2025-2026-1', false),
    optionNode('2025-2026-2', '2025-2026-2', true),
    optionNode('2024-2025-2', '2024-2025学年第二学期', false),
  ], 1);
  const window = { getComputedStyle: () => ({ display: 'block' }) };
  const document = { getElementsByTagName: (tag) => (tag === 'select' ? [select] : []) };
  runInNewContext(extractor, { window, document, location: { href: 'http://jwglxt.qau.edu.cn/jsxsd/xskb/xskb_list.do' } });
  const info = JSON.parse(window.__qauTerms());
  assert.equal(info.ok, true);
  assert.equal(info.current, '2025-2026-2');
  assert.equal(info.param, 'xnxq01id');
  assert.deepEqual(info.terms.map((t) => t.name), ['2025-2026-1', '2025-2026-2', '2024-2025-2']);
  assert.equal(info.terms[2].label, '2024-2025学年第二学期');
});

function makeResponse(body, url) {
  const buf = new TextEncoder().encode(body).buffer;
  return {
    ok: true,
    url,
    headers: { get: () => 'text/html; charset=utf-8' },
    arrayBuffer: async () => buf,
  };
}

test('fetches a specific term, strips zc, keeps termName and parses detached doc line breaks', async () => {
  const requestedDoc = timetableDoc('2024-2025-2', '有机化学');
  const calls = [];
  const sandbox = {
    window: { getComputedStyle: () => ({ display: 'block' }) },
    document: { getElementsByTagName: () => [] },
    location: { href: 'http://jwglxt.qau.edu.cn/jsxsd/xskb/xskb_list.do?zc=10&Ves632DSdyV=NEW_XSD_PYGL' },
    URL,
    URLSearchParams,
    TextDecoder,
    TextEncoder,
    Uint8Array,
    DOMParser: class {
      parseFromString() { return requestedDoc; }
    },
    fetch: async (url) => {
      calls.push(String(url));
      return makeResponse('<html></html>', String(url));
    },
  };
  runInNewContext(extractor, sandbox);
  const raw = await sandbox.window.__qauFetchTerm({
    name: '2024-2025-2',
    value: '2024-2025-2',
    param: 'xnxq01id',
    action: 'http://jwglxt.qau.edu.cn/jsxsd/xskb/xskb_list.do',
    method: 'GET',
    pageUrl: sandbox.location.href,
  });
  const result = JSON.parse(raw);
  assert.equal(result.ok, true, result.error);
  assert.equal(result.termName, '2024-2025-2');
  assert.equal(calls.length, 1);
  const calledUrl = new URL(calls[0]);
  assert.equal(calledUrl.searchParams.get('xnxq01id'), '2024-2025-2');
  assert.equal(calledUrl.searchParams.has('zc'), false);
  assert.equal(calledUrl.searchParams.get('Ves632DSdyV'), 'NEW_XSD_PYGL');
  assert.ok(result.rows.some((row) => row[1].includes('有机化学\n1-16周\n教1-101')), JSON.stringify(result.rows));
});

test('rejects response belonging to a different term and detects expired login', async () => {
  const wrongDoc = timetableDoc('2025-2026-1', '高等数学');
  const loginDoc = timetableDoc('2025-2026-1', '', { password: true });
  const sandbox = {
    window: { getComputedStyle: () => ({ display: 'block' }) },
    document: { getElementsByTagName: () => [] },
    location: { href: 'http://jwglxt.qau.edu.cn/jsxsd/xskb/xskb_list.do' },
    URL,
    URLSearchParams,
    TextDecoder,
    TextEncoder,
    Uint8Array,
    DOMParser: class {
      parseFromString(html) { return html.includes('LOGIN_PAGE') ? loginDoc : wrongDoc; }
    },
    fetch: async (url) => makeResponse(String(url).includes('login') ? 'LOGIN_PAGE' : '<html></html>', String(url)),
  };
  runInNewContext(extractor, sandbox);
  const mismatch = JSON.parse(await sandbox.window.__qauFetchTerm({
    name: '2024-2025-2', value: '2024-2025-2', pageUrl: sandbox.location.href,
  }));
  assert.equal(mismatch.ok, false);
  assert.ok(mismatch.error.includes('2025-2026-1'), mismatch.error);

  const sandboxLogin = {
    ...sandbox,
    window: { getComputedStyle: () => ({ display: 'block' }) },
    DOMParser: class { parseFromString() { return loginDoc; } },
  };
  runInNewContext(extractor, sandboxLogin);
  const expired = JSON.parse(await sandboxLogin.window.__qauFetchTerm({
    name: '2024-2025-2', value: '2024-2025-2', pageUrl: sandboxLogin.location.href,
  }));
  assert.equal(expired.ok, false);
  assert.equal(expired.code, 'LOGIN');
});
