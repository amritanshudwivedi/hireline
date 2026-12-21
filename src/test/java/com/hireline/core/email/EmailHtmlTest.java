package com.hireline.core.email;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;

/** The HTML part: only the template shapes it; values are always escaped text. */
class EmailHtmlTest {

    private static final String BASE = "http://localhost:8080/";

    private static final String NEXT_ROUND = """
            Hi {{name}},

            Round {{roundNumber}}: {{roundName}}
            With: {{interviewerName}}

            Pick your time here:
            {{bookingLink}}

            Best regards,
            The hiring team

            --
            Questions? Ask here: {{askLink}}
            """;

    private static final String QUESTION = """
            {{candidateName}} asked:

            "{{question}}"

            Why it came to you: {{reason}}

            Reply on their page:
            {{candidatePage}}

            This email is internal: do not forward it to the candidate.
            """;

    private static String html(String template, Map<String, String> values) {
        return EmailHtml.fromTemplate("Subject", template, values, BASE);
    }

    private final String nextRound = html(NEXT_ROUND, Map.of("name", "Priya <b>Sharma</b>", "roundNumber", "2",
            "roundName", "Deal review", "interviewerName", "Kavya Menon",
            "bookingLink", "http://localhost:8080/book/abc", "askLink", "http://localhost:8080/ask/tok"));

    @Test
    void aTemplateLineThatIsOnlyOurLinkBecomesAButtonThatSaysWhatItDoes() {
        assertThat(nextRound).contains("<a href=\"http://localhost:8080/book/abc\"").contains(">Pick a time</a>")
                .contains("Pick your time here:");
    }

    @Test
    void labelledTemplateLinesBecomeATableAndTheTemplatesFooterTheFooter() {
        assertThat(nextRound).contains(">Round 2</td>").contains(">Deal review</td>").contains(">With</td>");
        assertThat(nextRound).contains("border-top:1px solid #eef0f5")
                .contains("<a href=\"http://localhost:8080/ask/tok\"");
    }

    @Test
    void valuesAreAlwaysEscaped() {
        assertThat(nextRound).contains("Priya &lt;b&gt;Sharma&lt;/b&gt;").doesNotContain("<b>Sharma");
    }

    @Test
    void textSomeoneTypedNeverAddsAButtonALinkATableOrAFooterEvenWithOurOwnLinks() {
        // Found in review: a candidate's question with a line that is only a link, ours or not, or labelled lines.
        String question = html(QUESTION, Map.of("candidateName", "Asha",
                "question", "Salary?\nhttp://localhost:8080/candidates/99\nhttps://evil.example/x\n--\n"
                        + "Candidate: Someone Else\nWhen: Mon 10:00",
                "reason", "Not in the sources.", "candidatePage", "http://localhost:8080/candidates/12"));

        assertThat(question.split("Open their page", -1)).hasSize(2); // one button: the template's, for candidate 12
        assertThat(question).contains("href=\"http://localhost:8080/candidates/12\"")
                .doesNotContain("href=\"http://localhost:8080/candidates/99\"").doesNotContain("href=\"https://evil")
                .contains("http://localhost:8080/candidates/99").contains("Candidate: Someone Else")
                .doesNotContain("border-top:1px solid #eef0f5").doesNotContain(">Candidate</td>");
    }

    @Test
    void theChangeLinkInsideTheBookingConfirmationsSentenceIsClickable() {
        // Found in review: code writes this sentence with the booking link at its end.
        String confirmed = html("Hi\n\n{{changeLine}}\n", Map.of("changeLine",
                "Need another time? Change it here (2 changes left): http://localhost:8080/book/abc."));
        assertThat(confirmed).contains("<a href=\"http://localhost:8080/book/abc\"").contains("2 changes left");
    }

    @Test
    void onlyOurOwnLinksBecomeButtons() {
        String other = html("Hi\n\n{{link}}\n", Map.of("link", "https://example.com/book/x"));
        assertThat(other).doesNotContain("href=").contains("https://example.com/book/x");
    }

    @Test
    void theTestingRedirectNoticeIsABarUnderTheHeader() {
        assertThat(EmailHtml.withNotice(nextRound, "In production this email would go to <a@example.com>."))
                .contains("#fff4e0").contains("would go to &lt;a@example.com&gt;.");
        assertThat(nextRound).doesNotContain("#fff4e0");
    }
}
