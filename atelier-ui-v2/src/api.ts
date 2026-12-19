/**
 * 统一的同源 API 请求层，负责防伪令牌缓存与按需刷新、错误码转换、登录过期事件及受保护下载。
 * 写请求永不自动重试：网络断开时后端可能已经执行或计费，重发可能造成重复扣费或覆盖修改。
 */
import { debugFlow, debugPath } from "./debug";

export class ApiError extends Error {
  constructor(
    public status: number,
    public code: string,
    message: string,
    public requestId = "",
  ) {
    super(message);
  }
}

let csrf: { token: string; headerName: string } | undefined;
let csrfPending: Promise<void> | undefined;
let fetchSequence = 0;

async function timedFetch(
  path: string,
  options: RequestInit,
  timeout = 90_000,
) {
  const localId = ++fetchSequence;
  const started = performance.now();
  const method = options.method || "GET";
  debugFlow("HTTP", "开始请求", {
    localId,
    method,
    path: debugPath(path),
    timeoutMs: timeout,
  });
  const controller = new AbortController();
  const timer = setTimeout(() => {
    debugFlow("HTTP", "等待超时，中止浏览器等待；后端可能仍在处理", {
      localId,
    });
    controller.abort();
  }, timeout);
  try {
    const response = await fetch(path, {
      ...options,
      signal: options.signal
        ? AbortSignal.any([controller.signal, options.signal])
        : controller.signal,
    });
    debugFlow("HTTP", "收到响应头", {
      localId,
      status: response.status,
      requestId: response.headers.get("X-Request-Id") || "",
      durationMs: Math.round(performance.now() - started),
    });
    return response;
  } catch (error) {
    debugFlow("HTTP", "请求未取得响应，请检查网络或超时", {
      localId,
      durationMs: Math.round(performance.now() - started),
    });
    throw error;
  } finally {
    clearTimeout(timer);
  }
}

export function resetCsrf() {
  csrf = undefined;
}

/** 每次写操作前获取当前 CSRF 令牌（并发写入共享同一请求），防止 Cookie 轮换或清除后沿用旧令牌。 */
export async function refreshCsrf() {
  if (csrfPending) {
    debugFlow("CSRF", "已有令牌请求进行中，共用它的 Promise");
    return csrfPending;
  }
  debugFlow("CSRF", "获取写操作所需的防伪令牌");
  csrfPending = (async () => {
    const res = await timedFetch(
      "/api/auth/csrf",
      {
        credentials: "same-origin",
        cache: "no-store",
      },
      10_000,
    );
    if (!res.ok)
      throw new ApiError(
        res.status,
        "CSRF_UNAVAILABLE",
        "无法建立安全连接，请稍后重试",
      );
    const value: unknown = await res.json();
    if (
      !value ||
      typeof value !== "object" ||
      !("token" in value) ||
      !("headerName" in value) ||
      typeof value.token !== "string" ||
      !value.token ||
      value.token.length > 1000 ||
      typeof value.headerName !== "string" ||
      !/^[A-Za-z0-9-]{1,100}$/.test(value.headerName)
    ) {
      throw new ApiError(
        503,
        "CSRF_UNAVAILABLE",
        "安全令牌无效，请刷新页面后重试",
      );
    }
    csrf = { token: value.token, headerName: value.headerName };
    debugFlow("CSRF", "防伪令牌校验通过");
  })().finally(() => {
    csrfPending = undefined;
  });
  return csrfPending;
}

export async function api<T = unknown>(
  path: string,
  method = "GET",
  body?: unknown,
  signal?: AbortSignal,
): Promise<T> {
  const headers = new Headers();
  const write = !["GET", "HEAD"].includes(method);
  if (write) {
    await refreshCsrf();
    headers.set(csrf!.headerName, csrf!.token);
  }
  const multipart = body instanceof FormData;
  if (body !== undefined && !multipart) {
    headers.set("Content-Type", "application/json");
  }
  let response: Response;
  try {
    response = await timedFetch(path, {
      signal,
      method,
      headers,
      credentials: "same-origin",
      cache: "no-store",
      body:
        body === undefined
          ? undefined
          : multipart
            ? (body as FormData)
            : JSON.stringify(body),
    });
  } catch {
    throw new ApiError(
      0,
      "NETWORK_ERROR",
      "网络连接中断。操作可能已被处理，请先刷新记录，勿重复提交。",
    );
  }
  const value: unknown = await response.json().catch(() => ({}));
  const failure =
    typeof value === "object" && value !== null
      ? (value as Record<string, unknown>)
      : {};
  if (!response.ok) {
    debugFlow("API", "接口返回失败，转换成 ApiError", {
      path: debugPath(path),
      status: response.status,
      requestId: response.headers.get("X-Request-Id") || "",
    });
    if (response.status === 401 && path.startsWith("/api/admin/")) {
      window.dispatchEvent(new Event("admin-session-expired"));
    }
    if (response.status === 403 && failure.code === "ACCESS_DENIED") {
      resetCsrf();
    }
    if (response.status === 413 && typeof failure.message !== "string") {
      throw new ApiError(
        413,
        "PAYLOAD_TOO_LARGE",
        path.endsWith("/assets") || path.endsWith("/import")
          ? "上传内容过大，请将文件缩小到 10 MiB 以内，并检查网关上传限制。"
          : "请求内容超过网关限制，请缩短正文或拆分后再保存。",
      );
    }
    throw new ApiError(
      response.status,
      typeof failure.code === "string" ? failure.code : "REQUEST_FAILED",
      typeof failure.message === "string"
        ? failure.message
        : "操作未完成，请稍后重试",
      typeof failure.requestId === "string"
        ? failure.requestId
        : response.headers.get("X-Request-Id") || "",
    );
  }
  debugFlow("API", "响应读取完成", {
    path: debugPath(path),
    requestId: response.headers.get("X-Request-Id") || "",
  });
  return value as T;
}

/** 通过认证请求下载受保护备份归档。 */
export async function downloadBackup(name: string) {
  debugFlow("BACKUP", "开始下载备份");
  const response = await fetch(
    "/api/admin/backups/" + encodeURIComponent(name),
    { credentials: "same-origin", cache: "no-store" },
  );
  if (!response.ok) {
    if (response.status === 401) {
      window.dispatchEvent(new Event("admin-session-expired"));
    }
    throw new ApiError(
      response.status,
      "DOWNLOAD_FAILED",
      "下载失败，请确认登录状态",
    );
  }
  const url = URL.createObjectURL(await response.blob());
  const a = document.createElement("a");
  a.href = url;
  a.download = name;
  a.click();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}
