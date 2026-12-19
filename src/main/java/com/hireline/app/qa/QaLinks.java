package com.hireline.app.qa;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.hireline.core.candidate.Candidate;

/** The candidate's private Q&A link, for their emails and the candidate page (same token as "delete my data"). */
@Component
public class QaLinks {

    private final String publicBaseUrl;

    public QaLinks(@Value("${hireline.public-base-url}") String publicBaseUrl) {
        this.publicBaseUrl = publicBaseUrl.replaceAll("/+$", "");
    }

    public String link(Candidate candidate) {
        return link(candidate.accessToken());
    }

    public String link(String accessToken) {
        return publicBaseUrl + "/ask/" + accessToken;
    }
}
