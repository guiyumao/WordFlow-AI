<script setup lang="ts">
/** "Me": account, real overview, check-in, recent practice, sync and legacy tool entries. */
import {computed} from 'vue';
import {useLearnerStore, type LegacyTool} from '../store';
import {formatTime, independentCount} from '../format';
import AppIcon from '../ui/AppIcon.vue';
import AssistantTrigger from '../ui/AssistantTrigger.vue';
import CountUp from '../ui/CountUp.vue';
import SpotlightCard from '../ui/SpotlightCard.vue';

const store = useLearnerStore();

interface ToolEntry {
  id: LegacyTool;
  icon: string;
  title: string;
  desc: string;
  testid: string;
}

const TOOLS: ToolEntry[] = [
  {id: 'p16-personal', icon: 'book', title: '句库与笔记', desc: '云端收藏的例句与学习笔记（复用 P16 个人内容）', testid: 'tool-personal'},
  {id: 'records', icon: 'list', title: '学习记录', desc: '场景练习历史与多端同步的单词进度', testid: 'tool-records'},
  {id: 'p11', icon: 'sparkle', title: '智能计划 P11', desc: '今日计划、薄弱项训练、AI 学习教练与学习统计', testid: 'tool-p11'},
  {id: 'p12', icon: 'image', title: '语境媒体 P12', desc: '图片 / 音频 / 视频与语境记忆', testid: 'tool-p12'},
  {id: 'p13', icon: 'chart', title: '考试读写 P13', desc: '考试训练、阅读、写作、错题本、AI 候选题；旧版口语训练入口保留', testid: 'tool-p13'},
  {id: 'p14', icon: 'chart', title: '学习分析 P14', desc: '记忆曲线、报告、成就与学习统计', testid: 'tool-p14'},
];

