package cyou.jujube.notes;

import cyou.jujube.ai.EmbeddingProvider;
import cyou.jujube.ai.RerankProvider;
import cyou.jujube.common.ApiException;
import cyou.jujube.common.RequestDeadline;
import cyou.jujube.retrieval.Passage;
import cyou.jujube.retrieval.Retrieved;
import cyou.jujube.retrieval.TextIndex;
import cyou.jujube.storage.Database;
import java.util.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** 网络调用在事务外完成，提交时核对修订号；旧任务不能覆盖较新的正文。 */
@Service
public class NoteIndex {
  private final Database db;
  private final EmbeddingProvider embedding;
  private final RerankProvider reranker;

  public NoteIndex(Database db, EmbeddingProvider embedding) {
    this(db, embedding, null);
  }

  @org.springframework.beans.factory.annotation.Autowired
  public NoteIndex(Database db, EmbeddingProvider embedding, RerankProvider reranker) {
    this.db = db;
    this.embedding = embedding;
    this.reranker = reranker;
  }

  @org.springframework.beans.factory.annotation.Value("${clone.jobs-enabled:true}")
  private boolean enabled = true;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  private org.springframework.scheduling.TaskScheduler scheduler;

  private final java.util.concurrent.atomic.AtomicBoolean queued =
      new java.util.concurrent.atomic.AtomicBoolean();

  // 多次提交合并为一次唤醒。定时扫描也覆盖重启或调度器关闭时未完成的工作。
  void wake() {
    if (!enabled || scheduler == null || !queued.compareAndSet(false, true)) return;
    try {
      scheduler.schedule(
          () -> {
            queued.set(false);
            scheduled();
          },
          java.time.Instant.now().plusMillis(200));
    } catch (org.springframework.core.task.TaskRejectedException ex) {
      queued.set(false);
    }
  }

  @Scheduled(fixedDelay = 10000)
  public synchronized void scheduled() {
    if (!enabled) return;
    long start = System.nanoTime();
    for (int batch = 0; batch < 8; batch++) {
      if (publishText() < 2) return;
      if (System.nanoTime() - start >= 250_000_000L) break;
    }
    wake();
  }

  // 索引任务分开调度。慢向量服务不能占住关键词更新的调度线程。
  @Scheduled(fixedDelay = 10000)
  public void scheduledVectors() {
    if (enabled) fillVectors();
  }

  public void tick() {
    publishText();
    fillVectors();
  }

  private static final String PENDING = "pending|";
  private final Object vectorLock = new Object();

