package cyou.jujube.analytics;

import cyou.jujube.common.ApiException;
import cyou.jujube.config.CloneProperties;
import cyou.jujube.quota.RateLimits;
import cyou.jujube.security.Crypto;
import cyou.jujube.security.RequestFilter;
import cyou.jujube.storage.Database;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

/**
 * 隐私优先的站内访问统计服务。
 *
 * <p>长期汇总表存放在 app.db（随备份保留），仅含宏观计数；当日随机盐与去重键存放在 sessions.db（排除备份，次日由 Maintenance 自动清空）。绝不落盘原始
 * IP、绝不关联访客聊天内容，并自动跳过已登录管理员访问。
 */
@Service
public class VisitAnalyticsService {
  private static final Logger LOG = LoggerFactory.getLogger(VisitAnalyticsService.class);
  private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
  private static final int MAX_DAILY_REFERRERS = 100;
  private static final Set<String> VALID_PAGES =
      Set.of("home", "overview", "projects", "experience", "contact", "chat");
  private static final Pattern HOST_PATTERN = Pattern.compile("^[a-z0-9.-]{1,128}$");
  private static final Pattern BOT_PATTERN =
      Pattern.compile(
          "bot|spider|crawler|slurp|mediapartners|headless|phantom|selenium|puppeteer|playwright|curl/|wget/|python-requests|python-urllib|go-http-client|java/|apache-httpclient|okhttp|scrapy|lighthouse|pagespeed|pingdom|uptimerobot|monitoring|healthcheck|check_http|zgrab|masscan|nmap",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern TABLET_PATTERN =
      Pattern.compile("ipad|tablet|playbook|silk|(android(?!.*mobile))", Pattern.CASE_INSENSITIVE);
  private static final Pattern MOBILE_PATTERN =
      Pattern.compile(
          "mobile|iphone|ipod|android|blackberry|iemobile|opera mini|windows phone",
          Pattern.CASE_INSENSITIVE);

  private final Database db;
  private final Clock clock;
  private final RateLimits limits;
  private final IpRegionResolver resolver;
  private final CloneProperties props;

  public VisitAnalyticsService(
      Database db,
      Clock clock,
      RateLimits limits,
      IpRegionResolver resolver,
      CloneProperties props) {
    this.db = db;
    this.clock = clock;
    this.limits = limits;
    this.resolver = resolver;
    this.props = props;
  }

  /** 记录一次公开页浏览。所有过滤、限流或底层存储异常均静默处理，永不影响访客浏览体验。 */
  public boolean recordVisit(
      HttpServletRequest request, String page, String referrer, boolean landing) {
    if (isAdminAuthenticated()) return false;
    String fetchSite = request.getHeader("Sec-Fetch-Site");
    if (fetchSite != null && "cross-site".equalsIgnoreCase(fetchSite.trim())) return false;
    String ua = request.getHeader("User-Agent");
    if (isIgnoredUserAgent(ua)) return false;
    if (page == null || !VALID_PAGES.contains(page)) return false;
    String remoteIp = request.getRemoteAddr();
    if (remoteIp == null || remoteIp.isBlank()) return false;
    try {
      limits.require("visit", RequestFilter.ipHash(request), 60, Duration.ofMinutes(1).toMillis());
    } catch (ApiException ex) {
      return false;
    }
    String device = classifyDevice(ua);
    String refHost = landing ? normalizeReferrer(referrer, request.getServerName()) : "";
    IpRegionResolver.Region region = resolver.resolve(remoteIp);
    String day = today();
    try {
      DedupResult dedup = markDailyDedup(day, remoteIp, ua, region, page, refHost);
      writeAggregates(day, region, page, device, refHost, dedup);
      return true;
    } catch (Exception ex) {
      LOG.warn("stage=ANALYTICS event=RECORD_FAILED errorType={}", ex.getClass().getSimpleName());
      return false;
    }
  }

  /** 为管理员后台生成指定时间窗口（today / 7d / 30d / all）的统计概览。 */
  public Map<String, Object> overview(String rawRange) {
    String range = normalizeRange(rawRange);
    LocalDate todayDate = LocalDate.now(clock.withZone(SHANGHAI));
    String todayDay = todayDate.toString();
    String day7 = todayDate.minusDays(6).toString();
    String day30 = todayDate.minusDays(29).toString();
    String startDay =
        switch (range) {
          case "today" -> todayDay;
          case "7d" -> day7;
          case "30d" -> day30;
          default -> null;
        };

    Map<String, Object> result = new LinkedHashMap<>();
    result.put(
        "summary",
        Map.of(
            "today", sumPeriod(todayDay),
            "last7d", sumPeriod(day7),
            "last30d", sumPeriod(day30),
            "total", sumTotal()));
    result.put("trend", buildTrend(range, todayDate, startDay));
    result.put("cities", queryCities(startDay));
    result.put("provinces", queryProvinces(startDay));
    result.put("pages", queryPages(startDay));
    result.put("devices", queryDevices(startDay));
    result.put("referrers", queryReferrers(startDay));
    result.put(
        "meta",
        Map.of(
            "range",
            range,
            "today",
            todayDay,
            "ipDbLoaded",
            resolver.loaded(),
            "ipDbSource",
            resolver.source()));
    return result;
  }

  private record DedupResult(
      boolean newSite, boolean newRegion, boolean newPage, boolean newReferrer) {}

  private DedupResult markDailyDedup(
      String day,
      String rawIp,
      String ua,
      IpRegionResolver.Region region,
      String page,
      String refHost) {
    return db.sessionTransaction(
        sql -> {
          sql.update(
              "INSERT OR IGNORE INTO visit_daily_salts(day,salt) VALUES(?,?)", day, Crypto.token());
          String salt =
              sql.queryForObject(
                  "SELECT salt FROM visit_daily_salts WHERE day=?", String.class, day);
          String visitorKey = Crypto.hmacSha256(salt, rawIp + "\n" + normalizeUaForKey(ua));
          boolean newSite = markScope(sql, day, "site", visitorKey);
          String regionScope =
              "region:" + region.country() + "|" + region.province() + "|" + region.city();
          boolean newRegion = markScope(sql, day, regionScope, visitorKey);
          boolean newPage = markScope(sql, day, "page:" + page, visitorKey);
          boolean newRef = !refHost.isEmpty() && markScope(sql, day, "ref:" + refHost, visitorKey);
          return new DedupResult(newSite, newRegion, newPage, newRef);
        });
  }

  private static boolean markScope(JdbcTemplate sql, String day, String scope, String visitorKey) {
    return sql.update(
            "INSERT OR IGNORE INTO visit_daily_dedup(day,scope,visitor_key) VALUES(?,?,?)",
            day,
            scope,
            visitorKey)
        == 1;
  }

  private void writeAggregates(
      String day,
      IpRegionResolver.Region region,
      String page,
      String device,
      String refHost,
      DedupResult dedup) {
    int siteUv = dedup.newSite() ? 1 : 0;
    int desktopUv = dedup.newSite() && "desktop".equals(device) ? 1 : 0;
    int mobileUv = dedup.newSite() && "mobile".equals(device) ? 1 : 0;
    int tabletUv = dedup.newSite() && "tablet".equals(device) ? 1 : 0;
    int regionUv = dedup.newRegion() ? 1 : 0;
    int pageUv = dedup.newPage() ? 1 : 0;
    int refUv = dedup.newReferrer() ? 1 : 0;

    db.transaction(
        sql -> {
          sql.update(
              """
              INSERT INTO visit_daily_stats(day,pv,uv,desktop_uv,mobile_uv,tablet_uv)
              VALUES(?,1,?,?,?,?)
              ON CONFLICT(day) DO UPDATE SET
                pv = pv + 1,
                uv = uv + excluded.uv,
                desktop_uv = desktop_uv + excluded.desktop_uv,
                mobile_uv = mobile_uv + excluded.mobile_uv,
                tablet_uv = tablet_uv + excluded.tablet_uv
              """,
              day,
              siteUv,
              desktopUv,
              mobileUv,
              tabletUv);

          sql.update(
              """
              INSERT INTO visit_daily_regions(day,country,province,city,pv,uv)
              VALUES(?,?,?,?,1,?)
              ON CONFLICT(day,country,province,city) DO UPDATE SET
                pv = pv + 1,
                uv = uv + excluded.uv
              """,
              day,
              region.country(),
              region.province(),
              region.city(),
              regionUv);

          sql.update(
              """
              INSERT INTO visit_daily_pages(day,page,pv,uv)
              VALUES(?,?,1,?)
              ON CONFLICT(day,page) DO UPDATE SET
                pv = pv + 1,
                uv = uv + excluded.uv
              """,
              day,
              page,
              pageUv);

          if (!refHost.isEmpty()) {
            String bucket = resolveReferrerBucket(sql, day, refHost);
            sql.update(
                """
                INSERT INTO visit_daily_referrers(day,host,pv,uv)
                VALUES(?,?,1,?)
                ON CONFLICT(day,host) DO UPDATE SET
                  pv = pv + 1,
                  uv = uv + excluded.uv
                """,
                day,
                bucket,
                refUv);
          }
          return null;
        });
  }

  private static String resolveReferrerBucket(JdbcTemplate sql, String day, String host) {
    if ("direct".equals(host) || "other".equals(host)) return host;
    Long exists =
        sql.queryForObject(
            "SELECT COUNT(*) FROM visit_daily_referrers WHERE day=? AND host=?",
            Long.class,
            day,
            host);
    if (exists != null && exists > 0) return host;
    Long distinct =
        sql.queryForObject(
            "SELECT COUNT(*) FROM visit_daily_referrers WHERE day=?", Long.class, day);
    return distinct != null && distinct >= MAX_DAILY_REFERRERS ? "other" : host;
  }

  private Map<String, Object> sumPeriod(String sinceDay) {
    Map<String, Object> row =
        db.app()
            .queryForMap(
                "SELECT COALESCE(SUM(uv),0) AS uv, COALESCE(SUM(pv),0) AS pv FROM visit_daily_stats WHERE day>=?",
                sinceDay);
    return Map.of("uv", Database.number(row, "uv"), "pv", Database.number(row, "pv"));
  }

  private Map<String, Object> sumTotal() {
    Map<String, Object> row =
        db.app()
            .queryForMap(
                "SELECT COALESCE(SUM(uv),0) AS uv, COALESCE(SUM(pv),0) AS pv, COALESCE(MIN(day),'') AS first_day FROM visit_daily_stats");
    return Map.of(
        "uv",
        Database.number(row, "uv"),
        "pv",
        Database.number(row, "pv"),
        "firstDay",
        Database.text(row, "first_day"));
  }

  private List<Map<String, Object>> buildTrend(String range, LocalDate todayDate, String startDay) {
    List<Map<String, Object>> rows =
        startDay == null
            ? db.app().queryForList("SELECT day, uv, pv FROM visit_daily_stats ORDER BY day ASC")
            : db.app()
                .queryForList(
                    "SELECT day, uv, pv FROM visit_daily_stats WHERE day>=? ORDER BY day ASC",
                    startDay);
    if ("all".equals(range)) {
      List<Map<String, Object>> items = new ArrayList<>(rows.size());
      for (var row : rows) {
        items.add(
            Map.of(
                "day",
                Database.text(row, "day"),
                "uv",
                Database.number(row, "uv"),
                "pv",
                Database.number(row, "pv")));
      }
      return items;
    }
    Map<String, Map<String, Object>> byDay = new LinkedHashMap<>();
    for (var row : rows) byDay.put(Database.text(row, "day"), row);
    int span = "today".equals(range) ? 1 : ("30d".equals(range) ? 30 : 7);
    List<Map<String, Object>> series = new ArrayList<>(span);
    for (int offset = span - 1; offset >= 0; offset--) {
      String day = todayDate.minusDays(offset).toString();
      Map<String, Object> row = byDay.get(day);
      series.add(
          Map.of(
              "day",
              day,
              "uv",
              row == null ? 0L : Database.number(row, "uv"),
              "pv",
              row == null ? 0L : Database.number(row, "pv")));
    }
    return series;
  }

  private List<Map<String, Object>> queryCities(String startDay) {
    List<Map<String, Object>> rows =
        startDay == null
            ? db.app()
                .queryForList(
                    "SELECT country, province, city, SUM(uv) AS uv, SUM(pv) AS pv FROM visit_daily_regions GROUP BY country, province, city ORDER BY uv DESC, pv DESC, city ASC LIMIT 50")
            : db.app()
                .queryForList(
                    "SELECT country, province, city, SUM(uv) AS uv, SUM(pv) AS pv FROM visit_daily_regions WHERE day>=? GROUP BY country, province, city ORDER BY uv DESC, pv DESC, city ASC LIMIT 50",
                    startDay);
    List<Map<String, Object>> items = new ArrayList<>(rows.size());
    for (var row : rows) {
      String country = Database.text(row, "country");
      String province = Database.text(row, "province");
      String city = Database.text(row, "city");
      items.add(
          Map.of(
              "country",
              country,
              "province",
              province,
              "city",
              city,
              "label",
              IpRegionResolver.cityLabel(country, province, city),
              "uv",
              Database.number(row, "uv"),
              "pv",
              Database.number(row, "pv")));
    }
    return items;
  }

  private List<Map<String, Object>> queryProvinces(String startDay) {
    List<Map<String, Object>> rows =
        startDay == null
            ? db.app()
                .queryForList(
                    "SELECT country, province, SUM(uv) AS uv, SUM(pv) AS pv FROM visit_daily_regions GROUP BY country, province")
            : db.app()
                .queryForList(
                    "SELECT country, province, SUM(uv) AS uv, SUM(pv) AS pv FROM visit_daily_regions WHERE day>=? GROUP BY country, province",
                    startDay);
    // 合并海外同国家多省份记录，按“中国看省份、海外看国家”清晰汇总。
    Map<String, long[]> merged = new LinkedHashMap<>();
    Map<String, String[]> keys = new LinkedHashMap<>();
    for (var row : rows) {
      String country = Database.text(row, "country");
      String province = Database.text(row, "province");
      String label = IpRegionResolver.provinceLabel(country, province);
      long uv = Database.number(row, "uv");
      long pv = Database.number(row, "pv");
      merged.compute(
          label,
          (k, acc) -> acc == null ? new long[] {uv, pv} : new long[] {acc[0] + uv, acc[1] + pv});
      keys.putIfAbsent(label, new String[] {country, "中国".equals(country) ? province : ""});
    }
    List<Map<String, Object>> items = new ArrayList<>(merged.size());
    merged.entrySet().stream()
        .sorted(
            (a, b) -> {
              int cmp = Long.compare(b.getValue()[0], a.getValue()[0]);
              if (cmp != 0) return cmp;
              cmp = Long.compare(b.getValue()[1], a.getValue()[1]);
              return cmp != 0 ? cmp : a.getKey().compareTo(b.getKey());
            })
        .limit(50)
        .forEach(
            entry -> {
              String[] meta = keys.get(entry.getKey());
              items.add(
                  Map.of(
                      "country",
                      meta[0],
                      "province",
                      meta[1],
                      "label",
                      entry.getKey(),
                      "uv",
                      entry.getValue()[0],
                      "pv",
                      entry.getValue()[1]));
            });
    return items;
  }

  private List<Map<String, Object>> queryPages(String startDay) {
    List<Map<String, Object>> rows =
        startDay == null
            ? db.app()
                .queryForList(
                    "SELECT page, SUM(uv) AS uv, SUM(pv) AS pv FROM visit_daily_pages GROUP BY page ORDER BY pv DESC, uv DESC, page ASC")
            : db.app()
                .queryForList(
                    "SELECT page, SUM(uv) AS uv, SUM(pv) AS pv FROM visit_daily_pages WHERE day>=? GROUP BY page ORDER BY pv DESC, uv DESC, page ASC",
                    startDay);
    List<Map<String, Object>> items = new ArrayList<>(rows.size());
    for (var row : rows) {
      items.add(
          Map.of(
              "page",
              Database.text(row, "page"),
              "uv",
              Database.number(row, "uv"),
              "pv",
              Database.number(row, "pv")));
    }
    return items;
  }

  private Map<String, Object> queryDevices(String startDay) {
    Map<String, Object> row =
        startDay == null
            ? db.app()
                .queryForMap(
                    "SELECT COALESCE(SUM(desktop_uv),0) AS desktop, COALESCE(SUM(mobile_uv),0) AS mobile, COALESCE(SUM(tablet_uv),0) AS tablet FROM visit_daily_stats")
            : db.app()
                .queryForMap(
                    "SELECT COALESCE(SUM(desktop_uv),0) AS desktop, COALESCE(SUM(mobile_uv),0) AS mobile, COALESCE(SUM(tablet_uv),0) AS tablet FROM visit_daily_stats WHERE day>=?",
                    startDay);
    return Map.of(
        "desktop",
        Database.number(row, "desktop"),
        "mobile",
        Database.number(row, "mobile"),
        "tablet",
        Database.number(row, "tablet"));
  }

  private List<Map<String, Object>> queryReferrers(String startDay) {
    List<Map<String, Object>> rows =
        startDay == null
            ? db.app()
                .queryForList(
                    "SELECT host, SUM(uv) AS uv, SUM(pv) AS pv FROM visit_daily_referrers GROUP BY host ORDER BY uv DESC, pv DESC, host ASC LIMIT 15")
            : db.app()
                .queryForList(
                    "SELECT host, SUM(uv) AS uv, SUM(pv) AS pv FROM visit_daily_referrers WHERE day>=? GROUP BY host ORDER BY uv DESC, pv DESC, host ASC LIMIT 15",
                    startDay);
    List<Map<String, Object>> items = new ArrayList<>(rows.size());
    for (var row : rows) {
      items.add(
          Map.of(
              "host",
              Database.text(row, "host"),
              "uv",
              Database.number(row, "uv"),
              "pv",
              Database.number(row, "pv")));
    }
    return items;
  }

  private String today() {
    return LocalDate.now(clock.withZone(SHANGHAI)).toString();
  }

  private static boolean isAdminAuthenticated() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    return auth != null
        && auth.getAuthorities().stream()
            .anyMatch(granted -> "ROLE_ADMIN".equals(granted.getAuthority()));
  }

