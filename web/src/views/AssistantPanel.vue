<script setup lang="ts">
/**
 * Global AI assistant side panel: /p11/meta + /p11/coach/suggest (stable request_id for retries),
 * cancel, source transparency (mock/cache/local_fallback/none), and /p11/coach/history.
 * Kept mounted in the shell so closing never clears the current conversation.
 */
import {computed, nextTick, onUnmounted, ref, watch} from 'vue';
import {api, why} from '../api';
import {useLearnerStore} from '../store';
import type {CoachHistoryItem, CoachMeta, CoachResponse} from '../wfTypes';
import {formatDateTime} from '../format';
import AppIcon from '../ui/AppIcon.vue';

const store = useLearnerStore();

const QUICK_ACTIONS: {kind: string; label: string; needWord: boolean}[] = [
  {kind: 'daily_advice', label: '今日建议', needWord: false},
  {kind: 'error_explain', label: '解释当前词', needWord: true},
  {kind: 'example_sentences', label: '给例句', needWord: true},
  {kind: 'plan_explain', label: '计划解释', needWord: false},
  {kind: 'weak_exercise', label: '专项题', needWord: true},
];
const KIND_LABELS: Record<string, string> = {
  daily_advice: '今日学习建议',
  error_explain: '错词讲解',
  example_sentences: '针对性例句',
  short_text: '薄弱词短文',
  plan_explain: '学习计划解释',
  weak_exercise: '专项题',
};
const WORD_REQUIRED = new Set(['error_explain', 'example_sentences', 'short_text', 'weak_exercise']);

const panel = ref<HTMLElement | null>(null);
const wordEl = ref<HTMLInputElement | null>(null);
const closeBtn = ref<HTMLButtonElement | null>(null);

const meta = ref<CoachMeta | null>(null);
const metaLoading = ref(false);
const metaError = ref('');

const history = ref<CoachHistoryItem[]>([]);
const historyLoading = ref(false);
const historyError = ref('');
const clearBusy = ref(false);
const confirmClear = ref(false);
const expandedHistory = ref<string | null>(null);

const wordInput = ref(store.assistantContext.word || '');
const inputError = ref('');
const kind = ref('daily_advice');
const activeRequestId = ref('');
const loading = ref(false);
const reqError = ref('');
const cancelBusy = ref(false);
const cancelMessage = ref('');
const response = ref<CoachResponse | null>(null);
const lastRequestKind = ref('daily_advice');

let attemptId = '';
let attemptKey = '';
let ridInFlight = '';
let previousFocus: HTMLElement | null = null;
let lastContextWord = store.assistantContext.word || '';
const cancelledIds = new Set<string>();

function newRequestId(): string {
  try {
    return crypto.randomUUID().replace(/-/g, '').slice(0, 32);
  } catch {
    return 'req-' + Date.now().toString(36) + '-' + Math.random().toString(36).slice(2, 10);
  }
}

/* ---------- meta ---------- */
const metaModeText = computed<string>(() => {
  if (metaError.value) return '模型模式不可用';
  const mode = String(meta.value?.coach_mode || '').toLowerCase();
  if (mode === 'mock') return '离线模拟：规则生成，不会调用付费模型';
  if (mode === 'replay') return 'replay 回放：返回预先保存的样例';
  if (mode === 'real') return 'real 真实模型：已授权调用外部模型';
  return mode || '未知模式';
});

async function loadMeta(): Promise<void> {
  if (metaLoading.value) return;
  metaLoading.value = true;
  try {
    meta.value = await api<CoachMeta>('/p11/meta');
    metaError.value = '';
  } catch (error) {
    metaError.value = why(error);
  } finally {
    metaLoading.value = false;
  }
}

/* ---------- source labels ---------- */
function sourceLabel(source?: string): string {
  switch (String(source || '').toLowerCase()) {
    case 'mock': return 'mock · 离线模拟（规则生成，未调用付费模型）';
    case 'cache': return 'cache · 已验证缓存（未重复调用模型）';
    case 'local_fallback': return 'local_fallback · 本地规则兜底（模型不可用）';
    case 'none': return 'none · 未调用模型';
    case 'replay': return 'replay · 回放样例';
    case 'real': return 'real · 真实模型';
    default: return source || '未知来源';
  }
}

