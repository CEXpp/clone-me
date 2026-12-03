package cyou.jujube.analytics;

import cyou.jujube.config.CloneProperties;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;
import org.lionsoul.ip2region.xdb.LongByteArray;
import org.lionsoul.ip2region.xdb.Searcher;
import org.lionsoul.ip2region.xdb.Version;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * 基于本地离线 ip2region (.xdb) 将 IPv4 地址即时解析为粗粒度国家/省份/城市，不依赖外部接口、不记录原始 IP。
 *
 * <p>加载优先级：显式配置路径（CLONE_IP2REGION_PATH）→ 数据目录外挂文件（${CLONE_DATA_DIR}/ip2region_v4.xdb）→ JAR
 * 内置默认库。全量读入内存缓冲区以实现无锁、微秒级、零磁盘 IO 查询；不可用时平滑降级为“未知”。
 */
@Component
public class IpRegionResolver {
  private static final Logger LOG = LoggerFactory.getLogger(IpRegionResolver.class);
  private static final String BUNDLED_RESOURCE = "ip2region/ip2region_v4.xdb";
  private static final String UNKNOWN = "未知";
  private static final Set<String> PLACEHOLDERS =
      Set.of("", "0", "reserved", "unknown", "null", "n/a", "内网ip", "未知");

  public record Region(String country, String province, String city) {
    public static final Region UNKNOWN_REGION = new Region(UNKNOWN, UNKNOWN, UNKNOWN);

    public boolean isUnknown() {
      return UNKNOWN.equals(country);
    }
  }

  private final Searcher searcher;
  private final String source;

  @Autowired
  public IpRegionResolver(CloneProperties props) {
    Loaded loaded = initialize(props);
    this.searcher = loaded.searcher();
    this.source = loaded.source();
  }

  IpRegionResolver(Searcher searcher, String source) {
    this.searcher = searcher;
    this.source = source;
  }

  public boolean loaded() {
    return searcher != null;
  }

  public String source() {
    return source;
  }

  /** 将客户端连接地址解析为粗粒度地域；回环、内网、IPv6 或无法识别的输入均安全返回未知。 */
  public Region resolve(String rawIp) {
    if (searcher == null || rawIp == null || rawIp.isBlank()) return Region.UNKNOWN_REGION;
    String ip = normalizeIpv4(rawIp);
    if (ip == null || isNonPublicIpv4(ip)) return Region.UNKNOWN_REGION;
    try {
      return parseRaw(searcher.search(ip));
    } catch (Exception ex) {
      return Region.UNKNOWN_REGION;
    }
  }

  @PreDestroy
  public void close() {
    if (searcher != null) {
      try {
        searcher.close();
      } catch (IOException ignored) {
        // 进程关闭阶段忽略关闭异常。
      }
    }
  }

  public static String cityLabel(String country, String province, String city) {
    if (UNKNOWN.equals(country)) return UNKNOWN;
    if ("中国".equals(country)) {
      if (UNKNOWN.equals(province)) return "中国";
      if (UNKNOWN.equals(city) || province.equals(city)) return province;
      return province + " · " + city;
    }
    if (!UNKNOWN.equals(city) && !city.equals(country)) return country + " · " + city;
    if (!UNKNOWN.equals(province) && !province.equals(country)) return country + " · " + province;
    return country;
  }

  public static String provinceLabel(String country, String province) {
    if (UNKNOWN.equals(country)) return UNKNOWN;
    if ("中国".equals(country)) return UNKNOWN.equals(province) ? "中国" : province;
    return country;
  }

  /** 解析 ip2region 输出字符串，兼容 v3（国家|省份|城市|ISP|ISO）与旧版 v2（国家|0|省份|城市|ISP）并舍弃 ISP。 */
  public static Region parseRaw(String raw) {
    if (raw == null || raw.isBlank()) return Region.UNKNOWN_REGION;
    String[] parts = raw.split("\\|", -1);
    if (parts.length < 3) return Region.UNKNOWN_REGION;
    String countryRaw = parts[0];
    String provinceRaw;
    String cityRaw;
    if (parts.length == 5
        && "0".equals(parts[1].trim())
        && !"0".equals(parts[2].trim())
        && !isIsoOrZero(parts[4].trim())) {
      provinceRaw = parts[2];
      cityRaw = parts[3];
    } else {
      provinceRaw = parts[1];
      cityRaw = parts[2];
    }
    String country = cleanField(countryRaw);
    if (country.isEmpty()) return Region.UNKNOWN_REGION;
    String province = cleanField(provinceRaw);
    String city = cleanField(cityRaw);
    if ("中国".equals(country)) {
      province = normalizeChinaProvince(province);
      city = normalizeChinaCity(city);
      if (province.isEmpty()) province = UNKNOWN;
      if (city.isEmpty()) city = province;
      return new Region(country, province, city);
    }
    if (province.isEmpty()) province = UNKNOWN;
    if (city.isEmpty()) city = UNKNOWN.equals(province) ? UNKNOWN : province;
    return new Region(country, province, city);
  }

