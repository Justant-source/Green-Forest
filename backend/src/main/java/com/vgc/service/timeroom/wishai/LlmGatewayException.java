package com.vgc.service.timeroom.wishai;

/**
 * LLM 게이트웨이 호출 실패. errorType: CAPACITY, TIMEOUT, CLAUDE_ERROR, HTTP_xxx, NETWORK, EMPTY_TEXT 등.
 * 메시지에는 프롬프트/덕담 본문이 들어가지 않도록 호출 측에서 주의한다.
 */
public class LlmGatewayException extends RuntimeException {
    private final String errorType;
    private final int httpStatus;

    public LlmGatewayException(String errorType, int httpStatus, String message) {
        super(message);
        this.errorType = errorType;
        this.httpStatus = httpStatus;
    }

    public String getErrorType() { return errorType; }

    /** HTTP 상태 코드. 연결 단계 실패면 -1. */
    public int getHttpStatus() { return httpStatus; }
}
