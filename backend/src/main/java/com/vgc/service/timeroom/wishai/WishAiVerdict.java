package com.vgc.service.timeroom.wishai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * LLM 채점 판정 결과. 저장 형식(ai_detail JSON)과 동일한 구조다.
 * 가산 계산은 {@link WishAiScoring} 이 담당하고, LLM은 항목별 단계(0~3)만 판정한다.
 */
public record WishAiVerdict(boolean gateViolation, String gateReason,
                            boolean duplicate, String duplicateReason,
                            Criterion episode, Criterion specific, Criterion impact, Criterion tailoredWish,
                            String comment) {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 항목 단계 상한. 0 = 없음, 1 = 약함, 2 = 분명, 3 = 생생 */
    public static final int MAX_LEVEL = 3;

    /** 항목별 단계(0~3)와 근거(원문 인용) */
    public record Criterion(int level, String evidence) {
        public Criterion {
            level = Math.max(0, Math.min(MAX_LEVEL, level));
        }

        /** 1단계 이상이면 통과 */
        public boolean pass() {
            return level > 0;
        }
    }

    /** 저장용 JSON 문자열. model, promptVersion 키를 함께 기록한다. */
    public String toJson(String model, String promptVersion) {
        Map<String, Object> root = new LinkedHashMap<>();

        Map<String, Object> gate = new LinkedHashMap<>();
        gate.put("violation", gateViolation);
        gate.put("reason", nz(gateReason));
        root.put("gate", gate);

        Map<String, Object> dup = new LinkedHashMap<>();
        dup.put("isDuplicate", duplicate);
        dup.put("reason", nz(duplicateReason));
        root.put("duplicate", dup);

        root.put("episode", criterionMap(episode));
        root.put("specific", criterionMap(specific));
        root.put("impact", criterionMap(impact));
        root.put("tailoredWish", criterionMap(tailoredWish));
        root.put("comment", nz(comment));
        root.put("model", model);
        root.put("promptVersion", promptVersion);

        try {
            return MAPPER.writeValueAsString(root);
        } catch (JsonProcessingException e) {
            // Map<String, Object> 직렬화는 실패하지 않는다. 방어용.
            throw new IllegalStateException("판정 JSON 직렬화 실패", e);
        }
    }

    /** 저장된 ai_detail JSON 을 읽는다. 형식이 잘못되면 IllegalArgumentException. */
    public static WishAiVerdict fromJson(String json) {
        if (json == null || json.isBlank()) {
            throw new IllegalArgumentException("판정 JSON 이 비어 있다");
        }
        JsonNode root;
        try {
            root = MAPPER.readTree(json);
        } catch (JsonProcessingException e) {
            // 원문 노출 방지를 위해 Jackson 메시지/원인은 붙이지 않는다.
            throw new IllegalArgumentException("판정 JSON 파싱 실패");
        }
        if (root == null || !root.isObject()) {
            throw new IllegalArgumentException("판정 JSON 이 객체가 아니다");
        }
        return fromNode(root);
    }

    /** 파서/역직렬화 공용. 누락 키는 false 또는 "" 로 채운다. */
    static WishAiVerdict fromNode(JsonNode root) {
        JsonNode gate = root.path("gate");
        JsonNode dup = root.path("duplicate");
        return new WishAiVerdict(
                bool(gate, "violation"), text(gate, "reason"),
                bool(dup, "isDuplicate"), text(dup, "reason"),
                criterion(root.path("episode")),
                criterion(root.path("specific")),
                criterion(root.path("impact")),
                criterion(root.path("tailoredWish")),
                text(root, "comment"));
    }

    /**
     * level(0~3) 을 읽는다. level 이 없는 v1 판정(pass/fail)은 pass=true 를 3단계로 본다.
     */
    private static Criterion criterion(JsonNode node) {
        JsonNode level = node.get("level");
        int lv;
        if (level != null && level.isNumber()) {
            lv = level.asInt(0);
        } else if (level != null && level.isTextual()) {
            try {
                lv = Integer.parseInt(level.asText().trim());
            } catch (NumberFormatException e) {
                lv = 0;
            }
        } else {
            lv = bool(node, "pass") ? MAX_LEVEL : 0;
        }
        return new Criterion(lv, text(node, "evidence"));
    }

    private static boolean bool(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return v != null && !v.isNull() && v.asBoolean(false);
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return v == null || v.isNull() ? "" : v.asText("");
    }

    private static Map<String, Object> criterionMap(Criterion c) {
        Criterion safe = c == null ? new Criterion(0, "") : c;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("level", safe.level());
        m.put("pass", safe.pass());
        m.put("evidence", nz(safe.evidence()));
        return m;
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