  private static boolean isIsoOrZero(String value) {
    if ("0".equals(value) || value.isEmpty()) return true;
    return value.length() == 2
        && value.charAt(0) >= 'A'
        && value.charAt(0) <= 'Z'
        && value.charAt(1) >= 'A'
        && value.charAt(1) <= 'Z';
  }

  private static String cleanField(String raw) {
    if (raw == null) return "";
    String trimmed = raw.trim();
    if (PLACEHOLDERS.contains(trimmed.toLowerCase(Locale.ROOT))) return "";
    return trimmed;
  }

  private static String normalizeChinaProvince(String value) {
    if (value.isEmpty()) return "";
    String result = value;
    for (String suffix : new String[] {"特别行政区", "维吾尔自治区", "回族自治区", "壮族自治区", "自治区"}) {
      if (result.endsWith(suffix) && result.length() > suffix.length()) {
        result = result.substring(0, result.length() - suffix.length());
        break;
      }
    }
    if ((result.endsWith("省") || result.endsWith("市")) && result.length() > 2) {
      result = result.substring(0, result.length() - 1);
    }
    return result;
  }

  private static String normalizeChinaCity(String value) {
    if (value.isEmpty()) return "";
    if (value.endsWith("市") && value.length() > 2) {
      return value.substring(0, value.length() - 1);
    }
    return value;
  }

  static String normalizeIpv4(String rawIp) {
    String ip = rawIp.trim();
    if (ip.startsWith("::ffff:") || ip.startsWith("::FFFF:")) {
      ip = ip.substring(7);
    }
    int[] octets = parseIpv4Octets(ip);
    return octets == null ? null : ip;
  }

  static boolean isNonPublicIpv4(String ip) {
    int[] o = parseIpv4Octets(ip);
    if (o == null) return true;
    int a = o[0], b = o[1];
    if (a == 0 || a == 10 || a == 127) return true;
    if (a == 100 && b >= 64 && b <= 127) return true;
    if (a == 169 && b == 254) return true;
    if (a == 172 && b >= 16 && b <= 31) return true;
    if (a == 192 && b == 168) return true;
    return a >= 224;
  }

  private static int[] parseIpv4Octets(String ip) {
    String[] parts = ip.split("\\.", -1);
    if (parts.length != 4) return null;
    int[] octets = new int[4];
    for (int i = 0; i < 4; i++) {
      String part = parts[i];
      if (part.isEmpty() || part.length() > 3) return null;
      int value = 0;
      for (int j = 0; j < part.length(); j++) {
        char ch = part.charAt(j);
        if (ch < '0' || ch > '9') return null;
        value = value * 10 + (ch - '0');
      }
      if (value > 255) return null;
      octets[i] = value;
    }
    return octets;
  }

  private record Loaded(Searcher searcher, String source) {}

  private static Loaded initialize(CloneProperties props) {
    if (props != null && props.ip2regionPath() != null && !props.ip2regionPath().isBlank()) {
      Path configured = Path.of(props.ip2regionPath()).toAbsolutePath().normalize();
      Loaded custom = tryLoadFile(configured, "external");
      if (custom != null) return custom;
    }
    if (props != null && props.dataDir() != null && !props.dataDir().isBlank()) {
      Path dataFile = props.root().resolve("ip2region_v4.xdb");
      if (Files.isRegularFile(dataFile)) {
        Loaded fromData = tryLoadFile(dataFile, "data-dir");
        if (fromData != null) return fromData;
      }
    }
    ClassPathResource bundled = new ClassPathResource(BUNDLED_RESOURCE);
    if (bundled.exists()) {
      try (InputStream input = bundled.getInputStream()) {
        Searcher loaded = loadFromStream(input);
        LOG.info("stage=ANALYTICS event=IP2REGION_LOADED source=bundled");
        return new Loaded(loaded, "bundled");
      } catch (Exception ex) {
        LOG.warn(
            "stage=ANALYTICS event=IP2REGION_LOAD_FAILED source=bundled errorType={}",
            ex.getClass().getSimpleName());
      }
    }
    LOG.warn("stage=ANALYTICS event=IP2REGION_UNAVAILABLE");
    return new Loaded(null, "unavailable");
  }

  private static Loaded tryLoadFile(Path path, String sourceLabel) {
    if (!Files.isRegularFile(path)) {
      LOG.warn("stage=ANALYTICS event=IP2REGION_FILE_MISSING source={}", sourceLabel);
      return null;
    }
    try (InputStream input = Files.newInputStream(path)) {
      Searcher loaded = loadFromStream(input);
      LOG.info("stage=ANALYTICS event=IP2REGION_LOADED source={}", sourceLabel);
      return new Loaded(loaded, sourceLabel);
    } catch (Exception ex) {
      LOG.warn(
          "stage=ANALYTICS event=IP2REGION_LOAD_FAILED source={} errorType={}",
          sourceLabel,
          ex.getClass().getSimpleName());
      return null;
    }
  }

  private static Searcher loadFromStream(InputStream input) throws Exception {
    LongByteArray buffer = Searcher.loadContentFromInputStream(input);
    Searcher.verify(Searcher.loadHeaderFromBuffer(buffer), buffer.length());
    return Searcher.newWithBuffer(Version.IPv4, buffer);
  }
}
