package com.hireline.core.port;

/** Turns a resume file (PDF, Word, text) into plain text. */
public interface ResumeTextExtractor {

    /** @throws UnreadableResumeException if the file is not a supported type or has no text */
    String extract(byte[] content, String fileName);
}
