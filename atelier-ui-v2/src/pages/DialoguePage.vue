<script setup lang="ts">
import { computed, nextTick, onMounted, ref } from "vue";
import { ATELIER_ASSETS } from "../atelierAssets";
import { useMediaQuery } from "../composables/useMediaQuery";
import { lqipStyle } from "../lqip";
import { scheduleAtelierPrefetch } from "../prefetch";
import { date, profile } from "../shared";
import { useVisitorChat } from "../composables/useVisitorChat";
import { api } from "../api";
import type { Message } from "../types";
import BotanicalSprig from "../components/BotanicalSprig.vue";
import Challenge from "../components/Challenge.vue";
import Drawer from "../components/Drawer.vue";
import HiddenBoughCanvas from "../components/HiddenBoughCanvas.vue";
import Icon from "../components/Icon.vue";

const {
  input,
  messages,
  session,
  busy,
  recovering,
  pending,
  error,
  profileError,
  checking,
  clearOpen,
  challengeNeeded,
  challengeKey,
  challengeToken,
  siteKey,
  composer,
  bottom,
  refreshProfile,
  recover,
  send,
  clear,
  chooseQuestion,
  copy,
  keydown,
} = useVisitorChat();

const inspectedMessage = ref<Message | null>(null);
type Excerpt = { claim: string; quote: string };
const excerpts = ref<Record<string, Excerpt[]>>({});
let inspection = 0;
function inspect(message: Message | null) {
  const version = ++inspection;
  inspectedMessage.value = message;
  excerpts.value = {};
  const request = message?.requestId;
  for (const source of message?.sources ?? []) {
    if (!request) {
      excerpts.value[source.id] = [];
      continue;
    }
    void api<Excerpt[]>(
      "/api/public/excerpts/" +
        encodeURIComponent(request) +
        "/" +
        encodeURIComponent(source.id),
    )
      .catch(() => [])
      .then((rows) => {
        if (version === inspection) excerpts.value[source.id] = rows;
      });
  }
}
const promptMenu = ref<HTMLDetailsElement>();
const ambienceImgEl = ref<HTMLImageElement>();
const showLeftTree = useMediaQuery("(min-width: 1024px)", true);

const ambienceLqipStyle = lqipStyle("chatAmbience");

const promptChoices = computed(() => profile.value.quickQuestions);

function onAmbienceLoaded() {
  const current = ambienceImgEl.value?.currentSrc || "";
  void scheduleAtelierPrefetch(current ? [current] : []);
}

function pickPrompt(q: string) {
  if (promptMenu.value) promptMenu.value.open = false;
  void chooseQuestion(q);
}

onMounted(() => {
  void nextTick(() => {
    const el = ambienceImgEl.value;
    if (el && el.complete && el.naturalWidth > 0) {
      onAmbienceLoaded();
    }
  });
});
</script>

