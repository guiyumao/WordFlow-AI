<script setup lang="ts">
/** Home: search, greeting, real check-in, continue-learning + scene cards, real overview. */
import {computed, ref} from 'vue';
import {useLearnerStore} from '../store';
import type {PublishedScene} from '../types';
import type {VocabPack} from '../wfTypes';
import {findScenePhoto, matchScenePhoto, photoReasonText, photoUrl, type PhotoMatch} from '../sceneCatalog';
import {formatTime, greetingFor, independentCount, platformName} from '../format';
import AppIcon from '../ui/AppIcon.vue';
import AssistantTrigger from '../ui/AssistantTrigger.vue';
import CountUp from '../ui/CountUp.vue';
import ProgressBar from '../ui/ProgressBar.vue';
import SpotlightCard from '../ui/SpotlightCard.vue';

const store = useLearnerStore();
const query = ref('');
const searchInput = ref<HTMLInputElement | null>(null);
const brokenImages = ref<Set<number>>(new Set());

const now = new Date();
const dateText = computed(() => {
  try {
    return new Intl.DateTimeFormat('zh-CN', {month: 'long', day: 'numeric', weekday: 'long'}).format(now);
  } catch {
    return now.toLocaleDateString();
  }
});
const greeting = computed(() => greetingFor(now.getHours()));

function submitSearch(): void {
  const value = query.value.trim();
  if (!value) {
    searchInput.value?.focus();
    return;
  }
  store.searchScenes(value);
}

/* ---------- check-in ---------- */
const streak = computed(() => {
  const days = store.checkin?.days || [];
  let count = 0;
  for (let i = days.length - 1; i >= 0; i--) {
    if (days[i].checked) count++;
    else if (i === days.length - 1) continue; // today not signed yet → count the run ending yesterday
    else break;
  }
  return count;
});

function weekdayOf(date: string): string {
  const parsed = new Date(`${date}T12:00:00`);
  if (Number.isNaN(parsed.getTime())) return date.slice(5);
  try {
    return new Intl.DateTimeFormat('zh-CN', {weekday: 'short'}).format(parsed);
  } catch {
    return date.slice(5);
  }
}

/* ---------- packs ---------- */
const focusPack = computed<VocabPack | null>(() => {
  if (!store.packs.length) return null;
  return store.packs.find(pack => pack.id === store.vocabPackPref)
    || store.packs.find(pack => pack.id === 'CET4')
    || store.packs[0];
});

function continuePack(): void {
  const pack = focusPack.value;
  if (!pack) {
    store.go('vocab');
    return;
  }
  store.setVocabPackPreference(pack.id);
  store.go('vocab');
}

/* ---------- scenes ---------- */
function matchOf(scene: PublishedScene): PhotoMatch {
  return matchScenePhoto(scene.content, store.manifest);
}

const featuredScene = computed<PublishedScene | null>(() => {
  if (!store.scenes.length) return null;
  if (store.manifest.length) {
    const withPhoto = store.scenes.find(scene => matchOf(scene).photo);
    if (withPhoto) return withPhoto;
  }
  return store.scenes[0];
});

const featuredMatch = computed<PhotoMatch>(() => (
  featuredScene.value ? matchOf(featuredScene.value) : {photo: null, reason: 'manifest_unavailable'}
));

const featuredList = computed<PublishedScene[]>(() => {
  if (!store.scenes.length) return [];
  if (!store.manifest.length) return store.scenes.slice(0, 4);
  const withPhoto = store.scenes.filter(scene => matchOf(scene).photo);
  const without = store.scenes.filter(scene => !matchOf(scene).photo);
  return [...withPhoto, ...without].slice(0, 4);
});

function imageBroken(id: number): boolean {
  return brokenImages.value.has(id);
}

function onImageError(id: number): void {
  const next = new Set(brokenImages.value);
  next.add(id);
  brokenImages.value = next;
}

/* ---------- recent & sync ---------- */
const recentHistory = computed(() => store.history.slice(0, 4));
const syncCells = computed(() => {
  const sync = store.sync;
  if (!sync) return [];
  const counts = sync.counts || {};
  return [
    {label: '单词进度', value: counts.progress ?? 0},
    {label: '复习记录', value: counts.review_logs ?? 0},
    {label: '场景练习', value: store.historyTotal},
    {label: '真题作答', value: counts.exam_attempts ?? 0},
    {label: '签到', value: counts.checkins ?? 0},
  ];
});
</script>

