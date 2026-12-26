package com.canjian.multiagent.service;

import com.canjian.multiagent.model.CustomAgentDefinition;
import com.canjian.multiagent.repository.AgentTaskExecutionRepository;
import com.canjian.multiagent.repository.CustomAgentDefinitionRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
public class CustomAgentService {
    public static final int FIRST_CUSTOM_AGENT_ID = 1001;
    private static final Set<String> PHASES = Set.of("P0_CONTROL", "P1_RECON", "P1_REVERSE_ANALYSIS", "P2_SPECIALIST_VALIDATION",
            "P4_FOOTHOLD_RECON", "P5_HOST_PATHS", "P6_IDENTITY_PATHS", "P7_PATH_MODEL",
            "P7_PATH_VALIDATE", "P8_QA", "P8_CHAIN_QA", "P9_REPORT");

    public record Input(String name, String team, String role, String phase, String instructions, String knowledgePath,
                        List<Integer> dependsOnIds, Boolean enabled) {}
    public record View(Long id, Integer agentId, String code, String name, String team, String role,
                       String phase, String instructions, String knowledgePath, List<Integer> dependsOnIds, String outputFile,
                       boolean enabled, java.time.Instant createdAt, java.time.Instant updatedAt) {}

    private final CustomAgentDefinitionRepository definitions;
    private final AgentTaskExecutionRepository tasks;
    private final SkillRegistryService skills;
    private final KnowledgeOverlayService knowledge;
    private final ObjectMapper json;

    public CustomAgentService(CustomAgentDefinitionRepository definitions, AgentTaskExecutionRepository tasks,
                              SkillRegistryService skills, KnowledgeOverlayService knowledge, ObjectMapper json) {
        this.definitions = definitions;
        this.tasks = tasks;
        this.skills = skills;
        this.knowledge = knowledge;
        this.json = json;
    }

