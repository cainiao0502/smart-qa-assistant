package com.nailinai.ragent.eval;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nailinai.ragent.chat.retrieve.KeywordTokenizer;
import com.nailinai.ragent.chat.service.impl.PdfBoxDocumentParser;
import com.nailinai.ragent.chat.service.impl.SemanticTextChunker;
import com.nailinai.ragent.framework.util.TokenEstimateUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 离线生成 data/kb-cloudnexus/eval/seed.sql（手工运行，不参与 CI 测试）。
 *
 * <p>为什么用测试而不是脚本：解析、切片与分词必须复用生产实现
 * （{@link PdfBoxDocumentParser} / {@link SemanticTextChunker} / {@link KeywordTokenizer}），
 * 任何 Python 复刻都会随代码漂移，最终表现为「评估集里的召回率莫名其妙下降」。这里直接调用生产类。</p>
 *
 * <p>运行方式（需要 .env 里配置 EMBEDDING_*）：</p>
 * <pre>
 * mvn -pl ragent-bootstrap -am test -Dtest=EvalSeedGeneratorTest -Deval.seed.generate=true
 * </pre>
 *
 * <p>CI 不设置该系统属性，因此该测试始终跳过；seed.sql 是生成产物。</p>
 */
@EnabledIfSystemProperty(named = "eval.seed.generate", matches = "true")
class EvalSeedGeneratorTest {

    private static final long EVAL_KB_ID = 1L;
    private static final int BATCH_SIZE = 1;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void generateSeedSql() throws Exception {
        Path root = repoRoot();
        Path corpusDir = root.resolve("data/kb-cloudnexus/documents");
        Path seedFile = root.resolve("data/kb-cloudnexus/eval/seed.sql");
        assertThat(corpusDir).as("corpus directory").isDirectory();

        Map<String, String> env = readEnv(root.resolve(".env"));
        String baseUrl = env.getOrDefault("EMBEDDING_BASE_URL", "").replaceAll("/$", "");
        String apiKey = env.getOrDefault("EMBEDDING_API_KEY", "");
        String model = env.getOrDefault("EMBEDDING_MODEL", "");
        assertThat(baseUrl).as("EMBEDDING_BASE_URL in .env").isNotBlank();
        assertThat(apiKey).as("EMBEDDING_API_KEY in .env").isNotBlank();
        assertThat(model).as("EMBEDDING_MODEL in .env").isNotBlank();

        List<Path> docs;
        try (Stream<Path> stream = Files.list(corpusDir)) {
            docs = stream.filter(p -> {
                        String lower = p.getFileName().toString().toLowerCase();
                        return lower.endsWith(".md") || lower.endsWith(".txt") || lower.endsWith(".pdf");
                    })
                    .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .toList();
        }
        assertThat(docs).hasSizeGreaterThanOrEqualTo(50);

        PdfBoxDocumentParser pdfParser = new PdfBoxDocumentParser(200_000);
        SemanticTextChunker chunker = new SemanticTextChunker(500, 80);
        StringBuilder sql = new StringBuilder(1 << 22);
        sql.append("-- ============================================================================\n");
        sql.append("--  评估语料种子（自动生成，勿手改）\n");
        sql.append("--  生成器：EvalSeedGeneratorTest（-Deval.seed.generate=true）\n");
        sql.append("--  语料：data/kb-cloudnexus/documents；解析/切片/分词复用生产实现；embedding 由真实供应商生成。\n");
        sql.append("--  目标：空库（先由 Flyway 执行 db/migration 建表）。kbId=1，owner_user_id=1。\n");
        sql.append("-- ============================================================================\n\n");
        sql.append("INSERT INTO knowledge_base (id, name, description, created_at, updated_at, owner_user_id) ")
                .append("VALUES (1, '云枢智联 CloudNexus 标准测试库', '标准大型 RAG 测试库（95 份文档 / 137 条评估查询）', ")
                .append("CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 1) ON CONFLICT (id) DO NOTHING;\n\n");

        long docId = 1;
        long chunkId = 1;
        int totalChunks = 0;
        for (Path doc : docs) {
            String documentName = doc.getFileName().toString();
            String fileType = documentName.substring(documentName.lastIndexOf('.') + 1).toLowerCase();
            String content = "pdf".equals(fileType)
                    ? pdfParser.parse(doc.toFile())
                    : Files.readString(doc, StandardCharsets.UTF_8);
            List<String> chunks = chunker.split(content);
            assertThat(chunks).as("chunks of %s", documentName).isNotEmpty();

            sql.append("INSERT INTO document (id, kb_id, name, file_type, storage_path, content, status, error_message, created_at, updated_at) VALUES (")
                    .append(docId).append(", ").append(EVAL_KB_ID).append(", ")
                    .append(sqlString(documentName)).append(", ").append(sqlString(fileType)).append(", ")
                    .append(sqlString("kb-cloudnexus/" + documentName)).append(", ")
                    .append(sqlString(content)).append(", 'INDEXED', NULL, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP) ")
                    .append("ON CONFLICT (id) DO NOTHING;\n");

            List<double[]> embeddings = embedInBatches(baseUrl, apiKey, model, chunks);
            assertThat(embeddings).hasSize(chunks.size());
            for (int index = 0; index < chunks.size(); index++) {
                String chunkText = chunks.get(index);
                String tokens = KeywordTokenizer.toTokenString(chunkText);
                sql.append("INSERT INTO document_chunk (id, kb_id, doc_id, chunk_index, chunk_text, chunk_tokens, token_estimate, paragraph_index, embedding) VALUES (")
                        .append(chunkId).append(", ").append(EVAL_KB_ID).append(", ").append(docId).append(", ")
                        .append(index).append(", ")
                        .append(sqlString(chunkText)).append(", ")
                        .append(sqlString(tokens)).append(", ")
                        .append(TokenEstimateUtils.estimate(chunkText)).append(", 0, ")
                        .append(vectorLiteral(embeddings.get(index))).append("::vector) ")
                        .append("ON CONFLICT (id) DO NOTHING;\n");
                chunkId++;
                totalChunks++;
            }
            sql.append('\n');
            docId++;
        }

        sql.append("SELECT setval(pg_get_serial_sequence('knowledge_base', 'id'), GREATEST((SELECT COALESCE(max(id), 1) FROM knowledge_base), 2));\n");
        sql.append("SELECT setval(pg_get_serial_sequence('document', 'id'), GREATEST((SELECT COALESCE(max(id), 1) FROM document), 1));\n");
        sql.append("SELECT setval(pg_get_serial_sequence('document_chunk', 'id'), GREATEST((SELECT COALESCE(max(id), 1) FROM document_chunk), 1));\n");

        Files.writeString(seedFile, sql.toString(), StandardCharsets.UTF_8);
        System.out.printf("generated %s: documents=%d chunks=%d size=%d bytes%n",
                seedFile, docs.size(), totalChunks, Files.size(seedFile));
    }

