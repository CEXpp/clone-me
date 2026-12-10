<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { prefetchRouteIntent } from "./prefetch";
import {
  effectiveMotion,
  loadPublicProfile,
  profile,
  syncDocumentTheme,
  theme,
  toast,
  toggleMotion,
} from "./shared";
import BotanicalMark from "./components/BotanicalMark.vue";
import Icon from "./components/Icon.vue";

const route = useRoute();
const router = useRouter();
const navigating = ref(false);

const isAdminRoute = computed(() => route.path.startsWith("/admin"));

const navItems = [
  { to: "/", cn: "序章", match: (p: string) => p === "/" },
  { to: "/chat", cn: "对谈", match: (p: string) => p === "/chat" },
  {
    to: "/folio/overview",
    cn: "简介",
    match: (p: string) => p === "/folio/overview",
  },
  {
    to: "/folio/projects",
    cn: "造物",
    match: (p: string) => p === "/folio/projects",
  },
  {
    to: "/folio/experience",
    cn: "时光",
    match: (p: string) => p === "/folio/experience",
  },
  {
    to: "/folio/contact",
    cn: "信笺",
    match: (p: string) => p === "/folio/contact",
  },
];

const stopBefore = router.beforeEach(() => {
  navigating.value = true;
});
const stopAfter = router.afterEach(() => {
  navigating.value = false;
});

watch(
  [isAdminRoute, theme],
  ([admin]) => {
    syncDocumentTheme(admin);
  },
  { immediate: true },
);

onMounted(() => {
  void loadPublicProfile().catch(() => {
    /* 访客页面展示重试提示 */
  });
});

onBeforeUnmount(() => {
  stopBefore();
  stopAfter();
});

watch(
  () => profile.value.displayName,
  (name) => {
    document.title = name ? `${name} · 暗曜刺绣植物志` : "暗曜刺绣植物志";
  },
  { immediate: true },
);
</script>

<template>
  <div
    class="atelier-shell"
    :class="{
      'couture-void': !isAdminRoute,
      'motion-off': !effectiveMotion,
    }"
  >
    <header v-if="!isAdminRoute" class="couture-header">
      <div class="couture-header-inner">
        <RouterLink to="/" class="couture-brand" title="返回序章">
          <BotanicalMark :size="20" />
          <span class="couture-brand-text">{{
            profile.displayName || "暗曜工坊"
          }}</span>
        </RouterLink>

        <nav class="couture-nav" aria-label="主导航">
          <RouterLink
            v-for="item in navItems"
            :key="item.to"
            :to="item.to"
            :class="{ 'nav-active': item.match(route.path) }"
            @pointerenter="prefetchRouteIntent(item.to)"
            @focus="prefetchRouteIntent(item.to)"
          >
            <span class="nav-cn">{{ item.cn }}</span>
          </RouterLink>
        </nav>

        <div class="couture-controls">
          <button
            type="button"
            class="btn-ghost"
            :aria-label="effectiveMotion ? '暂停刺绣微动' : '开启刺绣微动'"
            :title="effectiveMotion ? '暂停刺绣微动' : '开启刺绣微动'"
            @click="toggleMotion"
          >
            <Icon :name="effectiveMotion ? 'pause' : 'play'" :size="14" />
          </button>
          <RouterLink
            to="/admin/notes"
            class="btn-couture-outline"
            @pointerenter="prefetchRouteIntent('/admin')"
            @focus="prefetchRouteIntent('/admin')"
          >
            <span>控制台</span>
          </RouterLink>
        </div>
      </div>
    </header>

    <div
      v-if="navigating"
      role="status"
      aria-label="加载中"
      class="fixed top-0 inset-x-0 h-[1.5px] z-50 bg-[var(--accent)]"
    ></div>

    <div class="atelier-route-stage">
      <RouterView v-slot="{ Component }">
        <Transition :name="effectiveMotion ? 'atelier-route' : ''">
          <component
            :is="Component"
            :key="
              route.path.startsWith('/admin')
                ? 'admin'
                : route.path.startsWith('/folio')
                  ? 'folio'
                  : route.path
            "
          />
        </Transition>
      </RouterView>
    </div>

    <div v-if="toast" role="status" class="atelier-toast">{{ toast }}</div>
  </div>
</template>
