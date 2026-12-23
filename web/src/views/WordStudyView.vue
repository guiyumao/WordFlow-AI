<script setup lang="ts">
/**
 * Word study: two real rounds (EN→ZH, example hint) with real options from the same book,
 * then an answer-reveal card that auto-submits ONE FSRS review rating based on real performance.
 */
import {computed, onMounted, onUnmounted, reactive, ref, watch} from 'vue';
import {api, why} from '../api';
import {useLearnerStore} from '../store';
import type {PublishedScene} from '../types';
import type {
  VocabMeaning, VocabPack, VocabQueueResponse, VocabReviewResponse, VocabPackWordsResponse, VocabWord,
} from '../wfTypes';
import {matchScenePhoto, photoUrl, type PhotoCredit} from '../sceneCatalog';
import {formatInterval, formatTime, normalizeAnswer, seededShuffle} from '../format';
import AppIcon from '../ui/AppIcon.vue';
import AssistantTrigger from '../ui/AssistantTrigger.vue';
import ProgressBar from '../ui/ProgressBar.vue';
import {canSpeak, speak} from '../ui/tts';

const store = useLearnerStore();

type Phase = 'intro' | 'loading' | 'card' | 'done';
type Step = 'meaning' | 'example' | 'reveal';
type Rating = 1 | 2 | 3 | 4;

interface WordRun {
  shownAt: number;
  r1Mode: 'choices' | 'recall';
  r1Options: string[];
  r1CorrectText: string;
  r1Choice: string | null;
  r1Answered: boolean;
  r1FirstTry: boolean;
  r1Revealed: boolean;
  r2Available: boolean;
  r2Mode: 'choices' | 'recall';
  r2Options: string[];
  r2WrongChoices: string[];
  r2FirstTryCorrect: boolean;
  r2Attempts: number;
  r2Done: boolean;
  r2Solved: boolean;
  r2Failed: boolean;
  step: Step;
  feedback: string;
  feedbackTone: 'info' | 'good' | 'warn';
  rating: Rating;
  submitting: boolean;
  submitted: boolean;
  review: VocabReviewResponse['review'] | null;
  submitError: string;
}

const RATING_LABELS: Record<number, string> = {1: '重来（不认识）', 2: '模糊', 3: '认识', 4: '熟练'};
const SESSION_NOTE = '评分使用与 Android 相同的 word_id / pack_id 与 p14-fsrs-variant-1 调度（非官方 FSRS 权重），会写入学习进度与复习日志。';

const phase = ref<Phase>('intro');
const packId = ref(store.vocabPackPref || 'CET4');
const queue = ref<VocabWord[]>([]);
const queueMeta = ref({due: 0, new: 0});
const pool = ref<VocabWord[]>([]);
const poolError = ref('');
const queueLoading = ref(false);
const queueError = ref('');
const index = ref(0);
const run = ref<WordRun | null>(null);
const doneReason = ref<'' | 'empty'>('');
const phoneticAccent = ref<'us' | 'uk'>('us');
const ttsError = ref('');
const revealImageBroken = ref(false);
const session = reactive({rated: 0, good: 0, hard: 0, again: 0, firstTry: 0});

const current = computed<VocabWord | null>(() => queue.value[index.value] || null);
const currentPack = computed<VocabPack | null>(() => store.packs.find(pack => pack.id === packId.value) || null);
const packName = computed(() => currentPack.value?.name || packId.value);
const progressPercent = computed(() => (queue.value.length ? index.value / queue.value.length : 0));

const phoneticText = computed(() => {
  const word = current.value;
  if (!word) return '';
  const us = (word.phonetic_us || '').trim();
  const uk = (word.phonetic_uk || '').trim();
  if (phoneticAccent.value === 'uk' && uk) return uk;
  if (phoneticAccent.value === 'us' && us) return us;
  return (word.phonetic || us || uk || '').trim();
});
const hasUsPhonetic = computed(() => !!current.value?.phonetic_us);
const hasUkPhonetic = computed(() => !!current.value?.phonetic_uk);

/* ---------- option helpers ---------- */
function meaningText(word: VocabWord): string {
  return (word.meanings || [])
    .map((item: VocabMeaning) => `${item.pos ? item.pos + ' ' : ''}${item.meaning}`)
    .join('；');
}

function mergedPool(): VocabWord[] {
  const seen = new Set<number>();
  const list: VocabWord[] = [];
  for (const word of [...pool.value, ...queue.value]) {
    if (seen.has(word.id)) continue;
    seen.add(word.id);
    list.push(word);
  }
  return list;
}

