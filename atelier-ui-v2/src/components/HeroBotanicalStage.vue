<script setup lang="ts">
/**
 * 暗曜植物刺绣主舞台：
 * - 同步读取初始 viewport 断点，杜绝移动端先拉 hero-desktop 再切 hero-mobile 的双倍下载；
 * - 同源 LQIP 雪碧图 0ms 托底 + AVIF/WebP <picture> 同步解码首屏 LCP；
 * - hero-breathing.mp4 智能让路至一级核心导航图预热完成后（或 900ms 空闲后，若用户已切页则立即取消）；
 * - 6 枚刺绣花卉交互锚点绑定悬停/聚焦意图预热抢跑。
 */
import {
  computed,
  nextTick,
  onBeforeUnmount,
  onMounted,
  ref,
  watch,
} from "vue";
import { ATELIER_ASSETS } from "../atelierAssets";
import {
  HERO_HOTSPOTS,
  type ArchiveTab,
  type BotanicalHotspot,
} from "../botanicalData";
import { useMediaQuery } from "../composables/useMediaQuery";
import { lqipStyle } from "../lqip";
import {
  limitedConnection,
  prefetchRouteIntent,
  scheduleAtelierPrefetch,
} from "../prefetch";
import { effectiveMotion, profile } from "../shared";
import BotanicalSprig from "./BotanicalSprig.vue";
import SilkFringeCanvas from "./SilkFringeCanvas.vue";

const emit = defineEmits<{
  openArchive: [tab: ArchiveTab];
  askPrompt: [question: string];
  openEaster: [source: "bud" | "silk"];
  resonanceUnlocked: [];
  heroReady: [];
}>();

const isDesktop = useMediaQuery("(min-width: 768px)", true);
const heroImgEl = ref<HTMLImageElement>();
const heroImgReady = ref(false);
const videoMountAllowed = ref(false);
const videoReady = ref(false);
const videoFailed = ref(false);
const videoEl = ref<HTMLVideoElement>();
const silkRef = ref<InstanceType<typeof SilkFringeCanvas>>();
const activeHotspotId = ref<string | null>(null);
const promptsPopoverOpen = ref(false);
const anemoneAnchorEl = ref<HTMLElement | null>(null);
const anemoneBtnEl = ref<HTMLButtonElement | null>(null);

let videoDeferTimer: ReturnType<typeof setTimeout> | undefined;
let unmounted = false;

const stageMode = computed<"desktop" | "mobile">(() =>
  isDesktop.value ? "desktop" : "mobile",
);

const heroLqipStyle = computed(() =>
  lqipStyle(isDesktop.value ? "heroDesktop" : "heroMobile"),
);

const promptChoices = computed(() => profile.value.quickQuestions);

function setAnemoneAnchor(el: unknown, id: string) {
  if (id === "anemone") {
    anemoneAnchorEl.value = el instanceof HTMLElement ? el : null;
  }
}

function setAnemoneBtn(el: unknown, id: string) {
  if (id === "anemone") {
    anemoneBtnEl.value = el instanceof HTMLButtonElement ? el : null;
  }
}

function badgeCount(spot: BotanicalHotspot): string {
  if (spot.id === "poppy") {
    return profile.value.skills.length ? `${profile.value.skills.length}` : "";
  }
  if (spot.id === "rose") {
    return profile.value.projects.length
      ? `${profile.value.projects.length}`
      : "";
  }
  if (spot.id === "delphinium") {
    return profile.value.experiences.length
      ? `${profile.value.experiences.length}`
      : "";
  }
  if (spot.id === "anemone") {
    return `${promptChoices.value.length}`;
  }
  return "";
}

function pointFor(spot: BotanicalHotspot) {
  return isDesktop.value ? spot.desktop : spot.mobile;
}

function warmHotspot(spot: BotanicalHotspot) {
  if (spot.action.type === "archive") {
    prefetchRouteIntent("archive");
    prefetchRouteIntent(`/folio/${spot.action.folio}`);
  } else if (spot.action.type === "prompts") {
    prefetchRouteIntent("/chat");
  } else {
    prefetchRouteIntent("easter");
  }
}

