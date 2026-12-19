package cyou.jujube.conversation;

import static org.junit.jupiter.api.Assertions.*;

import cyou.jujube.common.Json;
import cyou.jujube.retrieval.HybridRetriever.Passage;
import java.util.*;
import org.junit.jupiter.api.Test;

class AnswerValidatorTest {
  final List<Passage> docs =
      List.of(
          new Passage("A", "n1", "one", "", "KNOWLEDGE", "", "采用 SQLite。", 0),
          new Passage("B", "n2", "two", "", "KNOWLEDGE", "", "2024 年上线。", 0));

  @Test
  void rejectsMisattributionAndUncoveredText() {
    var claims = List.of(new AnswerValidator.Claim(0, "2024 年上线。", Set.of("A")));
    for (String quote : List.of("2024 年上线。", "不存在", "")) {
      var checked =
          Json.read(
              Json.write(
                  Map.of(
                      "checks",
                      List.of(
                          Map.of(
                              "index",
                              0,
                              "supported",
                              true,
                              "quotes",
                              List.of(Map.of("id", "A", "quote", quote)))))));
      assertTrue(AnswerValidator.anchors(checked, claims, docs).isEmpty());
    }
    var draft =
        Json.read(
            Json.write(
                Map.of(
                    "insufficient",
                    false,
                    "answer",
                    "采用 SQLite。2024 年上线。",
                    "evidenceIds",
                    List.of("A"),
                    "claims",
                    List.of(Map.of("text", "采用 SQLite。", "evidenceIds", List.of("A"))))));
    assertTrue(AnswerValidator.claims(draft, docs).isEmpty());
  }

  @Test
  void everyBoundDocumentMustSupportTheClaim() {
    var claim = new AnswerValidator.Claim(0, "2024 年上线，采用 SQLite。", Set.of("A", "B"));
    var checked =
        Json.read(
            Json.write(
                Map.of(
                    "checks",
                    List.of(
                        Map.of(
                            "index",
                            0,
                            "supported",
                            true,
                            "quotes",
                            List.of(
                                Map.of("id", "A", "quote", "SQLite"),
                                Map.of("id", "B", "quote", "2024 年上线。")))))));
    assertEquals(2, AnswerValidator.anchors(checked, List.of(claim), docs).size());
    assertTrue(AnswerValidator.anchors(checked, List.of(claim, claim), docs).isEmpty());
    assertTrue(
        AnswerValidator.anchors(
                checked, List.of(new AnswerValidator.Claim(0, "错引", Set.of("A"))), docs)
            .isEmpty());
  }
}
