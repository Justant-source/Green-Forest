package com.vgc.config;

import com.vgc.dto.MessageRequest;
import com.vgc.dto.MessageResponse;
import com.vgc.entity.User;
import com.vgc.repository.UserRepository;
import com.vgc.security.JwtUtil;
import com.vgc.service.ConversationService;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

import java.security.Principal;
import java.util.List;

@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    private final JwtUtil jwtUtil;

    private final StompSubscriptionGuard guard;

    public WebSocketConfig(JwtUtil jwtUtil, StompSubscriptionGuard guard) {
        this.jwtUtil = jwtUtil;
        this.guard = guard;
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry config) {
        config.enableSimpleBroker("/topic");
        config.setApplicationDestinationPrefixes("/app");
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws")
                .setAllowedOriginPatterns("*");
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(new ChannelInterceptor() {
            @Override
            public Message<?> preSend(Message<?> message, MessageChannel channel) {
                StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
                if (accessor == null || accessor.getCommand() == null) {
                    return message;
                }
                StompCommand command = accessor.getCommand();

                if (StompCommand.CONNECT.equals(command)) {
                    // 유효한 JWT 없이는 CONNECT 거부 (프론트는 CONNECT 네이티브 헤더 Authorization 으로 전달)
                    List<String> authHeader = accessor.getNativeHeader("Authorization");
                    if (authHeader == null || authHeader.isEmpty() || authHeader.get(0) == null) {
                        throw new MessageDeliveryException("Unauthorized");
                    }
                    String token = authHeader.get(0);
                    if (token.startsWith("Bearer ")) {
                        token = token.substring(7);
                    }
                    if (!jwtUtil.validateToken(token)) {
                        throw new MessageDeliveryException("Unauthorized");
                    }
                    String email = jwtUtil.extractEmail(token);
                    if (!guard.userExists(email)) {
                        throw new MessageDeliveryException("Unauthorized");
                    }
                    accessor.setUser(new UsernamePasswordAuthenticationToken(email, null, List.of()));
                } else if (StompCommand.SUBSCRIBE.equals(command) || StompCommand.SEND.equals(command)) {
                    Principal user = accessor.getUser();
                    if (user == null) {
                        throw new MessageDeliveryException("Unauthorized");
                    }
                    if (StompCommand.SUBSCRIBE.equals(command)
                            && !guard.canSubscribe(user.getName(), accessor.getDestination())) {
                        throw new MessageDeliveryException("Forbidden");
                    }
                }
                return message;
            }
        });
    }
}
