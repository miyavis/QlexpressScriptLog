package com.example.embed;

import com.example.rulelog.engine.RuleEngine;
import com.example.rulelog.engine.TraceRunResult;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class RuleController {

    private final RuleEngine ruleEngine;

    public RuleController(RuleEngine ruleEngine) {
        this.ruleEngine = ruleEngine;
    }

    @PostMapping("/run")
    public Map<String, Object> run(@RequestBody RunRequest request) {
        TraceRunResult result = ruleEngine.runByIdWithTrace(
                request.rule(),
                request.params() == null ? Map.of() : request.params());

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("success", result.isSuccess());
        response.put("result", result.getValue());
        response.put("traceId", result.getTraceId());
        response.put("durationMs", result.getDurationMs());
        response.put("steps", result.getSteps().stream()
                .map(step -> Map.of("name", step.getStepName(), "detail", step.getDetail()))
                .toList());
        if (!result.isSuccess()) {
            response.put("error", result.getError());
        }
        return response;
    }

    public record RunRequest(String rule, Map<String, Object> params) {
    }
}