const initial = computed(() => (store.who || '学').slice(0, 1).toUpperCase());
const recentHistory = computed(() => store.history.slice(0, 3));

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
    <div class="wf-page-head">
      <div class="wf-stack-sm">
        <p class="wf-eyebrow">ACCOUNT &amp; TOOLS</p>
        <h1 class="wf-h1">我的</h1>
        <p class="wf-muted">账号信息、真实学习概览、签到与学习工具入口都在这里。</p>
      </div>
      <AssistantTrigger />
    </div>

    <div class="wf-stack-lg">
      <SpotlightCard class="wf-card wf-card-lg">
        <div class="wf-profile">
          <span class="wf-avatar" aria-hidden="true">{{ initial }}</span>
          <div class="wf-grow">
            <h2 class="wf-h2">{{ store.who || '学习者' }}</h2>
            <p class="wf-muted">学生账号 · 学习记录、签到与进度随账号跨端同步。</p>
          </div>
          <button type="button" class="wf-btn" data-testid="me-signout" @click="store.signout()">
            <AppIcon name="logout" :size="17" />
            <span>退出登录</span>
          </button>
        </div>
      </SpotlightCard>

      <div class="wf-me-grid">
        <!-- overview -->
        <SpotlightCard class="wf-card wf-card-lg">
          <div class="wf-card-head">
            <div class="wf-stack-sm">
              <p class="wf-eyebrow">OVERVIEW</p>
              <h2 class="wf-h2">学习概览</h2>
            </div>
            <button type="button" class="wf-btn wf-btn-ghost wf-btn-sm" :disabled="store.loading" @click="store.refreshAll()">
              <AppIcon name="refresh" :size="16" />
              <span>刷新</span>
            </button>
          </div>
          <p v-if="store.statsError && !store.stats" class="wf-alert" role="alert">
            <span>{{ store.statsError }}</span>
            <button type="button" class="wf-btn wf-btn-sm" @click="store.loadStats()">重试</button>
          </p>
          <div v-else-if="!store.stats">
            <div v-if="store.loading" class="wf-metrics" aria-hidden="true">
              <div v-for="n in 4" :key="n" class="wf-skeleton" style="height: 72px"></div>
            </div>
            <div v-else class="wf-empty">
              <strong>还没有学习数据</strong>
              <span>完成背词或场景练习后会显示真实统计。</span>
            </div>
          </div>
          <div v-else class="wf-metrics">
            <div class="wf-metric"><b><CountUp :value="store.stats.vocab.tracked" /></b><small>已记录单词</small></div>
            <div class="wf-metric"><b><CountUp :value="store.stats.vocab.mastered" /></b><small>已掌握单词</small></div>
            <div class="wf-metric"><b><CountUp :value="store.stats.vocab.total_reviews" /></b><small>复习次数</small></div>
            <div class="wf-metric"><b><CountUp :value="store.stats.vocab.retention_rate" :decimals="1" suffix="%" /></b><small>复习保持率</small></div>
            <div class="wf-metric"><b><CountUp :value="store.historyTotal" /></b><small>场景练习次数</small></div>
            <div class="wf-metric"><b><CountUp :value="store.stats.exam.attempts" /></b><small>真题作答</small></div>
          </div>
        </SpotlightCard>

        <!-- check-in -->
        <SpotlightCard class="wf-card wf-card-lg">
          <div class="wf-card-head">
            <div class="wf-stack-sm">
              <p class="wf-eyebrow">CHECK-IN</p>
              <h2 class="wf-h2">签到</h2>
            </div>
            <button type="button" class="wf-btn wf-btn-ghost wf-btn-sm" @click="store.go('home')">去首页签到</button>
          </div>
          <p v-if="store.checkinError && !store.checkin" class="wf-alert" role="alert">
            <span>{{ store.checkinError }}</span>
            <button type="button" class="wf-btn wf-btn-sm" @click="store.loadCheckin()">重试</button>
          </p>
          <div v-else-if="!store.checkin">
            <div class="wf-skeleton wf-skel-line" style="width: 58%" aria-hidden="true"></div>
            <div class="wf-skeleton" style="height: 52px; margin-top: 10px" aria-hidden="true"></div>
          </div>
          <template v-else>
            <p class="wf-muted" style="margin-bottom: 10px">
              今天 {{ store.checkin.today }}（{{ store.tz }}）·
              <span class="wf-chip" :class="store.checkin.checked_today ? '' : 'wf-chip-warn'">{{ store.checkin.checked_today ? '今日已签到' : '今日未签到' }}</span>
            </p>
            <ol class="wf-checkin-bar" aria-label="最近 7 天签到">
              <li v-for="day in store.checkin.days" :key="day.date" class="wf-day" :class="{checked: day.checked, today: day.date === store.checkin.today}">
                <span>{{ day.date.slice(5) }}</span>
                <span class="wf-day-dot"><AppIcon v-if="day.checked" name="check" :size="13" :stroke-width="2.4" /></span>
              </li>
            </ol>
          </template>
        </SpotlightCard>

        <!-- recent -->
        <SpotlightCard class="wf-card wf-card-lg">
          <div class="wf-card-head">
            <div class="wf-stack-sm">
              <p class="wf-eyebrow">RECENT PRACTICE</p>
              <h2 class="wf-h2">最近练习</h2>
            </div>
            <button type="button" class="wf-btn wf-btn-ghost wf-btn-sm" @click="store.openLegacy('records')">全部记录</button>
          </div>
          <p v-if="store.historyError && !store.history.length" class="wf-alert" role="alert">
            <span>{{ store.historyError }}</span>
            <button type="button" class="wf-btn wf-btn-sm" @click="store.loadHistory(true)">重试</button>
          </p>
          <div v-else-if="!store.history.length" class="wf-empty">
            <strong>还没有场景练习记录</strong>
            <span>去场景库完成一次练习后会出现在这里。</span>
            <button type="button" class="wf-btn wf-btn-sm" @click="store.go('scenes')">去场景库</button>
          </div>
          <ul v-else class="wf-record-list">
            <li v-for="event in recentHistory" :key="event.id" class="wf-record-item">
              <b>{{ event.phrase }}</b>
              <span class="wf-muted">独立答对 {{ independentCount(event) }}/2 · {{ formatTime(event.completed_at, store.tz) }}</span>
            </li>
          </ul>
        </SpotlightCard>

        <!-- sync -->
        <SpotlightCard class="wf-card wf-card-lg">
          <div class="wf-card-head">
            <div class="wf-stack-sm">
              <p class="wf-eyebrow">SYNC</p>
              <h2 class="wf-h2">多端同步计数</h2>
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
          <div v-else-if="!store.sync">
            <div class="wf-skeleton" style="height: 64px" aria-hidden="true"></div>
          </div>
          <template v-else>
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

      <!-- tool entries -->
      <section class="wf-card wf-card-lg" aria-labelledby="wf-tools-title">
        <div class="wf-card-head">
          <div class="wf-stack-sm">
            <p class="wf-eyebrow">MORE TOOLS</p>
            <h2 id="wf-tools-title" class="wf-h2">功能入口</h2>
            <p class="wf-muted">学习工具、个人内容与学习记录入口；全部已统一到新版视觉系统。</p>
          </div>
        </div>
        <div class="wf-tool-list">
          <button
            v-for="tool in TOOLS"
            :key="tool.id"
            type="button"
            class="wf-tool-item"
            :data-testid="tool.testid"
            @click="store.openLegacy(tool.id)"
          >
            <span class="wf-tool-icon"><AppIcon :name="tool.icon" /></span>
            <span class="wf-tool-text">
              <strong>{{ tool.title }}</strong>
              <small>{{ tool.desc }}</small>
            </span>
            <AppIcon name="chevron-right" :size="18" />
          </button>
        </div>
      </section>
    </div>
  </div>
</template>
