package com.hireline.adapter.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.client.TestRestTemplate;

import com.hireline.HireLineIntegrationTest;

/** The request log runs on the real app: one line per request, a private link's token masked, static files left out. */
@HireLineIntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class RequestLogFlowTest {

    @Autowired TestRestTemplate http;

    @Test
    void eachRequestIsOneLineWithItsTokenMasked(CapturedOutput output) {
        http.getForObject("/goals", String.class);
        http.getForObject("/manager/1840424b6bfe49628e86ec87ee4fd7aa", String.class); // an unknown token: 404
        http.getForObject("/app.css", String.class);

        assertThat(output.getOut()).containsPattern("GET /goals 200 \\d+ms")
                .containsPattern("GET /manager/\\{token\\} 404 \\d+ms")
                .doesNotContain("1840424b6bfe49628e86ec87ee4fd7aa")
                .doesNotContain("GET /app.css");
    }
}
