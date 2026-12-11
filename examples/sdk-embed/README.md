# SDK 嵌入 Demo（不发布 jar）

演示内部系统如何直接使用 `rulelog-core`：通过 Gradle 复合构建（`includeBuild`）引用源码/项目，H2 内存库存一条 `QL_RULE`，用 `@RuleFunction` 注册业务函数，执行并返回 `result`/`traceId`/steps。**不发布 jar，不经过 JitPack/公共仓库。**

## 运行

从仓库根目录：

```bash
./gradlew -p examples/sdk-embed run
```

Windows：

```bat
gradlew.bat -p examples/sdk-embed run
```

预期输出（traceId/耗时会变）：

```text
result=0.88
traceId=XXXXXXXXXXXXXXXXXXXX
durationMs=...
step=读取用户 detail=张三
✅ SDK 嵌入示例执行通过
```

## 它演示了什么

- `RuleEngine.builder().loader(JdbcRuleLoader...)`：从 `QL_RULE` 读取规则，不启动平台。
- `@RuleFunction` + `scanFunctions`：注册内部业务函数；函数名/参数要和脚本一致。
- `runByIdWithTrace`：返回结果、traceId、脚本步骤；步骤来自脚本 `记录日志(...)`。
- `JdbcRuleLoader` 30 秒缓存；示例未测试规则热更新，生产需评估刷新/版本。

## 它没有做什么

- 不写 `QL_EXECUTION`/审计；需要历史/审计/行级日志，内部系统要自己落库，或保留平台/HTTP 能力。
- 不做 Service 自动 AOP；函数内部如需埋点，用 `StepLogger` 显式记录。
- 不处理多租户、幂等、异步/长任务；这些按内部系统场景自行加。

## 接内部系统

1. 把 `examples/sdk-embed` 里的 H2/示例规则换成内部库/只读副本和真实 `DataSource`。
2. 把 `DemoFunctions` 换成内部服务（真实查询/折扣/风控），函数名与脚本保持一致。
3. 按 `docs/sdk-embedding.md` 补规则 schema、trace 落库、错误/超时/幂等/缓存刷新。
4. 若内部系统是 Maven 项目：没有发布 jar 时无法像 Gradle 那样用 `includeBuild`；要么用内部仓库/源码包，要么评估改 Gradle。对外发布不在本示例范围。

详见 `docs/sdk-embedding.md`。Spring Boot 装配版本见 `sdk-embed-spring/`（Boot 3.2 + `RuleEngine` Bean + `/api/run` + MockMvc 测试）。