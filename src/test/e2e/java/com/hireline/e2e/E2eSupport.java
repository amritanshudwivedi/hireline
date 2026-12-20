package com.hireline.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestInfo;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;

import com.hireline.HireLineIntegrationTest;
import com.hireline.RecordingEmailSender;
import com.hireline.core.port.EmailSender;
import com.hireline.core.port.LlmClient;
import com.microsoft.playwright.APIResponse;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.FormData;
import com.microsoft.playwright.options.RequestOptions;

/**
 * Starts a fresh HireLine for the e2e tests: the demo profile, the fake LLM, a throwaway Postgres and the
 * recording email sender. Settings from {@code .env} are overridden (see {@link HireLineIntegrationTest}),
 * and every test first checks that no real AI provider or mail server is wired in.
 * Candidate addresses are on example.com.
 *
 * <p>Selectors use {@code data-testid} attributes or form field names only, so a later restyle of the pages
 * does not break the tests. Each step is named; a failing step saves a screenshot and the failure message
 * says which step and where the screenshot is.
 */
@HireLineIntegrationTest
@ActiveProfiles("demo")
abstract class E2eSupport {

    static final Path SCREENSHOTS = Paths.get("target", "e2e", "screenshots");
    static final int WAIT_MS = 20_000;

    /** A strong call: the fake scorer quotes these exact sentences, so the 4-word quote check passes. */
    static final List<String> GOOD_CALL = List.of(
            "Thanks Meera. How do your reps track follow-ups today?",
            "Got it, let me make sure I understood: deals slip because follow-ups are missed?",
            "With PipeSure your reps see every follow-up in one place.",
            "I hear you on price: you would recover that cost if each rep saves one deal a quarter.",
            "Could we set up a 30-minute demo with your team lead next Tuesday?");

    /**
     * A weak call: "just sign today" makes the fake scorer give every skill a 1, so the rule says REJECT.
     * It ends right after the first challenge arrives: Finish must appear in the refreshed chat, without
     * another message or a page reload.
     */
    static final List<String> WEAK_CALL = List.of(
            "Hello Meera, our tool is great.",
            "It is the best tool on the market.",
            "Everyone uses it, really.",
            "The price is fine, just sign today.");

    private static Playwright playwright;
    private static Browser browser;

    @LocalServerPort int port;
    @Autowired LlmClient llm;
    @Autowired java.util.Optional<com.hireline.core.port.FallbackLlm> fallback;
    @Autowired EmailSender emailSender;
    @Autowired Environment environment;

    BrowserContext context;
    Page page;
    private String testName;
    private int stepNumber;

    @BeforeAll
    static void startBrowser() {
        playwright = Playwright.create();
        browser = playwright.chromium().launch();
    }

    @AfterAll
    static void stopBrowser() {
        if (playwright != null) {
            playwright.close();
        }
    }

    @BeforeEach
    void openPage(TestInfo info) {
        assertThat(llm.getClass().getSimpleName()).as("e2e must use the fake LLM").isEqualTo("FakeLlmClient");
        assertThat(fallback).as("e2e must never reach a fallback AI provider").isEmpty();
        assertThat(emailSender).as("e2e must never reach a mail server").isInstanceOf(RecordingEmailSender.class);
        assertThat(environment.getActiveProfiles()).contains("demo");

        testName = getClass().getSimpleName() + "-" + info.getTestMethod().orElseThrow().getName();
        stepNumber = 0;
        context = browser.newContext(new Browser.NewContextOptions().setBaseURL("http://127.0.0.1:" + port));
        context.setDefaultTimeout(WAIT_MS);
        page = context.newPage();
    }

    @AfterEach
    void closePage() {
        context.close();
    }

    /**
     * With {@code -De2e.screenshots=all}, every step also saves a screenshot of the page before and after it,
     * for a walkthrough of the pages (the recruiter agent reads them). Off by default.
     */
    static final boolean EVERY_STEP = "all".equals(System.getProperty("e2e.screenshots"));

