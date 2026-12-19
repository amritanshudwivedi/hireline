package com.hireline.app.interviewer;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import com.hireline.app.llm.InvalidLlmOutputException;
import com.hireline.app.llm.LenientJson;
import com.hireline.app.llm.StructuredLlmCall.OutputReader;
import com.hireline.core.candidate.RoundSummary;
import com.hireline.core.interview.CandidateInput;
import com.hireline.core.resume.QuoteCheck;

/**
 * The AI's summary of a round's transcript, checked by code: each quote must be in the transcript (else it is kept,
 * marked unverified), and a summary that gives a verdict or a recommendation is refused (the interviewer decides).
 */
class RoundSummaryReader implements OutputReader<RoundSummary> {

    static final int MAX_SUMMARY = 1500;
    static final int MAX_POINTS = 4;
    static final int MAX_POINT = 300;

    /** Verdict words: the summary describes, it never judges. */
    static final Pattern VERDICT_TALK = Pattern.compile("\\b(strong hire|weak hire|no hire|not hire|do not hire|don't hire"
            + "|should (be )?(hired|rejected|advanced)|should (hire|reject|advance)"
            + "|(i|we) (would )?recommend|recommend(ed|s)? (hiring|rejecting|advancing|moving (him|her|them|the candidate))"
            + "|(reject|advance) (him|her|them|the candidate)|strong candidate|weak candidate"
            + "|(pass|fail)(ed|es)? the (round|interview))\\b", Pattern.CASE_INSENSITIVE);

    private final String transcript;

    RoundSummaryReader(String transcript) {
        this.transcript = transcript;
    }

    @Override
    public RoundSummary read(JsonNode output) {
        LenientJson root = LenientJson.of(output);
        String summary = root.text("summary", "overview");
        if (summary == null || summary.isBlank()) {
            throw new InvalidLlmOutputException("missing 'summary'");
        }
        if (summary.length() > MAX_SUMMARY) {
            throw new InvalidLlmOutputException("'summary' is over " + MAX_SUMMARY + " characters");
        }
        List<RoundSummary.Point> strengths = points(root.get("strengths", "positives"));
        List<RoundSummary.Point> concerns = points(root.get("concerns", "negatives", "risks"));
        List<String> texts = new ArrayList<>(List.of(summary));
        strengths.forEach(p -> texts.add(p.point()));
        concerns.forEach(p -> texts.add(p.point()));
        for (String text : texts) {
            var found = VERDICT_TALK.matcher(text);
            if (found.find()) {
                throw new InvalidLlmOutputException("the summary gives a verdict (\"" + found.group() + "\"): only describe");
            }
        }
        return new RoundSummary(summary.strip(), strengths, concerns, CandidateInput.manipulationPhrase(transcript).isPresent());
    }

    private List<RoundSummary.Point> points(JsonNode list) {
        if (list == null || list.isNull()) {
            return List.of();
        }
        if (!list.isArray()) {
            throw new InvalidLlmOutputException("strengths and concerns must be lists");
        }
        if (list.size() > MAX_POINTS) {
            throw new InvalidLlmOutputException("at most " + MAX_POINTS + " strengths and " + MAX_POINTS + " concerns");
        }
        List<RoundSummary.Point> points = new ArrayList<>();
        for (JsonNode item : list) {
            LenientJson p = LenientJson.of(item);
            String point = p.text("point", "text");
            if (point == null || point.isBlank() || point.length() > MAX_POINT) {
                throw new InvalidLlmOutputException("each point needs a short 'point'");
            }
            String quote = p.text("quote", "evidence");
            boolean verified = quote != null && quote.strip().split("\\s+").length >= 4 && QuoteCheck.isInResume(quote, transcript);
            points.add(new RoundSummary.Point(point.strip(), quote == null ? null : quote.strip(), verified));
        }
        return points;
    }
}
