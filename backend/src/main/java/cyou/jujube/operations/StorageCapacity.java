package cyou.jujube.operations;

import cyou.jujube.common.ApiException;
import cyou.jujube.config.*;
import cyou.jujube.storage.Database;
import java.io.IOException;
import java.nio.file.*;

/** 数据库页与备份原件分开核算，不对用户历史或原件执行自动清理。 */
public record StorageCapacity(Database db, CloneProperties props, OperationsProperties limits) {
  private static final long MIB = 1024L * 1024;
  static final long BACKUP_LIMIT = 500 * MIB;

  public record Usage(
      long notes,
      long history,
      long index,
      long assets,
      long originals,
      long database,
      long databaseLimit,
      long originalLimit,
      long backupEstimate,
      long backupLimit,
      boolean warning) {}

  private long scalar(String sql) {
    return db.app().queryForObject(sql, Long.class);
  }

  private long database() {
    return scalar(
        "SELECT (page_count-freelist_count)*page_size FROM pragma_page_count,pragma_freelist_count,pragma_page_size");
  }

  public void checkWrite(long incoming) {
    if (database() >= limits.maxDatabaseMb() * MIB)
      throw ApiException.unavailable("DATABASE_CAPACITY_REACHED", "数据库达到容量上限，请核对备份与系统状态");
    try {
      if (Files.getFileStore(props.root()).getUsableSpace() - incoming
          < limits.minFreeDiskMb() * MIB)
        throw ApiException.unavailable("DISK_SPACE_LOW", "可用磁盘不足，请检查备份与系统状态");
    } catch (IOException ex) {
      throw ApiException.unavailable("STORAGE_UNAVAILABLE", "无法访问存储目录");
    }
  }

  private long originals() throws IOException {
    Path sources = props.root().resolve("sources");
    if (Files.notExists(sources)) return 0;
    long total = 0;
    try (var files = Files.list(sources)) {
      for (Path path :
          files.filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)).toList())
        total += Files.size(path);
    }
    return total;
  }

  private long assets() {
    return scalar("SELECT COALESCE(SUM(bytes),0) FROM note_assets");
  }

  public void checkOriginal(long incoming) throws IOException {
    checkWrite(incoming);
    if (assets() + originals() + incoming > limits.maxSourceMb() * MIB)
      throw ApiException.badRequest("SOURCE_CAPACITY_REACHED", "附件和原始资料总量超过上限，请检查备份与系统状态");
  }

  public Usage usage() throws IOException {
    long database = database(), assets = assets(), originals = originals();
    long notes =
        scalar(
            "SELECT COALESCE(SUM(octet_length(body)+octet_length(plain_text)+octet_length(title)),0) FROM notes");
    long history =
        scalar(
            "SELECT COALESCE(SUM(octet_length(body)+octet_length(title)+COALESCE(length(body_gzip),0)),0) FROM note_history");
    long index =
        scalar(
                "SELECT COALESCE(SUM(octet_length(content)+octet_length(terms)+octet_length(context_text)+COALESCE(length(embedding),0)),0) FROM note_chunks")
            + scalar(
                "SELECT COALESCE(SUM(octet_length(content)+octet_length(heading_path)),0) FROM note_chunk_parents");
    // 页数还含其他表和 FTS，脱敏快照大小以实际备份校验为准。
    long total = database + assets + originals,
        dbLimit = limits.maxDatabaseMb() * MIB,
        fileLimit = limits.maxSourceMb() * MIB;
    return new Usage(
        notes,
        history,
        index,
        assets,
        originals,
        database,
        dbLimit,
        fileLimit,
        total,
        BACKUP_LIMIT,
        total >= BACKUP_LIMIT * 0.8
            || database >= dbLimit * 0.8
            || assets + originals >= fileLimit * 0.8);
  }
}
