package com.hireline.adapter.file;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LocalFileStoreTest {

    @Test
    void savesUnderAUniqueSafeName(@TempDir Path dir) throws IOException {
        LocalFileStore store = new LocalFileStore(dir.toString());

        String first = store.save(new byte[] {1, 2}, "Asha Verma CV.pdf");
        String second = store.save(new byte[] {3}, "Asha Verma CV.pdf");

        assertThat(first).endsWith("-Asha_Verma_CV.pdf").isNotEqualTo(second);
        assertThat(Files.readAllBytes(dir.resolve(first))).containsExactly(1, 2);
    }

    @Test
    void namesCannotEscapeTheUploadFolder() {
        assertThat(LocalFileStore.safeName("../../etc/passwd")).isEqualTo("passwd");
        assertThat(LocalFileStore.safeName("C:\\Users\\x\\cv.docx")).isEqualTo("cv.docx");
        assertThat(LocalFileStore.safeName("..")).isEqualTo("resume");
        assertThat(LocalFileStore.safeName(null)).isEqualTo("resume");
    }
}
