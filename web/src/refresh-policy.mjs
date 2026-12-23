/**
 * Which loaders must re-run after a successful study mutation, and in which order.
 *
 * Framework-free (plain ESM) so `node --test` can import it directly; `store.ts` wires it
 * to the real reactive store. Rules:
 *  - only a *successful* mutation triggers a refresh (`refreshAfterAction`),
 *  - one failing loader never blocks or rejects the others (`Promise.allSettled`),
 *  - loaders keep their own "keep the old value on failure" behaviour, so a failed refresh
 *    never wipes state the UI already shows.
 */

/** @typedef {'review'|'checkin'|'p16-review'|'p16-content'} RefreshKind */
/** @typedef {{kind: string, called: string[], failed: string[], skipped: boolean}} RefreshOutcome */

/** @type {Record<string, string[]>} */
export const REFRESH_PLAN = {
  // 背词评分成功 -> 统计 / 同步进度 / 词书进度
  review: ['loadStats', 'loadSync', 'loadPacks'],
  // 签到成功 -> 统计 / 同步进度
  checkin: ['loadStats', 'loadSync'],
  // P16 内评分成功 -> 统计 / 同步进度 / 词书进度
  'p16-review': ['loadStats', 'loadSync', 'loadPacks'],
  // P16 例句/笔记增删改成功 -> 变更流游标
  'p16-content': ['loadSync'],
};

/**
 * Run every loader of `kind`. Never throws; resolves with what was called and what failed.
 *
 * @param {unknown} target store-like object exposing the loader methods
 * @param {string} kind
 * @returns {Promise<RefreshOutcome>}
 */
export async function runRefreshPlan(target, kind) {
  const loaders = REFRESH_PLAN[kind];
  /** @type {string[]} */
  const called = [];
  /** @type {string[]} */
  const failed = [];
  if (!Array.isArray(loaders) || !loaders.length) {
    return {kind, called, failed, skipped: false};
  }
  const results = await Promise.allSettled(loaders.map(async name => {
    const fn = target && typeof target === 'object' ? target[name] : undefined;
    if (typeof fn !== 'function') throw new Error('missing loader: ' + name);
    // Pushed before the first await so `called` keeps the declaration order.
    called.push(name);
    await fn.call(target);
  }));
  results.forEach((result, index) => {
    if (result.status === 'rejected') failed.push(loaders[index]);
  });
  return {kind, called, failed, skipped: false};
}

/**
 * Gate for mutations: only a successful (`ok === true`) action refreshes downstream state.
 *
 * @param {boolean} ok
 * @param {unknown} target
 * @param {string} kind
 * @returns {Promise<RefreshOutcome>}
 */
export async function refreshAfterAction(ok, target, kind) {
  if (!ok) return {kind, called: [], failed: [], skipped: true};
  return runRefreshPlan(target, kind);
}
