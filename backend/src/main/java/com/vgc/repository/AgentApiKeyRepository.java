package com.vgc.repository;

import com.vgc.entity.AgentApiKey;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AgentApiKeyRepository extends JpaRepository<AgentApiKey, Long> {
    Optional<AgentApiKey> findByKeyHash(String keyHash);
    List<AgentApiKey> findAllByOrderByCreatedAtDesc();
}
