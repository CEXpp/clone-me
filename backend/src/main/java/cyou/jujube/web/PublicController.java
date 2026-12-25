package cyou.jujube.web;

import cyou.jujube.analytics.VisitAnalyticsService;
import cyou.jujube.common.Json;
import cyou.jujube.config.CloneProperties;
import cyou.jujube.conversation.ChatService;
import cyou.jujube.conversation.VisitorSessions;
import cyou.jujube.quota.RateLimits;
import cyou.jujube.security.HumanVerification;
import cyou.jujube.security.RequestFilter;
import cyou.jujube.storage.Database;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.Map;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.web.bind.annotation.*;

/** 访客接口层，提供公开介绍、风险验证配置、隔离会话和问答。 负责从 Cookie 取会话令牌并转交服务层；续期 Cookie 与数据库过期时间随有效问答同步。 */
@RestController
public class PublicController {
  // @RestController 将方法返回值序列化为 HTTP 响应（此处通常为 JSON）。
  // 下方构造器由 Spring 调用并注入服务；控制器负责接收请求，业务步骤交给服务执行。
  private final VisitorSessions sessions;
  private final ChatService chat;
  private final CloneProperties props;
  private final Database db;
  private final RateLimits limits;
  private final HumanVerification human;
  private final cyou.jujube.config.OperationsProperties options;
  private final cyou.jujube.operations.RuntimeStatus runtime;
  private final VisitAnalyticsService analytics;

  public PublicController(
      VisitorSessions sessions,
      ChatService chat,
      CloneProperties props,
      Database db,
      RateLimits limits,
      HumanVerification human,
      cyou.jujube.config.OperationsProperties options,
      cyou.jujube.operations.RuntimeStatus runtime,
      VisitAnalyticsService analytics) {
    this.sessions = sessions;
    this.chat = chat;
    this.props = props;
    this.db = db;
    this.limits = limits;
    this.human = human;
    this.options = options;
    this.runtime = runtime;
    this.analytics = analytics;
  }

  @GetMapping("/api/health")
  Map<String, Object> health() {
    runtime.ready();
    return Map.of("status", "UP");
  }

  @GetMapping("/api/health/live")
  Map<String, String> live() {
    return Map.of("status", "UP");
  }

  @GetMapping("/api/health/ready")
  Map<String, Object> ready() {
    return runtime.ready();
  }

  @GetMapping("/api/public/profile")
  Object profile() {
    // 公开介绍来自 profile.public 设置；问答依据来自共享笔记，这是两条独立的数据路径。
    var value =
        new java.util.LinkedHashMap<>(
            Json.map(
                db.setting(
                    "profile.public",
                    "{\"configured\":false,\"displayName\":\"\",\"headline\":\"\",\"bio\":\"\",\"skills\":[],\"projects\":[],\"experiences\":[],\"quickQuestions\":[]}")));
    value.put("aiDisclosure", cyou.jujube.knowledge.ProfileService.DISCLOSURE);
    value.put("chatEnabled", options.chatEnabled());
    value.put(
        "hasSearchableNotes",
        db.app()
                .queryForObject(
                    "SELECT EXISTS(SELECT 1 FROM notes n JOIN note_chunks c ON c.note_id=n.id AND c.revision=n.revision WHERE n.knowledge=1 AND n.deleted=0)",
                    Integer.class)
            == 1);
    return value;
  }

  @GetMapping("/api/public/challenge")
  Map<String, Object> challenge() {
    return human.publicConfig();
  }

  public record VisitReport(String page, String referrer, Boolean landing) {}

  @GetMapping("/api/public/region")
  org.springframework.http.ResponseEntity<Map<String, String>> region(HttpServletRequest request) {
    return org.springframework.http.ResponseEntity.ok()
        .cacheControl(org.springframework.http.CacheControl.noStore())
        .body(Map.of("region", analytics.regionLabel(request.getRemoteAddr())));
  }

  @PostMapping("/api/public/visit")
  org.springframework.http.ResponseEntity<Void> visit(
      @RequestBody(required = false) VisitReport body, HttpServletRequest request) {
    if (body != null) {
      analytics.recordVisit(
          request, body.page(), body.referrer(), Boolean.TRUE.equals(body.landing()));
    }
    return org.springframework.http.ResponseEntity.noContent().build();
  }

  public record Begin(String challengeToken) {}

  @PostMapping("/api/public/session")
  Map<String, Object> begin(
      @RequestBody(required = false) Begin body,
      HttpServletRequest request,
      HttpServletResponse response) {
    String ip = RequestFilter.ipHash(request);
    limits.require("session-create", ip, 10, Duration.ofMinutes(1).toMillis());
    boolean verified = human.check(ip, body == null ? null : body.challengeToken());
    var created = sessions.create();
    if (verified) sessions.verified(created.id(), ip);
    cookie(response, created.token(), Duration.ofDays(5));
    return Map.of("sessionId", created.id(), "expiresAt", created.expiresAt());
  }

  @GetMapping("/api/public/session")
  Map<String, Object> session(HttpServletRequest request) {
    var current = sessions.require(token(request));
    return Map.of(
        "sessionId",
        current.get("id"),
        "expiresAt",
        current.get("expires_at"),
        "messages",
        sessions.history(token(request)));
  }

  @DeleteMapping("/api/public/session")
  Map<String, Object> clear(HttpServletRequest request, HttpServletResponse response) {
    sessions.clear(token(request));
    cookie(response, "", Duration.ZERO);
    return Map.of("cleared", true);
  }

  public record Question(String message, String challengeToken, String requestKey) {}

  // record 是一组有名字的字段；@RequestBody 会把请求 JSON 转成这个 Java 对象。
  // requestKey 对应一次提问意图，requestId 对应一次 HTTP 请求，不能互相替代。

  @PostMapping("/api/public/chat")
  ChatService.Answer ask(
      @RequestBody Question body, HttpServletRequest request, HttpServletResponse response) {
    if (!options.chatEnabled())
      throw cyou.jujube.common.ApiException.unavailable("CHAT_DISABLED", "笔记问答暂未开放");
    runtime.diskSpace();
    String ip = RequestFilter.ipHash(request);
    if (!sessions.hasVerification(token(request), ip) && human.check(ip, body.challengeToken()))
      sessions.verified(Database.text(sessions.require(token(request)), "id"), ip);
    var result =
        chat.ask(MDC.get("requestId"), token(request), ip, body.message(), body.requestKey());
    cookie(response, token(request), Duration.ofDays(5));
    return result;
  }

  @GetMapping("/api/public/excerpts/{requestId}/{id}")
  Object excerpts(
      @PathVariable String requestId, @PathVariable String id, HttpServletRequest request) {
    return sessions.excerpts(token(request), requestId, id);
  }

  @GetMapping("/api/public/requests/{key}")
  ChatService.Answer result(@PathVariable String key, HttpServletRequest request) {
    // 断网后用 GET 查询已保存的结果，不再发起模型生成；仍需当前访客 Cookie 校验归属。
    return sessions.result(token(request), key);
  }

  private String token(HttpServletRequest request) {
    return RequestFilter.cookie(request, "CLONE_VISITOR");
  }

  private void cookie(HttpServletResponse response, String value, Duration age) {
    response.addHeader(
        HttpHeaders.SET_COOKIE,
        ResponseCookie.from("CLONE_VISITOR", value)
            .httpOnly(true)
            .secure(props.secureCookies())
            .sameSite("Lax")
            .path("/")
            .maxAge(age)
            .build()
            .toString());
  }
}
