package com.neobank.neobank.shared.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(OutputCaptureExtension.class)
class RequestIdFilterTest {

    private static final FilterChain NOT_FOUND = (request, response) -> ((HttpServletResponse) response).setStatus(404);

    private final RequestIdFilter filter = new RequestIdFilter();

    private final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/admin/customers");

    private final MockHttpServletResponse response = new MockHttpServletResponse();

    @Test
    void aRequestWithoutAnIdGetsOneThatItsLogLinesCarry() throws Exception {
        AtomicReference<String> idWhileHandling = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) -> idWhileHandling.set(MDC.get("requestId")));

        assertThat(response.getHeader("X-Request-Id")).isNotBlank().isEqualTo(idWhileHandling.get());
        assertThat(MDC.get("requestId")).isNull();
    }

    @Test
    void aSafeIdFromTheCallerIsKept() throws Exception {
        String longestId = "a1-B".repeat(16);
        request.addHeader("X-Request-Id", longestId);

        filter.doFilter(request, response, NOT_FOUND);

        assertThat(response.getHeader("X-Request-Id")).isEqualTo(longestId);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "abc\nERROR forged line", "abc def", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"})
    void anUnsafeIdFromTheCallerIsReplaced(String unsafeId) throws Exception {
        request.addHeader("X-Request-Id", unsafeId);

        filter.doFilter(request, response, NOT_FOUND);

        assertThat(response.getHeader("X-Request-Id")).matches("[a-f0-9-]{36}");
    }

    @Test
    void theRequestIsLoggedWithoutItsQueryString(CapturedOutput output) throws Exception {
        request.setQueryString("search=jane@example.com");

        filter.doFilter(request, response, NOT_FOUND);

        assertThat(output).contains("GET /api/admin/customers 404 ").doesNotContain("jane@example.com");
    }

    @Test
    void aRequestThatFailsWithAnExceptionIsLoggedAsA500(CapturedOutput output) {
        assertThatThrownBy(() -> filter.doFilter(request, response, (req, res) -> {
            throw new IllegalStateException("Redis is down");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(output).contains("GET /api/admin/customers 500 ");
        assertThat(MDC.get("requestId")).isNull();
    }

    @Test
    void healthProbesAreNotLogged(CapturedOutput output) throws Exception {
        filter.doFilter(new MockHttpServletRequest("GET", "/actuator/health/readiness"), response, NOT_FOUND);

        assertThat(output).doesNotContain("/actuator/health");
    }
}
