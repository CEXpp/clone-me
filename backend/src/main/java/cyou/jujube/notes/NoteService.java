package cyou.jujube.notes;

import cyou.jujube.common.*;
import cyou.jujube.config.CloneProperties;
import cyou.jujube.config.OperationsProperties;
import cyou.jujube.ingestion.DocumentParser;
import cyou.jujube.operations.StorageCapacity;
import cyou.jujube.security.Crypto;
import cyou.jujube.storage.Database;
import java.nio.file.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.JsonNode;

/** 正文是唯一编辑源；历史、全文搜索和 RAG 均从已保存正文派生。 */
@Service
public class NoteService {
  private final Database db;
  private final CloneProperties props;
  private final DocumentParser parser;

  private final StorageCapacity capacity;

  public NoteService(Database db, CloneProperties props, DocumentParser parser) {
    this(db, props, parser, OperationsProperties.defaults());
  }

  @org.springframework.beans.factory.annotation.Autowired
  public NoteService(
      Database db, CloneProperties props, DocumentParser parser, OperationsProperties limits) {
    this.capacity = new StorageCapacity(db, props, limits);
    this.db = db;
    this.props = props;
    this.parser = parser;
  }

  public record Edit(
      String sectionId,
      String title,
      JsonNode body,
      long revision,
      boolean knowledge,
      boolean favorite,
      boolean deleted) {}

  private static final String EMPTY_INDEX =
      "CASE WHEN knowledge=1 AND deleted=0 AND revision=indexed_revision AND NOT EXISTS "
          + "(SELECT 1 FROM note_chunks c WHERE c.note_id=notes.id AND c.revision=notes.revision) THEN 1 ELSE 0 END AS index_empty";
  private static final String SYNC_FIELDS =
      "id,revision,indexed_revision,index_fingerprint,index_error," + EMPTY_INDEX;

  public Object library(String query) {
    return library(query, "", "", false, "");
  }

  // 未传 scope 的旧客户端保留摘要和完整结果。新版只按当前视图读取一页。
  public Map<String, Object> library(
      String query, String scope, String sectionId, boolean shared, String cursor) {
    if (query == null || query.length() > 200)
      throw ApiException.badRequest("INVALID_QUERY", "搜索最多 200 字符");
    boolean paged = !scope.isEmpty();
    var where = new ArrayList<String>();
    var args = new ArrayList<Object>();
    if (paged) {
      if (!Set.of("all", "section", "trash").contains(scope))
        throw ApiException.badRequest("INVALID_SCOPE", "无效的笔记范围");
      where.add(scope.equals("trash") ? "deleted=1" : "deleted=0");
      if (shared && !scope.equals("trash")) where.add("knowledge=1");
      if (scope.equals("section")) {
        where.add("section_id=?");
        args.add(sectionId);
      }
      if (!cursor.isEmpty()) {
        String[] parts = cursor.split(":", 2);
        if (parts.length != 2
            || !parts[0].matches("[0-9]{1,18}")
            || parts[1].isEmpty()
            || parts[1].length() > 256) throw ApiException.badRequest("INVALID_CURSOR", "无效的分页位置");
        where.add("(updated_at,id)<(?,?)");
        args.add(Long.parseLong(parts[0]));
        args.add(parts[1]);
      }
    }
    if (!query.isEmpty()) {
      if (query.codePointCount(0, query.length()) >= 3 && query.indexOf(0) < 0) {
        where.add(
            "id IN (SELECT k.note_id FROM admin_notes_fts f JOIN admin_note_keys k ON k.seq=f.rowid WHERE admin_notes_fts MATCH ?)");
        args.add(trigrams(query));
      }
      where.add("instr(lower(title||char(10)||plain_text),lower(?))>0");
      args.add(query);
    }
    String select =
        "SELECT "
            + SYNC_FIELDS
            + ",section_id,title,knowledge,favorite,deleted,updated_at"
            + (paged ? "" : ",substr(plain_text,1,100) AS excerpt")
            + " FROM notes";
    var rows =
        db.app()
            .queryForList(
                select
                    + (where.isEmpty() ? "" : " WHERE " + String.join(" AND ", where))
                    + " ORDER BY updated_at DESC,id DESC"
                    + (paged ? " LIMIT 51" : ""),
                args.toArray());
    String next = "";
    if (paged && rows.size() > 50) {
      rows = rows.subList(0, 50);
      var last = rows.getLast();
      next = last.get("updated_at") + ":" + last.get("id");
    }
    return Map.of(
        "notebooks",
        db.app().queryForList("SELECT * FROM notebooks ORDER BY position,name"),
        "sections",
        db.app().queryForList("SELECT * FROM note_sections ORDER BY position,name"),
        "notes",
        rows,
        "nextCursor",
        next);
  }

