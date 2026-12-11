# 内部系统 SDK 嵌入（不发布 jar）

适用：Java 内部系统把 `rulelog-core` 作为库嵌入，不引 `rulelog-platform`/前端；不对外发布 jar。平台可选用于规则编辑、审计或行级日志，但不是 SDK 运行必需。

## 结论

- SDK 本体是 `rulelog-core`：`RuleEngine`、`JdbcRuleLoader`、`@RuleFunction`、`Result`/`TraceRunResult`。
- 核心不依赖 Spring；内部系统用自己的 `DataSource`/规则表、业务函数 Bean、trace 落库、事务/幂等。
- 不发布 jar 时，Gradle 项目可用复合构建 `includeBuild` 直接引用源码；Maven 项目没有 artifact 很难消费，需内部仓库/源码包，或评估改用 Gradle。
- `examples/sdk-embed` 是可运行的最小示例：H2 + `QL_RULE` + 两个 `@RuleFunction` + `runByIdWithTrace`。`examples/sdk-embed-spring` 是 Spring Boot 3.2 装配版本：`RuleEngine` 作为 Bean、`DemoFunctions` 作为 Component、`/api/run` 调用，测试用 MockMvc 覆盖。

## 1. 架构

```text
内部系统（Java 17 / 可选 Spring Boot）
 ├─ rulelog-core（RuleEngine + loader + 函数注解）
 ├─ 自己的 DataSource / QL_RULE（或只读副本）
 ├─ 业务函数 Bean（查询/折扣/风控）
 └─ 自己的 trace 落库、幂等、事务、超时/重试
```

平台只负责规则编辑/可视化/审计等可选能力；不要把平台 jar、Spring Boot 应用或前端嵌入内部系统。

## 2. 没有发布 jar 时的接入方式

### Gradle 复合构建（推荐，示例用）

在内部系统的 `settings.gradle` 加入：

```gradle
includeBuild('/path/to/LogTest') {
    dependencySubstitution {
        substitute module('com.github.miyavis:rulelog-core') using project(':rulelog-core')
    }
}
```

`build.gradle` 依赖核心坐标（版本与 `rulelog-core` 当前版本一致，示例用 SNAPSHOT）：

```gradle
dependencies {
    implementation 'com.github.miyavis:rulelog-core:1.1.6-SNAPSHOT'
}
```

Gradle 会用复合构建中的 `rulelog-core` 项目替代仓库坐标，不需要 `publish`/安装 jar。注意：

- 路径/版本要保持一致；核心版本升级时同步。
- 复合构建会编译/引用源码，内部构建需要能访问该代码库（本地路径、Git 子模块/子项目均可）。
- 如果内部系统是多模块，建议把 `rulelog-core` 作为 included build 或内部源码依赖，而不是复制核心类。
- Maven 不支持 Gradle `includeBuild`；若必须 Maven，没有 jar 发布基本无法正常依赖，需内部 artifact/源码包或改构建工具。

### 内部仓库（如公司允许内部分发）

如果“不发布”只指不对外公共发布，内部 Nexus/Artifactory 发布 `rulelog-core` 更适合 Maven/多系统；这仍是内部分发，不等同公开 JitPack。需配置内部仓库地址/凭据（不要写进代码），并用全新消费者项目验证。示例优先走 `includeBuild`，避免发布环节。

### 源码复制/ vendoring

短期可用，但不推荐长期：上游修复/版本升级需重新复制，易漂移。若采用，应固定版本/提交并增加 diff/构建校验。

## 3. 最小示例

`examples/sdk-embed`：

```bash
# 仓库根
./gradlew -p examples/sdk-embed run
```

它会：

1. 建 H2 内存 `QL_RULE`；
2. 插入 `vip_discount` 规则（`记录日志` + `计算折扣`）；
3. 用 `JdbcRuleLoader` + `scanFunctions` 构建 `RuleEngine`；
4. 执行并打印 `result`、`traceId`、`durationMs`、steps。

预期 `result=0.88`（张三为 VIP），并至少一个步骤。

### Spring Boot 装配示例

`examples/sdk-embed-spring` 演示 Spring Boot 3.2 / Java 17：

