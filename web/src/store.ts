/**
 * Learner portal store: one reactive object shared by the shell and every view.
 * Data loaders mirror the existing API calls (no mock values, no fabricated fallbacks).
 */
import {inject, reactive, type InjectionKey} from 'vue';
import {api, why} from './api';
import type {CheckinSummary, Dashboard, PracticeEvent, PublishedScene, SyncChange, SyncStatus} from './types';
import type {VocabPack} from './wfTypes';
import {loadManifest, type PhotoCredit} from './sceneCatalog';
import {DEFAULT_LEGACY_TOOL, legacyToolKeys, navItems} from './modules';
import {runRefreshPlan} from './refresh-policy.mjs';

export type MainView = 'home' | 'scenes' | 'vocab' | 'speaking' | 'me' | 'legacy';
export type LegacyTool = 'p11' | 'p12' | 'p13' | 'p14' | 'p16-personal' | 'records';

/** Which downstream state must be reloaded after a successful study mutation. */
export type RefreshKind = 'review' | 'checkin' | 'p16-review' | 'p16-content';

export interface RefreshOutcome {
  kind: RefreshKind;
  called: string[];
  failed: string[];
  skipped: boolean;
}

export interface ProgressRow {
  id: string;
  word: string;
  mastery: number;
  favorite: boolean;
  inWordbook: boolean;
  due: number;
  updated: number;
}

export interface AssistantContext {
  page: string;
  word: string;
  detail: string;
}

export interface ToastItem {
  id: number;
  text: string;
}

export interface LearnerStore {
  who: string;
  tz: string;

  view: MainView;
  legacyTool: LegacyTool;
  p12Word: string;
  sceneQuery: string;
  pendingPracticeId: number | null;

  loading: boolean;
  loadError: string;
  refreshAll(): void;
  /** Cross-module state sync: reload what a successful study mutation just made stale. */
  refreshAfterStudy(kind: RefreshKind): Promise<RefreshOutcome>;

  scenes: PublishedScene[];
  scenesLoaded: boolean;
  scenesError: string;
  loadScenes(): Promise<void>;

  checkin: CheckinSummary | null;
  checkinBusy: boolean;
  checkinError: string;
  loadCheckin(): Promise<void>;
  checkIn(): Promise<void>;

  stats: Dashboard | null;
  statsError: string;
  loadStats(): Promise<void>;

  history: PracticeEvent[];
  historyTotal: number;
  historyError: string;
  historyBusy: boolean;
  loadHistory(reset?: boolean): Promise<void>;

  sync: SyncStatus | null;
  syncError: string;
  progress: ProgressRow[];
  loadSync(): Promise<void>;

  packs: VocabPack[];
  packsLoading: boolean;
  packsError: string;
  loadPacks(): Promise<void>;
  vocabPackPref: string;
  setVocabPackPreference(id: string): void;

  manifest: PhotoCredit[];
  manifestLoading: boolean;
  manifestError: string;
  loadManifestData(): Promise<void>;

  assistantOpen: boolean;
  assistantContext: AssistantContext;
  openAssistant(): void;
  closeAssistant(): void;
  setAssistantContext(context: AssistantContext): void;

  toasts: ToastItem[];
  toast(text: string): void;

  go(view: MainView): void;
  openLegacy(tool: LegacyTool, opts?: {p12Word?: string}): void;
  searchScenes(query: string): void;
  openScenePractice(sceneId: number): void;
  consumePendingPractice(): void;
  signout(): void;
}

interface LearnerInternal extends LearnerStore {
  loadAllImpl(): Promise<void>;
  persistImpl(): void;
  scrollTopImpl(): void;
}

const STORE_KEY: InjectionKey<LearnerStore> = Symbol('wordflow-learner-store');
const VIEW_KEY = 'wf.learn.view';
const TOOL_KEY = 'wf.learn.tool';
const PACK_KEY = 'wf.web.vocab.pack';
// Both lists are derived from the module registry (single source of truth): the five main
// views come from the `nav` blocks, the hosted legacy tools from the `legacy` blocks.
const VIEWS: MainView[] = [...navItems().map(item => item.view as MainView), 'legacy'];
const TOOLS: LegacyTool[] = legacyToolKeys();

function initialView(): MainView {
  try {
    const saved = sessionStorage.getItem(VIEW_KEY) as MainView | null;
    if (saved && VIEWS.includes(saved)) return saved;
  } catch {/* storage may be blocked */}
  return 'home';
}

function initialTool(): LegacyTool {
  try {
    const saved = sessionStorage.getItem(TOOL_KEY) as LegacyTool | null;
    if (saved && TOOLS.includes(saved)) return saved;
  } catch {/* storage may be blocked */}
  return DEFAULT_LEGACY_TOOL;
}