function buildOptions(word: VocabWord, poolWords: VocabWord[], seed: number): {options: string[]; correct: string; enough: boolean} {
  const correct = meaningText(word);
  const seen = new Set<string>([correct]);
  const distractors: string[] = [];
  for (const other of poolWords) {
    if (other.id === word.id) continue;
    const text = meaningText(other);
    if (!text || seen.has(text)) continue;
    seen.add(text);
    distractors.push(text);
    if (distractors.length === 3) break;
  }
  if (distractors.length < 3) return {options: [], correct, enough: false};
  return {options: seededShuffle([correct, ...distractors], seed), correct, enough: true};
}

function escapeRe(value: string): string {
  return value.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
}

function maskWord(sentence: string, word: string): string {
  try {
    return sentence.replace(new RegExp(`\\b${escapeRe(word)}(?:s|es|ed|d|ing|ies|ied)?\\b`, 'gi'), '______');
  } catch {
    return sentence;
  }
}

const maskedExampleParts = computed(() => {
  const word = current.value;
  const example = word?.examples?.[0];
  if (!word || !example) return [''];
  return maskWord(example.en, word.word).split('______');
});

const revealScene = computed<{scene: PublishedScene; photo: PhotoCredit} | null>(() => {
  const word = current.value;
  if (!word) return null;
  const target = normalizeAnswer(word.word);
  for (const scene of store.scenes) {
    if (normalizeAnswer(scene.content.target) !== target) continue;
    const match = matchScenePhoto(scene.content, store.manifest);
    if (match.photo) return {scene, photo: match.photo};
  }
  return null;
});

/* ---------- word lifecycle ---------- */
function initWord(): void {
  const word = queue.value[index.value];
  if (!word) {
    phase.value = 'done';
    return;
  }
  ttsError.value = '';
  revealImageBroken.value = false;
  const poolWords = mergedPool();
  const round1 = buildOptions(word, poolWords, word.id * 7919 + index.value + 1);
  const hasExample = !!(word.examples && word.examples.length && word.examples[0]?.en);
  const round2 = hasExample ? buildOptions(word, poolWords, word.id * 104729 + index.value + 7) : {options: [], correct: meaningText(word), enough: false};
  run.value = {
    shownAt: Date.now(),
    r1Mode: round1.enough ? 'choices' : 'recall',
    r1Options: round1.options,
    r1CorrectText: round1.correct,
    r1Choice: null,
    r1Answered: false,
    r1FirstTry: false,
    r1Revealed: false,
    r2Available: hasExample,
    r2Mode: round2.enough ? 'choices' : 'recall',
    r2Options: round2.enough ? round2.options : [],
    r2WrongChoices: [],
    r2FirstTryCorrect: false,
    r2Attempts: 0,
    r2Done: false,
    r2Solved: false,
    r2Failed: false,
    step: 'meaning',
    feedback: '',
    feedbackTone: 'info',
    rating: 1,
    submitting: false,
    submitted: false,
    review: null,
    submitError: '',
  };
}

async function startQueue(target = packId.value): Promise<void> {
  if (queueLoading.value) return;
  const resolved = store.packs.some(pack => pack.id === target)
    ? target
    : (store.packs.find(pack => pack.id === store.vocabPackPref)?.id || store.packs[0]?.id || target);
  packId.value = resolved;
  store.setVocabPackPreference(resolved);
  queueLoading.value = true;
  queueError.value = '';
  poolError.value = '';
  ttsError.value = '';
  phase.value = 'loading';
  try {
    const [queueResponse, poolResponse] = await Promise.all([
      api<VocabQueueResponse>(`/vocab/queue?pack_id=${encodeURIComponent(resolved)}&mode=mixed&limit=10`),
      api<VocabPackWordsResponse>(`/vocab/packs/${encodeURIComponent(resolved)}/words?limit=100&offset=0`)
        .catch((error: unknown) => {
          poolError.value = why(error);
          return null;
        }),
    ]);
    queue.value = queueResponse.items;
    queueMeta.value = {due: queueResponse.due_count, new: queueResponse.new_count};
    pool.value = poolResponse?.items || [];
    index.value = 0;
    session.rated = 0;
    session.good = 0;
    session.hard = 0;
    session.again = 0;
    session.firstTry = 0;
    run.value = null;
    if (!queue.value.length) {
      doneReason.value = 'empty';
      phase.value = 'done';
      return;
    }
    doneReason.value = '';
    phase.value = 'card';
    initWord();
  } catch (error) {
    queueError.value = why(error);
    phase.value = 'intro';
  } finally {
    queueLoading.value = false;
  }
}

function selectPackIntro(id: string): void {
  packId.value = id;
  store.setVocabPackPreference(id);
}

function backToIntro(): void {
  if (run.value?.submitting) return;
  phase.value = 'intro';
  queue.value = [];
  run.value = null;
  doneReason.value = '';
}

