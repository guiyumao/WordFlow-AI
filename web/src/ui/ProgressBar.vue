<script setup lang="ts">
import {computed} from 'vue';

const props = withDefaults(defineProps<{value: number; max?: number; label: string; tone?: 'primary' | 'accent'}>(), {
  max: 100,
  tone: 'primary',
});

const percent = computed(() => {
  if (!Number.isFinite(props.max) || props.max <= 0) return 0;
  return Math.max(0, Math.min(100, (Number(props.value || 0) / props.max) * 100));
});
</script>

<template>
  <div
    class="wf-progress"
    :class="{'wf-progress-accent': tone === 'accent'}"
    role="progressbar"
    :aria-label="label"
    :aria-valuemin="0"
    :aria-valuemax="max"
    :aria-valuenow="Math.max(0, Math.min(max, Number(value || 0)))"
  >
    <i :style="{width: percent + '%'}"></i>
  </div>
</template>
