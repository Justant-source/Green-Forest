package com.vgc.dto.timeroom;

import java.util.List;

/**
 * 관리자 덕담 채점 목록 응답.
 * summary 의 pending 은 ai_status NULL(레거시) 과 PENDING 을 합친 값.
 */
public record WishGradesResponse(
        boolean enabled,
        Summary summary,
        List<WishGradeItem> items
) {

    public record Summary(int pending, int grading, int done, int failed, int total) {}
}
