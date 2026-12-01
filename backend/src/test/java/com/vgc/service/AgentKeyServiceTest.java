package com.vgc.service;

import com.vgc.entity.AgentApiKey;
import com.vgc.entity.User;
import com.vgc.repository.AgentApiKeyRepository;
import com.vgc.repository.UserRepository;
import com.vgc.util.AppTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class AgentKeyServiceTest {

    private AgentApiKeyRepository keyRepo;
    private UserRepository userRepo;
    private AgentKeyService service;
    private User agentUser;

    @BeforeEach
    void setUp() {
        keyRepo = mock(AgentApiKeyRepository.class);
        userRepo = mock(UserRepository.class);
        service = new AgentKeyService(keyRepo, userRepo);
        agentUser = new User();
        agentUser.setEmail("pickle-agent");
        agentUser.setRole("ADMIN");
        when(userRepo.findByEmail("pickle-agent")).thenReturn(Optional.of(agentUser));
        when(keyRepo.save(any(AgentApiKey.class))).thenAnswer(i -> {
            AgentApiKey k = i.getArgument(0);
            if (k.getId() == null) k.setId(1L);
            return k;
        });
    }

    private static String sha256(String raw) throws Exception {
        return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));
    }

    private AgentApiKey activeKey(String plaintext) {
        AgentApiKey k = new AgentApiKey();
        k.setId(5L);
        k.setName("pickle");
        k.setKeyPrefix(plaintext.substring(0, 8));
        k.setUser(agentUser);
        k.setCreatedAt(AppTime.nowUtc());
        return k;
    }

    @Test
    void issueStoresOnlyHashAndPrefix() throws Exception {
        AgentKeyService.Issued issued = service.issue("pickle", "pickle-agent", 30);

        String plaintext = issued.plaintextKey();
        assertThat(plaintext).startsWith("gfa_").hasSize(44);
        assertThat(plaintext.substring(4)).matches("[A-Za-z0-9_-]{40}");

        var captor = org.mockito.ArgumentCaptor.forClass(AgentApiKey.class);
        verify(keyRepo).save(captor.capture());
        AgentApiKey saved = captor.getValue();
        assertThat(saved.getKeyHash()).isEqualTo(sha256(plaintext)).hasSize(64);
        assertThat(saved.getKeyHash()).doesNotContain(plaintext);
        assertThat(saved.getKeyPrefix()).isEqualTo(plaintext.substring(0, 8));
        assertThat(saved.getUser()).isSameAs(agentUser);
        assertThat(saved.getRevokedAt()).isNull();
        assertThat(saved.getExpiresAt()).isAfter(saved.getCreatedAt());
        assertThat(issued.key()).isSameAs(saved);
    }

    @Test
    void issueWithoutExpiryLeavesExpiresAtNull() {
        AgentKeyService.Issued issued = service.issue("pickle", "pickle-agent", null);
        assertThat(issued.key().getExpiresAt()).isNull();
    }

    @Test
    void issueRefusesNonAdminAccount() {
        User normal = new User();
        normal.setEmail("pickle-agent");
        normal.setRole("USER");
        when(userRepo.findByEmail("pickle-agent")).thenReturn(Optional.of(normal));

        assertThatThrownBy(() -> service.issue("pickle", "pickle-agent", null))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(keyRepo, never()).save(any());
    }

    @Test
    void authenticateRejectsUnknownOrMalformedKey() {
        assertThat(service.authenticate(null)).isEmpty();
        assertThat(service.authenticate("not-a-gfa-key")).isEmpty();
        verifyNoInteractions(keyRepo);
    }

    @Test
    void authenticateRejectsRevokedKey() throws Exception {
        String raw = "gfa_" + "a".repeat(40);
        AgentApiKey k = activeKey(raw);
        k.setRevokedAt(AppTime.nowUtc().minusHours(1));
        when(keyRepo.findByKeyHash(anyString())).thenReturn(Optional.of(k));

        assertThat(service.authenticate(raw)).isEmpty();
        verify(keyRepo).findByKeyHash(sha256(raw));
    }

    @Test
    void authenticateRejectsExpiredKey() {
        String raw = "gfa_" + "b".repeat(40);
        AgentApiKey k = activeKey(raw);
        k.setExpiresAt(AppTime.nowUtc().minusSeconds(1));
        when(keyRepo.findByKeyHash(anyString())).thenReturn(Optional.of(k));

        assertThat(service.authenticate(raw)).isEmpty();
    }

    @Test
    void authenticateAcceptsActiveKeyAndTouchesLastUsedOnce() {
        String raw = "gfa_" + "c".repeat(40);
        AgentApiKey k = activeKey(raw);
        k.setExpiresAt(AppTime.nowUtc().plusDays(1));
        when(keyRepo.findByKeyHash(anyString())).thenReturn(Optional.of(k));

        Optional<AgentApiKey> first = service.authenticate(raw);
        assertThat(first).isPresent();
        LocalDateTime firstUse = k.getLastUsedAt();
        assertThat(firstUse).isNotNull();

        // 1분 안의 재요청은 last_used_at 을 갱신하지 않는다
        service.authenticate(raw);
        assertThat(k.getLastUsedAt()).isEqualTo(firstUse);

        // 1분이 지나면 다시 갱신한다
        k.setLastUsedAt(AppTime.nowUtc().minusMinutes(2));
        service.authenticate(raw);
        assertThat(k.getLastUsedAt()).isAfter(AppTime.nowUtc().minusMinutes(1));
    }

    @Test
    void revokeSetsRevokedAtOnce() {
        AgentApiKey k = activeKey("gfa_" + "d".repeat(40));
        when(keyRepo.findById(5L)).thenReturn(Optional.of(k));

        service.revoke(5L);
        LocalDateTime firstRevoke = k.getRevokedAt();
        assertThat(firstRevoke).isNotNull();

        service.revoke(5L);
        assertThat(k.getRevokedAt()).isEqualTo(firstRevoke);
    }
}
