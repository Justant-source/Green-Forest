package com.vgc.service.timeroom.wishai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.List;

/**
 * LLM 응답 텍스트에서 채점 판정 JSON 을 추출한다.
 * 첫 '{' 부터 마지막 '}' 까지를 잘라 파싱하므로 코드펜스나 앞뒤 설명문은 허용한다.
 */
public final class WishAiResponseParser {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 판정 객체 키. 이 중 하나도 객체가 아니면 판정 실패로 본다. */
    private static final List<String> VERDICT_KEYS =
            List.of("gate", "duplicate", "episode", "specific", "impact", "tailoredWish");

    private WishAiResponseParser() {}

    /**
     * @throws IllegalArgumentException JSON 객체를 찾지 못했거나 판정 항목이 전부 없을 때
     */
    public static WishAiVerdict parse(String llmText) {
        if (llmText == null || llmText.isBlank()) {
            throw new IllegalArgumentException("LLM 응답이 비어 있다");
        }
        int start = llmText.indexOf('{');
        int end = llmText.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new IllegalArgumentException("LLM 응답에서 JSON 객체를 찾지 못했다");
        }

        JsonNode root;
        try {
            root = MAPPER.readTree(llmText.substring(start, end + 1));
        } catch (JsonProcessingException e) {
            // 응답 원문(덕담 인용 포함) 노출 방지를 위해 원인 메시지는 붙이지 않는다.
            throw new IllegalArgumentException("LLM 응답 JSON 파싱 실패");
        }
        if (root == null || !root.isObject()) {
            throw new IllegalArgumentException("LLM 응답이 JSON 객체가 아니다");
        }
        boolean hasAnyVerdictKey = VERDICT_KEYS.stream().anyMatch(k -> root.path(k).isObject());
        if (!hasAnyVerdictKey) {
            throw new IllegalArgumentException("LLM 응답에 판정 항목이 없다");
        }
        return WishAiVerdict.fromNode(root);
    }
}