- `RuleEngineConfig` 把 `DataSource` + `DemoFunctions` 交给 `RuleEngine.builder()`，`RuleEngine` 单例 Bean；
- `DemoFunctions` 通过 `@RuleFunction` 注册，`scanFunctions` 注册到 core；
- `schema.sql`/`data.sql` 初始化 H2 的 `QL_RULE`（示例仅）；
- `RuleController` 提供 `POST /api/run`，返回 result/traceId/steps；
- `SdkEmbedSpringApplicationTests` 用 MockMvc 启动上下文并调用接口。

```bash
./gradlew -p examples/sdk-embed-spring test
./gradlew -p examples/sdk-embed-spring bootRun
curl -X POST http://localhost:18093/api/run \
  -H 'Content-Type: application/json; charset=UTF-8' \
  -d '{"rule":"vip_discount","params":{"user":"bob"}}'
```

`bob` 返回 `0.95`；`张三` 返回 `0.88`（保证客户端 UTF-8）。

生产替换 H2/示例函数/示例 SQL，并补 trace 落库、鉴权、幂等、超时/多实例缓存等；详见下方清单。

## 4. 生产接入清单

- **规则来源**：内部业务库/只读副本；用 `schema-postgresql.sql`/`schema-mysql.sql`/`schema-h2.sql` 建 `QL_RULE`（需要版本历史时建 `QL_RULE_HISTORY`）。`JdbcRuleLoader` 读 `QL_RULE`，`tablePrefix` 可配；不自动管理版本/回滚。
- **函数**：内部 Service 加 `@RuleFunction`/`@RuleParam`，用 `scanFunctions` 注册；函数名/参数/类型/必填与脚本及 `PARAM_DEF` 一致。平台 demo 函数（`查询用户等级`、`查询用户积分`、`计算折扣`）不会自动可用，必须替换/等价实现。
- **引擎**：进程内单例，设置明确 timeout；不要每请求 new。`JdbcRuleLoader` 默认 30 秒缓存；规则更新后等 TTL 或 `refresh(ruleId)`；多实例独立缓存，需评估不一致。
- **执行/错误**：区分未配置 loader、规则不存在、参数校验、运行时、超时；`Result.fail`/`TraceRunResult.fail` 的 traceId 在校验/加载阶段可能为 null。对外不泄漏 SQL/堆栈/内部主机。
- **副作用/幂等**：规则可调用写库/发消息函数；引擎不保证幂等/事务。重试/超时可能重复执行，函数或调用层要幂等/状态校验；设置 DB/HTTP 客户端超时。
- **Trace/日志**：`runByIdWithTrace` 返回 steps/calls；脚本 `记录日志` 产生步骤，Service 调用需 `StepLogger.beginCall/endCall` 埋点（core 无 AOP）；步骤不带脚本行号。需要历史/审计/行级日志，内部系统自己落库，或保留平台/HTTP 能力。
- **安全**：规则作者按高权限；core 用白名单防 RCE，但自定义函数是权限边界。不要开放规则给不可信用户；密钥不放规则/日志；敏感参数脱敏。
- **多租户**：`RULE_ID` 当前全局唯一；多租户/业务线分库/分 schema/表前缀，或把租户放进规则 ID/函数上下文并校验；不指望 engine 自动隔离。
- **版本/测试**：固定 core/QLExpress4/Jackson 版本；升级核心后跑规则回归；用真实规则/函数/数据库做消费者 E2E；覆盖参数错误、规则不存在、超时、函数失败、缓存刷新、并发/长规则。
- **Maven/Gradle**：Gradle 用 includeBuild；Maven 无 jar 发布难以消费，需内部 artifact/源码包或改工具。

## 5. SDK 边界

能：加载/校验/执行规则，返回结果/traceId/steps/calls，注册函数，设置超时。

不能：自动写 `QL_EXECUTION`/审计，自动 Service AOP，行号映射，规则版本管理，多租户/幂等/异步长任务。需要这些时由内部系统或平台补齐。

## 6. 与平台关系

- 规则可继续在平台编辑，内部系统读同一 `QL_RULE`；平台是编辑/审计/展示，内部系统是执行方。
- 若规则/函数与平台强绑定，内部系统需要复制函数语义/脚本适配；不要假设平台自动注册。
- 若需要平台完整行级日志/审计，纯 SDK 嵌入不够，评估平台 HTTP/执行服务或扩展 SDK 输出/落库。