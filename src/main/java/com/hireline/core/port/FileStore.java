package com.hireline.core.port;

/** Keeps uploaded files. */
public interface FileStore {

    /** @return a key to store on the candidate, safe to use as a file name */
    String save(byte[] content, String originalName);

    /** Removes a saved file; a missing file is not an error. */
    void delete(String key);
}
