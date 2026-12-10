<script setup lang="ts">
export type SprigKind =
  "poppy" | "anemone" | "rose" | "delphinium" | "forgetmenot" | "lily";

defineProps<{
  kind?: SprigKind;
  size?: number;
}>();
</script>

<template>
  <svg
    :width="size || 28"
    :height="size || 28"
    viewBox="0 0 36 36"
    fill="none"
    stroke="currentColor"
    stroke-width="1.15"
    stroke-linecap="round"
    stroke-linejoin="round"
    aria-hidden="true"
    class="shrink-0"
  >
    <template v-if="kind === 'poppy'">
      <path d="M18 31V18" />
      <path d="M18 25c-4-1-6-3-7-6" />
      <path
        d="M18 18c-5.5 0-9-3.8-7.6-8.4 1.2-3.8 5.2-4.6 7.6-2.4 2.4-2.2 6.4-1.4 7.6 2.4C27 14.2 23.5 18 18 18Z"
        fill="currentColor"
        fill-opacity="0.1"
      />
      <circle cx="18" cy="13.5" r="2" fill="currentColor" />
    </template>
    <template v-else-if="kind === 'anemone'">
      <path d="M18 31V19" />
      <circle cx="18" cy="14" r="2.2" fill="currentColor" />
      <path
        d="M18 6c2.2 2.4 2.2 5.4 0 7.6-2.2-2.2-2.2-5.2 0-7.6ZM25.6 11.4c-1.8 2.8-4.8 3.6-7.4 2.4 1.6-2.8 4.6-3.6 7.4-2.4ZM23 20.6c-3-.6-4.8-3-4.6-6 3 .6 4.8 3 4.6 6ZM13 20.6c-.2-3 1.6-5.4 4.6-6 .2 3-1.6 5.4-4.6 6ZM10.4 11.4c2.8-1.2 5.8-.4 7.4 2.4-2.6 1.2-5.6.4-7.4-2.4Z"
      />
    </template>
    <template v-else-if="kind === 'rose'">
      <path d="M18 31V20" />
      <path d="M18 26c4.2-.8 6.8-3 7.6-6" />
      <path d="M18 24c-3.8-.8-6-2.6-6.8-5.2" />
      <path
        d="M18 19c4.5 0 7.5-3 7.5-6.6 0-3.2-2.6-5.4-5.8-5.4-2.6 0-4.6 1.7-4.6 4 0 2 1.6 3.4 3.4 3.4 1.6 0 2.5-1 2.2-2.2"
      />
      <path d="M18 19c-4.5 0-7.5-3-7.5-6.6 0-2.8 2-4.8 4.6-5.3" />
    </template>
    <template v-else-if="kind === 'delphinium'">
      <path d="M18 32V6" />
      <path
        d="M18 10l-4-2M18 10l4-2M18 16l-5-2.2M18 16l5-2.2M18 22l-5.5-2.4M18 22l5.5-2.4"
      />
      <circle cx="18" cy="6" r="1.4" fill="currentColor" />
      <circle cx="13" cy="13.5" r="1.6" />
      <circle cx="23" cy="13.5" r="1.6" />
      <circle cx="12" cy="19.5" r="1.8" />
      <circle cx="24" cy="19.5" r="1.8" />
    </template>
    <template v-else-if="kind === 'forgetmenot'">
      <path d="M10 30c3-6 7-11 14-16" />
      <circle cx="14" cy="15" r="3.4" />
      <circle cx="14" cy="15" r="1" fill="currentColor" />
      <circle cx="23.5" cy="12" r="3.6" />
      <circle cx="23.5" cy="12" r="1" fill="currentColor" />
      <circle cx="23" cy="22" r="3.1" />
      <circle cx="23" cy="22" r="0.9" fill="currentColor" />
    </template>
    <template v-else>
      <path d="M18 32V16" />
      <path
        d="M18 16c-5-2-9-6-8-10 4 0 7 3 8 7 1-4 4-7 8-7 1 4-3 8-8 10Z"
        fill="currentColor"
        fill-opacity="0.1"
      />
      <path d="M18 16c-4 2-6 5-5 8M18 16c4 2 6 5 5 8" />
      <circle cx="18" cy="11" r="1.2" fill="currentColor" />
    </template>
  </svg>
</template>
