package cyou.jujube.notes;

import cyou.jujube.storage.Database;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import org.springframework.jdbc.core.JdbcTemplate;

/** 每个修订独立可恢复，旧库和小笔记仍使用原始 JSON。 */
final class NoteHistory {
  private NoteHistory() {}

  static void record(JdbcTemplate sql, Map<String, Object> old, long now) {
    String body = Database.text(old, "body");
    byte[] compressed = null;
    if (body.length() >= 1024) {
      byte[] input = body.getBytes(StandardCharsets.UTF_8);
      var buffer = new ByteArrayOutputStream();
      try (var out = new GZIPOutputStream(buffer)) {
        out.write(input);
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
      if (buffer.size() < input.length) compressed = buffer.toByteArray();
    }
    sql.update(
        "INSERT INTO note_history(note_id,revision,title,body,created_at,body_gzip) VALUES(?,?,?,?,?,?)",
        old.get("id"),
        old.get("revision"),
        old.get("title"),
        compressed == null ? body : "",
        now,
        compressed);
  }

  static String body(Map<String, Object> row) {
    if (!(row.get("body_gzip") instanceof byte[] data)) return Database.text(row, "body");
    try (var input = new GZIPInputStream(new ByteArrayInputStream(data))) {
      // 正文限制为一百万个 UTF-16 单元，每单元至多三个 UTF-8 字节。
      byte[] bytes = input.readNBytes(3_000_001);
      if (bytes.length > 3_000_000) throw new IOException("Invalid history size");
      return new String(bytes, StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new UncheckedIOException("Cannot read note history", e);
    }
  }
}