function initialPack(): string {
  try {
    const saved = localStorage.getItem(PACK_KEY);
    if (saved) return saved;
  } catch {/* storage may be blocked */}
  return 'CET4';
}

function summarizeChanges(changes: SyncChange[]): ProgressRow[] {
  const map = new Map<string, ProgressRow>();
  for (const change of changes) {
    if (change.entity_type !== 'progress') continue;
    const payload = change.payload as Record<string, unknown>;
    map.set(change.entity_id, {
      id: change.entity_id,
      word: typeof payload.word_text === 'string' ? payload.word_text : '',
      mastery: Number(payload.mastery_level || 0),
      favorite: !!payload.is_favorite,
      inWordbook: !!payload.is_in_wordbook,
      due: Number(payload.due_at || 0),
      updated: Number(payload.updated_at || 0),
    });
  }
  return [...map.values()].filter(row => row.word).sort((a, b) => b.updated - a.updated);
}

/**
 * Create the learner store. `who`, `tz` and `signout` come from the shell;
 * every other field is real remote state.
 */
export function createLearnerStore(opts: {who: string; tz: string; signout: () => void}): LearnerStore {
  let store: LearnerInternal;

  const persistImpl = (): void => {
    try {
      sessionStorage.setItem(VIEW_KEY, store.view);
      sessionStorage.setItem(TOOL_KEY, store.legacyTool);
    } catch {/* storage may be blocked */}
  };

  const scrollTopImpl = (): void => {
    window.scrollTo(0, 0);
    document.getElementById('wf-main')?.scrollTo(0, 0);
  };

  const loadAllImpl = async (): Promise<void> => {
    store.loading = true;
    store.loadError = '';
    const results = await Promise.allSettled([
      store.loadScenes(),
      store.loadCheckin(),
      store.loadStats(),
      store.loadHistory(true),
      store.loadSync(),
      store.loadPacks(),
      store.loadManifestData(),
    ]);
    store.loading = false;
    // Each loader catches its own failure to keep the per-card error state, so allSettled is
    // almost always fulfilled; count the real error flags as well as any unexpected rejection.
    const failedLoaders = [
      store.scenesError,
      store.checkinError,
      store.statsError,
      store.historyError,
      store.syncError,
      store.packsError,
      store.manifestError,
    ].filter(Boolean).length;
    const rejected = results.filter(result => result.status === 'rejected').length;
    const failed = Math.max(failedLoaders, rejected);
    const nothing = !store.checkin && !store.stats && !store.scenesLoaded && !store.history.length && !store.packs.length;
    // Global banner only when every domain is empty AND something actually failed;
    // a later refreshAll() clears loadError at the top of this function and leaves it empty on success.
    if (nothing && failed > 0) store.loadError = '学习数据暂时加载失败，请检查网络后重试。';
  };

  store = reactive<LearnerInternal>({
    who: opts.who,
    tz: opts.tz,

    view: initialView(),
    legacyTool: initialTool(),
    p12Word: '',
    sceneQuery: '',
    pendingPracticeId: null,

    loading: true,
    loadError: '',
    refreshAll() {
      store.loadError = '';
      void loadAllImpl();
    },
    async refreshAfterStudy(kind: RefreshKind): Promise<RefreshOutcome> {
      // Always resolves: each loader keeps its own error state, and allSettled swallows
      // individual rejections so one failing refresh never clears what the UI already shows.
      const outcome = await runRefreshPlan(store, kind);
      return {kind, called: outcome.called, failed: outcome.failed, skipped: outcome.skipped};
    },

    scenes: [],
    scenesLoaded: false,
    scenesError: '',
    async loadScenes() {
      try {
        const all: PublishedScene[] = [];
        let offset = 0;
        for (let page = 0; page < 50; page++) {
          const response = await api<{items: PublishedScene[]; total: number}>(`/scenes?limit=200&offset=${offset}`);
          all.push(...response.items);
          offset += response.items.length;
          if (!response.items.length || offset >= response.total) break;
        }
        store.scenes = all;
        store.scenesLoaded = true;
        store.scenesError = '';
      } catch (error) {
        // Keep the previous list when a refresh fails.
        store.scenesError = why(error);
      }
    },

    checkin: null,
    checkinBusy: false,
    checkinError: '',
    async loadCheckin() {
      try {
        store.checkin = await api<CheckinSummary>('/checkins?tz=' + encodeURIComponent(store.tz));
        store.checkinError = '';
      } catch (error) {
        store.checkinError = why(error);
      }
    },
    async checkIn() {
      if (store.checkinBusy) return;
      store.checkinBusy = true;
      store.checkinError = '';
      const already = !!store.checkin?.checked_today;
      try {
        store.checkin = await api<CheckinSummary>('/checkins/today?tz=' + encodeURIComponent(store.tz), 'POST');
        store.toast(already ? '今日已签到：重复签到不会重复计数。' : '签到成功，已记录今天的学习。');
        // Cross-module sync: only a successful check-in refreshes stats + sync progress.
        void store.refreshAfterStudy('checkin');
      } catch (error) {
        store.checkinError = why(error);
      } finally {
        store.checkinBusy = false;
      }
    },

    stats: null,
    statsError: '',
    async loadStats() {
      try {
        store.stats = await api<Dashboard>('/statistics/dashboard');
        store.statsError = '';
      } catch (error) {
        store.statsError = why(error);
      }
    },

    history: [],
    historyTotal: 0,
    historyError: '',
    historyBusy: false,
    async loadHistory(reset = false) {
      if (store.historyBusy) return;
      store.historyBusy = true;
      store.historyError = '';
      try {
        const offset = reset ? 0 : store.history.length;
        const response = await api<{items: PracticeEvent[]; total: number}>(`/scene-practice?limit=20&offset=${offset}`);
        store.history = reset ? response.items : [...store.history, ...response.items];
        store.historyTotal = response.total;
      } catch (error) {
        store.historyError = why(error);
      } finally {
        store.historyBusy = false;
      }
    },

    sync: null,
    syncError: '',
    progress: [],
    async loadSync() {
      try {
        store.sync = await api<SyncStatus>('/sync/status');
        let cursor = 0;
        const changes: SyncChange[] = [];
        for (let page = 0; page < 5; page++) {
          const response = await api<{changes: SyncChange[]; cursor: number; has_more: boolean}>(`/sync/pull?cursor=${cursor}&limit=200`);
          changes.push(...response.changes);
          cursor = response.cursor;
          if (!response.has_more) break;
        }
        store.progress = summarizeChanges(changes);
        store.syncError = '';
      } catch (error) {
        store.syncError = why(error);
      }
    },

    packs: [],
    packsLoading: false,
    packsError: '',
    async loadPacks() {
      store.packsLoading = true;
      try {
        const response = await api<{items: VocabPack[]}>('/vocab/packs');
        store.packs = response.items;
        store.packsError = '';
        if (response.items.length && !response.items.some(pack => pack.id === store.vocabPackPref)) {
          store.vocabPackPref = response.items[0].id;
        }
      } catch (error) {
        store.packsError = why(error);
      } finally {
        store.packsLoading = false;
      }
    },
    vocabPackPref: initialPack(),
    setVocabPackPreference(id: string) {
      store.vocabPackPref = id;
      try {
        localStorage.setItem(PACK_KEY, id);
      } catch {/* storage may be blocked */}
    },

    manifest: [],
    manifestLoading: false,
    manifestError: '',
    async loadManifestData() {
      if (store.manifestLoading) return;
      store.manifestLoading = true;
      try {
        store.manifest = await loadManifest();
        store.manifestError = '';
      } catch (error) {
        store.manifestError = why(error);
      } finally {
        store.manifestLoading = false;
      }
    },

    assistantOpen: false,
    assistantContext: {page: '首页', word: '', detail: ''},
    openAssistant() {
      store.assistantOpen = true;
    },
    closeAssistant() {
      store.assistantOpen = false;
    },
    setAssistantContext(context: AssistantContext) {
      store.assistantContext = {page: context.page, word: context.word || '', detail: context.detail || ''};
    },

    toasts: [],
    toast(text: string) {
      const id = Date.now() + Math.floor(Math.random() * 1000);
      store.toasts = [...store.toasts, {id, text}].slice(-3);
      window.setTimeout(() => {
        store.toasts = store.toasts.filter(item => item.id !== id);
      }, 3600);
    },

    go(view: MainView) {
      store.view = view;
      persistImpl();
      scrollTopImpl();
    },
    openLegacy(tool: LegacyTool, options?: {p12Word?: string}) {
      store.legacyTool = tool;
      store.p12Word = options?.p12Word ?? '';
      store.view = 'legacy';
      persistImpl();
      scrollTopImpl();
    },
    searchScenes(query: string) {
      store.sceneQuery = query.trim();
      store.view = 'scenes';
      persistImpl();
      scrollTopImpl();
    },
    openScenePractice(sceneId: number) {
      store.sceneQuery = '';
      store.pendingPracticeId = sceneId;
      store.view = 'scenes';
      persistImpl();
      scrollTopImpl();
    },
    consumePendingPractice() {
      store.pendingPracticeId = null;
    },
    signout() {
      opts.signout();
    },

    loadAllImpl,
    persistImpl,
    scrollTopImpl,
  });

  return store;
}

export {STORE_KEY};

export function useLearnerStore(): LearnerStore {
  const store = inject(STORE_KEY);
  if (!store) throw new Error('Learner store is not provided');
  return store;
}