  private synchronized int publishText() {
    int count = 0;
    String fingerprint = fingerprint();
    for (var note :
        db.app()
            .queryForList(
                "SELECT n.*,s.notebook_id,b.name AS notebook,s.name AS section FROM notes n JOIN note_sections s ON s.id=n.section_id JOIN notebooks b ON b.id=s.notebook_id WHERE n.knowledge=1 AND n.deleted=0 AND (n.revision!=n.indexed_revision OR n.index_fingerprint NOT IN (?,?)) AND (n.index_error='' OR n.index_fingerprint LIKE 'pending|%' OR n.index_error GLOB 'EMBEDDING_*') ORDER BY n.updated_at,n.id LIMIT 2",
                fingerprint, PENDING + fingerprint)) {
      count++;
      String id = Database.text(note, "id");
      long revision = Database.number(note, "revision");
      try {
        var cache = new HashMap<String, byte[]>();
        if (embedding.configured()) {
          for (var child :
              db.app()
                  .queryForList(
                      "SELECT context_text,embedding FROM note_chunks WHERE note_id=? AND fingerprint=? AND embedding IS NOT NULL",
                      id,
                      embedding.fingerprint()))
            cache.put(Database.text(child, "context_text"), (byte[]) child.get("embedding"));
        }
        // 模型切换或手动重建时，原修订、命中块和父块原文均相同才保留已发给访客的引用编号。
        var previous = new HashMap<Long, Map<String, Object>>();
        for (var row :
            db.app()
                .queryForList(
                    "SELECT c.id,c.ordinal,c.context_text,p.content FROM note_chunks c JOIN note_chunk_parents p ON p.id=c.parent_id WHERE c.note_id=? AND c.revision=?",
                    id,
                    revision)) previous.put(Database.number(row, "ordinal"), row);
        var parents = StructuredChunks.split(Database.text(note, "body"));
        var prepared = new ArrayList<IndexedChild>();
        var parentIds = new ArrayList<String>();
        for (var parent : parents) {
          String parentId = UUID.randomUUID().toString();
          parentIds.add(parentId);
          String context =
              StructuredChunks.context(
                  Database.text(note, "notebook"),
                  Database.text(note, "section"),
                  Database.text(note, "title"),
                  parent.headingPath());
          // 检索词只取实际内容，避免所有笔记都命中系统标签“笔记标题”等字样。
          String keywords =
              String.join(
                  "\n",
                  "default".equals(note.get("notebook_id")) ? "" : Database.text(note, "notebook"),
                  Set.of("default", "imports").contains(note.get("section_id"))
                      ? ""
                      : Database.text(note, "section"),
                  Database.text(note, "title"),
                  parent.headingPath());
          for (var child : parent.children()) {
            String enriched = context + "\n\n" + child.content();
            prepared.add(
                new IndexedChild(
                    parentId,
                    parent.content(),
                    child.kind(),
                    child.content(),
                    enriched,
                    TextIndex.terms(keywords + "\n" + child.content()),
                    cache.get(enriched)));
          }
        }
        db.transaction(
            sql -> {
              if (sql.queryForObject(
                      "SELECT COUNT(*) FROM notes WHERE id=? AND revision=? AND knowledge=1 AND deleted=0",
                      Integer.class,
                      id,
                      revision)
                  != 1) return null;
              sql.update(
                  "DELETE FROM notes_fts WHERE chunk_id IN (SELECT id FROM note_chunks WHERE note_id=?)",
                  id);
              sql.update("DELETE FROM note_chunks WHERE note_id=?", id);
              sql.update("DELETE FROM note_chunk_parents WHERE note_id=?", id);
              for (int i = 0; i < parents.size(); i++)
                sql.update(
                    "INSERT INTO note_chunk_parents VALUES(?,?,?,?,?)",
                    parentIds.get(i),
                    id,
                    revision,
                    parents.get(i).headingPath(),
                    parents.get(i).content());
              for (int i = 0; i < prepared.size(); i++) {
                var child = prepared.get(i);
                var old = previous.get((long) i);
                String
                    chunkId =
                        old != null
                                && child.context().equals(old.get("context_text"))
                                && child.original().equals(old.get("content"))
                            ? Database.text(old, "id")
                            : UUID.randomUUID().toString(),
                    terms = child.terms();
                sql.update(
                    "INSERT INTO note_chunks(id,note_id,revision,ordinal,content,terms,embedding,fingerprint,parent_id,kind,context_text) VALUES(?,?,?,?,?,?,?,?,?,?,?)",
                    chunkId,
                    id,
                    revision,
                    i,
                    child.content(),
                    terms,
                    child.vector(),
                    embedding.configured() ? embedding.fingerprint() : "",
                    child.parent(),
                    child.kind(),
                    child.context());
                sql.update("INSERT INTO notes_fts(chunk_id,terms) VALUES(?,?)", chunkId, terms);
              }
              sql.update(
                  "UPDATE notes SET indexed_revision=?,index_fingerprint=?,index_error='',index_queued_at=CASE WHEN index_queued_at=0 OR indexed_revision=revision THEN ? ELSE index_queued_at END WHERE id=?",
                  revision,
                  embedding.configured() && prepared.stream().anyMatch(c -> c.vector() == null)
                      ? PENDING + fingerprint
                      : fingerprint,
                  System.currentTimeMillis(),
                  id);
              return null;
            });
      } catch (RuntimeException ex) {
        db.app()
            .update(
                "UPDATE notes SET index_error=?,index_fingerprint='',index_queued_at=CASE WHEN index_queued_at=0 THEN ? ELSE index_queued_at END WHERE id=? AND revision=?",
                ex instanceof ApiException api ? api.code() : "INDEX_FAILED",
                System.currentTimeMillis(),
                id,
                revision);
      }
    }
    return count;
  }

