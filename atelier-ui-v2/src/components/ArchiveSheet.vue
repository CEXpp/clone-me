<script setup lang="ts">
import { computed } from "vue";
import { useRouter } from "vue-router";
import {
  archiveTabToSection,
  FOLIO_CHAPTERS,
  type ArchiveTab,
} from "../botanicalData";
import { FOLIO_SECTION_BOUGH, HIDDEN_BOUGHS } from "../boughs";
import { lqipStyle } from "../lqip";
import { profile, safeUrl } from "../shared";
import BotanicalSprig from "./BotanicalSprig.vue";
import Drawer from "./Drawer.vue";
import HiddenBoughCanvas from "./HiddenBoughCanvas.vue";
import Icon from "./Icon.vue";
import VisitorWelcome from "./VisitorWelcome.vue";

export type { ArchiveTab };

const props = defineProps<{
  open: boolean;
  tab: ArchiveTab;
}>();
const emit = defineEmits<{
  close: [];
  "update:tab": [tab: ArchiveTab];
  openEaster: [];
}>();

const router = useRouter();
const tabs: { key: ArchiveTab; numeral: string; label: string }[] = [
  { key: "overview", numeral: "壹", label: "简介" },
  { key: "projects", numeral: "贰", label: "项目" },
  { key: "experience", numeral: "叁", label: "经历" },
  { key: "connect", numeral: "肆", label: "节点与联络" },
];

const activeChapter = computed(
  () => FOLIO_CHAPTERS[archiveTabToSection(props.tab)],
);

const sheetBough = computed(
  () => FOLIO_SECTION_BOUGH[archiveTabToSection(props.tab)],
);

const bannerLqipStyle = computed(() => lqipStyle(activeChapter.value.lqipKey));

const title = computed(
  () => `${activeChapter.value.volume} · ${activeChapter.value.cn}`,
);

function ask(question: string) {
  emit("close");
  void router.push({ path: "/chat", query: { ask: question.slice(0, 2000) } });
}

function goFullSpread() {
  const sec = archiveTabToSection(props.tab);
  emit("close");
  void router.push(`/folio/${sec}`);
}

function triggerEaster() {
  emit("close");
  emit("openEaster");
}
</script>

