package com.duoagent.platform.repository;

import com.duoagent.platform.model.LlmModelConfig;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface LlmModelConfigRepository extends JpaRepository<LlmModelConfig, Long> {
    List<LlmModelConfig> findAllByOrderByDefaultConfigDescUpdatedAtDesc();
    Optional<LlmModelConfig> findFirstByDefaultConfigTrue();
}
