package com.example.embed;

import com.example.rulelog.annotation.RuleFunction;
import com.example.rulelog.annotation.RuleParam;
import org.springframework.stereotype.Component;

/**
 * 示例业务函数：用 Spring Bean 注册进 RuleEngine。
 * 真实接入时把这些方法换成内部服务/数据库/风控调用。
 */
@Component
public class DemoFunctions {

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