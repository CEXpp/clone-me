<script setup lang="ts">
import BotanicalMark from "./BotanicalMark.vue";

defineProps<{ size?: number }>();
</script>

<template>
  <BotanicalMark :size="size || 24" />
</template>
