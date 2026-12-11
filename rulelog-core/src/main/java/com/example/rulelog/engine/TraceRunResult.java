package com.example.rulelog.engine;

import com.example.rulelog.model.ServiceCallLog;
import com.example.rulelog.model.StepLog;

import java.util.List;

/**
 * 带执行追踪的 SDK 结果。
 *
 * 用于 {@link RuleEngine#executeWithTrace(String, java.util.Map)} / {@link RuleEngine#runByIdWithTrace(String, java.util.Map)}：
 * 除 result/error/traceId 外，还返回本次执行采集到的步骤与服务调用。
 *
 * 注意：
 * - 脚本里的 {@code 记录日志(...)} 会被采集为 StepLog（core 默认注册该函数）。
 * - 服务调用仅在调用方使用 {@code StepLogger.beginCall/endCall}（或平台 AOP）时出现；
 *   core 自身没有 AOP，SDK 调用方若要记录 Service 调用，需在调用前后手动埋点。
 * - 步骤不带脚本行号；行号映射是平台层（LineMatcher/groupLogsByLine）的能力。
 */
public class TraceRunResult {

    private final boolean success;
    private final Object value;
    private final String error;
    private final String traceId;
    private final long durationMs;
    private final List<StepLog> steps;
    private final List<ServiceCallLog> calls;

    public TraceRunResult(boolean success, Object value, String error, String traceId,
                          long durationMs, List<StepLog> steps, List<ServiceCallLog> calls) {
        this.success = success;
        this.value = value;
        this.error = error;
        this.traceId = traceId;
        this.durationMs = durationMs;
        this.steps = steps == null ? List.of() : List.copyOf(steps);
        this.calls = calls == null ? List.of() : List.copyOf(calls);
    }

    public static TraceRunResult ok(Object value, String traceId, long durationMs,
                                   List<StepLog> steps, List<ServiceCallLog> calls) {
        return new TraceRunResult(true, value, null, traceId, durationMs, steps, calls);
    }

    public static TraceRunResult fail(String error, String traceId, long durationMs,
                                     List<StepLog> steps, List<ServiceCallLog> calls) {
        return new TraceRunResult(false, null, error, traceId, durationMs, steps, calls);
    }

    public boolean isSuccess() {
        return success;
    }

    public Object getValue() {
        return value;
    }

    public String getError() {
        return error;
    }

    public String getTraceId() {
        return traceId;
    }

    public long getDurationMs() {
        return durationMs;
    }

    /** 脚本根层级的步骤（含 记录日志 产生的步骤；Service 内部步骤在对应 call 的 internalSteps 中） */
    public List<StepLog> getSteps() {
        return steps;
    }

    /** 服务调用根节点（仅在调用方埋点/AOP 时存在） */
    public List<ServiceCallLog> getCalls() {
        return calls;
    }
}