  private void fillVectors() {
    if (!embedding.configured()) return;
    synchronized (vectorLock) {
      String pending = PENDING + fingerprint();
      // RETRY:次数:下次尝试时间(秒):错误码，复用原状态列，重启后保留退避进度。
      for (var note :
          db.app()
              .queryForList(
                  "SELECT id,revision,index_error FROM notes WHERE knowledge=1 AND deleted=0 AND revision=indexed_revision AND index_fingerprint=? AND (index_error='' OR (index_error GLOB 'RETRY:[1-3]:*' AND CAST(substr(index_error,9) AS INTEGER)<=unixepoch())) ORDER BY updated_at,id LIMIT 2",
                  pending)) {
        String id = Database.text(note, "id");
        long revision = Database.number(note, "revision");
        String error = Database.text(note, "index_error");
        try {
          for (var child :
              db.app()
                  .queryForList(
                      "SELECT id,context_text FROM note_chunks WHERE note_id=? AND revision=? AND embedding IS NULL ORDER BY ordinal LIMIT 16",
                      id,
                      revision)) {
            if (!available(Database.text(child, "id"))) break;
            byte[] vector =
                TextIndex.encode(
                    embedding.embed("note-" + id, Database.text(child, "context_text")));
            int updated =
                db.app()
                    .update(
                        "UPDATE note_chunks SET embedding=? WHERE id=? AND revision=? AND EXISTS(SELECT 1 FROM notes WHERE id=? AND revision=? AND indexed_revision=revision AND knowledge=1 AND deleted=0 AND index_fingerprint=?)",
                        vector,
                        child.get("id"),
                        revision,
                        id,
                        revision,
                        pending);
            if (updated == 0) break;
          }
          db.app()
              .update(
                  "UPDATE notes SET index_error='',index_fingerprint=CASE WHEN EXISTS(SELECT 1 FROM note_chunks WHERE note_id=? AND embedding IS NULL) THEN ? ELSE ? END WHERE id=? AND revision=? AND indexed_revision=revision AND index_fingerprint=? AND knowledge=1 AND deleted=0",
                  id,
                  pending,
                  fingerprint(),
                  id,
                  revision,
                  pending);
        } catch (RuntimeException ex) {
          String code = ex instanceof ApiException api ? api.code() : "INDEX_FAILED";
          int attempt = error.isBlank() ? 0 : error.charAt(6) - '0';
          if (attempt < 3 && code.matches("EMBEDDING_(UNAVAILABLE|HTTP_(429|5[0-9]{2}))")) {
            long retryAt = java.time.Instant.now().getEpochSecond() + (30L << attempt);
            code = "RETRY:" + (attempt + 1) + ":" + retryAt + ":" + code;
          }
          db.app()
              .update(
                  "UPDATE notes SET index_error=? WHERE id=? AND revision=? AND indexed_revision=revision AND index_fingerprint=? AND knowledge=1 AND deleted=0",
                  code,
                  id,
                  revision,
                  pending);
        }
      }
    }
  }

  private record IndexedChild(
      String parent,
      String original,
      String kind,
      String content,
      String context,
      String terms,
      byte[] vector) {}

  public String fingerprint() {
    return StructuredChunks.VERSION
        + "|"
        + (embedding.configured() ? embedding.fingerprint() : "lexical");
  }

  public boolean available(String chunk) {
    return db.app()
            .queryForObject(
                "SELECT COUNT(*) FROM note_chunks c JOIN notes n ON n.id=c.note_id WHERE c.id=? AND n.knowledge=1 AND n.deleted=0 AND c.revision=n.revision",
                Integer.class,
                chunk)
        > 0;
  }

  public record SearchOptions(boolean semantic, boolean rerank) {
    public static final SearchOptions DEFAULT = new SearchOptions(true, true);
  }

  public Retrieved search(String request, String question) {
    return search(request, question, SearchOptions.DEFAULT, null);
  }

