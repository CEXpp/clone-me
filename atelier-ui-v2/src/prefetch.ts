/**
 * 严格 CSP 合规的 AVIF 探测、DPR 精准分层预热、有界强引用已解码 LRU 缓存池与导航悬停抢跑引擎：
 * - 严禁 data: URI 或 blob: 图片 URL，使用内存 Uint8Array + createImageBitmap(blob) 探测 AVIF（<1ms，零 CSP 拦截）；
 * - 按与 FolioPage 完全一致的 DPR 规则只预热当前设备会选用的 -800 或 -1200 档位；
 * - 2 并发队列分两级预热（一级核心路由模块+主图+可见折枝；二级彩蛋与抽屉），完成后通知首页微动视频挂载；
 * - 强引用有界 LRU（桌面 12 / 移动或 <=4GB 内存 5）防止已解码位图被浏览器 GC 驱逐。
 */
import { ATELIER_ASSETS } from "./atelierAssets";
import { FOLIO_CHAPTERS, type FolioSection } from "./botanicalData";
import { HIDDEN_BOUGHS } from "./boughs";

interface NavigatorExtended extends Navigator {
  connection?: { saveData?: boolean };
  deviceMemory?: number;
}

// 最小合法 1×1 AVIF 原始字节（绝不转 data: URI，只在内存中交由 createImageBitmap 探测）
const TINY_AVIF_BYTES = new Uint8Array([
  0, 0, 0, 32, 102, 116, 121, 112, 97, 118, 105, 102, 0, 0, 0, 0, 97, 118, 105,
  102, 109, 105, 102, 49, 109, 105, 97, 102, 77, 65, 49, 66, 0, 0, 0, 242, 109,
  101, 116, 97, 0, 0, 0, 0, 0, 0, 0, 40, 104, 100, 108, 114, 0, 0, 0, 0, 0, 0,
  0, 0, 112, 105, 99, 116, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 108, 105, 98, 97,
  118, 105, 102, 0, 0, 0, 0, 14, 112, 105, 116, 109, 0, 0, 0, 0, 0, 1, 0, 0, 0,
  30, 105, 108, 111, 99, 0, 0, 0, 0, 68, 0, 0, 1, 0, 1, 0, 0, 0, 1, 0, 0, 1, 26,
  0, 0, 0, 29, 0, 0, 0, 40, 105, 105, 110, 102, 0, 0, 0, 0, 0, 1, 0, 0, 0, 26,
  105, 110, 102, 101, 2, 0, 0, 0, 0, 1, 0, 0, 97, 118, 48, 49, 67, 111, 108,
  111, 114, 0, 0, 0, 0, 106, 105, 112, 114, 112, 0, 0, 0, 75, 105, 112, 99, 111,
  0, 0, 0, 20, 105, 115, 112, 101, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0,
  16, 112, 105, 120, 105, 0, 0, 0, 0, 3, 8, 8, 8, 0, 0, 0, 12, 97, 118, 49, 67,
  129, 0, 12, 0, 0, 0, 0, 19, 99, 111, 108, 114, 110, 99, 108, 120, 0, 2, 0, 2,
  0, 6, 0, 0, 0, 23, 105, 112, 109, 97, 0, 0, 0, 0, 0, 0, 0, 1, 0, 1, 4, 1, 2,
  131, 4, 0, 0, 0, 37, 109, 100, 97, 116, 18, 0, 10, 8, 24, 0, 54, 136, 16, 3,
  8, 50, 15, 255, 240, 255, 255, 241, 95, 23, 192, 31, 62, 18, 178, 184, 216,
]);

export type FolioTier = "800" | "1200";

export function selectFolioTier(viewportWidth: number, dpr = 1): FolioTier {
  const effectiveWidth = Math.min(viewportWidth * 0.92, 460) * (dpr || 1);
  return effectiveWidth > 800 ? "1200" : "800";
}

