package cyou.jujube.analytics;

import static org.junit.jupiter.api.Assertions.*;

import cyou.jujube.config.CloneProperties;
import cyou.jujube.config.OperationsProperties;
import cyou.jujube.config.RuntimeConfig;
import cyou.jujube.operations.BackupRestore;
import cyou.jujube.operations.BackupService;
import cyou.jujube.operations.Maintenance;
import cyou.jujube.operations.RuntimeStatus;
import cyou.jujube.quota.RateLimits;
import cyou.jujube.storage.Database;
import cyou.jujube.storage.SchemaMigrations;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

/** 验证隐私优先访问统计、离线省市解析、每日随机盐轮换清理、管理员排除、防刷及备份恢复闭环。 */
class VisitAnalyticsTest {
  private static final String DESKTOP_UA =
      "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36";
  private static final String MOBILE_UA =
      "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 Mobile/15E148 Safari/604.1";

  @TempDir Path root;
  Database db;
  CloneProperties props;
  IpRegionResolver resolver;
  MutableClock clock;
  VisitAnalyticsService service;

  @BeforeEach
  void setup() throws Exception {
    SecurityContextHolder.clearContext();
    props = bindProps(Map.of());
    db = new Database(RuntimeConfig.sqlite(root.resolve("app.db").toString()), props);
    resolver = new IpRegionResolver(props);
    // 北京时间 2026-12-03 10:00:00
    clock = new MutableClock(Instant.parse("2026-12-03T02:00:00Z"));
    service = new VisitAnalyticsService(db, clock, new RateLimits(db, clock), resolver, props);
  }

  @AfterEach
  void tearDown() {
    SecurityContextHolder.clearContext();
    if (resolver != null) resolver.close();
  }

  private CloneProperties bindProps(Map<String, Object> extra) {
    var map = new java.util.LinkedHashMap<String, Object>();
    map.put("clone.data-dir", root.toString());
    map.put("clone.daily-budget-cny", "2");
    map.put("clone.lifetime-notify-cny", "5");
    map.put("clone.master-key", Base64.getEncoder().encodeToString(new byte[32]));
    map.put("clone.turnstile-hostname", "jujube.cyou");
    map.putAll(extra);
    return new Binder(new MapConfigurationPropertySource(map))
        .bind("clone", Bindable.of(CloneProperties.class))
        .get();
  }

  private MockHttpServletRequest visitRequest(String ip, String ua) {
    var req = new MockHttpServletRequest("POST", "/api/public/visit");
    req.setRemoteAddr(ip);
    req.setServerName("jujube.cyou");
    if (ua != null) req.addHeader("User-Agent", ua);
    req.addHeader("Sec-Fetch-Site", "same-origin");
    return req;
  }

  @Test
  void bundledIp2RegionResolvesChineseCitiesAndFallbacksCleanly() {
    assertTrue(resolver.loaded());
    assertEquals("bundled", resolver.source());

    var shenzhen = resolver.resolve("113.108.81.189");
    assertEquals("中国", shenzhen.country());
    assertEquals("广东", shenzhen.province());
    assertEquals("深圳", shenzhen.city());
    assertEquals(
        "广东 · 深圳",
        IpRegionResolver.cityLabel(shenzhen.country(), shenzhen.province(), shenzhen.city()));

    // 支持 IPv4-mapped IPv6
    var beijing = resolver.resolve("::ffff:202.106.0.20");
    assertEquals("中国", beijing.country());
    assertEquals("北京", beijing.province());
    assertEquals("北京", beijing.city());
    assertEquals(
        "北京", IpRegionResolver.cityLabel(beijing.country(), beijing.province(), beijing.city()));

    // 香港特别行政区无下级市，归一化为 香港
    var hk = resolver.resolve("202.45.84.58");
    assertEquals("中国", hk.country());
    assertEquals("香港", hk.province());
    assertEquals("香港", hk.city());

    // 内网、回环及纯 IPv6 安全降级为未知
    assertTrue(resolver.resolve("127.0.0.1").isUnknown());
    assertTrue(resolver.resolve("192.168.1.10").isUnknown());
    assertTrue(resolver.resolve("10.0.0.1").isUnknown());
    assertTrue(resolver.resolve("172.30.23.4").isUnknown());
    assertTrue(resolver.resolve("240e::1").isUnknown());

    // 兼容旧版 v2 (国家|0|省份|城市|ISP) 和新版 v3 (国家|省份|城市|ISP|ISO)
    assertEquals(
        new IpRegionResolver.Region("中国", "广东", "佛山"),
        IpRegionResolver.parseRaw("中国|广东省|佛山市|电信|CN"));
    assertEquals(
        new IpRegionResolver.Region("中国", "广东", "广州"),
        IpRegionResolver.parseRaw("中国|0|广东省|广州市|电信"));
  }

