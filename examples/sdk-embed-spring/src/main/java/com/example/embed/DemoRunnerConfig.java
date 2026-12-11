package com.example.embed;

import com.example.rulelog.engine.RuleEngine;
import com.example.rulelog.engine.TraceRunResult;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.LinkedHashMap;
import java.util.Map;

@Configuration
public class DemoRunnerConfig {

    @Bean
    public ApplicationRunner demoRuleRunner(@Qualifier("ruleEngine") RuleEngine engine) {
        return args -> {
            TraceRunResult result = engine.runByIdWithTrace("vip_discount", Map.of("user", "张三"));
            if (!result.isSuccess()) {
                System.err.println("SDK 装配示例执行失败: " + result.getError());
                return;
            }
            Map<String, Object> output = new LinkedHashMap<>();
            output.put("result", result.getValue());
            output.put("traceId", result.getTraceId());
            output.put("steps", result.getSteps().size());
            System.out.println("Spring Boot SDK 装配示例: " + output);
        };
    }
}