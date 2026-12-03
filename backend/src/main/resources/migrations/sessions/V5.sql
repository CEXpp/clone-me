-- 当日访问去重临时状态：随 sessions.db 排除在备份之外，跨北京时间零点后由 Maintenance.clean() 自动清空。
CREATE TABLE visit_daily_salts(
  day TEXT PRIMARY KEY,
  salt TEXT NOT NULL
);
CREATE TABLE visit_daily_dedup(
  day TEXT NOT NULL,
  scope TEXT NOT NULL,
  visitor_key TEXT NOT NULL,
  PRIMARY KEY(day, scope, visitor_key)
);
CREATE INDEX idx_visit_dedup_day ON visit_daily_dedup(day);
