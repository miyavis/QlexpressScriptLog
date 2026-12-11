package com.example.rulelog.loader;

import com.example.rulelog.param.ParamDef;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * 通过 HTTP 远程只读加载规则（SDK 场景下的数据源）。
 *
 * 依赖平台提供的公开接口：
 * - GET {baseUrl}/api/public/rules          → 规则列表（每项含 id）
 * - GET {baseUrl}/api/public/rules/{id}     → 规则详情（含 content 与 params 契约）
 *
 * 与 JdbcRuleLoader/FileRuleLoader 一样实现 RuleLoader，可直接用于
 * RuleEngine.builder().loader(new HttpRuleLoader.builder(baseUrl).token(...).build())。
 *
 * 缓存：默认 30 秒，refresh(id) 可主动失效；404 视为规则不存在（不缓存，避免创建后仍返回 null）。
 * 网络/服务错误抛 IllegalStateException，而不是静默当作"规则不存在"。
 */
public class HttpRuleLoader implements RuleLoader {

    private static final long DEFAULT_CACHE_MILLIS = 30_000L;
    private static final String PATH = "/api/public/rules";

    private final String baseUrl;
    private final String token;
    private final long cacheTtlMillis;
    private final HttpClient http;
    private final ObjectMapper mapper;
    private final Map<String, Cached> cache = new ConcurrentHashMap<>();

    private HttpRuleLoader(Builder b) {
        this.baseUrl = b.baseUrl;
        this.token = b.token;
        this.cacheTtlMillis = b.cacheTtlMillis;
        this.http = b.http;
        this.mapper = b.mapper;
    }

    public static Builder builder(String baseUrl) {
        return new Builder(baseUrl);
    }

    @Override
    public RuleDefinition load(String ruleId) {
        if (ruleId == null || ruleId.isBlank()) {
            throw new IllegalArgumentException("ruleId 不能为空");
        }
        Cached cached = cache.get(ruleId);
        if (cached != null && cached.expiryNanos > System.nanoTime()) {
            return cached.definition;
        }

        String url = baseUrl + PATH + "/" + URLEncoder.encode(ruleId, StandardCharsets.UTF_8).replace("+", "%20");
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .header("Accept", "application/json")
                .timeout(Duration.ofSeconds(10));
        if (token != null && !token.isEmpty()) {
            builder.header("X-Api-Token", token);
        }
        try {
            HttpResponse<String> res = http.send(builder.GET().build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (res.statusCode() == 404) {
                return null;
            }
            if (res.statusCode() != 200) {
                throw new IllegalStateException("加载规则 " + ruleId + " 失败: HTTP " + res.statusCode()
                        + " " + res.body());
            }
            RuleDefinition def = mapper.readValue(res.body(), RuleDefinition.class);
            if (def == null) {
                throw new IllegalStateException("加载规则 " + ruleId + " 失败：响应为空");
            }
            if (def.getId() == null) {
                def.setId(ruleId);
            }
            if (cacheTtlMillis > 0) {
                cache.put(ruleId, new Cached(def, System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(cacheTtlMillis)));
            }
            return def;
        } catch (IOException e) {
            throw new IllegalStateException("加载规则 " + ruleId + " 失败（网络）: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("加载规则 " + ruleId + " 被中断", e);
        }
    }

    @Override
    public List<String> listRuleIds() {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + PATH))
                .header("Accept", "application/json")
                .timeout(Duration.ofSeconds(10));
        if (token != null && !token.isEmpty()) {
            builder.header("X-Api-Token", token);
        }
        try {
            HttpResponse<String> res = http.send(builder.GET().build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (res.statusCode() != 200) {
                throw new IllegalStateException("获取规则列表失败: HTTP " + res.statusCode() + " " + res.body());
            }
            JsonNode arr = mapper.readTree(res.body());
            if (!arr.isArray()) {
                throw new IllegalStateException("规则列表响应不是数组");
            }
            List<String> ids = new ArrayList<>();
            arr.forEach(node -> {
                if (node.has("id") && node.get("id").isTextual()) {
                    ids.add(node.get("id").asText());
                }
            });
            return ids;
        } catch (IOException e) {
            throw new IllegalStateException("获取规则列表失败（网络）: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("获取规则列表被中断", e);
        }
    }

    @Override
    public void refresh(String ruleId) {
        if (ruleId != null) {
            cache.remove(ruleId);
        }
    }

    private static final class Cached {
        final RuleDefinition definition;
        final long expiryNanos;

        Cached(RuleDefinition definition, long expiryNanos) {
            this.definition = definition;
            this.expiryNanos = expiryNanos;
        }
    }

    public static class Builder {
        private final String baseUrl;
        private String token;
        private long cacheTtlMillis = DEFAULT_CACHE_MILLIS;
        private HttpClient http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        private ObjectMapper mapper = new ObjectMapper();

        public Builder(String baseUrl) {
            if (baseUrl == null || baseUrl.isBlank()) {
                throw new IllegalArgumentException("baseUrl 不能为空");
            }
            this.baseUrl = baseUrl.trim().replaceAll("/+$", "");
        }

        public Builder token(String token) {
            this.token = token;
            return this;
        }

        public Builder cacheTtlMillis(long millis) {
            this.cacheTtlMillis = millis;
            return this;
        }

        public Builder httpClient(HttpClient http) {
            this.http = http;
            return this;
        }

        public Builder mapper(ObjectMapper mapper) {
            this.mapper = mapper;
            return this;
        }

        public HttpRuleLoader build() {
            return new HttpRuleLoader(this);
        }
    }
}