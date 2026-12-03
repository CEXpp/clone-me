<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { api } from "../api";
import { pageLabel, referrerLabel } from "../analytics";
import { useAction } from "../shared";
import type { VisitAnalytics, VisitRange } from "../types";

const { busy, error, run } = useAction();
const range = ref<VisitRange>("7d");
const regionMode = ref<"cities" | "provinces">("cities");
const data = ref<VisitAnalytics | null>(null);
const hoveredIndex = ref<number | null>(null);

const ranges: { key: VisitRange; label: string }[] = [
  { key: "today", label: "今日" },
  { key: "7d", label: "近 7 天" },
  { key: "30d", label: "近 30 天" },
  { key: "all", label: "全部累计" },
];

async function load() {
  hoveredIndex.value = null;
  data.value = await api<VisitAnalytics>(
    "/api/admin/analytics?range=" + encodeURIComponent(range.value),
  );
}

function selectRange(next: VisitRange) {
  if (range.value === next) return;
  range.value = next;
  void run(load);
}

function formatNum(value: number): string {
  return value.toLocaleString("zh-CN");
}

function shortDay(day: string): string {
  return day.length >= 10 ? day.slice(5) : day;
}

const kpis = computed(() => {
  if (!data.value) return [];
  const s = data.value.summary;
  return [
    {
      label: "今日访客 UV",
      value: formatNum(s.today.uv),
      sub: `浏览 ${formatNum(s.today.pv)} PV`,
    },
    {
      label: "近 7 天人次",
      value: formatNum(s.last7d.uv),
      sub: `浏览 ${formatNum(s.last7d.pv)} PV`,
    },
    {
      label: "近 30 天人次",
      value: formatNum(s.last30d.uv),
      sub: `浏览 ${formatNum(s.last30d.pv)} PV`,
    },
    {
      label: "历史累计人次",
      value: formatNum(s.total.uv),
      sub: s.total.firstDay
        ? `累计 ${formatNum(s.total.pv)} PV · 始于 ${s.total.firstDay}`
        : "尚无访问记录",
    },
  ];
});

const trendPoints = computed(() => data.value?.trend ?? []);

const maxTrendValue = computed(() => {
  let max = 1;
  for (const point of trendPoints.value) {
    if (point.pv > max) max = point.pv;
    if (point.uv > max) max = point.uv;
  }
  return max;
});

const chartWidth = computed(() => Math.max(560, trendPoints.value.length * 36));
const chartHeight = 168;
const chartTop = 16;
const chartBottom = 26;
const plotHeight = chartHeight - chartTop - chartBottom;

const bars = computed(() => {
  const pts = trendPoints.value;
  if (!pts.length) return [];
  const slot = chartWidth.value / pts.length;
  const barWidth = Math.max(8, Math.min(20, slot * 0.52));
  const max = maxTrendValue.value;
  const labelStep = pts.length <= 10 ? 1 : pts.length <= 20 ? 2 : 5;
  return pts.map((pt, index) => {
    const cx = slot * index + slot / 2;
    const pvHeight = pt.pv > 0 ? Math.max(3, (pt.pv / max) * plotHeight) : 0;
    const uvHeight = pt.uv > 0 ? Math.max(3, (pt.uv / max) * plotHeight) : 0;
    return {
      index,
      day: pt.day,
      short: shortDay(pt.day),
      uv: pt.uv,
      pv: pt.pv,
      x: cx - barWidth / 2,
      cx,
      barWidth,
      pvY: chartTop + plotHeight - pvHeight,
      pvHeight,
      uvY: chartTop + plotHeight - uvHeight,
      uvHeight,
      showLabel:
        index === 0 || index === pts.length - 1 || index % labelStep === 0,
    };
  });
});

const activePoint = computed(() => {
  if (hoveredIndex.value === null) return null;
  return trendPoints.value[hoveredIndex.value] ?? null;
});

const regionRows = computed(() => {
  if (!data.value) return [];
  return regionMode.value === "cities"
    ? data.value.cities
    : data.value.provinces;
});

const totalRegionUv = computed(() =>
  regionRows.value.reduce((acc, row) => acc + row.uv, 0),
);

const totalPagePv = computed(() =>
  (data.value?.pages ?? []).reduce((acc, row) => acc + row.pv, 0),
);

const totalRefUv = computed(() =>
  (data.value?.referrers ?? []).reduce((acc, row) => acc + row.uv, 0),
);

