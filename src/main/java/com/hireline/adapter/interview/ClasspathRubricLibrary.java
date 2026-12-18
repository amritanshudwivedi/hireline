package com.hireline.adapter.interview;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.hireline.core.interview.InterviewSpec;
import com.hireline.core.interview.InterviewStage;
import com.hireline.core.port.RubricLibrary;

/**
 * Built-in specs live in src/main/resources/interview/&lt;version&gt;.json and never change once used.
 * Files from before step 5c name the parts DISCOVERY, OBJECTION_PRICE, …: those keys are read as the
 * current part names, so old interviews still load their own file.
 */
@Component
class ClasspathRubricLibrary implements RubricLibrary {

    private final ObjectMapper json;

    ClasspathRubricLibrary(ObjectMapper json) {
        this.json = json;
    }

    @Override
    public InterviewSpec load(String version) {
        try {
            ObjectNode tree = (ObjectNode) json.readTree(new ClassPathResource("interview/" + version + ".json").getInputStream());
            renameParts(tree, "stageGoals");
            renameParts(tree, "fallbacks");
            InterviewSpec spec = json.treeToValue(tree, InterviewSpec.class);
            if (!version.equals(spec.version())) {
                throw new IllegalStateException("Spec file " + version + " says it is " + spec.version());
            }
            return spec;
        } catch (IOException e) {
            throw new UncheckedIOException("No interview spec " + version, e);
        }
    }

    private static void renameParts(ObjectNode tree, String field) {
        JsonNode parts = tree.get(field);
        if (!(parts instanceof ObjectNode object)) {
            return;
        }
        List<String> names = new ArrayList<>();
        object.fieldNames().forEachRemaining(names::add);
        ObjectNode renamed = object.objectNode();
        names.forEach(name -> renamed.set(InterviewStage.of(name).name(), object.get(name)));
        tree.set(field, renamed);
    }
}
