import {
  computed,
  onBeforeUnmount,
  onMounted,
  ref,
  watch,
  type Ref,
} from "vue";
import { api } from "./api";
import type { JSONContent } from "@tiptap/core";

interface Category {
  id: string;
  name: string;
  notebook_id?: string;
}

interface SyncStatus {
  id: string;
  revision: number;
  indexed_revision: number;
  index_error: string;
  index_empty: number;
  index_fingerprint: string;
}
interface Summary extends SyncStatus {
  section_id: string;
  title: string;
  knowledge: number;
  favorite: number;
  deleted: number;
  updated_at: number;
}

export interface Asset {
  id: string;
  name: string;
  mime: string;
}

export interface Note extends Summary {
  body: JSONContent;
  assets: Asset[];
  plain_text: string;
}

interface Library {
  notebooks: Category[];
  sections: Category[];
  notes: Summary[];
  nextCursor: string;
}

export function useNoteCatalog(
  knowledgeMode: Ref<boolean>,
  report: (e: unknown) => void,
) {
  const library = ref<Library>({
    notebooks: [],
    sections: [],
    notes: [],
    nextCursor: "",
  });
  const view = ref(knowledgeMode.value ? "all" : "section");
  const section = ref("default");
  const query = ref("");
  const fetching = ref(false);
  let request: AbortController | undefined;
  let searchTimer: ReturnType<typeof setTimeout> | undefined;
  let poll: ReturnType<typeof setInterval> | undefined;
  let checking = false;
  let stopped = false;
  const sectionFilter = computed(() =>
    view.value === "section" ? section.value : "",
  );

  function matches(n: Summary) {
    if (view.value === "trash") return !!n.deleted;
    return (
      !n.deleted &&
      (!knowledgeMode.value || !!n.knowledge) &&
      (view.value !== "section" || n.section_id === section.value)
    );
  }
  const listed = computed(() => library.value.notes.filter(matches));

  async function reload(more = false) {
    if (stopped || (more && (fetching.value || !library.value.nextCursor)))
      return;
    clearTimeout(searchTimer);
    request?.abort();
    const controller = (request = new AbortController());
    fetching.value = true;
    const params = new URLSearchParams({
      query: query.value,
      scope: view.value,
      sectionId: sectionFilter.value,
      shared: String(knowledgeMode.value),
    });
    if (more) params.set("cursor", library.value.nextCursor);
    try {
      const loaded = await api<Library>(
        "/api/admin/notes?" + params,
        "GET",
        undefined,
        controller.signal,
      );
      if (controller.signal.aborted) return;
      if (more) {
        const seen = new Set(library.value.notes.map((n) => n.id));
        loaded.notes = [
          ...library.value.notes,
          ...loaded.notes.filter((n) => !seen.has(n.id)),
        ];
      }
      library.value = loaded;
    } catch (e) {
      if (!controller.signal.aborted) throw e;
    } finally {
      if (request === controller) fetching.value = false;
    }
  }

  function updateCatalog(saved: Note) {
    if (query.value || fetching.value) {
      void reload().catch(report);
      return;
    }
    const { body, assets, plain_text, ...summary } = saved;
    const remaining = library.value.notes.filter((n) => n.id !== saved.id);
    if (matches(summary)) remaining.unshift(summary);
    library.value.notes = remaining;
  }

  async function refreshSync() {
    if (document.hidden || checking || stopped) return;
    const pending = listed.value.filter(
      (n) =>
        n.knowledge &&
        !n.deleted &&
        (n.indexed_revision !== n.revision ||
          n.index_fingerprint.startsWith("pending|")) &&
        (!n.index_error || n.index_error.startsWith("RETRY:")),
    );
    if (!pending.length) return;
    checking = true;
    const initial = library.value.notes;
    try {
      for (let start = 0; start < pending.length; start += 50) {
        const batch = pending.slice(start, start + 50);
        const ids = batch.map((n) => encodeURIComponent(n.id)).join(",");
        const statuses = await api<SyncStatus[]>(
          "/api/admin/notes/sync?ids=" + ids,
        );
        if (stopped || initial !== library.value.notes) return;
        const byId = new Map(statuses.map((s) => [s.id, s]));
        for (const n of batch) {
          const status = byId.get(n.id);
          if (!status || n.revision !== status.revision) {
            await reload();
            return;
          }
          Object.assign(n, status);
        }
      }
    } finally {
      checking = false;
    }
  }

  function checkVisible() {
    void refreshSync().catch(report);
  }
  watch(query, () => {
    request?.abort();
    library.value.nextCursor = "";
    clearTimeout(searchTimer);
    searchTimer = setTimeout(() => void reload().catch(report), 250);
  });
  watch([view, sectionFilter, knowledgeMode], () => {
    library.value.notes = [];
    library.value.nextCursor = "";
    void reload().catch(report);
  });
  onMounted(() => {
    void reload().catch(report);
    poll = setInterval(checkVisible, 10000);
    document.addEventListener("visibilitychange", checkVisible);
  });
  onBeforeUnmount(() => {
    stopped = true;
    clearTimeout(searchTimer);
    request?.abort();
    clearInterval(poll);
    document.removeEventListener("visibilitychange", checkVisible);
  });
  return {
    library,
    listed,
    view,
    section,
    query,
    reload,
    updateCatalog,
    fetching,
  };
}