function onHotspotClick(spot: BotanicalHotspot) {
  if (spot.action.type === "archive") {
    promptsPopoverOpen.value = false;
    emit("openArchive", spot.action.tab);
    return;
  }
  if (spot.action.type === "prompts") {
    promptsPopoverOpen.value = !promptsPopoverOpen.value;
    return;
  }
  promptsPopoverOpen.value = false;
  emit("openEaster", "bud");
}

function closePrompts(returnFocus = false) {
  if (!promptsPopoverOpen.value) return;
  promptsPopoverOpen.value = false;
  if (returnFocus) {
    anemoneBtnEl.value?.focus();
  }
}

function choosePrompt(q: string) {
  promptsPopoverOpen.value = false;
  emit("askPrompt", q);
}

function onStagePointerMove(event: PointerEvent) {
  silkRef.value?.applyPointerImpulse(event.clientX, event.clientY);
}

function onStagePointerLeave() {
  silkRef.value?.resetPointer();
}

function onWindowKeydown(event: KeyboardEvent) {
  if (event.key === "Escape" && promptsPopoverOpen.value) {
    event.preventDefault();
    closePrompts(true);
  }
}

function onDocumentPointerDown(event: PointerEvent) {
  if (!promptsPopoverOpen.value) return;
  const anchor = anemoneAnchorEl.value;
  if (
    anchor &&
    event.target instanceof Node &&
    !anchor.contains(event.target)
  ) {
    closePrompts(false);
  }
}

function allowVideoAfterYield() {
  if (unmounted || !isDesktop.value || limitedConnection()) return;
  videoMountAllowed.value = true;
  void nextTick(() => tryPlayVideo());
}

function onHeroImgLoaded() {
  if (!heroImgReady.value) {
    heroImgReady.value = true;
    emit("heroReady");
  }

  const prefetchTask = scheduleAtelierPrefetch();

  if (isDesktop.value && !videoMountAllowed.value) {
    clearTimeout(videoDeferTimer);
    // 让路机制：等核心导航图预热完成后（同时至少让出首屏 900ms 带宽，且用户已离页时自动取消）再挂载 987KB 微动视频
    const minDelay = new Promise<void>((resolve) => {
      videoDeferTimer = setTimeout(resolve, 900);
    });
    void Promise.all([prefetchTask, minDelay]).then(allowVideoAfterYield);
  }
}

function syncHeroComplete() {
  const el = heroImgEl.value;
  if (el && el.complete && el.naturalWidth > 0) {
    onHeroImgLoaded();
  }
}

function tryPlayVideo() {
  if (
    !isDesktop.value ||
    !effectiveMotion.value ||
    !videoMountAllowed.value ||
    videoFailed.value
  ) {
    return;
  }
  const el = videoEl.value;
  if (!el) return;
  const maybePromise = el.play();
  if (maybePromise && typeof maybePromise.catch === "function") {
    maybePromise.catch(() => {
      videoReady.value = false;
    });
  }
}

function onVideoPlaying() {
  if (isDesktop.value && effectiveMotion.value && !videoFailed.value) {
    videoReady.value = true;
  }
}

function onVideoError() {
  videoReady.value = false;
  videoFailed.value = true;
}

watch([isDesktop, effectiveMotion], async ([desktop, on]) => {
  if (!desktop || !on || videoFailed.value) {
    videoEl.value?.pause();
    videoReady.value = false;
    return;
  }
  await nextTick();
  syncHeroComplete();
  tryPlayVideo();
});

onMounted(() => {
  window.addEventListener("keydown", onWindowKeydown);
  document.addEventListener("pointerdown", onDocumentPointerDown);
  void nextTick(syncHeroComplete);
});

onBeforeUnmount(() => {
  unmounted = true;
  clearTimeout(videoDeferTimer);
  window.removeEventListener("keydown", onWindowKeydown);
  document.removeEventListener("pointerdown", onDocumentPointerDown);
});
</script>

