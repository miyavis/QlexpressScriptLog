package com.example.embed;

import com.example.rulelog.engine.RuleEngine;
import com.example.rulelog.loader.JdbcRuleLoader;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

/**
 * SDK 装配：Spring 负责 Bean/DataSource/事务，规则执行交给无 Spring 的 rulelog-core。
 */
@Configuration
public class RuleEngineConfig {

    @Bean
    public RuleEngine ruleEngine(DataSource dataSource, DemoFunctions functions) {
        return RuleEngine.builder()
                .loader(JdbcRuleLoader.builder()
                        .dataSource(dataSource)
                        .cacheTtlMillis(30_000)
                        .build())
                .timeout(5_000)
                .scanFunctions(functions)
                .build();
    }
}