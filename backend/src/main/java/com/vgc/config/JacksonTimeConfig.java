package com.vgc.config;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.vgc.util.AppTime;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;

/**
 * 전역 시간 직렬화 규약 (Spring Boot 가 자동 구성하는 ObjectMapper — HTTP 와 STOMP 메시지 변환기가 공유 — 에 등록된다).
 *
 * <ul>
 *   <li>OUT: 모든 {@link LocalDateTime}(= UTC 벽시계)은 {@code 2026-12-01T02:00:00.123Z} 로 나간다.</li>
 *   <li>IN: 오프셋이 있는 ISO(Z, +09:00)는 UTC 벽시계로 변환, 오프셋이 없는 naive 값은 UTC 로 해석한다.</li>
 * </ul>
 * 직접 {@code new ObjectMapper()} 로 만든 매퍼(LLM/설정 blob 용)는 영향을 받지 않는다 — 이미 저장된 JSON 읽기가 바뀌지 않는다.
 */
@Configuration
public class JacksonTimeConfig {

    @Bean
    public SimpleModule appTimeModule() {
        SimpleModule m = new SimpleModule("AppTimeModule");
        m.addSerializer(LocalDateTime.class, new JsonSerializer<>() {
            @Override
            public void serialize(LocalDateTime v, JsonGenerator g, SerializerProvider p) throws IOException {
                g.writeString(AppTime.isoUtc(v));
            }
        });
        m.addDeserializer(LocalDateTime.class, new JsonDeserializer<>() {
            @Override
            public LocalDateTime deserialize(JsonParser p, DeserializationContext ctx) throws IOException {
                if (p.currentToken() != JsonToken.VALUE_STRING) {
                    return (LocalDateTime) ctx.handleUnexpectedToken(LocalDateTime.class, p);
                }
                String text = p.getText();
                if (text == null || text.isBlank()) return null;
                try {
                    return AppTime.parseToUtc(text);
                } catch (DateTimeParseException e) {
                    return (LocalDateTime) ctx.handleWeirdStringValue(LocalDateTime.class, text, "invalid ISO date-time");
                }
            }
        });
        return m;
    }
}