  public List<Map<String, Object>> sync(List<String> ids) {
    if (ids.isEmpty() || ids.size() > 50)
      throw ApiException.badRequest("INVALID_IDS", "每次最多核对 50 篇笔记");
    return db.app()
        .queryForList(
            "SELECT "
                + SYNC_FIELDS
                + " FROM notes WHERE id IN ("
                + String.join(",", Collections.nCopies(ids.size(), "?"))
                + ")",
            ids.toArray());
  }

  private static String trigrams(String query) {
    int length = query.codePointCount(0, query.length());
    var grams = new LinkedHashSet<String>();
    for (int start : List.of(0, (length - 3) / 2, length - 3)) {
      String gram =
          query.substring(
              query.offsetByCodePoints(0, start), query.offsetByCodePoints(0, start + 3));
      grams.add("\"" + gram.replace("\"", "\"\"") + "\"");
    }
    return String.join(" AND ", grams);
  }

  public Map<String, Object> get(String id) {
    var row =
        new LinkedHashMap<>(
            Database.required(db.app(), "SELECT *, " + EMPTY_INDEX + " FROM notes WHERE id=?", id));
    row.put("body", Json.read(Database.text(row, "body")));
    row.put(
        "assets",
        db.app().queryForList("SELECT id,name,mime,bytes FROM note_assets WHERE note_id=?", id));
    return row;
  }

  public Object category(String notebookId, String name) {
    name = title(name);
    String id = UUID.randomUUID().toString();
    if (notebookId == null) db.app().update("INSERT INTO notebooks(id,name) VALUES(?,?)", id, name);
    else {
      Database.required(db.app(), "SELECT id FROM notebooks WHERE id=?", notebookId);
      db.app()
          .update(
              "INSERT INTO note_sections(id,notebook_id,name) VALUES(?,?,?)", id, notebookId, name);
    }
    return Map.of("id", id);
  }

  public Map<String, Object> create(String sectionId, String name) {
    capacity.checkWrite(4096);
    String id = UUID.randomUUID().toString();
    long now = System.currentTimeMillis();
    Database.required(db.app(), "SELECT id FROM note_sections WHERE id=?", sectionId);
    db.app()
        .update(
            "INSERT INTO notes(id,section_id,title,body,created_at,updated_at) VALUES(?,?,?,'{\"type\":\"doc\",\"content\":[{\"type\":\"paragraph\"}]}',?,?)",
            id,
            sectionId,
            title(name),
            now,
            now);
    return get(id);
  }

