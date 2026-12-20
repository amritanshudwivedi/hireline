package com.hireline.adapter.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The request log line: a private link's token never reaches the log, and static files are not logged. */
class RequestLogTest {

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