  public Retrieved search(
      String request, String question, SearchOptions options, RetrievalTrace trace) {
    RequestDeadline.check();
    if (trace != null) trace.query(question);
    var byId = new HashMap<String, Map<String, Object>>();
    var lexicalIds = new ArrayList<String>();
    var semanticIds = new ArrayList<String>();
    var ranks = new HashMap<String, Double>();
    String query = TextIndex.query(question);
    if (!query.isBlank()) {
      var matches =
          db.app()
              .queryForList(
                  "SELECT f.chunk_id FROM notes_fts f JOIN note_chunks c ON c.id=f.chunk_id JOIN notes n ON n.id=c.note_id WHERE notes_fts MATCH ? AND n.knowledge=1 AND n.deleted=0 AND c.revision=n.revision ORDER BY bm25(notes_fts),n.id,c.ordinal LIMIT 40",
                  query);
      for (var match : matches) {
        String id = Database.text(match, "chunk_id");
        lexicalIds.add(id);
      }
      readCandidates(lexicalIds, byId);
      lexicalIds.removeIf(id -> !byId.containsKey(id));
      for (int i = 0; i < lexicalIds.size(); i++)
        ranks.merge(lexicalIds.get(i), 1.0 / (61 + i), Double::sum);
    }
    boolean semantic = false;
    String fallback = "";
    if (trace != null) trace.record("lexical", hits(lexicalIds, byId, ranks));
    if (options.semantic() && embedding.configured())
      try {
        float[] vector = embedding.embed(request, question);
        float[] scratch = new float[vector.length];
        // 只扫描向量列，堆中保留最佳 40 项。重排前才加载相应片段。
        var best = new PriorityQueue<VectorMatch>(40, VectorMatch.ORDER.reversed());
        db.app()
            .query(
                "SELECT c.id,c.note_id,c.ordinal,c.embedding FROM note_chunks c JOIN notes n ON n.id=c.note_id WHERE c.revision=n.revision AND n.knowledge=1 AND n.deleted=0 AND c.parent_id IS NOT NULL AND c.fingerprint=? AND c.embedding IS NOT NULL",
                (org.springframework.jdbc.core.RowCallbackHandler)
                    row -> {
                      RequestDeadline.check();
                      TextIndex.decodeInto(row.getBytes(4), scratch);
                      double score = TextIndex.similarity(vector, scratch);
                      if (!(score >= 0.30)) return;
                      var item =
                          new VectorMatch(
                              row.getString(1), row.getString(2), row.getLong(3), score);
                      if (best.size() < 40) best.add(item);
                      else if (VectorMatch.ORDER.compare(item, best.peek()) < 0) {
                        best.remove();
                        best.add(item);
                      }
                    },
                embedding.fingerprint());
        best.stream().sorted(VectorMatch.ORDER).map(VectorMatch::id).forEach(semanticIds::add);
        readCandidates(semanticIds, byId);
        semanticIds.removeIf(id -> !byId.containsKey(id));
        for (int i = 0; i < semanticIds.size(); i++)
          ranks.merge(semanticIds.get(i), 1.0 / (61 + i), Double::sum);
        semantic = true;
      } catch (ApiException ex) {
        if (Set.of("DAILY_BUDGET_REACHED", "RUN_BUDGET_REACHED", "REQUEST_TIMEOUT")
            .contains(ex.code())) throw ex;
        fallback = ex.code();
      }
    if (trace != null) trace.record("semantic", hits(semanticIds, byId, ranks));
    var selected =
        ranks.entrySet().stream()
            .filter(e -> byId.containsKey(e.getKey()))
            .sorted(
                Map.Entry.<String, Double>comparingByValue()
                    .reversed()
                    .thenComparing(e -> Database.text(byId.get(e.getKey()), "note_id"))
                    .thenComparingLong(e -> Database.number(byId.get(e.getKey()), "ordinal")))
            .map(Map.Entry::getKey)
            .filter(byId::containsKey)
            .limit(30)
            .toList();
    if (trace != null) trace.record("fused", hits(selected, byId, ranks));
    var relevance = new HashMap<String, Double>();
    if (options.rerank() && !selected.isEmpty()) {
      if (reranker == null || !reranker.configured())
        fallback = reason(fallback, "RERANK_NOT_CONFIGURED");
      else
        try {
          var documents =
              selected.stream()
                  .map(
                      id -> {
                        var row = byId.get(id);
                        String context = Database.text(row, "context_text");
                        return context.isBlank() ? Database.text(row, "content") : context;
                      })
                  .toList();
          var ordered = reranker.rank(request, question, documents);
          var validated = new ArrayList<String>();
          // 防御接口替身或其他实现返回越界/重复下标；校验成功之前不改变融合顺序。
          if (ordered.size() != selected.size())
            throw new IllegalArgumentException("Missing candidates");
          for (var score : ordered) {
            if (score.index() < 0
                || score.index() >= selected.size()
                || !Double.isFinite(score.relevance()))
              throw new IllegalArgumentException("Invalid ranking");
            String id = selected.get(score.index());
            if (validated.contains(id)) throw new IllegalArgumentException("Duplicate ranking");
            validated.add(id);
            relevance.put(id, score.relevance());
          }
          selected = List.copyOf(validated);
        } catch (ApiException ex) {
          if (Set.of("DAILY_BUDGET_REACHED", "RUN_BUDGET_REACHED", "REQUEST_TIMEOUT")
              .contains(ex.code())) throw ex;
          relevance.clear();
          fallback = reason(fallback, ex.code());
        } catch (IllegalArgumentException ex) {
          relevance.clear();
          fallback = reason(fallback, "RERANK_INVALID_RESPONSE");
        }
    }
    if (trace != null)
      trace.record("reranked", hits(selected, byId, relevance.isEmpty() ? ranks : relevance));
    var passages = new ArrayList<Passage>();
    var covered = new HashSet<String>();
    var readable = new HashSet<String>();
    if (!selected.isEmpty())
      readable.addAll(
          db.app()
              .queryForList(
                  "SELECT c.id FROM note_chunks c JOIN notes n ON n.id=c.note_id WHERE c.revision=n.revision AND n.knowledge=1 AND n.deleted=0 AND c.id IN ("
                      + placeholders(selected)
                      + ")",
                  String.class,
                  selected.toArray()));
    for (String id : selected) {
      if (passages.size() >= 8) break;
      if (!readable.contains(id)) continue;
      var r = byId.get(id);
      long ordinal = Database.number(r, "ordinal");
      String note = Database.text(r, "note_id");
      String parentId = Database.text(r, "parent_id");
      String key = parentId.isBlank() ? id : parentId;
      if (!covered.add(key)) continue;
      // 父块在索引阶段已限定为同一小节、最多 1800 字符，无需跨小节拼接邻居。
      String content = Database.text(r, "parent_content");
      if (content.isBlank()) content = Database.text(r, "content");
      passages.add(
          new Passage(
              id,
              note,
              Database.text(r, "title"),
              r.get("notebook")
                  + " / "
                  + r.get("section")
                  + (Database.text(r, "heading_path").isBlank()
                      ? ""
                      : " / " + r.get("heading_path"))
                  + " · 片段 "
                  + (ordinal + 1),
              "KNOWLEDGE",
              "",
              content,
              relevance.getOrDefault(id, ranks.get(id))));
    }
    if (trace != null)
      trace.record(
          "selected",
          passages.stream()
              .map(
                  p -> {
                    var r = byId.get(p.id());
                    return new RetrievalTrace.Hit(
                        p.id(),
                        p.sourceId(),
                        Database.number(r, "revision"),
                        Database.text(r, "heading_path"),
                        p.content(),
                        p.score(),
                        Database.number(r, "ordinal"));
                  })
              .toList());
    if (trace != null) trace.result(semantic, fallback);
    RequestDeadline.check();
    return new Retrieved("notes", passages, semantic, fallback);
  }

