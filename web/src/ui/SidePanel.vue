<script setup lang="ts">
/** Accessible side panel / mobile drawer: Esc, mask click, focus trap and focus restore. */
import {nextTick, onUnmounted, ref, watch} from 'vue';
import AppIcon from './AppIcon.vue';

const props = withDefaults(defineProps<{open: boolean; title: string; subtitle?: string; side?: 'right' | 'bottom'; testid?: string}>(), {
  side: 'right',
  subtitle: '',
  testid: 'wf-panel',
});
const emit = defineEmits<{close: []}>();

const panel = ref<HTMLElement | null>(null);
let previousFocus: HTMLElement | null = null;

function focusables(): HTMLElement[] {
  const root = panel.value;
  if (!root) return [];
  return Array.from(root.querySelectorAll<HTMLElement>(
    'a[href], button:not([disabled]), textarea:not([disabled]), input:not([disabled]), select:not([disabled]), [tabindex]:not([tabindex="-1"])',
  )).filter(node => node.offsetParent !== null);
}

function onKeydown(event: KeyboardEvent): void {
  if (event.key === 'Escape') {
    event.preventDefault();
    emit('close');
    return;
  }
  if (event.key !== 'Tab') return;
  const list = focusables();
  if (!list.length) {
    event.preventDefault();
    panel.value?.focus();
    return;
  }
  const first = list[0];
  const last = list[list.length - 1];
  const active = document.activeElement as HTMLElement | null;
  if (event.shiftKey && (active === first || active === panel.value)) {
    event.preventDefault();
    last.focus();
  } else if (!event.shiftKey && active === last) {
    event.preventDefault();
    first.focus();
  }
}

function lock(locked: boolean): void {
  document.documentElement.style.overflow = locked ? 'hidden' : '';
}

function activate(): void {
  previousFocus = document.activeElement instanceof HTMLElement ? document.activeElement : null;
  document.addEventListener('keydown', onKeydown, true);
  lock(true);
  void nextTick(() => panel.value?.focus());
}

function deactivate(): void {
  document.removeEventListener('keydown', onKeydown, true);
  lock(false);
  if (previousFocus && document.contains(previousFocus)) previousFocus.focus();
  previousFocus = null;
}

watch(() => props.open, open => {
  if (open) activate();
  else deactivate();
}, {immediate: true});

onUnmounted(() => {
  document.removeEventListener('keydown', onKeydown, true);
  if (props.open) lock(false);
});
</script>

<template>
  <Teleport to="body">
    <Transition name="wf-panel">
      <div v-if="open" class="wf-panel-root">
        <div class="wf-panel-mask" aria-hidden="true" @click="emit('close')"></div>
        <section
          ref="panel"
          class="wf-panel"
          :class="'wf-panel-' + side"
          role="dialog"
          aria-modal="true"
          :aria-label="title"
          :data-testid="testid"
          tabindex="-1"
        >
          <header class="wf-panel-head">
            <div>
              <h2>{{ title }}</h2>
              <p v-if="subtitle">{{ subtitle }}</p>
            </div>
            <button type="button" class="wf-icon-btn" aria-label="关闭面板" data-testid="panel-close" @click="emit('close')">
              <AppIcon name="close" />
            </button>
          </header>
          <div class="wf-panel-body">
            <slot />
          </div>
          <footer v-if="$slots.footer" class="wf-panel-foot">
            <slot name="footer" />
          </footer>
        </section>
      </div>
    </Transition>
  </Teleport>
</template>
