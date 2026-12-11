package com.example.rulelog.config;

import com.example.rulelog.model.RuleExecutionRecord;
import com.example.rulelog.model.Script;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 启动种子加载：脚本按 ID 补充缺失项；执行记录等运行时数据不被 JSON 覆盖。
 */
class JsonToH2LoadRunnerTest {

    private static final String DDL = "CREATE TABLE %s (ID VARCHAR(64) PRIMARY KEY, NAME VARCHAR(128), "
            + "RULE_ID VARCHAR(64), SORT_TIME BIGINT, DATA CLOB)";

    @Test
    void keepsExistingRuntimeDataWhenJsonSeedExists() throws Exception {
        Path dataDir = Files.createTempDirectory("seed-runtime");
        String url = "jdbc:h2:file:" + dataDir.resolve("db.mv.db").toAbsolutePath()
                .toString().replace("\\", "/") + ";DB_CLOSE_DELAY=-1";
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL(url);
        JdbcTemplate jdbc = new JdbcTemplate(ds);

        for (String table : List.of("QL_SCRIPT", "QL_EXECUTION", "QL_COMPARE_RULE",
                "QL_COMPARE_RECORD", "QL_COMPARE_SCHEDULE")) {
            jdbc.execute(String.format(DDL, table));
        }
        // 已有运行时记录（模拟重启后保留）
        jdbc.update("MERGE INTO QL_EXECUTION(ID,NAME,RULE_ID,SORT_TIME,DATA) KEY(ID) VALUES(?,?,?,?,?)",
                "runtime-1", "runtime", "s1", 2L, "{}");

        // JSON 种子里是另一条记录；不应覆盖运行时数据
        RuleExecutionRecord seed = new RuleExecutionRecord();
        seed.setTraceId("seed-1");
        seed.setScriptId("s1");
        seed.setStartTime(1L);
        Files.writeString(dataDir.resolve("executions.json"),
                new ObjectMapper().writeValueAsString(List.of(seed)));

        new JsonToH2LoadRunner(jdbc, dataDir.toString()).run(new DefaultApplicationArguments());

        assertEquals("runtime-1",
                jdbc.queryForObject("SELECT ID FROM QL_EXECUTION WHERE ID='runtime-1'", String.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM QL_EXECUTION", Integer.class),
                "运行时数据不应被 JSON 种子覆盖");
    }

    @Test
    void mergesMissingScriptsButKeepsExistingScript() throws Exception {
        Path dataDir = Files.createTempDirectory("seed-scripts");
        String url = "jdbc:h2:file:" + dataDir.resolve("db.mv.db").toAbsolutePath()
                .toString().replace("\\", "/") + ";DB_CLOSE_DELAY=-1";
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL(url);
        JdbcTemplate jdbc = new JdbcTemplate(ds);

        for (String table : List.of("QL_SCRIPT", "QL_EXECUTION", "QL_COMPARE_RULE",
                "QL_COMPARE_RECORD", "QL_COMPARE_SCHEDULE")) {
            jdbc.execute(String.format(DDL, table));
        }
        // 已有脚本（运行时/人工修改），内容不应被 JSON 覆盖
        jdbc.update("MERGE INTO QL_SCRIPT(ID,NAME,RULE_ID,SORT_TIME,DATA) KEY(ID) VALUES(?,?,?,?,?)",
                "old", "old-script", null, 2L, "{\"content\":\"return 1;\"}");

        Script oldSeed = new Script();
        oldSeed.setId("old");
        oldSeed.setName("old-seed-new");
        oldSeed.setContent("return 2;");
        oldSeed.setUpdatedAt(3L);
        Script newScript = new Script();
        newScript.setId("new1");
        newScript.setName("new-script");
        newScript.setContent("return 3;");
        newScript.setUpdatedAt(4L);
        Files.writeString(dataDir.resolve("scripts.json"),
                new ObjectMapper().writeValueAsString(List.of(oldSeed, newScript)));

        new JsonToH2LoadRunner(jdbc, dataDir.toString()).run(new DefaultApplicationArguments());

        assertEquals("old-script", jdbc.queryForObject("SELECT NAME FROM QL_SCRIPT WHERE ID='old'", String.class),
                "已有脚本不应被 JSON 覆盖");
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM QL_SCRIPT", Integer.class));
        assertEquals("new-script", jdbc.queryForObject("SELECT NAME FROM QL_SCRIPT WHERE ID='new1'", String.class));
    }
}