  static boolean isIgnoredUserAgent(String ua) {
    if (ua == null || ua.isBlank() || ua.length() > 512) return true;
    return BOT_PATTERN.matcher(ua).find();
  }

  static String classifyDevice(String ua) {
    if (TABLET_PATTERN.matcher(ua).find()) return "tablet";
    if (MOBILE_PATTERN.matcher(ua).find()) return "mobile";
    return "desktop";
  }

  private static String normalizeUaForKey(String ua) {
    String trimmed = ua.trim();
    return trimmed.length() > 256 ? trimmed.substring(0, 256) : trimmed;
  }

  /** 访客界面只返回国家或省级标签，使用与访问统计相同的本地数据库。 */
  public String regionLabel(String remoteAddress) {
    var region = resolver.resolve(remoteAddress);
    return IpRegionResolver.provinceLabel(region.country(), region.province());
  }

  String normalizeReferrer(String referrer, String serverName) {
    if (referrer == null || referrer.isBlank()) return "direct";
    String raw = referrer.trim();
    if (raw.length() > 2048) raw = raw.substring(0, 2048);
    try {
      URI uri = URI.create(raw);
      String scheme = uri.getScheme();
      if (scheme == null
          || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))) {
        return "direct";
      }
      String host = uri.getHost();
      if (host == null || host.isBlank()) return "direct";
      host = host.toLowerCase(Locale.ROOT);
      if (host.startsWith("www.") && host.length() > 4) host = host.substring(4);
      if (!HOST_PATTERN.matcher(host).matches() || !host.contains(".")) return "direct";
      if (isSelfHost(host, serverName)) return "direct";
      return host;
    } catch (IllegalArgumentException ex) {
      return "direct";
    }
  }

  private boolean isSelfHost(String host, String serverName) {
    if ("localhost".equals(host) || "127.0.0.1".equals(host)) return true;
    if (serverName != null && !serverName.isBlank()) {
      String own = serverName.trim().toLowerCase(Locale.ROOT);
      if (own.startsWith("www.") && own.length() > 4) own = own.substring(4);
      if (host.equals(own)) return true;
    }
    if (props != null
        && props.turnstileHostname() != null
        && !props.turnstileHostname().isBlank()) {
      String configured = props.turnstileHostname().trim().toLowerCase(Locale.ROOT);
      if (configured.startsWith("www.") && configured.length() > 4) {
        configured = configured.substring(4);
      }
      if (host.equals(configured)) return true;
    }
    return false;
  }

  private static String normalizeRange(String raw) {
    if (raw == null) return "7d";
    return switch (raw.trim().toLowerCase(Locale.ROOT)) {
      case "today", "7d", "30d", "all" -> raw.trim().toLowerCase(Locale.ROOT);
      default -> "7d";
    };
  }
}
