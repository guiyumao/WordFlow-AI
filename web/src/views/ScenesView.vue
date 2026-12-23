<script setup lang="ts">
/** Scene library: Bento cards, strict-photo detail panel, and the two-stage practice flow. */
import {computed, nextTick, onMounted, onUnmounted, ref, watch} from 'vue';
import {api, why} from '../api';
import {useLearnerStore} from '../store';
import type {PracticeEvent, PublishedScene} from '../types';
import {
  SCENE_CATEGORIES, classifyScene, matchScenePhoto, matchRoundPhoto, photoReasonText, photoUrl,
  type PhotoCredit, type PhotoMatch, type SceneCategory,
} from '../sceneCatalog';
import {formatTime, independentCount, normalizeAnswer, sceneKey} from '../format';
import AppIcon from '../ui/AppIcon.vue';
import AssistantTrigger from '../ui/AssistantTrigger.vue';
import SpotlightCard from '../ui/SpotlightCard.vue';
import SidePanel from '../ui/SidePanel.vue';

const store = useLearnerStore();

/* ---------- browse ---------- */
const query = ref(store.sceneQuery);
const category = ref<SceneCategory>('全部');
const brokenKeys = ref<Set<string>>(new Set());
const selected = ref<PublishedScene | null>(null);

watch(() => store.sceneQuery, value => {
  if (value !== query.value) query.value = value;
});

function haystack(scene: PublishedScene): string {
  const c = scene.content;
  return [c.scene, c.phrase, c.meaning, c.target, c.first, c.second, c.firstZh, c.secondZh, c.tip].join(' ').toLowerCase();
}

const filteredScenes = computed<PublishedScene[]>(() => {
  const term = query.value.trim().toLowerCase().replace(/\s+/g, ' ');
  return store.scenes.filter(scene => {
    const inCategory = category.value === '全部' || classifyScene(scene.content) === category.value;
    if (!inCategory) return false;
    return !term || haystack(scene).includes(term);
  });
});

const categoryCounts = computed<Record<string, number>>(() => {
  const counts: Record<string, number> = {};
  for (const name of SCENE_CATEGORIES) counts[name] = 0;
  counts['全部'] = store.scenes.length;
  for (const scene of store.scenes) counts[classifyScene(scene.content)]++;
  return counts;
});

const matchedCount = computed(() => store.scenes.filter(scene => matchOf(scene).photo).length);

function matchOf(scene: PublishedScene): PhotoMatch {
  if (store.manifestError && !store.manifest.length) return {photo: null, reason: 'manifest_unavailable'};
  return matchScenePhoto(scene.content, store.manifest);
}

function photoOf(scene: PublishedScene): PhotoCredit | null {
  return matchOf(scene).photo;
}

function cardKey(scene: PublishedScene): string {
  return `card-${scene.id}`;
}

function detailKey(scene: PublishedScene): string {
  return `detail-${scene.id}`;
}

function isBroken(key: string): boolean {
  return brokenKeys.value.has(key);
}

function markBroken(key: string): void {
  const next = new Set(brokenKeys.value);
  next.add(key);
  brokenKeys.value = next;
}

function placeholderText(scene: PublishedScene, match: PhotoMatch, broken: boolean): string {
  if (store.manifestError && !store.manifest.length) return '场景图清单暂不可用';
  if (broken) return '图片加载失败';
  return photoReasonText(match.reason);
}

function resetFilters(): void {
  query.value = '';
  category.value = '全部';
  if (store.sceneQuery) store.sceneQuery = '';
}

/* ---------- progress from real history / synced word progress ---------- */
const eventsByKey = computed<Map<string, PracticeEvent[]>>(() => {
  const map = new Map<string, PracticeEvent[]>();
  for (const event of store.history) {
    const key = event.scene_key || sceneKey(event.target, event.phrase);
    const list = map.get(key) || [];
    list.push(event);
    map.set(key, list);
  }
  return map;
});

