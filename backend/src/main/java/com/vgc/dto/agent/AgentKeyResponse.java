package com.vgc.dto.agent;

import com.vgc.entity.AgentApiKey;

import java.time.LocalDateTime;

/** 목록 응답. 해시와 평문 키는 포함하지 않는다. */
public record AgentKeyResponse(
        Long id,
        String name,
        String keyPrefix,
        String userEmail,
        LocalDateTime createdAt,
        LocalDateTime lastUsedAt,
        LocalDateTime expiresAt,
        LocalDateTime revokedAt
) {
    public static AgentKeyResponse from(AgentApiKey k) {
        return new AgentKeyResponse(
                k.getId(),
                k.getName(),
                k.getKeyPrefix(),
                k.getUser().getEmail(),
                k.getCreatedAt(),
                k.getLastUsedAt(),
                k.getExpiresAt(),
                k.getRevokedAt());
    }
}