  public Map<String, Object> save(String id, Edit edit) {
    if (edit.body() == null || !"doc".equals(edit.body().path("type").asText()))
      throw ApiException.badRequest("INVALID_NOTE", "笔记正文格式无效或超过容量");
    validate(edit.body(), 0);
    String body = Json.write(edit.body()), name = title(edit.title());
    if (body.length() > 1_000_000) throw ApiException.badRequest("INVALID_NOTE", "笔记正文格式无效或超过容量");
    return db.transaction(
        sql -> {
          var old = Database.required(sql, "SELECT * FROM notes WHERE id=?", id);
          Database.required(sql, "SELECT id FROM note_sections WHERE id=?", edit.sectionId());
          if (Database.number(old, "revision") != edit.revision())
            throw new ApiException(409, "NOTE_CONFLICT", "笔记已在其他页面修改；本地草稿已保留，请重新打开后合并");
          long now = System.currentTimeMillis();
          boolean changed = !body.equals(old.get("body")) || !name.equals(old.get("title"));
          boolean shared = Database.number(old, "knowledge") == 1;
          if (!changed
              && shared == edit.knowledge()
              && (Database.number(old, "deleted") == 1) == edit.deleted()
              && edit.sectionId().equals(old.get("section_id"))) {
            // 仅修改收藏也保留乐观锁。只结转当前修订的块，避免重新启用已撤回的旧内容。
            if (Database.number(old, "indexed_revision") == edit.revision()) {
              sql.update(
                  "UPDATE note_chunks SET revision=revision+1 WHERE note_id=? AND revision=?",
                  id,
                  edit.revision());
              sql.update(
                  "UPDATE note_chunk_parents SET revision=revision+1 WHERE note_id=? AND revision=?",
                  id,
                  edit.revision());
            }
            sql.update(
                "UPDATE notes SET favorite=?,updated_at=?,revision=revision+1,indexed_revision=CASE WHEN indexed_revision=revision THEN revision+1 ELSE indexed_revision END WHERE id=?",
                edit.favorite() ? 1 : 0,
                now,
                id);
            return get(id);
          }
          String text = plain(edit.body());
          // 即使触达配额，仍允许保持正文不变并立即停止共享。
          boolean revoke = shared && (!edit.knowledge() || edit.deleted()) && !changed;
          if (!revoke)
            capacity.checkWrite(
                3L * (body.length() + text.length() + Database.text(old, "body").length()));
          if (changed) NoteHistory.record(sql, old, now);
          sql.update(
              "UPDATE notes SET section_id=?,title=?,body=?,plain_text=?,knowledge=?,favorite=?,deleted=?,revision=revision+1,index_error='',updated_at=?,index_queued_at=? WHERE id=?",
              edit.sectionId(),
              name,
              body,
              text,
              edit.knowledge() ? 1 : 0,
              edit.favorite() ? 1 : 0,
              edit.deleted() ? 1 : 0,
              now,
              edit.knowledge() && !edit.deleted() ? now : 0,
              id);
          if (!revoke) capacity.checkWrite(0);
          return get(id);
        });
  }

  // 单独提交共享意图，撤回不依赖本地未保存的正文，也不写一份重复历史。
  public Map<String, Object> share(String id, long revision, boolean knowledge) {
    return db.transaction(
        sql -> {
          var old =
              Database.required(sql, "SELECT revision,knowledge,deleted FROM notes WHERE id=?", id);
          if (Database.number(old, "revision") != revision || Database.number(old, "deleted") != 0)
            throw new ApiException(409, "NOTE_CONFLICT", "笔记已变更，请重新打开并确认共享状态");
          if ((Database.number(old, "knowledge") == 1) != knowledge) {
            if (knowledge) capacity.checkWrite(4096);
            long now = System.currentTimeMillis();
            sql.update(
                "UPDATE notes SET knowledge=?,revision=revision+1,index_error='',updated_at=?,index_queued_at=? WHERE id=?",
                knowledge ? 1 : 0,
                now,
                knowledge ? now : 0,
                id);
          }
          return get(id);
        });
  }

  public Object history(String id) {
    get(id);
    return db.app()
        .queryForList(
            "SELECT revision,title,created_at FROM note_history WHERE note_id=? ORDER BY revision DESC",
            id);
  }

  public Map<String, Object> restore(String id, long version, long expected) {
    var old =
        Database.required(
            db.app(), "SELECT * FROM note_history WHERE note_id=? AND revision=?", id, version);
    var current = get(id);
    return save(
        id,
        new Edit(
            Database.text(current, "section_id"),
            Database.text(old, "title"),
            Json.read(NoteHistory.body(old)),
            expected,
            Database.number(current, "knowledge") == 1,
            Database.number(current, "favorite") == 1,
            Database.number(current, "deleted") == 1));
  }

  public Path assetPath(String id) {
    var asset = asset(id);
    return props.root().resolve("assets").resolve(Database.text(asset, "file_name"));
  }

  public Map<String, Object> asset(String id) {
    return Database.required(db.app(), "SELECT * FROM note_assets WHERE id=?", id);
  }

  public Object uploadAsset(String note, MultipartFile file) throws Exception {
    get(note);
    if (file.isEmpty() || file.getSize() > 10 * 1024 * 1024)
      throw ApiException.badRequest("FILE_TOO_LARGE", "文件须为 1 字节至 10MB");
    String id = UUID.randomUUID().toString();
    capacity.checkOriginal(file.getSize());
    Path dir = props.root().resolve("assets");
    Files.createDirectories(dir);
    Path target = dir.resolve(id);
    try {
      file.transferTo(target);
      String mime = assetMime(target);
      String name = Objects.toString(file.getOriginalFilename(), "附件");
      db.app()
          .update(
              "INSERT INTO note_assets VALUES(?,?,?,?,?,?,?)",
              id,
              note,
              name,
              id,
              Crypto.hash(target),
              mime,
              file.getSize());
      return Map.of("id", id, "name", name, "url", "/api/admin/note-assets/" + id, "mime", mime);
    } catch (Exception ex) {
      Files.deleteIfExists(target);
      throw ex;
    }
  }