<template>
  <main class="salon-page">
    <!-- 右翼午夜鸢尾与玉兰刺绣氛围层（同源 LQIP 雪碧图托底 + AVIF/WebP 同步解码） -->
    <div class="salon-ambience" aria-hidden="true">
      <div class="salon-ambience-lqip" :style="ambienceLqipStyle"></div>
      <picture class="salon-ambience-picture">
        <source type="image/avif" :srcset="ATELIER_ASSETS.chatAmbienceAvif" />
        <img
          ref="ambienceImgEl"
          :src="ATELIER_ASSETS.chatAmbienceWebp"
          width="1440"
          height="810"
          loading="eager"
          fetchpriority="high"
          decoding="sync"
          alt=""
          class="salon-ambience-img"
          @load="onAmbienceLoaded"
        />
      </picture>
      <div class="salon-ambience-veil"></div>
    </div>

    <!-- 左侧整条竖向通顶高花树（v-if 响应式裁剪，手机与平板 0 下载） -->
    <div v-if="showLeftTree" class="salon-left-tree" aria-hidden="true">
      <HiddenBoughCanvas bough="tree-wintersweet" anchor="left-bottom" />
    </div>

    <div class="salon-layout">
      <section class="salon-column glass-panel" aria-label="共享笔记问答">
        <header class="salon-head">
          <div class="flex items-center gap-3 min-w-0">
            <RouterLink
              to="/"
              class="btn-ghost !py-1 !px-2 text-xs"
              aria-label="返回首页"
            >
              <Icon name="back" :size="14" />
              <span>序章</span>
            </RouterLink>
            <span
              class="status-dot"
              :class="{ offline: profile.chatEnabled === false }"
            ></span>
            <div class="min-w-0">
              <p class="editorial-eyebrow !text-[10px] leading-none mb-1">
                共享笔记检索
              </p>
              <div class="flex items-center gap-2">
                <h1 class="font-serif-display text-base font-medium truncate">
                  {{ profile.displayName || "知识库" }} · 笔记问答
                </h1>
                <span
                  v-if="session"
                  class="mono-label hidden sm:inline"
                  :title="'会话保留至 ' + date(session.expiresAt)"
                >
                  · 会话保留 5 天
                </span>
              </div>
            </div>
          </div>

          <div class="flex items-center gap-1.5">
            <details ref="promptMenu" class="relative">
              <summary class="btn !py-1 !px-3 text-xs list-none cursor-pointer">
                ✦ 灵感花语
              </summary>
              <div class="prompt-popover">
                <p class="editorial-eyebrow !text-[10px] px-2.5 pt-1.5 pb-1">
                  花语快捷提问
                </p>
                <p v-if="!promptChoices.length">暂未设置快捷提问。</p>
                <button
                  v-for="q in promptChoices"
                  :key="q"
                  type="button"
                  @click="pickPrompt(q)"
                >
                  {{ q }}
                </button>
              </div>
            </details>

            <button
              v-if="session"
              type="button"
              class="btn !py-1 !px-3 text-xs"
              aria-label="新开问答"
              :disabled="busy"
              @click="clearOpen = true"
            >
              新对话
            </button>
          </div>
        </header>

        <div class="chat-messages" aria-live="polite">
          <div
            v-if="!messages.length && !pending"
            class="my-auto text-center space-y-4 py-12 px-4"
          >
            <div class="flex justify-center text-[var(--accent)] opacity-85">
              <BotanicalSprig kind="anemone" :size="36" />
            </div>
            <p class="editorial-eyebrow">静候提问 · 仅根据共享笔记作答</p>
            <p
              class="font-serif-display text-xl text-[var(--text-main)] max-w-md mx-auto"
            >
              {{
                profile.hasSearchableNotes === false
                  ? "暂无可检索的共享笔记。"
                  : "输入问题查找笔记里的相关段落，查看出处，或继续追问。"
              }}
            </p>
            <div class="flex flex-wrap justify-center gap-2 pt-2">
              <button
                v-for="q in promptChoices.slice(0, 3)"
                :key="q"
                type="button"
                class="prompt-chip"
                @click="pickPrompt(q)"
              >
                {{ q }}
              </button>
            </div>
          </div>

          <article
            v-for="(message, index) in messages"
            :key="index"
            :class="message.role === 'user' ? 'bubble-user' : 'bubble-ai'"
          >
            <div class="prose-text">{{ message.content }}</div>

            <div
              v-if="message.role === 'assistant'"
              class="mt-3 pt-2.5 border-t border-[var(--border-soft)] flex flex-wrap items-center gap-2 text-xs"
            >
              <button
                v-if="message.sources?.length"
                type="button"
                class="tag tag-ok cursor-pointer"
                @click="inspect(message)"
              >
                标本依据 · {{ message.sources.length }}
              </button>
              <span
                v-else-if="message.status && message.status !== 'ANSWERED'"
                class="tag tag-warn"
              >
                {{
                  message.status === "SOURCE_WITHDRAWN"
                    ? "来源已撤回"
                    : message.status === "ANSWER_WITHHELD"
                      ? "回答未通过核验"
                      : "依据不足"
                }}
              </span>

              <button
                type="button"
                class="btn-ghost !py-1 !px-2 text-xs ml-auto"
                @click="copy(message.content)"
              >
                <Icon name="copy" :size="12" />
                <span>复制</span>
              </button>
            </div>
          </article>

          <div v-if="pending" class="space-y-3 flex flex-col">
            <div class="bubble-user prose-text">{{ pending }}</div>
            <p role="status" class="mono-label pl-1 text-[var(--accent)]">
              ✦ 正在检索共享笔记、核验回答…
            </p>
          </div>

          <div ref="bottom"></div>
        </div>

        <footer class="salon-foot safe-bottom">
          <div v-if="profileError" role="alert" class="error">
            {{ profileError }}
            <button
              type="button"
              class="underline ml-2"
              @click="refreshProfile(true)"
            >
              重试
            </button>
          </div>

          <div v-if="error" role="alert" class="error flex flex-wrap gap-2">
            <span>{{ error }}</span>
            <button
              type="button"
              class="underline font-medium"
              :disabled="busy || recovering"
              @click="recover"
            >
              先恢复聊天记录
            </button>
          </div>

          <Challenge
            v-if="challengeNeeded && siteKey"
            :key="challengeKey"
            :site-key="siteKey"
            @token="(value) => (challengeToken = value)"
          />

          <p v-if="profile.chatEnabled === false" class="notice text-xs">
            笔记问答当前已暂停
          </p>

          <form class="salon-composer" @submit.prevent="send">
            <label for="chat-input" class="sr-only">检索共享笔记</label>
            <textarea
              id="chat-input"
              ref="composer"
              v-model="input"
              rows="1"
              maxlength="2000"
              :disabled="checking || busy || profile.chatEnabled === false"
              class="flex-1 bg-transparent resize-none border-0 px-2.5 py-2 text-sm leading-relaxed text-[var(--text-main)] placeholder-[var(--text-dim)] focus:outline-none"
              placeholder="输入问题，回车直接发送…"
              @keydown="keydown"
            ></textarea>
            <button
              type="submit"
              class="btn-primary !py-2 !px-4"
              :disabled="
                busy ||
                checking ||
                profile.chatEnabled === false ||
                !input.trim() ||
                (challengeNeeded && !challengeToken)
              "
            >
              {{ checking ? "恢复中" : busy ? "核验中" : "发送 ↑" }}
            </button>
          </form>
        </footer>
      </section>
    </div>

    <!-- 博物馆植物标本签风格：引用依据抽屉 -->
    <Drawer
      :open="!!inspectedMessage"
      title="馆藏标本依据"
      @close="inspect(null)"
    >
      <template v-if="inspectedMessage">
        <div v-if="inspectedMessage.sources?.length" class="space-y-3">
          <article
            v-for="(s, idx) in inspectedMessage.sources"
            :key="s.id"
            class="herbarium-label"
          >
            <div
              class="flex items-center justify-between gap-2 pb-2 mb-2 border-b border-[var(--border-soft)]"
            >
              <span class="editorial-eyebrow !text-[10.5px]">
                依据 {{ idx + 1 }}
              </span>
              <BotanicalSprig
                kind="delphinium"
                :size="18"
                class="text-[var(--accent)] opacity-75"
              />
            </div>
            <h3 class="font-serif-display text-base text-[var(--text-main)]">
              {{ s.title }}
            </h3>
            <p class="mono-label mt-1.5 break-all">出处 · {{ s.location }}</p>
            <p v-if="!excerpts[s.id]" role="status" class="text-sm mt-3">
              正在读取原文…
            </p>
            <p v-else-if="!excerpts[s.id]?.length" class="text-sm mt-3">
              暂无可用摘录，笔记可能已更新或停止共享。
            </p>
            <div
              v-for="(row, n) in excerpts[s.id]"
              :key="n"
              class="mt-3 text-sm break-words"
            >
              <p>{{ row.claim }}</p>
              <blockquote
                class="mt-2 border-l-2 border-[var(--accent)] pl-3 whitespace-pre-wrap"
              >
                原文 · {{ row.quote }}
              </blockquote>
            </div>
          </article>
        </div>
        <p v-if="inspectedMessage.requestId" class="mono-label break-all pt-2">
          编号：{{ inspectedMessage.requestId }}
        </p>
      </template>
    </Drawer>

    <!-- 清除会话确认 -->
    <Drawer
      :open="clearOpen"
      title="开启新问答？"
      center
      @close="clearOpen = false"
    >
      <p class="muted">将清除当前会话的提问、回答和引用。</p>
      <div class="flex justify-end gap-2 pt-2">
        <button type="button" class="btn" @click="clearOpen = false">
          取消
        </button>
        <button
          type="button"
          class="btn-primary"
          :disabled="busy"
          @click="clear"
        >
          确认清除
        </button>
      </div>
    </Drawer>
  </main>