export function selectFolioUrl(
  section: FolioSection,
  supportsAvif: boolean,
  viewportWidth: number,
  dpr = 1,
): string {
  const chapter = FOLIO_CHAPTERS[section];
  const tier = selectFolioTier(viewportWidth, dpr);
  if (supportsAvif) {
    return tier === "1200" ? chapter.plateAvif1200 : chapter.plateAvif800;
  }
  return tier === "1200" ? chapter.plate : chapter.plateWebp800;
}

/**
 * 有界强引用 LRU 缓存，防止已解码图片在路由往返间被浏览器 GC 驱逐。
 */
export class DecodedImageLru<T> {
  private readonly store = new Map<string, T>();
  readonly limit: number;

  constructor(limit: number) {
    this.limit = Math.max(1, limit);
  }

  get size(): number {
    return this.store.size;
  }

  has(key: string): boolean {
    return this.store.has(key);
  }

  get(key: string): T | undefined {
    const val = this.store.get(key);
    if (val === undefined) return undefined;
    this.store.delete(key);
    this.store.set(key, val);
    return val;
  }

  set(key: string, value: T) {
    if (this.store.has(key)) {
      this.store.delete(key);
    } else if (this.store.size >= this.limit) {
      const oldest = this.store.keys().next().value;
      if (oldest !== undefined) this.store.delete(oldest);
    }
    this.store.set(key, value);
  }

  keys(): string[] {
    return Array.from(this.store.keys());
  }

  clear() {
    this.store.clear();
  }
}

function defaultCacheLimit(): number {
  if (typeof window === "undefined") return 12;
  const nav = navigator as NavigatorExtended;
  const lowMem = typeof nav.deviceMemory === "number" && nav.deviceMemory <= 4;
  const narrow = window.innerWidth < 768;
  return lowMem || narrow ? 5 : 12;
}

const decodedPool = new DecodedImageLru<HTMLImageElement>(defaultCacheLimit());
const inflightImages = new Map<string, Promise<void>>();
const warmedChunks = new Set<string>();
let avifSupportPromise: Promise<boolean> | null = null;
let coreWavePromise: Promise<void> | null = null;
let heroNavigationAborted = false;

export function isSaveDataEnabled(): boolean {
  try {
    const nav = navigator as NavigatorExtended;
    return nav?.connection?.saveData === true;
  } catch {
    return false;
  }
}

export function markHeroNavigatedAway() {
  heroNavigationAborted = true;
}

export function isHeroNavigatedAway(): boolean {
  return heroNavigationAborted;
}

/**
 * 严格 CSP 合规 AVIF 能力探测：
 * 1. 先检查当前 DOM 是否有已加载成功的 `.avif` `<img>` 同步短路；
 * 2. 否则用内存中 Uint8Array -> Blob + createImageBitmap 探测（零 URL、零 CSP 违规）。
 */
export function detectAvifSupport(): Promise<boolean> {
  if (typeof window === "undefined") {
    return Promise.resolve(false);
  }
  if (typeof document !== "undefined") {
    const imgs = document.getElementsByTagName("img");
    for (let i = 0; i < imgs.length; i++) {
      const src = imgs[i].currentSrc;
      if (src && src.includes(".avif") && imgs[i].naturalWidth > 0) {
        avifSupportPromise = Promise.resolve(true);
        return avifSupportPromise;
      }
    }
  }
  if (!avifSupportPromise) {
    if (
      typeof createImageBitmap !== "function" ||
      typeof Blob === "undefined"
    ) {
      avifSupportPromise = Promise.resolve(false);
    } else {
      const blob = new Blob([TINY_AVIF_BYTES], { type: "image/avif" });
      avifSupportPromise = createImageBitmap(blob)
        .then((bmp) => {
          const ok = bmp.width > 0 && bmp.height > 0;
          bmp.close?.();
          return ok;
        })
        .catch(() => false);
    }
  }
  return avifSupportPromise;
}

