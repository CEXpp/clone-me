/**
 * 验证 VEIL & BLOOM 暗曜刺绣植物志的花卉锚点坐标、面部安全区、章节图版映射与丝线共鸣物理手势判定。
 */
import { describe, expect, it } from "vitest";
import {
  archiveTabToSection,
  FALLBACK_PROMPTS,
  FOLIO_CHAPTERS,
  HERO_HOTSPOTS,
  SILK_HEM_GEOMETRY,
  SilkResonanceTracker,
} from "./botanicalData";
import { LQIP_KEYS, lqipSpriteUrl, lqipStyle } from "./lqip";
import {
  effectiveMotion,
  motionOverride,
  prefersReducedMotion,
  setMotionPreference,
  syncDocumentTheme,
  theme,
  toggleMotion,
} from "./shared";

describe("花卉交互锚点与面部避让校准", () => {
  it("包含 6 枚唯一锚点且桌面/移动坐标均在画布安全范围内", () => {
    expect(HERO_HOTSPOTS).toHaveLength(6);
    const ids = new Set(HERO_HOTSPOTS.map((h) => h.id));
    expect(ids.size).toBe(6);

    for (const spot of HERO_HOTSPOTS) {
      expect(spot.desktop.x).toBeGreaterThan(40);
      expect(spot.desktop.x).toBeLessThan(99);
      expect(spot.desktop.y).toBeGreaterThan(5);
      expect(spot.desktop.y).toBeLessThan(90);

      expect(spot.mobile.x).toBeGreaterThan(5);
      expect(spot.mobile.x).toBeLessThan(98);
      expect(spot.mobile.y).toBeGreaterThan(10);
      expect(spot.mobile.y).toBeLessThan(60);
    }
  });

  it("所有花卉锚点严格避开肖像面部与双眼核心区域", () => {
    for (const spot of HERO_HOTSPOTS) {
      const inDesktopFace =
        spot.desktop.x >= 54 &&
        spot.desktop.x <= 72 &&
        spot.desktop.y >= 20 &&
        spot.desktop.y <= 65;
      const inMobileFace =
        spot.mobile.x >= 30 &&
        spot.mobile.x <= 60 &&
        spot.mobile.y >= 21 &&
        spot.mobile.y <= 46;
      expect(inDesktopFace).toBe(false);
      expect(inMobileFace).toBe(false);
    }
  });

  it("涵盖全部四卷档案、灵感花语提问与肩畔鎏金彩蛋动作", () => {
    const actions = HERO_HOTSPOTS.map((h) =>
      h.action.type === "archive" ? `archive:${h.action.tab}` : h.action.type,
    );
    expect(actions).toEqual([
      "archive:overview",
      "prompts",
      "archive:projects",
      "archive:experience",
      "archive:connect",
      "easter",
    ]);
    expect(FALLBACK_PROMPTS.length).toBeGreaterThanOrEqual(3);
  });
});

