<script setup lang="ts">
import {
  computed,
  defineAsyncComponent,
  nextTick,
  onMounted,
  ref,
  watch,
} from "vue";
import { useRoute, useRouter } from "vue-router";
import { FOLIO_CHAPTERS, type FolioSection } from "../botanicalData";
import { FOLIO_SECTION_BOUGH, HIDDEN_BOUGHS, type BoughKind } from "../boughs";
import { useMediaQuery } from "../composables/useMediaQuery";
import { lqipStyle } from "../lqip";
import { prefetchRouteIntent, scheduleAtelierPrefetch } from "../prefetch";
import {
  errorText,
  loadPublicProfile,
  profile,
  profileLoaded,
  safeUrl,
} from "../shared";
import BotanicalSprig from "../components/BotanicalSprig.vue";
import HiddenBoughCanvas from "../components/HiddenBoughCanvas.vue";
import Icon from "../components/Icon.vue";
import VisitorWelcome from "../components/VisitorWelcome.vue";

const CoupleEasterModal = defineAsyncComponent(
  () => import("../components/CoupleEasterModal.vue"),
);

const route = useRoute();
const router = useRouter();
const loading = ref(!profileLoaded.value);
const error = ref("");
const easterOpen = ref(false);
const showRightTree = useMediaQuery("(min-width: 1280px)", true);

const chapterOrder: FolioSection[] = [
  "overview",
  "projects",
  "experience",
  "contact",
];

const section = computed<FolioSection>(() => {
  const raw = String(route.params.section || "projects");
  return raw in FOLIO_CHAPTERS ? (raw as FolioSection) : "projects";
});

const chapter = computed(() => FOLIO_CHAPTERS[section.value]);

const sectionBough = computed<BoughKind>(
  () => FOLIO_SECTION_BOUGH[section.value],
);

// 四卷叠层常驻池：首次只挂载当前卷急切解码，就绪后逐步挂起相邻卷实现 GPU opacity 0ms 瞬切无黑闪
const mountedSections = ref<FolioSection[]>([section.value]);
const activeImgRefs = new Map<FolioSection, HTMLImageElement>();

function setPlateImgRef(sec: FolioSection, el: unknown) {
  if (el instanceof HTMLImageElement) {
    activeImgRefs.set(sec, el);
  } else {
    activeImgRefs.delete(sec);
  }
}

function ensureMounted(sec: FolioSection) {
  if (!mountedSections.value.includes(sec)) {
    mountedSections.value = [...mountedSections.value, sec];
  }
}

function mountRemainingChapters() {
  if (mountedSections.value.length >= chapterOrder.length) return;
  for (const sec of chapterOrder) {
    ensureMounted(sec);
  }
}

const plateLqipStyle = computed(() => lqipStyle(chapter.value.lqipKey));

function onPlateReady(sec: FolioSection) {
  if (sec !== section.value) return;
  const img = activeImgRefs.get(sec);
  const currentUrl = img?.currentSrc || "";
  void scheduleAtelierPrefetch(currentUrl ? [currentUrl] : []).then(() => {
    mountRemainingChapters();
  });
}

function syncPlateComplete(sec: FolioSection) {
  const img = activeImgRefs.get(sec);
  if (img && img.complete && img.naturalWidth > 0) {
    onPlateReady(sec);
  }
}

watch(section, (sec) => {
  ensureMounted(sec);
  void nextTick(() => syncPlateComplete(sec));
});

async function load(force = false) {
  error.value = "";
  if (profileLoaded.value && !force) {
    loading.value = false;
    return;
  }
  loading.value = true;
  try {
    await loadPublicProfile(force);
  } catch (e) {
    error.value = errorText(e);
  } finally {
    loading.value = false;
  }
}

function ask(q: string) {
  void router.push({ path: "/chat", query: { ask: q.slice(0, 2000) } });
}

onMounted(() => {
  void load(false);
  void nextTick(() => syncPlateComplete(section.value));
});
</script>

