package com.vgc.exception;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import static org.junit.jupiter.api.Assertions.*;

class GlobalExceptionHandlerTest {

    @Test
    void userMessageFromAppCodeIsKept() {
        assertTrue(GlobalExceptionHandler.isUserFacingMessage(new RuntimeException("이미 사용 중인 닉네임입니다.")));
        assertTrue(GlobalExceptionHandler.isUserFacingMessage(new IllegalStateException("한도 초과")));
    }

    @Test
    void frameworkAndLowLevelMessagesAreHidden() {
        assertFalse(GlobalExceptionHandler.isUserFacingMessage(
                new DataIntegrityViolationException("could not execute statement; SQL [insert ...]")));
        assertFalse(GlobalExceptionHandler.isUserFacingMessage(new NullPointerException("Cannot invoke \"x\"")));
        assertFalse(GlobalExceptionHandler.isUserFacingMessage(new ClassCastException("Integer cannot be cast")));
        assertFalse(GlobalExceptionHandler.isUserFacingMessage(new RuntimeException((String) null)));
    }

    @Test
    void runtimeExceptionRaisedOutsideAppCodeIsHidden() {
        try {
            java.util.List.of(1).add(2);
        } catch (RuntimeException e) {
            assertFalse(GlobalExceptionHandler.isUserFacingMessage(e));
        }
        try {
            Integer.parseInt("x");
        } catch (RuntimeException e) {
            assertFalse(GlobalExceptionHandler.isUserFacingMessage(e));
        }
    }
}
