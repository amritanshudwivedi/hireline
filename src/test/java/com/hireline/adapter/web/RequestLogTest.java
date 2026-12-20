package com.hireline.adapter.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/** The request log line: a private link's token never reaches the log, and static files are not logged. */
@ExtendWith(OutputCaptureExtension.class)
class RequestLogTest {

    /** Code review: an exception nothing handled becomes a 500 after the filter, so the line must say 500. */
    @Test
    void aRequestThatThrowsIsLoggedAs500(CapturedOutput output) {
        var request = new MockHttpServletRequest("POST", "/candidates/12/move");
        assertThatThrownBy(() -> new RequestLog(false).doFilter(request, new MockHttpServletResponse(),
                (req, res) -> { throw new IllegalStateException("boom"); }))
                .hasMessage("boom");
        assertThat(output.getOut()).containsPattern("POST /candidates/12/move 500 \\d+ms");
    }

    @Test
    void aPrivateLinksTokenIsMasked() {
        assertThat(RequestLog.safePath("/interview/Xk3_q9pLm2/messages")).isEqualTo("/interview/{token}/messages");
        assertThat(RequestLog.safePath("/manager/1840424b6bfe49628e86ec87ee4fd7aa/decisions/12"))
                .isEqualTo("/manager/{token}/decisions/12");
        assertThat(RequestLog.safePath("/ask/0a9e1b62-6ccb-404e-9c1d-4ca2f58f2fac")).isEqualTo("/ask/{token}");
        assertThat(RequestLog.safePath("/book/abc/change")).isEqualTo("/book/{token}/change");
        assertThat(RequestLog.safePath("/privacy/abc")).isEqualTo("/privacy/{token}");
        // A token-like segment anywhere else is masked too (a route added later).
        assertThat(RequestLog.safePath("/new/68b4b3c7298d425cbfb23f7840e39001")).isEqualTo("/new/{token}");
    }

    @Test
    void recruiterPathsStayReadable() {
        assertThat(RequestLog.safePath("/candidates/12/move")).isEqualTo("/candidates/12/move");
        assertThat(RequestLog.safePath("/interviewers")).isEqualTo("/interviewers");
        assertThat(RequestLog.safePath("/")).isEqualTo("/");
        // Code review: a session id in the URL never reaches the log.
        assertThat(RequestLog.safePath("/goals/3;jsessionid=6F2A9C1D")).isEqualTo("/goals/3");
    }

    @Test
    void theLineNamesTheFieldsButNeverTheirValues() {
        Map<String, String[]> params = new LinkedHashMap<>();
        params.put("name", new String[] {"Priya Sharma"});
        params.put("email", new String[] {"priya@example.com"});
        Map<String, Long> files = Map.of("resume", 186_368L);

        assertThat(RequestLog.fields(params, files)).isEqualTo(" fields=[name, email, resume(182 KB)]");
        assertThat(RequestLog.fields(Map.of(), Map.of())).isEmpty();
    }

    @Test
    void theValuesLineForTestingMasksPeopleAndShowsFilesAsTheirSize() {
        Map<String, String[]> params = new LinkedHashMap<>();
        params.put("name", new String[] {"Priya Sharma"});
        params.put("candidateEmail", new String[] {"priya@example.com"});
        params.put("message", new String[] {"Call me on +91 98765 43210 or write to priya@example.com"});
        params.put("reason", new String[] {"x".repeat(300)});

        String values = RequestLog.values(params, Map.of("files", 2_200_000L));

        assertThat(values).contains("name=***", "candidateEmail=***", "message=Call me on *** or write to ***@***",
                "files=(file, 2.1 MB)").doesNotContain("Priya", "98765", "example.com");
        assertThat(values).contains("x".repeat(RequestLog.MAX_VALUE) + "…").doesNotContain("x".repeat(RequestLog.MAX_VALUE + 1));
    }

    @Test
    void staticFilesAndTheHealthCheckAreSkipped() {
        assertThat(RequestLog.skipped("/app.css")).isTrue();
        assertThat(RequestLog.skipped("/reject-feedback.js")).isTrue();
        assertThat(RequestLog.skipped("/favicon.ico")).isTrue();
        assertThat(RequestLog.skipped("/actuator/health")).isTrue();
        assertThat(RequestLog.skipped("/dashboard")).isFalse();
    }
}
