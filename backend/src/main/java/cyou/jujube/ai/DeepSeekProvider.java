package cyou.jujube.ai;

import cyou.jujube.common.ApiException;
import cyou.jujube.common.Diagnostics;
import cyou.jujube.common.FlowLog;
import cyou.jujube.common.RequestDeadline;
import cyou.jujube.config.CloneProperties;
import cyou.jujube.quota.BudgetService;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.stereotype.Service;

/**
 * 通过 Spring AI 调用 DeepSeek，负责超时、输出上限、费用预留、结算和脱敏诊断。 客户端按需创建，让未配置模型密钥时应用仍能启动；关闭 SDK 自动重试，避免隐性重复计费。
 */
@Service
public class DeepSeekProvider implements GenerationProvider {
  private final CloneProperties props;
  private final BudgetService budget;
  private final Diagnostics diagnostics;
  private volatile ChatClient client;

  public DeepSeekProvider(CloneProperties props, BudgetService budget, Diagnostics diagnostics) {
    this.props = props;
    this.budget = budget;
    this.diagnostics = diagnostics;
  }

  public boolean configured() {
    return props.deepseekKey() != null && !props.deepseekKey().isBlank();
  }

  /** 双重检查并延迟创建线程间共享客户端。volatile 确保构造完成后其他线程能看到完整实例。 */
  private ChatClient client() {
    if (client == null)
      synchronized (this) {
        if (client == null)
          client =
              ChatClient.builder(
                      OpenAiChatModel.builder()
                          .options(
                              OpenAiChatOptions.builder()
                                  .apiKey(props.deepseekKey())
                                  .baseUrl(props.deepseekUrl())
                                  .model(props.deepseekModel())
                                  .maxTokens(1600)
                                  .maxRetries(0)
                                  .timeout(Duration.ofSeconds(25))
                                  .temperature(0.1)
                                  .extraBody(Map.of("thinking", Map.of("type", "disabled")))
                                  .build())
                          .build())
                  .build();
      }
    return client;
  }

  /** 先检查配置及上下文上限并预留费用，再发起一次模型调用；成功按用量结算，异常保留预留等待对账。 */
  @Override
  public String generate(String requestId, String stage, String system, String user) {
    FlowLog.step(stage, "进入生成适配器，检查配置、总超时和输入大小", Map.of());
    RequestDeadline.check();
    if (!configured()) throw ApiException.unavailable("GENERATION_NOT_CONFIGURED", "尚未配置生成模型");
    long inputBound = (system + user).getBytes(StandardCharsets.UTF_8).length + 4096L;
    // 调用前拿不到真实 token 用量，用 UTF-8 字节数加余量作预留估计，成功后再看供应商 usage。
    // 这不是 tokenizer；不能把这里的上界估算当成最终精确账单。
    if (inputBound > 40_000)
      throw ApiException.badRequest("CONTEXT_TOO_LARGE", "本次处理内容超过上限，请拆分资料或缩小问题范围");
    long maximum =
        BudgetService.estimate(
            props.deepseekInputCnyPerMillion(),
            props.deepseekOutputCnyPerMillion(),
            inputBound,
            1600);
    FlowLog.step(
        stage,
        "输入大小检查通过，准备预留费用",
        Map.of("inputByteBound", inputBound, "maximumCostMicros", maximum));
    var reservation = budget.require(requestId, stage, "deepseek", props.deepseekModel(), maximum);
    long started = System.nanoTime();
    try {
      budget.pricing(
          reservation,
          Map.of(
              "inputCnyPerMillion",
              props.deepseekInputCnyPerMillion(),
              "outputCnyPerMillion",
              props.deepseekOutputCnyPerMillion(),
              "policyVersion",
              "byte-upper-bound-v1"));
      FlowLog.step(stage, "费用已预留，开始等待外部模型响应；本次调用不自动重试", Map.of());
      var response =
          client()
              .prompt()
              .system(system)
              .user(user)
              .options(
                  OpenAiChatOptions.builder()
                      .timeout(RequestDeadline.remaining(Duration.ofSeconds(25))))
              .call()
              .chatResponse();
      // call 是同步请求：返回完整响应后才继续，前端此时仍在等待，不会展示未核验片段。
      if (response == null
          || response.getResult() == null
          || response.getResult().getOutput() == null)
        throw ApiException.unavailable("EMPTY_MODEL_RESPONSE", "模型暂未返回有效回复");
      var usage = response.getMetadata().getUsage();
      boolean measured =
          usage != null
              && usage.getPromptTokens() != null
              && usage.getPromptTokens() > 0
              && usage.getCompletionTokens() != null
              && usage.getCompletionTokens() >= 0;
      long in = measured ? usage.getPromptTokens() : inputBound,
          out = measured ? usage.getCompletionTokens() : 1600;
      long actual =
          measured
              ? BudgetService.estimate(
                  props.deepseekInputCnyPerMillion(), props.deepseekOutputCnyPerMillion(), in, out)
              : maximum;
      long elapsed = (System.nanoTime() - started) / 1_000_000;
      FlowLog.step(
          stage, "模型响应已返回，开始按用量结算", Map.of("usageReported", measured, "durationMs", elapsed));
      budget.settle(reservation, actual, in, out, elapsed);
      diagnostics.event(
          requestId,
          stage,
          "MODEL_COMPLETED",
          Map.of(
              "provider",
              "deepseek",
              "model",
              props.deepseekModel(),
              "durationMs",
              elapsed,
              "inputTokens",
              in,
              "outputTokens",
              out,
              "usageReported",
              measured,
              "estimatedCostMicros",
              actual));
      return response.getResult().getOutput().getText();
    } catch (Exception ex) {
      budget.uncertain(
          reservation,
          ex instanceof ApiException api ? api.code() : ex.getClass().getSimpleName(),
          (System.nanoTime() - started) / 1_000_000);
      diagnostics.event(
          requestId,
          stage,
          "MODEL_UNAVAILABLE",
          Map.of("provider", "deepseek", "errorType", ex.getClass().getSimpleName()));
      if (ex instanceof ApiException api) throw api;
      throw ApiException.unavailable("GENERATION_UNAVAILABLE", "模型服务暂时不可用，请稍后再试");
    }
  }
}
