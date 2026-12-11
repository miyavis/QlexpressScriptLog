package com.example.rulelog.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 简单 IP 固定窗口限流（单进程内存实现，多实例需在网关/Redis 做）。
 *
 * 覆盖 /api/**：执行/公开接口用更严格的桶，其他 API 用宽桶，防止公开 run 被刷爆。
 * 配置 app.rate-limit.enabled / execution-per-minute / general-per-minute。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 100)
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);

    private static final String EXECUTION_PATHS = "/api/executions/run";
    private static final String EXECUTION_RERUN = "/api/executions/rerun";
    private static final String EXECUTION_CHECK = "/api/executions/check";
    private static final String EXECUTION_TRIAL = "/api/executions/trial";
    private static final String COMPARE_RUN = "/api/compare-rules/run";

    private final boolean enabled;
    private final int executionPerMinute;
    private final int generalPerMinute;
    private final boolean useForwardedFor;
    private final Map<String, Window> buckets = new ConcurrentHashMap<>();

    private static final class Window {
        long startMillis;
        int count;
    }

    public RateLimitFilter(
            @Value("${app.rate-limit.enabled:true}") boolean enabled,
            @Value("${app.rate-limit.execution-per-minute:60}") int executionPerMinute,
            @Value("${app.rate-limit.general-per-minute:240}") int generalPerMinute,
            @Value("${app.rate-limit.use-forwarded-for:false}") boolean useForwardedFor) {
        this.enabled = enabled;
        this.executionPerMinute = executionPerMinute;
        this.generalPerMinute = generalPerMinute;
        this.useForwardedFor = useForwardedFor;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!enabled || !request.getRequestURI().startsWith("/api/")) {
            chain.doFilter(request, response);
            return;
        }
        String path = request.getRequestURI();
        boolean execution = path.equals(EXECUTION_PATHS) || path.equals(EXECUTION_RERUN)
                || path.equals(EXECUTION_CHECK) || path.equals(EXECUTION_TRIAL)
                || path.equals(COMPARE_RUN);
        int limit = execution ? executionPerMinute : generalPerMinute;
        if (limit <= 0) {
            chain.doFilter(request, response);
            return;
        }
        String key = clientKey(request) + '|' + (execution ? 'e' : 'g');
        long now = System.currentTimeMillis();
        if (buckets.size() > 10_000) {
            long cutoff = now - 120_000L;
            buckets.entrySet().removeIf(entry -> entry.getValue().startMillis < cutoff);
        }
        Window window = buckets.compute(key, (k, old) -> {
            if (old == null || now - old.startMillis >= 60_000) {
                Window w = new Window();
                w.startMillis = now;
                return w;
            }
            return old;
        });
        if (window.count >= limit) {
            response.setStatus(429);
            response.setContentType("application/json;charset=UTF-8");
            response.setHeader("Retry-After", "60");
            response.getWriter().write("{\"message\":\"请求过于频繁，请稍后重试\"}");
            return;
        }
        window.count++;
        chain.doFilter(request, response);
    }

    private String clientKey(HttpServletRequest request) {
        String ip;
        if (useForwardedFor) {
            String xff = request.getHeader("X-Forwarded-For");
            if (xff != null && !xff.isBlank()) {
                return xff.split(",")[0].trim();
            }
        }
        ip = request.getRemoteAddr();
        return ip == null ? "unknown" : ip;
    }
}