function restartRound(): void {
  if (run.value?.submitting || queueLoading.value) return;
  void startQueue(packId.value);
}

function onSessionPackChange(event: Event): void {
  const value = (event.target as HTMLSelectElement).value;
  if (run.value?.submitting) return;
  void startQueue(value);
}

/* ---------- rounds ---------- */
function chooseMeaning(option: string): void {
  const state = run.value;
  if (!state || state.r1Answered || state.r1Mode !== 'choices') return;
  state.r1Choice = option;
  state.r1Answered = true;
  if (option === state.r1CorrectText) {
    state.r1FirstTry = true;
    state.r1Revealed = false;
    state.feedback = '回答正确！';
    state.feedbackTone = 'good';
  } else {
    state.feedback = `回答错误，正确答案是「${state.r1CorrectText}」。`;
    state.feedbackTone = 'warn';
  }
}

function revealRecall(): void {
  const state = run.value;
  if (!state || state.r1Answered) return;
  state.r1Revealed = true;
  state.r1Answered = true;
  state.r1FirstTry = false;
  state.feedback = '已显示释义：本轮记为「看答案」，不计独立答对。';
  state.feedbackTone = 'warn';
}

function continueFromMeaning(): void {
  const state = run.value;
  if (!state || !state.r1Answered) return;
  if (state.r2Available) {
    state.step = 'example';
    state.feedback = '';
    state.feedbackTone = 'info';
  } else {
    enterReveal();
  }
}

function chooseExampleMeaning(option: string): void {
  const state = run.value;
  if (!state || state.step !== 'example' || state.r2Done || state.r2Mode !== 'choices') return;
  if (state.r2WrongChoices.includes(option)) return;
  state.r2Attempts += 1;
  if (option === state.r1CorrectText) {
    state.r2Solved = true;
    state.r2Done = true;
    if (state.r2Attempts === 1) state.r2FirstTryCorrect = true;
    state.feedback = state.r2Attempts === 1 ? '回答正确！' : '第二次选对了，本轮记为「提示后答对」。';
    state.feedbackTone = 'good';
    return;
  }
  state.r2WrongChoices = [...state.r2WrongChoices, option];
  if (state.r2Attempts === 1) {
    state.feedback = '这个释义不对，结合例句再试一次。';
    state.feedbackTone = 'warn';
  } else {
    state.r2Failed = true;
    state.r2Done = true;
    state.feedback = `两次未选对，正确答案是「${state.r1CorrectText}」。`;
    state.feedbackTone = 'warn';
  }
}

function revealExampleAnswer(): void {
  const state = run.value;
  if (!state || state.r2Done) return;
  state.r2Done = true;
  state.r2Failed = true;
  state.r2Solved = false;
  state.feedback = `已显示答案：${state.r1CorrectText}（本轮记为未掌握）`;
  state.feedbackTone = 'warn';
}

function computeRating(state: WordRun): Rating {
  if (state.r1Revealed) return 1; // recall mode revealed the answer
  if (state.r2Available) {
    if (!state.r2Solved) return 1; // two misses or revealed answer
    if (state.r1FirstTry && state.r2FirstTryCorrect) return 3;
    return 2;
  }
  return state.r1FirstTry ? 3 : 2;
}

function enterReveal(): void {
  const state = run.value;
  if (!state) return;
  if (state.step === 'example' && !state.r2Done) return;
  if (state.submitted || state.submitting) {
    state.step = 'reveal';
    return;
  }
  state.step = 'reveal';
  state.rating = computeRating(state);
  state.feedback = '';
  state.feedbackTone = 'info';
  void submitReview();
}

async function submitReview(): Promise<void> {
  const word = current.value;
  const state = run.value;
  if (!word || !state || state.submitting || state.submitted) return;
  state.submitting = true;
  state.submitError = '';
  const duration = Math.max(200, Math.min(Date.now() - state.shownAt, 600000));
  try {
    const response = await api<VocabReviewResponse>('/vocab/review', 'POST', {
      word_id: word.id,
      pack_id: word.pack_id || packId.value,
      rating: state.rating,
      duration_ms: duration,
    });
    state.review = response.review;
    state.submitted = true;
    session.rated += 1;
    if (state.rating === 3) session.good += 1;
    else if (state.rating === 2) session.hard += 1;
    else session.again += 1;
    if (state.r1FirstTry && (!state.r2Available || state.r2FirstTryCorrect)) session.firstTry += 1;
    // Cross-module sync: a saved rating refreshes stats, sync progress and pack progress.
    void store.refreshAfterStudy('review');
  } catch (error) {
    state.submitError = why(error);
  } finally {
    state.submitting = false;
  }
}