const deviceBreakdown = computed(() => {
  const d = data.value?.devices ?? { desktop: 0, mobile: 0, tablet: 0 };
  const total = d.desktop + d.mobile + d.tablet;
  const pct = (n: number) => (total > 0 ? Math.round((n / total) * 100) : 0);
  return {
    total,
    items: [
      {
        key: "desktop",
        label: "桌面端",
        count: d.desktop,
        pct: pct(d.desktop),
        color: "var(--accent)",
      },
      {
        key: "mobile",
        label: "手机端",
        count: d.mobile,
        pct: pct(d.mobile),
        color: "var(--accent-violet)",
      },
      {
        key: "tablet",
        label: "平板",
        count: d.tablet,
        pct: pct(d.tablet),
        color: "var(--ok)",
      },
    ],
  };
});

function sharePct(part: number, total: number): number {
  if (total <= 0) return 0;
  return Math.max(2, Math.round((part / total) * 100));
}

onMounted(() => run(load));
</script>

<template>
  <section class="space-y-4">
    <div class="flex flex-wrap justify-between gap-3 items-center">
      <div>
        <h1 class="text-lg font-semibold">访问统计</h1>
        <p class="muted text-xs">
          仅管理员可见 · 匿名按日汇总 · 长期随备份留存
        </p>
      </div>
      <div class="flex flex-wrap items-center gap-2">
        <div class="seg-group" role="group" aria-label="统计时间范围">
          <button
            v-for="item in ranges"
            :key="item.key"
            type="button"
            class="seg-btn"
            :class="{ active: range === item.key }"
            :disabled="busy"
            @click="selectRange(item.key)"
          >
            {{ item.label }}
          </button>
        </div>
        <button type="button" class="btn" :disabled="busy" @click="run(load)">
          刷新
        </button>
      </div>
    </div>

    <p v-if="error" role="alert" class="error">{{ error }}</p>

    <template v-if="data">
      <div class="grid grid-cols-2 lg:grid-cols-4 gap-3">
        <article
          v-for="kpi in kpis"
          :key="kpi.label"
          class="solid-panel p-4 space-y-1"
        >
          <p class="mono-label">{{ kpi.label }}</p>
          <p class="font-mono text-xl font-semibold">{{ kpi.value }}</p>
          <p class="muted text-xs font-mono">{{ kpi.sub }}</p>
        </article>
      </div>

      <section class="solid-panel p-4 space-y-3">
        <div class="flex flex-wrap items-center justify-between gap-2">
          <div class="flex items-center gap-3">
            <h2 class="text-sm font-semibold">每日访问趋势</h2>
            <span class="legend-item">
              <span class="legend-dot uv"></span>UV 访客
            </span>
            <span class="legend-item">
              <span class="legend-dot pv"></span>PV 浏览
            </span>
          </div>
          <p v-if="activePoint" class="font-mono text-xs muted">
            {{ activePoint.day }} · UV {{ formatNum(activePoint.uv) }} · PV
            {{ formatNum(activePoint.pv) }}
          </p>
          <p v-else class="font-mono text-xs muted">
            北京时间（截至 {{ data.meta.today }}）
          </p>
        </div>

        <div v-if="bars.length" class="trend-scroll">
          <svg
            :viewBox="`0 0 ${chartWidth} ${chartHeight}`"
            class="trend-svg"
            role="img"
            aria-label="每日访问趋势图"
          >
            <line
              :x1="0"
              :y1="chartTop + plotHeight"
              :x2="chartWidth"
              :y2="chartTop + plotHeight"
              stroke="var(--border-hair)"
              stroke-width="1"
            />
            <line
              :x1="0"
              :y1="chartTop + plotHeight / 2"
              :x2="chartWidth"
              :y2="chartTop + plotHeight / 2"
              stroke="var(--border-hair)"
              stroke-dasharray="3 4"
              stroke-width="1"
            />
            <g
              v-for="bar in bars"
              :key="bar.day"
              class="trend-group"
              tabindex="0"
              @mouseenter="hoveredIndex = bar.index"
              @mouseleave="hoveredIndex = null"
              @focus="hoveredIndex = bar.index"
              @blur="hoveredIndex = null"
            >
              <title>{{ bar.day }}：UV {{ bar.uv }} / PV {{ bar.pv }}</title>
              <rect
                v-if="bar.pvHeight > 0"
                :x="bar.x"
                :y="bar.pvY"
                :width="bar.barWidth"
                :height="bar.pvHeight"
                rx="3"
                class="bar-pv"
              />
              <rect
                v-if="bar.uvHeight > 0"
                :x="bar.x"
                :y="bar.uvY"
                :width="bar.barWidth"
                :height="bar.uvHeight"
                rx="3"
                class="bar-uv"
              />
              <text
                v-if="bar.showLabel"
                :x="bar.cx"
                :y="chartHeight - 6"
                text-anchor="middle"
                class="axis-label"
              >
                {{ bar.short }}
              </text>
            </g>
          </svg>
        </div>
        <p v-else class="empty">该时段暂无访问记录</p>
      </section>

      <section class="solid-panel p-4 space-y-3">
        <div class="flex flex-wrap items-center justify-between gap-2">
          <div class="flex flex-wrap items-center gap-2">
            <h2 class="text-sm font-semibold">来访地域分布</h2>
            <span
              class="tag"
              :class="data.meta.ipDbLoaded ? 'tag-ok' : 'tag-warn'"
            >
              {{
                data.meta.ipDbLoaded
                  ? `离线 IP 库已就绪 (${data.meta.ipDbSource})`
                  : "离线 IP 库未加载"
              }}
            </span>
          </div>
          <div class="seg-group" role="group" aria-label="地域聚合粒度">
            <button
              type="button"
              class="seg-btn"
              :class="{ active: regionMode === 'cities' }"
              @click="regionMode = 'cities'"
            >
              按城市
            </button>
            <button
              type="button"
              class="seg-btn"
              :class="{ active: regionMode === 'provinces' }"
              @click="regionMode = 'provinces'"
            >
              按省份
            </button>
          </div>
        </div>

        <div v-if="regionRows.length" class="space-y-2.5">
          <div
            v-for="(row, idx) in regionRows"
            :key="`${regionMode}-${row.label}-${idx}`"
            class="rank-row"
          >
            <div class="flex items-center justify-between gap-2 text-sm">
              <div class="flex items-center gap-2 min-w-0">
                <span class="mono-label w-5 shrink-0">{{ idx + 1 }}</span>
                <span class="truncate font-medium">{{ row.label }}</span>
              </div>
              <div class="font-mono text-xs muted shrink-0">
                <span class="text-[var(--text-main)] font-semibold">{{
                  formatNum(row.uv)
                }}</span>
                UV · {{ formatNum(row.pv) }} PV
                <span class="ml-1"
                  >({{
                    totalRegionUv > 0
                      ? Math.round((row.uv / totalRegionUv) * 100)
                      : 0
                  }}%)</span
                >
              </div>
            </div>
            <div class="bar-track">
              <div
                class="bar-fill"
                :style="{ width: `${sharePct(row.uv, totalRegionUv)}%` }"
              ></div>
            </div>
          </div>
        </div>
        <p v-else class="empty">该时段暂无地域统计数据</p>
      </section>

      <div class="grid md:grid-cols-2 gap-4">
        <section class="solid-panel p-4 space-y-3">
          <h2 class="text-sm font-semibold">热门板块</h2>
          <div v-if="data.pages.length" class="space-y-2.5">
            <div v-for="row in data.pages" :key="row.page" class="rank-row">
              <div class="flex items-center justify-between gap-2 text-sm">
                <span>{{ pageLabel(row.page) }}</span>
                <span class="font-mono text-xs muted">
                  <span class="text-[var(--text-main)] font-semibold">{{
                    formatNum(row.pv)
                  }}</span>
                  PV · {{ formatNum(row.uv) }} UV
                </span>
              </div>
              <div class="bar-track">
                <div
                  class="bar-fill bar-fill-violet"
                  :style="{ width: `${sharePct(row.pv, totalPagePv)}%` }"
                ></div>
              </div>
            </div>
          </div>
          <p v-else class="empty">暂无板块浏览数据</p>
        </section>

        <section class="solid-panel p-4 space-y-4">
          <div class="space-y-2.5">
            <h2 class="text-sm font-semibold">设备分布（按 UV）</h2>
            <div v-if="deviceBreakdown.total > 0" class="space-y-2">
              <div class="device-strip" aria-label="设备占比条">
                <div
                  v-for="item in deviceBreakdown.items"
                  :key="item.key"
                  :style="{
                    width: `${item.pct}%`,
                    background: item.color,
                  }"
                ></div>
              </div>
              <div class="grid grid-cols-3 gap-2 text-xs">
                <div
                  v-for="item in deviceBreakdown.items"
                  :key="item.key"
                  class="p-2 rounded-lg bg-[var(--bg-subtle)] space-y-0.5"
                >
                  <div class="flex items-center gap-1.5">
                    <span
                      class="w-2 h-2 rounded-full shrink-0"
                      :style="{ background: item.color }"
                    ></span>
                    <span class="muted">{{ item.label }}</span>
                  </div>
                  <p class="font-mono font-semibold">
                    {{ formatNum(item.count) }} ({{ item.pct }}%)
                  </p>
                </div>
              </div>
            </div>
            <p v-else class="empty">暂无设备分布数据</p>
          </div>

          <div class="border-t border-[var(--border-hair)] pt-3 space-y-2.5">
            <h2 class="text-sm font-semibold">访问来源</h2>
            <div v-if="data.referrers.length" class="space-y-2">
              <div
                v-for="row in data.referrers"
                :key="row.host"
                class="flex items-center justify-between gap-2 text-xs"
              >
                <span class="truncate font-mono">{{
                  referrerLabel(row.host)
                }}</span>
                <span class="font-mono muted shrink-0">
                  {{ formatNum(row.uv) }} UV ·
                  {{
                    totalRefUv > 0
                      ? Math.round((row.uv / totalRefUv) * 100)
                      : 0
                  }}%
                </span>
              </div>
            </div>
            <p v-else class="empty">暂无来源记录</p>
          </div>
        </section>
      </div>

      <details class="fold-panel">
        <summary>
          <span>隐私与统计口径说明</span>
          <span class="fold-chevron">▸</span>
        </summary>
        <div class="fold-body text-xs muted space-y-1.5">
          <p>
            •
            <strong>零 IP 落盘</strong>：服务端收到请求后仅在内存中使用本地离线
            ip2region 查出粗粒度省市，原始 IP 绝不写入数据库、日志或备份。
          </p>
          <p>
            • <strong>每日随机盐去重</strong>：单日去重使用每日轮换随机盐的
            HMAC-SHA256，次日零点后连同盐值一起从 sessions.db
            自动清除，既不可反推 IP，也不跨天追踪个人。
          </p>
          <p>
            • <strong>历史累计口径</strong>：多日/全部累计的 UV
            为各自然日独立访客人次之和；所有按日汇总表保存在 app.db
            中，随系统备份长期留存。
          </p>
          <p>
            •
            <strong>自动排除本人</strong
            >：携带有效管理员登录态访问公开页面时不计入统计；同时自动过滤常见爬虫、压测和健康检查请求。
          </p>
        </div>
      </details>
    </template>
  </section>
