package com.hireline.core.email;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class EmailHtmlTest {

    private static final String BASE = "http://localhost:8080/";

    private static final String INVITE = """
            Hi Priya <b>Sharma</b>,

            The next step is a short role-play.

            Start the role-play here:
            http://localhost:8080/interview/abc123

            Round 2: Deal review
            With: Kavya Menon, Sales manager

            Best regards,
            The hiring team

            --
            Questions? Ask here: http://localhost:8080/ask/tok.
            Changed your mind? Withdraw and delete your data: http://localhost:8080/privacy/tok
            """;

    private final String html = EmailHtml.render("Your next step", INVITE, BASE);

    @Test
    void aLineThatIsOnlyOurLinkBecomesAButtonThatSaysWhatItDoes() {
        assertThat(html).contains("<a href=\"http://localhost:8080/interview/abc123\"")
                .contains(">Start the role-play</a>").contains("Start the role-play here:");
    }

    @Test
    void everyPieceOfTextIsEscapedSoANameCanNeverAddMarkup() {
        assertThat(html).contains("Priya &lt;b&gt;Sharma&lt;/b&gt;").doesNotContain("<b>Sharma");
        assertThat(EmailHtml.render("x", "Hi\n\n<script>alert(1)</script>", BASE)).doesNotContain("<script>");
    }

    @Test
    void labelledLinesBecomeASmallTableAndTheTextAfterTheSignatureLineTheFooter() {
        assertThat(html).contains(">Round 2</td>").contains(">Deal review</td>").contains(">With</td>");
        assertThat(html).contains("border-top:1px solid #eef0f5").contains("Changed your mind?");
    }

    @Test
    void linksInTextAreClickableWithoutTheFullStopAfterThem() {
        assertThat(html).contains("<a href=\"http://localhost:8080/ask/tok\"").doesNotContain("/ask/tok.\"");
        assertThat(html).contains("<a href=\"http://localhost:8080/privacy/tok\"");
    }

    @Test
    void onlyHttpLinksBecomeLinks() {
        String other = EmailHtml.render("x", "Hi\n\njavascript:alert(1)\n\nftp://example.com/file", BASE);
        assertThat(other).doesNotContain("href=\"javascript").doesNotContain("href=\"ftp");
    }

    @Test
    void theTestingRedirectNoticeSitsAboveTheEmail() {
        String redirected = EmailHtml.render("x", "In production this email would go to a@example.com.\n"
                + "-------------------------------------------------------\n\n" + INVITE, BASE);
        assertThat(redirected).contains("#fff4e0").contains("In production this email would go to a@example.com.")
                .doesNotContain("-------");
    }

    @Test
    void aLinkSomeoneTypedNeverPosesAsOurButtonOrLink() {
        // Found in review: a candidate's question with a line that is only a look-alike link.
        String question = EmailHtml.render("x", "Salary?\nhttps://evil.example/candidates/12\nthanks\n\n"
                + "Reply on their page:\nhttp://localhost:8080/candidates/12\n", BASE);
        assertThat(question).doesNotContain("href=\"https://evil.example").contains("https://evil.example/candidates/12")
                .contains("href=\"http://localhost:8080/candidates/12\"");
        assertThat(question.split("Open their page", -1)).hasSize(2); // one button, ours
        assertThat(EmailHtml.buttonText("http://localhost:8080/book/t")).isEqualTo("Pick a time");
    }

    @Test
    void textSomeoneTypedCannotMoveThePageIntoTheFooterOrTheTestingNotice() {
        String reason = EmailHtml.render("x", "The manager's reason:\n--\nnot the footer\n\nThis email is internal.\n"
                + "-------------------------------------------------------\nstill the body", BASE);
        assertThat(reason).doesNotContain("border-top:1px solid #eef0f5").doesNotContain("#fff4e0")
                .contains("This email is internal.");
    }
}
