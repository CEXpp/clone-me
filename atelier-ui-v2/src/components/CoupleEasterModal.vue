<script setup lang="ts">
/**
 * 私密双人刺绣藏卷弹窗：
 * 使用原生 <dialog> showModal() + closedby="any"（附旧浏览器 target & 指针坐标兜底），
 * 同源 LQIP 雪碧图托底 + AVIF/WebP 急切加载，显式绑定 couture-void 锁定暗曜主题。
 */
import { nextTick, onBeforeUnmount, ref, useId, watch } from "vue";
import { ATELIER_ASSETS } from "../atelierAssets";
import { lqipStyle } from "../lqip";
import BotanicalMark from "./BotanicalMark.vue";
import Icon from "./Icon.vue";

const props = defineProps<{
  open: boolean;
  source?: "bud" | "silk" | "seal";
}>();

const emit = defineEmits<{
  close: [];
}>();

const dialogEl = ref<HTMLDialogElement>();
const titleId = useId();
const plateMounted = ref(props.open);
let pressedOutside = false;
let unmountTimer: ReturnType<typeof setTimeout> | undefined;

const easterLqipStyle = lqipStyle("easterCouple");

function isOutside(event: PointerEvent, dialog: HTMLDialogElement) {
  const rect = dialog.getBoundingClientRect();
  return (
    event.clientX < rect.left ||
    event.clientX > rect.right ||
    event.clientY < rect.top ||
    event.clientY > rect.bottom
  );
}

function onPointerDown(event: PointerEvent) {
  const dialog = dialogEl.value;
  if (!dialog || "closedBy" in HTMLDialogElement.prototype) return;
  if (event.target !== dialog) {
    pressedOutside = false;
    return;
  }
  pressedOutside = isOutside(event, dialog);
}

function onPointerUp(event: PointerEvent) {
  const dialog = dialogEl.value;
  if (!dialog || "closedBy" in HTMLDialogElement.prototype) return;
  if (pressedOutside && event.target === dialog && isOutside(event, dialog)) {
    dialog.close();
  }
  pressedOutside = false;
}

function scheduleHide() {
  clearTimeout(unmountTimer);
  unmountTimer = setTimeout(() => {
    if (!props.open) plateMounted.value = false;
  }, 300);
}

function onNativeClose() {
  if (dialogEl.value) dialogEl.value.returnValue = "";
  scheduleHide();
  if (props.open) emit("close");
}

function requestClose() {
  if (dialogEl.value?.open) {
    dialogEl.value.close();
  } else {
    scheduleHide();
    emit("close");
  }
}

watch(
  () => props.open,
  async (open) => {
    clearTimeout(unmountTimer);
    if (open) plateMounted.value = true;
    await nextTick();
    const dialog = dialogEl.value;
    if (!dialog) return;
    if (open) {
      if (!dialog.open) {
        if (typeof dialog.showModal === "function") {
          dialog.showModal();
        } else {
          dialog.setAttribute("open", "");
        }
      }
    } else {
      if (dialog.open) dialog.close();
      scheduleHide();
    }
  },
  { immediate: true },
);

onBeforeUnmount(() => {
  clearTimeout(unmountTimer);
  if (dialogEl.value?.open) dialogEl.value.close();
});
</script>

<template>
  <Teleport to="body">
    <dialog
      ref="dialogEl"
      closedby="any"
      :aria-labelledby="titleId"
      class="easter-dialog couture-void"
      @close="onNativeClose"
      @pointerdown="onPointerDown"
      @pointerup="onPointerUp"
    >
      <article class="easter-frame">
        <span class="corner-stitch corner-tl" aria-hidden="true"></span>
        <span class="corner-stitch corner-tr" aria-hidden="true"></span>
        <span class="corner-stitch corner-bl" aria-hidden="true"></span>
        <span class="corner-stitch corner-br" aria-hidden="true"></span>

        <header class="easter-head">
          <div class="flex items-center gap-2.5">
            <BotanicalMark :size="18" />
            <div>
              <p class="editorial-eyebrow !text-[10.5px]">
                私藏绣卷 ·
                {{
                  source === "silk"
                    ? "丝线共鸣"
                    : source === "seal"
                      ? "蜡封印章"
                      : "鎏金花苞"
                }}
              </p>
              <h2 :id="titleId" class="easter-title">
                双人暗绣藏卷 · 繁花并肩
              </h2>
            </div>
          </div>

          <button
            type="button"
            class="btn-ghost"
            aria-label="关闭双人藏卷"
            autofocus
            @click="requestClose"
          >
            <Icon name="close" :size="15" />
          </button>
        </header>

        <figure class="easter-figure">
          <div class="easter-plate-wrap">
            <div
              aria-hidden="true"
              class="easter-lqip"
              :style="easterLqipStyle"
            ></div>
            <picture v-if="plateMounted" class="easter-picture">
              <source
                type="image/avif"
                :srcset="ATELIER_ASSETS.easterCoupleAvif"
              />
              <img
                :src="ATELIER_ASSETS.easterCoupleWebp"
                width="1440"
                height="810"
                loading="eager"
                decoding="async"
                alt="暗曜黑布之上对称繁花花环簇拥着相依微笑的双人刺绣藏画"
                class="easter-plate"
              />
            </picture>
          </div>
          <figcaption class="easter-caption">
            <p class="font-serif-display text-base text-[var(--text-main)]">
              「山海并肩，花脉同织」
            </p>
            <p class="muted text-xs">
              一枚藏匿在肩畔鎏金花苞与垂落丝穗之间的特别绣卷——以冰岛虞美人、大马士革玫瑰、白铁线莲与勿忘我共同绣成对称花环，见证日常之外温柔而笃定的陪伴。
            </p>
          </figcaption>
        </figure>
      </article>
    </dialog>
  </Teleport>