<template>
  <div
    class="botanical-stage"
    :class="isDesktop ? 'stage-desktop' : 'stage-mobile'"
    @pointermove="onStagePointerMove"
    @pointerleave="onStagePointerLeave"
  >
    <div class="stage-canvas-frame">
      <!-- 同源 LQIP 雪碧图 0ms 托底 -->
      <div
        aria-hidden="true"
        class="stage-lqip"
        :class="isDesktop ? 'stage-media--desktop' : 'stage-media--mobile'"
        :style="heroLqipStyle"
      ></div>

      <!-- 主视觉底图（AVIF 优先 + WebP 兜底，LCP 同步解码） -->
      <picture v-if="isDesktop" class="stage-picture">
        <source type="image/avif" :srcset="ATELIER_ASSETS.heroDesktopAvif" />
        <img
          ref="heroImgEl"
          :src="ATELIER_ASSETS.heroDesktopWebp"
          width="1920"
          height="1080"
          loading="eager"
          fetchpriority="high"
          decoding="sync"
          alt="暗曜黑布与素麻刺绣花卉环绕的肖像主视觉"
          class="stage-media stage-media--desktop"
          @load="onHeroImgLoaded"
        />
      </picture>
      <picture v-else class="stage-picture">
        <source type="image/avif" :srcset="ATELIER_ASSETS.heroMobileAvif" />
        <img
          ref="heroImgEl"
          :src="ATELIER_ASSETS.heroMobileWebp"
          width="1080"
          height="1920"
          loading="eager"
          fetchpriority="high"
          decoding="sync"
          alt="暗曜黑布与素麻刺绣花卉肖像移动端主视觉"
          class="stage-media stage-media--mobile"
          @load="onHeroImgLoaded"
        />
      </picture>

      <!-- 渐进增强：一级预热完成且主图稳定后再挂载微动视频 -->
      <video
        v-if="
          isDesktop &&
          effectiveMotion &&
          videoMountAllowed &&
          heroImgReady &&
          !videoFailed
        "
        ref="videoEl"
        :src="ATELIER_ASSETS.heroBreathingMp4"
        autoplay
        muted
        loop
        playsinline
        preload="auto"
        aria-hidden="true"
        class="stage-media stage-media--desktop stage-video"
        :class="{ 'is-ready': videoReady }"
        @loadeddata="tryPlayVideo"
        @canplay="tryPlayVideo"
        @playing="onVideoPlaying"
        @error="onVideoError"
      ></video>

      <!-- 窄带 Verlet 交互黑丝与鎏金流苏（主图就绪后启动动画循环） -->
      <SilkFringeCanvas
        ref="silkRef"
        :mode="stageMode"
        :active-motion="effectiveMotion"
        :ready="heroImgReady"
        @resonance="emit('resonanceUnlocked')"
      />

      <!-- 6 枚精准校准的花卉交互锚点 -->
      <div class="hotspot-layer" role="group" aria-label="刺绣花卉交互导航">
        <div
          v-for="spot in HERO_HOTSPOTS"
          :key="spot.id"
          :ref="(el) => setAnemoneAnchor(el, spot.id)"
          class="hotspot-anchor"
          :style="{
            left: pointFor(spot).x + '%',
            top: pointFor(spot).y + '%',
            '--spot-accent': spot.accent,
          }"
          @mouseenter="
            activeHotspotId = spot.id;
            warmHotspot(spot);
          "
          @mouseleave="activeHotspotId = null"
        >
          <button
            :ref="(el) => setAnemoneBtn(el, spot.id)"
            type="button"
            class="hotspot-btn"
            :class="{
              'hotspot-btn--subtle': spot.subtle,
              'hotspot-btn--active':
                activeHotspotId === spot.id ||
                (spot.id === 'anemone' && promptsPopoverOpen),
            }"
            :aria-label="`${spot.speciesCn}：${spot.label}（${spot.floralNote}）`"
            :aria-expanded="
              spot.id === 'anemone' ? promptsPopoverOpen : undefined
            "
            @focus="
              activeHotspotId = spot.id;
              warmHotspot(spot);
            "
            @blur="activeHotspotId = null"
            @click="onHotspotClick(spot)"
          >
            <svg
              viewBox="0 0 36 36"
              width="30"
              height="30"
              fill="none"
              aria-hidden="true"
              class="hotspot-halo atelier-animated"
            >
              <circle
                cx="18"
                cy="18"
                r="13.5"
                stroke="var(--spot-accent)"
                stroke-opacity="0.48"
                stroke-width="0.85"
                stroke-dasharray="2.2 2.6"
                class="halo-ring"
                :class="{ 'halo-ring--pulse': effectiveMotion }"
              />
              <circle
                cx="18"
                cy="18"
                r="6.8"
                stroke="var(--spot-accent)"
                stroke-opacity="0.85"
                stroke-width="1"
              />
              <circle cx="18" cy="18" r="2.2" fill="var(--spot-accent)" />
            </svg>
          </button>

          <!-- 悬停/聚焦花卉名牌 -->
          <div
            v-if="
              activeHotspotId === spot.id &&
              !(spot.id === 'anemone' && promptsPopoverOpen)
            "
            role="tooltip"
            class="hotspot-plaque"
            :class="
              spot.tooltipSide === 'left' ? 'plaque-left' : 'plaque-right'
            "
          >
            <div class="flex items-center gap-2">
              <BotanicalSprig
                :kind="spot.sprig"
                :size="18"
                class="text-[var(--spot-accent)]"
              />
              <span class="plaque-label">{{ spot.label }}</span>
              <span v-if="badgeCount(spot)" class="dock-count">{{
                badgeCount(spot)
              }}</span>
            </div>
            <p class="plaque-note">{{ spot.floralNote }}</p>
          </div>

          <!-- 月白银莲花：灵感花语提问玻璃浮窗 -->
          <div
            v-if="spot.id === 'anemone' && promptsPopoverOpen"
            class="anemone-popover"
            role="region"
            aria-label="灵感花语提问"
          >
            <div class="anemone-popover-head">
              <span class="editorial-eyebrow !text-[10px]">
                银莲花语 · 快捷提问
              </span>
              <button
                type="button"
                class="btn-ghost !min-h-0 !py-0.5 !px-1.5 text-[11px]"
                aria-label="收起灵感花语"
                @click.stop="closePrompts(true)"
              >
                ×
              </button>
            </div>
            <div class="flex flex-col gap-1.5">
              <p v-if="!promptChoices.length" class="text-sm">
                暂未设置快捷提问。
              </p>
              <button
                v-for="q in promptChoices"
                :key="q"
                type="button"
                class="anemone-prompt-btn"
                @click.stop="choosePrompt(q)"
              >
                <span>{{ q }}</span>
                <span class="text-[var(--accent)] ml-2 shrink-0">↗</span>
              </button>
            </div>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.botanical-stage {
  position: relative;
  width: 100%;
  display: flex;
  justify-content: center;
  align-items: center;
  user-select: none;
}

