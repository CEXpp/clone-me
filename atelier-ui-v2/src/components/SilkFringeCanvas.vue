<script setup lang="ts">
/**
 * Verlet 阻尼钟摆刺绣黑丝与鎏金丝穗画布（窄带显存瘦身版）：
 * - 物理画布仅覆盖麻布底缘流苏活动带（桌面高度 17%、移动高度 22%），GPU 合成纹理面积缩减 4.5~6×；
 * - 严格保持 S01 (Y≈87.3%, X:47.6%–99.6%) 与 S02 (Y≈55.6%, X:1%–99%) 精准锚定与 18 丝共鸣手感；
 * - 延后至主图首帧就绪（ready=true）后再启动 RAF 循环，绝不抢占 LCP 帧预算。
 */
import { computed, onBeforeUnmount, onMounted, ref, watch } from "vue";
import { SILK_HEM_GEOMETRY, SilkResonanceTracker } from "../botanicalData";

interface SilkNode {
  x: number;
  y: number;
  oldX: number;
  oldY: number;
}

interface SilkStrand {
  index: number;
  anchorX: number;
  anchorY: number;
  segmentLen: number;
  nodes: SilkNode[];
  gold: boolean;
  width: number;
  shade: string;
  phase: number;
}

const props = withDefaults(
  defineProps<{
    mode: "desktop" | "mobile";
    activeMotion: boolean;
    ready?: boolean;
  }>(),
  {
    ready: true,
  },
);

const emit = defineEmits<{
  resonance: [];
}>();

const BAND_LAYOUT = {
  desktop: { topPct: 84, heightPct: 16 },
  mobile: { topPct: 53, heightPct: 21 },
} as const;

const bandStyle = computed(() => {
  const b = BAND_LAYOUT[props.mode];
  return {
    top: `${b.topPct}%`,
    height: `${b.heightPct}%`,
  };
});

const canvasRef = ref<HTMLCanvasElement>();
const SEGMENTS = 5;
const GRAVITY = 0.36;
const DAMPING = 0.945;

let strands: SilkStrand[] = [];
let rafId = 0;
let lastFrameTime = 0;
let prevDtScale = 1;
let width = 0;
let height = 0;
let dpr = 1;
let lastPointer: {
  x: number;
  y: number;
  vx: number;
  vy: number;
  active: boolean;
} = {
  x: -999,
  y: -999,
  vx: 0,
  vy: 0,
  active: false,
};
let resizeObserver: ResizeObserver | undefined;
const tracker = new SilkResonanceTracker(18, 1500);

function seeded(i: number, salt: number): number {
  const x = Math.sin(i * 127.1 + salt * 311.7) * 43758.5453;
  return x - Math.floor(x);
}

function buildStrands() {
  const spec = SILK_HEM_GEOMETRY[props.mode];
  const band = BAND_LAYOUT[props.mode];
  const count = spec.strandCount;
  const spanX = (spec.endX - spec.startX) * width;
  const startPx = spec.startX * width;

  // 将全舞台比例换算到局部窄带画布坐标，保持毫米级精准对齐麻布底边
  const stageHeight = height / (band.heightPct / 100);
  const topPx = (spec.topY - band.topPct / 100) * stageHeight;
  const maxLen = Math.max(42, spec.maxLengthRatio * stageHeight);

  const goldStep = Math.max(14, Math.floor(count / 5));
  const next: SilkStrand[] = [];

  for (let i = 0; i < count; i++) {
    const jitter = (seeded(i, 1) - 0.5) * (spanX / count) * 0.72;
    const anchorX = startPx + ((i + 0.5) / count) * spanX + jitter;
    const anchorY = topPx + (seeded(i, 2) - 0.5) * 3;
    const lenRatio = 0.42 + seeded(i, 3) * 0.62;
    const totalLen = maxLen * lenRatio;
    const segmentLen = totalLen / SEGMENTS;
    const gold = i > 5 && i % goldStep === 7;

    const nodes: SilkNode[] = [];
    for (let s = 0; s <= SEGMENTS; s++) {
      const ny = anchorY + s * segmentLen;
      nodes.push({ x: anchorX, y: ny, oldX: anchorX, oldY: ny });
    }

    const lightness = 15 + Math.floor(seeded(i, 4) * 18);
    next.push({
      index: i,
      anchorX,
      anchorY,
      segmentLen,
      nodes,
      gold,
      width: gold ? 1.15 : 0.95 + seeded(i, 5) * 0.75,
      shade: gold
        ? seeded(i, 6) > 0.45
          ? "rgba(216, 183, 136, 0.88)"
          : "rgba(235, 209, 167, 0.72)"
        : `rgba(${lightness + 12}, ${lightness + 9}, ${lightness + 6}, 0.9)`,
      phase: seeded(i, 7) * Math.PI * 2,
    });
  }
  strands = next;
}

