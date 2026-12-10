import { ref } from "vue";

export interface VisitorLocation {
  ip: string;
  place: string;
  network: string;
  networkType: string;
  trustScore: number | null;
}

export const visitorLocation = ref<VisitorLocation | null>(null);
let expiresAt = 0;

function cleanText(value: unknown): string {
  if (typeof value !== "string") return "";
  const trimmed = value.trim();
  if (!trimmed) return "";
  if (["unknown", "n/a", "null", "none", "-"].includes(trimmed.toLowerCase())) {
    return "";
  }
  return trimmed;
}

/** 仅使用接口明确返回的行政区划，不猜想未提供的精确位置。 */
export function formatLocation(data: Record<string, unknown>): string {
  const parts = [data.country, data.region, data.city, data.district];
  return [...new Set(parts.map(cleanText).filter(Boolean))].join(" · ");
}

/** 提取 ASN 与运营商/机构名称，如 "AS16509 · Amazon.com, Inc." */
export function formatNetwork(data: Record<string, unknown>): string {
  const rawAsn = data.asn ?? data.as_number ?? data.asNumber;
  let asnLabel = "";
  if (typeof rawAsn === "number" && Number.isFinite(rawAsn) && rawAsn > 0) {
    asnLabel = `AS${Math.trunc(rawAsn)}`;
  } else if (typeof rawAsn === "string") {
    const cleaned = cleanText(rawAsn);
    if (cleaned) {
      asnLabel = /^AS\d+$/i.test(cleaned)
        ? cleaned.toUpperCase()
        : /^\d+$/.test(cleaned)
          ? `AS${cleaned}`
          : cleaned;
    }
  }

  const org =
    cleanText(data.asOrganization) ||
    cleanText(data.as_organization) ||
    cleanText(data.company_name) ||
    cleanText(data.company) ||
    cleanText(data.org) ||
    cleanText(data.isp);

  if (asnLabel && org) {
    return org.toUpperCase().startsWith(asnLabel)
      ? org
      : `${asnLabel} · ${org}`;
  }
  return asnLabel || org;
}

/** 从节点查询 JSON 提取简洁克制的网络属性标签（无冗余修饰词）。 */
export function formatNetworkType(data: Record<string, unknown>): string {
  if (data.is_datacenter === true || data.isDatacenter === true) {
    return "数据中心";
  }
  if (data.is_mobile === true || data.isMobile === true) {
    return "移动网络";
  }
  if (data.is_residential === true || data.isResidential === true) {
    return "家庭宽带";
  }
  return "";
}

export function extractTrustScore(
  data: Record<string, unknown>,
): number | null {
  const raw = data.trust_score ?? data.trustScore;
  if (typeof raw === "number" && Number.isFinite(raw)) {
    const rounded = Math.round(raw);
    return rounded >= 0 && rounded <= 100 ? rounded : null;
  }
  if (typeof raw === "string" && /^\d+(\.\d+)?$/.test(raw.trim())) {
    const rounded = Math.round(Number(raw.trim()));
    return rounded >= 0 && rounded <= 100 ? rounded : null;
  }
  return null;
}

export function parseVisitorNode(
  ip: string,
  geo: Record<string, unknown>,
): VisitorLocation {
  return {
    ip,
    place: formatLocation(geo),
    network: formatNetwork(geo),
    networkType: formatNetworkType(geo),
    trustScore: extractTrustScore(geo),
  };
}

export async function loadVisitorLocation(signal: AbortSignal, force = false) {
  if (!force && visitorLocation.value && Date.now() < expiresAt) return;
  const timedSignal = AbortSignal.any([signal, AbortSignal.timeout(8000)]);
  const options = {
    signal: timedSignal,
    credentials: "omit" as const,
    referrerPolicy: "no-referrer" as const,
  };
  const response = await fetch("https://api.ipify.org?format=json", options);
  if (!response.ok) throw new Error("IP 查询暂不可用");
  const data = (await response.json()) as { ip?: unknown };
  if (typeof data.ip !== "string" || !/^[0-9a-fA-F:.]{3,45}$/.test(data.ip)) {
    throw new Error("IP 响应无效");
  }
  const ip = data.ip;
  visitorLocation.value = {
    ip,
    place: "",
    network: "",
    networkType: "",
    trustScore: null,
  };
  const lookup = await fetch(
    `https://card.net.coffee/api/ip/lookup/${encodeURIComponent(ip)}`,
    options,
  );
  if (!lookup.ok) throw new Error("归属地查询暂不可用");
  const geo: unknown = await lookup.json();
  if (!geo || typeof geo !== "object" || Array.isArray(geo)) {
    throw new Error("定位响应无效");
  }
  const parsed = parseVisitorNode(ip, geo as Record<string, unknown>);
  visitorLocation.value = parsed;
  if (parsed.place || parsed.network) {
    expiresAt = Date.now() + 10 * 60 * 1000;
  }
}