function eventsFor(scene: PublishedScene): PracticeEvent[] {
  const target = normalizeAnswer(scene.content.target);
  const phrase = normalizeAnswer(scene.content.phrase);
  const key = sceneKey(target, phrase);
  const direct = eventsByKey.value.get(key);
  const matched = direct ?? store.history.filter(event => (
    normalizeAnswer(event.target) === target && normalizeAnswer(event.phrase) === phrase
  ));
  return [...matched].sort((a, b) => b.completed_at - a.completed_at);
}

function progressInfo(scene: PublishedScene): {label: string; attempted: boolean} {
  const events = eventsFor(scene);
  if (events.length) {
    const latest = events[0];
    const prefix = events.length > 1 ? `共 ${events.length} 次 · ` : '';
    return {label: `${prefix}独立答对 ${independentCount(latest)}/2 · 最近 ${formatTime(latest.completed_at, store.tz)}`, attempted: true};
  }
  const target = normalizeAnswer(scene.content.target);
  const synced = store.progress.find(row => normalizeAnswer(row.word) === target);
  if (synced) return {label: `已同步单词进度 · 掌握度 ${synced.mastery}（未练场景）`, attempted: false};
  return {label: '未开始', attempted: false};
}

/* ---------- detail panel ---------- */
function openDetail(scene: PublishedScene): void {
  selected.value = scene;
}

function closeDetail(): void {
  selected.value = null;
}

function detailMatch(): PhotoMatch {
  return selected.value ? matchOf(selected.value) : {photo: null, reason: 'no_phrase'};
}

function detailPhoto(): PhotoCredit | null {
  return detailMatch().photo;
}

/* ---------- scene practice (same two-stage contract as before) ---------- */
type Stage = 0 | 1 | 2 | 3;
const active = ref<PublishedScene | null>(null);
const stage = ref<Stage>(0);
const answer = ref('');
const firstAttempt = ref(true);
const independent = ref<boolean[]>([false, false]);
const feedback = ref('');
const feedbackTone = ref<'info' | 'warn'>('info');
const saving = ref(false);
const saved = ref(false);
const saveError = ref('');
const attemptId = ref('');
let completedAt = 0;
const answerInput = ref<HTMLInputElement | null>(null);

function newId(): string {
  try {
    return crypto.randomUUID();
  } catch {
    return 'web-' + Date.now() + '-' + Math.random().toString(16).slice(2);
  }
}

function escapeRe(value: string): string {
  return value.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
}

function maskTerm(sentence: string, term: string): string {
  try {
    return sentence.replace(new RegExp(`(?<![a-z'-])${escapeRe(term)}(?![a-z'-])`, 'gi'), '______');
  } catch {
    return sentence;
  }
}

const expectedRaw = computed(() => {
  const scene = active.value;
  if (!scene) return '';
  return stage.value === 1 ? scene.content.target : scene.content.phrase;
});

const maskedParts = computed(() => {
  const scene = active.value;
  if (!scene) return [''];
  const sentence = stage.value === 1
    ? maskTerm(scene.content.first, scene.content.target)
    : maskTerm(scene.content.second, scene.content.phrase);
  return sentence.split('______');
});

function startPractice(scene: PublishedScene): void {
  selected.value = null;
  active.value = scene;
  stage.value = 0;
  answer.value = '';
  firstAttempt.value = true;
  independent.value = [false, false];
  feedback.value = '';
  feedbackTone.value = 'info';
  saving.value = false;
  saved.value = false;
  saveError.value = '';
  attemptId.value = '';
  completedAt = 0;
  window.scrollTo(0, 0);
}

function focusAnswer(): void {
  void nextTick(() => answerInput.value?.focus());
}

function beginRecall(): void {
  if (saving.value) return;
  stage.value = 1;
  answer.value = '';
  firstAttempt.value = true;
  independent.value = [false, false];
  feedback.value = '';
  feedbackTone.value = 'info';
  saved.value = false;
  saveError.value = '';
  attemptId.value = '';
  completedAt = 0;
  focusAnswer();
}

