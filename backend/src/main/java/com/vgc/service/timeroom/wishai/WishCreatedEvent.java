package com.vgc.service.timeroom.wishai;

/** 덕담 저장 트랜잭션 커밋 후 AI 채점 큐 등록용 이벤트. */
public record WishCreatedEvent(Long wishId) {
}