<template>
  <main class="folio-spread">
    <!-- 宽屏右侧整条竖向通顶垂丝海棠与玉兰高花树（v-if 响应式裁剪，手机端 0 下载） -->
    <div v-if="showRightTree" class="folio-right-tree" aria-hidden="true">
      <HiddenBoughCanvas
        bough="tree-crabapple"
        anchor="right-bottom"
        :rest-alpha="0.13"
      />
    </div>

    <div class="folio-grid">
      <!-- 左侧：粘性 3:4 刺绣章节主图板（同源 LQIP 雪碧图托底 + 四卷常驻叠层 GPU 瞬切） -->
      <aside class="folio-plate-col" aria-label="章节刺绣图版">
        <div class="folio-plate-sticky">
          <figure class="plate-frame">
            <div class="plate-stage">
              <div
                aria-hidden="true"
                class="plate-lqip"
                :style="plateLqipStyle"
              ></div>
              <picture
                v-for="sec in mountedSections"
                :key="sec"
                class="plate-picture"
                :class="{ 'is-active': sec === section }"
                :aria-hidden="sec !== section"
              >
                <source
                  type="image/avif"
                  :srcset="`${FOLIO_CHAPTERS[sec].plateAvif800} 800w, ${FOLIO_CHAPTERS[sec].plateAvif1200} 1200w`"
                  sizes="(max-width: 900px) 92vw, 460px"
                />
                <source
                  type="image/webp"
                  :srcset="`${FOLIO_CHAPTERS[sec].plateWebp800} 800w, ${FOLIO_CHAPTERS[sec].plate} ${FOLIO_CHAPTERS[sec].plateWebpFullWidth}w`"
                  sizes="(max-width: 900px) 92vw, 460px"
                />
                <img
                  :ref="(el) => setPlateImgRef(sec, el)"
                  :src="FOLIO_CHAPTERS[sec].plateWebp800"
                  width="800"
                  height="1067"
                  loading="eager"
                  :fetchpriority="sec === section ? 'high' : undefined"
                  :decoding="sec === section ? 'sync' : 'async'"
                  :alt="FOLIO_CHAPTERS[sec].plateAlt"
                  class="plate-image"
                  @load="onPlateReady(sec)"
                />
              </picture>
            </div>
            <figcaption class="plate-colophon">
              <div class="flex items-center justify-between gap-2">
                <span class="editorial-eyebrow !text-[10.5px]">
                  {{ chapter.plateTitle }}
                </span>
                <BotanicalSprig
                  :kind="chapter.sprig"
                  :size="20"
                  class="text-[var(--accent)]"
                />
              </div>
              <p class="font-serif-display text-sm text-[var(--text-sub)] mt-1">
                {{ chapter.plateCaption }}
              </p>
            </figcaption>
          </figure>

          <!-- 左栏画卷落款下方留白区：按折枝原始宽高比等比渲染并随四卷切换 -->
          <div
            class="folio-left-bough"
            :style="{ aspectRatio: HIDDEN_BOUGHS[sectionBough].aspectRatio }"
            aria-hidden="true"
          >
            <HiddenBoughCanvas :bough="sectionBough" />
          </div>
        </div>
      </aside>

      <!-- 右侧：纯中文植物志章节内容栏 -->
      <section class="folio-content-col">
        <div class="folio-top-bar">
          <div class="flex flex-wrap items-center gap-2">
            <RouterLink
              to="/"
              class="btn-ghost !py-1.5 !px-2.5 text-xs"
              aria-label="返回首页"
            >
              <Icon name="back" :size="14" />
              <span>序章</span>
            </RouterLink>

            <nav class="flex flex-wrap gap-1.5" aria-label="档案分类">
              <RouterLink
                v-for="key in chapterOrder"
                :key="key"
                :to="'/folio/' + key"
                class="dock-pill"
                :class="{ active: section === key }"
                @pointerenter="
                  ensureMounted(key);
                  prefetchRouteIntent('/folio/' + key);
                "
                @focus="
                  ensureMounted(key);
                  prefetchRouteIntent('/folio/' + key);
                "
              >
                <span>{{ FOLIO_CHAPTERS[key].cn }}</span>
              </RouterLink>
            </nav>
          </div>

          <RouterLink
            to="/chat"
            class="btn-primary !py-1.5 !px-4 text-xs"
            @pointerenter="prefetchRouteIntent('/chat')"
            @focus="prefetchRouteIntent('/chat')"
          >
            <span>步入对谈</span>
            <Icon name="arrow" :size="13" />
          </RouterLink>
        </div>

        <header class="chapter-header">
          <div class="flex items-center gap-3">
            <BotanicalSprig
              :kind="chapter.sprig"
              :size="28"
              class="text-[var(--accent)]"
            />
            <div>
              <p class="editorial-eyebrow">
                {{ chapter.volume }} · {{ chapter.cn }}
              </p>
              <h1 class="chapter-title">{{ chapter.cn }}</h1>
            </div>
          </div>
        </header>

        <p v-if="error" role="alert" class="error">
          {{ error }}
          <button type="button" class="underline ml-2" @click="load(true)">
            重试
          </button>
        </p>
        <p v-else-if="loading && !profileLoaded" role="status" class="muted">
          正在展开绣卷…
        </p>

        <!-- 第一卷 · 简介与技艺 -->
        <template v-else-if="section === 'overview'">
          <article class="couture-card space-y-3">
            <div class="flex items-center justify-between gap-2">
              <h2 class="font-serif-display text-2xl text-[var(--text-main)]">
                {{ profile.displayName || "暗曜工坊" }}
              </h2>
              <BotanicalSprig
                kind="poppy"
                :size="22"
                class="text-[var(--accent-rose)] opacity-80"
              />
            </div>
            <p
              v-if="profile.headline"
              class="font-serif-display text-base text-[var(--accent-strong)]"
            >
              {{ profile.headline }}
            </p>
            <p v-if="profile.bio" class="muted prose-text">{{ profile.bio }}</p>
            <p v-else class="muted">个人自述尚未发布。</p>
          </article>

          <div v-if="profile.skills.length" class="space-y-2.5">
            <p class="editorial-eyebrow pt-2">技艺谱系</p>
            <details
              v-for="skill in profile.skills"
              :key="skill.name"
              class="fold-card"
            >
              <summary>
                <div class="flex items-center gap-2.5 min-w-0">
                  <BotanicalSprig
                    kind="poppy"
                    :size="18"
                    class="text-[var(--accent)] opacity-80"
                  />
                  <span class="truncate">{{ skill.name }}</span>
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

        <!-- 第二卷 · 造物与项目 -->
        <template v-else-if="section === 'projects'">
          <div v-if="profile.projects.length" class="space-y-3">
            <details
              v-for="proj in profile.projects"
              :key="proj.id || proj.name"
              class="fold-card"
              open
            >
              <summary>
                <div class="flex items-center gap-2.5 min-w-0">
                  <BotanicalSprig
                    kind="rose"
                    :size="19"
                    class="text-[var(--accent-rose)]"
                  />
                  <h2 class="font-serif-display text-lg font-medium truncate">
                    {{ proj.name }}
                  </h2>
                  <span v-if="proj.role" class="tag">{{ proj.role }}</span>
                </div>
                <span class="fold-chevron">▸</span>
              </summary>
              <div class="fold-body space-y-3.5">
                <p v-if="proj.summary" class="muted prose-text">
                  {{ proj.summary }}
                </p>
                <div v-if="proj.stack.length" class="flex flex-wrap gap-1.5">
                  <span v-for="t in proj.stack" :key="t" class="tag">{{
                    t
                  }}</span>
                </div>
                <div class="flex flex-wrap items-center justify-between gap-3">
                  <div class="flex flex-wrap gap-4 text-xs">
                    <template v-for="link in proj.links" :key="link.url">
                      <a
                        v-if="safeUrl(link.url)"
                        :href="safeUrl(link.url)"
                        target="_blank"
                        rel="noopener noreferrer"
                        class="underline underline-offset-4 text-[var(--accent)] hover:text-[var(--accent-strong)]"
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
                        '请介绍「' +
                          proj.name +
                          '」中你个人负责的部分和技术取舍。',
                      )
                    "
                  >
                    <span>向分身追问 ↗</span>
                  </button>
                </div>
              </div>
            </details>
          </div>
          <p v-else class="empty">暂无公开造物项目</p>
        </template>

        <!-- 第三卷 · 时光与履历 -->
        <template v-else-if="section === 'experience'">
          <div v-if="profile.experiences.length" class="space-y-3">
            <details
              v-for="exp in profile.experiences"
              :key="exp.title + exp.period"
              class="fold-card"
              open
            >
              <summary>
                <div class="flex items-center gap-2.5 min-w-0">
                  <BotanicalSprig
                    kind="delphinium"
                    :size="19"
                    class="text-[var(--accent-violet)]"
                  />
                  <span class="font-serif-display text-lg truncate">{{
                    exp.title
                  }}</span>
                  <span v-if="exp.period" class="tag">{{ exp.period }}</span>
                </div>
                <span class="fold-chevron">▸</span>
              </summary>
              <div class="fold-body space-y-3">
                <p
                  v-if="exp.organization"
                  class="editorial-eyebrow !text-[10.5px]"
                >
                  {{ exp.organization }}
                </p>
                <p v-if="exp.summary" class="muted prose-text">
                  {{ exp.summary }}
                </p>
                <button
                  type="button"
                  class="btn"
                  @click="
                    ask('请介绍你在' + exp.title + '这段经历中负责的工作。')
                  "
                >
                  <span>向分身追问 ↗</span>
                </button>
              </div>
            </details>
          </div>
          <p v-else class="empty">暂无公开时光履历</p>
        </template>

        <!-- 第四卷 · 信笺与联络 -->
        <template v-else>
          <div
            v-if="profile.contacts.length"
            class="couture-card !p-2 space-y-1"
          >
            <template v-for="c in profile.contacts" :key="c.url">
              <a
                v-if="safeUrl(c.url)"
                :href="safeUrl(c.url)"
                target="_blank"
                rel="noopener noreferrer"
                class="contact-row"
              >
                <span class="flex items-center gap-2.5">
                  <BotanicalSprig
                    kind="forgetmenot"
                    :size="18"
                    class="text-[var(--accent)]"
                  />
                  <span>{{ c.label }}</span>
                </span>
                <span class="mono-label">↗</span>
              </a>
            </template>
          </div>
          <p v-else class="empty">暂无公开联系方式</p>

          <VisitorWelcome />

          <div
            v-if="profile.filings.length"
            class="flex flex-wrap gap-4 pt-1 text-xs text-[var(--text-dim)]"
          >
            <template v-for="f in profile.filings" :key="f.label">
              <a
                v-if="safeUrl(f.url)?.startsWith('https://')"
                :href="safeUrl(f.url)"
                target="_blank"
                rel="noopener noreferrer"
                class="underline underline-offset-4 hover:text-[var(--accent)]"
              >
                {{ f.label }} ↗
              </a>
            </template>
          </div>

          <!-- 暗曜黑丝蜡封印章：隐秘开启双人暗绣藏卷 -->
          <div class="wax-seal-row">
            <button
              type="button"
              class="wax-seal-btn"
              @pointerenter="prefetchRouteIntent('easter')"
              @focus="prefetchRouteIntent('easter')"
              @click="easterOpen = true"
            >
              <span class="wax-seal-crest" aria-hidden="true">✦</span>
              <span>✦ 开启双人藏卷</span>
              <span class="mono-label !text-[10px] opacity-80">私藏绣卷</span>
            </button>
          </div>
        </template>

        <footer class="folio-footer">
          <span class="mono-label">数字分身 · 仅依据已核验资料回应</span>
        </footer>
      </section>
    </div>

    <CoupleEasterModal
      v-if="easterOpen"
      :open="easterOpen"
      source="seal"
      @close="easterOpen = false"
    />
  </main>
