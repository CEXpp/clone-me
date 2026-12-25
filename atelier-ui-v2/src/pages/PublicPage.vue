<script setup lang="ts">
import { computed, defineAsyncComponent, onMounted, ref } from "vue";
import { useRouter } from "vue-router";
import type { ArchiveTab } from "../botanicalData";
import { useMediaQuery } from "../composables/useMediaQuery";
import { prefetchRouteIntent } from "../prefetch";
import { errorText, loadPublicProfile, profile } from "../shared";
import HeroBotanicalStage from "../components/HeroBotanicalStage.vue";
import HiddenBoughCanvas from "../components/HiddenBoughCanvas.vue";
import Icon from "../components/Icon.vue";

// 首屏默认关闭的抽屉与弹窗按需异步加载，砍掉首屏非必要子 chunk 请求
const ArchiveSheet = defineAsyncComponent(
  () => import("../components/ArchiveSheet.vue"),
);
const CoupleEasterModal = defineAsyncComponent(
  () => import("../components/CoupleEasterModal.vue"),
);

const router = useRouter();
const omnibox = ref("");
const showPrompts = ref(false);
const sheetOpen = ref(false);
const sheetEverOpened = ref(false);
const sheetTab = ref<ArchiveTab>("projects");
const profileError = ref("");

const easterOpen = ref(false);
const easterEverOpened = ref(false);
const easterSource = ref<"bud" | "silk" | "seal">("bud");
const silkResonanceUnlocked = ref(false);
const heroReady = ref(false);
const showCanopy = useMediaQuery("(min-width: 900px)", true);

const promptList = computed(() => profile.value.quickQuestions);

async function reloadProfile(force = false) {
  profileError.value = "";
  try {
    await loadPublicProfile(force);
  } catch (e) {
    profileError.value = errorText(e);
  }
}

function submitAsk() {
  const q = omnibox.value.trim();
  if (!q) {
    void router.push("/chat");
    return;
  }
  void router.push({ path: "/chat", query: { ask: q.slice(0, 2000) } });
}

function askChip(q: string) {
  void router.push({ path: "/chat", query: { ask: q.slice(0, 2000) } });
}

function openCategory(tab: ArchiveTab) {
  sheetEverOpened.value = true;
  sheetTab.value = tab;
  sheetOpen.value = true;
}

function openEaster(source: "bud" | "silk" | "seal") {
  easterEverOpened.value = true;
  easterSource.value = source;
  easterOpen.value = true;
}

function onResonanceUnlocked() {
  silkResonanceUnlocked.value = true;
  prefetchRouteIntent("easter");
}

function warmArchiveTab(tab: ArchiveTab) {
  prefetchRouteIntent("archive");
  const sec = tab === "connect" ? "contact" : tab;
  prefetchRouteIntent(`/folio/${sec}`);
}

onMounted(() => {
  void reloadProfile(false);
});
</script>