  @Test
  void dataDirAndExternalPathOverrideBundledIp2Region() throws Exception {
    Path bundled = Path.of("src/main/resources/ip2region/ip2region_v4.xdb");
    Path dataXdb = root.resolve("ip2region_v4.xdb");
    Files.copy(bundled, dataXdb);
    IpRegionResolver dataResolver = new IpRegionResolver(bindProps(Map.of()));
    try {
      assertTrue(dataResolver.loaded());
      assertEquals("data-dir", dataResolver.source());
    } finally {
      dataResolver.close();
    }

    Path externalXdb = root.resolve("custom.xdb");
    Files.copy(bundled, externalXdb);
    IpRegionResolver extResolver =
        new IpRegionResolver(bindProps(Map.of("clone.ip2region-path", externalXdb.toString())));
    try {
      assertTrue(extResolver.loaded());
      assertEquals("external", extResolver.source());
    } finally {
      extResolver.close();
    }
  }

  @Test
  @SuppressWarnings("unchecked")
  void recordsDailyDeduplicatedVisitsRegionsPagesDevicesAndReferrers() {
    // 访客 A（广东深圳桌面端，从 GitHub 落地主页后再看项目页）
    assertTrue(
        service.recordVisit(
            visitRequest("113.108.81.189", DESKTOP_UA),
            "home",
            "https://github.com/CEXpp/clone-me",
            true));
    assertTrue(
        service.recordVisit(
            visitRequest("113.108.81.189", DESKTOP_UA),
            "projects",
            "https://github.com/CEXpp/clone-me",
            false));
    // 访客 B（北京移动端，直接访问对话页）
    assertTrue(service.recordVisit(visitRequest("202.106.0.20", MOBILE_UA), "chat", "", true));

    Map<String, Object> overview = service.overview("7d");
    var summary = (Map<String, Map<String, Object>>) overview.get("summary");
    assertEquals(2L, summary.get("today").get("uv"));
    assertEquals(3L, summary.get("today").get("pv"));
    assertEquals(2L, summary.get("total").get("uv"));
    assertEquals(3L, summary.get("total").get("pv"));
    assertEquals("2026-12-03", summary.get("total").get("firstDay"));

    var devices = (Map<String, Object>) overview.get("devices");
    assertEquals(1L, devices.get("desktop"));
    assertEquals(1L, devices.get("mobile"));
    assertEquals(0L, devices.get("tablet"));

    var cities = (List<Map<String, Object>>) overview.get("cities");
    assertEquals(2, cities.size());
    assertTrue(
        cities.stream()
            .anyMatch(
                c ->
                    "广东 · 深圳".equals(c.get("label"))
                        && Long.valueOf(1L).equals(c.get("uv"))
                        && Long.valueOf(2L).equals(c.get("pv"))));
    assertTrue(
        cities.stream()
            .anyMatch(
                c ->
                    "北京".equals(c.get("label"))
                        && Long.valueOf(1L).equals(c.get("uv"))
                        && Long.valueOf(1L).equals(c.get("pv"))));

    var referrers = (List<Map<String, Object>>) overview.get("referrers");
    assertEquals(2, referrers.size());
    assertTrue(
        referrers.stream()
            .anyMatch(
                r -> "github.com".equals(r.get("host")) && Long.valueOf(1L).equals(r.get("pv"))));
    assertTrue(
        referrers.stream()
            .anyMatch(r -> "direct".equals(r.get("host")) && Long.valueOf(1L).equals(r.get("pv"))));

    // 确认 app.db 和 sessions.db 均不存储原始 IP
    assertEquals(
        0L,
        db.sessions()
            .queryForObject(
                "SELECT COUNT(*) FROM visit_daily_dedup WHERE visitor_key LIKE '%113.108%'",
                Long.class));
  }

  @Test
  @SuppressWarnings("unchecked")
  void rotatesDailySaltAndPurgesPreviousDayDedupWhileKeepingLongTermAggregates() {
    assertTrue(service.recordVisit(visitRequest("113.108.81.189", DESKTOP_UA), "home", "", true));
    String day1Salt =
        db.sessions()
            .queryForObject(
                "SELECT salt FROM visit_daily_salts WHERE day='2026-12-03'", String.class);
    assertNotNull(day1Salt);

    // 推进到北京时间次日 2026-12-04 01:00:00
    clock.set(Instant.parse("2026-12-03T17:00:00Z"));
    assertTrue(service.recordVisit(visitRequest("113.108.81.189", DESKTOP_UA), "home", "", true));
    String day2Salt =
        db.sessions()
            .queryForObject(
                "SELECT salt FROM visit_daily_salts WHERE day='2026-12-04'", String.class);
    assertNotNull(day2Salt);
    assertNotEquals(day1Salt, day2Salt);

    var emptyBeans = new StaticListableBeanFactory();
    var ops = new OperationsProperties(false, true, 0, 200, 200, 32, 3000, 20, 256);
    var maintenance =
        new Maintenance(
            db,
            props,
            clock,
            emptyBeans.getBeanProvider(JavaMailSender.class),
            ops,
            new RuntimeStatus(db, props, ops, new org.springframework.mock.env.MockEnvironment()));
    maintenance.clean();

    // 昨日随机盐与去重键已彻底销毁
    assertEquals(
        0L,
        db.sessions()
            .queryForObject(
                "SELECT COUNT(*) FROM visit_daily_salts WHERE day='2026-12-03'", Long.class));
    assertEquals(
        0L,
        db.sessions()
            .queryForObject(
                "SELECT COUNT(*) FROM visit_daily_dedup WHERE day='2026-12-03'", Long.class));
    // 当日去重键保留
    assertTrue(
        db.sessions()
                .queryForObject(
                    "SELECT COUNT(*) FROM visit_daily_dedup WHERE day='2026-12-04'", Long.class)
            > 0);

    // app.db 长期汇总完好保留两日合计
    var summary = (Map<String, Map<String, Object>>) service.overview("all").get("summary");
    assertEquals(1L, summary.get("today").get("uv"));
    assertEquals(2L, summary.get("total").get("uv"));
    assertEquals(2L, summary.get("total").get("pv"));
  }

