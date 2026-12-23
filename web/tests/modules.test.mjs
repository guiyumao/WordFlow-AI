import test from 'node:test';
import assert from 'node:assert/strict';
import {
  MODULES,
  DEFAULT_LEGACY_TOOL,
  navItems,
  toolEntries,
  legacyMeta,
  toolSwitchItems,
  legacyToolKeys,
  moduleByKey,
} from '../src/modules.mjs';

/**
 * The expectations below are copied verbatim from the pre-registry components
 * (Learner.vue NAV, MeView.vue TOOLS, LegacyToolsView.vue META / TOOL_SWITCH) and from the
 * E2E constants in tests/ui-redesign-p1.e2e.mjs / ui-redesign-p2.e2e.mjs. They are the
 * regression net for "four entry points stay byte-identical".
 */
const EXPECTED_NAV = [
  {view: 'home', label: '首页', icon: 'home'},
  {view: 'scenes', label: '场景', icon: 'scenes'},
  {view: 'vocab', label: '背词', icon: 'vocab'},
  {view: 'speaking', label: '口语', icon: 'speaking'},
  {view: 'me', label: '我的', icon: 'me'},
];

const EXPECTED_TOOLS = [
  {id: 'p16-personal', icon: 'book', title: '句库与笔记', desc: '云端收藏的例句与学习笔记（复用 P16 个人内容）', testid: 'tool-personal'},
  {id: 'records', icon: 'list', title: '学习记录', desc: '场景练习历史与多端同步的单词进度', testid: 'tool-records'},
  {id: 'p11', icon: 'sparkle', title: '智能计划 P11', desc: '今日计划、薄弱项训练、AI 学习教练与学习统计', testid: 'tool-p11'},
  {id: 'p12', icon: 'image', title: '语境媒体 P12', desc: '图片 / 音频 / 视频与语境记忆', testid: 'tool-p12'},
  {id: 'p13', icon: 'chart', title: '考试读写 P13', desc: '考试训练、阅读、写作、错题本、AI 候选题；旧版口语训练入口保留', testid: 'tool-p13'},
  {id: 'p14', icon: 'chart', title: '学习分析 P14', desc: '记忆曲线、报告、成就与学习统计', testid: 'tool-p14'},
];

const EXPECTED_SWITCH = [
  {id: 'p11', label: '智能计划', icon: 'sparkle'},
  {id: 'p12', label: '语境媒体', icon: 'image'},
  {id: 'p13', label: '考试读写', icon: 'chart'},
  {id: 'p14', label: '学习分析', icon: 'chart'},
  {id: 'p16-personal', label: '句库笔记', icon: 'book'},
  {id: 'records', label: '学习记录', icon: 'list'},
];

const EXPECTED_META = {
  p11: {title: '智能计划 P11', eyebrow: 'P11 · SMART PLAN', icon: 'sparkle',
        subtitle: '今日计划、薄弱项专项训练、AI 学习教练与学习统计，按真实记忆状态安排每天学什么。'},
  p12: {title: '语境媒体 P12', eyebrow: 'P12 · CONTEXT MEDIA', icon: 'image',
        subtitle: '图片、音频、视频绑定已审核场景与句子的四阶段语境练习，支持离线缓存与本地跟读录音。'},
  p13: {title: '考试读写 P13', eyebrow: 'P13 · EXAM & SKILLS', icon: 'chart',
        subtitle: '考试训练、阅读点词、错题本、写作批改反馈与 AI 候选题；旧版口语训练入口仍保留。'},
  p14: {title: '学习分析 P14', eyebrow: 'P14 · LEARNING ANALYTICS', icon: 'chart',
        subtitle: '记忆曲线与到期预测、学习报告、每日挑战、成就与目标偏好；数字全部来自真实学习事件。'},
  'p16-personal': {title: '句库与笔记', eyebrow: 'P16 · PERSONAL CLOUD', icon: 'book',
                   subtitle: '云端收藏的例句与学习笔记，可直接新增、编辑与删除（复用 P16 个人内容）。'},
  records: {title: '学习记录', eyebrow: 'RECORDS & SYNC', icon: 'list',
            subtitle: '场景练习历史与多端同步的单词进度。'},
};

/** Mirrors the `LegacyTool` union in store.ts (the registry must not drift from it). */
const LEGACY_TOOL_UNION = ['p11', 'p12', 'p13', 'p14', 'p16-personal', 'records'];

