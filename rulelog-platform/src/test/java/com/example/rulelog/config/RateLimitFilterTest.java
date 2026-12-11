package com.example.rulelog.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import jakarta.servlet.FilterChain;

import static org.junit.jupiter.api.Assertions.*;

class RateLimitFilterTest {

    @Test
    void limitsExecutionCallsPerIp() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(true, 2, 1000, false);

        for (int i = 0; i < 2; i++) {
            MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(executionRequest(), response, chain());
            assertEquals(200, response.getStatus(), "第 " + (i + 1) + " 次应通过");
        }

        MockHttpServletResponse blocked = new MockHttpServletResponse();
        filter.doFilter(executionRequest(), blocked, chain());
        assertEquals(429, blocked.getStatus());
        assertNotNull(blocked.getHeader("Retry-After"));
    }

    private static MockHttpServletRequest executionRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/executions/run");
        request.setRemoteAddr("127.0.0.1");
        return request;
    }

    private static FilterChain chain() {
        return (request, response) -> {
        };
    }
}