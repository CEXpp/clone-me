/**
 * 公开页轻量匿名访问上报与展示辅助函数。
 * 仅在公开路由导航完成后静默触发，跳过全部后台路径，附带同源 Cookie 以便服务端自动排除管理员本人。
 */

export type PublicVisitPage =
  "home" | "overview" | "projects" | "experience" | "contact" | "chat";

const PAGE_LABELS: Record<PublicVisitPage, string> = {
  home: "主页",
  overview: "简介",
  projects: "项目",
  experience: "经历",
  contact: "联络",
  chat: "对话",
};

let hasLanded = false;
let lastPage: PublicVisitPage | null = null;
let lastSentAt = 0;

export function publicPageKey(path: string): PublicVisitPage | null {
  if (!path || path.startsWith("/admin")) return null;
  if (path === "/") return "home";
  if (path === "/chat") return "chat";
  const match = /^\/folio\/(overview|projects|experience|contact)$/.exec(path);
  return match ? (match[1] as PublicVisitPage) : null;
}

export function pageLabel(page: string): string {
  return PAGE_LABELS[page as PublicVisitPage] ?? page;
}

export function referrerLabel(host: string): string {
  if (host === "direct") return "直接访问";
  if (host === "other") return "其他来源";
  return host;
}

export function resetAnalyticsState() {
  hasLanded = false;
  lastPage = null;
  lastSentAt = 0;
}

function landingSource() {
  try {
    const source = new URL(document.referrer);
    return ["https:", "http:"].includes(source.protocol)
      ? source.protocol + "//" + source.hostname
      : "";
  } catch {
    return "";
  }
}

export function reportPublicVisit(path: string, now = Date.now()) {
  const page = publicPageKey(path);
  if (!page) return;
  if (lastPage === page && now - lastSentAt < 1000) return;
  lastPage = page;
  lastSentAt = now;
  const landing = !hasLanded;
  hasLanded = true;
  const payload = landing
    ? {
        page,
        landing: true,
        referrer: landingSource(),
      }
    : { page, landing: false };

  if (typeof fetch !== "function") return;
  void fetch("/api/public/visit", {
    method: "POST",
    credentials: "same-origin",
    cache: "no-store",
    keepalive: true,
    referrerPolicy: "no-referrer",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(payload),
  }).catch(() => {
    // 统计上报属于旁路采集，静默失败，绝不干扰访客浏览。
  });
}
