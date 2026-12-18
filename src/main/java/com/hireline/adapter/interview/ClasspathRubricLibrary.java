package com.hireline.adapter.interview;

import java.io.IOException;
import java.io.UncheckedIOException;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hireline.core.interview.Rubric;
import com.hireline.core.port.RubricLibrary;

/** Rubrics live in src/main/resources/interview/<version>.json. */
@Component
class ClasspathRubricLibrary implements RubricLibrary {

    private final ObjectMapper json;

    ClasspathRubricLibrary(ObjectMapper json) {
        this.json = json;
    }

    @Override
    public Rubric load(String version) {
        try {
            Rubric rubric = json.readValue(new ClassPathResource("interview/" + version + ".json").getInputStream(),
                    Rubric.class);
            if (!version.equals(rubric.version())) {
                throw new IllegalStateException("Rubric file " + version + " says it is " + rubric.version());
            }
            return rubric;
        } catch (IOException e) {
            throw new UncheckedIOException("No interview rubric " + version, e);
        }
    }
}
