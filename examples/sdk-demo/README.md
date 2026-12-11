# rulelog-core 外部接入 Demo

演示外部 Java 项目如何引入 SDK、从 `QL_RULE` 表加载规则、执行并拿到 `result` + `traceId`。内部系统不发布 jar 的嵌入示例见 `sdk-embed/`。

## 运行

```bash
# 先把 core 发布到本地 Maven 仓库（JitPack 发布需仓库 owner 确认）
./gradlew :rulelog-core:publishToMavenLocal
# 运行 demo
./gradlew -p examples/sdk-demo run
```

预期输出：

```
结果: 200
traceId: XXXXXXXXXXXXXXXX
✅ SDK 外部接入验证通过
```

## 发布到 JitPack 后的依赖写法（需确认发布）

```gradle
repositories { maven { url 'https://jitpack.io' } }
dependencies { implementation 'com.github.miyavis:rulelog-core:v1.1.6' }
```

## 关键代码

```java
JdbcRuleLoader loader = JdbcRuleLoader.builder()
        .dataSource(dataSource)      // 任意 javax.sql.DataSource
        .cacheTtlMillis(30_000)
        .build();
RuleEngine engine = RuleEngine.builder().loader(loader).build();

Result r = engine.runById("points_double", Map.of("积分", 100));
r.getValue();    // 200
r.getTraceId();  // 回平台下钻完整执行日志
```

规则也可来自文件：`FileRuleLoader.fromDirectory("rules/")` 或 `.fromClassPath("rules/")`。
业务函数可用 `RuleEngine.builder().scanFunctions(bean)` 扫描 `@RuleFunction` 注解自动注册元信息。

## 远程规则（HTTP 加载）

不把规则放本地库，直接读取平台公开接口（需要 `GET /api/public/rules/{id}` 详情接口）：

```java
RuleLoader remote = new HttpRuleLoader.builder("http://localhost:8080").token("可选").build();
RuleEngine engine = RuleEngine.builder().loader(remote).build();
Result r = engine.runById("vip_discount", Map.of("user", "张三"));
```

`HttpRuleLoader` 默认 30 秒缓存，`refresh(id)` 主动失效；404 视为规则不存在（不缓存），网络/5xx 抛异常而不是静默返回 null。

## 带追踪（SDK 侧步骤）

```java
TraceRunResult t = engine.runByIdWithTrace("vip_discount", Map.of("user", "张三"));
t.getSteps();   // 脚本 记录日志(...) 产生的 StepLog
t.getCalls();   // 仅调用方 StepLogger.beginCall/endCall 埋点（core 无 AOP）或平台 AOP 场景
t.getTraceId();
```

注意：core 没有 Spring AOP，Service 调用不会自动采集；脚本行号映射是平台能力（SDK 只返回根层级步骤/调用）。

## 持久化

平台默认 H2 内存模式，重启会清空脚本/执行记录；用 `--spring.profiles.active=file` 会落到 `data/rulelog.mv.db` 并保留（`data/*.json` 只是启动种子）。