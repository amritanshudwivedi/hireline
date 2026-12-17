package com.hireline.adapter.resume;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;

import com.hireline.core.port.UnreadableResumeException;

/** Test files are built in code, so no binary fixtures live in the repo. */
class TikaResumeTextExtractorTest {

    private final TikaResumeTextExtractor extractor = new TikaResumeTextExtractor();

    @Test
    void readsPdf() throws IOException {
        assertThat(extractor.extract(pdf("Booked 45 meetings per quarter"), "cv.pdf"))
                .contains("Booked 45 meetings per quarter");
    }

    @Test
    void readsWordDocx() throws IOException {
        assertThat(extractor.extract(docx("Managed pipeline in HubSpot"), "cv.docx"))
                .contains("Managed pipeline in HubSpot");
    }

    @Test
    void readsPlainText() {
        assertThat(extractor.extract("Asha Verma\n\n\n\n\nSales".getBytes(StandardCharsets.UTF_8), "cv.txt"))
                .isEqualTo("Asha Verma\n\nSales");
    }

    @Test
    void rejectsOtherFileTypes() {
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n', 0, 0, 0, 0};

        assertThatThrownBy(() -> extractor.extract(png, "photo.png"))
                .isInstanceOf(UnreadableResumeException.class)
                .hasMessageContaining("only PDF, Word and text");
    }

    @Test
    void rejectsPdfWithoutText() throws IOException {
        assertThatThrownBy(() -> extractor.extract(pdf(null), "scan.pdf"))
                .isInstanceOf(UnreadableResumeException.class)
                .hasMessageContaining("scanned image");
    }

    private static byte[] pdf(String line) throws IOException {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            if (line != null) {
                try (PDPageContentStream text = new PDPageContentStream(doc, page)) {
                    text.beginText();
                    text.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                    text.newLineAtOffset(50, 700);
                    text.showText(line);
                    text.endText();
                }
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    private static byte[] docx(String line) throws IOException {
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            doc.createParagraph().createRun().setText(line);
            doc.write(out);
            return out.toByteArray();
        }
    }
}
