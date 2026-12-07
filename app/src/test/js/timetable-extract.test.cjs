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
