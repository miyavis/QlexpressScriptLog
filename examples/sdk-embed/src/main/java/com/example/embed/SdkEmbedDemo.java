package com.example.embed;

import com.example.rulelog.annotation.RuleFunction;
import com.example.rulelog.annotation.RuleParam;
import com.example.rulelog.engine.RuleEngine;
import com.example.rulelog.engine.TraceRunResult;
import com.example.rulelog.loader.JdbcRuleLoader;
import org.h2.jdbcx.JdbcDataSource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.Map;

/**
 * SDK 嵌入示例：内部系统直接用 rulelog-core 执行规则，不引 platform/前端，也不发布 jar。
 *
 * 运行：从仓库根执行 ./gradlew -p examples/sdk-embed run
 */
public class SdkEmbedDemo {

    public static void main(String[] args) {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:sdk_embed;DB_CLOSE_DELAY=-1");

        initRuleTable(dataSource);
        insertDemoRule(dataSource);

        RuleEngine engine = RuleEngine.builder()
                .loader(JdbcRuleLoader.builder()
                        .dataSource(dataSource)
                        .cacheTtlMillis(30_000)
                        .build())
                .timeout(5_000)
                .scanFunctions(new DemoFunctions())
                .build();

        TraceRunResult result = engine.runByIdWithTrace("vip_discount", Map.of("user", "张三"));
        if (!result.isSuccess()) {
            throw new AssertionError("规则执行失败: " + result.getError());
        }

        double discount = ((Number) result.getValue()).doubleValue();
        if (Math.abs(discount - 0.88) > 1e-9) {
            throw new AssertionError("折扣异常: " + discount);
        }
        if (result.getSteps().isEmpty()) {
            throw new AssertionError("期望至少一个脚本步骤");
        }

        System.out.println("result=" + discount);
        System.out.println("traceId=" + result.getTraceId());
        System.out.println("durationMs=" + result.getDurationMs());
        result.getSteps().forEach(step -> System.out.println(
                "step=" + step.getStepName() + " detail=" + step.getDetail()));
        System.out.println("✅ SDK 嵌入示例执行通过");
    }

    private static void initRuleTable(DataSource dataSource) {
        try (Connection connection = dataSource.getConnection(); Statement st = connection.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS QL_RULE (" +
                    "RULE_ID VARCHAR(64) PRIMARY KEY, " +
                    "RULE_NAME VARCHAR(128) NOT NULL, " +
                    "RULE_CONTENT CLOB NOT NULL, " +
                    "PARAM_DEF CLOB, " +
                    "VERSION INT DEFAULT 1, " +
                    "ENABLED BOOLEAN DEFAULT TRUE, " +
                    "DESCRIPTION VARCHAR(256), " +
                    "CREATED_AT BIGINT, " +
                    "UPDATED_AT BIGINT)");
        } catch (Exception e) {
            throw new IllegalStateException("初始化 QL_RULE 失败", e);
        }
    }

    private static void insertDemoRule(DataSource dataSource) {
        String paramDef = "[{\"name\":\"user\",\"label\":\"用户\",\"type\":\"string\",\"required\":true}]";
        String content = "记录日志(\"读取用户\", user);\n" +
                "折扣 = 计算折扣(user);\n" +
                "返回 折扣;";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement("MERGE INTO QL_RULE " +
                    "(RULE_ID, RULE_NAME, RULE_CONTENT, PARAM_DEF, VERSION, ENABLED, DESCRIPTION, CREATED_AT, UPDATED_AT) " +
                    "KEY(RULE_ID) VALUES ('vip_discount', 'VIP 折扣', ?, ?, 1, TRUE, 'SDK 嵌入示例', ?, ?)")) {
            ps.setString(1, content);
            ps.setString(2, paramDef);
            long now = System.currentTimeMillis();
            ps.setLong(3, now);
            ps.setLong(4, now);
            ps.executeUpdate();
        } catch (Exception e) {
            throw new IllegalStateException("写入示例规则失败", e);
        }
    }

    public static class DemoFunctions {

        @RuleFunction(name = "查询用户等级", desc = "查询示例会员等级",
                params = @RuleParam(name = "user", label = "用户", type = "string", required = true))
        public String queryLevel(String user) {
            return "张三".equals(user) ? "VIP" : "普通";
        }

        @RuleFunction(name = "计算折扣", desc = "按会员等级计算示例折扣",
                params = @RuleParam(name = "user", label = "用户", type = "string", required = true))
        public double calcDiscount(String user) {
            return "VIP".equals(queryLevel(user)) ? 0.88 : 0.95;
        }
    }
}