package com.vgc.dto.timeroom;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.LocalDateTime;

/**
 * 관리자 덕담 채점 목록 한 줄.
 * detail 은 저장된 판정 JSON(Verdict 형식), 깨졌거나 없으면 null.
 */
public record WishGradeItem(
        Long wishId,
        Long fromUserId,
        String fromName,
        String fromNickname,
        Long toUserId,
        String toName,
        String toNickname,
        String message,
        LocalDateTime createdAt,
        String aiStatus,
        Integer aiAttempts,
        Integer aiBonus,
        Integer overrideBonus,
        int effectiveBonus,
        int points,
        LocalDateTime gradedAt,
        JsonNode detail
) {}