export function isImageDecoded(url: string): boolean {
  return decodedPool.has(url);
}

export function prefetchImage(url: string): Promise<void> {
  if (
    !url ||
    typeof window === "undefined" ||
    typeof Image === "undefined" ||
    isSaveDataEnabled()
  ) {
    return Promise.resolve();
  }
  if (decodedPool.get(url)) {
    return Promise.resolve();
  }
  const existing = inflightImages.get(url);
  if (existing) return existing;

  const task = new Promise<void>((resolve) => {
    const img = new Image();
    img.decoding = "async";
    const finalize = () => {
      inflightImages.delete(url);
      resolve();
    };
    img.onload = () => {
      if (typeof img.decode === "function") {
        img
          .decode()
          .then(() => {
            decodedPool.set(url, img);
          })
          .catch(() => {
            decodedPool.set(url, img);
          })
          .finally(finalize);
      } else {
        decodedPool.set(url, img);
        finalize();
      }
    };
    img.onerror = finalize;
    img.src = url;
  });

  inflightImages.set(url, task);
  return task;
}

function warmChunk(key: string, loader: () => Promise<unknown>): Promise<void> {
  if (warmedChunks.has(key)) return Promise.resolve();
  warmedChunks.add(key);
  return loader()
    .then(() => undefined)
    .catch(() => {
      warmedChunks.delete(key);
    });
}

async function runPool(tasks: Array<() => Promise<void>>, concurrency = 2) {
  let cursor = 0;
  const worker = async () => {
    while (cursor < tasks.length) {
      const idx = cursor++;
      await tasks[idx]();
    }
  };
  await Promise.all(
    Array.from({ length: Math.min(concurrency, tasks.length) }, worker),
  );
}

function runAfterPaint(task: () => void) {
  if (typeof window === "undefined") return;
  const trigger = () => {
    const win = window as Window & {
      requestIdleCallback?: (
        cb: () => void,
        opts?: { timeout: number },
      ) => number;
    };
    if (typeof win.requestIdleCallback === "function") {
      win.requestIdleCallback(task, { timeout: 650 });
    } else {
      window.setTimeout(task, 60);
    }
  };
  if (typeof requestAnimationFrame === "function") {
    requestAnimationFrame(() => trigger());
  } else {
    trigger();
  }
}

export function waitForCorePrefetch(): Promise<void> {
  return coreWavePromise ?? Promise.resolve();
}

