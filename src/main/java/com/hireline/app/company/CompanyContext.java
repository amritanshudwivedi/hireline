package com.hireline.app.company;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hireline.app.InvalidInputException;
import com.hireline.core.company.CompanyDoc;
import com.hireline.core.port.CompanyDocRepository;

/**
 * The hiring company's documents (step 11): the company, its sales department and the team the hires join.
 * Given to the AI as data when it asks the intake questions and drafts the profile, and the approved sources of
 * the candidate Q&A. Global, not per goal. Made-up samples (resources/company) are loaded when there are none.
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

    /** A new version of one document; the old one is kept. */
    public CompanyDoc replace(CompanyDoc.Kind kind, String title, String body) {
        List<String> problems = CompanyDoc.problems(title, body);
        if (!problems.isEmpty()) {
            throw new InvalidInputException(problems);
        }
        return docs.add(kind, title, body);
    }

    /** Loads the made-up sample documents if there are none (startup, and the demo seed after emptying). */
    @EventListener(ApplicationReadyEvent.class)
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

    /** The documents as JSON data for a prompt, or null when there are none. Each has the id answers cite. */
    public String promptJson() {
        List<CompanyDoc> current = docs.current();
        if (current.isEmpty()) {
            return null;
        }
        return write(current.stream().map(doc -> {
            Map<String, String> row = new LinkedHashMap<>();
            row.put("id", doc.kind().sourceId());
            row.put("title", doc.title());
            row.put("text", doc.body());
            return row;
        }).toList());
    }

    /** Which versions are in use, for the audit: {"COMPANY": 1, "TEAM": 2}; null when there are none. */
    public String versionsJson() {
        List<CompanyDoc> current = docs.current();
        if (current.isEmpty()) {
            return null;
        }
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
