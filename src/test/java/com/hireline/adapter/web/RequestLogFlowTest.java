package com.hireline.adapter.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.client.TestRestTemplate;

import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;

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
        http.getForObject("/dashboard?goal=987654", String.class);

        assertThat(output.getOut()).containsPattern("GET /goals 200 \\d+ms")
                .containsPattern("GET /manager/\\{token\\} 404 \\d+ms")
                .doesNotContain("1840424b6bfe49628e86ec87ee4fd7aa")
                .doesNotContain("GET /app.css")
                .containsPattern("GET /dashboard \\d+ \\d+ms fields=\\[goal\\]") // the field's name, not its value
                .doesNotContain("987654")
                .doesNotContain("values:"); // off by default
    }

    /** A form with a file, as the job page sends it: the field names and the file's size, never what was typed. */
    @Test
    void anUploadShowsItsFieldNamesAndFileSize(CapturedOutput output) {
        var form = new LinkedMultiValueMap<String, Object>();
        form.add("name", "Priya Logcheck");
        form.add("email", "priya.logcheck@example.com");
        form.add("resume", new ByteArrayResource(new byte[2048]) {
            @Override
            public String getFilename() {
                return "cv.txt";
            }
        });
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        http.postForEntity("/jobs/987654", new HttpEntity<>(form, headers), String.class);

        assertThat(output.getOut()).containsPattern("POST /jobs/987654 \\d+ \\d+ms fields=\\[name, email, resume\\(2 KB\\)\\]")
                .doesNotContain("Logcheck").doesNotContain("logcheck@example.com");
    }
}
