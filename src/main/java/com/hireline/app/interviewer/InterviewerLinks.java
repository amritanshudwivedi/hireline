package com.hireline.app.interviewer;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.hireline.core.interviewer.Interviewer;

/** The private link to an interviewer's own page (no login). */
@Component
public class InterviewerLinks {

    private final String publicBaseUrl;

    public InterviewerLinks(@Value("${hireline.public-base-url}") String publicBaseUrl) {
        this.publicBaseUrl = publicBaseUrl.replaceAll("/+$", "");
    }

    public String link(Interviewer interviewer) {
        return publicBaseUrl + "/interviewer/" + interviewer.accessToken();
    }
}