function shortSource(source?: string): string {
  switch (String(source || '').toLowerCase()) {
    case 'mock': return 'mock 离线模拟';
    case 'cache': return 'cache 缓存';
    case 'local_fallback': return 'local_fallback 本地兜底';
    case 'none': return 'none 未调用';
    case 'replay': return 'replay 回放';
    case 'real': return 'real 真实模型';
    default: return source || '未知来源';
  }
}

function sourceClass(source?: string): string {
  const value = String(source || '').toLowerCase();
  if (value === 'mock' || value === 'replay') return 'is-mock';
  if (value === 'local_fallback' || value === 'none') return 'is-fallback';
  if (value === 'real') return 'is-real';
  return '';
}

const responseWarning = computed<string>(() => {
  const current = response.value;
  if (!current) return '';
  if (current.status === 'disabled') {
    return '个性化建议已关闭：' + (current.message || '当前设置关闭了个性化建议。');
  }
  if (current.status === 'degraded' || current.degraded) {
    const reason = current.degraded_reason ? `（原因：${current.degraded_reason}）` : '';
    return '服务已降级：' + (current.message || 'AI 建议暂时不可用。') + reason;
  }
  return '';
});

const sourceNotice = computed<string>(() => {
  const current = response.value;
  if (!current) return '';
  const source = String(current.source || '').toLowerCase();
  if (source === 'real') return '';
  if (source === 'mock') return '来源说明：这是离线模拟（mock）的规则生成结果，未调用任何付费大模型。';
  if (source === 'cache') return '来源说明：本次命中已验证缓存（cache），没有重新调用模型。';
  if (source === 'local_fallback') return '来源说明：这是本地规则兜底（local_fallback），不是模型生成内容，也未写入正式学习记录。';
  if (source === 'replay') return '来源说明：这是回放样例（replay），不是实时模型生成。';
  if (source === 'none') return '来源说明：未调用模型（none）。';
  return `来源：${current.source || '未知'}`;
});

/* ---------- suggest ---------- */
async function runSuggest(nextKind?: string): Promise<void> {
  if (loading.value) return;
  const selectedKind = nextKind || kind.value;
  kind.value = selectedKind;
  lastRequestKind.value = selectedKind;
  const word = wordInput.value.trim();
  if (WORD_REQUIRED.has(selectedKind) && !word) {
    inputError.value = '该建议需要目标词，请先输入单词（不会自动假装有词）。';
    void nextTick(() => wordEl.value?.focus());
    return;
  }
  inputError.value = '';
  const key = `${selectedKind}|${word}`;
  if (!attemptId || attemptKey !== key) {
    attemptId = newRequestId();
    attemptKey = key;
  }
  const rid = attemptId;
  activeRequestId.value = rid;
  ridInFlight = rid;
  loading.value = true;
  reqError.value = '';
  cancelMessage.value = '';
  response.value = null;
  try {
    const body: Record<string, unknown> = {
      request_id: rid,
      kind: selectedKind,
      tz: store.tz,
      now_ms: Date.now(),
    };
    if (word) body.word = word;
    const data = await api<CoachResponse>('/p11/coach/suggest', 'POST', body);
    if (cancelledIds.has(rid)) return;
    response.value = data;
    if (data.status === 'ok' && !data.degraded) {
      attemptId = '';
      attemptKey = '';
    }
    void loadHistory(true);
  } catch (error) {
    if (!cancelledIds.has(rid)) reqError.value = why(error);
  } finally {
    if (ridInFlight === rid) {
      loading.value = false;
      ridInFlight = '';
    }
  }
}

async function cancelRequest(): Promise<void> {
  if (!loading.value || !activeRequestId.value || cancelBusy.value) return;
  cancelBusy.value = true;
  cancelMessage.value = '';
  const rid = activeRequestId.value;
  try {
    const result = await api<{request_id: string; status: string; message?: string}>(`/p11/coach/requests/${encodeURIComponent(rid)}/cancel`, 'POST');
    cancelMessage.value = result.message || `已请求取消，当前状态：${result.status}`;
    if (result.status === 'cancelled') {
      cancelledIds.add(rid);
      loading.value = false;
      reqError.value = '已取消本次请求：未生成的内容不会写入记录。';
    }
  } catch (error) {
    cancelMessage.value = '取消失败：' + why(error);
  } finally {
    cancelBusy.value = false;
  }
}