</template>

<style scoped>
.salon-page {
  position: relative;
  flex: 1;
  width: 100%;
  background: #060606;
  overflow: hidden;
  display: flex;
  flex-direction: column;
}

.salon-ambience {
  position: fixed;
  inset: 0;
  pointer-events: none;
  z-index: 1;
  overflow: hidden;
}

.salon-ambience-lqip {
  position: absolute;
  right: 0;
  top: 52px;
  height: calc(100dvh - 52px);
  width: min(100vw, 1560px);
  filter: blur(16px);
  opacity: 0.55;
}

.salon-ambience-picture {
  display: block;
}

.salon-ambience-img {
  position: absolute;
  right: 0;
  top: 52px;
  height: calc(100dvh - 52px);
  width: min(100vw, 1560px);
  object-fit: cover;
  object-position: right center;
  opacity: 0.72;
  -webkit-mask-image: linear-gradient(
    to right,
    transparent 0%,
    rgba(0, 0, 0, 0.12) 42%,
    rgba(0, 0, 0, 0.85) 74%,
    #000 100%
  );
  mask-image: linear-gradient(
    to right,
    transparent 0%,
    rgba(0, 0, 0, 0.12) 42%,
    rgba(0, 0, 0, 0.85) 74%,
    #000 100%
  );
}