</template>

<style scoped>
.folio-spread {
  position: relative;
  flex: 1;
  width: 100%;
  background: #060606;
  padding: 24px clamp(14px, 3vw, 44px) 52px;
}

.folio-right-tree {
  position: fixed;
  top: 64px;
  right: -0.6vw;
  bottom: 16px;
  height: calc(100dvh - 80px);
  width: min(23vw, calc((100dvh - 80px) * 0.5625));
  z-index: 1;
  pointer-events: none;
}

.folio-grid {
  position: relative;
  z-index: 2;
  max-width: 1340px;
  margin: 0 auto;
  display: grid;
  grid-template-columns: minmax(300px, 460px) minmax(0, 1fr);
  gap: clamp(24px, 4vw, 56px);
  align-items: start;
}

.folio-left-bough {
  width: 100%;
  max-width: none;
  aspect-ratio: 4 / 3;
  margin-top: 12px;
  pointer-events: none;
}

.folio-plate-sticky {
  position: sticky;
  top: 84px;
}

.plate-frame {
  margin: 0;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.plate-stage {
  position: relative;
  aspect-ratio: 3 / 4;
  width: 100%;
  background: #060606;
  overflow: hidden;
  -webkit-mask-image:
    linear-gradient(
      to right,
      transparent 0%,
      #000 7%,
      #000 93%,
      transparent 100%
    ),
    linear-gradient(
      to bottom,
      transparent 0%,
      #000 5%,
      #000 91%,
      transparent 100%
    );
  -webkit-mask-composite: source-in;
  mask-image:
    linear-gradient(
      to right,
      transparent 0%,
      #000 7%,
      #000 93%,
      transparent 100%
    ),
    linear-gradient(
      to bottom,
      transparent 0%,
      #000 5%,
      #000 91%,
      transparent 100%
    );
  mask-composite: intersect;
}

.plate-lqip {
  position: absolute;
  inset: 0;
  filter: blur(14px);
  transform: scale(1.04);
  z-index: 0;
}

.plate-picture {
  position: absolute;
  inset: 0;
  z-index: 1;
  display: block;
  width: 100%;
  height: 100%;
  opacity: 0;
  pointer-events: none;
  transition: opacity 0.16s ease;
}

.plate-picture.is-active {
  opacity: 1;
  z-index: 2;
  pointer-events: auto;
}

.plate-image {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.plate-colophon {
  padding: 12px 14px;
  border-top: 1px solid rgba(226, 212, 190, 0.16);
  border-bottom: 1px solid rgba(226, 212, 190, 0.1);
}

.folio-content-col {
  display: flex;
  flex-direction: column;
  gap: 20px;
  min-width: 0;
}

.folio-top-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding-bottom: 16px;
  border-bottom: 1px solid var(--border-soft);
}

.chapter-header {
  padding: 4px 0 8px;
}

.chapter-title {
  margin: 4px 0 0;
  font-family: var(--font-serif);
  font-size: clamp(28px, 3vw, 40px);
  font-weight: 500;
  letter-spacing: 0.06em;
  color: var(--text-main);
}

.couture-card {
  padding: 20px 22px;
  background: rgba(13, 12, 11, 0.88);
  border: 1px solid var(--border-hair);
  border-radius: 2px;
}

.contact-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 14px;
  border-radius: 2px;
  font-size: 14px;
  color: var(--text-main);
  text-decoration: none;
}

