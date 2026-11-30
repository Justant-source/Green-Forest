package com.vgc.service.timeroom.wishai;

import com.vgc.entity.User;
import com.vgc.entity.timeroom.TimeRoomWish;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 덕담 채점 프롬프트 생성기.
 * 템플릿은 classpath {@code prompts/wish-grading.md} 를 쓰며, 플레이스홀더 {{MESSAGE}}, {{PREVIOUS}} 를 치환한다.
 * 실명/닉네임은 [받는 사람], [보낸 사람] 으로 가린다. 사용자 텍스트의 꺾쇠는 전각 꺾쇠로 바꿔 태그 주입을 막는다.
 */
@Component
public class WishAiPromptBuilder {

    /** 프롬프트 버전. 저장 JSON 의 promptVersion 에 기록된다. */
    public static final String PROMPT_VERSION = "v1";

    static final String TEMPLATE_PATH = "prompts/wish-grading.md";

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{(MESSAGE|PREVIOUS)\\}\\}");
    private static final String LABEL_RECIPIENT = "[받는 사람]";
    private static final String LABEL_SENDER = "[보낸 사람]";
    private static final String NONE = "(없음)";

    private final String template;

    /** 운영용: classpath 템플릿을 읽는다. 파일이 없으면 기동 시점에 실패한다. */
    public WishAiPromptBuilder() {
        this(loadTemplate());
    }

    /** 테스트용: 템플릿 문자열을 직접 주입한다. */
    WishAiPromptBuilder(String template) {
        this.template = Objects.requireNonNull(template, "프롬프트 템플릿이 null 이다");
    }

    /**
     * @param target             채점 대상 덕담
     * @param previousBySameSender 같은 보낸 사람의 이전 덕담 (없으면 null 또는 빈 리스트)
     */
    public String build(TimeRoomWish target, List<TimeRoomWish> previousBySameSender) {
        String message = "<wish>"
                + maskAndEscape(target.getMessage(), target.getFromUser(), target.getToUser())
                + "</wish>";
        String previous = renderPrevious(previousBySameSender);

        // 한 번의 스캔으로 치환해, 삽입된 텍스트 안의 플레이스홀더가 다시 치환되지 않게 한다.
        Matcher m = PLACEHOLDER.matcher(template);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String value = "MESSAGE".equals(m.group(1)) ? message : previous;
            m.appendReplacement(sb, Matcher.quoteReplacement(value));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private String renderPrevious(List<TimeRoomWish> previous) {
        List<TimeRoomWish> items = new ArrayList<>();
        if (previous != null) {
            for (TimeRoomWish w : previous) {
                if (w != null) {
                    items.add(w);
                }
            }
        }
        if (items.isEmpty()) {
            return NONE;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            TimeRoomWish w = items.get(i);
            if (i > 0) {
                sb.append('\n');
            }
            sb.append("<previous index=\"").append(i + 1).append("\">")
              .append(maskAndEscape(w.getMessage(), w.getFromUser(), w.getToUser()))
              .append("</previous>");
        }
        return sb.toString();
    }

    /** 이름 마스킹 후 꺾쇠 치환. 마스킹을 먼저 해도 토큰에는 꺾쇠가 없으므로 순서는 무관하다. */
    private static String maskAndEscape(String text, User sender, User recipient) {
        String masked = mask(text == null ? "" : text, sender, recipient);
        return masked.replace('<', '‹').replace('>', '›');
    }

    /**
     * 받는 사람/보낸 사람의 이름 토큰을 라벨로 바꾼다.
     * 토큰: name, nickname, 실명(3자 이상)이면 성을 뺀 이름. 공백 제외 2자 미만은 무시.
     * 긴 토큰부터 한 번의 정규식 치환으로 처리한다.
     */
    static String mask(String text, User sender, User recipient) {
        Map<String, String> tokens = new LinkedHashMap<>();
        addNameTokens(tokens, recipient, LABEL_RECIPIENT);
        addNameTokens(tokens, sender, LABEL_SENDER);
        if (tokens.isEmpty()) {
            return text;
        }

        List<String> sorted = new ArrayList<>(tokens.keySet());
        sorted.sort((a, b) -> Integer.compare(b.length(), a.length()));
        StringBuilder regex = new StringBuilder();
        for (String token : sorted) {
            if (regex.length() > 0) {
                regex.append('|');
            }
            regex.append(Pattern.quote(token));
        }

        Matcher m = Pattern.compile(regex.toString()).matcher(text);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            m.appendReplacement(sb, Matcher.quoteReplacement(tokens.get(m.group())));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static void addNameTokens(Map<String, String> tokens, User user, String label) {
        if (user == null) {
            return;
        }
        String name = user.getName();
        addToken(tokens, name, label);
        addToken(tokens, user.getNickname(), label);
        if (name != null && name.trim().length() >= 3) {
            addToken(tokens, name.trim().substring(1), label);
        }
    }

    private static void addToken(Map<String, String> tokens, String raw, String label) {
        if (raw == null) {
            return;
        }
        String token = raw.trim();
        if (token.length() < 2) {
            return;
        }
        tokens.putIfAbsent(token, label);
    }

    private static String loadTemplate() {
        ClassPathResource resource = new ClassPathResource(TEMPLATE_PATH);
        try (InputStream in = resource.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("덕담 채점 프롬프트 템플릿을 읽을 수 없다: classpath:" + TEMPLATE_PATH, e);
        }
    }
}
