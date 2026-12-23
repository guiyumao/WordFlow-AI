import test from 'node:test';
import assert from 'node:assert/strict';
import {REFRESH_PLAN, runRefreshPlan, refreshAfterAction} from '../src/refresh-policy.mjs';

/** Minimal store double: records calls, keeps state, can fail on demand. */
function fakeStore({failOn = [], rejectOn = []} = {}) {
  const calls = [];
  const state = {stats: {total: 7}, sync: {cursor: 3}, packs: [{id: 'CET4'}]};
  const make = name => async () => {
    calls.push(name);
    if (rejectOn.includes(name)) throw new Error(name + ' rejected');
    if (failOn.includes(name)) {
      // Loaders keep the previous value on failure and only record the error.
      return;
    }
    if (name === 'loadStats') state.stats = {total: 8};
    if (name === 'loadSync') state.sync = {cursor: 4};
    if (name === 'loadPacks') state.packs = [{id: 'CET4'}, {id: 'CET6'}];
  };
  return {
    state,
    calls,
    loadStats: make('loadStats'),
    loadSync: make('loadSync'),
    loadPacks: make('loadPacks'),
  };
}

test('review refresh reloads stats, sync progress and packs in order', async () => {
  const store = fakeStore();
  const outcome = await runRefreshPlan(store, 'review');
  assert.deepEqual(outcome.called, ['loadStats', 'loadSync', 'loadPacks']);
  assert.deepEqual(outcome.failed, []);
  assert.equal(outcome.skipped, false);
  assert.deepEqual(store.calls, ['loadStats', 'loadSync', 'loadPacks']);
  assert.deepEqual(store.state.sync, {cursor: 4});
});

test('checkin refresh reloads stats and sync progress only', async () => {
  const store = fakeStore();
  const outcome = await runRefreshPlan(store, 'checkin');
  assert.deepEqual(outcome.called, ['loadStats', 'loadSync']);
  assert.deepEqual(store.calls, ['loadStats', 'loadSync']);
  assert.ok(!store.calls.includes('loadPacks'));
});

test('p16 refresh kinds reuse the same loaders', async () => {
  const reviewStore = fakeStore();
  assert.deepEqual((await runRefreshPlan(reviewStore, 'p16-review')).called,
    ['loadStats', 'loadSync', 'loadPacks']);
  const contentStore = fakeStore();
  assert.deepEqual((await runRefreshPlan(contentStore, 'p16-content')).called, ['loadSync']);
});

test('a failed action never refreshes anything', async () => {
  const store = fakeStore();
  const outcome = await refreshAfterAction(false, store, 'review');
  assert.equal(outcome.skipped, true);
  assert.deepEqual(outcome.called, []);
  assert.deepEqual(outcome.failed, []);
  assert.deepEqual(store.calls, []);
});

test('a successful action refreshes', async () => {
  const store = fakeStore();
  const outcome = await refreshAfterAction(true, store, 'checkin');
  assert.equal(outcome.skipped, false);
  assert.deepEqual(store.calls, ['loadStats', 'loadSync']);
});

test('one rejecting loader does not stop the others and keeps the previous state', async () => {
  const store = fakeStore({rejectOn: ['loadSync']});
  const before = JSON.stringify(store.state);
  const outcome = await runRefreshPlan(store, 'review');
  assert.deepEqual(outcome.called, ['loadStats', 'loadSync', 'loadPacks']);
  assert.deepEqual(outcome.failed, ['loadSync']);
  assert.deepEqual(store.calls, ['loadStats', 'loadSync', 'loadPacks']);
  // stats/packs refreshed, sync kept its previous value instead of being cleared
  assert.deepEqual(store.state.sync, {cursor: 3});
  assert.deepEqual(store.state.packs, [{id: 'CET4'}, {id: 'CET6'}]);
  assert.notEqual(JSON.stringify(store.state), before);
});

test('a loader that fails internally (keeps old value) is not reported as failed', async () => {
  const store = fakeStore({failOn: ['loadStats']});
  const outcome = await runRefreshPlan(store, 'review');
  assert.deepEqual(outcome.failed, []);
  assert.deepEqual(store.state.stats, {total: 7});
});

test('an unknown kind is a no-op and never throws', async () => {
  const store = fakeStore();
  const outcome = await runRefreshPlan(store, 'no-such-kind');
  assert.deepEqual(outcome.called, []);
  assert.deepEqual(outcome.failed, []);
  assert.deepEqual(store.calls, []);
  assert.deepEqual(await runRefreshPlan(store, undefined), {kind: undefined, called: [], failed: [], skipped: false});
});

test('a missing loader method is reported as failed, not thrown', async () => {
  const outcome = await runRefreshPlan({loadStats: async () => {}}, 'checkin');
  assert.deepEqual(outcome.called, ['loadStats']);
  assert.deepEqual(outcome.failed, ['loadSync']);
});

test('the plan covers exactly the four documented mutation kinds', () => {
  assert.deepEqual(Object.keys(REFRESH_PLAN).sort(),
    ['checkin', 'p16-content', 'p16-review', 'review']);
  assert.deepEqual(REFRESH_PLAN.review, ['loadStats', 'loadSync', 'loadPacks']);
  assert.deepEqual(REFRESH_PLAN.checkin, ['loadStats', 'loadSync']);
});
