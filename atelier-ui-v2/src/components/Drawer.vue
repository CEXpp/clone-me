<script setup lang="ts">
/**
 * 现代原生 <dialog> 抽屉/弹窗组件：
 * 遵循 Modern Web Guidance（showModal() 顶层渲染、closedby="any" + 旧浏览器指针坐标及 target 兜底、
 * 原生 ::backdrop overscroll-behavior: contain、延迟卸载插槽避免退出过渡闪白、访客页显式锁定暗曜主题）。
 */
import { computed, nextTick, onBeforeUnmount, ref, useId, watch } from "vue";
import { useRoute } from "vue-router";
import Icon from "./Icon.vue";

const props = defineProps<{
  open: boolean;
  title: string;
  wide?: boolean;
  center?: boolean;
}>();
const emit = defineEmits<{ close: [] }>();
const route = useRoute();
const dialogEl = ref<HTMLDialogElement>();
const titleId = useId();
const rendered = ref(props.open);
let pressedOutside = false;
let unmountTimer: ReturnType<typeof setTimeout> | undefined;

const isVisitorRoute = computed(() => !route.path.startsWith("/admin"));

function isOutsideDialog(event: PointerEvent, dialog: HTMLDialogElement) {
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
  pressedOutside = isOutsideDialog(event, dialog);
}

function onPointerUp(event: PointerEvent) {
  const dialog = dialogEl.value;
  if (!dialog || "closedBy" in HTMLDialogElement.prototype) return;
  if (
    pressedOutside &&
    event.target === dialog &&
    isOutsideDialog(event, dialog)
  ) {
    dialog.close();
  }
  pressedOutside = false;
}

function scheduleUnmount() {
  clearTimeout(unmountTimer);
  unmountTimer = setTimeout(() => {
    if (!props.open) rendered.value = false;
  }, 260);
}

function onNativeClose() {
  if (dialogEl.value) dialogEl.value.returnValue = "";
  scheduleUnmount();
  if (props.open) emit("close");
}

function requestClose() {
  const dialog = dialogEl.value;
  if (dialog?.open) {
    dialog.close();
  } else {
    scheduleUnmount();
    emit("close");
  }
}

watch(
  () => props.open,
  async (open) => {
    clearTimeout(unmountTimer);
    if (open) {
      rendered.value = true;
    }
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
      scheduleUnmount();
    }
  },
  { immediate: true },
);

onBeforeUnmount(() => {
  clearTimeout(unmountTimer);
  const dialog = dialogEl.value;
  if (dialog?.open) dialog.close();
});
</script>

<template>
  <Teleport to="body">
    <dialog
      ref="dialogEl"
      closedby="any"
      :aria-labelledby="titleId"
      class="atelier-dialog"
      :class="[
        { 'couture-void': isVisitorRoute },
        center
          ? 'atelier-dialog--center'
          : wide
            ? 'atelier-dialog--sheet atelier-dialog--wide'
            : 'atelier-dialog--sheet',
      ]"
      @close="onNativeClose"
      @pointerdown="onPointerDown"
      @pointerup="onPointerUp"
    >
      <div class="atelier-dialog-inner">
        <header class="drawer-header">
          <h2 :id="titleId" class="drawer-title">
            {{ title }}
          </h2>
          <button
            type="button"
            class="btn-ghost"
            aria-label="关闭面板"
            autofocus
            @click="requestClose"
          >
            <Icon name="close" :size="15" />
          </button>
        </header>
        <div class="drawer-body safe-bottom">
          <slot v-if="rendered" />
        </div>
      </div>
    </dialog>
  </Teleport>
</template>

<style scoped>
.atelier-dialog {
  margin: 0;
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--text-main);
  max-width: none;
  max-height: none;
  overflow: visible;
}

.atelier-dialog[open] {
  display: flex;
  flex-direction: column;
}

.atelier-dialog:modal {
  overscroll-behavior: contain;
}

.atelier-dialog::backdrop {
  background: var(--scrim);
  backdrop-filter: blur(10px);
  -webkit-backdrop-filter: blur(10px);
  overflow: hidden;
  overscroll-behavior: contain;
}

.atelier-dialog--sheet {
  margin-left: auto;
  width: min(100vw, 36rem);
  height: 100dvh;
}

.atelier-dialog--wide {
  width: min(100vw, 44rem);
}

.atelier-dialog--center {
  margin: auto;
  width: min(calc(100vw - 2rem), 32rem);
  max-height: 86dvh;
}

.atelier-dialog-inner {
  width: 100%;
  height: 100%;
  display: flex;
  flex-direction: column;
  background: var(--bg-panel);
  color: var(--text-main);
  border: 1px solid var(--border-hair);
  box-shadow: 0 28px 90px rgba(0, 0, 0, 0.72);
  overflow: hidden;
}

.atelier-dialog--center .atelier-dialog-inner {
  border-radius: 4px;
}

.atelier-dialog--sheet .atelier-dialog-inner {
  border-right: 0;
  border-top: 0;
  border-bottom: 0;
}

.drawer-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 16px 22px;
  border-bottom: 1px solid var(--border-hair);
  background: linear-gradient(
    to bottom,
    rgba(216, 183, 136, 0.04),
    transparent
  );
}

.drawer-title {
  margin: 0;
  font-family: var(--font-serif);
  font-size: 19px;
  font-weight: 500;
  letter-spacing: 0.04em;
  color: var(--text-main);
}

.drawer-body {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 20px 22px;
  display: flex;
  flex-direction: column;
  gap: 16px;
}

@media (prefers-reduced-motion: no-preference) {
  .atelier-dialog {
    opacity: 0;
    transform: translateY(8px);
    transition:
      opacity 0.24s ease,
      transform 0.24s ease,
      display 0.24s allow-discrete,
      overlay 0.24s allow-discrete;
  }

  .atelier-dialog--sheet {
    transform: translateX(20px);
  }

  .atelier-dialog[open] {
    opacity: 1;
    transform: translate(0, 0);
  }

  @starting-style {
    .atelier-dialog[open] {
      opacity: 0;
      transform: translateY(8px);
    }

    .atelier-dialog--sheet[open] {
      opacity: 0;
      transform: translateX(20px);
    }
  }
}
</style>
