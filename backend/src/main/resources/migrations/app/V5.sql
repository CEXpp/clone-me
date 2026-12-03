-- 长期保留的匿名访问统计汇总表：仅存按日宏观计数，不存原始 IP、哈希、随机盐或单用户记录。
CREATE TABLE visit_daily_stats(
  day TEXT PRIMARY KEY,
  pv INTEGER NOT NULL DEFAULT 0,
  uv INTEGER NOT NULL DEFAULT 0,
  desktop_uv INTEGER NOT NULL DEFAULT 0,
  mobile_uv INTEGER NOT NULL DEFAULT 0,
  tablet_uv INTEGER NOT NULL DEFAULT 0
);
CREATE TABLE visit_daily_regions(
  day TEXT NOT NULL,
  country TEXT NOT NULL,
  province TEXT NOT NULL,
  city TEXT NOT NULL,
  pv INTEGER NOT NULL DEFAULT 0,
  uv INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY(day, country, province, city)
);
CREATE INDEX idx_visit_regions_day ON visit_daily_regions(day);
CREATE TABLE visit_daily_pages(
  day TEXT NOT NULL,
  page TEXT NOT NULL,
  pv INTEGER NOT NULL DEFAULT 0,
  uv INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY(day, page)
);
CREATE TABLE visit_daily_referrers(
  day TEXT NOT NULL,
  host TEXT NOT NULL,
  pv INTEGER NOT NULL DEFAULT 0,
  uv INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY(day, host)
);
