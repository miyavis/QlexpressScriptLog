package com.example.rulelog.controller;

import com.example.rulelog.exception.NotFoundException;
import com.example.rulelog.model.RuleExecutionRecord;
import com.example.rulelog.model.Script;
import com.example.rulelog.service.RuleExecutionService;
import com.example.rulelog.store.ExecutionRecordStore;
import com.example.rulelog.util.JsonUtils;
import com.example.rulelog.util.Redaction;
import com.example.rulelog.util.RequestValidator;
import com.example.rulelog.util.ScriptValidator;
import com.example.rulelog.express.Express4Engine;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 执行记录：执行入口 / 记录列表 / 单条记录详情。
 */
@RestController
@RequestMapping("/api/executions")
public class ExecutionController {

    private final RuleExecutionService ruleExecutionService;
    private final ExecutionRecordStore recordStore;
    private final Express4Engine engine;
    private final com.example.rulelog.store.AuditStore auditStore;
    private final com.example.rulelog.store.ScriptStore scriptStore;
    private final com.example.rulelog.service.CompareService compareService;
    @Value("${app.script-timeout-millis:5000}")
    private long scriptTimeoutMillis;

    @Value("${app.security.records-require-auth:false}")
    private boolean recordsRequireAuth;

    @Value("${app.security.redact-sensitive-params:true}")
    private boolean redactSensitiveParams;

    @Value("${app.audit.log-params:false}")
    private boolean auditLogParams;

    public ExecutionController(RuleExecutionService ruleExecutionService,
                               ExecutionRecordStore recordStore,
                               Express4Engine engine,
                               com.example.rulelog.store.AuditStore auditStore,
                               com.example.rulelog.store.ScriptStore scriptStore,
                               com.example.rulelog.service.CompareService compareService) {
        this.ruleExecutionService = ruleExecutionService;
        this.recordStore = recordStore;
        this.engine = engine;
        this.auditStore = auditStore;
        this.scriptStore = scriptStore;
        this.compareService = compareService;
    }

    /** 执行脚本：POST /api/executions/run?scriptId=xxx （Body 为参数 JSON） */
    @PostMapping("/run")
    public RuleExecutionRecord run(@RequestParam String scriptId,
                                   @RequestBody(required = false) java.util.Map<String, Object> params)
            throws Exception {
        RequestValidator.validateParams(params);
        auditStore.record(currentActor(), "RUN", scriptId,
                params == null ? "" : (auditLogParams ? String.valueOf(params) : Redaction.summarizeParams(params)));
        // 执行错误已被 RuleExecutionService 转成 record 内的 errorMessage 展示；
        // 这里不再包一层 RuntimeException（会把内部异常信息经 GlobalExceptionHandler 泄漏）
        RuleExecutionRecord record = ruleExecutionService.run(scriptId, params);

        // 取数 → 比对 一次完成：同一张画布里的比对卡随脚本一起执行，
        // 结果作为步骤写进同一条执行记录（同一 traceId），不再是两个独立过程。
        runCompareCards(scriptId, params, record);
        return record;
    }

    /** 执行脚本里的比对卡：与脚本共用一次执行/一个 traceId，日志写进同一条记录 */
    @SuppressWarnings("unchecked")
    private void runCompareCards(String scriptId, Map<String, Object> params, RuleExecutionRecord record) {
        if (record == null || !record.isSuccess()) return;
        Script script = scriptStore.get(scriptId);
        if (script == null || script.getMeta() == null) return;
        Object cardsObj = script.getMeta().get("cards");
        if (!(cardsObj instanceof List)) return;
        for (Object item : (List<Object>) cardsObj) {
            if (!(item instanceof Map)) continue;
            Map<String, Object> card = (Map<String, Object>) item;
            if (!"compare".equals(card.get("type"))) continue;
            Object ruleObj = card.get("compareRule");
            if (!(ruleObj instanceof Map)) continue;
            try {
                com.example.rulelog.compare.CompareRule rule =
                        com.example.rulelog.util.JsonUtils.mapper().convertValue(
                                ruleObj, com.example.rulelog.compare.CompareRule.class);
                // 取数卡产生的变量直接作为比对卡的输入上下文
                Map<String, Object> compareContext = new java.util.LinkedHashMap<>();
                if (params != null) compareContext.putAll(params);
                if (record.getVariables() != null) compareContext.putAll(record.getVariables());
                com.example.rulelog.compare.CompareResult result = compareService.run(rule, compareContext);

                // 比对卡生成的脚本行号（来自 meta.cardSourceMap），让日志挂到对应行
                Integer lineNo = null;
                Object spans = script.getMeta().get("cardSourceMap");
                if (spans instanceof List) {
                    for (Object sp : (List<Object>) spans) {
                        if (sp instanceof Map) {
                            Map<String, Object> sm = (Map<String, Object>) sp;
                            if (String.valueOf(card.get("id")).equals(String.valueOf(sm.get("cardId")))
                                    && sm.get("startLine") instanceof Number) {
                                lineNo = ((Number) sm.get("startLine")).intValue();
                                break;
                            }
                        }
                    }
                }
                ruleExecutionService.appendCompareStep(record,
                        String.valueOf(card.getOrDefault("name", "比对卡")), result, lineNo);
            } catch (Exception e) {
                org.slf4j.LoggerFactory.getLogger(ExecutionController.class)
                        .warn("比对卡执行失败 [{}]: {}", scriptId, e.getMessage());
            }
        }
    }

