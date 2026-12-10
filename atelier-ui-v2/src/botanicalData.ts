/**
 * 暗曜刺绣植物志数据配置：
 * 校准后的桌面端/移动端花卉交互锚点、丝穗流苏几何参数、四卷纯中文画板（Vite 哈希资产）与丝线共鸣追踪器。
 */
import { ATELIER_ASSETS } from "./atelierAssets";
import type { SprigKind } from "./components/BotanicalSprig.vue";
import type { LqipKey } from "./lqip";

export type FolioSection = "overview" | "projects" | "experience" | "contact";
export type ArchiveTab = "overview" | "projects" | "experience" | "connect";

export interface NormalizedPoint {
  /** 横向归一化百分比 0..100 */
  x: number;
  /** 纵向归一化百分比 0..100 */
  y: number;
}

export interface BotanicalHotspot {
  id:
    | "poppy"
    | "anemone"
    | "rose"
    | "delphinium"
    | "forgetmenot"
    | "shoulder-bud";
  speciesCn: string;
  label: string;
  floralNote: string;
  accent: string;
  sprig: SprigKind;
  desktop: NormalizedPoint;
  mobile: NormalizedPoint;
  tooltipSide: "left" | "right";
  action:
    | { type: "archive"; tab: ArchiveTab; folio: FolioSection }
    | { type: "prompts" }
    | { type: "easter" };
  subtle?: boolean;
}

/**
 * 依据桌面端与移动端刺绣主图实测校准的花卉中心坐标，严格避开面部与双眼区域。
 */
export const HERO_HOTSPOTS: readonly BotanicalHotspot[] = [
  {
    id: "poppy",
    speciesCn: "绯红冰岛虞美人",
    label: "简介与技艺",
    floralNote: "冰岛虞美人 · 纯粹与专注的序章",
    accent: "#d66c5d",
    sprig: "poppy",
    desktop: { x: 48.8, y: 19.8 },
    mobile: { x: 20.5, y: 20.2 },
    tooltipSide: "right",
    action: { type: "archive", tab: "overview", folio: "overview" },
  },
  {
    id: "anemone",
    speciesCn: "月白银莲花与铃兰",
    label: "✦ 灵感花语提问",
    floralNote: "银莲花与铃兰 · 轻声开启一场对谈",
    accent: "#efe7d8",
    sprig: "anemone",
    desktop: { x: 76.5, y: 18.5 },
    mobile: { x: 63.2, y: 19.6 },
    tooltipSide: "left",
    action: { type: "prompts" },
  },
  {
    id: "rose",
    speciesCn: "柔粉大马士革玫瑰",
    label: "造物与项目",
    floralNote: "大马士革玫瑰 · 手工雕琢的造物集",
    accent: "#c9888b",
    sprig: "rose",
    desktop: { x: 87.8, y: 42.5 },
    mobile: { x: 80.5, y: 32.8 },
    tooltipSide: "left",
    action: { type: "archive", tab: "projects", folio: "projects" },
  },
  {
    id: "delphinium",
    speciesCn: "皇家蓝紫飞燕草",
    label: "时光与履历",
    floralNote: "蓝紫飞燕草 · 沿时光生长的轨迹",
    accent: "#988fd6",
    sprig: "delphinium",
    desktop: { x: 88.2, y: 63.5 },
    mobile: { x: 81.2, y: 44.2 },
    tooltipSide: "left",
    action: { type: "archive", tab: "experience", folio: "experience" },
  },
  {
    id: "forgetmenot",
    speciesCn: "天蓝勿忘我",
    label: "信笺与联络",
    floralNote: "勿忘我 · 跨越山海的回响",
    accent: "#88badd",
    sprig: "forgetmenot",
    desktop: { x: 93.2, y: 73.0 },
    mobile: { x: 89.2, y: 48.0 },
    tooltipSide: "left",
    action: { type: "archive", tab: "connect", folio: "contact" },
  },
  {
    id: "shoulder-bud",
    speciesCn: "肩畔鎏金暗绣小花苞",
    label: "✦ 暗绣双人藏画",
    floralNote: "鎏金暗绣花苞 · 轻触开启私密藏卷",
    accent: "#d8b788",
    sprig: "lily",
    desktop: { x: 79.8, y: 78.2 },
    mobile: { x: 69.2, y: 50.8 },
    tooltipSide: "left",
    action: { type: "easter" },
    subtle: true,
  },
];

export const FALLBACK_PROMPTS: readonly string[] = [
  "请介绍一下你最具代表性的项目与核心技术取舍。",
  "回顾过往履历，哪一段经历最深刻地塑造了现在的你？",
  "你的技术栈与日常工作方式有哪些鲜明特点？",
];

export interface FolioChapterMeta {
  key: FolioSection;
  archiveTab: ArchiveTab;
  volume: string;
  numeralCn: string;
  cn: string;
  plate: string;
  plateWebpFullWidth: number;
  plateAvif800: string;
  plateAvif1200: string;
  plateWebp800: string;
  lqipKey: LqipKey;
  plateAlt: string;
  plateTitle: string;
  plateCaption: string;
  sprig: SprigKind;
}

