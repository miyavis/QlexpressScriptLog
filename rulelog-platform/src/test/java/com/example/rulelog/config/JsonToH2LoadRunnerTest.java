package com.example.rulelog.config;

import com.example.rulelog.model.RuleExecutionRecord;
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
 * 启动种子加载的幂等性：H2 表已有运行时数据时，不再用 JSON 种子整表覆盖。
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
}