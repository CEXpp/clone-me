/**
 * 统一静态媒体资产表：
 * 所有 AVIF / WebP / MP4 与 LQIP 雪碧图均走 Vite /assets/ 内容哈希管线，
 * 配合 build.assetsInlineLimit: 0，天然命中 1 年 immutable 强缓存且零 data: URI 违规。
 */
import heroDesktopAvif from "./assets/atelier/hero-desktop.avif";
import heroDesktopWebp from "./assets/atelier/hero-desktop.webp";
import heroMobileAvif from "./assets/atelier/hero-mobile.avif";
import heroMobileWebp from "./assets/atelier/hero-mobile.webp";
import heroBreathingMp4 from "./assets/atelier/hero-breathing.mp4";

import chatAmbienceAvif from "./assets/atelier/chat-ambience.avif";
import chatAmbienceWebp from "./assets/atelier/chat-ambience.webp";

import folioOverview800Avif from "./assets/atelier/folio-overview-800.avif";
import folioOverview1200Avif from "./assets/atelier/folio-overview-1200.avif";
import folioOverview800Webp from "./assets/atelier/folio-overview-800.webp";
import folioOverviewFullWebp from "./assets/atelier/folio-overview.webp";

import folioProjects800Avif from "./assets/atelier/folio-projects-800.avif";
import folioProjects1200Avif from "./assets/atelier/folio-projects-1200.avif";
import folioProjects800Webp from "./assets/atelier/folio-projects-800.webp";
import folioProjectsFullWebp from "./assets/atelier/folio-projects.webp";

import folioExperience800Avif from "./assets/atelier/folio-experience-800.avif";
import folioExperience1200Avif from "./assets/atelier/folio-experience-1200.avif";
import folioExperience800Webp from "./assets/atelier/folio-experience-800.webp";
import folioExperienceFullWebp from "./assets/atelier/folio-experience.webp";

import folioContact800Avif from "./assets/atelier/folio-contact-800.avif";
import folioContact1200Avif from "./assets/atelier/folio-contact-1200.avif";
import folioContact800Webp from "./assets/atelier/folio-contact-800.webp";
import folioContactFullWebp from "./assets/atelier/folio-contact.webp";

import easterCoupleAvif from "./assets/atelier/easter-couple.avif";
import easterCoupleWebp from "./assets/atelier/easter-couple.webp";

import loginFoyerAvif from "./assets/atelier/login-foyer.avif";
import loginFoyerWebp from "./assets/atelier/login-foyer.webp";

import lqipSpriteWebp from "./assets/atelier/lqip-sprite.webp";

import boughPlumAvif from "./assets/atelier/bough-plum.avif";
import boughPlumWebp from "./assets/atelier/bough-plum.webp";
import boughWintersweetAvif from "./assets/atelier/bough-wintersweet.avif";
import boughWintersweetWebp from "./assets/atelier/bough-wintersweet.webp";
import boughCrabappleAvif from "./assets/atelier/bough-crabapple.avif";
import boughCrabappleWebp from "./assets/atelier/bough-crabapple.webp";
import boughMagnoliaAvif from "./assets/atelier/bough-magnolia.avif";
import boughMagnoliaWebp from "./assets/atelier/bough-magnolia.webp";
import boughOsmanthusAvif from "./assets/atelier/bough-osmanthus.avif";
import boughOsmanthusWebp from "./assets/atelier/bough-osmanthus.webp";
import boughCanopyPlumAvif from "./assets/atelier/bough-canopy-plum.avif";
import boughCanopyPlumWebp from "./assets/atelier/bough-canopy-plum.webp";
import boughTreeWintersweetAvif from "./assets/atelier/bough-tree-wintersweet.avif";
import boughTreeWintersweetWebp from "./assets/atelier/bough-tree-wintersweet.webp";
import boughTreeCrabappleAvif from "./assets/atelier/bough-tree-crabapple.avif";
import boughTreeCrabappleWebp from "./assets/atelier/bough-tree-crabapple.webp";

export const ATELIER_ASSETS = {
  heroDesktopAvif,
  heroDesktopWebp,
  heroMobileAvif,
  heroMobileWebp,
  heroBreathingMp4,
  chatAmbienceAvif,
  chatAmbienceWebp,
  folioOverview800Avif,
  folioOverview1200Avif,
  folioOverview800Webp,
  folioOverviewFullWebp,
  folioProjects800Avif,
  folioProjects1200Avif,
  folioProjects800Webp,
  folioProjectsFullWebp,
  folioExperience800Avif,
  folioExperience1200Avif,
  folioExperience800Webp,
  folioExperienceFullWebp,
  folioContact800Avif,
  folioContact1200Avif,
  folioContact800Webp,
  folioContactFullWebp,
  easterCoupleAvif,
  easterCoupleWebp,
  loginFoyerAvif,
  loginFoyerWebp,
  lqipSpriteWebp,
  boughPlumAvif,
  boughPlumWebp,
  boughWintersweetAvif,
  boughWintersweetWebp,
  boughCrabappleAvif,
  boughCrabappleWebp,
  boughMagnoliaAvif,
  boughMagnoliaWebp,
  boughOsmanthusAvif,
  boughOsmanthusWebp,
  boughCanopyPlumAvif,
  boughCanopyPlumWebp,
  boughTreeWintersweetAvif,
  boughTreeWintersweetWebp,
  boughTreeCrabappleAvif,
  boughTreeCrabappleWebp,
} as const;
