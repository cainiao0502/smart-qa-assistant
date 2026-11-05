package com.nailinai.ragent.config;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import com.nailinai.ragent.user.context.UserIdHolder;

import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

@Component
public class RateLimitInterceptor implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(RateLimitInterceptor.class);

    private final int maxRequests;
    private final long windowMs;
    private final int authMaxRequests;
    private final long authWindowMs;
    private final int uploadMaxRequests;
    private final long uploadWindowMs;
    private int openaiMaxRequests;
    private final long openaiWindowMs;
    /** 无效 API Key 的尝试上限（按来源 IP）：防止 filter 层成为免限流的爆破/放大入口。 */
    private int invalidKeyMaxRequests = 30;
    private long invalidKeyWindowMs = 60_000L;
    private final Map<String, WindowCounter> counters = new ConcurrentHashMap<>();
    /** memory（默认）/ redis：redis 模式下跨实例共享计数 */
    private String backend = "memory";
    private StringRedisTemplate redisTemplate;
    private MeterRegistry meterRegistry;

    public RateLimitInterceptor(
            @Value("${app.ratelimit.chat.max:10}") int maxRequests,
            @Value("${app.ratelimit.chat.window-seconds:60}") int windowSeconds,
            @Value("${app.ratelimit.auth.max:20}") int authMaxRequests,
            @Value("${app.ratelimit.auth.window-seconds:60}") int authWindowSeconds,
            @Value("${app.ratelimit.upload.max:10}") int uploadMaxRequests,
            @Value("${app.ratelimit.upload.window-seconds:60}") int uploadWindowSeconds,
            @Value("${app.ratelimit.openai.max:60}") int openaiMaxRequests,
            @Value("${app.ratelimit.openai.window-seconds:60}") int openaiWindowSeconds) {
        this.maxRequests = maxRequests;
        this.windowMs = windowSeconds * 1000L;
        this.authMaxRequests = authMaxRequests;
        this.authWindowMs = authWindowSeconds * 1000L;
        this.uploadMaxRequests = uploadMaxRequests;
        this.uploadWindowMs = uploadWindowSeconds * 1000L;
        this.openaiMaxRequests = openaiMaxRequests;
        this.openaiWindowMs = openaiWindowSeconds * 1000L;
    }

    @Value("${app.ratelimit.api-key-auth.max:30}")
    public void setInvalidKeyMaxRequests(int invalidKeyMaxRequests) {
        this.invalidKeyMaxRequests = Math.max(1, invalidKeyMaxRequests);
    }

    @Value("${app.ratelimit.api-key-auth.window-seconds:60}")
    public void setInvalidKeyWindowSeconds(int seconds) {
        this.invalidKeyWindowMs = Math.max(1, seconds) * 1000L;
    }

    @Autowired(required = false)
    public void setStringRedisTemplate(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Autowired(required = false)
    public void setMeterRegistry(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    @Value("${app.ratelimit.backend:memory}")
    public void setBackend(String backend) {
        this.backend = backend == null ? "memory" : backend.trim().toLowerCase();
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }

        String bucket = bucketOf(request.getRequestURI());
        String key = bucket + ":" + resolveKey(request);
        long windowMs = windowFor(bucket);
        int max = maxFor(bucket);

        long count = incrementAndGet(bucket, key, max, windowMs);
        if (count > max) {
            reject(response, bucket, key, count, max);
            return false;
        }
        return true;
    }

    /**
     * filter 阶段（MVC 拦截器之前）使用的限流入口。
     *
     * <p>无效 API Key 在 {@code ApiKeyAuthenticationFilter} 就被 401 拦下，永远走不到
     * MVC 拦截器；若不在此处限流，匿名客户端可以对 {@code /v1/**} 无限次发起
     * 历史 key 猜测，每次都触发一次数据库查询。</p>
     */
    public boolean allowAnonymous(String bucket, String clientIp) {
        String key = bucket + ":" + (clientIp == null ? "ip:unknown" : "ip:" + clientIp);
        return incrementAndGet(bucket, key, invalidKeyMaxRequests, invalidKeyWindowMs) <= invalidKeyMaxRequests;
    }

    private long incrementAndGet(String bucket, String key, int max, long windowMs) {
        if (useRedis()) {
            try {
                return checkRedis(key, max, windowMs);
            } catch (RuntimeException ex) {
                // Redis 故障不阻断业务：回退本地计数，跨实例限流在故障窗口内退化为单实例
                if (meterRegistry != null) {
                    meterRegistry.counter("ragent.ratelimit.redis_fallback").increment();
                }
                log.warn("Redis rate limit failed, falling back to memory: {}", ex.getMessage());
            }
        }

        long now = System.currentTimeMillis();
        WindowCounter counter = counters.compute(key, (k, existing) -> {
            if (existing == null || now - existing.windowStart > windowMs) {
                return new WindowCounter(now, new AtomicInteger(0));
            }
            return existing;
        });
        return counter.count.incrementAndGet();
    }

    private boolean useRedis() {
        return "redis".equals(backend) && redisTemplate != null;
    }

    /** Redis 固定窗口：INCR + 首次 EXPIRE；窗口按 epoch 秒切分，跨实例共享 */
    private long checkRedis(String key, int max, long windowMs) {
        long windowSeconds = Math.max(1, windowMs / 1000);
        long windowIndex = System.currentTimeMillis() / 1000 / windowSeconds;
        String redisKey = "ragent:ratelimit:" + key + ":" + windowIndex;
        Long count = redisTemplate.opsForValue().increment(redisKey);
        if (count != null && count == 1) {
            redisTemplate.expire(redisKey, Duration.ofSeconds(windowSeconds * 2));
        }
        return count == null ? max + 1 : count;
    }

    private void reject(HttpServletResponse response, String bucket, String key, long count, int max) {
        if (meterRegistry != null) {
            meterRegistry.counter("ragent.ratelimit.rejected", "bucket", bucket).increment();
        }
        response.setStatus(429);
        response.setContentType("application/json;charset=UTF-8");
        try {
            if ("openai".equals(bucket)) {
                // /v1 客户端按 OpenAI 错误格式解析
                response.getWriter().write("{\"error\":{\"message\":\"Rate limit exceeded\","
                        + "\"type\":\"rate_limit_error\",\"param\":null,\"code\":\"rate_limit_exceeded\"}}");
            } else {
                response.getWriter().write("{\"code\":429,\"message\":\"请求过于频繁，请稍后再试\"}");
            }
            response.getWriter().flush();
        } catch (Exception ignored) {
        }
        log.warn("Rate limit exceeded for bucket={}, key={}, count={}/{}", bucket, key, count, max);
    }

    /**
     * Periodically evict stale entries to prevent memory leak.
     */
    @Scheduled(fixedRateString = "${app.ratelimit.cleanup-interval-ms:300000}")
    public void evictStale() {
        long cutoff = System.currentTimeMillis() - maxWindowMs() * 2;
        counters.entrySet().removeIf(e -> e.getValue().windowStart() < cutoff);
    }

    private long maxWindowMs() {
        return Math.max(Math.max(windowMs, Math.max(authWindowMs, uploadWindowMs)),
                Math.max(openaiWindowMs, invalidKeyWindowMs));
    }

    private String resolveKey(HttpServletRequest request) {
        // 安全：限流 key 绝不能取客户端可伪造的头（历史实现优先读 X-User-Id，
        // 攻击者每请求换一个值即可完全绕过限流）。登录用户取服务端登录态，
        // 匿名请求回退到来源 IP。
        Long userId = UserIdHolder.get();
        if (userId != null) {
            return "user:" + userId;
        }
        String ip = request.getRemoteAddr();
        return "ip:" + ip;
    }

    /**
     * 按路径前缀分桶，让不同接口组使用各自独立的阈值：
     * - auth：登录/注册是爆破入口，匿名请求按 IP 限流（20/60s，兼顾登录失败重试）；
     * - upload：文档上传/索引是大文件 + 计费 API（10/60s）；
     * - chat：其余已注册路径沿用原配置。
     * key 必须带桶前缀，否则各桶会共享同一个计数器，阈值语义就错了。
     */
    private String bucketOf(String path) {
        if (path.startsWith("/api/auth/login") || path.startsWith("/api/auth/register")) {
            return "auth";
        }
        if ((path.startsWith("/api/kb/") && path.contains("/documents"))
                || path.startsWith("/api/documents/")) {
            return "upload";
        }
        // 入站 MCP 与工具回放都会触发 embedding + 向量检索，按 API Key 用户独立计桶
        if (path.startsWith("/v1/") || path.equals("/mcp") || path.startsWith("/mcp/")
                || path.startsWith("/mcp-tools/")) {
            return "openai";
        }
        return "chat";
    }

    private long windowFor(String bucket) {
        return switch (bucket) {
            case "auth" -> authWindowMs;
            case "upload" -> uploadWindowMs;
            case "openai" -> openaiWindowMs;
            default -> windowMs;
        };
    }

    private int maxFor(String bucket) {
        return switch (bucket) {
            case "auth" -> authMaxRequests;
            case "upload" -> uploadMaxRequests;
            case "openai" -> openaiMaxRequests;
            default -> maxRequests;
        };
    }

    private record WindowCounter(long windowStart, AtomicInteger count) {
    }
}
