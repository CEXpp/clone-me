/**
 * 验证零 data: URI 哈希资产管线、DPR 精准分档、有界 LRU 解码池、公开名片去重缓存与来访节点字段清洗。
 */
import { afterEach, describe, expect, it, vi } from "vitest";
import { ATELIER_ASSETS } from "./atelierAssets";
import { lqipStyle } from "./lqip";
import { DecodedImageLru, selectFolioTier, selectFolioUrl } from "./prefetch";
import { loadPublicProfile, resetProfileCache } from "./shared";
import {
  extractTrustScore,
  formatLocation,
  formatNetwork,
  formatNetworkType,
  parseVisitorNode,
} from "./visitorLocation";

afterEach(() => {
  vi.unstubAllGlobals();
  resetProfileCache();
});

describe("哈希资产与严格 CSP 零 data: URI 合规", () => {
  it("所有导出媒体 URL 均非 data: 或 blob: URI", () => {
    for (const [key, url] of Object.entries(ATELIER_ASSETS)) {
      expect(url, `asset ${key}`).toBeTruthy();
      expect(url.startsWith("data:"), `asset ${key}`).toBe(false);
      expect(url.startsWith("blob:"), `asset ${key}`).toBe(false);
    }
    expect(lqipStyle("heroDesktop").backgroundPosition).toBe("0% 50%");
    expect(lqipStyle("folioOverview").backgroundPosition).toBe("37.5% 50%");
    expect(lqipStyle("loginFoyer").backgroundPosition).toBe("100% 50%");
  });
});

describe("DPR 精准分层选择与有界强引用 LRU 缓存池", () => {
  it("依据真实视口与 DPR 选择 -800 或 -1200 档位", () => {
    expect(selectFolioTier(1280, 1)).toBe("800");
    expect(selectFolioTier(1440, 2)).toBe("1200");
    expect(selectFolioTier(375, 2)).toBe("800");
    expect(selectFolioTier(430, 3)).toBe("1200");

    expect(selectFolioUrl("overview", true, 1280, 1)).toBe(
      ATELIER_ASSETS.folioOverview800Avif,
    );
    expect(selectFolioUrl("overview", true, 1440, 2)).toBe(
      ATELIER_ASSETS.folioOverview1200Avif,
    );
    expect(selectFolioUrl("contact", false, 1440, 2)).toBe(
      ATELIER_ASSETS.folioContactFullWebp,
    );
  });

  it("有界 LRU 在超出上限时淘汰最久未访问项，且访问会刷新热度", () => {
    const lru = new DecodedImageLru<string>(3);
    lru.set("a", "1");
    lru.set("b", "2");
    lru.set("c", "3");
    // 访问 a 使其成为最新
    expect(lru.get("a")).toBe("1");
    // 写入 d 应淘汰最老的 b
    lru.set("d", "4");
    expect(lru.size).toBe(3);
    expect(lru.has("b")).toBe(false);
    expect(lru.keys()).toEqual(["c", "a", "d"]);
  });
});

describe("公开名片并发去重与会话缓存", () => {
  it("并发请求共用一次 fetch，已缓存后不再重复请求，force=true 才刷新", async () => {
    const fetchMock = vi.fn().mockImplementation(
      async () =>
        new Response(JSON.stringify({ displayName: "测试署主", revision: 3 }), {
          status: 200,
          headers: { "Content-Type": "application/json" },
        }),
    );
    vi.stubGlobal("fetch", fetchMock);
    vi.stubGlobal("window", new EventTarget());

    const [p1, p2] = await Promise.all([
      loadPublicProfile(),
      loadPublicProfile(),
    ]);
    expect(p1.displayName).toBe("测试署主");
    expect(p2.revision).toBe(3);
    expect(fetchMock).toHaveBeenCalledTimes(1);

    await loadPublicProfile();
    expect(fetchMock).toHaveBeenCalledTimes(1);

    await loadPublicProfile(true);
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });
});

describe("来访节点 JSON 纯净字段格式化", () => {
  it("准确提取行政区划、ASN 网络名、简洁属性标签与可信度", () => {
    const node = parseVisitorNode("3.133.175.237", {
      country: "United States",
      region: "Ohio",
      city: "Columbus",
      district: "unknown",
      asn: 16509,
      asOrganization: "Amazon.com, Inc.",
      is_datacenter: true,
      trust_score: 81,
    });
    expect(node).toEqual({
      ip: "3.133.175.237",
      place: "United States · Ohio · Columbus",
      network: "AS16509 · Amazon.com, Inc.",
      networkType: "数据中心",
      trustScore: 81,
    });
  });

  it("空值、占位符与异常分值自动隐藏，不伪造文案", () => {
    expect(formatLocation({ country: "N/A", region: "-", city: "上海" })).toBe(
      "上海",
    );
    expect(formatNetwork({ asn: "AS4134", isp: "ChinaNet" })).toBe(
      "AS4134 · ChinaNet",
    );
    expect(formatNetworkType({ isResidential: true })).toBe("家庭宽带");
    expect(formatNetworkType({ is_mobile: true })).toBe("移动网络");
    expect(formatNetworkType({})).toBe("");
    expect(extractTrustScore({ trust_score: 120 })).toBeNull();
    expect(extractTrustScore({ trustScore: "94.2" })).toBe(94);
  });
});
