<script setup lang="ts">
/** Card shell with a pointer-following spotlight (fine pointers only, honouring reduced motion). */
withDefaults(defineProps<{tag?: string}>(), {tag: 'div'});

function finePointer(): boolean {
  if (typeof window === 'undefined' || typeof window.matchMedia !== 'function') return false;
  return window.matchMedia('(hover: hover) and (pointer: fine)').matches
    && !window.matchMedia('(prefers-reduced-motion: reduce)').matches;
}

function onMove(event: PointerEvent): void {
  if (!finePointer()) return;
  const node = event.currentTarget as HTMLElement | null;
  if (!node) return;
  const rect = node.getBoundingClientRect();
  node.style.setProperty('--wf-mx', `${event.clientX - rect.left}px`);
  node.style.setProperty('--wf-my', `${event.clientY - rect.top}px`);
}
</script>

<template>
  <component :is="tag" class="wf-spot" @pointermove="onMove">
    <slot />
  </component>
</template>