  private record VectorMatch(String id, String note, long ordinal, double score) {
    static final Comparator<VectorMatch> ORDER =
        Comparator.comparingDouble(VectorMatch::score)
            .reversed()
            .thenComparing(VectorMatch::note)
            .thenComparingLong(VectorMatch::ordinal);
  }

  private static String placeholders(List<String> ids) {
    return String.join(",", Collections.nCopies(ids.size(), "?"));
  }

  private void readCandidates(List<String> ids, Map<String, Map<String, Object>> rows) {
    var missing = ids.stream().filter(id -> !rows.containsKey(id)).toList();
    if (missing.isEmpty()) return;
    db.app()
        .queryForList(
            "SELECT c.id,c.note_id,c.revision,c.ordinal,c.content,c.context_text,c.parent_id,n.title,p.heading_path,p.content AS parent_content,b.name AS notebook,s.name AS section FROM note_chunks c JOIN notes n ON n.id=c.note_id LEFT JOIN note_chunk_parents p ON p.id=c.parent_id JOIN note_sections s ON s.id=n.section_id JOIN notebooks b ON b.id=s.notebook_id WHERE c.revision=n.revision AND n.knowledge=1 AND n.deleted=0 AND c.id IN ("
                + placeholders(missing)
                + ")",
            missing.toArray())
        .forEach(row -> rows.put(Database.text(row, "id"), row));
  }

  private static List<RetrievalTrace.Hit> hits(
      List<String> ids, Map<String, Map<String, Object>> rows, Map<String, Double> scores) {
    return ids.stream()
        .map(
            id -> {
              var r = rows.get(id);
              return new RetrievalTrace.Hit(
                  id,
                  Database.text(r, "note_id"),
                  Database.number(r, "revision"),
                  Database.text(r, "heading_path"),
                  Database.text(r, "content"),
                  scores.getOrDefault(id, 0.0),
                  Database.number(r, "ordinal"));
            })
        .toList();
  }

  private static String reason(String previous, String next) {
    return previous.isBlank() ? next : previous + ";" + next;
  }
}
