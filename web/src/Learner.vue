<script setup lang="ts">
/**
 * Learner shell (phase 1 redesign): fixed left rail (desktop), bottom nav (<=820px),
 * animated page slot for the five main views plus the legacy tools host, and the
 * always-mounted AI assistant panel. All data lives in the injected learner store.
 */
import {computed, onMounted, provide} from 'vue';
import {STORE_KEY, createLearnerStore, type MainView} from './store';
import {navItems} from './modules';
import HomeView from './views/HomeView.vue';
import ScenesView from './views/ScenesView.vue';
import WordStudyView from './views/WordStudyView.vue';
import SpeakingView from './views/SpeakingView.vue';
import MeView from './views/MeView.vue';
import LegacyToolsView from './views/LegacyToolsView.vue';
import AssistantPanel from './views/AssistantPanel.vue';
import AppIcon from './ui/AppIcon.vue';
import {ripple} from './ui/ripple';

interface NavItem {
  view: Exclude<MainView, 'legacy'>;
  label: string;
  icon: string;
  testid: string;
  bottomTestid: string;
}

const props = withDefaults(defineProps<{who?: string}>(), {who: ''});
const emit = defineEmits<{(event: 'signout'): void}>();

// Derived from the module registry: adding or hiding a main view is a one-line registry edit.
const NAV: NavItem[] = navItems().map(item => ({
  view: item.view as Exclude<MainView, 'legacy'>,
  label: item.label,
  icon: item.icon,
  testid: item.testid,
  bottomTestid: item.bottomTestid,
}));

/** Device IANA time zone, used for every date / check-in call. */
const tz = ((): string => {
  try {
    return Intl.DateTimeFormat().resolvedOptions().timeZone || 'Asia/Shanghai';
  } catch {
    return 'Asia/Shanghai';
  }
})();

const store = createLearnerStore({who: props.who, tz, signout: () => emit('signout')});
provide(STORE_KEY, store);

const avatarLetter = computed(() => {
  const name = (store.who || '').trim();
  return name ? name.slice(0, 1).toUpperCase() : '学';
});

/** A legacy tool is reachable from "我的", so the "我的" nav entry stays highlighted there. */
function isCurrent(view: NavItem['view']): boolean {
  if (view === 'me') return store.view === 'me' || store.view === 'legacy';
  return store.view === view;
}

onMounted(() => {
  store.refreshAll();
});
</script>

<template>
  <main class="workspace learner wf-shell" :class="{'assistant-open': store.assistantOpen}">
    <a class="wf-skip-link" href="#wf-main">跳到主要内容</a>

    <!-- Desktop left rail -->
    <aside class="wf-rail" aria-label="学习端导航">
      <div class="wf-brand">
        <span class="wf-brand-mark"><AppIcon name="logo" :size="20" /></span>
        <span>WordFlow<small>LEARNER STUDIO</small></span>
      </div>
      <nav class="wf-nav" aria-label="主导航">
        <button
          v-for="item in NAV"
          :key="item.view"
          v-ripple
          type="button"
          class="wf-nav-item"
          :aria-current="isCurrent(item.view) ? 'page' : undefined"
          :data-testid="item.testid"
          @click="store.go(item.view)"
        >
          <AppIcon :name="item.icon" :size="19" />
          <span>{{ item.label }}</span>
        </button>
      </nav>
      <div class="wf-rail-footer">
        <div class="wf-account">
          <span class="wf-avatar" aria-hidden="true">{{ avatarLetter }}</span>
          <span class="wf-account-name">{{ store.who }}</span>
        </div>
        <button type="button" class="wf-btn wf-btn-ghost wf-btn-sm wf-btn-block" data-testid="rail-signout" @click="store.signout()">
          <AppIcon name="logout" :size="16" />
          <span>退出</span>
        </button>
      </div>
    </aside>

    <!-- Main content column -->
    <div class="wf-content">
      <div id="wf-main" class="wf-main" tabindex="-1">
        <p v-if="store.loadError" class="wf-alert" role="alert" data-testid="learner-load-error">
          <AppIcon name="alert" :size="18" />
          <span>{{ store.loadError }}</span>
          <button type="button" class="wf-btn wf-btn-sm" @click="store.refreshAll()">重试</button>
        </p>

        <Transition name="wf-page" mode="out-in">
          <HomeView v-if="store.view === 'home'" key="home" />
          <ScenesView v-else-if="store.view === 'scenes'" key="scenes" />
          <WordStudyView v-else-if="store.view === 'vocab'" key="vocab" />
          <SpeakingView v-else-if="store.view === 'speaking'" key="speaking" />
          <LegacyToolsView v-else-if="store.view === 'legacy'" key="legacy" />
          <MeView v-else key="me" />
        </Transition>
      </div>
    </div>

    <!-- Mobile bottom navigation (<=820px) -->
    <nav class="wf-bottom-nav" aria-label="底部导航">
      <button
        v-for="item in NAV"
        :key="'bottom-' + item.view"
        v-ripple
        type="button"
        class="wf-bottom-item"
        :aria-current="isCurrent(item.view) ? 'page' : undefined"
        :data-testid="item.bottomTestid"
        @click="store.go(item.view)"
      >
        <AppIcon :name="item.icon" :size="22" />
        <span>{{ item.label }}</span>
      </button>
    </nav>

    <!-- AI assistant (always mounted; keep the conversation when closed) -->
    <AssistantPanel />

    <!-- Toast stack -->
    <TransitionGroup name="wf-toast" tag="div" class="wf-toasts" aria-live="polite">
      <div v-for="toast in store.toasts" :key="toast.id" class="wf-toast" role="status">{{ toast.text }}</div>
    </TransitionGroup>
  </main>
</template>

<style scoped>
.wf-skip-link {
  position: fixed;
  top: 8px;
  left: 8px;
  z-index: 120;
  padding: 10px 16px;
  border-radius: 12px;
  background: var(--wf-primary);
  color: #fff;
  font-size: 13px;
  font-weight: 650;
  text-decoration: none;
  transform: translateY(-160%);
  transition: transform var(--wf-dur-fast) ease;
}
.wf-skip-link:focus {
  transform: translateY(0);
  outline: 3px solid rgba(80, 125, 97, .3);
  outline-offset: 2px;
}
.wf-rail-footer .wf-btn-block {
  justify-content: flex-start;
}
</style>
