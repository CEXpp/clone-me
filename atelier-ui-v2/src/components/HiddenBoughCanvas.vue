<script lang="ts">
import {
  extractLuminanceAlpha,
  HIDDEN_BOUGHS,
  type BoughKind,
} from "../boughs";
import { detectAvifSupport } from "../prefetch";

type CleanBoughSource = ImageBitmap | HTMLCanvasElement;

// 同步结果缓存：命中后当帧 0ms 直绘，绝不再绕 requestIdleCallback
const resolvedBitmapCache = new Map<BoughKind, CleanBoughSource>();
const inflightBoughCache = new Map<
  BoughKind,
  Promise<CleanBoughSource | null>
>();

let workerInstance: Worker | null = null;
let workerNextId = 1;
const workerPending = new Map<number, (bmp: ImageBitmap | null) => void>();

function getDecodeWorker(): Worker | null {
  if (
    typeof window === "undefined" ||
    typeof Worker === "undefined" ||
    typeof OffscreenCanvas === "undefined" ||
    typeof createImageBitmap !== "function"
  ) {
    return null;
  }
  if (!workerInstance) {
    try {
      workerInstance = new Worker(
        new URL("../workers/boughDecode.worker.ts", import.meta.url),
        { type: "module" },
      );
      workerInstance.onmessage = (
        event: MessageEvent<{ id: number; bitmap: ImageBitmap | null }>,
      ) => {
        const resolver = workerPending.get(event.data.id);
        if (resolver) {
          workerPending.delete(event.data.id);
          resolver(event.data.bitmap);
        }
      };
      workerInstance.onerror = () => {
        for (const resolver of workerPending.values()) resolver(null);
        workerPending.clear();
        workerInstance?.terminate();
        workerInstance = null;
      };
    } catch {
      workerInstance = null;
    }
  }
  return workerInstance;
}

function decodeViaMainThread(
  url: string,
  fallbackUrl: string,
): Promise<HTMLCanvasElement | null> {
  return new Promise<HTMLCanvasElement | null>((resolve) => {
    const img = new Image();
    img.decoding = "async";
    let triedFallback = false;
    img.onload = () => {
      try {
        const w = img.naturalWidth;
        const h = img.naturalHeight;
        if (!w || !h) {
          resolve(null);
          return;
        }
        const off = document.createElement("canvas");
        off.width = w;
        off.height = h;
        const octx = off.getContext("2d", { willReadFrequently: true });
        if (!octx) {
          resolve(null);
          return;
        }
        octx.drawImage(img, 0, 0);
        const imgData = octx.getImageData(0, 0, w, h);
        const d = imgData.data;
        for (let i = 0; i < d.length; i += 4) {
          d[i + 3] = extractLuminanceAlpha(d[i], d[i + 1], d[i + 2]);
        }
        octx.putImageData(imgData, 0, 0);
        resolve(off);
      } catch {
        resolve(null);
      }
    };
    img.onerror = () => {
      if (!triedFallback && fallbackUrl && fallbackUrl !== url) {
        triedFallback = true;
        img.src = fallbackUrl;
        return;
      }
      resolve(null);
    };
    img.src = url;
  });
}

function loadCleanBough(kind: BoughKind): Promise<CleanBoughSource | null> {
  const ready = resolvedBitmapCache.get(kind);
  if (ready) return Promise.resolve(ready);
  if (typeof window === "undefined" || typeof document === "undefined") {
    return Promise.resolve(null);
  }
  const existing = inflightBoughCache.get(kind);
  if (existing) return existing;

  const meta = HIDDEN_BOUGHS[kind];
  const promise = detectAvifSupport().then(async (supportsAvif) => {
    const primaryUrl = supportsAvif ? meta.avif : meta.webp;
    const worker = getDecodeWorker();
    let result: CleanBoughSource | null = null;

    if (worker) {
      result = await new Promise<ImageBitmap | null>((resolve) => {
        const id = workerNextId++;
        workerPending.set(id, resolve);
        worker.postMessage({
          id,
          url: primaryUrl,
          fallbackUrl: meta.webp,
        });
      });
    }

    if (!result) {
      result = await decodeViaMainThread(primaryUrl, meta.webp);
    }

    if (result) {
      resolvedBitmapCache.set(kind, result);
    }
    inflightBoughCache.delete(kind);
    return result;
  });

  inflightBoughCache.set(kind, promise);
  return promise;
}
</script>

