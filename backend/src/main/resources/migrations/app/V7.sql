-- 旧版标题和正文保持原样。只有新写入且压缩有收益的历史使用 BLOB。
ALTER TABLE note_history ADD COLUMN body_gzip BLOB;
ALTER TABLE notes ADD COLUMN index_queued_at INTEGER NOT NULL DEFAULT 0;
CREATE INDEX idx_notes_time ON notes(updated_at DESC,id DESC);
CREATE INDEX idx_notes_section_time ON notes(section_id,updated_at DESC,id DESC);
CREATE INDEX idx_notes_shared_time ON notes(updated_at DESC,id DESC) WHERE knowledge=1 AND deleted=0;
UPDATE notes SET indexed_revision=0,index_error='',index_queued_at=unixepoch()*1000
WHERE knowledge=1 AND deleted=0;
