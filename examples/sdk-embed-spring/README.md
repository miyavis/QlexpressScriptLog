# Spring Boot SDK 装配示例（不发布 jar）

演示内部系统如何在 Spring Boot 3.2 / Java 17 中装配 `rulelog-core`：

- Spring Boot 负责 `DataSource`、Bean、HTTP 入口；
- `rulelog-core` 负责规则加载/参数校验/执行；
- `JdbcRuleLoader` 从 H2 内存库的 `QL_RULE` 读取规则；
- `DemoFunctions` 通过 `@RuleFunction` 注册业务函数；
- `RuleEngine` 作为单例 Bean 注入 controller；
- `GET?` 实际是 `POST /api/run`，返回 result/traceId/steps。

**不发布 jar**：用 Gradle `includeBuild` 引用 `rulelog-core` 源码/项目，不经过 JitPack/公共仓库。

## 运行

从仓库根目录：

```bash
# 运行测试（启动上下文 + MockMvc 调用 /api/run）
./gradlew -p examples/sdk-embed-spring test

# 启动服务（端口 18093）
./gradlew -p examples/sdk-embed-spring bootRun
```

Windows：

```bat
gradlew.bat -p examples/sdk-embed-spring test
gradlew.bat -p examples/sdk-embed-spring bootRun
```

启动日志会打印一行 `Spring Boot SDK 装配示例: ...`（result/traceId/steps）。

## 调用

```bash
curl -X POST http://localhost:18093/api/run \
  -H 'Content-Type: application/json; charset=UTF-8' \
  -d '{"rule":"vip_discount","params":{"user":"bob"}}'
```

预期（traceId/steps 数量可能变化）：

```json
{
  "success": true,
  "result": 0.95,
  "traceId": "...",
  "durationMs": 0,
  "steps": [
    {"name": "读取用户", "detail": "bob"}
  ]
}
```

`张三` 是 VIP，返回 `0.88`；非 VIP 如 `bob` 返回 `0.95`。参数缺失/规则不存在会返回 `success:false` 和 `error`。如果客户端编码不是 UTF-8，中文参数可能触发 400；请保证 JSON 体为 UTF-8（或用 Python/文件方式传 body）。

## 装配要点

1. `RuleEngineConfig.ruleEngine` 把 `DataSource` 和 `DemoFunctions` 传给 `RuleEngine.builder()`；
2. `scanFunctions(functions)` 注册 `@RuleFunction` 方法；
3. `JdbcRuleLoader` 默认 30 秒缓存 `QL_RULE`；
4. `RuleController` 把 `TraceRunResult` 映射为 JSON；生产可替换成统一响应/错误码；
5. `schema.sql`/`data.sql` 只用于示例；生产用数据库迁移/种子，不要依赖启动 SQL。

## 生产替换

- H2 内存 → 内部 DB/只读副本，`spring.datasource` 改真实数据源（或注入自己的 `DataSource`）；
- `DemoFunctions` → 内部真实服务，函数名/参数与脚本及 `PARAM_DEF` 一致；
- 示例规则/端口/日志 → 按环境配置；
- 仍需补：trace/审计落库、幂等/重试、超时/客户端 IO 超时、鉴权、多租户、规则版本/刷新；
- Maven 项目没有发布 jar 时难以依赖，Gradle 的 `includeBuild` 是本示例方式；详见 `docs/sdk-embedding.md`。