<script setup lang="ts">
/**
 * 暗曜苏绣隐藏折枝与通顶花树组件（0ms 缓存快路径 + 同源 Web Worker 去黑底 + 粘滞余晖蒙版）：
 * - 已缓存的折枝在挂载/切换当帧 0ms 同步直绘；未缓存时在同源 Worker 线程完成解码去背，零主线程卡顿；
 * - 静置呈现 14.5% 暗金真丝织锦底影，指针拂过按画幅自适应半径 ~0.8s 渐显、~2.4s 余晖缓退；
 * - 归零即停帧 0% 空闲 CPU，暂停动效时固定渲染 18% 静态暗绣剪影。
 */
import { computed, onBeforeUnmount, onMounted, ref, watch } from "vue";
import {
  computeAnchoredRect,
  computeRevealRadius,
  DEFAULT_REST_ALPHA,
  stepViscousHeat,
  type BoughAnchor,
} from "../boughs";
import { effectiveMotion } from "../shared";

interface HeatNode {
  x: number;
  y: number;
  heat: number;
}

interface PollenMote {
  x: number;
  y: number;
  vx: number;
  vy: number;
  size: number;
  life: number;
  maxLife: number;
}

const props = withDefaults(
  defineProps<{
    bough: BoughKind;
    flipX?: boolean;
    anchor?: BoughAnchor;
    restAlpha?: number;
    /** 为 false 时延后发起首次网络解码（用于首页主图 LCP 让路），已缓存时仍 0ms 直绘 */
    ready?: boolean;
  }>(),
  {
    flipX: false,
    anchor: undefined,
    restAlpha: DEFAULT_REST_ALPHA,
    ready: true,
  },
);

const resolvedAnchor = computed<BoughAnchor>(
  () => props.anchor ?? HIDDEN_BOUGHS[props.bough].anchor,
);

const canvasRef = ref<HTMLCanvasElement>();

let artSource: CleanBoughSource | null = null;
let maskCanvas: HTMLCanvasElement | null = null;
let revealCanvas: HTMLCanvasElement | null = null;
let nodes: HeatNode[] = [];
let motes: PollenMote[] = [];
let width = 0;
let height = 0;
let dpr = 1;
let influenceRadius = 185;
let wakeMargin = 215;
let brushRadius = 144;
let rafId = 0;
let lastFrameTime = 0;
let pointerX = -9999;
let pointerY = -9999;
let pointerNear = false;
let loadToken = 0;
let resizeObserver: ResizeObserver | undefined;
let unmounted = false;

function ensureScratchCanvases() {
  if (typeof document === "undefined" || width < 10 || height < 10) return;
  const cw = Math.round(width * dpr);
  const ch = Math.round(height * dpr);
  if (!maskCanvas) maskCanvas = document.createElement("canvas");
  if (!revealCanvas) revealCanvas = document.createElement("canvas");
  if (maskCanvas.width !== cw || maskCanvas.height !== ch) {
    maskCanvas.width = cw;
    maskCanvas.height = ch;
  }
  if (revealCanvas.width !== cw || revealCanvas.height !== ch) {
    revealCanvas.width = cw;
    revealCanvas.height = ch;
  }
}

function buildGrid() {
  const next: HeatNode[] = [];
  if (width < 10 || height < 10) {
    nodes = next;
    return;
  }
  influenceRadius = computeRevealRadius(width, height);
  wakeMargin = Math.round(influenceRadius * 1.15);
  brushRadius = Math.round(influenceRadius * 0.78);
  const step = Math.max(30, Math.min(48, Math.round(influenceRadius * 0.16)));

  for (let y = step * 0.5; y <= height + step * 0.5; y += step) {
    for (let x = step * 0.5; x <= width + step * 0.5; x += step) {
      next.push({ x, y, heat: 0 });
    }
  }
  nodes = next;
}

function drawArtContained(ctx: CanvasRenderingContext2D) {
  if (!artSource || width < 10 || height < 10) return;
  const { dx, dy, dw, dh } = computeAnchoredRect(
    width,
    height,
    artSource.width,
    artSource.height,
    resolvedAnchor.value,
  );

  ctx.save();
  if (props.flipX) {
    ctx.translate(width, 0);
    ctx.scale(-1, 1);
  }
  ctx.drawImage(artSource, dx, dy, dw, dh);
  ctx.restore();
}

function renderStatic(alpha: number) {
  const canvas = canvasRef.value;
  if (!canvas || width < 10 || height < 10) return;
  const ctx = canvas.getContext("2d");
  if (!ctx) return;

  ctx.save();
  ctx.scale(dpr, dpr);
  ctx.clearRect(0, 0, width, height);
  if (artSource) {
    ctx.globalAlpha = alpha;
    drawArtContained(ctx);
  }
  ctx.restore();
}

