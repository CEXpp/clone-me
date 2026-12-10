/**
 * 100% 严格 CSP 零违规的同源 LQIP 雪碧图样式映射：
 * 将全站 9 幅核心绣卷的 32px 柔焦底图拼为单一 1.3 KB 同源 WebP 雪碧图（/assets/lqip-sprite-<hash>.webp），
 * 彻底杜绝任何 data: URI，在首帧解码前 0ms 即时托底。
 */
import { ATELIER_ASSETS } from "./atelierAssets";

export const LQIP_KEYS = [
  "heroDesktop",
  "heroMobile",
  "chatAmbience",
  "folioOverview",
  "folioProjects",
  "folioExperience",
  "folioContact",
  "easterCouple",
  "loginFoyer",
] as const;

export type LqipKey = (typeof LQIP_KEYS)[number];

const LQIP_INDEX: Record<LqipKey, number> = {
  heroDesktop: 0,
  heroMobile: 1,
  chatAmbience: 2,
  folioOverview: 3,
  folioProjects: 4,
  folioExperience: 5,
  folioContact: 6,
  easterCouple: 7,
  loginFoyer: 8,
};

export const lqipSpriteUrl = ATELIER_ASSETS.lqipSpriteWebp;

export function lqipStyle(key: LqipKey): Record<string, string> {
  const index = LQIP_INDEX[key];
  const pct = (index / (LQIP_KEYS.length - 1)) * 100;
  return {
    backgroundColor: "#0a0908",
    backgroundImage: `url("${lqipSpriteUrl}")`,
    backgroundSize: `${LQIP_KEYS.length * 100}% 100%`,
    backgroundRepeat: "no-repeat",
    backgroundPosition: `${pct}% 50%`,
  };
}
