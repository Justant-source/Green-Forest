package com.vgc.service.timeroom.wishai;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** LLM 응답 파싱: JSON 추출(코드펜스 허용), 누락 키 기본값, 판정 불가 시 예외. */
class WishAiResponseParserTest {

    private static final String FULL = """
            {
              "gate": {"violation": false, "reason": ""},
              "duplicate": {"isDuplicate": false, "reason": ""},
              "episode": {"pass": true, "evidence": "지난 주 회의 때 도와줘서"},
              "specific": {"pass": true, "evidence": "발표 자료 디자인"},
              "impact": {"pass": false, "evidence": ""},
              "tailoredWish": {"pass": true, "evidence": "다음 프로젝트 응원"},
              "comment": "구체적인 기억이 고마워요."
            }
            """;

    @Test
    void parsesPlainJson() {
        WishAiVerdict v = WishAiResponseParser.parse(FULL);

        assertFalse(v.gateViolation());
        assertFalse(v.duplicate());
        assertTrue(v.episode().pass());
        assertEquals("지난 주 회의 때 도와줘서", v.episode().evidence());
        assertTrue(v.specific().pass());
        assertFalse(v.impact().pass());
        assertTrue(v.tailoredWish().pass());
        assertEquals("구체적인 기억이 고마워요.", v.comment());
    }

    @Test
    void parsesCodeFenceAndSurroundingText() {
        String text = "판정 결과입니다.\n```json\n" + FULL + "```\n이상입니다.";
        WishAiVerdict v = WishAiResponseParser.parse(text);

        assertTrue(v.episode().pass());
        assertEquals("구체적인 기억이 고마워요.", v.comment());
    }

    @Test
    void missingKeys_defaultToFalseOrEmpty() {
        String text = "{\"episode\": {\"pass\": true}, \"gate\": {}}";
        WishAiVerdict v = WishAiResponseParser.parse(text);

        assertTrue(v.episode().pass());
        assertEquals("", v.episode().evidence());
        assertFalse(v.specific().pass());
        assertEquals("", v.specific().evidence());
        assertFalse(v.gateViolation());
        assertEquals("", v.gateReason());
        assertFalse(v.duplicate());
        assertEquals("", v.comment());
    }

    @Test
    void gateViolation_isRead() {
        String text = "{\"gate\": {\"violation\": true, \"reason\": \"욕설\"}, \"episode\": {\"pass\": false}}";
        WishAiVerdict v = WishAiResponseParser.parse(text);

        assertTrue(v.gateViolation());
        assertEquals("욕설", v.gateReason());
    }

    @Test
    void noJsonObject_throws() {
        assertThrows(IllegalArgumentException.class, () -> WishAiResponseParser.parse("채점할 수 없습니다"));
        assertThrows(IllegalArgumentException.class, () -> WishAiResponseParser.parse("} {"));
    }

    @Test
    void blankOrNull_throws() {
        assertThrows(IllegalArgumentException.class, () -> WishAiResponseParser.parse(null));
        assertThrows(IllegalArgumentException.class, () -> WishAiResponseParser.parse("   "));
    }

    @Test
    void malformedJson_throws() {
        assertThrows(IllegalArgumentException.class, () -> WishAiResponseParser.parse("{\"episode\": {\"pass\": }}"));
    }

    @Test
    void noVerdictKeys_throws() {
        assertThrows(IllegalArgumentException.class, () -> WishAiResponseParser.parse("{\"foo\": 1, \"comment\": \"x\"}"));
    }

    @Test
    void verdictJson_roundTripsThroughFromJson() {
        WishAiVerdict parsed = WishAiResponseParser.parse(FULL);
        String stored = parsed.toJson("claude-sonnet-5-5", WishAiPromptBuilder.PROMPT_VERSION);

        WishAiVerdict back = WishAiVerdict.fromJson(stored);

        assertEquals(parsed, back);
        assertTrue(stored.contains("\"model\":\"claude-sonnet-5-5\""));
        assertTrue(stored.contains("\"promptVersion\":\"v2\""));
    }

    @Test
    void levelFormat_readsLevels_andClamps() {
        String text = "{\"gate\":{\"violation\":false},\"episode\":{\"level\":2,\"evidence\":\"e\"},"
                + "\"specific\":{\"level\":\"1\",\"evidence\":\"s\"},\"impact\":{\"level\":7,\"evidence\":\"i\"},"
                + "\"tailoredWish\":{\"level\":0,\"evidence\":\"\"}}";
        WishAiVerdict v = WishAiResponseParser.parse(text);
        assertEquals(2, v.episode().level());
        assertEquals(1, v.specific().level());
        assertEquals(3, v.impact().level());
        assertEquals(0, v.tailoredWish().level());
        assertEquals(14 + 5 + 10, WishAiScoring.bonusOf(v));
    }

    @Test
    void legacyPassFormat_mapsToMaxLevel() {
        WishAiVerdict v = WishAiResponseParser.parse("{\"episode\":{\"pass\":true,\"evidence\":\"e\"},\"impact\":{\"pass\":false}}");
        assertEquals(3, v.episode().level());
        assertEquals(0, v.impact().level());
    }

    @Test
    void toJson_roundTripsLevel() {
        WishAiVerdict v = WishAiResponseParser.parse("{\"episode\":{\"level\":2,\"evidence\":\"e\"}}");
        WishAiVerdict back = WishAiVerdict.fromJson(v.toJson("m", "v2"));
        assertEquals(2, back.episode().level());
    }
}
