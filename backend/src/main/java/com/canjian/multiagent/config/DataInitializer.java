package com.canjian.multiagent.config;

import com.canjian.multiagent.model.AssessmentRun;
import com.canjian.multiagent.model.LlmModelConfig;
import com.canjian.multiagent.model.McpServerConfig;
import com.canjian.multiagent.model.ProxyProfile;
import com.canjian.multiagent.model.SecurityFinding;
import com.canjian.multiagent.model.UserAccount;
import com.canjian.multiagent.repository.*;
import com.canjian.multiagent.service.FindingReproductionService;
import com.canjian.multiagent.service.FindingQaPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
public class DataInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DataInitializer.class);

    private final AssessmentRunRepository runRepo;
    private final SecurityFindingRepository findingRepo;
    private final LlmModelConfigRepository modelConfigRepo;
    private final ProxyProfileRepository proxyProfileRepo;
    private final McpServerConfigRepository mcpServerRepo;
    private final UserAccountRepository userRepo;
    private final FindingReproductionService reproductionService;
    private final JdbcTemplate jdbcTemplate;

    public DataInitializer(
            AssessmentRunRepository runRepo,
            SecurityFindingRepository findingRepo,
            LlmModelConfigRepository modelConfigRepo,
            ProxyProfileRepository proxyProfileRepo,
            McpServerConfigRepository mcpServerRepo,
            UserAccountRepository userRepo,
            FindingReproductionService reproductionService,
            JdbcTemplate jdbcTemplate
    ) {
        this.runRepo = runRepo;
        this.findingRepo = findingRepo;
        this.modelConfigRepo = modelConfigRepo;
        this.proxyProfileRepo = proxyProfileRepo;
        this.mcpServerRepo = mcpServerRepo;
        this.userRepo = userRepo;
        this.reproductionService = reproductionService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void run(String... args) {
        ensureColumnWidths();
        seedDefaultModelsAndProxies();
        seedDefaultMcpServers();
        reconcileFindingReproductionQuality();
        backfillRunOwners();
    }

    /**
     * Re-evaluates persisted findings without manufacturing payloads, responses or commands.
     * Historical/template records stay visible, but cannot retain a VERIFIED state until a user
     * supplies a real replayable packet and the independent QA gate approves it again.
     */
    private void reconcileFindingReproductionQuality() {
        List<SecurityFinding> all = findingRepo.findAll();
        if (all.isEmpty()) return;

        int complete = 0;
        int needsDetail = 0;
        int evidenceGenerated = 0;
        for (SecurityFinding finding : all) {
            // Legacy/imported rows that only contain the APPROVED string do not prove an
            // independent decision.  Fail closed and require a fresh authenticated review.
            if ("APPROVED".equalsIgnoreCase(finding.getQaStatus())
                    && !FindingQaPolicy.isIndependentlyApproved(finding)) {
                FindingQaPolicy.resetToPending(finding);
            }
            FindingReproductionService.Assessment assessment = reproductionService.assessAndApply(finding);
            if (!assessment.complete()) {
                needsDetail++;
                if ("APPROVED".equalsIgnoreCase(finding.getQaStatus())) {
                    FindingQaPolicy.resetToPending(finding);
                }
                continue;
            }

            complete++;
            boolean evidenceMissing = finding.getReproductionEvidencePath() == null
                    || finding.getReproductionEvidencePath().isBlank()
                    || finding.getReproductionEvidenceSha256() == null
                    || finding.getReproductionEvidenceSha256().isBlank();
            if (!evidenceMissing) continue;

            try {
                AssessmentRun run = runRepo.findById(finding.getRunId())
                        .orElseThrow(() -> new IllegalStateException("Run not found: " + finding.getRunId()));
                reproductionService.writeEvidencePackage(run, finding);
                evidenceGenerated++;
            } catch (Exception e) {
                finding.setReproductionQualityStatus("INCOMPLETE");
                finding.setVerificationStatus("NEEDS_DETAIL");
                FindingQaPolicy.resetToPending(finding);
                finding.setReproductionQualityIssues("reproductionEvidence: " + e.getMessage());
                needsDetail++;
                complete--;
            }
        }
        findingRepo.saveAll(all);
        log.info("Reconciled finding reproduction quality: total={}, complete={}, needsDetail={}, evidenceGenerated={}",
                all.size(), complete, needsDetail, evidenceGenerated);
    }

    private void ensureColumnWidths() {
        List<String> ddls = List.of(
                "ALTER TABLE agent_task_executions ALTER COLUMN agent_code VARCHAR(128)",
                "ALTER TABLE agent_task_executions ALTER COLUMN phase VARCHAR(64)",
                "ALTER TABLE agent_task_executions ALTER COLUMN weight VARCHAR(64)",
                "ALTER TABLE agent_task_executions ALTER COLUMN env_constraint VARCHAR(200)",
                "ALTER TABLE agent_task_executions ALTER COLUMN legal_risk VARCHAR(200)",
                "ALTER TABLE agent_task_executions ALTER COLUMN output_file VARCHAR(2000)",
                "ALTER TABLE agent_task_executions ALTER COLUMN role VARCHAR(2000)",
                "ALTER TABLE agent_task_executions ALTER COLUMN trigger_rule VARCHAR(1000)",
                "ALTER TABLE assessment_runs ALTER COLUMN current_phase VARCHAR(64)",
                "UPDATE security_findings SET row_version = 0 WHERE row_version IS NULL"
        );
        for (String sql : ddls) {
            try {
                jdbcTemplate.execute(sql);
            } catch (Exception ignored) {
            }
        }
    }

    private void seedDefaultModelsAndProxies() {
        if (modelConfigRepo.count() == 0) {
            LlmModelConfig m1 = new LlmModelConfig();
            m1.setName("DeepSeek-R1 深度推理（默认模板）");
            m1.setProvider("DEEPSEEK");
            m1.setBaseUrl("https://api.deepseek.com/v1");
            m1.setModelId("deepseek-reasoner");
            m1.setTemperature(0.2);
            m1.setMaxTokens(8192);
            m1.setTimeoutSeconds(120);
            m1.setRoleBinding("ALL");
            m1.setEnabled(false);
            m1.setDefaultConfig(true);
            m1.setNotes("适用于复杂多智能体总控推理与攻击链分析，填入 API Key 后即可点击连通性测试。");

            LlmModelConfig m2 = new LlmModelConfig();
            m2.setName("通义千问 Qwen-Max（阿里云百炼）");
            m2.setProvider("QWEN");
            m2.setBaseUrl("https://dashscope.aliyuncs.com/compatible-mode/v1");
            m2.setModelId("qwen-max");
            m2.setTemperature(0.2);
            m2.setMaxTokens(8192);
            m2.setTimeoutSeconds(120);
            m2.setRoleBinding("DETECTION");
            m2.setEnabled(false);
            m2.setNotes("国内直连低延迟，适合大规模并行安全检测智能体。");

            LlmModelConfig m3 = new LlmModelConfig();
            m3.setName("OpenAI GPT-4.1 协同主力");
            m3.setProvider("OPENAI");
            m3.setBaseUrl("https://api.openai.com/v1");
            m3.setModelId("gpt-4.1");
            m3.setTemperature(0.2);
            m3.setMaxTokens(16384);
            m3.setTimeoutSeconds(120);
            m3.setRoleBinding("COMMANDER");
            m3.setEnabled(false);
            m3.setNotes("支持 OpenAI 官方或兼容中转网关，如使用中转站可直接修改接口地址。");

            LlmModelConfig m4 = new LlmModelConfig();
            m4.setName("本地 Ollama Qwen2.5（内网免密钥）");
            m4.setProvider("OLLAMA");
            m4.setBaseUrl("http://127.0.0.1:11434/v1");
            m4.setModelId("qwen2.5:14b");
            m4.setTemperature(0.15);
            m4.setMaxTokens(8192);
            m4.setTimeoutSeconds(180);
            m4.setRoleBinding("QA_REPORT");
            m4.setEnabled(false);
            m4.setNotes("适合数据不出内网的离线环境，启动本机 Ollama 服务后免密钥直接测通。");

            modelConfigRepo.saveAll(List.of(m1, m2, m3, m4));
            log.info("Seeded {} starter LLM model templates", modelConfigRepo.count());
        }

        if (proxyProfileRepo.count() == 0) {
            ProxyProfile p1 = new ProxyProfile();
            p1.setName("本地抓包审计代理（8080）");
            p1.setProtocol("HTTP");
            p1.setHost("127.0.0.1");
            p1.setPort(8080);
            p1.setExitRegion("本地回环抓包");
            p1.setBypassHosts("localhost,127.0.0.1");
            p1.setEnabled(false);
            p1.setDefaultConfig(true);
            p1.setNotes("用于串联本地 Burp / MITM 审计代理记录授权测试流量与证据。");

            ProxyProfile p2 = new ProxyProfile();
            p2.setName("本地 SOCKS5 隧道代理（10808）");
            p2.setProtocol("SOCKS5");
            p2.setHost("127.0.0.1");
            p2.setPort(10808);
            p2.setExitRegion("本地加密隧道");
            p2.setBypassHosts("localhost,127.0.0.1,10.0.0.0/8");
            p2.setEnabled(false);
            p2.setNotes("适用于需要通过 SOCKS5 出口访问目标或外部大模型接口的场景。");

            proxyProfileRepo.saveAll(List.of(p1, p2));
            log.info("Seeded {} starter proxy IP profiles", proxyProfileRepo.count());
        }
    }

    private void seedDefaultMcpServers() {
        if (mcpServerRepo.count() > 0) return;
        List<McpServerConfig> defaults = List.of(
                buildMcp("web-recon-http-mcp", "Web 资产测绘与 HTTP 核查 MCP", "STREAMABLE_HTTP",
                        "http://127.0.0.1:8931/mcp", "[]", "[\"HTTP_PROXY\"]",
                        "[\"asset_discovery\",\"http_replay\",\"api_schema\",\"tls_probe\"]",
                        "[2,3,4,5,7,8,9,10,11,12,40]", false,
                        "为侦察测绘与 Web/API 专项智能体提供受控 HTTP 重放、TLS 与资产探测工具接口"),
                buildMcp("browser-devtools-mcp", "无头浏览器与 DOM 动态分析 MCP", "STDIO",
                        "npx", "[\"-y\",\"@modelcontextprotocol/server-playwright\"]", "[\"BROWSER_HEADLESS\"]",
                        "[\"browser_automation\",\"dom_xss_verify\",\"oauth_flow\",\"screenshot\"]",
                        "[2,6,8,33,65]", false,
                        "支持客户端渲染页面抓取、前端 DOM 审计、OAuth 登录流与小程序/Web3 前端复核"),
                buildMcp("code-sast-audit-mcp", "白盒源码检索与 SAST 审计 MCP", "STDIO",
                        "python3", "[\"-m\",\"sast_mcp_server\"]", "[\"WORKSPACE_ROOT\"]",
                        "[\"ast_search\",\"taint_trace\",\"patch_diff\",\"sbom_diff\"]",
                        "[13,14,15,16,17,18,45,46,47]", false,
                        "辅助零日白盒与供应链智能体完成 AST 检索、污点路径追踪与补丁差异比对"),
                buildMcp("binary-re-mcp", "二进制逆向与移动脱壳分析 MCP", "STREAMABLE_HTTP",
                        "http://127.0.0.1:8942/mcp", "[]", "[\"GHIDRA_HOME\",\"JADX_HOME\"]",
                        "[\"apk_decompile\",\"elf_pe_analysis\",\"symbol_xref\",\"firmware_extract\"]",
                        "[29,30,31,48,49,52,54]", false,
                        "面向移动端 APK/IPA 及底层固件/内核智能体的只读反编译与符号交叉引用服务（默认关闭，按需启用）"),
                buildMcp("cloud-k8s-audit-mcp", "云原生 IAM 与 K8s 只读审计 MCP", "STREAMABLE_HTTP",
                        "http://127.0.0.1:8953/mcp", "[]", "[\"KUBECONFIG_RO\"]",
                        "[\"iam_policy_check\",\"k8s_rbac_audit\",\"container_image_scan\"]",
                        "[25,26,27,28]", false,
                        "为云与容器集群智能体提供只读配置基线核查与镜像扫描工具入口")
        );
        mcpServerRepo.saveAll(defaults);
        log.info("Seeded {} curated MCP tool server configuration templates", defaults.size());
    }

    private McpServerConfig buildMcp(
            String code, String name, String transport, String endpoint,
            String argsJson, String envKeysJson, String capsJson, String boundAgentsJson,
            boolean enabled, String notes
    ) {
        McpServerConfig c = new McpServerConfig();
        c.setCode(code);
        c.setName(name);
        c.setTransportType(transport);
        c.setEndpointOrCommand(endpoint);
        c.setArgsJson(argsJson);
        c.setEnvKeysJson(envKeysJson);
        c.setCapabilitiesJson(capsJson);
        c.setBoundAgentIdsJson(boundAgentsJson);
        c.setEnabled(enabled);
        c.setNotes(notes);
        return c;
    }

    private void backfillRunOwners() {
        UserAccount admin = userRepo.findByUsernameIgnoreCase("admin").orElse(null);
        if (admin == null) return;
        List<AssessmentRun> toSave = new ArrayList<>();
        for (AssessmentRun r : runRepo.findAll()) {
            if (r.getOwnerUserId() == null) {
                r.setOwnerUserId(admin.getId());
                r.setOwnerUsername(admin.getUsername());
                toSave.add(r);
            }
        }
        if (!toSave.isEmpty()) {
            runRepo.saveAll(toSave);
            log.info("Assigned {} legacy runs to default admin owner for tenant isolation", toSave.size());
        }
    }
}
