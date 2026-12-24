package com.canjian.multiagent.repository;

import com.canjian.multiagent.model.McpServerConfig;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface McpServerConfigRepository extends JpaRepository<McpServerConfig, Long> {
    List<McpServerConfig> findAllByOrderByEnabledDescUpdatedAtDesc();
    Optional<McpServerConfig> findByCodeIgnoreCase(String code);
}
