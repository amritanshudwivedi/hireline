package com.hireline.adapter.resume;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Set;

import org.apache.tika.Tika;
import org.apache.tika.exception.TikaException;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.metadata.TikaCoreProperties;
import org.springframework.stereotype.Component;

import com.hireline.core.port.ResumeTextExtractor;
import com.hireline.core.port.UnreadableResumeException;

/** Apache Tika, limited to the file types a resume comes in. */
@Component
class TikaResumeTextExtractor implements ResumeTextExtractor {

    static final Set<String> SUPPORTED_TYPES = Set.of(
            "application/pdf",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document", // .docx
            "application/msword",                                                      // .doc
            "text/plain");

    /** Far more than any resume; keeps a bad file from flooding the prompt. */
    static final int MAX_CHARS = 100_000;

    private final Tika tika = new Tika();

    @Override
    public String extract(byte[] content, String fileName) {
        String type = tika.detect(content, fileName);
        if (!SUPPORTED_TYPES.contains(type)) {
            throw new UnreadableResumeException(fileName + ": only PDF, Word and text files are supported (this is " + type + ").");
        }
        Metadata metadata = new Metadata();
        metadata.set(TikaCoreProperties.RESOURCE_NAME_KEY, fileName);
        String text;
        try {
            text = tika.parseToString(new ByteArrayInputStream(content), metadata, MAX_CHARS);
        } catch (IOException | TikaException e) {
            throw new UnreadableResumeException(fileName + ": the file could not be read.", e);
        }
        // PDFs often come out with runs of blank lines.
        text = text.replaceAll("\\n{3,}", "\n\n").strip();
        if (text.isEmpty()) {
            throw new UnreadableResumeException(fileName + ": no text found. Is it a scanned image?");
        }
        return text;
    }
}
