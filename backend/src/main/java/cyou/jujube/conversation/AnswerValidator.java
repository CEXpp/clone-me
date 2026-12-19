package cyou.jujube.conversation;

import cyou.jujube.retrieval.HybridRetriever.Passage;
import java.util.*;
import java.util.stream.Collectors;
import tools.jackson.databind.JsonNode;

/** 正文必须由逐段声明组成。核验器只拿到被引用的证据，返回的摘录必须能在对应父块原文中定位。 */
public final class AnswerValidator {
  private AnswerValidator() {}

  public record Claim(int index, String text, Set<String> evidenceIds) {}

  public record Anchor(String claim, int start, int end) {}

  public static List<Claim> claims(JsonNode draft, List<Passage> evidence) {
    if (!draft.path("answer").isTextual() || !draft.path("insufficient").isBoolean())
      return List.of();
    String answer = draft.path("answer").asText().strip();
    if (answer.isEmpty() || answer.length() > 5000) return List.of();
    var allowed = evidence.stream().map(Passage::id).collect(Collectors.toSet());
    var cited = ids(draft.path("evidenceIds"), allowed);
    var claims = draft.path("claims");
    if (cited.isEmpty() || !claims.isArray() || claims.isEmpty() || claims.size() > 12)
      return List.of();
    var used = new HashSet<String>();
    var result = new ArrayList<Claim>();
    String rest = answer;
    for (var claim : claims) {
      var refs = ids(claim.path("evidenceIds"), cited);
      String text = claim.path("text").asText("").strip();
      if (!claim.path("text").isTextual()
          || text.isEmpty()
          || refs.isEmpty()
          || !rest.startsWith(text)) return List.of();
      rest = rest.substring(text.length()).stripLeading();
      result.add(new Claim(result.size(), text, refs));
      used.addAll(refs);
    }
    return rest.isEmpty() && used.equals(cited) ? List.copyOf(result) : List.of();
  }

  private static Set<String> ids(JsonNode values, Set<String> allowed) {
    if (!values.isArray()) return Set.of();
    var ids = new LinkedHashSet<String>();
    for (var value : values)
      if (!value.isTextual() || !allowed.contains(value.asText()) || !ids.add(value.asText()))
        return Set.of();
    return Collections.unmodifiableSet(ids);
  }

  public static Map<String, List<Anchor>> anchors(
      JsonNode checked, List<Claim> claims, List<Passage> cited) {
    var checks = checked.path("checks");
    if (!checks.isArray() || checks.size() != claims.size()) return Map.of();
    Map<String, String> documents =
        cited.stream().collect(Collectors.toMap(Passage::id, Passage::content));
    var result = new LinkedHashMap<String, List<Anchor>>();
    for (var claim : claims) {
      var check = checks.get(claim.index());
      var index = check.path("index");
      if (!index.isIntegralNumber()
          || !index.canConvertToInt()
          || index.asInt() != claim.index()
          || !check.path("supported").isBoolean()
          || !check.path("supported").asBoolean()
          || !check.path("quotes").isArray()) return Map.of();
      var missing = new HashSet<>(claim.evidenceIds());
      for (var item : check.path("quotes")) {
        String id = item.path("id").asText("");
        String quote = item.path("quote").asText("").strip();
        if (!item.path("id").isTextual()
            || !item.path("quote").isTextual()
            || !missing.remove(id)
            || quote.isEmpty()
            || quote.length() > 240
            || !documents.containsKey(id)) return Map.of();
        int start = documents.get(id).indexOf(quote);
        if (start < 0) return Map.of();
        result
            .computeIfAbsent(id, k -> new ArrayList<>())
            .add(new Anchor(claim.text(), start, start + quote.length()));
      }
      if (!missing.isEmpty()) return Map.of();
    }
    return result;
  }
}