    @Transactional(readOnly = true)
    public List<View> list() {
        return definitions.findAllByOrderByAgentIdAsc().stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public View get(Long id) { return view(require(id)); }

    @Transactional(readOnly = true)
    public CustomAgentDefinition requireEnabledForRun(Long id) {
        CustomAgentDefinition definition = require(id);
        if (!definition.isEnabled()) throw new IllegalArgumentException("自定义智能体 #" + definition.getAgentId() + " 已停用");
        knowledgeSnapshot(definition); // fail closed before adding a task to a live run
        return definition;
    }

    @Transactional
    public View create(Input input) {
        CustomAgentDefinition definition = new CustomAgentDefinition();
        apply(definition, input, null);
        definition.setOutputFile("pending-custom-agent-report.md");
        // Database-generated identity makes IDs stable and collision-free across restarts.
        definition = definitions.saveAndFlush(definition);
        long agentId = 1000L + definition.getId();
        if (agentId > Integer.MAX_VALUE) throw new IllegalStateException("自定义智能体编号已用尽");
        definition.setAgentId((int) agentId);
        definition.setOutputFile("custom-agent-" + agentId + "-report.md");
        return view(definitions.save(definition));
    }

    @Transactional
    public View update(Long id, Input input) {
        CustomAgentDefinition definition = require(id);
        apply(definition, input, definition.getAgentId());
        return view(definitions.save(definition));
    }

    @Transactional
    public void delete(Long id) {
        CustomAgentDefinition definition = require(id);
        if (tasks.existsByAgentId(definition.getAgentId())) {
            throw new IllegalStateException("该智能体已用于任务，不能删除历史定义；请编辑为停用，历史任务快照仍可复核");
        }
        for (CustomAgentDefinition other : definitions.findAllByOrderByAgentIdAsc()) {
            if (!Objects.equals(other.getId(), id) && dependencies(other).contains(definition.getAgentId())) {
                throw new IllegalStateException("其他自定义智能体依赖该定义，请先移除其上游引用");
            }
        }
        definitions.delete(definition);
    }

    /** Called before a run is persisted; no unknown/disabled definition may be silently skipped. */
    @Transactional(readOnly = true)
    public List<CustomAgentDefinition> validateSelected(Set<Integer> ids) {
        if (ids == null || ids.isEmpty()) return List.of();
        List<CustomAgentDefinition> chosen = new ArrayList<>();
        for (Integer agentId : ids) {
            if (agentId == null) throw new IllegalArgumentException("智能体编号不能为空");
            if (agentId < FIRST_CUSTOM_AGENT_ID) continue;
            CustomAgentDefinition definition = definitions.findByAgentId(agentId)
                    .orElseThrow(() -> new IllegalArgumentException("自定义智能体 #" + agentId + " 不存在"));
            if (!definition.isEnabled()) throw new IllegalArgumentException("自定义智能体 #" + agentId + " 已停用");
            for (Integer dep : dependencies(definition)) {
                if (!ids.contains(dep)) {
                    throw new IllegalArgumentException("自定义智能体 #" + agentId + " 的上游 #" + dep + " 未选中，请一并选择后发起任务");
                }
            }
            chosen.add(definition);
        }
        chosen.sort(Comparator.comparing(CustomAgentDefinition::getAgentId));
        return chosen;
    }

    public List<Integer> dependencies(CustomAgentDefinition definition) {
        try {
            return json.readValue(definition.getDependsOnIdsJson(), new TypeReference<List<Integer>>() {});
        } catch (Exception e) {
            throw new IllegalStateException("自定义智能体依赖定义损坏：#" + definition.getAgentId(), e);
        }
    }

    public String knowledgeSnapshot(CustomAgentDefinition definition) {
        if (definition.getKnowledgePath() == null) return null;
        String content = knowledge.customKnowledge(definition.getKnowledgePath());
        if (content.length() > 16000) throw new IllegalArgumentException("自定义智能体绑定的知识文档超过 16000 字符上下文上限");
        return content;
    }

    private CustomAgentDefinition require(Long id) {
        return definitions.findById(id).orElseThrow(() -> new IllegalArgumentException("自定义智能体不存在：" + id));
    }

    private void apply(CustomAgentDefinition definition, Input input, Integer agentId) {
        if (input == null) throw new IllegalArgumentException("智能体定义不能为空");
        definition.setName(required(input.name(), "名称", 100));
        String team = required(input.team() == null || input.team().isBlank() ? "custom" : input.team(), "团队", 64);
        if (!team.matches("[A-Za-z][A-Za-z0-9_-]*")) throw new IllegalArgumentException("团队标识仅允许英文、数字、下划线和连字符");
        definition.setTeam(team);
        definition.setRole(required(input.role(), "职责", 1000));
        String phase = input.phase() == null || input.phase().isBlank() ? "P2_SPECIALIST_VALIDATION" : input.phase().trim();
        if (!PHASES.contains(phase)) throw new IllegalArgumentException("不支持的编排阶段：" + phase);
        definition.setPhase(phase);
        definition.setInstructions(required(input.instructions(), "执行指令", 8000));
        String knowledgePath = input.knowledgePath() == null ? "" : input.knowledgePath().trim();
        if (!knowledgePath.isEmpty()) {
            if (knowledgePath.length() > 128) throw new IllegalArgumentException("知识文档路径过长");
            String content = knowledge.customKnowledge(knowledgePath);
            if (content.length() > 16000) throw new IllegalArgumentException("绑定的知识文档超过 16000 字符上下文上限");
        }
        definition.setKnowledgePath(knowledgePath.isEmpty() ? null : knowledgePath);
        List<Integer> deps = input.dependsOnIds() == null ? List.of() : input.dependsOnIds();
        if (deps.size() > 32 || new HashSet<>(deps).size() != deps.size()) throw new IllegalArgumentException("依赖编号不可重复，最多 32 个");
        for (Integer dep : deps) {
            if (dep == null || dep <= 0) throw new IllegalArgumentException("依赖编号必须为正整数");
            if (dep < FIRST_CUSTOM_AGENT_ID) {
                if (skills.getAgent(dep).isEmpty()) throw new IllegalArgumentException("依赖的内置智能体不存在：#" + dep);
            } else {
                if (agentId != null && dep >= agentId) throw new IllegalArgumentException("自定义智能体只能依赖较早创建的自定义智能体，防止循环依赖");
                CustomAgentDefinition parent = definitions.findByAgentId(dep)
                        .orElseThrow(() -> new IllegalArgumentException("依赖的自定义智能体不存在：#" + dep));
                if (!parent.isEnabled()) throw new IllegalArgumentException("依赖的自定义智能体已停用：#" + dep);
            }
        }
        try { definition.setDependsOnIdsJson(json.writeValueAsString(deps)); }
        catch (Exception e) { throw new IllegalArgumentException("依赖编号编码失败", e); }
        definition.setEnabled(input.enabled() == null || input.enabled());
    }

    private String required(String raw, String label, int maxLength) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty() || value.length() > maxLength) throw new IllegalArgumentException(label + "必填且最多 " + maxLength + " 字符");
        if (value.indexOf('\0') >= 0) throw new IllegalArgumentException(label + "含非法字符");
        return value;
    }

    private View view(CustomAgentDefinition definition) {
        return new View(definition.getId(), definition.getAgentId(),
                "CJ-" + definition.getAgentId() + "-" + definition.getName(), definition.getName(),
                definition.getTeam(), definition.getRole(), definition.getPhase(), definition.getInstructions(), definition.getKnowledgePath(),
                dependencies(definition), definition.getOutputFile(), definition.isEnabled(),
                definition.getCreatedAt(), definition.getUpdatedAt());
    }
}
