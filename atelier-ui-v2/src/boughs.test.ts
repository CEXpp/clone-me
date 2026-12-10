/**
 * 验证暗曜苏绣隐藏折枝与通顶花树资产映射、锚边等比布局、自适应渐显半径、去背透明提取与粘滞余晖演进。
 */
import { describe, expect, it } from "vitest";
import {
  computeAnchoredRect,
  computeRevealRadius,
  DEFAULT_REST_ALPHA,
  extractLuminanceAlpha,
  FOLIO_SECTION_BOUGH,
  HIDDEN_BOUGHS,
  stepViscousHeat,
  type BoughKind,
} from "./boughs";

describe("苏绣隐藏折枝与专版花树资产配置", () => {
  it("包含 8 组纯中文折枝/花树配置，覆盖 21:9 华盖与 9:16 通顶竖树", () => {
    const kinds: BoughKind[] = [
      "plum",
      "wintersweet",
      "crabapple",
      "magnolia",
      "osmanthus",
      "canopy-plum",
      "tree-wintersweet",
      "tree-crabapple",
    ];
    expect(Object.keys(HIDDEN_BOUGHS).sort()).toEqual([...kinds].sort());

    const forbidden = /[A-Z]{2,}/;
    for (const kind of kinds) {
      const meta = HIDDEN_BOUGHS[kind];
      expect(meta.avif).toMatch(/bough-.*\.avif$/);
      expect(meta.webp).toMatch(/bough-.*\.webp$/);
      expect(meta.avif.startsWith("data:")).toBe(false);
      expect(meta.webp.startsWith("data:")).toBe(false);
      expect(meta.titleCn).not.toMatch(forbidden);
    }

    expect(HIDDEN_BOUGHS["canopy-plum"].aspectRatio).toBe("21 / 9");
    expect(HIDDEN_BOUGHS["canopy-plum"].anchor).toBe("left-top");
    expect(HIDDEN_BOUGHS["tree-wintersweet"].aspectRatio).toBe("9 / 16");
    expect(HIDDEN_BOUGHS["tree-wintersweet"].anchor).toBe("left-bottom");
    expect(HIDDEN_BOUGHS["tree-crabapple"].aspectRatio).toBe("9 / 16");
    expect(HIDDEN_BOUGHS["tree-crabapple"].anchor).toBe("right-bottom");
  });

  it("四卷档案页左栏均采用专属 4:3 四季折枝", () => {
    expect(FOLIO_SECTION_BOUGH).toEqual({
      overview: "wintersweet",
      projects: "crabapple",
      experience: "magnolia",
      contact: "osmanthus",
    });
    for (const kind of Object.values(FOLIO_SECTION_BOUGH)) {
      expect(HIDDEN_BOUGHS[kind].aspectRatio).toBe("4 / 3");
    }
  });
});

describe("大画幅暗纹参数、自适应渐显半径与锚边等比绘制", () => {
  it("静置暗纹底影为 14.5%，渐显半径随画布尺寸在 185–310px 区间自适应", () => {
    expect(DEFAULT_REST_ALPHA).toBe(0.145);
    expect(computeRevealRadius(420, 315)).toBe(185);
    expect(computeRevealRadius(870, 373)).toBe(244);
    expect(computeRevealRadius(552, 982)).toBe(275);
    expect(computeRevealRadius(1400, 600)).toBe(310);
  });

  it("锚边等比缩放严格保持原图宽高比且贴合目标边线", () => {
    const canopy = computeAnchoredRect(875, 420, 1400, 600, "left-top");
    expect(canopy.dx).toBe(0);
    expect(canopy.dy).toBe(0);
    expect(canopy.dw / canopy.dh).toBeCloseTo(1400 / 600, 5);

    const leftTree = computeAnchoredRect(520, 980, 675, 1200, "left-bottom");
    expect(leftTree.dx).toBe(0);
    expect(leftTree.dy + leftTree.dh).toBeCloseTo(980, 5);
    expect(leftTree.dw / leftTree.dh).toBeCloseTo(675 / 1200, 5);

    const rightTree = computeAnchoredRect(520, 980, 675, 1200, "right-bottom");
    expect(rightTree.dx + rightTree.dw).toBeCloseTo(520, 5);
    expect(rightTree.dy + rightTree.dh).toBeCloseTo(980, 5);
    expect(rightTree.dw / rightTree.dh).toBeCloseTo(675 / 1200, 5);
  });
});

describe("离屏亮度去背与粘滞余晖步进", () => {
  it("暗底 #060606 与噪点像素彻底透明，刺绣花瓣与金线保持不透明", () => {
    expect(extractLuminanceAlpha(6, 6, 6)).toBe(0);
    expect(extractLuminanceAlpha(9, 9, 8)).toBe(0);
    expect(extractLuminanceAlpha(12, 11, 10)).toBe(0);
    const edge = extractLuminanceAlpha(26, 20, 18);
    expect(edge).toBeGreaterThan(50);
    expect(edge).toBeLessThan(200);
    expect(extractLuminanceAlpha(186, 48, 42)).toBe(255);
    expect(extractLuminanceAlpha(232, 198, 138)).toBe(255);
  });

  it("升温呈约 0.8s 柔和渐显，降温呈约 2.4s 余晖并最终归零休眠", () => {
    const firstFrame = stepViscousHeat(0, 1, 1 / 60);
    expect(firstFrame).toBeGreaterThan(0.02);
    expect(firstFrame).toBeLessThan(0.08);

    let h = 0;
    for (let i = 0; i < 48; i++) h = stepViscousHeat(h, 1, 1 / 60);
    expect(h).toBeGreaterThan(0.8);
    expect(h).toBeLessThan(0.95);

    // 移开指针后 1.0s 仍留有更悠长余晖，最终彻底归零休眠
    for (let i = 0; i < 60; i++) h = stepViscousHeat(h, 0, 1 / 60);
    expect(h).toBeGreaterThan(0.4);
    expect(h).toBeLessThan(0.62);

    for (let i = 0; i < 800; i++) h = stepViscousHeat(h, 0, 1 / 60);
    expect(h).toBe(0);
  });
});