<template>
  <main class="atelier-hero">
    <!-- 左上全宽 21:9 宋画长梅枝华盖（v-if 响应式裁剪 + 等主图 LCP 就绪后再发起解码） -->
    <div v-if="showCanopy" class="hero-top-bough" aria-hidden="true">
      <HiddenBoughCanvas
        bough="canopy-plum"
        anchor="left-top"
        :ready="heroReady"
      />
    </div>

    <div class="hero-composition">
      <!-- 背景与交互刺绣舞台（桌面 16:9 / 移动 9:16） -->
      <HeroBotanicalStage
        @open-archive="openCategory"
        @ask-prompt="askChip"
        @open-easter="openEaster"
        @resonance-unlocked="onResonanceUnlocked"
        @hero-ready="heroReady = true"
      />

      <!-- 桌面左侧纯黑留白 / 移动下方纯黑留白：编辑排版与提问入口 -->
      <section class="hero-editorial" aria-label="序章与快速提问">
        <div class="editorial-status">
          <span
            class="status-dot"
            :class="{ offline: profile.chatEnabled === false }"
          ></span>
          <span class="editorial-eyebrow">
            {{
              profile.chatEnabled === false
                ? "笔记问答暂未开放"
                : profile.hasSearchableNotes === false
                  ? "暂无可检索的共享笔记"
                  : "共享笔记 · RAG 检索"
            }}
          </span>
        </div>

        <h1 class="couture-title">
          {{ profile.displayName || "暗曜工坊" }}
        </h1>

        <p class="couture-subtitle">
          {{
            profile.headline ||
            "输入问题，检索共享笔记。回答附有出处，方便回看原文。"
          }}
        </p>

        <p v-if="profileError" role="alert" class="error max-w-md">
          {{ profileError }}
          <button
            type="button"
            class="underline ml-2"
            @click="reloadProfile(true)"
          >
            重试
          </button>
        </p>

        <form class="omnibox" @submit.prevent="submitAsk">
          <input
            v-model="omnibox"
            aria-label="快速提问"
            maxlength="2000"
            placeholder="输入关键词或问题，检索共享笔记…"
            @focus="prefetchRouteIntent('/chat')"
          />
          <button
            type="submit"
            class="btn-primary !py-2 !px-5"
            @pointerenter="prefetchRouteIntent('/chat')"
          >
            <span>提问</span>
            <Icon name="arrow" :size="13" />
          </button>
        </form>

        <div class="dock-row" role="group" aria-label="植物志章节入口">
          <button
            type="button"
            class="dock-pill"
            :class="{ active: showPrompts }"
            :aria-expanded="showPrompts"
            @pointerenter="prefetchRouteIntent('/chat')"
            @click="showPrompts = !showPrompts"
          >
            <span>✦ 灵感花语</span>
            <span class="dock-count">{{ promptList.length }}</span>
          </button>

          <button
            type="button"
            class="dock-pill"
            @pointerenter="warmArchiveTab('overview')"
            @focus="warmArchiveTab('overview')"
            @click="openCategory('overview')"
          >
            <span>壹 · 简介</span>
            <span v-if="profile.skills.length" class="dock-count">{{
              profile.skills.length
            }}</span>
          </button>

          <button
            type="button"
            class="dock-pill"
            @pointerenter="warmArchiveTab('projects')"
            @focus="warmArchiveTab('projects')"
            @click="openCategory('projects')"
          >
            <span>贰 · 造物</span>
            <span class="dock-count">{{ profile.projects.length }}</span>
          </button>

          <button
            type="button"
            class="dock-pill"
            @pointerenter="warmArchiveTab('experience')"
            @focus="warmArchiveTab('experience')"
            @click="openCategory('experience')"
          >
            <span>叁 · 时光</span>
            <span class="dock-count">{{ profile.experiences.length }}</span>
          </button>

          <button
            type="button"
            class="dock-pill"
            @pointerenter="warmArchiveTab('connect')"
            @focus="warmArchiveTab('connect')"
            @click="openCategory('connect')"
          >
            <span>肆 · 节点与联络</span>
          </button>
        </div>

        <div v-if="showPrompts" class="prompt-tray">
          <p v-if="!promptList.length" class="text-sm">暂未设置快捷提问。</p>
          <button
            v-for="q in promptList"
            :key="q"
            type="button"
            class="prompt-chip"
            @click="askChip(q)"
          >
            {{ q }}
          </button>
        </div>

        <div class="hero-footnote">
          <span class="mono-label">
            轻触右侧绣花锚点探索章节 · 拂动麻布底缘丝穗可触发共鸣
          </span>
        </div>

        <!-- 丝线共鸣彩蛋解锁徽章 -->
        <Transition name="atelier-fade">
          <button
            v-if="silkResonanceUnlocked"
            type="button"
            class="resonance-pill"
            @click="openEaster('silk')"
          >
            <span>✦ 丝线共鸣 · 已解锁双人藏画</span>
            <span aria-hidden="true">↗</span>
          </button>
        </Transition>
      </section>
    </div>

    <ArchiveSheet
      v-if="sheetEverOpened"
      :open="sheetOpen"
      :tab="sheetTab"
      @update:tab="sheetTab = $event"
      @close="sheetOpen = false"
      @open-easter="openEaster('seal')"
    />

    <CoupleEasterModal
      v-if="easterEverOpened"
      :open="easterOpen"
      :source="easterSource"
      @close="easterOpen = false"
    />
  </main>