function resize() {
  const canvas = canvasRef.value;
  if (!canvas) return;
  const rect = canvas.getBoundingClientRect();
  if (rect.width < 10 || rect.height < 10) return;
  dpr = Math.min(window.devicePixelRatio || 1, 2);
  width = rect.width;
  height = rect.height;
  canvas.width = Math.round(width * dpr);
  canvas.height = Math.round(height * dpr);
  buildStrands();
  draw();
}

function applyPointerImpulse(clientX: number, clientY: number) {
  const canvas = canvasRef.value;
  if (!canvas || !props.activeMotion || !props.ready) return;
  const rect = canvas.getBoundingClientRect();
  const px = clientX - rect.left;
  const py = clientY - rect.top;

  if (!lastPointer.active) {
    lastPointer = { x: px, y: py, vx: 0, vy: 0, active: true };
    return;
  }

  const vx = Math.max(-28, Math.min(28, px - lastPointer.x));
  const vy = Math.max(-18, Math.min(18, py - lastPointer.y));
  lastPointer = { x: px, y: py, vx, vy, active: true };

  if (py < -26 || py > height + 36) return;

  const radius = props.mode === "desktop" ? 42 : 34;
  const now = performance.now();

  for (const strand of strands) {
    if (Math.abs(strand.anchorX - px) > radius * 1.4) continue;
    let touched = false;
    for (let s = 1; s <= SEGMENTS; s++) {
      const node = strand.nodes[s];
      const dx = node.x - px;
      const dy = node.y - py;
      const dist = Math.hypot(dx, dy);
      if (dist < radius) {
        const influence = (1 - dist / radius) * (s / SEGMENTS);
        node.x += vx * influence * 0.52 + (dx >= 0 ? 1 : -1) * influence * 1.4;
        node.y += vy * influence * 0.16;
        touched = true;
      }
    }
    if (touched && Math.abs(vx) > 1.2) {
      if (tracker.record(strand.index, now)) {
        emit("resonance");
      }
    }
  }
}

function resetPointer() {
  lastPointer.active = false;
}

function stepPhysics(time: number, dtScale: number) {
  const damping = Math.pow(DAMPING, dtScale);
  const ratio = dtScale / (prevDtScale || 1);
  const dtSq = dtScale * dtScale;
  const breeze = Math.sin(time * 0.0011) * 0.035 * dtSq;
  for (const strand of strands) {
    const nodes = strand.nodes;
    nodes[0].x = strand.anchorX;
    nodes[0].y = strand.anchorY;

    for (let s = 1; s <= SEGMENTS; s++) {
      const n = nodes[s];
      const vx = (n.x - n.oldX) * ratio * damping;
      const vy = (n.y - n.oldY) * ratio * damping;
      n.oldX = n.x;
      n.oldY = n.y;
      const microSway =
        Math.sin(time * 0.0015 + strand.phase + s * 0.35) * 0.028 * dtSq;
      n.x += vx + breeze + microSway;
      n.y += vy + GRAVITY * dtSq;
    }

    for (let iter = 0; iter < 3; iter++) {
      nodes[0].x = strand.anchorX;
      nodes[0].y = strand.anchorY;
      for (let s = 0; s < SEGMENTS; s++) {
        const a = nodes[s];
        const b = nodes[s + 1];
        const dx = b.x - a.x;
        const dy = b.y - a.y;
        const dist = Math.hypot(dx, dy) || 0.0001;
        const diff = (dist - strand.segmentLen) / dist;
        if (s === 0) {
          b.x -= dx * diff;
          b.y -= dy * diff;
        } else {
          a.x += dx * diff * 0.5;
          a.y += dy * diff * 0.5;
          b.x -= dx * diff * 0.5;
          b.y -= dy * diff * 0.5;
        }
      }
    }
  }
}

