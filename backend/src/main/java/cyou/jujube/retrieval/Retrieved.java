package cyou.jujube.retrieval;

import java.util.List;

/** 整次检索的有序结果和降级信息。 */
public record Retrieved(
    String version, List<Passage> passages, boolean semanticUsed, String fallbackReason) {}
