<script setup lang="ts">
import { nextTick, onMounted, ref } from "vue";
import { useRouter } from "vue-router";
import { api, refreshCsrf, resetCsrf } from "../api";
import { ATELIER_ASSETS } from "../atelierAssets";
import { useMediaQuery } from "../composables/useMediaQuery";
import { debugFlow } from "../debug";
import { lqipStyle } from "../lqip";
import { useAction } from "../shared";
import BotanicalMark from "../components/BotanicalMark.vue";
import HiddenBoughCanvas from "../components/HiddenBoughCanvas.vue";

const router = useRouter();
const { busy, error, run } = useAction();
const username = ref(""),
  password = ref(""),
  code = ref(""),
  recovery = ref(false);

const bgImgEl = ref<HTMLImageElement>();
const loginBgFailed = ref(false);
const showLeftTree = useMediaQuery("(min-width: 1024px)", true);

const foyerLqipStyle = lqipStyle("loginFoyer");

onMounted(() => {
  void nextTick(() => {
    const el = bgImgEl.value;
    if (el && el.complete && el.naturalWidth === 0) {
      loginBgFailed.value = true;
    }
  });
});

async function login() {
  debugFlow("ADMIN", "提交管理员登录");
  await run(async () => {
    await api("/api/auth/login", "POST", {
      username: username.value,
      password: password.value,
      code: code.value.trim(),
    });
    password.value = "";
    code.value = "";
    resetCsrf();
    await refreshCsrf();
    await router.replace("/admin/notes");
  });
}
</script>

<template>
  <main class="login-foyer couture-void">
    <div class="foyer-backdrop" aria-hidden="true">
      <div class="foyer-lqip" :style="foyerLqipStyle"></div>
      <picture v-if="!loginBgFailed" class="foyer-picture">
        <source type="image/avif" :srcset="ATELIER_ASSETS.loginFoyerAvif" />
        <img
          ref="bgImgEl"
          :src="ATELIER_ASSETS.loginFoyerWebp"
          width="1600"
          height="900"
          loading="eager"
          fetchpriority="high"
          decoding="sync"
          alt=""
          class="foyer-bg-img"
          @error="loginBgFailed = true"
        />
      </picture>
      <div class="foyer-linen-fallback"></div>
    </div>

    <!-- 登录门厅左翼通顶竖向高花树（v-if 响应式裁剪） -->
    <div v-if="showLeftTree" class="foyer-left-tree" aria-hidden="true">
      <HiddenBoughCanvas bough="tree-wintersweet" anchor="left-bottom" />
    </div>

    <form class="foyer-card" @submit.prevent="login">
      <div class="foyer-head">
        <BotanicalMark :size="26" />
        <div>
          <p class="editorial-eyebrow !text-[10.5px]">暗曜门厅 · 控制台登录</p>
          <h1 class="font-serif-display text-2xl font-medium mt-0.5">
            控制台登录
          </h1>
        </div>
      </div>

      <p v-if="error" role="alert" class="error">{{ error }}</p>

      <label class="block">
        <span class="field-label">用户名</span>
        <input
          v-model="username"
          class="field"
          autocomplete="username"
          required
          maxlength="40"
          autofocus
        />
      </label>

      <label class="block">
        <span class="field-label">密码</span>
        <input
          v-model="password"
          class="field"
          type="password"
          autocomplete="current-password"
          required
        />
      </label>

      <label class="block">
        <span class="field-label">{{
          recovery ? "一次性恢复码" : "动态验证码"
        }}</span>
        <input
          v-model="code"
          class="field font-mono"
          :inputmode="recovery ? 'text' : 'numeric'"
          :pattern="recovery ? undefined : '[0-9]{6}'"
          :maxlength="recovery ? 80 : 6"
          autocomplete="one-time-code"
          required
          :placeholder="recovery ? '输入离线恢复码' : '6 位动态验证码'"
        />
      </label>

      <div class="flex items-center justify-between gap-2">
        <button
          type="button"
          class="btn-ghost px-0 text-xs"
          @click="
            recovery = !recovery;
            code = '';
          "
        >
          {{ recovery ? "使用动态验证码" : "改用一次性恢复码" }}
        </button>

        <RouterLink to="/" class="btn-ghost px-0 text-xs">
          返回序章 ↗
        </RouterLink>
      </div>

      <button type="submit" class="btn-primary w-full" :disabled="busy">
        {{ busy ? "验证中…" : "登录管理台 →" }}
      </button>
    </form>
  </main>
</template>

<style scoped>
.login-foyer {
  position: relative;
  min-height: 100dvh;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 40px 16px;
  background: #060606;
  overflow: hidden;
}

.foyer-backdrop {
  position: absolute;
  inset: 0;
  pointer-events: none;
}

.foyer-lqip {
  position: absolute;
  inset: 0;
  filter: blur(16px);
  transform: scale(1.04);
  opacity: 0.4;
}

.foyer-picture {
  position: absolute;
  inset: 0;
  display: block;
}

.foyer-bg-img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  opacity: 0.44;
  display: block;
}

.foyer-linen-fallback {
  position: absolute;
  inset: 0;
  background:
    radial-gradient(
      circle at 50% 38%,
      rgba(216, 183, 136, 0.11) 0%,
      rgba(6, 6, 6, 0.78) 56%,
      #060606 100%
    ),
    repeating-linear-gradient(
      0deg,
      rgba(226, 212, 190, 0.024) 0px,
      rgba(226, 212, 190, 0.024) 1px,
      transparent 1px,
      transparent 6px
    ),
    repeating-linear-gradient(
      90deg,
      rgba(226, 212, 190, 0.02) 0px,
      rgba(226, 212, 190, 0.02) 1px,
      transparent 1px,
      transparent 6px
    );
}

.foyer-left-tree {
  position: fixed;
  top: 24px;
  bottom: 24px;
  left: -1vw;
  height: calc(100dvh - 48px);
  width: min(28vw, calc((100dvh - 48px) * 0.5625));
  z-index: 2;
  pointer-events: none;
}

.foyer-card {
  position: relative;
  z-index: 10;
  width: 100%;
  max-width: 400px;
  padding: 30px 28px;
  background: rgba(11, 10, 9, 0.88);
  backdrop-filter: blur(22px);
  -webkit-backdrop-filter: blur(22px);
  border: 1px solid rgba(216, 183, 136, 0.28);
  box-shadow:
    0 32px 90px rgba(0, 0, 0, 0.85),
    inset 0 0 0 5px rgba(11, 10, 9, 0.9),
    inset 0 0 0 6px rgba(216, 183, 136, 0.1);
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.foyer-head {
  display: flex;
  align-items: center;
  gap: 12px;
  padding-bottom: 14px;
  border-bottom: 1px solid rgba(226, 212, 190, 0.15);
}
</style>
