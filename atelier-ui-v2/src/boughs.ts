/**
 * 暗曜苏绣隐藏折枝与通顶花树资产映射、锚边等比布局及粘滞余晖算法工具：
 * 所有折枝与花树均走 Vite /assets/ 哈希管线，通过一次性亮度去背转换为纯透明通道后局部渐显。
 */
import { ATELIER_ASSETS } from "./atelierAssets";
import type { FolioSection } from "./botanicalData";

export type BoughKind =
  | "plum"
  | "wintersweet"
  | "crabapple"
  | "magnolia"
  | "osmanthus"
  | "canopy-plum"
  | "tree-wintersweet"
  | "tree-crabapple";

export type BoughAnchor =
  | "left-top"
  | "left-center"
  | "left-bottom"
  | "right-center"
  | "right-bottom"
  | "center";

export interface HiddenBoughMeta {
  key: BoughKind;
  titleCn: string;
  avif: string;
  webp: string;
  aspectRatio: string;
  anchor: BoughAnchor;
}

export const DEFAULT_REST_ALPHA = 0.145;

export const HIDDEN_BOUGHS: Record<BoughKind, HiddenBoughMeta> = {
  plum: {
    key: "plum",
    titleCn: "朱砂红梅与绿萼白梅折枝",
    avif: ATELIER_ASSETS.boughPlumAvif,
    webp: ATELIER_ASSETS.boughPlumWebp,
    aspectRatio: "16 / 9",
    anchor: "left-center",
  },
  wintersweet: {
    key: "wintersweet",
    titleCn: "琥珀鹅黄腊梅与暗青墨竹",
    avif: ATELIER_ASSETS.boughWintersweetAvif,
    webp: ATELIER_ASSETS.boughWintersweetWebp,
    aspectRatio: "4 / 3",
    anchor: "left-center",
  },
  crabapple: {
    key: "crabapple",
    titleCn: "胭脂粉白垂丝海棠",
    avif: ATELIER_ASSETS.boughCrabappleAvif,
    webp: ATELIER_ASSETS.boughCrabappleWebp,
    aspectRatio: "4 / 3",
    anchor: "left-center",
  },
  magnolia: {
    key: "magnolia",
    titleCn: "象牙白与暮紫双色玉兰",
    avif: ATELIER_ASSETS.boughMagnoliaAvif,
    webp: ATELIER_ASSETS.boughMagnoliaWebp,
    aspectRatio: "4 / 3",
    anchor: "left-center",
  },
  osmanthus: {
    key: "osmanthus",
    titleCn: "碎金桂花簇与朱红南天竹",
    avif: ATELIER_ASSETS.boughOsmanthusAvif,
    webp: ATELIER_ASSETS.boughOsmanthusWebp,
    aspectRatio: "4 / 3",
    anchor: "left-center",
  },
  "canopy-plum": {
    key: "canopy-plum",
    titleCn: "宋画横幅朱砂红梅与绿萼白梅长枝华盖",
    avif: ATELIER_ASSETS.boughCanopyPlumAvif,
    webp: ATELIER_ASSETS.boughCanopyPlumWebp,
    aspectRatio: "21 / 9",
    anchor: "left-top",
  },
  "tree-wintersweet": {
    key: "tree-wintersweet",
    titleCn: "竖向通顶古铜腊梅寒梅墨竹高花树",
    avif: ATELIER_ASSETS.boughTreeWintersweetAvif,
    webp: ATELIER_ASSETS.boughTreeWintersweetWebp,
    aspectRatio: "9 / 16",
    anchor: "left-bottom",
  },
  "tree-crabapple": {
    key: "tree-crabapple",
    titleCn: "竖向通顶胭脂垂丝海棠与暮紫玉兰高花树",
    avif: ATELIER_ASSETS.boughTreeCrabappleAvif,
    webp: ATELIER_ASSETS.boughTreeCrabappleWebp,
    aspectRatio: "9 / 16",
    anchor: "right-bottom",
  },
};

export const FOLIO_SECTION_BOUGH: Record<FolioSection, BoughKind> = {
  overview: "wintersweet",
  projects: "crabapple",
  experience: "magnolia",
  contact: "osmanthus",
};

/**
 * 将接近 #060606 的暗底噪点一次性转为数学纯透明，完整保留丝线色彩与金线光泽。
 */
export function extractLuminanceAlpha(r: number, g: number, b: number): number {
  const peak = Math.max(r, g, b);
  return Math.min(255, Math.max(0, Math.round((peak - 12) * 7.5)));
}

/**
 * 按画布最大边自适应计算鼠标渐显热区半径（185–310 CSS px），
 * 确保宽幅长梅枝与通顶高花树能连贯舒展地点亮整段花枝。
 */
export function computeRevealRadius(width: number, height: number): number {
  const span = Math.max(0, width, height);
  return Math.min(310, Math.max(185, Math.round(span * 0.28)));
}

/**
 * 严格按图像原始宽高比等比缩放并贴合指定锚边绘制，杜绝拉伸变形与边缘裁切。
 */
export function computeAnchoredRect(
  canvasW: number,
  canvasH: number,
  imgW: number,
  imgH: number,
  anchor: BoughAnchor,
): { dx: number; dy: number; dw: number; dh: number } {
  const scale = Math.min(canvasW / imgW, canvasH / imgH);
  const dw = imgW * scale;
  const dh = imgH * scale;

  let dx = (canvasW - dw) * 0.5;
  if (anchor.startsWith("left-")) dx = 0;
  else if (anchor.startsWith("right-")) dx = canvasW - dw;

  let dy = (canvasH - dh) * 0.5;
  if (anchor.endsWith("-top")) dy = 0;
  else if (anchor.endsWith("-bottom")) dy = canvasH - dh;

  return { dx, dy, dw, dh };
}

/**
 * 粘滞热力场步进：
 * - 升温缓慢舒展（约 0.8s 渐显，绝不突兀闪烁）
 * - 降温保留悠长余晖（约 2.4s 缓缓隐回暗曜织锦底影）
 */
export function stepViscousHeat(
  current: number,
  target: number,
  dtSeconds: number,
): number {
  const dt = Math.min(0.1, Math.max(0, dtSeconds));
  if (target > current) {
    return current + (target - current) * Math.min(1, dt * 2.35);
  }
  const next = current - current * Math.min(1, dt * 0.62);
  return next < 0.001 ? 0 : next;
}