function reveal(): void {
  firstAttempt.value = false;
  feedback.value = `答案：${expectedRaw.value}（已显示答案，本阶段不计入独立答对）`;
  feedbackTone.value = 'warn';
}

function check(): void {
  const scene = active.value;
  if (!scene || (stage.value !== 1 && stage.value !== 2)) return;
  const expected = normalizeAnswer(expectedRaw.value);
  const actual = normalizeAnswer(answer.value);
  if (!actual) {
    feedback.value = '请先输入答案。';
    feedbackTone.value = 'warn';
    return;
  }
  if (actual === expected) {
    if (stage.value === 1) {
      if (firstAttempt.value) independent.value[0] = true;
      feedback.value = '独立答对了！接下来把搭配用到第二个场景。';
      feedbackTone.value = 'info';
      stage.value = 2;
      answer.value = '';
      firstAttempt.value = true;
      focusAnswer();
    } else {
      if (firstAttempt.value) independent.value[1] = true;
      feedback.value = '';
      feedbackTone.value = 'info';
      finish();
    }
    return;
  }
  firstAttempt.value = false;
  feedbackTone.value = 'warn';
  const left = expected.split(' ');
  const right = actual.split(' ');
  if (right.length !== left.length) {
    feedback.value = `这个答案有 ${left.length} 个词，留意冠词和介词。`;
    return;
  }
  for (let i = 0; i < left.length; i++) {
    if (left[i] !== right[i]) {
      feedback.value = `再想想第 ${i + 1} 个词，它以 ${left[i][0]} 开头。`;
      return;
    }
  }
  feedback.value = '请再试一次';
}

function finish(): void {
  stage.value = 3;
  completedAt = Date.now();
  attemptId.value = newId();
  void submitPractice();
}

async function submitPractice(): Promise<void> {
  const scene = active.value;
  if (!scene || saving.value || saved.value) return;
  saving.value = true;
  saveError.value = '';
  try {
    const target = normalizeAnswer(scene.content.target);
    const phrase = normalizeAnswer(scene.content.phrase);
    await api<PracticeEvent>('/scene-practice', 'POST', {
      id: attemptId.value,
      scene_key: `${target}|${phrase}`.slice(0, 128),
      target,
      phrase,
      first_independent: independent.value[0],
      second_independent: independent.value[1],
      completed_at: completedAt,
    });
    saved.value = true;
    store.toast('练习结果已保存到云端。');
    void store.loadHistory(true);
    void store.loadStats();
  } catch (error) {
    saveError.value = why(error);
  } finally {
    saving.value = false;
  }
}

function closePractice(): void {
  if (saving.value) return;
  active.value = null;
  stage.value = 0;
  answer.value = '';
  feedback.value = '';
  saved.value = false;
  saveError.value = '';
}

function openMedia(): void {
  const scene = active.value || selected.value;
  if (!scene) return;
  store.openLegacy('p12', {p12Word: scene.content.target});
}

function startFromDetail(): void {
  const scene = selected.value;
  if (!scene) return;
  startPractice(scene);
}

const activeRounds = computed(() => (['first', 'second'] as const).map((round) => ({round, ... (active.value ? matchRoundPhoto(active.value.content, store.manifest, round) : {photo: null, reason: 'no_phrase' as const})})));
const activeEvents = computed<PracticeEvent[]>(() => (active.value ? eventsFor(active.value) : []));

/* ---------- pending practice from home / assistant context ---------- */
function maybeStartPending(): void {
  const id = store.pendingPracticeId;
  if (id === null) return;
  const scene = store.scenes.find(item => item.id === id);
  if (scene) {
    store.consumePendingPractice();
    startPractice(scene);
  } else if (store.scenesLoaded) {
    store.consumePendingPractice();
    store.toast('该场景当前不可用，可能已下架。');
  }
}

