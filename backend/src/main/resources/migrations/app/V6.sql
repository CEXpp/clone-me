-- 仅供管理员搜索。独立整数键保证 VACUUM 后仍能定位同一篇笔记，不复制正文。
CREATE TABLE admin_note_keys (seq INTEGER PRIMARY KEY, note_id TEXT NOT NULL UNIQUE);
-- @statement
CREATE VIRTUAL TABLE admin_notes_fts USING fts5(
    value, tokenize='trigram', content='', contentless_delete=1, detail=none
);
-- @statement
INSERT INTO admin_note_keys(note_id) SELECT id FROM notes;
-- @statement
INSERT INTO admin_notes_fts(rowid,value)
SELECT k.seq,n.title||char(10)||n.plain_text FROM notes n JOIN admin_note_keys k ON k.note_id=n.id;
-- @statement
CREATE TRIGGER admin_notes_insert AFTER INSERT ON notes BEGIN
    INSERT INTO admin_note_keys(note_id) VALUES(new.id);
    INSERT INTO admin_notes_fts(rowid,value)
        SELECT seq,new.title||char(10)||new.plain_text FROM admin_note_keys WHERE note_id=new.id;
END;
-- @statement
CREATE TRIGGER admin_notes_update AFTER UPDATE OF title,plain_text ON notes
WHEN old.title!=new.title OR old.plain_text!=new.plain_text BEGIN
    DELETE FROM admin_notes_fts WHERE rowid=(SELECT seq FROM admin_note_keys WHERE note_id=old.id);
    INSERT INTO admin_notes_fts(rowid,value)
        SELECT seq,new.title||char(10)||new.plain_text FROM admin_note_keys WHERE note_id=new.id;
END;
-- @statement
CREATE TRIGGER admin_notes_delete AFTER DELETE ON notes BEGIN
    DELETE FROM admin_notes_fts WHERE rowid=(SELECT seq FROM admin_note_keys WHERE note_id=old.id);
    DELETE FROM admin_note_keys WHERE note_id=old.id;
END;