function renderActive(maxHeat: number) {
  const canvas = canvasRef.value;
  if (!canvas || width < 10 || height < 10) return;
  const ctx = canvas.getContext("2d");
  if (!ctx) return;

  ctx.save();
  ctx.scale(dpr, dpr);
  ctx.clearRect(0, 0, width, height);

  if (artSource) {
    ctx.globalAlpha = props.restAlpha;
    drawArtContained(ctx);

    if (maxHeat > 0.012 && maskCanvas && revealCanvas) {
      const mctx = maskCanvas.getContext("2d");
      const rctx = revealCanvas.getContext("2d");
      if (mctx && rctx) {
        mctx.save();
        mctx.setTransform(1, 0, 0, 1, 0, 0);
        mctx.clearRect(0, 0, maskCanvas.width, maskCanvas.height);
        mctx.scale(dpr, dpr);

        for (const node of nodes) {
          if (node.heat <= 0.012) continue;
          const grad = mctx.createRadialGradient(
            node.x,
            node.y,
            0,
            node.x,
            node.y,
            brushRadius,
          );
          const peak = Math.min(1, node.heat * 0.94);
          grad.addColorStop(0, `rgba(255, 255, 255, ${peak})`);
          grad.addColorStop(0.55, `rgba(255, 255, 255, ${peak * 0.5})`);
          grad.addColorStop(1, "rgba(255, 255, 255, 0)");
          mctx.fillStyle = grad;
          mctx.beginPath();
          mctx.arc(node.x, node.y, brushRadius, 0, Math.PI * 2);
          mctx.fill();
        }
        mctx.restore();

        rctx.save();
        rctx.setTransform(1, 0, 0, 1, 0, 0);
        rctx.clearRect(0, 0, revealCanvas.width, revealCanvas.height);
        rctx.scale(dpr, dpr);
        rctx.globalCompositeOperation = "source-over";
        rctx.globalAlpha = 1;
        drawArtContained(rctx);
        rctx.globalCompositeOperation = "destination-in";
        rctx.setTransform(1, 0, 0, 1, 0, 0);
        rctx.drawImage(maskCanvas, 0, 0);
        rctx.restore();

        ctx.globalAlpha = 0.96;
        ctx.drawImage(revealCanvas, 0, 0, width, height);
      }
    }
  }

  if (motes.length) {
    for (const m of motes) {
      const progress = m.life / m.maxLife;
      const alpha = Math.sin(progress * Math.PI) * 0.72;
      if (alpha <= 0.02) continue;
      ctx.fillStyle = `rgba(232, 198, 138, ${alpha.toFixed(3)})`;
      ctx.beginPath();
      ctx.arc(m.x, m.y, m.size, 0, Math.PI * 2);
      ctx.fill();
    }
  }

  ctx.restore();
}

function tick(time: number) {
  if (!effectiveMotion.value || document.hidden || unmounted) {
    rafId = 0;
    lastFrameTime = 0;
    return;
  }

  const dt = lastFrameTime
    ? Math.min(0.1, (time - lastFrameTime) / 1000)
    : 1 / 60;
  lastFrameTime = time;

  let maxHeat = 0;
  let localPointerHeat = 0;

  for (const node of nodes) {
    let target = 0;
    if (pointerNear) {
      const dx = node.x - pointerX;
      const dy = node.y - pointerY;
      const dist = Math.hypot(dx, dy);
      if (dist < influenceRadius) {
        target = Math.pow(1 - dist / influenceRadius, 1.3);
      }
    }
    node.heat = stepViscousHeat(node.heat, target, dt);
    if (node.heat > maxHeat) maxHeat = node.heat;
    if (pointerNear && target > 0.55 && node.heat > localPointerHeat) {
      localPointerHeat = node.heat;
    }
  }

  if (
    pointerNear &&
    localPointerHeat > 0.45 &&
    motes.length < 28 &&
    Math.random() < dt * 11
  ) {
    motes.push({
      x: pointerX + (Math.random() - 0.5) * 56,
      y: pointerY + (Math.random() - 0.5) * 40,
      vx: (Math.random() - 0.5) * 11,
      vy: -(12 + Math.random() * 18),
      size: 0.9 + Math.random() * 0.75,
      life: 0,
      maxLife: 1.0 + Math.random() * 0.85,
    });
  }

  if (motes.length) {
    const alive: PollenMote[] = [];
    for (const m of motes) {
      m.life += dt;
      if (m.life < m.maxLife) {
        m.x += m.vx * dt;
        m.y += m.vy * dt;
        alive.push(m);
      }
    }
    motes = alive;
  }

  renderActive(maxHeat);

  if (maxHeat < 0.01 && motes.length === 0 && !pointerNear) {
    renderStatic(props.restAlpha);
    rafId = 0;
    lastFrameTime = 0;
    return;
  }

  rafId = requestAnimationFrame(tick);
}

