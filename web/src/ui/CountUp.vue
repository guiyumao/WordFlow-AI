<script setup lang="ts">
/** Count-up metric: animates to the real value and always ends on the exact server value. */
import {computed, onMounted, onUnmounted, ref, watch} from 'vue';

const props = withDefaults(defineProps<{value: number; decimals?: number; suffix?: string; prefix?: string; duration?: number}>(), {
  decimals: 0,
  suffix: '',
  prefix: '',
  duration: 560,
});

const shown = ref(0);
let raf = 0;
let startedAt = 0;
let from = 0;
let to = 0;

function format(value: number): string {
  const numeric = Number.isFinite(value) ? value : 0;
  const text = props.decimals > 0 ? numeric.toFixed(props.decimals) : String(Math.round(numeric));
  return `${props.prefix}${text}${props.suffix}`;
}

const display = computed(() => format(shown.value));
const finalLabel = computed(() => format(props.value));

function reduced(): boolean {
  return typeof window !== 'undefined' && typeof window.matchMedia === 'function'
    && window.matchMedia('(prefers-reduced-motion: reduce)').matches;
}

function run(target: number, duration: number): void {
  cancelAnimationFrame(raf);
  to = Number.isFinite(target) ? target : 0;
  if (reduced() || duration <= 0 || typeof requestAnimationFrame !== 'function') {
    from = to;
    shown.value = to;
    return;
  }
  from = shown.value;
  startedAt = performance.now();
  const tick = (now: number): void => {
    const progress = Math.min(1, (now - startedAt) / duration);
    const eased = 1 - Math.pow(1 - progress, 3);
    shown.value = from + (to - from) * eased;
    if (progress < 1) raf = requestAnimationFrame(tick);
    else shown.value = to;
  };
  raf = requestAnimationFrame(tick);
}

onMounted(() => run(props.value, props.duration));
onUnmounted(() => cancelAnimationFrame(raf));
watch(() => props.value, value => run(value, props.duration));
</script>

<template>
  <span :aria-label="finalLabel" :data-final="finalLabel">{{ display }}</span>
</template>
