package com.vgc.service;

import com.vgc.entity.AgentApiKey;
import com.vgc.entity.User;
import com.vgc.repository.AgentApiKeyRepository;
import com.vgc.repository.UserRepository;
import com.vgc.util.AppTime;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

/**
 * AI 에이전트 API 키 발급·조회·폐기·인증.
 * 평문 키는 {@link #issue} 반환값에서 한 번만 노출하고, DB 에는 SHA-256 해시와 앞 8자 접두사만 남긴다.
 */
@Service
public class AgentKeyService {

    public static final String KEY_PREFIX = "gfa_";
    private static final int RANDOM_LENGTH = 40;
    private static final int PREFIX_VISIBLE_LENGTH = 8;
    private static final String ALPHABET =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
    private static final java.time.Duration LAST_USED_TOUCH_INTERVAL = java.time.Duration.ofMinutes(1);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final AgentApiKeyRepository agentApiKeyRepository;
    private final UserRepository userRepository;

    public AgentKeyService(AgentApiKeyRepository agentApiKeyRepository, UserRepository userRepository) {
        this.agentApiKeyRepository = agentApiKeyRepository;
        this.userRepository = userRepository;
    }

    /** 발급 결과. plaintextKey 는 이 응답에서만 존재한다. */
    public record Issued(AgentApiKey key, String plaintextKey) {}

    /**
     * 키 발급. userEmail 계정은 role=ADMIN 이어야 하며, expiresInDays 가 null 이면 만료 없음.
     */
    @Transactional
    public Issued issue(String name, String userEmail, Integer expiresInDays) {
        if (name == null || name.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "키 이름은 필수입니다");
        }
        if (expiresInDays != null && expiresInDays < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "expiresInDays 는 1 이상이어야 합니다");
        }
        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "에이전트 계정을 찾을 수 없습니다"));
        if (!"ADMIN".equals(user.getRole())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "ADMIN 계정만 에이전트 키를 발급받을 수 있습니다");
        }

        String plaintext = generateKey();
        AgentApiKey key = new AgentApiKey();
        key.setName(name.trim());
        key.setKeyPrefix(plaintext.substring(0, PREFIX_VISIBLE_LENGTH));
        key.setKeyHash(sha256Hex(plaintext));
        key.setUser(user);
        LocalDateTime now = AppTime.nowUtc();
        key.setCreatedAt(now);
        key.setExpiresAt(expiresInDays == null ? null : now.plusDays(expiresInDays));
        AgentApiKey saved = agentApiKeyRepository.save(key);
        return new Issued(saved, plaintext);
    }

    /** 전체 키 목록(최신순). 해시·평문은 엔티티에 있어도 응답 DTO 에서 빼야 한다. */
    @Transactional(readOnly = true)
    public List<AgentApiKey> list() {
        return agentApiKeyRepository.findAllByOrderByCreatedAtDesc();
    }

    /** 폐기. 이미 폐기된 키는 그대로 둔다. */
    @Transactional
    public AgentApiKey revoke(Long id) {
        AgentApiKey key = agentApiKeyRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "에이전트 키를 찾을 수 없습니다"));
        if (key.getRevokedAt() == null) {
            key.setRevokedAt(AppTime.nowUtc());
        }
        return key;
    }

    /**
     * 평문 키 인증. 해시로 조회하고 폐기·만료된 키는 거부한다.
     * last_used_at 은 1분에 한 번만 갱신해 요청마다 쓰기가 일어나지 않게 한다.
     */
    @Transactional
    public Optional<AgentApiKey> authenticate(String rawKey) {
        if (rawKey == null || !rawKey.startsWith(KEY_PREFIX)) {
            return Optional.empty();
        }
        Optional<AgentApiKey> found = agentApiKeyRepository.findByKeyHash(sha256Hex(rawKey));
        if (found.isEmpty()) {
            return Optional.empty();
        }
        AgentApiKey key = found.get();
        LocalDateTime now = AppTime.nowUtc();
        if (key.getRevokedAt() != null) {
            return Optional.empty();
        }
        if (key.getExpiresAt() != null && !key.getExpiresAt().isAfter(now)) {
            return Optional.empty();
        }
        if (key.getLastUsedAt() == null || key.getLastUsedAt().isBefore(now.minus(LAST_USED_TOUCH_INTERVAL))) {
            key.setLastUsedAt(now);
        }
        return Optional.of(key);
    }

    /** 평문 키 생성: gfa_ + 40자 (url-safe 64 알파벳, SecureRandom). */
    static String generateKey() {
        StringBuilder sb = new StringBuilder(KEY_PREFIX.length() + RANDOM_LENGTH).append(KEY_PREFIX);
        for (int i = 0; i < RANDOM_LENGTH; i++) {
            sb.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }

    /** SHA-256 hex 소문자 64자. */
    static String sha256Hex(String raw) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(raw.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