/* ---------- history ---------- */
async function loadHistory(silent = false): Promise<void> {
  if (!silent) historyLoading.value = true;
  try {
    const result = await api<{items: CoachHistoryItem[]}>('/p11/coach/history?limit=20');
    history.value = result.items;
    historyError.value = '';
  } catch (error) {
    if (!silent) historyError.value = why(error);
  } finally {
    if (!silent) historyLoading.value = false;
  }
}

async function clearHistory(): Promise<void> {
  if (clearBusy.value) return;
  clearBusy.value = true;
  historyError.value = '';
  try {
    await api('/p11/coach/history', 'DELETE');
    history.value = [];
    confirmClear.value = false;
    store.toast('已清空个性化建议历史；已保存的练习与计划不受影响。');
  } catch (error) {
    historyError.value = why(error);
  } finally {
    clearBusy.value = false;
  }
}

function toggleHistory(item: CoachHistoryItem): void {
  expandedHistory.value = expandedHistory.value === item.request_id ? null : item.request_id;
}

/* ---------- context / open-close ---------- */
watch(() => store.assistantContext.word, word => {
  if (word && word !== lastContextWord) {
    wordInput.value = word;
    inputError.value = '';
  }
  lastContextWord = word;
});

watch(() => store.assistantContext.page, () => {
  // Page changed: keep typed word unless the new page brings its own context word.
});

function onKeydown(event: KeyboardEvent): void {
  if (event.key === 'Escape' && store.assistantOpen) {
    event.preventDefault();
    store.closeAssistant();
  }
}

watch(() => store.assistantOpen, open => {
  if (open) {
    previousFocus = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    document.addEventListener('keydown', onKeydown);
    void nextTick(() => panel.value?.focus());
    if (!meta.value && !metaLoading.value) void loadMeta();
    void loadHistory();
  } else {
    document.removeEventListener('keydown', onKeydown);
    if (previousFocus && document.contains(previousFocus)) previousFocus.focus();
    previousFocus = null;
  }
});

onUnmounted(() => {
  document.removeEventListener('keydown', onKeydown);
});
</script>