export const FOLIO_CHAPTERS: Record<FolioSection, FolioChapterMeta> = {
  overview: {
    key: "overview",
    archiveTab: "overview",
    volume: "第一卷",
    numeralCn: "壹",
    cn: "简介与技艺",
    plate: ATELIER_ASSETS.folioOverviewFullWebp,
    plateWebpFullWidth: 960,
    plateAvif800: ATELIER_ASSETS.folioOverview800Avif,
    plateAvif1200: ATELIER_ASSETS.folioOverview1200Avif,
    plateWebp800: ATELIER_ASSETS.folioOverview800Webp,
    lqipKey: "folioOverview",
    plateAlt: "暗曜底布上的紫燕刺绣旗袍与怀中花束肖像绣卷",
    plateTitle: "画卷壹 · 紫燕怀芳",
    plateCaption: "针脚藏锋，素麻承光 — 关于署名、自述与技艺谱系。",
    sprig: "poppy",
  },
  projects: {
    key: "projects",
    archiveTab: "projects",
    volume: "第二卷",
    numeralCn: "贰",
    cn: "造物与项目",
    plate: ATELIER_ASSETS.folioProjectsFullWebp,
    plateWebpFullWidth: 900,
    plateAvif800: ATELIER_ASSETS.folioProjects800Avif,
    plateAvif1200: ATELIER_ASSETS.folioProjects1200Avif,
    plateWebp800: ATELIER_ASSETS.folioProjects800Webp,
    lqipKey: "folioProjects",
    plateAlt: "指尖轻触金线玫瑰与白铁线莲的刺绣造物绣卷",
    plateTitle: "画卷贰 · 指尖触花",
    plateCaption: "以工程为经、审美为纬 — 经手雕琢的作品与系统取舍。",
    sprig: "rose",
  },
  experience: {
    key: "experience",
    archiveTab: "experience",
    volume: "第三卷",
    numeralCn: "叁",
    cn: "时光与履历",
    plate: ATELIER_ASSETS.folioExperienceFullWebp,
    plateWebpFullWidth: 960,
    plateAvif800: ATELIER_ASSETS.folioExperience800Avif,
    plateAvif1200: ATELIER_ASSETS.folioExperience1200Avif,
    plateWebp800: ATELIER_ASSETS.folioExperience800Webp,
    lqipKey: "folioExperience",
    plateAlt: "穿行于马蹄莲、绣球与山茶花脉间的时光经纬绣卷",
    plateTitle: "画卷叁 · 时光经纬",
    plateCaption: "每一次远行与停驻，都在织布上留下可追溯的脉络。",
    sprig: "delphinium",
  },
  contact: {
    key: "contact",
    archiveTab: "connect",
    volume: "第四卷",
    numeralCn: "肆",
    cn: "信笺与联络",
    plate: ATELIER_ASSETS.folioContactFullWebp,
    plateWebpFullWidth: 840,
    plateAvif800: ATELIER_ASSETS.folioContact800Avif,
    plateAvif1200: ATELIER_ASSETS.folioContact1200Avif,
    plateWebp800: ATELIER_ASSETS.folioContact800Webp,
    lqipKey: "folioContact",
    plateAlt: "暗曜黑百合、晚香玉与黑丝蜡封印章构成的绣布信笺",
    plateTitle: "画卷肆 · 暗曜信笺",
    plateCaption: "折一枝晚香玉缄封于此 — 公开联络、来访节点与备案。",
    sprig: "forgetmenot",
  },
};

export interface SilkHemSpec {
  startX: number;
  endX: number;
  topY: number;
  maxLengthRatio: number;
  strandCount: number;
}

export const SILK_HEM_GEOMETRY: Record<"desktop" | "mobile", SilkHemSpec> = {
  desktop: {
    startX: 0.476,
    endX: 0.996,
    topY: 0.873,
    maxLengthRatio: 0.122,
    strandCount: 88,
  },
  mobile: {
    startX: 0.01,
    endX: 0.99,
    topY: 0.556,
    maxLengthRatio: 0.145,
    strandCount: 78,
  },
};

/**
 * 丝线共鸣手势追踪器：
 * 1.5 秒滑动窗口内连续拂动 >= 18 根不同丝线时触发彩蛋解锁。
 */
export class SilkResonanceTracker {
  private readonly touched = new Map<number, number>();
  private readonly threshold: number;
  private readonly windowMs: number;
  private unlocked = false;

  constructor(threshold = 18, windowMs = 1500) {
    this.threshold = threshold;
    this.windowMs = windowMs;
  }

  record(strandIndex: number, now: number): boolean {
    if (this.unlocked) return false;
    this.touched.set(strandIndex, now);
    for (const [idx, ts] of this.touched) {
      if (now - ts > this.windowMs) this.touched.delete(idx);
    }
    if (this.touched.size >= this.threshold) {
      this.unlocked = true;
      return true;
    }
    return false;
  }

  get count(): number {
    return this.touched.size;
  }

  get isUnlocked(): boolean {
    return this.unlocked;
  }

  reset() {
    this.touched.clear();
    this.unlocked = false;
  }
}

export function archiveTabToSection(tab: ArchiveTab): FolioSection {
  return tab === "connect" ? "contact" : tab;
}