.stage-desktop .stage-canvas-frame {
  position: relative;
  width: 100%;
  max-width: 1520px;
  aspect-ratio: 16 / 9;
  overflow: visible;
}

.stage-mobile .stage-canvas-frame {
  position: relative;
  width: 100%;
  max-width: 520px;
  aspect-ratio: 9 / 16;
  overflow: visible;
}

.stage-lqip {
  position: absolute;
  inset: 0;
  filter: blur(14px);
  transform: scale(1.02);
  pointer-events: none;
  z-index: 0;
}

.stage-picture {
  position: absolute;
  inset: 0;
  display: block;
  z-index: 1;
}

.stage-media {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
  opacity: 1;
  transition: none;
  pointer-events: none;
}

.stage-media--desktop {
  -webkit-mask-image:
    linear-gradient(
      to right,
      transparent 0%,
      #000 12%,
      #000 94%,
      transparent 100%
    ),
    linear-gradient(
      to bottom,
      transparent 0%,
      #000 6%,
      #000 94%,
      transparent 100%
    );
  -webkit-mask-composite: source-in;
  mask-image:
    linear-gradient(
      to right,
      transparent 0%,
      #000 12%,
      #000 94%,
      transparent 100%
    ),
    linear-gradient(
      to bottom,
      transparent 0%,
      #000 6%,
      #000 94%,
      transparent 100%
    );
  mask-composite: intersect;
}