<template>
  <div v-if="store.assistantOpen" class="wf-assistant-mask" aria-hidden="true" @click="store.closeAssistant()"></div>
  <Transition name="wf-assistant">
    <aside
      v-show="store.assistantOpen"
      ref="panel"
      class="wf-assistant"
      role="complementary"
      aria-label="AI 学习助手"
      tabindex="-1"
      data-testid="assistant-panel"
    >
      <header class="wf-assistant-head">
        <div class="wf-stack-sm">
          <h2><AppIcon name="sparkle" /><span>AI 学习助手</span></h2>
          <p class="wf-muted">基于真实学习事实（P11 教练）。每次请求都会标明来源，不把离线模拟说成大模型。</p>
        </div>
        <button ref="closeBtn" type="button" class="wf-icon-btn" aria-label="关闭助手" data-testid="assistant-close" @click="store.closeAssistant()">
          <AppIcon name="close" />
        </button>
      </header>

      <div class="wf-assistant-body">
        <!-- model mode -->
        <div class="wf-meta-line">
          <template v-if="metaError">
            <span class="wf-chip wf-chip-warn wf-chip-wrap" data-testid="assistant-meta">模型模式不可用：{{ metaError }}</span>
            <button type="button" class="wf-btn wf-btn-sm" @click="loadMeta()">重试</button>
          </template>
          <template v-else-if="!meta">
            <div class="wf-skeleton wf-skel-line" style="width: 76%" aria-hidden="true"></div>
          </template>
          <template v-else>
            <span class="wf-chip wf-chip-wrap" data-testid="assistant-meta">模型模式：{{ metaModeText }}</span>
            <span class="wf-chip wf-chip-plain">coach_mode: {{ meta.coach_mode || '—' }}</span>
            <span v-if="meta.rules_version" class="wf-chip wf-chip-plain">规则 {{ meta.rules_version }}</span>
          </template>
        </div>

        <!-- context -->
        <div class="wf-stack-sm">
          <span class="wf-context-chip" data-testid="assistant-context">
            <AppIcon name="scenes" :size="14" />
            <span>当前页面：{{ store.assistantContext.page }}<template v-if="store.assistantContext.detail"> · {{ store.assistantContext.detail }}</template></span>
          </span>
          <span v-if="store.assistantContext.word" class="wf-muted" data-testid="assistant-context-word">
            已带入当前单词/搭配：<b class="wf-strong">{{ store.assistantContext.word }}</b>（可在下方修改）
          </span>
        </div>

        <!-- target word -->
        <label class="wf-field" for="wf-assistant-word">
          <span>目标单词（带「需单词」的快捷问题会使用它）</span>
          <input
            id="wf-assistant-word"
            ref="wordEl"
            v-model="wordInput"
            class="wf-input"
            type="text"
            maxlength="128"
            autocomplete="off"
            placeholder="输入英文单词，例如 address"
            data-testid="assistant-word-input"
          >
        </label>
        <p v-if="inputError" class="wf-alert" role="alert" style="margin: 0">{{ inputError }}</p>

        <!-- quick actions -->
        <div class="wf-quick-grid" role="group" aria-label="快捷问题">
          <button
            v-for="action in QUICK_ACTIONS"
            :key="action.kind"
            type="button"
            class="wf-quick"
            :aria-pressed="kind === action.kind"
            :data-testid="'assistant-quick-' + action.kind"
            :disabled="loading"
            @click="runSuggest(action.kind)"
          >
            <AppIcon :name="action.needWord ? 'vocab' : 'sparkle'" :size="15" />
            <span>{{ action.label }}</span>
            <small v-if="action.needWord" style="margin-left: auto; opacity: .72">需单词</small>
          </button>
        </div>

        <!-- loading -->
        <div v-if="loading" class="wf-coach-card" role="status" aria-live="polite" data-testid="assistant-loading">
          <div class="wf-row">
            <span class="wf-orb-mini"></span>
            <b>正在生成「{{ KIND_LABELS[kind] || kind }}」建议…</b>
          </div>
          <p class="wf-muted">request_id：<code>{{ activeRequestId }}</code></p>
          <div class="wf-skeleton wf-skel-line" style="width: 88%"></div>
          <div class="wf-skeleton wf-skel-line" style="width: 72%"></div>
          <div class="wf-skeleton wf-skel-line" style="width: 60%"></div>
          <div class="wf-actions">
            <button type="button" class="wf-btn wf-btn-sm" :class="{'is-busy': cancelBusy}" data-testid="assistant-cancel" :disabled="cancelBusy" @click="cancelRequest">
              {{ cancelBusy ? '正在取消…' : '取消本次请求' }}
            </button>
          </div>
          <p v-if="cancelMessage" class="wf-muted">{{ cancelMessage }}</p>
        </div>

        <!-- request error -->
        <div v-else-if="reqError" class="wf-alert" role="alert" data-testid="assistant-error">
          <AppIcon name="alert" :size="18" />
          <span>{{ reqError }}</span>
          <button type="button" class="wf-btn wf-btn-sm" data-testid="assistant-retry" :disabled="loading" @click="runSuggest(kind)">重试（复用同一 request_id）</button>
        </div>

        <!-- response -->
        <div v-else-if="response" class="wf-coach-card" data-testid="assistant-response">
          <div class="wf-row wf-between">
            <b>{{ KIND_LABELS[response.kind] || response.kind }}</b>
            <span class="wf-source-badge" :class="sourceClass(response.source)" data-testid="assistant-source">{{ sourceLabel(response.source) }}</span>
          </div>

          <p v-if="responseWarning" class="wf-alert wf-alert-warn" role="alert" style="margin: 0" data-testid="assistant-warning">
            <AppIcon name="alert" :size="18" />
            <span>{{ responseWarning }} 这不是真实大模型结果，请以提示与重试为准。</span>
          </p>
          <p v-if="sourceNotice" class="wf-alert wf-alert-info" style="margin: 0" data-testid="assistant-source-note">
            <AppIcon name="info" :size="18" />
            <span>{{ sourceNotice }}</span>
          </p>

          <template v-if="response.content">
            <div v-if="response.content.summary" class="wf-coach-block">
              <b>摘要</b>
              <span>{{ response.content.summary }}</span>
            </div>
            <div v-if="response.content.tips && response.content.tips.length" class="wf-coach-block">
              <b>学习提示</b>
              <ul class="wf-coach-list">
                <li v-for="(tip, i) in response.content.tips" :key="i">{{ tip }}</li>
              </ul>
            </div>
            <div v-if="response.content.example" class="wf-coach-block">
              <b>示例</b>
              <span>{{ response.content.example }}</span>
            </div>
            <div v-if="response.content.exercise" class="wf-coach-block wf-coach-exercise" data-testid="assistant-exercise">
              <b>专项练习</b>
              <span v-if="response.content.exercise.question">{{ response.content.exercise.question }}</span>
              <span v-if="response.content.exercise.target_word" class="wf-muted">目标词：{{ response.content.exercise.target_word }}</span>
              <span v-if="response.content.exercise.answer" class="wf-muted">参考答案：{{ response.content.exercise.answer }}</span>
            </div>
          </template>
          <p v-else class="wf-muted">{{ response.message || '服务端未返回建议内容。' }}</p>

          <p class="wf-muted">
            request_id：<code>{{ response.request_id }}</code>
            <template v-if="response.status"> · status: {{ response.status }}</template>
            <template v-if="response.reused"> · 复用上次结果</template>
            <template v-else-if="response.cached"> · 命中缓存</template>
            <template v-if="response.message"> · {{ response.message }}</template>
          </p>
          <div v-if="responseWarning || response.degraded" class="wf-actions">
            <button type="button" class="wf-btn wf-btn-sm" data-testid="assistant-retry" :disabled="loading" @click="runSuggest(kind)">重试</button>
          </div>
        </div>

        <!-- idle hint -->
        <div v-else class="wf-coach-block">
          <b>怎么用</b>
          <span>选择一个快捷问题开始。需要目标词的问题会先要求输入单词；每次请求都会显示来源（mock / cache / local_fallback / none 等）。</span>
        </div>

        <!-- history -->
        <section class="wf-stack-sm" aria-label="历史建议">
          <div class="wf-row wf-between">
            <b style="font-size: 13.5px">历史建议</b>
            <span class="wf-row">
              <button type="button" class="wf-btn wf-btn-ghost wf-btn-sm" :class="{'is-busy': historyLoading}" :disabled="historyLoading" @click="loadHistory()">刷新</button>
              <template v-if="history.length">
                <button v-if="!confirmClear" type="button" class="wf-btn wf-btn-ghost wf-btn-sm" data-testid="assistant-clear-history" @click="confirmClear = true">清空历史</button>
                <template v-else>
                  <button type="button" class="wf-btn wf-btn-danger wf-btn-sm" :class="{'is-busy': clearBusy}" data-testid="assistant-confirm-clear" :disabled="clearBusy" @click="clearHistory">{{ clearBusy ? '正在清空…' : '确认清空' }}</button>
                  <button type="button" class="wf-btn wf-btn-ghost wf-btn-sm" :disabled="clearBusy" @click="confirmClear = false">取消</button>
                </template>
              </template>
            </span>
          </div>
          <p v-if="historyError" class="wf-alert" role="alert" style="margin: 0">
            <span>{{ historyError }}</span>
            <button type="button" class="wf-btn wf-btn-sm" @click="loadHistory()">重试</button>
          </p>
          <div v-if="historyLoading && !history.length" aria-hidden="true">
            <div class="wf-skeleton" style="height: 56px; margin-bottom: 8px"></div>
            <div class="wf-skeleton" style="height: 56px"></div>
          </div>
          <p v-else-if="!history.length" class="wf-muted">还没有历史建议记录。</p>
          <div v-else class="wf-history-list">
            <button
              v-for="item in history"
              :key="item.request_id"
              type="button"
              class="wf-history-item"
              :aria-expanded="expandedHistory === item.request_id"
              data-testid="assistant-history-item"
              @click="toggleHistory(item)"
            >
              <span class="wf-row wf-between">
                <b>{{ item.kind_label || KIND_LABELS[item.kind] || item.kind }}<template v-if="item.word"> · {{ item.word }}</template></b>
                <span class="wf-chip wf-chip-plain">{{ shortSource(item.source) }}</span>
              </span>
              <span v-if="item.content?.summary" class="wf-muted">{{ item.content.summary.slice(0, 96) }}{{ item.content.summary.length > 96 ? '…' : '' }}</span>
              <span class="wf-muted">{{ formatDateTime(item.completed_at || item.created_at || 0) }} · {{ item.validation_passed ? '校验通过' : '未通过校验' }}</span>
              <template v-if="expandedHistory === item.request_id && item.content">
                <span v-if="item.content.tips && item.content.tips.length" class="wf-muted">提示：{{ item.content.tips.join('；') }}</span>
                <span v-if="item.content.example" class="wf-muted">示例：{{ item.content.example }}</span>
              </template>
            </button>
          </div>
        </section>
      </div>
    </aside>
  </Transition>
</template>
