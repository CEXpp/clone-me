<script setup lang="ts">
defineProps<{ size?: number }>();
</script>

<template>
  <svg
    :width="size || 22"
    :height="size || 22"
    viewBox="0 0 32 32"
    fill="none"
    aria-hidden="true"
    class="shrink-0"
  >
    <g
      stroke="var(--accent)"
      stroke-width="1.2"
      stroke-linecap="round"
      stroke-linejoin="round"
    >
      <path
        d="M16 4.5c2.5 3.1 2.5 7.2 0 10.1-2.5-2.9-2.5-7 0-10.1Z"
        fill="var(--accent)"
        fill-opacity="0.14"
      />
      <path
        d="M26.8 12.4c-2.1 3.6-6 4.9-9.6 3.2 2-3.6 5.9-4.9 9.6-3.2Z"
        fill="var(--accent-rose, var(--accent))"
        fill-opacity="0.16"
      />
      <path
        d="M22.7 25.1c-4.1-.8-6.4-4.2-6-8.2 4 .7 6.5 4.1 6 8.2Z"
        fill="var(--accent)"
        fill-opacity="0.11"
      />
      <path
        d="M9.3 25.1c-.5-4.1 2-7.5 6-8.2.4 4-1.9 7.4-6 8.2Z"
        fill="var(--accent)"
        fill-opacity="0.11"
      />
      <path
        d="M5.2 12.4c3.7-1.7 7.6-.4 9.6 3.2-3.6 1.7-7.5.4-9.6-3.2Z"
        fill="var(--accent-rose, var(--accent))"
        fill-opacity="0.16"
      />
    </g>
    <circle cx="16" cy="16" r="2" fill="var(--accent)" />
    <circle
      cx="16"
      cy="16"
      r="4.2"
      stroke="var(--text-main)"
      stroke-opacity="0.34"
      stroke-width="0.7"
      stroke-dasharray="1.2 1.6"
    />
  </svg>
</template>