function nextWord(): void {
  const state = run.value;
  if (!state || !state.submitted || state.submitting) return;
  if (index.value + 1 >= queue.value.length) {
    phase.value = 'done';
    run.value = null;
    return;
  }
  index.value += 1;
  initWord();
}

function speakWord(): void {
  const word = current.value;
  if (!word) return;
  ttsError.value = '';
  const ok = speak(word.word, {
    lang: phoneticAccent.value === 'uk' ? 'en-GB' : 'en-US',
    onError: message => {
      ttsError.value = message;
    },
  });
  if (!ok && !ttsError.value) ttsError.value = '当前浏览器无法朗读该单词。';
}

/* ---------- context / lifecycle ---------- */
function syncContext(): void {
  const word = current.value;
  store.setAssistantContext({page: '背词', word: phase.value === 'card' ? (word?.word || '') : '', detail: packName.value});
}

watch([current, currentPack, phase], syncContext);
watch(() => store.packs, packs => {
  if (!packs.length) return;
  if (!packs.some(pack => pack.id === packId.value)) {
    packId.value = packs.find(pack => pack.id === store.vocabPackPref)?.id || packs[0].id;
  }
});

onMounted(() => {
  if (!store.packs.length && !store.packsLoading && !store.packsError) void store.loadPacks();
  if (!store.manifest.length && !store.manifestLoading && !store.manifestError) void store.loadManifestData();
  if (!canSpeak()) ttsError.value = '';
  syncContext();
});

onUnmounted(() => {
  store.setAssistantContext({page: '背词', word: '', detail: ''});
});
</script>