  private static String assetMime(Path target) throws java.io.IOException {
    // 图片通过文件头检测；SVG/HTML 等主动内容始终作为下载附件。
    byte[] head;
    try (var input = Files.newInputStream(target)) {
      head = input.readNBytes(12);
    }
    if (head.length >= 8
        && head[0] == (byte) 0x89
        && head[1] == 80
        && head[2] == 78
        && head[3] == 71) return "image/png";
    if (head.length >= 3
        && head[0] == (byte) 0xff
        && head[1] == (byte) 0xd8
        && head[2] == (byte) 0xff) return "image/jpeg";
    return "application/octet-stream";
  }

  public Map<String, Object> importFile(String section, boolean knowledge, MultipartFile file)
      throws Exception {
    String name = Objects.toString(file.getOriginalFilename(), "笔记.txt");
    String format = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    if (!Set.of("md", "txt", "pdf", "docx").contains(format))
      throw ApiException.badRequest("UNSUPPORTED_FORMAT", "支持 Markdown、TXT、文字 PDF、DOCX");
    if (file.isEmpty() || file.getSize() > 10 * 1024 * 1024)
      throw ApiException.badRequest("FILE_TOO_LARGE", "文件最大 10MB");
    capacity.checkOriginal(file.getSize());
    Path temp = Files.createTempFile(props.root(), "note-import-", "." + format);
    try {
      file.transferTo(temp);
      var segments =
          parser.parse(temp, format, new DocumentParser.Mapping("content", "speaker", ""));
      var body =
          ImportedNotes.body(
              format,
              "md".equals(format)
                  ? Files.readString(temp, java.nio.charset.StandardCharsets.UTF_8)
                  : "",
              segments);
      String assetId = UUID.randomUUID().toString();
      Path target = Files.createDirectories(props.root().resolve("assets")).resolve(assetId);
      String hash = Crypto.hash(temp);
      String mime = assetMime(temp);
      Files.move(temp, target);
      try {
        // 先完成解析和文件 I/O，笔记、正文与附件记录在同一事务内对索引任务可见。
        return db.transaction(
            sql -> {
              var note = create(section, name);
              String id = note.get("id").toString();
              sql.update(
                  "INSERT INTO note_assets VALUES(?,?,?,?,?,?,?)",
                  assetId,
                  id,
                  name,
                  assetId,
                  hash,
                  mime,
                  file.getSize());
              return save(id, new Edit(section, name, body, 1, knowledge, false, false));
            });
      } catch (RuntimeException ex) {
        Files.deleteIfExists(target);
        throw ex;
      }
    } finally {
      Files.deleteIfExists(temp);
    }
  }

  private static String title(String s) {
    if (s == null || s.isBlank() || s.length() > 200)
      throw ApiException.badRequest("INVALID_TITLE", "名称需为 1–200 个字符");
    return s.strip();
  }

  private static void validate(JsonNode node, int depth) {
    if (depth > 40) throw ApiException.badRequest("INVALID_NOTE", "笔记层级过深");
    if (node.path("type").asText().equals("image")
        && !node.path("attrs").path("src").asText().matches("/api/admin/note-assets/[a-f0-9-]{36}"))
      throw ApiException.badRequest("INVALID_IMAGE", "请上传图片后插入");
    for (var child : node.path("content")) validate(child, depth + 1);
  }

  public static String plain(JsonNode node) {
    var out = new StringBuilder();
    if (node.path("text").isTextual()) out.append(node.path("text").asText());
    for (var child : node.path("content")) out.append(plain(child));
    if (Set.of("paragraph", "heading", "tableRow", "codeBlock", "listItem", "hardBreak")
        .contains(node.path("type").asText())) out.append('\n');
    if ("tableCell".equals(node.path("type").asText())) out.append(" | ");
    return out.toString();
  }
}