describe("章节画板与流苏几何配置", () => {
  it("四卷章节映射完整且指向响应式 AVIF/WebP 资产，且标题均为纯中文", () => {
    expect(archiveTabToSection("overview")).toBe("overview");
    expect(archiveTabToSection("projects")).toBe("projects");
    expect(archiveTabToSection("experience")).toBe("experience");
    expect(archiveTabToSection("connect")).toBe("contact");

    const forbidden =
      /VEIL|BLOOM|CHAPTER|PLATE|OVERVIEW|PROJECTS|CHRONICLE|EPISTLE|ATELIER|SALON|[A-Z]{2,}/;

    for (const key of [
      "overview",
      "projects",
      "experience",
      "contact",
    ] as const) {
      const ch = FOLIO_CHAPTERS[key];
      expect(ch.plate).toMatch(/folio-.*\.webp$/);
      expect(ch.plateAvif800).toMatch(/folio-.*-800\.avif$/);
      expect(ch.plateAvif1200).toMatch(/folio-.*-1200\.avif$/);
      expect(ch.plateWebp800).toMatch(/folio-.*-800\.webp$/);
      expect(ch.plate.startsWith("data:")).toBe(false);
      expect(ch.plateAvif800.startsWith("data:")).toBe(false);
      expect(lqipStyle(ch.lqipKey).backgroundImage).not.toContain("data:");
      expect(ch.volume).not.toMatch(forbidden);
      expect(ch.cn).not.toMatch(forbidden);
      expect(ch.plateTitle).not.toMatch(forbidden);
      expect(ch.plateCaption).not.toMatch(forbidden);
    }

    for (const spot of HERO_HOTSPOTS) {
      expect(spot.label).not.toMatch(forbidden);
      expect(spot.speciesCn).not.toMatch(forbidden);
      expect(spot.floralNote).not.toMatch(forbidden);
    }
  });

  it("全站 9 幅同源 LQIP 雪碧图映射完整且绝不含 data: URI", () => {
    expect(LQIP_KEYS).toHaveLength(9);
    expect(lqipSpriteUrl).toMatch(/lqip-sprite.*\.webp$/);
    expect(lqipSpriteUrl.startsWith("data:")).toBe(false);

    for (const key of LQIP_KEYS) {
      const style = lqipStyle(key);
      expect(style.backgroundSize).toBe("900% 100%");
      expect(style.backgroundImage).toContain(lqipSpriteUrl);
      expect(style.backgroundImage).not.toContain("data:");
    }
  });

  it("桌面与移动麻布毛边丝穗数量处于 75–95 丝线区间", () => {
    expect(SILK_HEM_GEOMETRY.desktop.strandCount).toBeGreaterThanOrEqual(75);
    expect(SILK_HEM_GEOMETRY.desktop.strandCount).toBeLessThanOrEqual(95);
    expect(SILK_HEM_GEOMETRY.mobile.strandCount).toBeGreaterThanOrEqual(75);
    expect(SILK_HEM_GEOMETRY.mobile.strandCount).toBeLessThanOrEqual(95);
  });
});

describe("丝线共鸣彩蛋追踪器", () => {
  it("1.5 秒内连续拂动 18 根不同丝线触发一次解锁", () => {
    const tracker = new SilkResonanceTracker(18, 1500);
    for (let i = 0; i < 17; i++) {
      expect(tracker.record(i, 1000 + i * 40)).toBe(false);
    }
    expect(tracker.isUnlocked).toBe(false);
    expect(tracker.record(17, 1700)).toBe(true);
    expect(tracker.isUnlocked).toBe(true);
    // 已解锁后不再重复触发
    expect(tracker.record(18, 1740)).toBe(false);
  });

  it("重复拂动同一根丝线或超出 1.5 秒时间窗不会误触发", () => {
    const tracker = new SilkResonanceTracker(18, 1500);
    for (let i = 0; i < 12; i++) {
      expect(tracker.record(i, 100 + i * 20)).toBe(false);
    }
    // 重复同一根丝线不累加数量
    expect(tracker.record(5, 400)).toBe(false);
    expect(tracker.count).toBe(12);

    // 超过 1500ms 后早期丝线过期，仅保留最新批次
    for (let i = 12; i < 22; i++) {
      expect(tracker.record(i, 2000 + i * 20)).toBe(false);
    }
    expect(tracker.isUnlocked).toBe(false);
    expect(tracker.count).toBe(10);

    tracker.reset();
    expect(tracker.count).toBe(0);
  });
});

describe("动效显式切换与访客暗曜主题隔离", () => {
  it("系统偏好减弱动效时默认暂停，用户显式点击切换后以用户选择为准", () => {
    prefersReducedMotion.value = true;
    motionOverride.value = null;
    expect(effectiveMotion.value).toBe(false);

    toggleMotion();
    expect(effectiveMotion.value).toBe(true);

    toggleMotion();
    expect(effectiveMotion.value).toBe(false);

    setMotionPreference(true);
    expect(effectiveMotion.value).toBe(true);

    // 还原测试状态
    prefersReducedMotion.value = false;
    motionOverride.value = null;
  });

  it("后台切换为钛银浅色后，访客路由仍强制同步文档主题为 obsidian", () => {
    const fakeDoc = { documentElement: { dataset: { theme: "obsidian" } } };
    const prevDoc = globalThis.document;
    Object.defineProperty(globalThis, "document", {
      value: fakeDoc,
      configurable: true,
    });
    try {
      theme.value = "titanium";
      syncDocumentTheme(true);
      expect(fakeDoc.documentElement.dataset.theme).toBe("titanium");

      syncDocumentTheme(false);
      expect(fakeDoc.documentElement.dataset.theme).toBe("obsidian");
    } finally {
      Object.defineProperty(globalThis, "document", {
        value: prevDoc,
        configurable: true,
      });
      theme.value = "obsidian";
    }
  });
});