</template>

<style scoped>
.seg-group {
  display: inline-flex;
  align-items: center;
  padding: 2px;
  border-radius: 10px;
  background: var(--bg-subtle);
  border: 1px solid var(--border-hair);
}

.seg-btn {
  padding: 5px 10px;
  border-radius: 8px;
  font-size: 12px;
  color: var(--text-sub);
  background: transparent;
  border: 0;
  cursor: pointer;
}

.seg-btn:hover {
  color: var(--text-main);
}

.seg-btn.active {
  background: var(--bg-panel);
  color: var(--text-main);
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.2);
}

.legend-item {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 11px;
  color: var(--text-sub);
}

.legend-dot {
  width: 8px;
  height: 8px;
  border-radius: 9999px;
}

.legend-dot.uv {
  background: var(--accent);
}

.legend-dot.pv {
  background: var(--accent-violet);
  opacity: 0.45;
}

.trend-scroll {
  max-width: 100%;
  overflow-x: auto;
  padding-bottom: 2px;
}

.trend-svg {
  width: 100%;
  min-width: 520px;
  height: 168px;
  display: block;
}

.trend-group {
  cursor: pointer;
  outline: none;
}

.bar-pv {
  fill: var(--accent-violet);
  opacity: 0.32;
}

.bar-uv {
  fill: var(--accent);
  opacity: 0.92;
}

.trend-group:hover .bar-uv,
.trend-group:focus .bar-uv {
  fill: var(--accent-strong);
  opacity: 1;
}

.axis-label {
  font-family: var(--font-mono);
  font-size: 10px;
  fill: var(--text-dim);
}

.rank-row {
  display: flex;
  flex-direction: column;
  gap: 5px;
}

.bar-track {
  height: 6px;
  border-radius: 9999px;
  background: var(--bg-subtle);
  overflow: hidden;
}

.bar-fill {
  height: 100%;
  border-radius: 9999px;
  background: var(--accent);
}

.bar-fill-violet {
  background: var(--accent-violet);
}

.device-strip {
  display: flex;
  height: 8px;
  border-radius: 9999px;
  overflow: hidden;
  background: var(--bg-subtle);
}
</style>
