<script setup lang="ts">
defineProps<{kind:'park'|'desk'|'city'|'notebook'}>();
</script>
<template>
 <svg class="scene-vignette" viewBox="0 0 360 145" preserveAspectRatio="xMidYMid slice"
  aria-hidden="true" focusable="false">
  <template v-if="kind==='park'">
   <path fill="#dcebd4" d="M0 0h360v145H0z"/><circle cx="270" cy="39" r="20" fill="#f0cb79"/>
   <path fill="#a5c4a5" d="M0 109q49-73 127-32t132-1q53-20 101 5v64H0z"/>
   <path fill="#719e86" d="M0 130q62-55 137-25t119-6q55-13 104 9v37H0z"/>
   <path fill="#ebd9b4" d="M96 145q17-15 102-32l22 7q-61 15-71 25z"/>
   <path d="M43 117V52m0 37 18-25M43 97 29 80m279 32V59m0 25 14-15" fill="none" stroke="#3d6b56" stroke-width="3" stroke-linecap="round"/>
   <circle cx="43" cy="55" r="15" fill="#5d8f72"/><circle cx="308" cy="63" r="14" fill="#699d81"/>
  </template>
  <template v-else-if="kind==='desk'">
   <path fill="#f1dfd0" d="M0 0h360v145H0z"/><circle cx="282" cy="43" r="24" fill="#f8edce"/>
   <path fill="#b8846f" d="M0 106h360v39H0z"/><path fill="#ecd19d" d="M0 101h360v23H0z"/>
   <path fill="none" stroke="#624d56" stroke-width="6" stroke-linecap="round" d="M100 120h57m-29-4 26-60 40 9"/>
   <path fill="#8f6b78" d="m196 48 31 29-46 8z"/><path fill="#f5e1a4" opacity=".66" d="m181 84 46-7 41 24h-99z"/>
   <rect x="214" y="96" width="56" height="7" rx="3" fill="#738d80"/>
  </template>
  <template v-else-if="kind==='city'">
   <path fill="#dce6e6" d="M0 0h360v145H0z"/><circle cx="266" cy="35" r="18" fill="#eac384"/>
   <path fill="#9bb3b2" d="M0 65h55v45h21V39h42v71h36V59h57v51h26V56h54v54h69v35H0z"/>
   <path fill="#728f91" d="M0 107h360v38H0z"/><path stroke="#f4e3bf" stroke-width="4" stroke-dasharray="15 11" d="M0 126h360"/>
   <path stroke="#3e6562" stroke-width="4" stroke-linecap="round" d="M43 110V49m-14 1h31"/>
  </template>
  <template v-else>
   <path fill="#ece5d1" d="M0 0h360v145H0z"/><circle cx="275" cy="45" r="25" fill="#f3cc8e"/>
   <path fill="#b9c9ae" d="M54 91q46-29 122 14v39H54zm252 0q-46-29-122 14v39h122z"/>
   <path fill="#f7f1df" d="M64 72q51-16 112 29v34q-58-28-112-14zm232 0q-51-16-112 29v34q58-28 112-14z"/>
   <path d="m93 95 56 20m63 0 57-18" fill="none" stroke="#a38f7d" stroke-width="3" stroke-linecap="round"/>
  </template>
 </svg>
</template>
