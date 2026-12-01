package com.vgc.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JacksonTimeConfigTest {

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JacksonTimeConfig().appTimeModule());

    static class Body { public LocalDateTime at; }

    @Test
    void serializesLocalDateTimeWithZ() throws Exception {
        String json = mapper.writeValueAsString(Map.of("at", LocalDateTime.of(2026, 12, 1, 2, 0, 0, 123_000_000)));
        assertEquals("{\"at\":\"2026-12-01T02:00:00.123Z\"}", json);
    }

    @Test
    void deserializesOffsetAndNaiveAsUtc() throws Exception {
        LocalDateTime expect = LocalDateTime.of(2026, 12, 1, 2, 0);
        assertEquals(expect, mapper.readValue("{\"at\":\"2026-12-01T02:00:00Z\"}", Body.class).at);
        assertEquals(expect, mapper.readValue("{\"at\":\"2026-12-01T11:00:00+09:00\"}", Body.class).at);
        assertEquals(expect, mapper.readValue("{\"at\":\"2026-12-01T02:00:00\"}", Body.class).at);
        assertEquals(null, mapper.readValue("{\"at\":null}", Body.class).at);
    }

    @Test
    void rejectsGarbage() {
        assertThrows(Exception.class, () -> mapper.readValue("{\"at\":\"not-a-date\"}", Body.class));
    }
}