.salon-ambience-veil {
  position: absolute;
  inset: 0;
  background:
    linear-gradient(
      to right,
      #060606 0%,
      rgba(6, 6, 6, 0.94) 44%,
      rgba(6, 6, 6, 0.45) 72%,
      rgba(6, 6, 6, 0.25) 100%
    ),
    linear-gradient(to top, #060606 0%, transparent 18%);
}

.salon-left-tree {
  position: fixed;
  left: -1.2vw;
  top: 58px;
  bottom: 12px;
  height: calc(100dvh - 70px);
  width: min(25vw, calc((100dvh - 70px) * 0.5625));
  z-index: 4;
  pointer-events: none;
}

@media (max-width: 1360px) {
  .salon-left-tree {
    max-width: 24vw;
  }
}

@media (min-width: 1280px) {
  .salon-column {
    margin-left: clamp(56px, 6vw, 128px);
  }
}

.salon-layout {
  position: relative;
  z-index: 10;
  width: 100%;
  max-width: 1380px;
  margin: 0 auto;
  padding: 20px clamp(14px, 3vw, 40px) 28px;
  flex: 1;
  display: flex;
}

.salon-column {
  width: 100%;
  max-width: 760px;
  display: flex;
  flex-direction: column;
  min-height: calc(100dvh - 110px);
  background: rgba(8, 7, 6, 0.84);
  border-color: rgba(226, 212, 190, 0.16);
  overflow: hidden;
}

.salon-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 14px 18px;
  border-bottom: 1px solid var(--border-hair);
  background: linear-gradient(
    to bottom,
    rgba(216, 183, 136, 0.045),
    transparent
  );
}

.salon-foot {
  padding: 14px 16px;
  border-top: 1px solid var(--border-hair);
  background: rgba(6, 6, 6, 0.88);
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.salon-composer {
  display: flex;
  align-items: flex-end;
  gap: 8px;
  padding: 6px;
  border-radius: 2px;
  background: rgba(16, 15, 13, 0.92);
  border: 1px solid var(--border-hair);
}

.salon-composer:focus-within {
  border-color: var(--accent);
  box-shadow: 0 0 0 1px rgba(216, 183, 136, 0.22);
}

.prompt-popover {
  position: absolute;
  right: 0;
  top: calc(100% + 8px);
  width: 280px;
  max-width: 84vw;
  padding: 6px;
  border-radius: 2px;
  background: #0d0c0a;
  border: 1px solid rgba(216, 183, 136, 0.34);
  box-shadow: 0 22px 54px rgba(0, 0, 0, 0.82);
  z-index: 30;
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.prompt-popover button {
  text-align: left;
  padding: 8px 10px;
  border-radius: 2px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--text-sub);
  cursor: pointer;
}

.prompt-popover button:hover {
  background: var(--bg-hover);
  color: var(--accent-strong);
}

.herbarium-label {
  padding: 16px 18px;
  background: #0f0e0c;
  border: 1px solid rgba(216, 183, 136, 0.26);
  box-shadow:
    inset 0 0 0 4px #0f0e0c,
    inset 0 0 0 5px rgba(216, 183, 136, 0.12);
}

@media (max-width: 1023px) {
  .salon-ambience-img,
  .salon-ambience-lqip {
    opacity: 0.28;
  }

  .salon-column {
    max-width: 100%;
  }
}
</style>