    private List<double[]> embedInBatches(String baseUrl, String apiKey, String model,
                                          List<String> texts) throws Exception {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                // 该供应商前置 Cloudflare：HTTP/2 协商偶发 "Remote host terminated the handshake"，
                // 固定 HTTP/1.1 更稳；批量设为 1 也避免大请求体触发同样问题。
                .version(HttpClient.Version.HTTP_1_1)
                .build();
        List<double[]> result = new ArrayList<>(texts.size());
        for (int start = 0; start < texts.size(); start += BATCH_SIZE) {
            List<String> batch = texts.subList(start, Math.min(start + BATCH_SIZE, texts.size()));
            result.addAll(embedWithRetry(client, baseUrl, apiKey, model, batch));
        }
        return result;
    }

    private List<double[]> embedWithRetry(HttpClient client, String baseUrl, String apiKey,
                                          String model, List<String> batch) throws Exception {
        Exception last = null;
        for (int attempt = 1; attempt <= 4; attempt++) {
            try {
                return embedOnce(client, baseUrl, apiKey, model, batch);
            } catch (Exception ex) {
                last = ex;
                Thread.sleep(1000L * attempt);
            }
        }
        throw new IllegalStateException("embedding failed after retries: " + last.getMessage(), last);
    }

    private List<double[]> embedOnce(HttpClient client, String baseUrl, String apiKey,
                                     String model, List<String> batch) throws Exception {
        String requestBody = MAPPER.writeValueAsString(Map.of("model", model, "input", batch));
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/embeddings"))
                .timeout(Duration.ofSeconds(60))
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(requestBody, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IllegalStateException("embedding HTTP " + response.statusCode() + ": "
                    + response.body().substring(0, Math.min(300, response.body().length())));
        }
        JsonNode root = MAPPER.readTree(response.body());
        JsonNode data = root.path("data");
        if (!data.isArray() || data.size() != batch.size()) {
            throw new IllegalStateException("embedding response size mismatch: expected "
                    + batch.size() + " got " + (data.isArray() ? data.size() : -1));
        }
        List<JsonNode> items = new ArrayList<>();
        data.forEach(items::add);
        items.sort(Comparator.comparingInt(item -> item.path("index").asInt(0)));

        List<double[]> vectors = new ArrayList<>(items.size());
        for (JsonNode item : items) {
            JsonNode embedding = item.path("embedding");
            if (!embedding.isArray() || embedding.size() != 1024) {
                throw new IllegalStateException("unexpected embedding dimension: "
                        + (embedding.isArray() ? embedding.size() : -1));
            }
            double[] vector = new double[embedding.size()];
            for (int i = 0; i < embedding.size(); i++) {
                vector[i] = embedding.get(i).asDouble();
            }
            vectors.add(vector);
        }
        return vectors;
    }

    private String vectorLiteral(double[] vector) {
        StringBuilder sb = new StringBuilder(vector.length * 10);
        sb.append('\'');
        sb.append('[');
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            // 6 位小数足够（float32 精度约 7 位有效数字），避免 seed.sql 被无意义的
            // double 全精度展开撑大数倍
            sb.append(String.format(java.util.Locale.ROOT, "%.6f", vector[i]));
        }
        sb.append(']');
        sb.append('\'');
        return sb.toString();
    }

    private String sqlString(String value) {
        return "'" + value.replace("'", "''") + "'";
    }

    private Map<String, String> readEnv(Path envFile) throws Exception {
        assertThat(envFile).as("repo-root .env").exists();
        Map<String, String> env = new HashMap<>();
        for (String line : Files.readAllLines(envFile, StandardCharsets.UTF_8)) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#") || !trimmed.contains("=")) {
                continue;
            }
            int index = trimmed.indexOf('=');
            env.put(trimmed.substring(0, index).trim(), trimmed.substring(index + 1).trim());
        }
        return env;
    }

    private Path repoRoot() {
        Path dir = Paths.get("").toAbsolutePath();
        for (int i = 0; i < 4 && dir != null; i++, dir = dir.getParent()) {
            if (Files.exists(dir.resolve("data/kb-cloudnexus/documents")) && Files.exists(dir.resolve(".env"))) {
                return dir;
            }
        }
        throw new IllegalStateException("cannot locate repo root (data/kb-cloudnexus/documents + .env)");
    }
}