</template>

<style scoped>
.atelier-hero {
  position: relative;
  flex: 1;
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  background: #060606;
  padding: 16px clamp(12px, 2.5vw, 32px) 32px;
}

.hero-top-bough {
  position: absolute;
  top: -8px;
  left: 0;
  width: min(43.5vw, calc(31.5dvh * 2.3333));
  aspect-ratio: 21 / 9;
  z-index: 6;
  pointer-events: none;
}

.hero-composition {
  position: relative;
  width: 100%;
  max-width: 1520px;
}

.hero-editorial {
  position: absolute;
  left: clamp(8px, 3vw, 48px);
  top: 50%;
  transform: translateY(-50%);
  width: min(44%, 560px);
  max-height: calc(100% - 24px);
  overflow-y: auto;
  z-index: 24;
  display: flex;
  flex-direction: column;
  gap: 16px;
  padding: 6px 2px;
  text-align: left;
  scrollbar-width: none;
}

.hero-editorial::-webkit-scrollbar {
  display: none;
}

.editorial-status {
  display: inline-flex;
  align-items: center;
  gap: 9px;
  padding: 5px 0;
  border-bottom: 1px solid rgba(216, 183, 136, 0.24);
  align-self: flex-start;
}

.couture-title {
  margin: 0;
  font-family: var(--font-serif);
  font-size: clamp(36px, 4.4vw, 70px);
  font-weight: 500;
  line-height: 1.04;
  letter-spacing: 0.05em;
  color: var(--text-main);
}

.couture-subtitle {
  margin: 0;
  font-family: var(--font-serif);
  font-size: clamp(14.5px, 1.35vw, 18.5px);
  line-height: 1.62;
  color: var(--text-sub);
  max-width: 40ch;
}

.hero-footnote {
  padding-top: 4px;
  opacity: 0.82;
}

.resonance-pill {
  align-self: flex-start;
  display: inline-flex;
  align-items: center;
  gap: 9px;
  padding: 9px 16px;
  border-radius: 2px;
  border: 1px solid var(--accent);
  background: linear-gradient(
    135deg,
    rgba(216, 183, 136, 0.2),
    rgba(201, 136, 139, 0.14)
  );
  color: var(--accent-strong);
  font-size: 12px;
  letter-spacing: 0.12em;
  cursor: pointer;
  box-shadow: 0 12px 34px -10px rgba(216, 183, 136, 0.45);
}

.resonance-pill:hover {
  background: linear-gradient(
    135deg,
    rgba(216, 183, 136, 0.3),
    rgba(201, 136, 139, 0.22)
  );
}

@media (max-width: 1024px) {
  .atelier-hero {
    align-items: flex-start;
    padding: 8px 16px 40px;
  }

  .hero-composition {
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 18px;
  }

  .hero-editorial {
    position: relative;
    left: auto;
    top: auto;
    transform: none;
    width: 100%;
    max-width: 680px;
    max-height: none;
    overflow: visible;
    padding: 8px 4px 0;
    gap: 14px;
  }

  .hero-footnote {
    display: none;
  }
}

@media (max-width: 767px) {
  .atelier-hero {
    padding: 0 14px 36px;
  }

  .hero-composition {
    gap: 0;
  }

  .hero-editorial {
    max-width: 520px;
    margin-top: -38%;
  }

  .couture-title {
    font-size: clamp(32px, 9.5vw, 46px);
  }
}
@media (max-width: 767px) and (max-height: 760px) {
  .hero-editorial {
    order: -1;
    margin-top: 12px;
  }
}
</style>