export function scheduleAtelierPrefetch(
  excludeUrls: string[] = [],
): Promise<void> {
  if (typeof window === "undefined" || isSaveDataEnabled()) {
    return Promise.resolve();
  }
  if (coreWavePromise) return coreWavePromise;

  const excluded = new Set(excludeUrls);
  coreWavePromise = new Promise<void>((resolveCore) => {
    runAfterPaint(() => {
      void detectAvifSupport().then(async (supportsAvif) => {
        const vw = window.innerWidth || 1280;
        const dpr = window.devicePixelRatio || 1;
        const sections: FolioSection[] = [
          "overview",
          "projects",
          "experience",
          "contact",
        ];

        // 一级预热：核心路由异步 chunk + 当前设备 DPR 命中的 4 卷主图 + 对谈主图 + 桌面可见折枝
        const tier1: Array<() => Promise<void>> = [
          () => warmChunk("page:folio", () => import("./pages/FolioPage.vue")),
          () =>
            warmChunk("page:chat", () => import("./pages/DialoguePage.vue")),
        ];

        const chatUrl = supportsAvif
          ? ATELIER_ASSETS.chatAmbienceAvif
          : ATELIER_ASSETS.chatAmbienceWebp;
        if (!excluded.has(chatUrl)) {
          tier1.push(() => prefetchImage(chatUrl));
        }

        for (const sec of sections) {
          const url = selectFolioUrl(sec, supportsAvif, vw, dpr);
          if (!excluded.has(url)) {
            tier1.push(() => prefetchImage(url));
          }
        }

        if (vw >= 900) {
          const canopyUrl = supportsAvif
            ? HIDDEN_BOUGHS["canopy-plum"].avif
            : HIDDEN_BOUGHS["canopy-plum"].webp;
          if (!excluded.has(canopyUrl)) {
            tier1.push(() => prefetchImage(canopyUrl));
          }
        }
        if (vw >= 1024) {
          const treeUrl = supportsAvif
            ? HIDDEN_BOUGHS["tree-wintersweet"].avif
            : HIDDEN_BOUGHS["tree-wintersweet"].webp;
          if (!excluded.has(treeUrl)) {
            tier1.push(() => prefetchImage(treeUrl));
          }
        }

        await runPool(tier1, 2);
        resolveCore();

        // 二级预热：彩蛋藏卷、抽屉与弹窗 chunk（低优先级空闲补齐）
        const tier2: Array<() => Promise<void>> = [
          () =>
            warmChunk(
              "cmp:archive",
              () => import("./components/ArchiveSheet.vue"),
            ),
          () =>
            warmChunk(
              "cmp:easter",
              () => import("./components/CoupleEasterModal.vue"),
            ),
          () =>
            prefetchImage(
              supportsAvif
                ? ATELIER_ASSETS.easterCoupleAvif
                : ATELIER_ASSETS.easterCoupleWebp,
            ),
        ];

        if (vw >= 1280) {
          const rightTree = supportsAvif
            ? HIDDEN_BOUGHS["tree-crabapple"].avif
            : HIDDEN_BOUGHS["tree-crabapple"].webp;
          tier2.push(() => prefetchImage(rightTree));
        }

        await runPool(tier2, 2);
      });
    });
  });

  return coreWavePromise;
}

/**
 * 导航栏 / 花卉热点 / 胶囊悬停与聚焦意图抢跑：提前 100~300ms 预加载对应路由 chunk 与精准 DPR 主图。
 */
export function prefetchRouteIntent(target: string) {
  if (typeof window === "undefined" || isSaveDataEnabled()) return;
  const vw = window.innerWidth || 1280;
  const dpr = window.devicePixelRatio || 1;

  if (target === "/chat") {
    void warmChunk("page:chat", () => import("./pages/DialoguePage.vue"));
    void detectAvifSupport().then((avif) =>
      prefetchImage(
        avif
          ? ATELIER_ASSETS.chatAmbienceAvif
          : ATELIER_ASSETS.chatAmbienceWebp,
      ),
    );
    return;
  }

  if (target.startsWith("/folio/")) {
    const sec = (target.split("/")[2] || "overview") as FolioSection;
    void warmChunk("page:folio", () => import("./pages/FolioPage.vue"));
    void detectAvifSupport().then((avif) => {
      if (sec in FOLIO_CHAPTERS) {
        return prefetchImage(selectFolioUrl(sec, avif, vw, dpr));
      }
    });
    return;
  }

  if (target === "archive") {
    void warmChunk(
      "cmp:archive",
      () => import("./components/ArchiveSheet.vue"),
    );
    return;
  }

  if (target === "easter") {
    void warmChunk(
      "cmp:easter",
      () => import("./components/CoupleEasterModal.vue"),
    );
    void detectAvifSupport().then((avif) =>
      prefetchImage(
        avif
          ? ATELIER_ASSETS.easterCoupleAvif
          : ATELIER_ASSETS.easterCoupleWebp,
      ),
    );
    return;
  }

  if (target.startsWith("/admin")) {
    void warmChunk("page:login", () => import("./pages/LoginPage.vue"));
    void detectAvifSupport().then((avif) =>
      prefetchImage(
        avif ? ATELIER_ASSETS.loginFoyerAvif : ATELIER_ASSETS.loginFoyerWebp,
      ),
    );
  }
}