function wakeLoop() {
  if (rafId || !effectiveMotion.value || document.hidden || !artSource) return;
  lastFrameTime = 0;
  rafId = requestAnimationFrame(tick);
}

function stopLoop() {
  if (rafId) {
    cancelAnimationFrame(rafId);
    rafId = 0;
  }
  lastFrameTime = 0;
}

function onWindowPointerMove(event: PointerEvent) {
  if (!effectiveMotion.value || !artSource) return;
  const canvas = canvasRef.value;
  if (!canvas) return;
  const rect = canvas.getBoundingClientRect();
  if (rect.width < 10 || rect.height < 10) return;

  const lx = event.clientX - rect.left;
  const ly = event.clientY - rect.top;
  const near =
    lx >= -wakeMargin &&
    lx <= rect.width + wakeMargin &&
    ly >= -wakeMargin &&
    ly <= rect.height + wakeMargin;

  pointerNear = near;
  if (near) {
    pointerX = lx;
    pointerY = ly;
    wakeLoop();
  }
}

function onWindowPointerOut(event: MouseEvent) {
  if (!event.relatedTarget) {
    pointerNear = false;
  }
}

function onVisibilityChange() {
  if (document.hidden) {
    stopLoop();
  } else if (effectiveMotion.value && pointerNear) {
    wakeLoop();
  }
}

function resize() {
  const canvas = canvasRef.value;
  if (!canvas) return;
  const rect = canvas.getBoundingClientRect();
  if (rect.width < 10 || rect.height < 10) return;
  dpr = Math.min(window.devicePixelRatio || 1, 1.75);
  width = rect.width;
  height = rect.height;
  canvas.width = Math.round(width * dpr);
  canvas.height = Math.round(height * dpr);
  ensureScratchCanvases();
  buildGrid();
  renderStatic(effectiveMotion.value ? props.restAlpha : 0.18);
}

function activateBough(kind: BoughKind) {
  const token = ++loadToken;
  // 快路径：缓存命中当帧 0ms 同步直绘
  const cached = resolvedBitmapCache.get(kind);
  if (cached) {
    artSource = cached;
    for (const n of nodes) n.heat = 0;
    motes = [];
    renderStatic(effectiveMotion.value ? props.restAlpha : 0.18);
    if (pointerNear && effectiveMotion.value) wakeLoop();
    return;
  }

  if (!props.ready) return;

  void loadCleanBough(kind).then((loaded) => {
    if (unmounted || token !== loadToken) return;
    artSource = loaded;
    for (const n of nodes) n.heat = 0;
    motes = [];
    renderStatic(effectiveMotion.value ? props.restAlpha : 0.18);
    if (pointerNear && effectiveMotion.value) wakeLoop();
  });
}

watch(
  () => [props.bough, props.ready] as const,
  ([kind]) => {
    activateBough(kind);
  },
);

watch([() => props.flipX, resolvedAnchor], () => {
  renderStatic(effectiveMotion.value ? props.restAlpha : 0.18);
});

watch(effectiveMotion, (on) => {
  if (!on) {
    stopLoop();
    for (const n of nodes) n.heat = 0;
    motes = [];
    renderStatic(0.18);
  } else {
    renderStatic(props.restAlpha);
    if (pointerNear) wakeLoop();
  }
});

onMounted(() => {
  resize();
  if (typeof ResizeObserver !== "undefined" && canvasRef.value) {
    resizeObserver = new ResizeObserver(resize);
    resizeObserver.observe(canvasRef.value);
  }
  window.addEventListener("pointermove", onWindowPointerMove, {
    passive: true,
  });
  window.addEventListener("mouseout", onWindowPointerOut, { passive: true });
  document.addEventListener("visibilitychange", onVisibilityChange);
  activateBough(props.bough);
});

onBeforeUnmount(() => {
  unmounted = true;
  stopLoop();
  resizeObserver?.disconnect();
  window.removeEventListener("pointermove", onWindowPointerMove);
  window.removeEventListener("mouseout", onWindowPointerOut);
  document.removeEventListener("visibilitychange", onVisibilityChange);
});
</script>

<template>
  <canvas
    ref="canvasRef"
    aria-hidden="true"
    class="hidden-bough-canvas"
  ></canvas>
</template>

<style scoped>
.hidden-bough-canvas {
  display: block;
  width: 100%;
  height: 100%;
  pointer-events: none;
}
</style>
