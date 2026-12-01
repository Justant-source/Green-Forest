package com.vgc.dto.agent;

import java.time.LocalDateTime;

/** 발급 응답. key(평문)는 이 응답에서만 한 번 노출된다. */
public record AgentKeyCreatedResponse(
        Long id,
        String name,
        String keyPrefix,
        String key,
        LocalDateTime expiresAt
) {}