</template>

<style scoped>
.easter-dialog {
  margin: auto;
  padding: 0;
  border: 0;
  background: transparent;
  width: min(calc(100vw - 2rem), 58rem);
  max-height: 92dvh;
  overflow: visible;
}

.easter-dialog[open] {
  display: block;
}

.easter-dialog:modal {
  overscroll-behavior: contain;
}

.easter-dialog::backdrop {
  background: rgba(3, 3, 3, 0.88);
  backdrop-filter: blur(14px);
  -webkit-backdrop-filter: blur(14px);
  overflow: hidden;
  overscroll-behavior: contain;
}

.easter-frame {
  position: relative;
  background: #080706;
  color: var(--text-main);
  border: 1px solid rgba(216, 183, 136, 0.36);
  box-shadow:
    0 32px 110px rgba(0, 0, 0, 0.88),
    inset 0 0 0 6px #080706,
    inset 0 0 0 7px rgba(216, 183, 136, 0.16);
  padding: 20px 24px 24px;
  max-height: 92dvh;
  overflow-y: auto;
}

.corner-stitch {
  position: absolute;
  width: 14px;
  height: 14px;
  border-color: var(--accent);
  pointer-events: none;
}

.corner-tl {
  top: 10px;
  left: 10px;
  border-top: 1px solid;
  border-left: 1px solid;
}

.corner-tr {
  top: 10px;
  right: 10px;
  border-top: 1px solid;
  border-right: 1px solid;
}

.corner-bl {
  bottom: 10px;
  left: 10px;
  border-bottom: 1px solid;
  border-left: 1px solid;
}

.corner-br {
  bottom: 10px;
  right: 10px;
  border-bottom: 1px solid;
  border-right: 1px solid;
}

.easter-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding-bottom: 14px;
  border-bottom: 1px solid rgba(226, 212, 190, 0.14);
}

.easter-title {
  margin: 2px 0 0;
  font-family: var(--font-serif);
  font-size: clamp(18px, 2.2vw, 24px);
  font-weight: 500;
  letter-spacing: 0.06em;
  color: var(--text-main);
}

.easter-figure {
  margin: 18px 0 0;
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.easter-plate-wrap {
  position: relative;
  aspect-ratio: 16 / 9;
  width: 100%;
  background: #060606;
  border: 1px solid rgba(216, 183, 136, 0.22);
  overflow: hidden;
}

.easter-lqip {
  position: absolute;
  inset: 0;
  filter: blur(14px);
  transform: scale(1.04);
}

.easter-picture {
  position: relative;
  z-index: 1;
  display: block;
  width: 100%;
  height: 100%;
}

.easter-plate {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.easter-caption {
  display: flex;
  flex-direction: column;
  gap: 6px;
  text-align: center;
  max-width: 60ch;
  margin: 0 auto;
}

@media (prefers-reduced-motion: no-preference) {
  .easter-dialog {
    opacity: 0;
    transform: scale(0.97) translateY(8px);
    transition:
      opacity 0.28s ease,
      transform 0.28s ease,
      display 0.28s allow-discrete,
      overlay 0.28s allow-discrete;
  }

  .easter-dialog[open] {
    opacity: 1;
    transform: scale(1) translateY(0);
  }

  @starting-style {
    .easter-dialog[open] {
      opacity: 0;
      transform: scale(0.97) translateY(8px);
    }
  }
}
</style>