.stage-media--mobile {
  -webkit-mask-image: linear-gradient(
    to bottom,
    transparent 0%,
    #000 5%,
    #000 84%,
    transparent 100%
  );
  mask-image: linear-gradient(
    to bottom,
    transparent 0%,
    #000 5%,
    #000 84%,
    transparent 100%
  );
}

.stage-video {
  opacity: 0;
  transition: opacity 0.12s ease-out;
  z-index: 2;
}

.stage-video.is-ready {
  opacity: 1;
}

.hotspot-layer {
  position: absolute;
  inset: 0;
  z-index: 20;
  pointer-events: none;
}

.hotspot-anchor {
  position: absolute;
  transform: translate(-50%, -50%);
  pointer-events: auto;
}

.hotspot-btn {
  width: 44px;
  height: 44px;
  padding: 0;
  border: 0;
  border-radius: 9999px;
  background: radial-gradient(
    circle,
    color-mix(in srgb, var(--spot-accent) 18%, transparent) 0%,
    transparent 68%
  );
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  color: var(--spot-accent);
  transition:
    transform 0.24s ease,
    opacity 0.24s ease;
}

.hotspot-btn--subtle {
  opacity: 0.42;
}

.hotspot-btn:hover,
.hotspot-btn:focus-visible,
.hotspot-btn--active {
  opacity: 1;
  transform: scale(1.16);
}

.hotspot-halo .halo-ring {
  transform-origin: center;
}

.hotspot-halo .halo-ring--pulse {
  animation: couture-breathe 3.6s ease-in-out infinite;
}

@keyframes couture-breathe {
  0%,
  100% {
    opacity: 0.38;
    transform: scale(0.94);
  }
  50% {
    opacity: 0.9;
    transform: scale(1.06);
  }
}

.hotspot-plaque {
  position: absolute;
  top: 50%;
  transform: translateY(-50%);
  width: max-content;
  max-width: 248px;
  padding: 10px 13px;
  background: rgba(9, 8, 7, 0.92);
  backdrop-filter: blur(16px);
  -webkit-backdrop-filter: blur(16px);
  border: 1px solid rgba(216, 183, 136, 0.34);
  border-radius: 2px;
  box-shadow: 0 18px 46px rgba(0, 0, 0, 0.78);
  pointer-events: none;
  z-index: 30;
}

.plaque-right {
  left: calc(100% + 10px);
}

.plaque-left {
  right: calc(100% + 10px);
}

.plaque-label {
  font-size: 12px;
  font-weight: 500;
  letter-spacing: 0.08em;
  color: var(--text-main);
  white-space: nowrap;
}

.plaque-note {
  margin: 4px 0 0;
  font-family: var(--font-serif);
  font-size: 12.5px;
  line-height: 1.45;
  color: var(--text-sub);
}

.anemone-popover {
  position: absolute;
  top: calc(100% + 10px);
  right: 0;
  width: min(300px, 78vw);
  padding: 12px;
  background: rgba(10, 9, 8, 0.95);
  backdrop-filter: blur(20px);
  -webkit-backdrop-filter: blur(20px);
  border: 1px solid rgba(216, 183, 136, 0.4);
  border-radius: 2px;
  box-shadow: 0 24px 64px rgba(0, 0, 0, 0.85);
  z-index: 35;
}

.anemone-popover-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding-bottom: 8px;
  margin-bottom: 8px;
  border-bottom: 1px solid rgba(226, 212, 190, 0.14);
}

.anemone-prompt-btn {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  width: 100%;
  text-align: left;
  padding: 8px 10px;
  border-radius: 2px;
  border: 1px solid rgba(226, 212, 190, 0.1);
  background: rgba(243, 238, 229, 0.03);
  color: var(--text-main);
  font-size: 12px;
  line-height: 1.5;
  cursor: pointer;
}

.anemone-prompt-btn:hover {
  border-color: var(--accent);
  background: rgba(216, 183, 136, 0.1);
  color: var(--accent-strong);
}

@media (max-width: 767px) {
  .hotspot-plaque {
    display: none;
  }

  .anemone-popover {
    right: -40px;
  }
}
</style>