.contact-row:hover {
  background: var(--bg-hover);
  color: var(--accent-strong);
}

.wax-seal-row {
  padding-top: 10px;
  display: flex;
  justify-content: flex-start;
}

.wax-seal-btn {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  padding: 10px 16px;
  border-radius: 2px;
  border: 1px dashed rgba(216, 183, 136, 0.36);
  background: rgba(216, 183, 136, 0.045);
  color: var(--accent);
  font-size: 12.5px;
  letter-spacing: 0.1em;
  cursor: pointer;
}

.wax-seal-btn:hover {
  border-style: solid;
  border-color: var(--accent);
  background: rgba(216, 183, 136, 0.12);
  color: var(--accent-strong);
}

.wax-seal-crest {
  width: 24px;
  height: 24px;
  border-radius: 9999px;
  border: 1px solid rgba(216, 183, 136, 0.52);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 11px;
  background: rgba(10, 9, 8, 0.85);
}

.folio-footer {
  margin-top: 12px;
  padding-top: 16px;
  border-top: 1px solid var(--border-soft);
  display: flex;
  justify-content: flex-end;
}

@media (max-width: 900px) {
  .folio-grid {
    grid-template-columns: 1fr;
    gap: 24px;
  }

  .folio-plate-sticky {
    position: static;
    max-width: 360px;
    margin: 0 auto;
  }
}
</style>
