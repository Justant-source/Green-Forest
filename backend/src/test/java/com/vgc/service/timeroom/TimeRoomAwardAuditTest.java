package com.vgc.service.timeroom;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TimeRoomAwardAuditTest {

    @Test
    void parseAudit_extractsAuditObject() {
        JsonNode audit = TimeRoomAwardService.parseAudit(
                "{\"foo\":1,\"_audit\":{\"begun\":true,\"serverElapsedMs\":1000}}");
        assertNotNull(audit);
        assertTrue(audit.get("begun").booleanValue());
        assertEquals(1000L, audit.get("serverElapsedMs").longValue());
    }

    @Test
    void parseAudit_toleratesMalformedOrMissing() {
        assertNull(TimeRoomAwardService.parseAudit(null));
        assertNull(TimeRoomAwardService.parseAudit(""));
        assertNull(TimeRoomAwardService.parseAudit("{not json"));
        assertNull(TimeRoomAwardService.parseAudit("{\"foo\":1}"));
        assertNull(TimeRoomAwardService.parseAudit("[1,2]"));
        assertNull(TimeRoomAwardService.parseAudit("{\"_audit\":\"oops\"}"));
    }

    @Test
    void computeFlags_noAudit() {
        assertEquals(List.of("NO_AUDIT"), TimeRoomAwardService.computeFlags(null));
    }

    @Test
    void computeFlags_notBegun() {
        JsonNode audit = TimeRoomAwardService.parseAudit("{\"_audit\":{\"begun\":false}}");
        assertEquals(List.of("NOT_BEGUN"), TimeRoomAwardService.computeFlags(audit));
    }

    @Test
    void computeFlags_clientGapThreshold() {
        JsonNode over = TimeRoomAwardService.parseAudit(
                "{\"_audit\":{\"begun\":true,\"serverElapsedMs\":3001,\"clientElapsedMs\":1500}}");
        assertEquals(List.of("CLIENT_GAP>1.5s"), TimeRoomAwardService.computeFlags(over));

        JsonNode exact = TimeRoomAwardService.parseAudit(
                "{\"_audit\":{\"begun\":true,\"serverElapsedMs\":3000,\"clientElapsedMs\":1500}}");
        assertEquals(List.of(), TimeRoomAwardService.computeFlags(exact));
    }

    @Test
    void computeFlags_clientMissingNoGapFlag() {
        JsonNode audit = TimeRoomAwardService.parseAudit(
                "{\"_audit\":{\"begun\":true,\"serverElapsedMs\":9000,\"clientElapsedMs\":null}}");
        assertEquals(List.of(), TimeRoomAwardService.computeFlags(audit));
    }

    @Test
    void computeFlags_multiple() {
        JsonNode audit = TimeRoomAwardService.parseAudit(
                "{\"_audit\":{\"begun\":false,\"serverElapsedMs\":5000,\"clientElapsedMs\":100}}");
        assertEquals(List.of("NOT_BEGUN", "CLIENT_GAP>1.5s"), TimeRoomAwardService.computeFlags(audit));
    }
}
