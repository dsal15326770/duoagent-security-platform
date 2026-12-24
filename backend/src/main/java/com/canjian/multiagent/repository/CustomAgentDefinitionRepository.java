package com.canjian.multiagent.repository;

import com.canjian.multiagent.model.CustomAgentDefinition;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface CustomAgentDefinitionRepository extends JpaRepository<CustomAgentDefinition, Long> {
    List<CustomAgentDefinition> findAllByOrderByAgentIdAsc();
    Optional<CustomAgentDefinition> findByAgentId(Integer agentId);
}
