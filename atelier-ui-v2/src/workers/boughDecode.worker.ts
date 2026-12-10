/**
 * 同源 Web Worker 后台苏绣折枝解码与亮度去黑底：
 * 在独立线程内完成 fetch -> createImageBitmap -> OffscreenCanvas 像素去背 -> ImageBitmap 零拷贝回传，
 * 主线程零长任务阻塞，且打包后为同源 /assets/boughDecode.worker-<hash>.js，100% 符合严格 CSP。
 */
import { extractLuminanceAlpha } from "../boughs";

interface DecodeRequest {
  id: number;
  url: string;
  fallbackUrl: string;
}

interface DecodeSuccess {
  id: number;
  bitmap: ImageBitmap | null;
}

async function fetchBlob(url: string): Promise<Blob> {
  const res = await fetch(url, { credentials: "same-origin" });
  if (!res.ok) throw new Error(`HTTP ${res.status}`);
  return res.blob();
}

self.onmessage = async (event: MessageEvent<DecodeRequest>) => {
  const { id, url, fallbackUrl } = event.data;
  try {
    let blob: Blob;
    try {
      blob = await fetchBlob(url);
    } catch {
      if (!fallbackUrl || fallbackUrl === url) throw new Error("fetch failed");
      blob = await fetchBlob(fallbackUrl);
    }

    const source = await createImageBitmap(blob);
    const w = source.width;
    const h = source.height;
    if (!w || !h) {
      source.close();
      (self as unknown as Worker).postMessage({ id, bitmap: null });
      return;
    }

    const canvas = new OffscreenCanvas(w, h);
    const ctx = canvas.getContext("2d", { willReadFrequently: true });
    if (!ctx) {
      source.close();
      (self as unknown as Worker).postMessage({ id, bitmap: null });
      return;
    }

    ctx.drawImage(source, 0, 0);
    source.close();

    const imgData = ctx.getImageData(0, 0, w, h);
    const d = imgData.data;
    for (let i = 0; i < d.length; i += 4) {
      d[i + 3] = extractLuminanceAlpha(d[i], d[i + 1], d[i + 2]);
    }
    ctx.putImageData(imgData, 0, 0);

    const bitmap = canvas.transferToImageBitmap();
    const payload: DecodeSuccess = { id, bitmap };
    (self as unknown as Worker).postMessage(payload, [bitmap]);
  } catch {
    (self as unknown as Worker).postMessage({ id, bitmap: null });
  }
};
