package com.vgc.config;

import com.vgc.repository.UserRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * STOMP CONNECT/SUBSCRIBE 인가 검사. 인터셉터는 트랜잭션 밖에서 돌므로
 * 별도 빈의 @Transactional 메서드로 분리했다.
 * (2026-12-01 대화방(쪽지) 기능 삭제로 /topic/messages/{id} 참여자 검사 제거)
 */
@Component
public class StompSubscriptionGuard {

    private final UserRepository userRepository;

    public StompSubscriptionGuard(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public boolean userExists(String email) {
        return email != null && userRepository.findByEmail(email).isPresent();
    }

    /** 인증된 세션이면 토픽 구독 허용. */
    public boolean canSubscribe(String email, String destination) {
        return email != null && destination != null;
    }
}