    /** Runs one named step; on failure saves a screenshot and reports the step and the screenshot path. */
    void step(String name, Runnable action) {
        stepNumber++;
        String slug = name.toLowerCase().replaceAll("[^a-z0-9]+", "-");
        if (EVERY_STEP) {
            walkthrough(slug, "before");
        }
        try {
            action.run();
            if (EVERY_STEP) {
                walkthrough(slug, "after");
            }
        } catch (Throwable failure) {
            Path shot = SCREENSHOTS.resolve(String.format("%s-%02d-%s.png", testName, stepNumber, slug));
            try {
                page.screenshot(new Page.ScreenshotOptions().setPath(shot).setFullPage(true));
            } catch (RuntimeException ignored) {
                // the page may be gone; the failure below still says which step
            }
            throw new AssertionError("Step " + stepNumber + " \"" + name + "\" failed: " + failure.getMessage()
                    + "\nScreenshot: " + shot.toAbsolutePath(), failure);
        }
    }

    private void walkthrough(String slug, String when) {
        if (page.url().equals("about:blank")) {
            return; // nothing shown yet
        }
        try {
            page.screenshot(new Page.ScreenshotOptions().setFullPage(true).setPath(SCREENSHOTS.resolve("walkthrough")
                    .resolve(String.format("%s-%02d-%s-%s.png", testName, stepNumber, slug, when))));
        } catch (RuntimeException ignored) {
            // a walkthrough picture is a nice-to-have; never fail a test over it
        }
    }

    // --- the recruiter's steps, through the pages ---

    /** Creates a goal on the new-goal page, waits for the AI draft and approves it. Returns the goal id. */
    long createApprovedGoal(int rounds) {
        step("create a goal", () -> {
            page.navigate("/goals");
            page.getByTestId("new-goal").click();
            page.getByTestId("goal-text").fill("Hire 20 SDRs for our B2B SaaS team by end of March (e2e " + System.nanoTime() + ")");
            page.getByTestId("planned-rounds").fill(String.valueOf(rounds));
            page.getByTestId("create-goal").click();
        });
        step("chat with the AI: answer its first question, skip the second, then let it draft", () -> {
            page.getByTestId("intake-answer").fill("Bengaluru and Pune, inside sales"); // waits for the first question
            page.getByTestId("send-answer").click();
            assertThat(page.getByTestId("intake-reply")).containsText("Bengaluru and Pune, inside sales");
            assertThat(page.getByTestId("intake-question")).hasCount(2); // the next one, after the page refreshes
            page.getByTestId("skip-question").click();
            assertThat(page.getByTestId("intake-question")).hasCount(3);
            page.getByTestId("draft-now").click();
        });
        step("approve the role profile and round plan", () -> {
            assertThat(page.getByTestId("jd-summary")).not().isEmpty(); // the AI's job description, editable
            page.getByTestId("approver-name").fill("Alex Recruiter"); // waits until the draft is ready
            page.getByTestId("approve-profile").click();
            assertThat(page.getByTestId("profile-approved")).isVisible();
        });
        return Long.parseLong(page.url().replaceAll(".*/goals/(\\d+).*", "$1"));
    }

    /** Uploads a made-up resume with this example.com address and waits until the AI has read it. */
    long uploadResume(long goalId, String email) {
        long[] id = new long[1];
        step("upload a resume for " + email, () -> {
            page.navigate("/goals/" + goalId);
            page.getByTestId("resume-files").setInputFiles(resume(email));
            page.getByTestId("upload-resumes").click();
            // After an upload the goal page shows the list view; the email is an attribute, not shown text.
            Locator row = page.locator("[data-testid=candidate-row][data-email='" + email + "']");
            assertThat(row).isVisible();
            assertThat(row.getByTestId("reading")).hasCount(0);
            id[0] = Long.parseLong(row.getAttribute("data-candidate-id"));
        });
        return id[0];
    }

    void openCandidate(long candidateId) {
        page.navigate("/candidates/" + candidateId);
    }

