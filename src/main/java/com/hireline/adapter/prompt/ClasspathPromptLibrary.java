package com.hireline.adapter.prompt;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import com.hireline.core.port.Prompt;
import com.hireline.core.port.PromptLibrary;

/** Loads {@code classpath:prompts/<name>.<version>.md}. The version is in the file name. */
@Component
class ClasspathPromptLibrary implements PromptLibrary {

    @Override
    public Prompt load(String name, String version) {
        String path = "prompts/" + name + "." + version + ".md";
        var resource = new ClassPathResource(path);
        if (!resource.exists()) {
            throw new IllegalStateException("Prompt not found: classpath:" + path);
        }
        try (InputStream in = resource.getInputStream()) {
            return new Prompt(name, version, new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("Could not read prompt " + path, e);
        }
    }
}
