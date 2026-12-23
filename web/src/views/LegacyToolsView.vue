<script setup lang="ts">
/**
 * Host for the legacy tools (P11–P14, P16 personal, records). Every original prop/event is
 * forwarded unchanged; the shell owns a unified title + capsule tool switch, and the
 * `wf-legacy-skin` scope restyles the legacy components into the phase-1 visual language.
 */
import {computed, watchEffect} from 'vue';
import {useLearnerStore, type LegacyTool} from '../store';
import {legacyMeta, toolSwitchItems} from '../modules';
import {formatTime, independentCount, platformName} from '../format';
import P11 from '../P11.vue';
import P12 from '../P12.vue';
import P13 from '../P13.vue';
import P14 from '../P14.vue';
import P16 from '../P16.vue';
import AppIcon from '../ui/AppIcon.vue';
import AssistantTrigger from '../ui/AssistantTrigger.vue';

const store = useLearnerStore();

// Both the header copy and the capsule switch are derived from the module registry.
const META = legacyMeta();
const TOOL_SWITCH: {id: LegacyTool; label: string; icon: string}[] = toolSwitchItems();

const meta = computed(() => META[store.legacyTool]);

// The assistant follows the tool currently hosted here (page label + tool title).
watchEffect(() => {
  store.setAssistantContext({page: '我的', word: '', detail: META[store.legacyTool].title});
});

/** Switch between hosted tools; openLegacy persists the choice and scrolls back to top. */
function switchTool(tool: LegacyTool): void {
  store.openLegacy(tool);
}

function onOpenP12(word: string): void {
  store.openLegacy('p12', {p12Word: word});
}

/**
 * P16 owns no store: it reports successful mutations and this host refreshes the shared
 * learner state (rating -> stats/sync/packs, content edits -> sync cursor).
 */
function onP16Changed(payload: {reason: 'review' | 'content'}): void {
  void store.refreshAfterStudy(payload.reason === 'review' ? 'p16-review' : 'p16-content');
}
</script>