    Locator currentStage() {
        return page.getByTestId("current-stage");
    }

    Locator moveBox(String to) {
        return page.getByTestId("move-" + to);
    }

    void screen(long candidateId) {
        step("screen the candidate", () -> {
            openCandidate(candidateId);
            moveBox("SCREENED").locator("button").click();
            assertThat(currentStage()).hasAttribute("data-stage", "SCREENED");
        });
    }

    /** Invites from the Stage box (SCREENED → ROUND_1) and returns the private interview link. */
    String invite(long candidateId) {
        String[] link = new String[1];
        step("invite to the AI interview", () -> {
            openCandidate(candidateId);
            page.getByTestId("invite").click();
            assertThat(currentStage()).hasAttribute("data-stage", "ROUND_1");
            // The page shows an absolute link built from hireline.public-base-url (localhost:8080 by default,
            // which may be a recruiter's own running app). Keep only the path, so it opens on this test app.
            link[0] = java.net.URI.create(page.getByTestId("interview-link").getAttribute("href")).getPath();
            assertThat(link[0]).startsWith("/interview/");
        });
        return link[0];
    }

    /** Plays the interview as the candidate: consent, start, one message at a time, then Finish. */
    void takeInterview(String link, List<String> lines) {
        step("take the AI interview", () -> {
            assertThat(link).as("only paths on the test app").startsWith("/");
            page.navigate(link);
            if (page.getByTestId("interview-start").count() > 0) { // not started yet
                page.getByTestId("interview-consent").check();
                page.getByTestId("interview-start").click();
            }
            for (String line : lines) {
                page.getByTestId("interview-message").fill(line);
                page.getByTestId("interview-send").click();
                assertThat(page.locator("#chat")).hasAttribute("data-waiting", "false"); // the buyer replied
            }
            page.getByTestId("interview-finish").click();
            assertThat(page.getByTestId("interview-done")).isVisible();
        });
    }

    /** Waits on the candidate page until the interview is scored, and returns the rule's decision. */
    String awaitInterviewDecision(long candidateId) {
        String[] decision = new String[1];
        step("wait for the interview to be scored", () -> {
            long until = System.currentTimeMillis() + WAIT_MS;
            openCandidate(candidateId);
            while (page.getByTestId("interview-decision").count() == 0) {
                if (System.currentTimeMillis() > until) {
                    throw new AssertionError("The interview was not scored within " + WAIT_MS / 1000 + " s.");
                }
                page.waitForTimeout(500);
                page.reload();
            }
            decision[0] = page.getByTestId("interview-decision").textContent().strip();
        });
        return decision[0];
    }

    /** Picks an active interviewer by name in a move box. */
    void chooseInterviewer(Locator move, String name) {
        String value = move.locator("select[name=interviewerId] option")
                .filter(new Locator.FilterOptions().setHasText(name)).getAttribute("value");
        move.locator("select[name=interviewerId]").selectOption(value);
    }

    /** Sends a stage move straight to the endpoint, as a crafted request would, skipping the page. */
    APIResponse postMove(long candidateId, String from, String to, String reason) {
        FormData form = FormData.create().set("from", from).set("to", to);
        if (reason != null) {
            form.set("reason", reason);
        }
        return page.request().post("/candidates/" + candidateId + "/stage", RequestOptions.create().setForm(form));
    }

    Locator lastHistoryRow() {
        return page.getByTestId("history-row").last();
    }

    /** The test resume, with its address swapped for this example.com one. */
    private static Path resume(String email) {
        assertThat(email).endsWith("@example.com");
        try (InputStream in = E2eSupport.class.getResourceAsStream("/resumes/asha-verma.txt")) {
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8)
                    .replace("asha.verma@example.com", email);
            Path dir = Files.createDirectories(Paths.get("target", "e2e", "resumes"));
            Path file = dir.resolve(email.replace('@', '_') + ".txt");
            Files.writeString(file, text);
            return file;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
