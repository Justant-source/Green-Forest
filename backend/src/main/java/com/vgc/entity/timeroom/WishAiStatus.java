package com.vgc.entity.timeroom;

/** 덕담 AI 채점 상태. DB에서 NULL 은 이 기능 이전의 레거시 행이며 PENDING 과 동일하게 취급한다. */
public enum WishAiStatus {
    PENDING,
    GRADING,
    DONE,
    FAILED
}
