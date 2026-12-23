<script setup lang="ts">
/** Original inline SVG icon set. No icon font, no emoji, no external request. */
import {computed} from 'vue';

const props = withDefaults(defineProps<{name: string; size?: number | string; strokeWidth?: number}>(), {
  size: 20,
  strokeWidth: 1.8,
});

const px = computed(() => (typeof props.size === 'number' ? `${props.size}px` : props.size));
</script>

<template>
  <svg
    class="wf-icon"
    :width="px"
    :height="px"
    viewBox="0 0 24 24"
    fill="none"
    stroke="currentColor"
    :stroke-width="strokeWidth"
    stroke-linecap="round"
    stroke-linejoin="round"
    aria-hidden="true"
    focusable="false"
  >
    <template v-if="name === 'logo'">
      <path d="M12 3.5c3.4 2 5.4 5 5.4 8.6A5.4 5.4 0 0 1 12 17.5a5.4 5.4 0 0 1-5.4-5.4c0-3.6 2-6.6 5.4-8.6Z" />
      <path d="M12 17.5V21" />
      <path d="M9.4 11.7c.7-.7 1.6-1 2.6-1" />
    </template>
    <template v-else-if="name === 'home'">
      <path d="M4 10.8 12 4l8 6.8" />
      <path d="M6.2 9.6V19a1 1 0 0 0 1 1h3.3v-4.6h3V20h3.3a1 1 0 0 0 1-1V9.6" />
    </template>
    <template v-else-if="name === 'scenes'">
      <path d="M4 6.5 9.2 4l5.6 2.5L20 4v13.5L14.8 20l-5.6-2.5L4 20V6.5Z" />
      <path d="M9.2 4v13.5" />
      <path d="M14.8 6.5V20" />
    </template>
    <template v-else-if="name === 'vocab'">
      <rect x="4" y="4" width="16" height="16" rx="3.4" />
      <path d="M8 10h8" />
      <path d="M8 14h5.5" />
      <path d="M8 7.4h4" />
    </template>
    <template v-else-if="name === 'speaking'">
      <rect x="9" y="3.4" width="6" height="11" rx="3" />
      <path d="M5.6 11.2a6.4 6.4 0 0 0 12.8 0" />
      <path d="M12 17.6V21" />
      <path d="M8.6 21h6.8" />
    </template>
    <template v-else-if="name === 'me'">
      <circle cx="12" cy="8.2" r="3.6" />
      <path d="M4.6 20c.6-3.6 3.5-5.8 7.4-5.8s6.8 2.2 7.4 5.8" />
    </template>
    <template v-else-if="name === 'search'">
      <circle cx="11" cy="11" r="6.4" />
      <path d="m15.8 15.8 4 4" />
    </template>
    <template v-else-if="name === 'sparkle'">
      <path d="M12 3.6 13.9 9l5.4 1.9-5.4 1.9L12 18.2l-1.9-5.4L4.7 10.9 10.1 9 12 3.6Z" />
      <path d="M18.4 15.4 19 17l1.6.6-1.6.6-.6 1.6-.6-1.6-1.6-.6 1.6-.6.6-1.6Z" />
    </template>
    <template v-else-if="name === 'calendar'">
      <rect x="4" y="5.4" width="16" height="14.6" rx="3" />
      <path d="M8 3.6v3.4" />
      <path d="M16 3.6v3.4" />
      <path d="M4.6 10h14.8" />
      <path d="m9 14.6 2.1 2.1 4-4" />
    </template>
    <template v-else-if="name === 'arrow-right'">
      <path d="M5 12h14" />
      <path d="m13.4 6.4 5.6 5.6-5.6 5.6" />
    </template>
    <template v-else-if="name === 'arrow-left'">
      <path d="M19 12H5" />
      <path d="m10.6 6.4-5.6 5.6 5.6 5.6" />
    </template>
    <template v-else-if="name === 'chevron-right'">
      <path d="m9.4 5.6 6.4 6.4-6.4 6.4" />
    </template>
    <template v-else-if="name === 'play'">
      <path d="M8.4 5.6v12.8L18.6 12 8.4 5.6Z" />
    </template>
    <template v-else-if="name === 'volume'">
      <path d="M5 9.6h3l4.2-3.6v12l-4.2-3.6H5a1 1 0 0 1-1-1v-2.8a1 1 0 0 1 1-1Z" />
      <path d="M15.6 9.2a4 4 0 0 1 0 5.6" />
      <path d="M18 6.8a7.4 7.4 0 0 1 0 10.4" />
    </template>
    <template v-else-if="name === 'refresh'">
      <path d="M19.4 8.4A8.2 8.2 0 0 0 5.2 7.2L4 9" />
      <path d="M4 4.4V9h4.6" />
      <path d="M4.6 15.6A8.2 8.2 0 0 0 18.8 16.8L20 15" />
      <path d="M20 19.6V15h-4.6" />
    </template>
    <template v-else-if="name === 'close'">
      <path d="m6.4 6.4 11.2 11.2" />
      <path d="M17.6 6.4 6.4 17.6" />
    </template>
    <template v-else-if="name === 'edit'">
      <path d="M4.4 19.6h4l10-10a2.2 2.2 0 0 0-3.1-3.1l-10 10v3.1Z" />
      <path d="m13.8 7.9 2.3 2.3" />
    </template>
    <template v-else-if="name === 'trash'">
      <path d="M4.8 7.2h14.4" />
      <path d="M9.4 7.2V5.4a1 1 0 0 1 1-1h3.2a1 1 0 0 1 1 1v1.8" />
      <path d="m6.6 7.2.8 11.4a1.4 1.4 0 0 0 1.4 1.3h6.4a1.4 1.4 0 0 0 1.4-1.3l.8-11.4" />
      <path d="M10.4 11v5.4" />
      <path d="M13.6 11v5.4" />
    </template>
    <template v-else-if="name === 'check'">
      <path d="m5.4 12.6 4.2 4.2 9-9.6" />
    </template>
    <template v-else-if="name === 'x'">
      <path d="m6.8 6.8 10.4 10.4" />
      <path d="M17.2 6.8 6.8 17.2" />
    </template>
    <template v-else-if="name === 'info'">
      <circle cx="12" cy="12" r="8.4" />
      <path d="M12 11v5.2" />
      <path d="M12 7.8h.01" />
    </template>
    <template v-else-if="name === 'alert'">
      <path d="M12 4.2 3.8 18.4a1 1 0 0 0 .9 1.5h14.6a1 1 0 0 0 .9-1.5L12 4.2Z" />
      <path d="M12 9.6v4.2" />
      <path d="M12 16.6h.01" />
    </template>
    <template v-else-if="name === 'clock'">
      <circle cx="12" cy="12" r="8.2" />
      <path d="M12 7.4V12l3.1 1.9" />
    </template>
    <template v-else-if="name === 'chart'">
      <path d="M4.4 19.2h15.2" />
      <path d="M7.2 19.2v-6.4" />
      <path d="M12 19.2V8.2" />
      <path d="M16.8 19.2V5.2" />
    </template>
    <template v-else-if="name === 'list'">
      <path d="M8.4 6.8h11" />
      <path d="M8.4 12h11" />
      <path d="M8.4 17.2h11" />
      <path d="M4.6 6.8h.01" />
      <path d="M4.6 12h.01" />
      <path d="M4.6 17.2h.01" />
    </template>
    <template v-else-if="name === 'image'">
      <rect x="4" y="4.8" width="16" height="14.4" rx="3" />
      <circle cx="9" cy="9.8" r="1.5" />
      <path d="m5 17.4 4.4-4.2 3.2 2.9 2.6-2.4L19 17" />
    </template>
    <template v-else-if="name === 'book'">
      <path d="M4.4 5.6A1.6 1.6 0 0 1 6 4h4.4v15H6a1.6 1.6 0 0 0-1.6 1.6V5.6Z" />
      <path d="M19.6 5.6A1.6 1.6 0 0 0 18 4h-4.4v15H18a1.6 1.6 0 0 1 1.6 1.6V5.6Z" />
    </template>
    <template v-else-if="name === 'logout'">
      <path d="M10 4.8H6.4a1.6 1.6 0 0 0-1.6 1.6v11.2a1.6 1.6 0 0 0 1.6 1.6H10" />
      <path d="M14.8 8.2 18.6 12l-3.8 3.8" />
      <path d="M9.4 12h9" />
    </template>
    <template v-else-if="name === 'send'">
      <path d="M4.4 11.6 19.6 4.8l-4 14.8-4.6-5-6.6-3Z" />
      <path d="m11 14.6 4-4" />
    </template>
    <template v-else-if="name === 'book-open'">
      <path d="M12 6.4C10.4 5 8 4.6 4.6 5v13c3.4-.4 5.8 0 7.4 1.4 1.6-1.4 4-1.8 7.4-1.4V5c-3.4-.4-5.8 0-7.4 1.4Z" />
      <path d="M12 6.4v13" />
    </template>
    <template v-else-if="name === 'mic'">
      <rect x="9" y="3.4" width="6" height="11" rx="3" />
      <path d="M5.6 11.2a6.4 6.4 0 0 0 12.8 0" />
      <path d="M12 17.6V21" />
      <path d="M8.6 21h6.8" />
    </template>
    <template v-else>
      <circle cx="12" cy="12" r="8.2" />
      <path d="M12 8.4v4.2" />
      <path d="M12 15.6h.01" />
    </template>
  </svg>
</template>
