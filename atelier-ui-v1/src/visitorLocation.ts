/** 只请求本站的离线粗粒度地区标签。 */
export async function loadVisitorLocation(
  signal: AbortSignal,
): Promise<string> {
  const response = await fetch("/api/public/region", {
    signal,
    credentials: "same-origin",
    cache: "no-store",
    referrerPolicy: "no-referrer",
  });
  if (!response.ok) throw new Error("地区暂不可用");
  const body: unknown = await response.json();
  if (
    body &&
    typeof body === "object" &&
    "region" in body &&
    typeof body.region === "string"
  )
    return body.region.trim() || "未知";
  return "未知";
}
