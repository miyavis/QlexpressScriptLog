package com.example.rulelog.loader;

import com.example.rulelog.engine.RuleEngine;
import com.example.rulelog.engine.TraceRunResult;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * HttpRuleLoader：用本地 HttpServer 模拟平台公开接口（列表/详情/404/500/缓存）。
 */
class HttpRuleLoaderTest {

    private HttpServer server;
    private int port;
    private volatile String detailBody;
    private volatile String listBody;
    private volatile int detailStatus = 200;
    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach
    void setUp() throws IOException {
        detailBody = detailJson("返回 1 + 2;", List.of(
                param("a", "A", "number", true),
                Map.of("name", "o", "label", "O", "type", "object", "required", false,
                        "fields", List.of(param("x", "X", "string", false)))));
        listBody = "[{\"id\":\"calc\"},{\"id\":\"other\"}]";
        detailStatus = 200;

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/public/rules", this::handle);
        server.start();
        port = server.getAddress().getPort();
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    private void handle(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getPath();
        byte[] body;
        int status = 200;
        if ("/api/public/rules".equals(path)) {
            body = listBody.getBytes(StandardCharsets.UTF_8);
        } else if (path.endsWith("/nope")) {
            status = 404;
            body = "{}".getBytes(StandardCharsets.UTF_8);
        } else if (path.startsWith("/api/public/rules/")) {
            status = detailStatus;
            body = (status == 200 ? detailBody : "{\"error\":\"nope\"}").getBytes(StandardCharsets.UTF_8);
        } else {
            status = 404;
            body = "{}".getBytes(StandardCharsets.UTF_8);
        }
        ex.getResponseHeaders().add("Content-Type", "application/json; charset=UTF-8");
        ex.sendResponseHeaders(status, body.length);
        try (var os = ex.getResponseBody()) {
            os.write(body);
        }
    }

    private static Map<String, Object> param(String name, String label, String type, boolean required) {
        return Map.of("name", name, "label", label, "type", type, "required", required);
    }

    private String detailJson(String content, List<Map<String, Object>> params) {
        try {
            return mapper.writeValueAsString(Map.of(
                    "id", "calc", "name", "计算", "version", 1, "description", "d",
                    "enabled", true, "content", content, "params", params));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private HttpRuleLoader loader() {
        return HttpRuleLoader.builder("http://127.0.0.1:" + port).build();
    }

    @Test
    void loadReturnsContentAndNestedParams() {
        HttpRuleLoader loader = loader();
        var def = loader.load("calc");

        assertNotNull(def);
        assertEquals("calc", def.getId());
        assertEquals("返回 1 + 2;", def.getContent());
        assertEquals(2, def.getParams().size());
        assertEquals("a", def.getParams().get(0).getName());
        assertEquals("o", def.getParams().get(1).getName());
        assertEquals(1, def.getParams().get(1).getFields().size());
        assertEquals("x", def.getParams().get(1).getFields().get(0).getName());
    }

    @Test
    void missingRuleReturnsNull() {
        assertNull(loader().load("nope"));
    }

    @Test
    void serverErrorThrows() {
        detailStatus = 500;
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> loader().load("calc"));
        assertTrue(e.getMessage().contains("HTTP 500"));
    }

    @Test
    void cachesUntilRefresh() {
        HttpRuleLoader loader = loader();
        assertEquals(1, loader.load("calc").getVersion());

        detailBody = detailJson("返回 1 + 2;", List.of(param("a", "A", "number", true)))
                .replace("\"version\":1", "\"version\":2");
        assertEquals(1, loader.load("calc").getVersion(), "缓存内应返回旧版本");

        loader.refresh("calc");
        assertEquals(2, loader.load("calc").getVersion(), "refresh 后应加载新版本");
    }

    @Test
    void listRuleIds() {
        assertEquals(List.of("calc", "other"), loader().listRuleIds());
    }

    @Test
    void engineCanRunWithHttpLoader() throws Exception {
        detailBody = detailJson("返回 a * 2;", List.of(param("a", "A", "number", true)));
        RuleEngine engine = RuleEngine.builder().loader(loader()).build();
        var r = engine.runById("calc", Map.of("a", 21));
        assertTrue(r.isSuccess(), r.getError());
        assertEquals(42, ((Number) r.getValue()).intValue());
        assertNotNull(r.getTraceId());
    }

    @Test
    void traceFromHttpLoadedRule() throws Exception {
        detailBody = detailJson("记录日志(\"开始\", \"a=\" + a);\n返回 a + 1;",
                List.of(param("a", "A", "number", true)));
        RuleEngine engine = RuleEngine.builder().loader(loader()).build();

        TraceRunResult r = engine.runByIdWithTrace("calc", Map.of("a", 41));
        assertTrue(r.isSuccess(), r.getError());
        assertEquals(42, ((Number) r.getValue()).intValue());
        assertEquals(1, r.getSteps().size());
        assertEquals("开始", r.getSteps().get(0).getStepName());
        assertEquals("a=41", r.getSteps().get(0).getDetail());
    }
}