  @Test
  void excludesAdminBotsCrossSiteInvalidPagesAndCapsDailyReferrerCardinality() {
    // 管理员身份自动排除
    SecurityContextHolder.getContext()
        .setAuthentication(
            new UsernamePasswordAuthenticationToken(
                "owner", null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
    assertFalse(service.recordVisit(visitRequest("113.108.81.189", DESKTOP_UA), "home", "", true));
    SecurityContextHolder.clearContext();

    // 爬虫与空 UA 忽略
    assertFalse(
        service.recordVisit(
            visitRequest("113.108.81.189", "Mozilla/5.0 (compatible; Googlebot/2.1)"),
            "home",
            "",
            true));
    assertFalse(
        service.recordVisit(
            visitRequest("113.108.81.189", "Mozilla/5.0 HeadlessChrome/131.0"), "home", "", true));
    assertFalse(service.recordVisit(visitRequest("113.108.81.189", ""), "home", "", true));

    // cross-site 伪造忽略
    var crossSite = visitRequest("113.108.81.189", DESKTOP_UA);
    crossSite.removeHeader("Sec-Fetch-Site");
    crossSite.addHeader("Sec-Fetch-Site", "cross-site");
    assertFalse(service.recordVisit(crossSite, "home", "", true));

    // 非白名单页面忽略
    assertFalse(service.recordVisit(visitRequest("113.108.81.189", DESKTOP_UA), "admin", "", true));
    assertEquals(0L, db.app().queryForObject("SELECT COUNT(*) FROM visit_daily_stats", Long.class));

    // 来源域名基数上限防护（每日最多 100 个，超出归并 other）
    for (int i = 0; i < 105; i++) {
      String ip = "113.108." + (i / 200) + "." + ((i % 200) + 1);
      assertTrue(
          service.recordVisit(
              visitRequest(ip, DESKTOP_UA), "home", "https://site" + i + ".example.com/a", true));
    }
    Long distinctHosts =
        db.app()
            .queryForObject(
                "SELECT COUNT(*) FROM visit_daily_referrers WHERE day='2026-12-03'", Long.class);
    assertEquals(101L, distinctHosts);
    Long otherPv =
        db.app()
            .queryForObject(
                "SELECT pv FROM visit_daily_referrers WHERE day='2026-12-03' AND host='other'",
                Long.class);
    assertEquals(5L, otherPv);
  }

  @Test
  void backupAndRestorePreservesLongTermAggregatesWithoutEphemeralDedupData() throws Exception {
    assertTrue(
        service.recordVisit(
            visitRequest("113.108.81.189", DESKTOP_UA), "home", "https://juejin.cn/post/1", true));
    var backupService = new BackupService(db, props, clock);
    var created = backupService.create();
    Path archive = backupService.archive(created.get("name").toString());

    // 确认归档内不含 sessions.db
    try (var zip = new ZipFile(archive.toFile())) {
      assertNull(zip.getEntry("sessions.db"));
      assertNotNull(zip.getEntry("app.db"));
    }

    Path restoredDir = root.resolve("restored-data");
    BackupRestore.restore(archive, restoredDir);
    var restoredDb =
        new JdbcTemplate(RuntimeConfig.sqlite(restoredDir.resolve("app.db").toString()));
    assertEquals(SchemaMigrations.VERSION, SchemaMigrations.version(restoredDb));
    assertEquals(
        1L,
        restoredDb.queryForObject(
            "SELECT uv FROM visit_daily_stats WHERE day='2026-12-03'", Long.class));
    assertEquals(
        "深圳",
        restoredDb.queryForObject(
            "SELECT city FROM visit_daily_regions WHERE day='2026-12-03'", String.class));
    // 确认 app.db 中不存在任何随机盐或去重表
    assertEquals(
        0L,
        restoredDb.queryForObject(
            "SELECT COUNT(*) FROM sqlite_master WHERE name IN ('visit_daily_salts','visit_daily_dedup')",
            Long.class));
  }

  static final class MutableClock extends Clock {
    private Instant instant;

    MutableClock(Instant initial) {
      this.instant = initial;
    }

    void set(Instant next) {
      this.instant = next;
    }

    @Override
    public ZoneOffset getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(java.time.ZoneId zone) {
      return Clock.fixed(instant, zone);
    }

    @Override
    public Instant instant() {
      return instant;
    }
  }
}