function syncContext(): void {
  const word = selected.value?.content.phrase || active.value?.content.phrase || '';
  const detail = selected.value?.content.scene || active.value?.content.scene || '';
  store.setAssistantContext({page: '场景库', word, detail});
}

onMounted(() => {
  maybeStartPending();
  if (!store.scenesLoaded && !store.scenesError) void store.loadScenes();
  if (!store.manifest.length && !store.manifestLoading && !store.manifestError) void store.loadManifestData();
  syncContext();
});

watch(() => [store.pendingPracticeId, store.scenes] as const, () => maybeStartPending());
watch([selected, active], () => syncContext());

onUnmounted(() => {
  // Leave context clean for the next page.
  store.setAssistantContext({page: '场景库', word: '', detail: ''});
});
</script>

<template>
  <div class="wf-page">
    <!-- Practice mode -->
    <template v-if="active">
      <div class="wf-page-head">
        <div class="wf-stack-sm">
          <p class="wf-eyebrow">SCENE PRACTICE</p>
          <h1 class="wf-h1">{{ active.content.scene }}</h1>
          <p class="wf-muted">{{ active.content.phrase }} · {{ active.content.meaning }}</p>
        </div>
        <div class="wf-row">
          <AssistantTrigger />
          <button type="button" class="wf-btn wf-btn-ghost" data-testid="practice-back" @click="closePractice">
            <AppIcon name="arrow-left" :size="16" />
            <span>返回场景库</span>
          </button>
        </div>
      </div>

      <section class="wf-practice" data-testid="scene-practice">
        <div class="wf-card wf-card-lg">
          <div class="wf-practice-steps" aria-label="练习步骤">
            <span class="wf-step-dot" :class="{active: stage === 0, done: stage > 0}"><i>1</i>看语境</span>
            <AppIcon name="chevron-right" :size="14" />
            <span class="wf-step-dot" :class="{active: stage === 1, done: stage > 1}"><i>2</i>回忆词头</span>
            <AppIcon name="chevron-right" :size="14" />
            <span class="wf-step-dot" :class="{active: stage === 2, done: stage > 2}"><i>3</i>迁移搭配</span>
            <AppIcon name="chevron-right" :size="14" />
            <span class="wf-step-dot" :class="{active: stage === 3}"><i>4</i>结果</span>
          </div>

          <!-- stage 0: context only, never the photo -->
          <template v-if="stage === 0">
            <div class="wf-stack">
              <div class="wf-detail-block">
                <h3>例句一</h3>
                <div class="wf-detail-sentence">
                  <p class="wf-english">{{ active.content.first }}</p>
                  <p class="wf-muted">{{ active.content.firstZh }}</p>
                </div>
              </div>
              <div class="wf-detail-block">
                <h3>例句二</h3>
                <div class="wf-detail-sentence">
                  <p class="wf-english">{{ active.content.second }}</p>
                  <p class="wf-muted">{{ active.content.secondZh }}</p>
                </div>
              </div>
              <p class="wf-detail-tip"><b>学习提示：</b>{{ active.content.tip }}</p>
              <p class="wf-muted">目标：在场景里独立写出词头 <b class="wf-strong">{{ active.content.target }}</b> 与固定搭配 <b class="wf-strong">{{ active.content.phrase }}</b>。场景配图会在完成练习后揭晓，避免提前泄露答案。</p>
              <div class="wf-actions">
                <button type="button" class="wf-btn wf-btn-primary wf-btn-lg" data-testid="practice-begin" v-ripple @click="beginRecall">
                  <span>遮住答案，开始回忆</span>
                  <AppIcon name="arrow-right" />
                </button>
                <button type="button" class="wf-btn wf-btn-ghost" @click="closePractice">返回场景库</button>
              </div>
            </div>
          </template>

          <!-- stage 1 / 2 -->
          <template v-else-if="stage === 1 || stage === 2">
            <div class="wf-stack">
              <p class="wf-eyebrow">{{ stage === 1 ? '02 / 回忆 · 根据例句一回忆词头' : '03 / 迁移 · 在新语境里写出固定搭配' }}</p>
              <p class="wf-masked" data-testid="practice-masked">
                <template v-for="(part, index) in maskedParts" :key="index">
                  <span v-if="index > 0" class="wf-blank" aria-label="空格">______</span>{{ part }}
                </template>
              </p>
              <p class="wf-muted">{{ stage === 1 ? active.content.firstZh : active.content.secondZh }}</p>
              <form class="wf-practice-answer-form" @submit.prevent="check">
                <label class="wf-field" :for="'wf-answer-' + stage">
                  <span>{{ stage === 1 ? '你的答案：词头' : '你的答案：固定搭配' }}</span>
                  <input
                    :id="'wf-answer-' + stage"
                    ref="answerInput"
                    v-model="answer"
                    class="wf-input"
                    data-testid="practice-answer"
                    autocomplete="off"
                    autocapitalize="off"
                    spellcheck="false"
                    :placeholder="stage === 1 ? '输入词头' : '输入固定搭配'"
                  >
                </label>
                <div class="wf-actions">
                  <button type="submit" class="wf-btn wf-btn-primary" data-testid="practice-check" v-ripple :disabled="!answer.trim()">核对答案</button>
                  <button type="button" class="wf-btn wf-btn-ghost" data-testid="practice-reveal" @click="reveal">显示答案</button>
                  <button type="button" class="wf-btn wf-btn-ghost" @click="closePractice">返回场景库</button>
                </div>
              </form>
              <p v-if="feedback" class="wf-practice-feedback" :class="{warn: feedbackTone === 'warn'}" role="status" data-testid="practice-feedback">{{ feedback }}</p>
              <p class="wf-muted">首次尝试独立答对才计入「独立答对」；查看答案或提示后仍可继续，但本阶段不计独立答对。</p>
            </div>
          </template>

          <!-- stage 3 result -->
          <template v-else-if="stage === 3">
            <div class="wf-stack">
              <p class="wf-eyebrow">RESULT / 练习结果</p>
              <p class="wf-result-count">独立答对 {{ (independent[0] ? 1 : 0) + (independent[1] ? 1 : 0) }} / 2</p>
              <div class="wf-result-marks">
                <span class="wf-chip" :class="independent[0] ? '' : 'wf-chip-warn'">回忆：{{ independent[0] ? '独立答对' : '借助提示' }}</span>
                <span class="wf-chip" :class="independent[1] ? '' : 'wf-chip-warn'">迁移：{{ independent[1] ? '独立答对' : '借助提示' }}</span>
              </div>

              <p v-if="saving" class="wf-practice-feedback" role="status">正在保存到云端…</p>
              <p v-else-if="saved" class="wf-practice-feedback" role="status" data-testid="practice-saved">已保存，这次练习记在你的账号里。</p>
              <div v-else-if="saveError" class="wf-alert" role="alert">
                <AppIcon name="alert" :size="18" />
                <span>保存失败：{{ saveError }}</span>
                <button type="button" class="wf-btn wf-btn-sm" data-testid="practice-retry-save" :disabled="saving" @click="submitPractice">重试保存</button>
              </div>

              <div class="wf-detail-block">
                <h3>场景配图（完成练习后揭晓）</h3>
                <div v-for="match in activeRounds" :key="match.round" class="wf-stack" :data-round="match.round">
                  <h4>{{ match.round === 'first' ? '例句一' : '例句二' }}</h4>
                  <template v-if="match.photo">
                  <div v-if="!isBroken('practice-' + active.id + '-' + match.round)" class="wf-photo wf-photo-16-10">
                    <img
                      :src="photoUrl(match.photo.file)"
                      :alt="match.photo.caption"
                      :data-testid="match.round === 'first' || !activeRounds[0]?.photo ? 'practice-photo' : 'practice-photo-second'"
                      @error="markBroken('practice-' + active.id + '-' + match.round)"
                    >
                  </div>
                  <div v-else class="wf-photo-placeholder"><span class="wf-photo-letter">{{ active.content.phrase.slice(0, 1).toUpperCase() }}</span><small>图片加载失败</small></div>
                  <div class="wf-credit">
                    <span class="wf-credit-title">{{ match.photo.caption }}</span>
                    <span>作者：{{ match.photo.author }} · 许可证：<a :href="match.photo.licenseUrl" target="_blank" rel="noopener noreferrer">{{ match.photo.license }}</a></span>
                    <span>来源：<a :href="match.photo.source" target="_blank" rel="noopener noreferrer">{{ match.photo.title }}（Wikimedia Commons）</a></span>
                    <span>修改说明：{{ match.photo.changes }}</span>
                  </div>
                </template>
                <div v-else class="wf-photo-placeholder" :data-testid="match.round === 'first' ? 'practice-photo-placeholder' : 'practice-photo-placeholder-second'">
                  <span class="wf-photo-letter">{{ active.content.phrase.slice(0, 1).toUpperCase() }}</span>
                  <small>{{ placeholderText(active, match, false) }}</small>
                </div>
                </div>
              </div>

              <div class="wf-actions">
                <button type="button" class="wf-btn wf-btn-primary" data-testid="practice-again" v-ripple :disabled="saving" @click="beginRecall">再练一次</button>
                <button type="button" class="wf-btn" data-testid="practice-done" :disabled="saving" @click="closePractice">完成，返回场景库</button>
                <button type="button" class="wf-btn wf-btn-ghost" data-testid="practice-media" @click="openMedia">查看完整语境媒体</button>
              </div>
            </div>
          </template>
        </div>
      </section>
    </template>

    <!-- Library -->
    <template v-else>
      <div class="wf-page-head">
        <div class="wf-stack-sm">
          <p class="wf-eyebrow">SCENE LIBRARY</p>
          <h1 class="wf-h1">场景库</h1>
          <p class="wf-muted">
            共 {{ store.scenes.length }} 个已发布场景 · {{ matchedCount }} 个已精确匹配授权图片
            <template v-if="query.trim()"> · 当前搜索「{{ query.trim() }}」命中 {{ filteredScenes.length }} 个</template>
          </p>
        </div>
        <div class="wf-row">
          <AssistantTrigger />
          <button type="button" class="wf-btn wf-btn-ghost" :disabled="store.loading" @click="store.loadScenes()">
            <AppIcon name="refresh" :size="16" />
            <span>刷新</span>
          </button>
        </div>
      </div>

      <form class="wf-search" role="search" style="max-width: 640px; margin-bottom: 14px" @submit.prevent>
        <AppIcon name="search" />
        <label for="wf-scenes-search" class="wf-sr-only">搜索场景、搭配或中文释义</label>
        <input
          id="wf-scenes-search"
          v-model="query"
          type="search"
          autocomplete="off"
          placeholder="搜索场景、搭配、词头或中文释义"
          data-testid="scenes-search"
        >
      </form>

      <div class="wf-cat-row" role="group" aria-label="场景分类">
        <button
          v-for="name in SCENE_CATEGORIES"
          :key="name"
          type="button"
          class="wf-cat-chip"
          :aria-pressed="category === name"
          :data-testid="'scene-cat-' + name"
          @click="category = name"
        >
          <span>{{ name }}</span>
          <small>{{ categoryCounts[name] ?? 0 }}</small>
        </button>
      </div>

      <p v-if="store.scenesError && !store.scenesLoaded" class="wf-alert" role="alert">
        <AppIcon name="alert" :size="18" />
        <span>{{ store.scenesError }}</span>
        <button type="button" class="wf-btn wf-btn-sm" @click="store.loadScenes()">重试</button>
      </p>
      <p v-else-if="store.scenesError && store.scenesLoaded" class="wf-alert wf-alert-warn" role="alert">
        <span>刷新失败：{{ store.scenesError }}（显示上次成功加载的场景）</span>
        <button type="button" class="wf-btn wf-btn-sm" @click="store.loadScenes()">重试</button>
      </p>

      <div v-if="!store.scenesLoaded && !store.scenesError" class="wf-bento" aria-hidden="true">
        <div v-for="n in 5" :key="n" class="wf-skeleton" :style="{height: n === 1 ? '360px' : '220px', borderRadius: '20px'}"></div>
      </div>
      <div v-else-if="store.scenesLoaded && !store.scenes.length" class="wf-empty">
        <strong>还没有已发布场景</strong>
        <span>内容团队发布审核通过的场景后，会出现在这里。</span>
      </div>
      <div v-else-if="store.scenesLoaded && !filteredScenes.length" class="wf-empty" data-testid="scenes-empty-filter">
        <strong>没有匹配的已发布场景</strong>
        <span>当前分类「{{ category }}」{{ query.trim() ? `与搜索「${query.trim()}」` : '' }}没有结果，共 {{ store.scenes.length }} 个场景。</span>
        <button type="button" class="wf-btn wf-btn-sm" @click="resetFilters">清空筛选</button>
      </div>
      <div v-else-if="store.scenesLoaded" class="wf-bento" data-testid="scenes-bento">
        <SpotlightCard
          v-for="(scene, index) in filteredScenes"
          :key="scene.id + '@' + scene.version"
          tag="button"
          type="button"
          class="wf-scene-card wf-lift"
          :class="{featured: index === 0}"
          :data-testid="'scene-card-' + scene.id"
          @click="openDetail(scene)"
        >
          <div class="wf-scene-cover">
            <div v-if="!store.manifest.length && store.manifestLoading" class="wf-skeleton wf-skel-photo"></div>
            <template v-else-if="matchOf(scene).photo">
              <div v-if="!isBroken(cardKey(scene))" class="wf-photo">
                <img
                  :src="photoUrl(photoOf(scene)?.file || '')"
                  :alt="photoOf(scene)?.caption || ''"
                  loading="lazy"
                  @error="markBroken(cardKey(scene))"
                >
              </div>
              <div v-else class="wf-photo-placeholder">
                <span class="wf-photo-letter">{{ scene.content.phrase.slice(0, 1).toUpperCase() }}</span>
                <small>图片加载失败</small>
              </div>
            </template>
            <div v-else class="wf-photo-placeholder">
              <span class="wf-photo-letter">{{ scene.content.phrase.slice(0, 1).toUpperCase() }}</span>
              <small>{{ placeholderText(scene, matchOf(scene), false) }}</small>
            </div>
          </div>
          <div class="wf-scene-body">
            <div class="wf-scene-topline">
              <span class="wf-chip wf-chip-plain">{{ classifyScene(scene.content) }}</span>
              <span class="wf-chip wf-chip-accent">{{ scene.content.target }}</span>
            </div>
            <span class="wf-scene-phrase">{{ scene.content.phrase }}</span>
            <span class="wf-scene-scene">{{ scene.content.scene }}</span>
            <span class="wf-scene-meaning">{{ scene.content.meaning }}</span>
            <div class="wf-scene-foot">
              <span class="wf-scene-progress" :class="{idle: !progressInfo(scene).attempted}">{{ progressInfo(scene).label }}</span>
            </div>
          </div>
        </SpotlightCard>
      </div>
    </template>

    <!-- Detail side panel / mobile drawer -->
    <SidePanel
      :open="selected !== null"
      :title="selected?.content.scene || ''"
      :subtitle="selected ? `${selected.content.phrase} · ${selected.content.meaning}` : ''"
      side="right"
      testid="scene-detail"
      @close="closeDetail"
    >
      <template v-if="selected">
        <div class="wf-detail">
          <div v-if="detailMatch().photo">
            <div v-if="!isBroken(detailKey(selected))" class="wf-photo wf-photo-16-10">
              <img
                :src="photoUrl(detailPhoto()?.file || '')"
                :alt="detailPhoto()?.caption || ''"
                data-testid="scene-detail-photo"
                @error="markBroken(detailKey(selected))"
              >
            </div>
            <div v-else class="wf-photo-placeholder"><span class="wf-photo-letter">{{ selected.content.phrase.slice(0, 1).toUpperCase() }}</span><small>图片加载失败</small></div>
            <div class="wf-credit" data-testid="scene-detail-credit">
              <span class="wf-credit-title">{{ detailPhoto()?.caption || '' }}</span>
              <span>作者：{{ detailPhoto()?.author }} · 许可证：<a :href="detailPhoto()?.licenseUrl" target="_blank" rel="noopener noreferrer">{{ detailPhoto()?.license }}</a></span>
              <span>来源：<a :href="detailPhoto()?.source" target="_blank" rel="noopener noreferrer">{{ detailPhoto()?.title }}（Wikimedia Commons）</a></span>
              <span>修改说明：{{ detailPhoto()?.changes }}</span>
            </div>
          </div>
          <div v-else class="wf-photo-placeholder" data-testid="scene-detail-photo-placeholder">
            <span class="wf-photo-letter">{{ selected.content.phrase.slice(0, 1).toUpperCase() }}</span>
            <small>{{ placeholderText(selected, detailMatch(), false) }}</small>
          </div>

          <div class="wf-detail-block">
            <h3>学习目标</h3>
            <p class="wf-detail-goal">在「{{ selected.content.scene }}」场景里掌握 <b>{{ selected.content.phrase }}</b>（{{ selected.content.target }}），并能独立写出固定搭配。</p>
          </div>

          <div class="wf-detail-block">
            <h3>词义</h3>
            <p class="wf-english">{{ selected.content.meaning }}</p>
          </div>

          <div class="wf-detail-block">
            <h3>例句</h3>
            <div class="wf-detail-sentence">
              <p class="wf-english">{{ selected.content.first }}</p>
              <p class="wf-muted">{{ selected.content.firstZh }}</p>
            </div>
            <div class="wf-detail-sentence">
              <p class="wf-english">{{ selected.content.second }}</p>
              <p class="wf-muted">{{ selected.content.secondZh }}</p>
            </div>
          </div>

          <div class="wf-detail-block">
            <h3>学习提示</h3>
            <p class="wf-detail-tip">{{ selected.content.tip }}</p>
          </div>

          <div class="wf-detail-block">
            <h3>最近独立答对记录</h3>
            <div v-if="eventsFor(selected).length" class="wf-detail-history">
              <div v-for="event in eventsFor(selected).slice(0, 3)" :key="event.id" class="wf-record-item">
                <b>独立答对 {{ independentCount(event) }}/2</b>
                <span class="wf-muted">{{ formatTime(event.completed_at, store.tz) }}</span>
              </div>
            </div>
            <p v-else class="wf-empty" style="padding: 14px">还没有这个场景的练习记录。</p>
          </div>
        </div>
      </template>
      <template #footer>
        <button type="button" class="wf-btn wf-btn-primary" data-testid="scene-detail-start" v-ripple @click="startFromDetail">
          <AppIcon name="play" :size="16" />
          <span>{{ selected && eventsFor(selected).length ? '继续练习' : '开始练习' }}</span>
        </button>
        <button type="button" class="wf-btn wf-btn-ghost" data-testid="scene-detail-media" @click="openMedia">查看完整语境媒体</button>
        <button type="button" class="wf-btn wf-btn-ghost" @click="closeDetail">关闭</button>
      </template>
    </SidePanel>
  </div>
</template>

<style scoped>
.wf-sr-only {
  position: absolute; width: 1px; height: 1px; padding: 0; margin: -1px; overflow: hidden;
  clip: rect(0, 0, 0, 0); white-space: nowrap; border: 0;
}
</style>
