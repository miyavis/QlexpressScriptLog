package com.example.rulelog.util;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class RedactionTest {

    @Test
    void redactsNestedSensitiveKeys() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("apiKey", "secret-value");
        nested.put("ok", "value");

        Map<String, Object> params = new LinkedHashMap<>();
        params.put("user", "bob");
        params.put("password", "p@ss");
        params.put("nested", nested);
        params.put("items", List.of(Map.of("token", "t1"), Map.of("x", "y")));

        Object out = Redaction.redactParams(params);

        assertEquals("bob", ((Map<?, ?>) out).get("user"));
        assertEquals("***", ((Map<?, ?>) out).get("password"));
        Map<?, ?> nestedOut = (Map<?, ?>) ((Map<?, ?>) out).get("nested");
        assertEquals("***", nestedOut.get("apiKey"));
        assertEquals("value", nestedOut.get("ok"));
        List<?> items = (List<?>) ((Map<?, ?>) out).get("items");
        assertEquals("***", ((Map<?, ?>) items.get(0)).get("token"));
        assertEquals("y", ((Map<?, ?>) items.get(1)).get("x"));
    }

    @Test
    void summarizeOnlyKeepsKeys() {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("user", "bob");
        params.put("password", "super-secret");

        assertEquals("params(keys=user,password)", Redaction.summarizeParams(params));
    }
}