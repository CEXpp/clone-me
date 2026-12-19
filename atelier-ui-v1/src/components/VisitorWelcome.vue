<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from "vue";
import { loadVisitorLocation } from "../visitorLocation";
const controller = new AbortController();
const label = ref("正在读取地区…");
onMounted(async () => {
  try {
    const region = await loadVisitorLocation(controller.signal);
    label.value = region === "未知" ? "欢迎来访" : region;
  } catch {
    if (!controller.signal.aborted) label.value = "欢迎来访";
  }
});
onBeforeUnmount(() => controller.abort());
</script>
<template>
  <aside class="node-card" aria-label="访客节点卡片">
    <p class="node-title">来访地区</p>
    <strong role="status">{{ label }}</strong>
    <p class="node-detail">由本站离线地区库估算，仅显示国家或省级地区。</p>
  </aside>
</template>
<style scoped>
.node-card {
  padding: 18px 20px;
  border: 1px solid var(--border-hair, currentColor);
  background: rgba(255, 255, 255, 0.02);
  display: grid;
  gap: 9px;
}
.node-title,
.node-detail {
  font-size: 12px;
  line-height: 1.65;
  color: var(--text-sub, inherit);
}
.node-title {
  letter-spacing: 0.12em;
}
.node-card strong {
  font-size: 18px;
  font-weight: 500;
  color: var(--text-main, inherit);
}
</style>
