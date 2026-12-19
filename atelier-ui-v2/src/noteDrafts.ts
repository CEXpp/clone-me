import type { JSONContent } from "@tiptap/core";

export interface Draft {
  id: string;
  key: string;
  time: number;
  revision: number;
  title: string;
  body?: JSONContent;
}

// 每个打开的编辑器独立存储，另一个标签页成功保存时不会删除这里的冲突稿。
const writer = crypto.randomUUID();
const prefix = (id: string) => "note-draft:" + id;
export function newDraft(
  id: string,
  revision: number,
  title: string,
  body?: JSONContent,
): Draft {
  return {
    id,
    key: prefix(id) + ":" + writer,
    time: Date.now(),
    revision,
    title,
    body,
  };
}

let database: Promise<IDBDatabase> | undefined;
function connect() {
  return (database ??= new Promise<IDBDatabase>((resolve, reject) => {
    const req = indexedDB.open("atelier-note-drafts", 1);
    req.onupgradeneeded = () =>
      req.result
        .createObjectStore("drafts", { keyPath: "key" })
        .createIndex("note", "id");
    req.onsuccess = () => resolve(req.result);
    req.onblocked = req.onerror = () => reject(new Error("无法打开草稿库"));
  }));
}

async function transaction<T>(
  mode: IDBTransactionMode,
  run: (store: IDBObjectStore) => IDBRequest<T>,
) {
  const db = await connect();
  return new Promise<T>((resolve, reject) => {
    const tx = db.transaction("drafts", mode);
    tx.onabort = () => reject(tx.error);
    const req = run(tx.objectStore("drafts"));
    tx.oncomplete = () => resolve(req.result);
  });
}

// 将写入与清除串行化，防止保存完成后被较早的异步操作复活。
let tail = Promise.resolve();
function enqueue(action: () => Promise<void>) {
  const result = tail.then(action);
  tail = result.catch(() => {});
  return result;
}
export function emergencyDraft(draft: Draft) {
  localStorage.setItem(draft.key, JSON.stringify(draft));
}
export function storeDraft(draft: Draft) {
  return enqueue(async () => {
    try {
      await transaction("readwrite", (s) => s.put(draft));
    } catch {
      emergencyDraft(draft);
    }
  });
}

export async function latestDraft(id: string) {
  await tail;
  const rows: Draft[] = await transaction("readonly", (s) =>
    s.index("note").getAll(id),
  ).catch(() => []);
  // 兼容旧版以及关闭页面时尚未进入 IndexedDB 的草稿。
  try {
    for (let i = 0; i < localStorage.length; i++) {
      const key = localStorage.key(i);
      if (!key || !(key === prefix(id) || key.startsWith(prefix(id) + ":")))
        continue;
      try {
        const value = JSON.parse(localStorage.getItem(key) ?? "null");
        if (Number.isInteger(value?.revision))
          rows.push({ ...value, id, key, time: value.time ?? 0 });
      } catch {
        /* 跳过损坏的旧数据 */
      }
    }
  } catch {
    /* 部分浏览器禁用本地存储 */
  }
  return rows.sort((a, b) => b.time - a.time)[0];
}

export function clearDraft(draft: Draft) {
  return enqueue(async () => {
    try {
      await transaction("readwrite", (store) => {
        const req = store.get(draft.key);
        req.onsuccess = () => {
          if (req.result && req.result.time <= draft.time)
            store.delete(draft.key);
        };
        return req;
      });
    } catch {
      /* IndexedDB 不可用时仅使用同步备份 */
    }
    try {
      const value = JSON.parse(localStorage.getItem(draft.key) ?? "null");
      if (value && (value.time ?? 0) <= draft.time)
        localStorage.removeItem(draft.key);
    } catch {
      /* 禁用了同步存储 */
    }
  });
}