<template>
  <div class="wf-page">
    <div class="wf-page-head">
      <div class="wf-stack-sm">
        <p class="wf-eyebrow">VOCABULARY</p>
        <h1 class="wf-h1">背词</h1>
        <p class="wf-muted">先英译中，再用真实例句巩固；两轮结束后由系统按本轮表现自动提交复习评分。</p>
      </div>
      <AssistantTrigger />
    </div>

    <!-- intro: choose pack -->
    <template v-if="phase === 'intro'">
      <div class="wf-stack-lg">
        <section class="wf-card wf-card-lg">
          <div class="wf-card-head">
            <div class="wf-stack-sm">
              <p class="wf-eyebrow">WORD PACKS</p>
              <h2 class="wf-h2">选择词书</h2>
              <p class="wf-muted">已学、词数与待复习来自 /vocab/packs 的真实进度。</p>
            </div>
            <button type="button" class="wf-btn wf-btn-ghost wf-btn-sm" :class="{'is-busy': store.packsLoading}" :disabled="store.packsLoading" @click="store.loadPacks()">
              <AppIcon name="refresh" :size="16" :class="{'wf-spin': store.packsLoading}" />
              <span>刷新词书</span>
            </button>
          </div>
          <p v-if="store.packsError && !store.packs.length" class="wf-alert" role="alert">
            <AppIcon name="alert" :size="18" />
            <span>{{ store.packsError }}</span>
            <button type="button" class="wf-btn wf-btn-sm" @click="store.loadPacks()">重试</button>
          </p>
          <div v-else-if="store.packsLoading && !store.packs.length" class="wf-pack-grid" aria-hidden="true">
            <div v-for="n in 6" :key="n" class="wf-skeleton" style="height: 112px; border-radius: 16px"></div>
          </div>
          <div v-else-if="!store.packs.length" class="wf-empty">
            <strong>暂无词书</strong>
            <span>连接成功后这里会显示可用词书。</span>
          </div>
          <div v-else class="wf-pack-grid">
            <button
              v-for="pack in store.packs"
              :key="pack.id"
              type="button"
              class="wf-pack"
              :class="{active: pack.id === packId}"
              :aria-pressed="pack.id === packId"
              :data-testid="'vocab-pack-' + pack.id"
              @click="selectPackIntro(pack.id)"
            >
              <strong>{{ pack.name }}</strong>
              <span class="wf-muted">{{ pack.subtitle || pack.id }}</span>
              <span class="wf-pack-meta">已学 {{ pack.learned }} / {{ pack.word_count }} 词<span v-if="pack.due"> · 待复习 {{ pack.due }}</span></span>
              <ProgressBar :value="pack.learned" :max="Math.max(1, pack.word_count)" :label="`${pack.name} 已学进度`" />
            </button>
          </div>
        </section>

        <section class="wf-card wf-card-lg">
          <div class="wf-stack">
            <p class="wf-eyebrow">START A ROUND</p>
            <h2 class="wf-h2">本轮：{{ currentPack?.name || packId }}</h2>
            <p v-if="currentPack" class="wf-muted">
              已学 {{ currentPack.learned }} / {{ currentPack.word_count }} 词 · 待复习 {{ currentPack.due }} 词 · 一次取最多 10 个词（新词与到期复习混合）。
            </p>
            <p v-if="poolError" class="wf-alert wf-alert-warn">
              <span>未能读取完整词池：{{ poolError }}。若同词书可用的真实释义不足 4 个，会用「先回想→显示释义」代替选项，不编造干扰项。</span>
            </p>
            <p v-if="queueError" class="wf-alert" role="alert">
              <AppIcon name="alert" :size="18" />
              <span>准备词卡失败：{{ queueError }}</span>
              <button type="button" class="wf-btn wf-btn-sm" @click="startQueue(packId)">重试</button>
            </p>
            <div class="wf-actions">
              <button
                type="button"
                class="wf-btn wf-btn-primary wf-btn-lg"
                :class="{'is-busy': queueLoading}"
                data-testid="vocab-start"
                v-ripple
                :disabled="!store.packs.length || queueLoading"
                @click="startQueue(packId)"
              >
                <span>{{ currentPack && currentPack.learned > 0 ? '继续学习' : '开始学习' }}</span>
                <AppIcon name="arrow-right" />
              </button>
              <button type="button" class="wf-btn wf-btn-ghost" :disabled="store.packsLoading" @click="store.loadPacks()">刷新词书进度</button>
            </div>
            <p class="wf-source-note">{{ SESSION_NOTE }}</p>
            <p class="wf-source-note">浏览器只保存你上次选择的词书（localStorage），学习记录全部通过 /vocab/review 写入你的账号。</p>
          </div>
        </section>
      </div>
    </template>

    <!-- loading -->
    <template v-else-if="phase === 'loading'">
      <section class="wf-card wf-card-lg" role="status" aria-live="polite">
        <div class="wf-skel-title wf-skeleton"></div>
        <div class="wf-skeleton wf-skel-line" style="width: 72%"></div>
        <div class="wf-skeleton" style="height: 58px; margin: 14px 0"></div>
        <div v-for="n in 4" :key="n" class="wf-skeleton" style="height: 54px; margin: 10px 0; border-radius: 16px"></div>
        <p class="wf-muted" style="margin-top: 14px">正在准备词卡…</p>
      </section>
    </template>

    <!-- active round -->
    <template v-else-if="phase === 'card' && current && run">
      <section class="wf-vocab-session-top" data-testid="vocab-session-top">
        <div class="wf-session-row">
          <div class="wf-row">
            <label class="wf-field" style="min-width: 190px">
              <span>词书</span>
              <select
                class="wf-input"
                :value="packId"
                :disabled="run.submitting || queueLoading"
                aria-label="切换词书"
                data-testid="vocab-pack-select"
                @change="onSessionPackChange"
              >
                <option v-for="pack in store.packs" :key="pack.id" :value="pack.id">{{ pack.name }}（{{ pack.learned }}/{{ pack.word_count }}）</option>
              </select>
            </label>
            <div class="wf-chip-row">
              <span class="wf-chip wf-chip-plain">新词 {{ queueMeta.new }}</span>
              <span class="wf-chip wf-chip-accent">到期 {{ queueMeta.due }}</span>
            </div>
          </div>
          <div class="wf-actions">
            <button type="button" class="wf-btn wf-btn-sm" :class="{'is-busy': queueLoading}" data-testid="vocab-restart" :disabled="run.submitting || queueLoading" @click="restartRound">
              <AppIcon name="refresh" :size="15" :class="{'wf-spin': queueLoading}" />
              <span>重来</span>
            </button>
            <button type="button" class="wf-btn wf-btn-ghost wf-btn-sm" data-testid="vocab-exit" :disabled="run.submitting" @click="backToIntro">退出本轮</button>
          </div>
        </div>
        <div class="wf-session-progress">
          <ProgressBar :value="index" :max="Math.max(1, queue.length)" label="本轮背词进度" />
          <span class="wf-muted" data-testid="vocab-progress">第 {{ index + 1 }} / {{ queue.length }} 词</span>
        </div>
      </section>

      <section class="wf-word-card" data-testid="vocab-card">
        <!-- word hero -->
        <div class="wf-card wf-card-lg">
          <div class="wf-word-hero">
            <span class="wf-chip wf-chip-plain">{{ current.state === 'due' ? '到期复习' : '新词' }} · {{ current.pack_id }}</span>
            <h2 :key="current.word" class="wf-word-big" data-testid="vocab-word">{{ current.word }}</h2>
            <div class="wf-phon">
              <span v-if="phoneticText" data-testid="vocab-phonetic">{{ phoneticText }}</span>
              <span v-if="hasUsPhonetic && hasUkPhonetic" class="wf-phon-toggle" role="group" aria-label="音标口音">
                <button type="button" :aria-pressed="phoneticAccent === 'us'" @click="phoneticAccent = 'us'">US</button>
                <button type="button" :aria-pressed="phoneticAccent === 'uk'" @click="phoneticAccent = 'uk'">UK</button>
              </span>
              <button type="button" class="wf-btn wf-btn-soft wf-btn-sm" data-testid="vocab-speak" aria-label="朗读单词" @click="speakWord">
                <AppIcon name="volume" :size="16" />
                <span>朗读</span>
              </button>
            </div>
            <p v-if="ttsError" class="wf-alert wf-alert-warn" role="alert" style="margin: 6px 0 0" data-testid="vocab-tts-error">
              <AppIcon name="alert" :size="16" />
              <span>{{ ttsError }}</span>
            </p>
          </div>
        </div>

        <!-- round 1: meaning -->
        <div v-if="run.step === 'meaning'" class="wf-card wf-card-lg" data-testid="vocab-round-meaning">
          <p class="wf-eyebrow">ROUND 1 / 英译中</p>
          <template v-if="run.r1Mode === 'choices'">
            <p class="wf-muted" style="margin-bottom: 12px">选出正确的中文释义（干扰项来自同词书的真实单词，不编造）。</p>
            <div class="wf-options" role="group" aria-label="选择中文释义">
              <button
                v-for="(option, optionIndex) in run.r1Options"
                :key="option"
                type="button"
                class="wf-option"
                :class="{
                  correct: run.r1Answered && option === run.r1CorrectText,
                  wrong: run.r1Answered && run.r1Choice === option && option !== run.r1CorrectText,
                  dimmed: run.r1Answered && option !== run.r1CorrectText && option !== run.r1Choice,
                }"
                :disabled="run.r1Answered"
                data-testid="vocab-option"
                @click="chooseMeaning(option)"
              >
                <span class="wf-option-key">{{ String.fromCharCode(65 + optionIndex) }}</span>
                <span>{{ option }}</span>
              </button>
            </div>
          </template>
          <template v-else>
            <p class="wf-muted" style="margin-bottom: 10px">同词书真实词池不足 4 个不同释义，因此不提供选择题，先在心里回想它的意思，再显示释义。</p>
            <button type="button" class="wf-btn wf-btn-primary" data-testid="vocab-reveal-recall" :disabled="run.r1Answered" v-ripple @click="revealRecall">
              显示释义
            </button>
            <ul v-if="run.r1Revealed" class="wf-meanings wf-answer-reveal" style="margin-top: 12px">
              <li v-for="(meaning, i) in current.meanings" :key="i"><b>{{ meaning.pos }}</b><span>{{ meaning.meaning }}</span></li>
            </ul>
          </template>
          <p v-if="run.feedback" class="wf-practice-feedback" :class="{warn: run.feedbackTone === 'warn'}" role="status" style="margin-top: 12px" data-testid="vocab-feedback">{{ run.feedback }}</p>
          <div v-if="run.r1Answered" class="wf-actions" style="margin-top: 14px">
            <button type="button" class="wf-btn wf-btn-primary" data-testid="vocab-continue" v-ripple @click="continueFromMeaning">
              <span>{{ run.r2Available ? '进入例句提示' : '查看答案并自动提交' }}</span>
              <AppIcon name="arrow-right" />
            </button>
          </div>
          <p v-if="run.r1Mode === 'choices'" class="wf-muted" style="margin-top: 10px">选择后立即判定；本轮不显示例句、图片或学习提示，避免提前泄露答案。</p>
        </div>

        <!-- round 2: example hint -->
        <div v-else-if="run.step === 'example'" class="wf-card wf-card-lg" data-testid="vocab-round-example">
          <p class="wf-eyebrow">ROUND 2 / 例句提示</p>
          <div class="wf-word-sentence" style="margin-bottom: 12px">
            <p class="wf-english">
              <template v-for="(part, partIndex) in maskedExampleParts" :key="partIndex">
                <span v-if="partIndex > 0" class="wf-blank" aria-label="空格">______</span>{{ part }}
              </template>
            </p>
            <p class="wf-muted">{{ current.examples?.[0]?.zh || '' }}</p>
          </div>
          <template v-if="run.r2Mode === 'choices'">
            <p class="wf-muted" style="margin-bottom: 12px">根据例句语境选出正确的中文释义；第一次答错可再试一次。</p>
            <div class="wf-options" role="group" aria-label="根据例句选择中文释义">
              <button
                v-for="(option, optionIndex) in run.r2Options"
                :key="option"
                type="button"
                class="wf-option"
                :class="{
                  correct: run.r2Done && option === run.r1CorrectText,
                  wrong: run.r2WrongChoices.includes(option),
                  dimmed: run.r2Done && option !== run.r1CorrectText,
                }"
                :disabled="run.r2Done || run.r2WrongChoices.includes(option)"
                data-testid="vocab-example-option"
                @click="chooseExampleMeaning(option)"
              >
                <span class="wf-option-key">{{ String.fromCharCode(65 + optionIndex) }}</span>
                <span>{{ option }}</span>
              </button>
            </div>
          </template>
          <template v-else>
            <p class="wf-muted" style="margin-bottom: 10px">同词书真实词池不足 4 个不同释义，无法给出 4 个真实选项；可结合例句先回想，再显示释义。</p>
            <button type="button" class="wf-btn wf-btn-primary" data-testid="vocab-example-reveal" :disabled="run.r2Done" v-ripple @click="revealExampleAnswer">显示释义</button>
            <ul v-if="run.r2Done" class="wf-meanings wf-answer-reveal" style="margin-top: 12px">
              <li v-for="(meaning, i) in current.meanings" :key="i"><b>{{ meaning.pos }}</b><span>{{ meaning.meaning }}</span></li>
            </ul>
          </template>
          <p v-if="run.feedback" class="wf-practice-feedback" :class="{warn: run.feedbackTone === 'warn'}" role="status" style="margin-top: 12px" data-testid="vocab-feedback">{{ run.feedback }}</p>
          <div v-if="run.r2Done" class="wf-actions" style="margin-top: 14px">
            <button type="button" class="wf-btn wf-btn-primary" data-testid="vocab-show-answer" v-ripple @click="enterReveal">
              <span>查看答案并自动提交</span>
              <AppIcon name="arrow-right" />
            </button>
          </div>
        </div>

        <!-- reveal + auto review -->
        <div v-else class="wf-answer-reveal wf-reveal-grid" data-testid="vocab-reveal">
          <div class="wf-card wf-card-lg">
            <p class="wf-eyebrow">ANSWER REVEAL / 答案揭晓</p>
            <div v-if="run.submitting" class="wf-review-status" role="status" data-testid="vocab-review-saving">
              <b><span class="wf-orb-mini" style="margin-right: 8px"></span>正在按本轮表现保存复习评分…</b>
              <p class="wf-muted">提交后按钮会保持禁用，避免重复写入。</p>
            </div>
            <div v-else-if="run.submitError" class="wf-review-status error" role="alert" data-testid="vocab-review-error">
              <b>评分保存失败：{{ run.submitError }}</b>
              <p class="wf-muted">当前词已保留，不会静默跳过；请重试保存后再进入下一词。</p>
              <div class="wf-actions">
                <button type="button" class="wf-btn wf-btn-danger" data-testid="vocab-retry-review" @click="submitReview">重试保存</button>
              </div>
            </div>
            <div v-else-if="run.submitted && run.review" class="wf-review-status success" role="status" data-testid="vocab-review-result">
              <b>已自动提交：{{ RATING_LABELS[run.rating] }}（rating {{ run.rating }}）</b>
              <p class="wf-muted">
                下次复习约 <b class="wf-strong">{{ formatInterval(run.review.interval_days) }}</b>后（{{ formatTime(run.review.due_at, store.tz) }}）· 调度模型 {{ run.review.model || 'p14-fsrs-variant-1' }}
              </p>
              <p class="wf-muted">评分由本轮真实表现自动映射：首次即对 → 认识（3）；提示/二次答对 → 模糊（2）；看答案或两次未答对 → 重来（1）。</p>
            </div>
          </div>

          <div class="wf-card wf-card-lg">
            <div class="wf-reveal-grid">
              <div class="wf-reveal-section">
                <h3>全部词义</h3>
                <ul class="wf-meanings">
                  <li v-for="(meaning, i) in current.meanings" :key="i">
                    <span v-if="i === 0" class="wf-chip wf-chip-accent">重点</span>
                    <b>{{ meaning.pos }}</b><span>{{ meaning.meaning }}</span>
                  </li>
                </ul>
                <p class="wf-muted">「重点」按词义顺序标注首义为主，不代表考试频率排名。</p>
              </div>

              <div class="wf-reveal-section">
                <h3>真实例句</h3>
                <template v-if="current.examples && current.examples.length">
                  <div v-for="(example, i) in current.examples" :key="i" class="wf-example-box">
                    <p class="wf-english">{{ example.en }}</p>
                    <p class="wf-muted">{{ example.zh }}</p>
                  </div>
                </template>
                <p v-else class="wf-muted">当前词条没有提供例句。</p>
              </div>

              <div class="wf-reveal-section">
                <h3>学习提示</h3>
                <p v-if="current.cue" class="wf-cue-box">学习提示（cue）：{{ current.cue }}</p>
                <p v-else class="wf-muted">当前词条没有提供学习提示。</p>
                <p class="wf-muted" data-testid="vocab-no-collocation">搭配/词根词缀：当前词库未提供搭配/词根词缀数据。</p>
              </div>

              <div class="wf-reveal-section">
                <h3>场景配图</h3>
                <template v-if="revealScene && !revealImageBroken">
                  <div class="wf-photo wf-photo-16-10">
                    <img
                      :src="photoUrl(revealScene.photo.file)"
                      :alt="revealScene.photo.caption"
                      data-testid="vocab-scene-photo"
                      @error="revealImageBroken = true"
                    >
                  </div>
                  <div class="wf-credit">
                    <span class="wf-credit-title">{{ revealScene.scene.content.scene }} · {{ revealScene.photo.caption }}</span>
                    <span>作者：{{ revealScene.photo.author }} · 许可证：<a :href="revealScene.photo.licenseUrl" target="_blank" rel="noopener noreferrer">{{ revealScene.photo.license }}</a></span>
                    <span>来源：<a :href="revealScene.photo.source" target="_blank" rel="noopener noreferrer">{{ revealScene.photo.title }}（Wikimedia Commons）</a></span>
                  </div>
                </template>
                <template v-else>
                  <div class="wf-photo-placeholder" data-testid="vocab-no-scene-photo">
                    <span class="wf-photo-letter">{{ current.word.slice(0, 1).toUpperCase() }}</span>
                    <small>{{ store.manifestError && !store.manifest.length ? '场景图清单暂不可用' : revealImageBroken ? '图片加载失败' : '本词暂无匹配授权场景图' }}</small>
                  </div>
                  <p class="wf-muted">仅当已发布场景的目标词与本词精确匹配、且搭配命中授权图片清单时才展示配图；不使用无关图片。</p>
                </template>
              </div>
            </div>

            <div class="wf-actions" style="margin-top: 16px">
              <button
                type="button"
                class="wf-btn wf-btn-primary wf-btn-lg"
                :class="{'is-busy': run.submitting}"
                data-testid="vocab-next"
                v-ripple
                :disabled="run.submitting || !run.submitted"
                @click="nextWord"
              >
                <span>{{ index + 1 >= queue.length ? '查看本轮结果' : '下一词' }}</span>
                <AppIcon name="arrow-right" />
              </button>
              <span v-if="!run.submitted && !run.submitting" class="wf-muted">评分保存成功后才能进入下一词（重试不会跳过当前词）。</span>
            </div>
          </div>
        </div>
      </section>
      <p class="wf-source-note" style="margin-top: 14px">{{ SESSION_NOTE }}</p>
    </template>

    <!-- done -->
    <template v-else-if="phase === 'done'">
      <section class="wf-card wf-card-lg" data-testid="vocab-done">
        <p class="wf-eyebrow">ROUND COMPLETE</p>
        <h2 class="wf-h2">{{ session.rated ? '本轮完成' : '暂无需要学习的词' }}</h2>
        <template v-if="session.rated">
          <p class="wf-muted">本轮共完成 {{ session.rated }} 个词，评分均已写入你的账号。</p>
          <div class="wf-done-stats" style="margin: 14px 0">
            <div class="wf-metric"><b>{{ session.rated }}</b><small>本轮词数</small></div>
            <div class="wf-metric"><b>{{ session.firstTry }}</b><small>首次即对</small></div>
            <div class="wf-metric"><b>{{ session.good }}</b><small>认识（rating 3）</small></div>
            <div class="wf-metric"><b>{{ session.hard }}</b><small>模糊（rating 2）</small></div>
            <div class="wf-metric"><b>{{ session.again }}</b><small>重来（rating 1）</small></div>
          </div>
        </template>
        <p v-else class="wf-muted">这本词书的新词都已学过，且当前没有到期的复习。换一本词书，或稍后再来。</p>
        <p class="wf-source-note" style="margin: 12px 0">
          自动评分说明：首次即对 → 认识（3）；提示/二次答对 → 模糊（2）；看答案或两次未答对 → 重来（1）。系统不会自动给 rating 4（熟练）。
        </p>
        <div class="wf-actions">
          <button type="button" class="wf-btn wf-btn-primary wf-btn-lg" data-testid="vocab-again" v-ripple @click="restartRound">
            <AppIcon name="refresh" :size="17" />
            <span>再来一轮</span>
          </button>
          <button type="button" class="wf-btn" data-testid="vocab-change-pack" @click="backToIntro">换词书</button>
          <button type="button" class="wf-btn wf-btn-ghost" @click="store.openLegacy('p14')">查看学习分析</button>
        </div>
      </section>
    </template>
  </div>
</template>
