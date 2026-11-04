package com.nailinai.ragent.prompt;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 允许在配置中心编辑的 Prompt 模板白名单。
 *
 * <p>只把「可安全热更新、且不与工具/JSON 契约强耦合」的提示词放进来。Planner 的工具协议、
 * 意图分类的 JSON 契约、RAGAS judge 等仍保留在代码里，避免管理员改坏后整条链路失效。</p>
 */
public final class PromptTemplateKeys {

    public static final String CHAT_RAG_SYSTEM = "chat.rag_system";
    public static final String CHAT_RAG_USER = "chat.rag_user";
    public static final String CHAT_GENERAL_SYSTEM = "chat.general_system";
    public static final String CHAT_DIRECT_USER = "chat.direct_user";
    public static final String CHAT_QUERY_REWRITE = "chat.query_rewrite";
    public static final String AGENT_COMPACTION_SYSTEM = "agent.compaction_system";
    public static final String AGENT_COMPACTION_USER = "agent.compaction_user";
    public static final String INGEST_CONTEXTUAL_ENRICHMENT = "ingest.contextual_enrichment";
    public static final String MEMORY_EXTRACT = "memory.extract";

    /**
     * 模板元数据。
     *
     * @param requiredVariables 发布时必须在模板中出现的占位符
     * @param allowedVariables  允许出现的全部占位符（含 required）
     */
    public record Spec(String key,
                       String label,
                       Set<String> requiredVariables,
                       Set<String> allowedVariables) {
        public Spec {
            requiredVariables = Set.copyOf(requiredVariables);
            allowedVariables = Set.copyOf(allowedVariables);
        }
    }

    private static final Map<String, Spec> SPECS = buildSpecs();

    private PromptTemplateKeys() {
    }

    public static Spec require(String key) {
        Spec spec = SPECS.get(key);
        if (spec == null) {
            throw new IllegalArgumentException("Unknown prompt template key: " + key);
        }
        return spec;
    }

    public static Collection<Spec> all() {
        return SPECS.values();
    }

    public static Set<String> allKeys() {
        return SPECS.keySet();
    }

    private static Map<String, Spec> buildSpecs() {
        Map<String, Spec> specs = new LinkedHashMap<>();
        add(specs, CHAT_RAG_SYSTEM, "RAG System Prompt", Set.of(), Set.of());
        add(specs, CHAT_RAG_USER, "RAG User Prompt",
                Set.of("question", "history", "context"),
                Set.of("question", "history", "context", "document_catalog"));
        add(specs, CHAT_GENERAL_SYSTEM, "通用助手 System Prompt", Set.of(), Set.of());
        add(specs, CHAT_DIRECT_USER, "直接回答 User Prompt",
                Set.of("question", "history"), Set.of("question", "history"));
        add(specs, CHAT_QUERY_REWRITE, "查询改写", Set.of("question"), Set.of("question"));
        add(specs, AGENT_COMPACTION_SYSTEM, "上下文压缩 System", Set.of(), Set.of());
        add(specs, AGENT_COMPACTION_USER, "上下文压缩 User",
                Set.of("observations"), Set.of("observations"));
        add(specs, INGEST_CONTEXTUAL_ENRICHMENT, "入库上下文补全",
                Set.of("document_name", "document", "chunk"),
                Set.of("document_name", "document", "chunk"));
        add(specs, MEMORY_EXTRACT, "长期记忆抽取",
                Set.of("question", "answer"), Set.of("question", "answer"));
        // 保留声明顺序：管理端 key 列表需要稳定，Map.copyOf 的迭代顺序未定义
        return java.util.Collections.unmodifiableMap(specs);
    }

    private static void add(Map<String, Spec> specs,
                            String key,
                            String label,
                            Set<String> required,
                            Set<String> allowed) {
        specs.put(key, new Spec(key, label, required, allowed));
    }
}