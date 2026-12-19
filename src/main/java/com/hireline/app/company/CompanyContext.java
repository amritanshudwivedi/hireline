package com.hireline.app.company;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hireline.app.InvalidInputException;
import com.hireline.core.company.CompanyDoc;
import com.hireline.core.interview.CandidateInput;
import com.hireline.core.port.CompanyDocRepository;

/**
 * The hiring company's documents (step 11): the company, its sales department and the team the hires join.
 * Given to the AI as data when it asks the intake questions and drafts the profile, and the approved sources of
 * the candidate Q&A. Global, not per goal. Made-up samples (resources/company) load in the demo profile only.
 */
@Service
public class CompanyContext {

    private static final Map<CompanyDoc.Kind, String> SAMPLES = Map.of(
            CompanyDoc.Kind.COMPANY, "company/company.md",
            CompanyDoc.Kind.DEPARTMENT, "company/department.md",
            CompanyDoc.Kind.TEAM, "company/team.md");

    private final CompanyDocRepository docs;
    private final ObjectMapper json;

    public CompanyContext(CompanyDocRepository docs, ObjectMapper json) {
        this.docs = docs;
        this.json = json;
    }

    public List<CompanyDoc> current() {
        return docs.current();
    }

    /** A new version of one document; the old one is kept. Hidden characters are removed before the checks. */
    public CompanyDoc replace(CompanyDoc.Kind kind, String title, String body) {
        title = CandidateInput.clean(title);
        body = CandidateInput.clean(body);
        List<String> problems = CompanyDoc.problems(title, body);
        if (!problems.isEmpty()) {
            throw new InvalidInputException(problems);
        }
        return docs.add(kind, title, body);
    }

    /**
     * Loads the made-up sample documents if there are none: on startup in the demo profile only
     * ({@link DemoCompanyDocs}), so they never reach a real company's candidates, and by the demo seed.
     */
    public void loadSamplesIfEmpty() {
        if (!docs.isEmpty()) {
            return;
        }
        for (CompanyDoc.Kind kind : CompanyDoc.Kind.values()) {
            String text = sample(SAMPLES.get(kind));
            int firstLineEnd = text.indexOf('\n');
            docs.add(kind, text.substring(0, firstLineEnd).strip(), text.substring(firstLineEnd + 1).strip());
        }
    }

    /**
     * The documents as a prompt sees them and the versions to record, from one read, so the audit names exactly
     * what the AI saw. Both null when there are none.
     */
    public record Snapshot(String promptJson, String versionsJson) {
    }

    public Snapshot snapshot() {
        List<CompanyDoc> current = docs.current();
        return current.isEmpty() ? new Snapshot(null, null) : new Snapshot(promptJson(current), versionsJson(current));
    }

    /** The documents as JSON data for a prompt, or null when there are none. Each has the id answers cite. */
    public String promptJson() {
        return snapshot().promptJson();
    }

    /** Which versions are in use, for the audit: {"COMPANY": 1, "TEAM": 2}; null when there are none. */
    public String versionsJson() {
        return snapshot().versionsJson();
    }

    private String promptJson(List<CompanyDoc> current) {
        return write(current.stream().map(doc -> {
            Map<String, String> row = new LinkedHashMap<>();
            row.put("id", doc.kind().sourceId());
            row.put("title", doc.title());
            row.put("text", doc.body());
            return row;
        }).toList());
    }

    private String versionsJson(List<CompanyDoc> current) {
        Map<String, Integer> versions = new LinkedHashMap<>();
        current.forEach(doc -> versions.put(doc.kind().name(), doc.version()));
        return write(versions);
    }

    private String write(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not write the company documents", e);
        }
    }

    private static String sample(String path) {
        try {
            return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Missing sample company document " + path, e);
        }
    }
}
