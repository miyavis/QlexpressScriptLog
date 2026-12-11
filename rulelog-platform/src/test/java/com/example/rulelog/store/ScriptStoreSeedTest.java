package com.example.rulelog.store;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 脚本种子策略：存在 data/scripts.json 时，空表不写入内置示例，交给 JsonToH2LoadRunner 初始化；
 * 没有 seed 文件时保留内置示例。
 */
class ScriptStoreSeedTest {

    @Test
    void defersBuiltinSeedWhenScriptsJsonExists() throws Exception {
        Path dataDir = Files.createTempDirectory("seed-scripts");
        Files.writeString(dataDir.resolve("scripts.json"), "[]");

        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:defer_" + System.nanoTime() + ";DB_CLOSE_DELAY=-1");
        ScriptStore store = new ScriptStore(new JdbcTemplate(ds), dataDir.toString());

        assertTrue(store.list().isEmpty(), "表为空且存在 scripts.json 时应等待加载器初始化");
    }

    @Test
    void seedsBuiltinWhenNoScriptsJson() {
        // 测试构造不读取 data-dir，保持测试独立
        ScriptStore store = new ScriptStore("ignored");
        assertEquals(5, store.list().size());
    }
}