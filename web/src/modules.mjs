/**
 * Module registry: the single source of truth for every learner-facing entry.
 *
 * One entry per module. The optional `nav` / `tool` / `legacy` blocks decide where the
 * module shows up, so hiding or adding a module is a one-line edit here instead of four
 * edits across `Learner.vue`, `MeView.vue`, `LegacyToolsView.vue` and `store.ts`.
 *
 * Kept framework-free (plain ESM) so `node --test` can import it directly, following the
 * existing `src/admin-gate.mjs` convention. TS consumers go through `src/modules.ts`.
 *
 * @typedef {{order: number, label: string}} NavBlock
 * @typedef {{order: number, testid: string, title: string, desc: string}} ToolBlock
 * @typedef {{order: number, switchOrder: number, switchLabel: string, title: string,
 *            eyebrow: string, subtitle: string}} LegacyBlock
 * @typedef {{key: string, enabled?: boolean, icon?: string, nav?: NavBlock,
 *            tool?: ToolBlock, legacy?: LegacyBlock}} ModuleEntry
 */

/** @type {ModuleEntry[]} */
export const MODULES = [
  // ---------------------------------------------------------------- main nav
  {key: 'home', enabled: true, icon: 'home', nav: {order: 10, label: '首页'}},
  {key: 'scenes', enabled: true, icon: 'scenes', nav: {order: 20, label: '场景'}},
  {key: 'vocab', enabled: true, icon: 'vocab', nav: {order: 30, label: '背词'}},
  {key: 'speaking', enabled: true, icon: 'speaking', nav: {order: 40, label: '口语'}},
  {key: 'me', enabled: true, icon: 'me', nav: {order: 50, label: '我的'}},

  // ------------------------------------ "Me" tool entries + legacy tool switch
  {
    key: 'p16-personal', enabled: true, icon: 'book',
    tool: {order: 10, testid: 'tool-personal', title: '句库与笔记',
           desc: '云端收藏的例句与学习笔记（复用 P16 个人内容）'},
    legacy: {order: 50, switchOrder: 50, switchLabel: '句库笔记',
             title: '句库与笔记', eyebrow: 'P16 · PERSONAL CLOUD',
             subtitle: '云端收藏的例句与学习笔记，可直接新增、编辑与删除（复用 P16 个人内容）。'},
  },
  {
    key: 'records', enabled: true, icon: 'list',
    tool: {order: 20, testid: 'tool-records', title: '学习记录',
           desc: '场景练习历史与多端同步的单词进度'},
    legacy: {order: 60, switchOrder: 60, switchLabel: '学习记录',
             title: '学习记录', eyebrow: 'RECORDS & SYNC',
             subtitle: '场景练习历史与多端同步的单词进度。'},
  },
  {
    key: 'p11', enabled: true, icon: 'sparkle',
    tool: {order: 30, testid: 'tool-p11', title: '智能计划 P11',
           desc: '今日计划、薄弱项训练、AI 学习教练与学习统计'},
    legacy: {order: 10, switchOrder: 10, switchLabel: '智能计划',
             title: '智能计划 P11', eyebrow: 'P11 · SMART PLAN',
             subtitle: '今日计划、薄弱项专项训练、AI 学习教练与学习统计，按真实记忆状态安排每天学什么。'},
  },
  {
    key: 'p12', enabled: true, icon: 'image',
    tool: {order: 40, testid: 'tool-p12', title: '语境媒体 P12',
           desc: '图片 / 音频 / 视频与语境记忆'},
    legacy: {order: 20, switchOrder: 20, switchLabel: '语境媒体',
             title: '语境媒体 P12', eyebrow: 'P12 · CONTEXT MEDIA',
             subtitle: '图片、音频、视频绑定已审核场景与句子的四阶段语境练习，支持离线缓存与本地跟读录音。'},
  },
  {
    key: 'p13', enabled: true, icon: 'chart',
    tool: {order: 50, testid: 'tool-p13', title: '考试读写 P13',
           desc: '考试训练、阅读、写作、错题本、AI 候选题；旧版口语训练入口保留'},
    legacy: {order: 30, switchOrder: 30, switchLabel: '考试读写',
             title: '考试读写 P13', eyebrow: 'P13 · EXAM & SKILLS',
             subtitle: '考试训练、阅读点词、错题本、写作批改反馈与 AI 候选题；旧版口语训练入口仍保留。'},
  },
  {
    key: 'p14', enabled: true, icon: 'chart',
    tool: {order: 60, testid: 'tool-p14', title: '学习分析 P14',
           desc: '记忆曲线、报告、成就与学习统计'},
    legacy: {order: 40, switchOrder: 40, switchLabel: '学习分析',
             title: '学习分析 P14', eyebrow: 'P14 · LEARNING ANALYTICS',
             subtitle: '记忆曲线与到期预测、学习报告、每日挑战、成就与目标偏好；数字全部来自真实学习事件。'},
  },
];

/** Fallback tool when nothing (valid) is stored in sessionStorage. */
export const DEFAULT_LEGACY_TOOL = 'p11';

/** Enabled modules only; `mods` lets tests assert add/hide behaviour with an in-memory array. */
function active(mods) {
  const list = Array.isArray(mods) ? mods : MODULES;
  return list.filter(entry => entry && entry.enabled !== false);
}

/** @param {ModuleEntry[]} [mods] */
export function navItems(mods = MODULES) {
  return active(mods)
    .filter(entry => entry.nav)
    .sort((a, b) => a.nav.order - b.nav.order)
    .map(entry => ({
      view: entry.key,
      label: entry.nav.label,
      icon: entry.icon || '',
      testid: 'nav-' + entry.key,
      bottomTestid: 'bottom-nav-' + entry.key,
    }));
}

/** @param {ModuleEntry[]} [mods] */
export function toolEntries(mods = MODULES) {
  return active(mods)
    .filter(entry => entry.tool)
    .sort((a, b) => a.tool.order - b.tool.order)
    .map(entry => ({
      id: entry.key,
      icon: entry.icon || '',
      title: entry.tool.title,
      desc: entry.tool.desc,
      testid: entry.tool.testid,
    }));
}

/** @param {ModuleEntry[]} [mods] */
export function legacyMeta(mods = MODULES) {
  /** @type {Record<string, {title: string, eyebrow: string, subtitle: string, icon: string}>} */
  const out = {};
  for (const entry of active(mods).filter(item => item.legacy).sort((a, b) => a.legacy.order - b.legacy.order)) {
    out[entry.key] = {
      title: entry.legacy.title,
      eyebrow: entry.legacy.eyebrow,
      subtitle: entry.legacy.subtitle,
      icon: entry.icon || '',
    };
  }
  return out;
}

/** @param {ModuleEntry[]} [mods] */
export function toolSwitchItems(mods = MODULES) {
  return active(mods)
    .filter(entry => entry.legacy)
    .sort((a, b) => a.legacy.switchOrder - b.legacy.switchOrder)
    .map(entry => ({id: entry.key, label: entry.legacy.switchLabel, icon: entry.icon || ''}));
}

/** @param {ModuleEntry[]} [mods] */
export function legacyToolKeys(mods = MODULES) {
  return toolSwitchItems(mods).map(item => item.id);
}

/** @param {string} key @param {ModuleEntry[]} [mods] */
export function moduleByKey(key, mods = MODULES) {
  return active(mods).find(entry => entry.key === key) || null;
}
