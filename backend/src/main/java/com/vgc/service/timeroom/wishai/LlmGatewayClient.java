package com.vgc.service.timeroom.wishai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;

/**
 * llm-worker 게이트웨이 HTTP 클라이언트 (POST {gatewayUrl}/v1/invoke, 인증 없음).
 * 응답: {text, latencyMs, correlationId, error, errorType}. 2xx 아니거나 text 가 비면 LlmGatewayException.
 * 프롬프트·응답 본문은 로그에 남기지 않는다.
 */
@Component
public class LlmGatewayClient {
    private static final Logger log = LoggerFactory.getLogger(LlmGatewayClient.class);

    /** 게이트웨이 측 timeoutMs 여유분 (큐 대기·프로세스 기동 포함). */
    private static final long CLIENT_SLACK_MS = 30_000L;

    private final String gatewayUrl;
    private final String model;
    private final String effort;
    private final long timeoutMs;
    private final HttpClient http;
    private final ObjectMapper mapper = new ObjectMapper();

    public LlmGatewayClient(
            @Value("${wish.ai.gateway-url}") String gatewayUrl,
            @Value("${wish.ai.model}") String model,
            @Value("${wish.ai.effort}") String effort,
            @Value("${wish.ai.timeout-ms}") long timeoutMs) {
        this.gatewayUrl = gatewayUrl.endsWith("/") ? gatewayUrl.substring(0, gatewayUrl.length() - 1) : gatewayUrl;
        this.model = model;
        this.effort = effort;
        this.timeoutMs = timeoutMs;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    /**
     * 프롬프트를 게이트웨이에 보내고 응답 text 를 돌려준다.
     * @throws LlmGatewayException 연결 실패, 비-2xx, 빈 text
     */
    public String invoke(String prompt, String correlationId) {
        ObjectNode body = mapper.createObjectNode();
        body.put("prompt", prompt);
        body.put("model", model);
        body.put("effort", effort);
        body.put("timeoutMs", timeoutMs);
        body.put("correlationId", correlationId);

        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(gatewayUrl + "/v1/invoke"))
                    .timeout(Duration.ofMillis(timeoutMs + CLIENT_SLACK_MS))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                    .build();
        } catch (IllegalArgumentException e) {
            throw new LlmGatewayException("BAD_CONFIG", -1, "invalid gateway url");
        }

        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (HttpTimeoutException e) {
            throw new LlmGatewayException("TIMEOUT", -1, "gateway request timed out");
        } catch (IOException e) {
            throw new LlmGatewayException("NETWORK", -1, "gateway unreachable");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmGatewayException("INTERRUPTED", -1, "gateway call interrupted");
        }

        int status = response.statusCode();
        JsonNode json;
        try {
            json = mapper.readTree(response.body());
        } catch (IOException e) {
            throw new LlmGatewayException(status / 100 == 2 ? "BAD_RESPONSE" : "HTTP_" + status, status,
                    "gateway returned non-json body");
        }

        if (status / 100 != 2) {
            String errorType = json != null && json.hasNonNull("errorType")
                    ? json.get("errorType").asText() : "HTTP_" + status;
            throw new LlmGatewayException(errorType, status, "gateway returned status " + status);
        }

        String text = json == null ? "" : json.path("text").asText("");
        if (text.isBlank()) {
            throw new LlmGatewayException("EMPTY_TEXT", status, "gateway returned empty text");
        }
        log.debug("wish-ai gateway ok: corr={}", correlationId);
        return text;
    }
}
