import { onBeforeUnmount, onMounted, ref } from "vue";

/**
 * 同步读取初始媒体查询状态的响应式 Composable：
 * 避免挂载首帧先以桌面态下载大图、下帧才切回移动态的双倍下载浪费。
 */
export function useMediaQuery(query: string, fallback = true) {
  const read = () => {
    try {
      return typeof window !== "undefined" &&
        typeof window.matchMedia === "function"
        ? window.matchMedia(query).matches
        : fallback;
    } catch {
      return fallback;
    }
  };

  const matches = ref<boolean>(read());
  let mq: MediaQueryList | undefined;

  const onChange = (event: MediaQueryListEvent) => {
    matches.value = event.matches;
  };

  onMounted(() => {
    matches.value = read();
    if (
      typeof window !== "undefined" &&
      typeof window.matchMedia === "function"
    ) {
      mq = window.matchMedia(query);
      mq.addEventListener?.("change", onChange);
    }
  });

  onBeforeUnmount(() => {
    mq?.removeEventListener?.("change", onChange);
  });

  return matches;
}
