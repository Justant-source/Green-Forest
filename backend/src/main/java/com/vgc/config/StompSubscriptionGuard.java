package com.vgc.config;

import com.vgc.entity.Conversation;
import com.vgc.repository.ConversationRepository;
import com.vgc.repository.UserRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * STOMP SUBSCRIBE 인가 검사. 인터셉터는 트랜잭션 밖에서 돌므로 (Conversation 의 user1/user2 가 LAZY)
 * 별도 빈의 @Transactional 메서드로 분리했다.
 */
@Component
public class StompSubscriptionGuard {

    private static final Pattern CONVERSATION_TOPIC = Pattern.compile("^/topic/messages/([^/]+)/?$");

    private final ConversationRepository conversationRepository;
    private final UserRepository userRepository;

    public StompSubscriptionGuard(ConversationRepository conversationRepository, UserRepository userRepository) {
        this.conversationRepository = conversationRepository;
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public boolean userExists(String email) {
        return email != null && userRepository.findByEmail(email).isPresent();
    }

    /** /topic/messages/{id} 는 대화 참여자만, 그 외 토픽은 인증된 세션이면 허용. */
    @Transactional(readOnly = true)
    public boolean canSubscribe(String email, String destination) {
        if (email == null || destination == null) return false;
        Matcher m = CONVERSATION_TOPIC.matcher(destination);
        if (destination.startsWith("/topic/messages") && !m.matches()) {
            return false; // /topic/messages/** 와일드카드·변형 경로 차단
        }
        if (!m.matches()) return true;
        long conversationId;
        try {
            conversationId = Long.parseLong(m.group(1));
        } catch (NumberFormatException e) {
            return false;
        }
        Conversation conv = conversationRepository.findById(conversationId).orElse(null);
        if (conv == null) return false;
        return userRepository.findByEmail(email)
                .map(u -> u.getId().equals(conv.getUser1().getId()) || u.getId().equals(conv.getUser2().getId()))
                .orElse(false);
    }
}