<template>
  <Drawer :open="open" :title="title" wide @close="emit('close')">
    <!-- 章节图版横幅预览（同源 LQIP 雪碧图 + 800w AVIF/WebP 急切加载） -->
    <div class="sheet-banner">
      <div
        aria-hidden="true"
        class="sheet-banner-lqip"
        :style="bannerLqipStyle"
      ></div>
      <picture class="sheet-banner-picture">
        <source type="image/avif" :srcset="activeChapter.plateAvif800" />
        <img
          :src="activeChapter.plateWebp800"
          width="800"
          height="1067"
          loading="eager"
          decoding="async"
          :alt="activeChapter.plateAlt"
          class="sheet-banner-img"
        />
      </picture>
      <div class="sheet-banner-scrim"></div>
      <div class="sheet-banner-meta">
        <div>
          <p class="editorial-eyebrow !text-[10.5px]">
            {{ activeChapter.plateTitle }}
          </p>
          <p class="font-serif-display text-sm text-[var(--text-main)] mt-0.5">
            {{ activeChapter.plateCaption }}
          </p>
        </div>
        <button
          type="button"
          class="btn-couture-outline !text-[10.5px] !py-1 !px-2.5 shrink-0"
          @click="goFullSpread"
        >
          展开全页 ↗
        </button>
      </div>
    </div>

    <nav class="flex flex-wrap gap-1.5" aria-label="档案分类">
      <button
        v-for="item in tabs"
        :key="item.key"
        type="button"
        class="dock-pill"
        :class="{ active: tab === item.key }"
        @click="emit('update:tab', item.key)"
      >
        <span class="mono-label !text-[10px] !text-current opacity-75">
          {{ item.numeral }}
        </span>
        <span>{{ item.label }}</span>
      </button>
    </nav>

    <!-- 项目（可折叠） -->
    <template v-if="tab === 'projects'">
      <div v-if="profile.projects.length" class="space-y-2.5">
        <details
          v-for="proj in profile.projects"
          :key="proj.id || proj.name"
          class="fold-card"
        >
          <summary>
            <div class="flex items-center gap-2.5 min-w-0">
              <BotanicalSprig
                kind="rose"
                :size="17"
                class="text-[var(--accent-rose)]"
              />
              <span class="truncate">{{ proj.name }}</span>
              <span v-if="proj.role" class="tag">{{ proj.role }}</span>
            </div>
            <span class="fold-chevron">▸</span>
          </summary>
          <div class="fold-body space-y-3">
            <p v-if="proj.summary" class="muted prose-text">
              {{ proj.summary }}
            </p>
            <div v-if="proj.stack.length" class="flex flex-wrap gap-1.5">
              <span v-for="t in proj.stack" :key="t" class="tag">{{ t }}</span>
            </div>
            <div class="flex flex-wrap items-center justify-between gap-2 pt-1">
              <div class="flex flex-wrap gap-3 text-xs">
                <template v-for="link in proj.links" :key="link.url">
                  <a
                    v-if="safeUrl(link.url)"
                    :href="safeUrl(link.url)"
                    target="_blank"
                    rel="noopener noreferrer"
                    class="underline underline-offset-4 text-[var(--accent)]"
                  >
                    {{ link.label }} ↗
                  </a>
                </template>
              </div>
              <button
                type="button"
                class="btn"
                @click="
                  ask(
                    '请介绍「' + proj.name + '」中你个人负责的部分和技术取舍。',
                  )
                "
              >
                <span>向分身追问</span>
                <Icon name="arrow" :size="13" />
              </button>
            </div>
          </div>
        </details>
      </div>
      <p v-else class="empty">暂未发布项目</p>
    </template>

    <!-- 经历（可折叠） -->
    <template v-else-if="tab === 'experience'">
      <div v-if="profile.experiences.length" class="space-y-2.5">
        <details
          v-for="exp in profile.experiences"
          :key="exp.title + exp.period"
          class="fold-card"
        >
          <summary>
            <div class="flex items-center gap-2.5 min-w-0">
              <BotanicalSprig
                kind="delphinium"
                :size="17"
                class="text-[var(--accent-violet)]"
              />
              <span class="truncate">{{ exp.title }}</span>
              <span v-if="exp.period" class="tag">{{ exp.period }}</span>
            </div>
            <span class="fold-chevron">▸</span>
          </summary>
          <div class="fold-body space-y-2.5">
            <p v-if="exp.organization" class="mono-label">
              {{ exp.organization }}
            </p>
            <p v-if="exp.summary" class="muted prose-text">
              {{ exp.summary }}
            </p>
            <button
              type="button"
              class="btn"
              @click="ask('请介绍你在' + exp.title + '这段经历中负责的工作。')"
            >
              <span>向分身追问</span>
              <Icon name="arrow" :size="13" />
            </button>
          </div>
        </details>
      </div>
      <p v-else class="empty">暂未发布经历</p>
    </template>

    <!-- 简介与技能 -->
    <template v-else-if="tab === 'overview'">
      <div class="solid-panel p-4 space-y-2">
        <p class="font-serif-display text-lg text-[var(--text-main)]">
          {{ profile.displayName || "暗曜工坊" }}
        </p>
        <p v-if="profile.bio" class="muted prose-text">{{ profile.bio }}</p>
        <p v-else class="muted">个人简介尚未发布。</p>
      </div>

      <div v-if="profile.skills.length" class="space-y-2">
        <details
          v-for="skill in profile.skills"
          :key="skill.name"
          class="fold-card"
        >
          <summary>
            <div class="flex items-center gap-2">
              <BotanicalSprig
                kind="poppy"
                :size="16"
                class="text-[var(--accent)]"
              />
              <span>{{ skill.name }}</span>
              <span v-if="skill.level" class="tag">{{ skill.level }}</span>
            </div>
            <span class="fold-chevron">▸</span>
          </summary>
          <div v-if="skill.summary" class="fold-body muted prose-text">
            {{ skill.summary }}
          </div>
        </details>
      </div>
    </template>

    <!-- 联络与访客节点 -->
    <template v-else>
      <div v-if="profile.contacts.length" class="solid-panel p-2.5 space-y-1">
        <template v-for="c in profile.contacts" :key="c.url">
          <a
            v-if="safeUrl(c.url)"
            :href="safeUrl(c.url)"
            target="_blank"
            rel="noopener noreferrer"
            class="flex items-center justify-between px-3 py-2.5 rounded-sm hover:bg-[var(--bg-hover)] text-sm text-[var(--text-main)] no-underline"
          >
            <span class="flex items-center gap-2">
              <BotanicalSprig
                kind="forgetmenot"
                :size="16"
                class="text-[var(--accent)]"
              />
              <span>{{ c.label }}</span>
            </span>
            <span class="mono-label">↗</span>
          </a>
        </template>
      </div>
      <p v-else class="empty">暂未公开联系方式</p>

      <VisitorWelcome />

      <div
        v-if="profile.filings.length"
        class="flex flex-wrap gap-3 pt-1 text-xs text-[var(--text-dim)]"
      >
        <template v-for="f in profile.filings" :key="f.label">
          <a
            v-if="safeUrl(f.url)?.startsWith('https://')"
            :href="safeUrl(f.url)"
            target="_blank"
            rel="noopener noreferrer"
            class="underline underline-offset-4"
          >
            {{ f.label }} ↗
          </a>
        </template>
      </div>

      <div class="pt-1">
        <button
          type="button"
          class="btn-couture-outline !tracking-[0.14em]"
          @click="triggerEaster"
        >
          ✦ 开启双人藏卷
        </button>
      </div>
    </template>

    <!-- 抽屉底部暗角隐藏折枝（按原图宽高比贴右边缘等比渲染） -->
    <div
      class="sheet-bottom-bough"
      :style="{ aspectRatio: HIDDEN_BOUGHS[sheetBough].aspectRatio }"
      aria-hidden="true"
    >
      <HiddenBoughCanvas :bough="sheetBough" flip-x :rest-alpha="0.13" />
    </div>
  </Drawer>
</template>

<style scoped>
.sheet-banner {
  position: relative;
  height: 124px;
  border: 1px solid var(--border-hair);
  background: #060606;
  overflow: hidden;
  display: flex;
  align-items: flex-end;
  padding: 12px 14px;
}

.sheet-banner-lqip {
  position: absolute;
  inset: 0;
  filter: blur(12px);
  transform: scale(1.06);
  opacity: 0.45;
}

.sheet-banner-picture {
  position: absolute;
  inset: 0;
  display: block;
}

.sheet-banner-img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  object-position: center 28%;
  opacity: 0.48;
  display: block;
}

.sheet-banner-scrim {
  position: absolute;
  inset: 0;
  background: linear-gradient(
    to top,
    rgba(6, 6, 6, 0.94) 10%,
    rgba(6, 6, 6, 0.35) 100%
  );
}

.sheet-banner-meta {
  position: relative;
  z-index: 2;
  width: 100%;
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 12px;
}

.sheet-bottom-bough {
  width: min(100%, 280px);
  aspect-ratio: 4 / 3;
  margin-left: auto;
  margin-top: auto;
  padding-top: 8px;
  pointer-events: none;
}
</style>
