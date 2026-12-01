package com.vgc.security;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 인메모리 슬라이딩 윈도우 제한기 (단일 인스턴스 기준, 재시작 시 초기화).
 * 키(예: 클라이언트 IP)별로 windowMs 동안 max 회까지 허용한다.
 */
public class SlidingWindowLimiter {

    private static final int CLEANUP_THRESHOLD = 10_000;

    private final int max;
    private final long windowMs;
    private final ConcurrentHashMap<String, Deque<Long>> hits = new ConcurrentHashMap<>();

    public SlidingWindowLimiter(int max, long windowMs) {
        this.max = max;
        this.windowMs = windowMs;
    }

    /** 현재 한도에 여유가 있으면 1회를 기록하고 true, 한도 초과면 false. */
    public boolean tryAcquire(String key) {
        long now = System.currentTimeMillis();
        maybeCleanup(now);
        Deque<Long> q = hits.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (q) {
            evict(q, now);
            if (q.size() >= max) return false;
            q.addLast(now);
            return true;
        }
    }

    /** 기록하지 않고 한도 초과 여부만 확인. */
    public boolean isBlocked(String key) {
        Deque<Long> q = hits.get(key);
        if (q == null) return false;
        synchronized (q) {
            evict(q, System.currentTimeMillis());
            return q.size() >= max;
        }
    }

    /** 1회 기록 (한도 초과여도 기록). */
    public void record(String key) {
        long now = System.currentTimeMillis();
        maybeCleanup(now);
        Deque<Long> q = hits.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (q) {
            evict(q, now);
            if (q.size() < max) q.addLast(now);
        }
    }

    private void evict(Deque<Long> q, long now) {
        while (!q.isEmpty() && now - q.peekFirst() >= windowMs) q.pollFirst();
    }

    private void maybeCleanup(long now) {
        if (hits.size() < CLEANUP_THRESHOLD) return;
        hits.entrySet().removeIf(e -> {
            Deque<Long> q = e.getValue();
            synchronized (q) {
                evict(q, now);
                return q.isEmpty();
            }
        });
    }
}
