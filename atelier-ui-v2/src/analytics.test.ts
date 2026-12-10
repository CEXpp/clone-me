import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  pageLabel,
  publicPageKey,
  referrerLabel,
  reportPublicVisit,
  resetAnalyticsState,
} from "./analytics";

beforeEach(() => {
  resetAnalyticsState();
  vi.stubGlobal("document", { referrer: "https://github.com/CEXpp/clone-me" });
});

afterEach(() => vi.unstubAllGlobals());

describe("公开页匿名访问上报", () => {
  it("仅映射公开路由，始终忽略管理员路径与未知路径", () => {
    expect(publicPageKey("/")).toBe("home");
    expect(publicPageKey("/folio/projects")).toBe("projects");
    expect(publicPageKey("/folio/experience")).toBe("experience");
    expect(publicPageKey("/folio/overview")).toBe("overview");
    expect(publicPageKey("/folio/contact")).toBe("contact");
    expect(publicPageKey("/chat")).toBe("chat");
    expect(publicPageKey("/admin/analytics")).toBeNull();
    expect(publicPageKey("/admin/login")).toBeNull();
    expect(publicPageKey("/unknown")).toBeNull();
  });

  it("仅首次落地携带 referrer，后续页内切换不再重复上报来源并附带同源 Cookie", () => {
    const fetchMock = vi
      .fn()
      .mockResolvedValue(new Response(null, { status: 204 }));
    vi.stubGlobal("fetch", fetchMock);

    reportPublicVisit("/", 1000);
    // 1 秒内同页重复触发自动去重
    reportPublicVisit("/", 1500);
    // 后台路径完全不上报
    reportPublicVisit("/admin/analytics", 2000);
    // 站内切到项目页
    reportPublicVisit("/folio/projects", 2500);

    expect(fetchMock).toHaveBeenCalledTimes(2);

    const [firstUrl, firstOptions] = fetchMock.mock.calls[0];
    expect(firstUrl).toBe("/api/public/visit");
    expect(firstOptions.credentials).toBe("same-origin");
    expect(firstOptions.keepalive).toBe(true);
    expect(JSON.parse(firstOptions.body as string)).toEqual({
      page: "home",
      landing: true,
      referrer: "https://github.com/CEXpp/clone-me",
    });

    const [, secondOptions] = fetchMock.mock.calls[1];
    expect(JSON.parse(secondOptions.body as string)).toEqual({
      page: "projects",
      landing: false,
    });
  });

  it("提供清晰的板块和来源中文标签", () => {
    expect(pageLabel("home")).toBe("主页");
    expect(pageLabel("chat")).toBe("对话");
    expect(referrerLabel("direct")).toBe("直接访问");
    expect(referrerLabel("other")).toBe("其他来源");
    expect(referrerLabel("github.com")).toBe("github.com");
  });
});
