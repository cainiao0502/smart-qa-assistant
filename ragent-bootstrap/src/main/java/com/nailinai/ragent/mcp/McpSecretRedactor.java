package com.nailinai.ragent.mcp;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * MCP 配置中的敏感值脱敏工具。
 *
 * <p>管理端接口此前直接回传 apiKey / headers / environment 原值，
 * 任一管理员会话被 XSS 或中间缓存读取都会泄露第三方凭据。
 * 返回脱敏值时，编辑表单仍能看到「有哪些键」，但拿不到值；
 * 提交时命中 {@link #MASK} 的值由 {@link McpServerRegistry} 还原为原值。</p>
 */
public final class McpSecretRedactor {

    public static final String MASK = "******";

    private static final Pattern SENSITIVE_KEY = Pattern.compile(
            "(?i).*(api[-_]?key|token|secret|password|passwd|authorization|cookie|credential).*");

    /** 形如 {@code --api-key=xxx} / {@code MINIMAX_API_KEY=xxx} 的参数 */
    private static final Pattern INLINE_SECRET = Pattern.compile(
            "(?i)^([^=]*(?:api[-_]?key|token|secret|password|passwd|authorization|cookie|credential)[^=]*)=(.+)$");

    /** 形如 {@code --header Authorization: Bearer xxx} 的下一参数整体掩码 */
    private static final Pattern HEADER_FLAG = Pattern.compile("(?i)^(-{1,2}h(?:eader)?)$");

    /** 形如 {@code --header=Authorization: Bearer xxx} 的行内写法 */
    private static final Pattern INLINE_HEADER = Pattern.compile("(?i)^(-{1,2}h(?:eader)?)=(.+)$");

    /**
     * 日志里的 {@code key: value} / {@code key=value}。
     *
     * <p>值部分先识别 {@code Bearer}/{@code Basic} 前缀并整体掩码：旧的 {@code \S+}
     * 只吃掉 "Bearer"，真正的 token 原样留在日志里。</p>
     */
    private static final Pattern LOG_SECRET = Pattern.compile(
            "(?i)((?:api[-_]?key|token|secret|password|passwd|authorization|cookie)\\s*[:=]\\s*"
                    + "(?:(?:bearer|basic)\\s+)?)\\S+");

    /** JSON 形态：{"apiKey": "sk-..."}。值整体掩码，保留引号与结构。 */
    private static final Pattern JSON_SECRET = Pattern.compile(
            "(?i)(\"?(?:api[-_]?key|token|secret|password|passwd|authorization|cookie)\"?\\s*:\\s*\")([^\"]+)(\")");

    /** ANSI 颜色转义：先剥离再匹配，否则 \S+ 会把 "ESC[32mBearer" 当成一个整体。 */
    private static final Pattern ANSI_ESCAPE = Pattern.compile("\\u001B\\[[0-9;]*[A-Za-z]");

    private McpSecretRedactor() {
    }

    public static boolean isSensitiveKey(String key) {
        return key != null && SENSITIVE_KEY.matcher(key).matches();
    }

    /** 保留键名，值统一替换为 {@link #MASK}。 */
    public static Map<String, String> maskValues(Map<String, String> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        Map<String, String> masked = new LinkedHashMap<>();
        source.forEach((key, value) -> masked.put(key, value == null || value.isEmpty() ? value : MASK));
        return Map.copyOf(masked);
    }

    /** 命令行里敏感开关后面的值（如 {@code --api-key sk-xxx}）同样替换为掩码。 */
    public static List<String> redactLaunchCommand(List<String> command) {
        if (command == null || command.isEmpty()) {
            return List.of();
        }
        String[] result = command.toArray(new String[0]);
        boolean maskNext = false;
        for (int i = 0; i < result.length; i++) {
            String arg = result[i];
            if (arg == null) {
                maskNext = false;
                continue;
            }
            if (maskNext) {
                result[i] = MASK;
                maskNext = false;
                continue;
            }
            // 先处理 --token=abc / --header=Authorization: Bearer abc 这种自带值的写法
            var headerMatcher = INLINE_HEADER.matcher(arg);
            if (headerMatcher.matches()) {
                result[i] = headerMatcher.group(1) + "=" + MASK;
                continue;
            }
            var matcher = INLINE_SECRET.matcher(arg);
            if (matcher.matches()) {
                result[i] = matcher.group(1) + "=" + MASK;
                continue;
            }
            if (HEADER_FLAG.matcher(arg).matches()) {
                // -H/--header 的下一个参数通常是 "Authorization: Bearer ..."
                maskNext = true;
                continue;
            }
            if (arg.startsWith("-") && isSensitiveKey(arg)) {
                maskNext = true;
            }
        }
        return List.of(result);
    }

    /** stderr 中形如 {@code api_key=xxx} 的片段也做掩码，避免日志回显密钥。 */
    public static List<String> redactLogs(List<String> logs) {
        if (logs == null || logs.isEmpty()) {
            return List.of();
        }
        return logs.stream()
                .map(line -> line == null ? null : redactLine(line))
                .toList();
    }

    private static String redactLine(String line) {
        String cleaned = ANSI_ESCAPE.matcher(line).replaceAll("");
        cleaned = JSON_SECRET.matcher(cleaned).replaceAll("$1" + MASK + "$3");
        return LOG_SECRET.matcher(cleaned).replaceAll("$1" + MASK);
    }
}