<template>
  <div class="wf-page wf-legacy-skin">
    <div class="wf-page-head">
      <div class="wf-stack-sm">
        <button type="button" class="wf-btn wf-btn-ghost wf-btn-sm" style="align-self: flex-start" data-testid="legacy-back" @click="store.go('me')">
          <AppIcon name="arrow-left" :size="16" />
          <span>返回我的</span>
        </button>
        <p class="wf-eyebrow">{{ meta.eyebrow }}</p>
        <h1 class="wf-h1">{{ meta.title }}</h1>
        <p class="wf-muted">{{ meta.subtitle }}</p>
      </div>
      <AssistantTrigger />
    </div>

    <nav class="wf-tool-switch" aria-label="学习工具切换" data-testid="legacy-tool-switch">
      <button
        v-for="tool in TOOL_SWITCH"
        :key="tool.id"
        type="button"
        class="wf-tool-switch-item"
        :aria-current="store.legacyTool === tool.id ? 'page' : undefined"
        :data-testid="'legacy-tool-' + tool.id"
        @click="switchTool(tool.id)"
      >
        <AppIcon :name="tool.icon" :size="16" />
        <span>{{ tool.label }}</span>
      </button>
    </nav>

    <p v-if="store.legacyTool === 'p13'" class="wf-legacy-note" data-testid="legacy-p13-speaking-note">
      <AppIcon name="info" :size="16" />
      <span>新版「AI 口语陪练」已在主导航「口语」提供增强界面（文本反馈、可编辑转写与历史恢复）；本页保留旧版口语训练入口，原接口不变。</span>
    </p>

    <!-- P16 personal content -->
    <template v-if="store.legacyTool === 'p16-personal'">
      <P16 :tz="store.tz" initial-sub="personal" @changed="onP16Changed" />
    </template>

    <!-- Records -->
    <template v-else-if="store.legacyTool === 'records'">
      <div class="wf-stack-lg">
        <section class="wf-card wf-card-lg">
          <div class="wf-card-head">
            <div class="wf-stack-sm">
              <p class="wf-eyebrow">SCENE HISTORY</p>
              <h2 class="wf-h2">场景练习记录</h2>
            </div>
            <button type="button" class="wf-btn wf-btn-ghost wf-btn-sm" :class="{'is-busy': store.historyBusy}" :disabled="store.historyBusy" @click="store.loadHistory(true)">
              <AppIcon name="refresh" :size="16" :class="{'wf-spin': store.historyBusy}" />
              <span>刷新</span>
            </button>
          </div>
          <p v-if="store.historyError" class="wf-alert" role="alert">
            <AppIcon name="alert" :size="18" />
            <span>{{ store.historyError }}</span>
            <button type="button" class="wf-btn wf-btn-sm" @click="store.loadHistory(true)">重试</button>
          </p>
          <div v-if="!store.history.length && !store.historyError" class="wf-empty">
            <strong>还没有场景练习记录</strong>
            <span>完成一次两阶段场景练习后，记录会保存在你的账号里。</span>
          </div>
          <template v-else-if="store.history.length">
            <ul class="wf-record-list">
              <li v-for="event in store.history" :key="event.id" class="wf-record-item">
                <b>{{ event.phrase }}</b>
                <span class="wf-muted">{{ event.target }} · 独立答对 {{ independentCount(event) }}/2 · {{ platformName(event.platform) }} · {{ formatTime(event.completed_at, store.tz) }}</span>
              </li>
            </ul>
            <div class="wf-row wf-between" style="margin-top: 12px">
              <span class="wf-muted">已显示 {{ store.history.length }} / {{ store.historyTotal }} 条</span>
              <button v-if="store.history.length < store.historyTotal" type="button" class="wf-btn wf-btn-sm" :disabled="store.historyBusy" @click="store.loadHistory(false)">
                {{ store.historyBusy ? '加载中…' : '加载更多' }}
              </button>
            </div>
          </template>
        </section>

        <section class="wf-card wf-card-lg">
          <div class="wf-card-head">
            <div class="wf-stack-sm">
              <p class="wf-eyebrow">CROSS-DEVICE SYNC</p>
              <h2 class="wf-h2">单词学习进度（多端同步）</h2>
            </div>
            <button type="button" class="wf-btn wf-btn-ghost wf-btn-sm" :disabled="store.loading" @click="store.loadSync()">
              <AppIcon name="refresh" :size="16" />
              <span>刷新同步数据</span>
            </button>
          </div>
          <p v-if="store.syncError" class="wf-alert" role="alert">
            <AppIcon name="alert" :size="18" />
            <span>{{ store.syncError }}</span>
            <button type="button" class="wf-btn wf-btn-sm" @click="store.loadSync()">重试</button>
          </p>
          <div v-if="!store.progress.length && !store.syncError" class="wf-empty">
            <strong>云端还没有单词进度记录</strong>
            <span>完成背词评分后，这里会出现进度、收藏与到期时间。</span>
          </div>
          <template v-else-if="store.progress.length">
            <div class="wf-metrics" style="margin-bottom: 12px">
              <div class="wf-metric"><b>{{ store.progress.length }}</b><small>已同步单词进度</small></div>
              <div class="wf-metric"><b>{{ store.progress.filter(p => p.favorite).length }}</b><small>已收藏</small></div>
              <div class="wf-metric"><b>{{ store.progress.filter(p => p.mastery >= 4).length }}</b><small>掌握度 ≥ 4</small></div>
            </div>
            <ul class="wf-record-list">
              <li v-for="row in store.progress.slice(0, 50)" :key="row.id" class="wf-record-item">
                <b>{{ row.word }}</b>
                <span class="wf-muted">掌握度 {{ row.mastery }} · {{ row.favorite ? '已收藏' : '未收藏' }} · {{ row.inWordbook ? '在生词本' : '不在生词本' }} · 到期 {{ row.due ? formatTime(row.due, store.tz) : '—' }} · 更新 {{ formatTime(row.updated, store.tz) }}</span>
              </li>
            </ul>
          </template>
          <p v-if="store.sync" class="wf-muted" style="margin-top: 12px">
            多端合计：单词进度 {{ store.sync.counts?.progress ?? 0 }} · 复习记录 {{ store.sync.counts?.review_logs ?? 0 }} · 场景练习 {{ store.historyTotal }} · 真题作答 {{ store.sync.counts?.exam_attempts ?? 0 }} · 签到 {{ store.sync.counts?.checkins ?? 0 }}
          </p>
        </section>
      </div>
    </template>

    <!-- P11 -->
    <template v-else-if="store.legacyTool === 'p11'">
      <P11 :tz="store.tz" @open-p12="onOpenP12" />
    </template>

    <!-- P12 -->
    <template v-else-if="store.legacyTool === 'p12'">
      <P12 :key="'p12-' + store.p12Word" :initial-word="store.p12Word" :tz="store.tz" />
    </template>

    <!-- P13 -->
    <template v-else-if="store.legacyTool === 'p13'">
      <P13 :tz="store.tz" />
    </template>

    <!-- P14 -->
    <template v-else-if="store.legacyTool === 'p14'">
      <P14 :tz="store.tz" />
    </template>
  </div>
</template>