function draw() {
  const canvas = canvasRef.value;
  if (!canvas) return;
  const ctx = canvas.getContext("2d");
  if (!ctx) return;

  ctx.save();
  ctx.scale(dpr, dpr);
  ctx.clearRect(0, 0, width, height);
  ctx.lineCap = "round";

  for (const strand of strands) {
    const nodes = strand.nodes;
    ctx.beginPath();
    ctx.moveTo(nodes[0].x, nodes[0].y);
    for (let s = 1; s < nodes.length - 1; s++) {
      const midX = (nodes[s].x + nodes[s + 1].x) * 0.5;
      const midY = (nodes[s].y + nodes[s + 1].y) * 0.5;
      ctx.quadraticCurveTo(nodes[s].x, nodes[s].y, midX, midY);
    }
    const last = nodes[nodes.length - 1];
    ctx.lineTo(last.x, last.y);

    ctx.strokeStyle = strand.shade;
    ctx.lineWidth = strand.width;
    ctx.stroke();

    if (strand.gold) {
      ctx.strokeStyle = "rgba(235, 209, 167, 0.28)";
      ctx.lineWidth = strand.width + 1.4;
      ctx.stroke();
    } else if (strand.index % 3 === 0) {
      ctx.strokeStyle = "rgba(218, 205, 184, 0.14)";
      ctx.lineWidth = 0.55;
      ctx.stroke();
    }
  }

  ctx.restore();
}

function tick(time: number) {
  if (!props.activeMotion || !props.ready || document.hidden) {
    rafId = 0;
    lastFrameTime = 0;
    prevDtScale = 1;
    return;
  }
  const dtMs = lastFrameTime ? time - lastFrameTime : 16.6667;
  lastFrameTime = time;
  const dtScale = Math.min(2, Math.max(0.25, dtMs / 16.6667));
  stepPhysics(time, dtScale);
  prevDtScale = dtScale;
  draw();
  rafId = requestAnimationFrame(tick);
}

function startLoop() {
  if (rafId || !props.activeMotion || !props.ready || document.hidden) return;
  lastFrameTime = 0;
  prevDtScale = 1;
  rafId = requestAnimationFrame(tick);
}

function stopLoop() {
  if (rafId) {
    cancelAnimationFrame(rafId);
    rafId = 0;
  }
  lastFrameTime = 0;
  prevDtScale = 1;
}

function onVisibilityChange() {
  if (document.hidden) {
    stopLoop();
  } else if (props.activeMotion && props.ready) {
    startLoop();
  }
}

watch(
  () => props.mode,
  () => {
    resize();
  },
);

watch(
  () => [props.activeMotion, props.ready] as const,
  ([on, ready]) => {
    if (on && ready) {
      startLoop();
    } else {
      stopLoop();
      buildStrands();
      draw();
    }
  },
);

defineExpose({
  applyPointerImpulse,
  resetPointer,
});

onMounted(() => {
  resize();
  if (typeof ResizeObserver !== "undefined" && canvasRef.value) {
    resizeObserver = new ResizeObserver(resize);
    resizeObserver.observe(canvasRef.value);
  }
  document.addEventListener("visibilitychange", onVisibilityChange);
  if (props.activeMotion && props.ready) startLoop();
});

onBeforeUnmount(() => {
  stopLoop();
  resizeObserver?.disconnect();
  document.removeEventListener("visibilitychange", onVisibilityChange);
});
</script>

<template>
  <canvas
    ref="canvasRef"
    aria-hidden="true"
    class="silk-fringe-canvas"
    :style="bandStyle"
  ></canvas>
</template>

<style scoped>
.silk-fringe-canvas {
  position: absolute;
  left: 0;
  width: 100%;
  pointer-events: none;
  z-index: 12;
}
</style>