<template>
  <div class="wf-page">
    <div class="wf-topbar">
      <form class="wf-search" role="search" @submit.prevent="submitSearch">
        <AppIcon name="search" />
        <label class="wf-sr-only" for="wf-home-search">搜索场景、单词或释义</label>
        <input
          id="wf-home-search"
          ref="searchInput"
          v-model="query"
          type="search"
          inputmode="search"
          autocomplete="off"
          placeholder="搜索场景、单词或释义"
          data-testid="home-search-input"
        >
      </form>
      <AssistantTrigger />
    </div>

    <header class="wf-home-hero">
      <div class="wf-home-greet">
        <p class="wf-eyebrow">LEARNER HOME</p>
        <h1 class="wf-h1">{{ greeting }}，{{ store.who || '同学' }}</h1>
        <p class="wf-muted">今天也来练一个场景。进度和记录都跟着你的账号走。</p>
      </div>
      <div class="wf-hero-meta">
        <span v-if="store.checkin" class="wf-hero-pill" data-testid="home-hero-streak">连续 {{ streak }} 天</span>
        <span class="wf-date">{{ dateText }}</span>
      </div>
    </header>

    <div class="wf-stack-lg">
      <!-- check-in -->
      <SpotlightCard class="wf-card wf-card-lg" data-testid="home-checkin">
        <div class="wf-card-head">
          <div class="wf-stack-sm">
            <p class="wf-eyebrow">DAILY CHECK-IN</p>
            <h2 class="wf-h2">每日签到</h2>
            <p v-if="store.checkin" class="wf-muted">今天 {{ store.checkin.today }}（{{ store.tz }}）· 已连续签到 <b class="wf-strong">{{ streak }}</b> 天</p>
            <p v-else class="wf-muted">签到记录来自你的账号，跨设备同步。</p>
          </div>
          <button
            type="button"
            class="wf-btn wf-btn-primary"
            :class="{'is-busy': store.checkinBusy}"
            data-testid="home-checkin-btn"
            v-ripple
            :disabled="store.checkinBusy || !store.checkin || store.checkin.checked_today"
            @click="store.checkIn()"
          >
            <AppIcon name="calendar" />
            <span>{{ store.checkinBusy ? '正在签到…' : store.checkin?.checked_today ? '今日已签到' : '今日签到' }}</span>
          </button>
        </div>

        <p v-if="store.checkinError" class="wf-alert" role="alert">
          <AppIcon name="alert" :size="18" />
          <span>{{ store.checkinError }}</span>
          <button v-if="!store.checkin" type="button" class="wf-btn wf-btn-sm" @click="store.loadCheckin()">重试</button>
        </p>
        <div v-if="!store.checkin && !store.checkinError" class="wf-stack-sm" aria-hidden="true">
          <div class="wf-skeleton wf-skel-line" style="width: 36%"></div>
          <div class="wf-skeleton" style="height: 56px"></div>
        </div>
        <ol v-else-if="store.checkin" class="wf-checkin-bar" aria-label="最近 7 天签到">
          <li
            v-for="day in store.checkin.days"
            :key="day.date"
            class="wf-day"
            :class="{checked: day.checked, today: day.date === store.checkin.today}"
          >
            <span>{{ weekdayOf(day.date) }}</span>
            <span class="wf-day-dot"><AppIcon v-if="day.checked" name="check" :size="14" :stroke-width="2.4" /></span>
            <b>{{ day.date.slice(5) }}</b>
          </li>
        </ol>
      </SpotlightCard>

      <p v-if="store.loading" class="wf-muted" role="status">正在加载学习数据…</p>
      <p v-if="store.loadError" class="wf-alert" role="alert">
        <AppIcon name="alert" :size="18" />
        <span>{{ store.loadError }}</span>
        <button type="button" class="wf-btn wf-btn-sm" @click="store.refreshAll()">重试</button>
      </p>

      <!-- two primary cards -->
      <div class="wf-duo">
        <SpotlightCard class="wf-card wf-card-lg wf-home-card" data-testid="home-continue">
          <div class="wf-row wf-between">
            <p class="wf-eyebrow">CONTINUE LEARNING</p>
            <span v-if="focusPack" class="wf-chip wf-chip-plain">{{ focusPack.id }}</span>
          </div>
          <template v-if="store.packsError && !store.packs.length">
            <p class="wf-alert" role="alert">
              <span>{{ store.packsError }}</span>
              <button type="button" class="wf-btn wf-btn-sm" @click="store.loadPacks()">重试</button>
            </p>
          </template>
          <template v-else-if="!focusPack">
            <div v-if="store.packsLoading" aria-hidden="true">
              <div class="wf-skeleton wf-skel-title"></div>
              <div class="wf-skeleton wf-skel-line"></div>
              <div class="wf-skeleton" style="height: 8px"></div>
            </div>
            <div v-else class="wf-empty">
              <strong>还没有词书数据</strong>
              <span>连接成功后这里会显示你的词书进度。</span>
            </div>
          </template>
          <template v-else>
            <div>
              <h2 class="wf-h2">继续学习 · {{ focusPack.name }}</h2>
              <p class="wf-muted">{{ focusPack.subtitle || '按你的学习进度安排新词与到期复习。' }}</p>
            </div>
            <div class="wf-continue-stats">
              <span><b>{{ focusPack.learned }}</b>/ {{ focusPack.word_count }} 已学</span>
              <span><b>{{ focusPack.due }}</b>待复习</span>
            </div>
            <ProgressBar :value="focusPack.learned" :max="Math.max(1, focusPack.word_count)" :label="`${focusPack.name} 已学进度`" />
          </template>
          <div class="wf-actions">
            <button type="button" class="wf-btn wf-btn-primary wf-btn-lg" data-testid="home-start-vocab" v-ripple :disabled="!focusPack" @click="continuePack">
              <span>继续背词</span>
              <AppIcon name="arrow-right" />
            </button>
            <button type="button" class="wf-btn wf-btn-ghost" @click="store.go('vocab')">切换词书</button>
          </div>
        </SpotlightCard>

        <SpotlightCard class="wf-card wf-card-lg wf-home-card wf-home-card-scene" data-testid="home-scene-card">
          <div class="wf-row wf-between">
            <p class="wf-eyebrow">SCENE PRACTICE</p>
            <span class="wf-chip wf-chip-accent">真实场景</span>
          </div>
          <template v-if="store.scenesError && !store.scenesLoaded">
            <p class="wf-alert" role="alert">
              <span>{{ store.scenesError }}</span>
              <button type="button" class="wf-btn wf-btn-sm" @click="store.loadScenes()">重试</button>
            </p>
          </template>
          <template v-else-if="!store.scenesLoaded">
            <div aria-hidden="true">
              <div class="wf-skeleton wf-skel-photo"></div>
              <div class="wf-skeleton wf-skel-line" style="width: 70%"></div>
              <div class="wf-skeleton wf-skel-line" style="width: 46%"></div>
            </div>
          </template>
          <template v-else-if="!featuredScene">
            <div class="wf-empty">
              <strong>暂无已发布场景</strong>
              <span>内容团队发布场景后，这里会出现推荐场景。</span>
            </div>
          </template>
          <template v-else>
            <div class="wf-stack-sm">
              <div v-if="featuredMatch.photo && !imageBroken(featuredScene.id)" class="wf-photo wf-photo-16-10">
                <img
                  :src="photoUrl(featuredMatch.photo.file)"
                  :alt="featuredMatch.photo.caption"
                  loading="lazy"
                  @error="onImageError(featuredScene.id)"
                >
              </div>
              <div v-else class="wf-photo-placeholder" style="border-radius: var(--wf-r-md)">
                <span class="wf-photo-letter">{{ featuredScene.content.phrase.slice(0, 1).toUpperCase() }}</span>
                <small>{{ store.manifestError ? '场景图清单暂不可用' : photoReasonText(imageBroken(featuredScene.id) ? 'no_phrase' : featuredMatch.reason) }}</small>
              </div>
              <div>
                <h2 class="wf-h2">{{ featuredScene.content.scene }}</h2>
                <p class="wf-muted"><b class="wf-strong">{{ featuredScene.content.phrase }}</b> · {{ featuredScene.content.meaning }}</p>
              </div>
            </div>
          </template>
          <div class="wf-actions">
            <button
              type="button"
              class="wf-btn wf-btn-primary wf-btn-lg"
              data-testid="home-start-scene"
              v-ripple
              :disabled="!featuredScene"
              @click="featuredScene && store.openScenePractice(featuredScene.id)"
            >
              <span>立即开始</span>
              <AppIcon name="arrow-right" />
            </button>
            <button type="button" class="wf-btn wf-btn-ghost" data-testid="home-browse-scenes" @click="store.go('scenes')">自主选场景</button>
          </div>
        </SpotlightCard>
      </div>

      <!-- overview -->
      <SpotlightCard class="wf-card wf-card-lg" data-testid="home-overview">
        <div class="wf-card-head">
          <div class="wf-stack-sm">
            <p class="wf-eyebrow">LEARNING SNAPSHOT</p>
            <h2 class="wf-h2">学习概览</h2>
          </div>
          <button type="button" class="wf-btn wf-btn-sm" :class="{'is-busy': store.loading}" :disabled="store.loading" @click="store.refreshAll()">
            <AppIcon name="refresh" :size="16" :class="{'wf-spin': store.loading}" />
            <span>{{ store.loading ? '刷新中…' : '刷新数据' }}</span>
          </button>
        </div>
        <p v-if="store.statsError && !store.stats" class="wf-alert" role="alert">
          <AppIcon name="alert" :size="18" />
          <span>{{ store.statsError }}</span>
          <button type="button" class="wf-btn wf-btn-sm" @click="store.loadStats()">重试</button>
        </p>
        <div v-else-if="!store.stats" class="wf-stack-sm">
          <div v-if="store.loading" class="wf-metrics" aria-hidden="true">
            <div v-for="n in 4" :key="n" class="wf-skeleton" style="height: 74px"></div>
          </div>
          <div v-else class="wf-empty">
            <strong>还没有学习数据</strong>
            <span>完成第一次背词或场景练习后，这里会出现真实统计。</span>
          </div>
        </div>
        <template v-else>
          <p v-if="store.statsError" class="wf-alert wf-alert-warn" role="alert">
            <span>{{ store.statsError }}（显示的是上次成功加载的数据）</span>
            <button type="button" class="wf-btn wf-btn-sm" @click="store.loadStats()">重试</button>
          </p>
          <div class="wf-metrics">
            <div class="wf-metric">
              <b><CountUp :value="store.stats.vocab.tracked" /></b>
              <small>已记录单词</small>
            </div>
            <div class="wf-metric">
              <b><CountUp :value="store.stats.vocab.mastered" /></b>
              <small>已掌握单词（掌握度 ≥ 4）</small>
            </div>
            <div class="wf-metric">
              <b><CountUp :value="store.stats.vocab.total_reviews" /></b>
              <small>复习次数</small>
            </div>
            <div class="wf-metric">
              <b><CountUp :value="store.stats.vocab.retention_rate" :decimals="1" suffix="%" /></b>
              <small>复习保持率（评分 ≥ 3 占比）</small>
            </div>
            <div class="wf-metric">
              <b><CountUp :value="store.historyTotal" /></b>
              <small>场景练习次数</small>
            </div>
            <div class="wf-metric">
              <b><CountUp :value="store.stats.exam.attempts" /></b>
              <small>真题作答</small>
            </div>
          </div>
          <ul v-if="store.stats.weak_points.length" class="wf-weak-list">
            <li v-for="(point, index) in store.stats.weak_points" :key="index">{{ point }}</li>
          </ul>
        </template>
      </SpotlightCard>

      <!-- featured scenes -->
      <section aria-labelledby="wf-home-featured-title">
        <div class="wf-card-head" style="margin-bottom: 12px">
          <div class="wf-stack-sm">
            <p class="wf-eyebrow">CURATED SCENES</p>
            <h2 id="wf-home-featured-title" class="wf-h2">精选场景</h2>
          </div>
          <button type="button" class="wf-btn wf-btn-ghost" data-testid="home-all-scenes" @click="store.go('scenes')">
            <span>全部场景（{{ store.scenes.length }}）</span>
            <AppIcon name="arrow-right" :size="16" />
          </button>
        </div>
        <p v-if="store.scenesError && !store.scenesLoaded" class="wf-alert" role="alert">
          <span>{{ store.scenesError }}</span>
          <button type="button" class="wf-btn wf-btn-sm" @click="store.loadScenes()">重试</button>
        </p>
        <div v-else-if="!store.scenesLoaded" class="wf-featured-grid" aria-hidden="true">
          <div v-for="n in 4" :key="n" class="wf-skeleton" style="height: 200px; border-radius: 20px"></div>
        </div>
        <div v-else-if="!featuredList.length" class="wf-empty">
          <strong>还没有已发布场景</strong>
          <span>发布后的场景会带着授权图片出现在这里。</span>
        </div>
        <div v-else class="wf-featured-grid">
          <SpotlightCard
            v-for="scene in featuredList"
            :key="scene.id + '@' + scene.version"
            tag="button"
            type="button"
            class="wf-scene-mini wf-lift"
            :data-testid="'home-scene-' + scene.id"
            @click="store.openScenePractice(scene.id)"
          >
            <template v-for="match in [matchOf(scene)]" :key="scene.id">
              <div v-if="match.photo && !imageBroken(scene.id)" class="wf-photo wf-photo-16-10">
                <img :src="photoUrl(match.photo.file)" :alt="match.photo.caption" loading="lazy" @error="onImageError(scene.id)">
              </div>
              <div v-else class="wf-photo-placeholder" style="border-radius: 14px; aspect-ratio: 16 / 10">
                <span class="wf-photo-letter" style="width: 42px; height: 42px; font-size: 19px; border-radius: 13px">{{ scene.content.phrase.slice(0, 1).toUpperCase() }}</span>
                <small>{{ photoReasonText(match.reason) }}</small>
              </div>
            </template>
            <strong>{{ scene.content.phrase }}</strong>
            <span class="wf-muted">{{ scene.content.scene }} · {{ scene.content.meaning }}</span>
          </SpotlightCard>
        </div>
      </section>

      <div class="wf-duo">
        <!-- recent practice -->
        <SpotlightCard class="wf-card wf-card-lg">
          <div class="wf-card-head">
            <div class="wf-stack-sm">
              <p class="wf-eyebrow">RECENT PRACTICE</p>
              <h2 class="wf-h2">最近练习记录</h2>
            </div>
            <button type="button" class="wf-btn wf-btn-ghost wf-btn-sm" @click="store.openLegacy('records')">全部记录</button>
          </div>
          <p v-if="store.historyError && !store.history.length" class="wf-alert" role="alert">
            <span>{{ store.historyError }}</span>
            <button type="button" class="wf-btn wf-btn-sm" @click="store.loadHistory(true)">重试</button>
          </p>
          <div v-else-if="!store.history.length && store.loading" class="wf-stack-sm" aria-hidden="true">
            <div class="wf-skeleton wf-skel-line"></div>
            <div class="wf-skeleton wf-skel-line" style="width: 82%"></div>
            <div class="wf-skeleton wf-skel-line" style="width: 64%"></div>
          </div>
          <div v-else-if="!recentHistory.length" class="wf-empty">
            <strong>还没有场景练习记录</strong>
            <span>去场景库完成一次两阶段练习，记录会保存在你的账号里。</span>
            <button type="button" class="wf-btn wf-btn-sm" @click="store.go('scenes')">去场景库</button>
          </div>
          <ul v-else class="wf-record-list">
            <li v-for="event in recentHistory" :key="event.id" class="wf-record-item">
              <b>{{ event.phrase }}</b>
              <span class="wf-muted">{{ event.target }} · 独立答对 {{ independentCount(event) }}/2 · {{ platformName(event.platform) }} · {{ formatTime(event.completed_at, store.tz) }}</span>
            </li>
          </ul>
        </SpotlightCard>

        <!-- sync summary -->
        <SpotlightCard class="wf-card wf-card-lg">
          <div class="wf-card-head">
            <div class="wf-stack-sm">
              <p class="wf-eyebrow">SYNC</p>
              <h2 class="wf-h2">多端同步摘要</h2>
            </div>
            <button type="button" class="wf-btn wf-btn-ghost wf-btn-sm" :disabled="store.loading" @click="store.loadSync()">
              <AppIcon name="refresh" :size="16" />
              <span>刷新</span>
            </button>
          </div>
          <p v-if="store.syncError && !store.sync" class="wf-alert" role="alert">
            <span>{{ store.syncError }}</span>
            <button type="button" class="wf-btn wf-btn-sm" @click="store.loadSync()">重试</button>
          </p>
          <div v-else-if="!store.sync" class="wf-stack-sm" aria-hidden="true">
            <div class="wf-skeleton wf-skel-line" style="width: 52%"></div>
            <div class="wf-skeleton" style="height: 64px"></div>
          </div>
          <template v-else>
            <p v-if="store.syncError" class="wf-alert wf-alert-warn" role="alert">
              <span>{{ store.syncError }}（显示上次成功加载的摘要）</span>
              <button type="button" class="wf-btn wf-btn-sm" @click="store.loadSync()">重试</button>
            </p>
            <div class="wf-sync-grid">
              <div v-for="cell in syncCells" :key="cell.label" class="wf-sync-cell">
                <b><CountUp :value="cell.value" /></b>
                <small>{{ cell.label }}</small>
              </div>
            </div>
            <p class="wf-muted" style="margin-top: 10px">最近更新 {{ formatTime(store.sync.last_change_at, store.tz) }} · 已同步单词进度 {{ store.progress.length }} 条</p>
          </template>
        </SpotlightCard>
      </div>
    </div>
  </div>
</template>

<style scoped>
.wf-sr-only {
  position: absolute; width: 1px; height: 1px; padding: 0; margin: -1px; overflow: hidden;
  clip: rect(0, 0, 0, 0); white-space: nowrap; border: 0;
}
</style>
