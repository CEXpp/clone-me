<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from "vue";
import { loadVisitorLocation, visitorLocation } from "../visitorLocation";

const loading = ref(!visitorLocation.value);
const failed = ref(false);
const copied = ref(false);
let controller: AbortController | undefined;
let copiedTimer: ReturnType<typeof setTimeout> | undefined;

async function load(force = false) {
  controller?.abort();
  controller = new AbortController();
  loading.value = true;
  failed.value = false;
  try {
    await loadVisitorLocation(controller.signal, force);
  } catch {
    if (!visitorLocation.value?.ip) {
      failed.value = true;
    }
  } finally {
    loading.value = false;
  }
}

async function copyIp() {
  const ip = visitorLocation.value?.ip;
  if (!ip) return;
  try {
    await navigator.clipboard.writeText(ip);
    copied.value = true;
    clearTimeout(copiedTimer);
    copiedTimer = setTimeout(() => {
      copied.value = false;
    }, 1800);
  } catch {
    /* 忽略无剪贴板权限环境 */
  }
}

onMounted(() => {
  void load(false);
});

onBeforeUnmount(() => {
  controller?.abort();
  clearTimeout(copiedTimer);
});
</script>

<template>
  <aside class="node-card" aria-label="访客节点卡片">
    <header class="node-head">
      <div class="node-title-wrap">
        <span class="node-dot" aria-hidden="true"></span>
        <span class="node-title">来访节点</span>
      </div>

      <div class="node-actions">
        <button
          v-if="visitorLocation?.ip"
          type="button"
          class="node-action-btn"
          @click="copyIp"
        >
          {{ copied ? "已复制" : "复制 IP" }}
        </button>
        <button
          v-else-if="!loading"
          type="button"
          class="node-action-btn"
          @click="load(true)"
        >
          重试
        </button>
      </div>
    </header>

    <!-- 加载骨架态 -->
    <div v-if="loading && !visitorLocation?.ip" class="node-skeleton">
      <div class="skel-bar skel-ip"></div>
      <div class="skel-bar skel-meta"></div>
    </div>

    <!-- 失败降级态 -->
    <p v-else-if="failed && !visitorLocation?.ip" class="node-fallback">
      <span>节点信息暂不可用</span>
      <button type="button" class="node-retry-link" @click="load(true)">
        重试
      </button>
    </p>

    <!-- 极简暗曜原生态卡片 -->
    <div v-else-if="visitorLocation?.ip" class="node-body">
      <div class="node-primary-row">
        <span class="node-ip">{{ visitorLocation.ip }}</span>
        <div
          v-if="
            visitorLocation.networkType || visitorLocation.trustScore !== null
          "
          class="node-pills"
        >
          <span v-if="visitorLocation.networkType" class="node-pill">
            {{ visitorLocation.networkType }}
          </span>
          <span v-if="visitorLocation.trustScore !== null" class="node-pill">
            可信度 {{ visitorLocation.trustScore }}
          </span>
        </div>
      </div>

      <dl
        v-if="visitorLocation.place || visitorLocation.network"
        class="node-details"
      >
        <div v-if="visitorLocation.place" class="node-detail-row">
          <dt>归属地</dt>
          <dd>{{ visitorLocation.place }}</dd>
        </div>
        <div v-if="visitorLocation.network" class="node-detail-row">
          <dt>网络</dt>
          <dd>{{ visitorLocation.network }}</dd>
        </div>
      </dl>
    </div>
  </aside>
</template>

<style scoped>
.node-card {
  padding: 18px 20px;
  border-radius: 2px;
  background: rgba(255, 255, 255, 0.02);
  border: 1px solid var(--border-hair);
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.node-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.node-title-wrap {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

.node-dot {
  width: 6px;
  height: 6px;
  border-radius: 9999px;
  background: var(--accent);
  opacity: 0.85;
}

.node-title {
  font-size: 12px;
  letter-spacing: 0.12em;
  color: var(--text-sub);
}

.node-actions {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.node-action-btn {
  padding: 3px 9px;
  border-radius: 2px;
  border: 1px solid var(--border-soft);
  background: transparent;
  color: var(--text-sub);
  font-size: 11.5px;
  cursor: pointer;
}

.node-action-btn:hover {
  border-color: var(--border-glow);
  color: var(--text-main);
  background: var(--bg-subtle);
}

.node-body {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.node-primary-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

/* 干净利落的现代无衬线等宽数字字体，严禁使用衬线体 */
.node-ip {
  font-family:
    ui-sans-serif,
    system-ui,
    -apple-system,
    "Segoe UI",
    Roboto,
    "Helvetica Neue",
    Arial,
    sans-serif;
  font-variant-numeric: tabular-nums;
  font-weight: 600;
  font-size: 1.3rem;
  line-height: 1.25;
  letter-spacing: 0.01em;
  color: var(--text-main);
  word-break: break-all;
}

.node-pills {
  display: inline-flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}

.node-pill {
  padding: 2px 8px;
  border-radius: 2px;
  border: 1px solid var(--border-hair);
  background: rgba(243, 238, 229, 0.035);
  color: var(--text-sub);
  font-size: 11px;
  font-variant-numeric: tabular-nums;
  line-height: 1.5;
}

.node-details {
  margin: 0;
  padding-top: 12px;
  border-top: 1px solid var(--border-soft);
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.node-detail-row {
  display: grid;
  grid-template-columns: 56px minmax(0, 1fr);
  gap: 12px;
  align-items: baseline;
  font-size: 13px;
  line-height: 1.5;
}

.node-detail-row dt {
  color: var(--text-dim);
  font-weight: 400;
}

.node-detail-row dd {
  margin: 0;
  color: var(--text-main);
  font-family:
    ui-sans-serif,
    system-ui,
    -apple-system,
    "Segoe UI",
    Roboto,
    "Helvetica Neue",
    Arial,
    sans-serif;
  font-variant-numeric: tabular-nums;
  overflow-wrap: anywhere;
}

.node-skeleton {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 4px 0;
}

.skel-bar {
  border-radius: 2px;
  background: rgba(243, 238, 229, 0.06);
}

.skel-ip {
  width: 170px;
  height: 22px;
}

.skel-meta {
  width: 240px;
  max-width: 100%;
  height: 14px;
}

.node-fallback {
  margin: 0;
  font-size: 13px;
  color: var(--text-dim);
  display: flex;
  align-items: center;
  gap: 10px;
}

.node-retry-link {
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--accent);
  font-size: 12.5px;
  text-decoration: underline;
  text-underline-offset: 3px;
  cursor: pointer;
}
</style>
