// 开发端口固定为 5175，API 代理到本机后端。
// 生产构建开启 assetsInlineLimit: 0（严禁 data: URI 触发严格 CSP 拦截）并注入外部同源路由感知预加载脚本。
import { createHash } from "node:crypto";
import { defineConfig, type Plugin } from "vite";
import vue from "@vitejs/plugin-vue";

function atelierBootPreloadPlugin(): Plugin {
  return {
    name: "atelier-boot-preload",
    apply: "build",
    enforce: "post",
    generateBundle(_options, bundle) {
      const assets: Record<string, string> = {};
      const mapRules: Array<[string, RegExp]> = [
        ["heroDesktop", /^assets\/hero-desktop-[^/]+\.avif$/],
        ["heroMobile", /^assets\/hero-mobile-[^/]+\.avif$/],
        ["chatAmbience", /^assets\/chat-ambience-[^/]+\.avif$/],
        ["folioOverview800", /^assets\/folio-overview-800-[^/]+\.avif$/],
        ["folioOverview1200", /^assets\/folio-overview-1200-[^/]+\.avif$/],
        ["folioProjects800", /^assets\/folio-projects-800-[^/]+\.avif$/],
        ["folioProjects1200", /^assets\/folio-projects-1200-[^/]+\.avif$/],
        ["folioExperience800", /^assets\/folio-experience-800-[^/]+\.avif$/],
        ["folioExperience1200", /^assets\/folio-experience-1200-[^/]+\.avif$/],
        ["folioContact800", /^assets\/folio-contact-800-[^/]+\.avif$/],
        ["folioContact1200", /^assets\/folio-contact-1200-[^/]+\.avif$/],
        ["loginFoyer", /^assets\/login-foyer-[^/]+\.avif$/],
        ["lqipSprite", /^assets\/lqip-sprite-[^/]+\.webp$/],
      ];

      for (const fileName of Object.keys(bundle)) {
        for (const [key, pattern] of mapRules) {
          if (pattern.test(fileName)) {
            assets[key] = "/" + fileName;
          }
        }
      }

      const source = `(function(){var A=${JSON.stringify(assets)};var h=document.head;if(!h)return;function p(u,t,hi){if(!u)return;var l=document.createElement("link");l.rel="preload";l.as="image";if(t)l.type=t;if(hi)l.setAttribute("fetchpriority","high");l.href=u;h.appendChild(l);}p(A.lqipSprite,"image/webp",false);var r=(location.hash||"").replace(/^#/,"").split("?")[0]||"/";var desk=typeof window.matchMedia==="function"?window.matchMedia("(min-width: 768px)").matches:(window.innerWidth||1280)>=768;var w=window.innerWidth||1280;var d=window.devicePixelRatio||1;var u="";if(r==="/"||r===""){u=desk?A.heroDesktop:A.heroMobile;}else if(r==="/chat"){u=A.chatAmbience;}else if(r==="/admin/login"){u=A.loginFoyer;}else if(r.indexOf("/folio/")===0||r.indexOf("/explore/")===0){var s=r.split("/")[2]||"overview";var hi=Math.min(w*0.92,460)*d>800?"1200":"800";var m={overview:"folioOverview",projects:"folioProjects",experience:"folioExperience",contact:"folioContact"};u=A[(m[s]||"folioOverview")+hi];}p(u,"image/avif",true);})();`;

      const digest = createHash("sha256")
        .update(source)
        .digest("hex")
        .slice(0, 8);
      const bootFile = `assets/boot-preload-${digest}.js`;
      this.emitFile({ type: "asset", fileName: bootFile, source });

      const htmlEntry = bundle["index.html"];
      if (
        htmlEntry &&
        htmlEntry.type === "asset" &&
        typeof htmlEntry.source === "string"
      ) {
        const tag = `<script src="/${bootFile}"></script>`;
        if (/<meta[^>]+name=["']viewport["'][^>]*>/i.test(htmlEntry.source)) {
          htmlEntry.source = htmlEntry.source.replace(
            /(<meta[^>]+name=["']viewport["'][^>]*>)/i,
            `$1\n    ${tag}`,
          );
        } else {
          htmlEntry.source = htmlEntry.source.replace(
            /<head([^>]*)>/i,
            `<head$1>\n    ${tag}`,
          );
        }
      }
    },
  };
}

export default defineConfig({
  plugins: [vue(), atelierBootPreloadPlugin()],
  resolve: { dedupe: ["vue", "vue-router"] },
  server: {
    port: 5175,
    strictPort: true,
    proxy: { "/api": { target: "http://127.0.0.1:8080", changeOrigin: false } },
  },
  build: {
    outDir: "dist",
    emptyOutDir: true,
    assetsInlineLimit: 0,
  },
});
