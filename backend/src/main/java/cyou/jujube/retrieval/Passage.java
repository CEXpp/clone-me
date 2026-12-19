package cyou.jujube.retrieval;

/** 用于评测、重排和回答核验的证据。内容来自当前检索路径，不依赖某种存储结构。 */
public record Passage(
    String id,
    String sourceId,
    String sourceName,
    String label,
    String kind,
    String mastery,
    String content,
    double score) {}
