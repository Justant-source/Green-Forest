package com.vgc.security;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SlidingWindowLimiterTest {

    @Test
    void blocksAfterMaxWithinWindow() {
        SlidingWindowLimiter l = new SlidingWindowLimiter(3, 60_000);
        assertTrue(l.tryAcquire("a"));
        assertTrue(l.tryAcquire("a"));
        assertTrue(l.tryAcquire("a"));
        assertFalse(l.tryAcquire("a"));
        assertTrue(l.tryAcquire("b"));
    }

    @Test
    void failureCounterBlocksAtMax() {
        SlidingWindowLimiter l = new SlidingWindowLimiter(2, 60_000);
        assertFalse(l.isBlocked("ip"));
        l.record("ip");
        l.record("ip");
        assertTrue(l.isBlocked("ip"));
    }

    @Test
    void windowExpires() throws Exception {
        SlidingWindowLimiter l = new SlidingWindowLimiter(1, 30);
        assertTrue(l.tryAcquire("a"));
        assertFalse(l.tryAcquire("a"));
        Thread.sleep(50);
        assertTrue(l.tryAcquire("a"));
    }
}
