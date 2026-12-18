package com.hireline.adapter.file;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.hireline.core.port.FileStore;

/** Files on local disk under hireline.uploads-dir (git-ignored). A cloud bucket would be another adapter. */
@Component
class LocalFileStore implements FileStore {

    private static final int MAX_NAME_LENGTH = 100;

    private final Path root;

    LocalFileStore(@Value("${hireline.uploads-dir:uploads}") String root) {
        this.root = Path.of(root).toAbsolutePath().normalize();
    }

    @Override
    public String save(byte[] content, String originalName) {
        String key = UUID.randomUUID() + "-" + safeName(originalName);
        try {
            Files.createDirectories(root);
            Files.write(root.resolve(key), content, StandardOpenOption.CREATE_NEW);
            return key;
        } catch (IOException e) {
            throw new UncheckedIOException("Could not store " + key, e);
        }
    }

    @Override
    public void delete(String key) {
        if (key == null || key.isBlank()) {
            return;
        }
        Path file = root.resolve(safeName(key)).normalize();
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not delete " + key, e);
        }
    }

    /** Keeps only the last path part and plain characters, so a name like "../../x" cannot escape root. */
    static String safeName(String originalName) {
        String name = originalName == null || originalName.isBlank() ? "resume" : originalName;
        name = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
        name = name.replaceAll("[^A-Za-z0-9._-]", "_").replaceAll("^\\.+", "");
        if (name.isEmpty()) {
            name = "resume";
        }
        return name.length() <= MAX_NAME_LENGTH ? name : name.substring(name.length() - MAX_NAME_LENGTH);
    }
}
