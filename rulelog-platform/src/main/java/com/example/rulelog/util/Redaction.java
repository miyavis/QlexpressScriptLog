package com.example.rulelog.util;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 参数脱敏：公开接口/审计里只保留非敏感字段，敏感键值替换为 ***。
 *
 * 按"键名"判断不完美（自定义键可能包含敏感值），因此生产建议：
 * - 执行记录/审计要求登录（app.security.records-require-auth=true），
 * - 或不要把密钥/身份证/手机号等放入脚本参数。
 */
public final class Redaction {

    public static final String MASK = "***";

    private static final Pattern SENSITIVE_KEY = Pattern.compile(
            "(?i)(password|passwd|pwd|token|secret|api[_-]?key|access[_-]?key|private[_-]?key"
                    + "|credential|card(?:number)?\\b|cvv|cvc|id[_-]?card|idcard|phone|mobile|email|address)");

    private Redaction() {
    }

    public static boolean isSensitiveKey(String key) {
        return key != null && SENSITIVE_KEY.matcher(key).find();
    }

    /** 递归脱敏 Map/List；非敏感字段保留，敏感字段整值替换。 */
    public static Object redact(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> out = new LinkedHashMap<>();
            map.forEach((k, v) -> {
                String key = String.valueOf(k);
                out.put(key, isSensitiveKey(key) ? MASK : redact(v));
            });
            return out;
        }
        if (value instanceof List<?> list) {
            List<Object> out = new ArrayList<>(list.size());
            list.forEach(item -> out.add(redact(item)));
            return out;
        }
        return value;
    }

    public static Map<String, Object> redactParams(Map<String, Object> params) {
        if (params == null) return new LinkedHashMap<>();
        Map<String, Object> out = new LinkedHashMap<>(params.size());
        params.forEach((k, v) -> out.put(k, isSensitiveKey(k) ? MASK : redact(v)));
        return out;
    }

    /** 审计摘要：默认只记键名，不记值（避免把参数写进审计）。 */
    public static String summarizeParams(Map<String, Object> params) {
        if (params == null || params.isEmpty()) return "params{}";
        List<String> keys = new ArrayList<>(params.size());
        params.keySet().forEach(k -> keys.add(String.valueOf(k)));
        return "params(keys=" + String.join(",", keys) + ")";
    }
}