    /**
     * 试跑：用编辑器里"当前未保存的内容 + 参数"立即执行，不落正式执行记录、不写审计。
     * Body: {"content":"返回 1;", "params":{...}} → {"success":true,"result":...,"error":null}
     */
    @PostMapping("/trial")
    public Map<String, Object> trial(@RequestBody Map<String, Object> body) {
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        String content = body.get("content") == null ? null : String.valueOf(body.get("content"));
        if (content == null || content.trim().isEmpty()) {
            out.put("success", false);
            out.put("error", "脚本内容为空");
            return out;
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> params = body.get("params") instanceof Map
                ? (Map<String, Object>) body.get("params") : java.util.Collections.emptyMap();
        try {
            Object result = engine.execute(content, params, scriptTimeoutMillis).getResult();
            out.put("success", true);
            out.put("result", result);
        } catch (Exception e) {
            out.put("success", false);
            out.put("error", e.getMessage() == null ? e.toString() : e.getMessage());
        }
        return out;
    }

    /** 当前操作者：优先从 SecurityContext 取，未认证时为 anonymous */
    private String currentActor() {
        try {
            org.springframework.security.core.Authentication auth =
                    org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.isAuthenticated() && !"anonymousUser".equals(auth.getPrincipal())) {
                return auth.getName();
            }
        } catch (Exception ignored) {
            // 安全上下文未初始化（如单测），回退 anonymous
        }
        return "anonymous";
    }

    private boolean isAnonymous() {
        try {
            org.springframework.security.core.Authentication auth =
                    org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
            return auth == null || !auth.isAuthenticated() || "anonymousUser".equals(auth.getPrincipal());
        } catch (Exception ignored) {
            return true;
        }
    }

    private RuleExecutionRecord guard(RuleExecutionRecord record) {
        if (recordsRequireAuth && isAnonymous()) {
            throw new AccessDeniedException("执行记录需要登录");
        }
        return record;
    }

    /** 公开模式下对匿名用户脱敏；登录用户/records-require-auth 模式返回完整记录。 */
    private RuleExecutionRecord visible(RuleExecutionRecord record) {
        if (record == null || recordsRequireAuth || !redactSensitiveParams || !isAnonymous()) {
            return record;
        }
        RuleExecutionRecord copy = JsonUtils.mapper().convertValue(record, RuleExecutionRecord.class);
        copy.setParams(Redaction.redactParams(record.getParams()));
        return copy;
    }

    /** 执行记录列表（最近优先，limit 默认 50，归一到 1..200） */
    @GetMapping
    public List<RuleExecutionRecord> list(@RequestParam(required = false, defaultValue = "50") int limit) {
        if (recordsRequireAuth && isAnonymous()) {
            throw new AccessDeniedException("执行记录需要登录");
        }
        return recordStore.listRecent(RequestValidator.normalizeLimit(limit)).stream().map(this::visible).toList();
    }

    /** 清空所有执行记录 */
    @DeleteMapping
    public Map<String, Boolean> clear() {
        recordStore.clear();
        auditStore.record(currentActor(), "CLEAR", "executions", "");
        return java.util.Collections.singletonMap("ok", true);
    }

    /** 单条执行记录详情（含日志、调用链） */
    @GetMapping("/{traceId}")
    public RuleExecutionRecord get(@PathVariable String traceId) {
        if (recordsRequireAuth && isAnonymous()) {
            throw new AccessDeniedException("执行记录需要登录");
        }
        RuleExecutionRecord record = recordStore.get(traceId);
        if (record == null) {
            throw new NotFoundException("执行记录不存在: " + traceId);
        }
        return visible(guard(record));
    }

    /** 用历史记录的参数快照重新执行（用当前保存的脚本，生成新 traceId 的新记录） */
    @PostMapping("/rerun")
    public RuleExecutionRecord rerun(@RequestParam String traceId) throws Exception {
        RuleExecutionRecord old = recordStore.get(traceId);
        if (old == null) {
            throw new NotFoundException("执行记录不存在: " + traceId);
        }
        guard(old);
        auditStore.record(currentActor(), "RERUN", old.getScriptId(), "rerun of " + traceId);
        RuleExecutionRecord fresh = ruleExecutionService.run(old.getScriptId(), old.getParams());
        return visible(fresh);
    }

    /** 查询某脚本的所有执行记录（最近优先，供脚本页右侧展示日志一一对应） */
    @GetMapping("/script/{scriptId}")
    public List<RuleExecutionRecord> listByScript(@PathVariable String scriptId,
                                                  @RequestParam(required = false, defaultValue = "50") int limit) {
        if (recordsRequireAuth && isAnonymous()) {
            throw new AccessDeniedException("执行记录需要登录");
        }
        return recordStore.listByScript(scriptId, RequestValidator.normalizeLimit(limit)).stream().map(this::visible).toList();
    }

    /** 保存前静态校验：检查语法与未定义变量（不执行脚本） */
    @PostMapping(value = "/check", produces = "application/json;charset=UTF-8")
    public ScriptValidator.Result check(@RequestBody(required = false) Map<String, Object> body) {
        if (body == null) {
            return ScriptValidator.Result.fail("请求体不能为空");
        }
        String content = body.get("content") == null ? "" : String.valueOf(body.get("content"));
        @SuppressWarnings("unchecked")
        java.util.Collection<String> paramKeys = body.get("paramKeys") instanceof java.util.Collection
                ? (java.util.Collection<String>) body.get("paramKeys") : java.util.Collections.emptyList();
        return ScriptValidator.validate(engine, content, paramKeys);
    }
}