test('main nav keeps the five views, order, labels and testids', () => {
  const nav = navItems();
  assert.equal(nav.length, 5);
  assert.deepEqual(nav.map(item => item.view), EXPECTED_NAV.map(item => item.view));
  nav.forEach((item, index) => {
    assert.equal(item.label, EXPECTED_NAV[index].label);
    assert.equal(item.icon, EXPECTED_NAV[index].icon);
    assert.equal(item.testid, 'nav-' + EXPECTED_NAV[index].view);
    assert.equal(item.bottomTestid, 'bottom-nav-' + EXPECTED_NAV[index].view);
  });
});

test('"Me" tool entries keep order, copy and testids', () => {
  assert.deepEqual(toolEntries(), EXPECTED_TOOLS);
});

test('legacy tool switch keeps order and labels', () => {
  assert.deepEqual(toolSwitchItems(), EXPECTED_SWITCH);
});

test('legacy meta keeps the h1 / eyebrow / subtitle copy used by the E2E suite', () => {
  const meta = legacyMeta();
  assert.deepEqual(Object.keys(meta).sort(), Object.keys(EXPECTED_META).sort());
  for (const [key, expected] of Object.entries(EXPECTED_META)) {
    assert.equal(meta[key].title, expected.title, key + ' title');
    assert.equal(meta[key].eyebrow, expected.eyebrow, key + ' eyebrow');
    assert.equal(meta[key].subtitle, expected.subtitle, key + ' subtitle');
    assert.equal(meta[key].icon, expected.icon, key + ' icon');
  }
});

test('legacyToolKeys matches the LegacyTool union and starts with the default tool', () => {
  assert.deepEqual([...legacyToolKeys()].sort(), [...LEGACY_TOOL_UNION].sort());
  assert.equal(legacyToolKeys()[0], DEFAULT_LEGACY_TOOL);
  assert.equal(DEFAULT_LEGACY_TOOL, 'p11');
});

test('registry integrity: unique keys, every entry has a surface, testids are unique', () => {
  const keys = MODULES.map(entry => entry.key);
  assert.equal(new Set(keys).size, keys.length, 'duplicate module key');
  for (const entry of MODULES) {
    assert.ok(entry.nav || entry.tool || entry.legacy, `${entry.key} declares no surface`);
    assert.ok(entry.icon, `${entry.key} has no icon`);
  }
  const testids = [
    ...navItems().flatMap(item => [item.testid, item.bottomTestid]),
    ...toolEntries().map(item => item.testid),
    ...toolSwitchItems().map(item => 'legacy-tool-' + item.id),
  ];
  assert.equal(new Set(testids).size, testids.length, 'duplicate testid');
  assert.equal(moduleByKey('p11').legacy.title, '智能计划 P11');
  assert.equal(moduleByKey('no-such-module'), null);
});

test('hiding one module removes it from every surface without touching any .vue file', () => {
  const hidden = MODULES.map(entry => (entry.key === 'p13' ? {...entry, enabled: false} : entry));
  assert.deepEqual(navItems(hidden).map(item => item.view), ['home', 'scenes', 'vocab', 'speaking', 'me']);
  assert.equal(toolEntries(hidden).length, 5);
  assert.ok(!toolEntries(hidden).some(item => item.id === 'p13'));
  assert.ok(!toolSwitchItems(hidden).some(item => item.id === 'p13'));
  assert.ok(!legacyToolKeys(hidden).includes('p13'));
  assert.equal(legacyMeta(hidden).p13, undefined);
  // The default registry is untouched (no mutation of the shared array).
  assert.ok(toolEntries().some(item => item.id === 'p13'));
});

test('adding one module makes it appear on every surface it declares', () => {
  const extra = [...MODULES, {
    key: 'p20', enabled: true, icon: 'sparkle',
    nav: {order: 60, label: '新模块'},
    tool: {order: 70, testid: 'tool-p20', title: '新模块 P20', desc: '新模块说明'},
    legacy: {order: 70, switchOrder: 70, switchLabel: '新模块',
             title: '新模块 P20', eyebrow: 'P20 · NEW', subtitle: '新模块说明。'},
  }];
  assert.equal(navItems(extra).length, 6);
  assert.equal(navItems(extra).at(-1).view, 'p20');
  assert.equal(toolEntries(extra).at(-1).testid, 'tool-p20');
  assert.equal(toolSwitchItems(extra).at(-1).id, 'p20');
  assert.equal(legacyMeta(extra).p20.title, '新模块 P20');
  assert.deepEqual(legacyToolKeys(extra).at(-1), 'p20');
  // Original surfaces are unchanged.
  assert.equal(navItems().length, 5);
});
