package com.hireline.app.qa;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import com.hireline.app.llm.InvalidLlmOutputException;
import com.hireline.app.llm.LenientJson;
import com.hireline.app.llm.StructuredLlmCall;
import com.hireline.core.candidate.CandidateQuestion;
import com.hireline.core.interview.CandidateInput;

/**
 * Checks the AI's answer to a candidate's question (design rule 6). An answer must cite at least one of the sources
 * it was given, and only those; it must not state the candidate's own result. Otherwise it is refused (retry once, then
 * the question goes to the recruiter). "Pass to the recruiter" is always a valid answer.
 */
class AnswerReader implements StructuredLlmCall.OutputReader<AnswerReader.Answer> {

    static final int MAX_REASON = 300;

    record Answer(boolean forRecruiter, String text, List<String> sources, String reason) {
    }

    private final Set<String> sourceIds;

    AnswerReader(Set<String> sourceIds) {
        this.sourceIds = sourceIds;
    }

    @Override
    public Answer read(JsonNode output) {
        LenientJson in = LenientJson.of(output);
        JsonNode pass = in.get("pass_to_recruiter", "passToRecruiter", "pass");
        if (pass != null && (pass.asBoolean(false) || "true".equalsIgnoreCase(pass.asText()))) {
            String reason = in.text("reason", "why");
            reason = reason == null || reason.isBlank() ? "The approved sources do not answer it." : CandidateInput.clean(reason).strip();
            return new Answer(true, null, List.of(), reason.length() > MAX_REASON ? reason.substring(0, MAX_REASON) : reason);
        }
        String text = in.text("answer", "reply");
        if (text == null || text.isBlank()) {
            throw new InvalidLlmOutputException("No answer and no pass_to_recruiter");
        }
        text = CandidateInput.clean(text).strip();
        if (text.length() > CandidateQuestion.MAX_ANSWER) {
            throw new InvalidLlmOutputException("The answer is " + text.length() + " characters; at most "
                    + CandidateQuestion.MAX_ANSWER);
        }
        String found = aboutTheirResult(text);
        if (found != null) {
            throw new InvalidLlmOutputException("The answer talks about a result (\"" + found + "\")");
        }
        List<String> sources = sources(in.get("sources", "source", "source_ids"));
        if (sources.isEmpty()) {
            throw new InvalidLlmOutputException("The answer cites no source");
        }
        for (String id : sources) {
            if (!sourceIds.contains(id)) {
                throw new InvalidLlmOutputException("The answer cites \"" + id + "\", which is not one of the sources given");
            }
        }
        return new Answer(false, text, sources, null);
    }

    /**
     * A statement about this candidate's own result. Narrower than the role-play's check (OutcomeTalk): describing
     * the process ("if it goes well, you move on to the next round") is what the Q&A is for.
     */
    static final List<Pattern> RESULT = List.of(
            Pattern.compile("\\byou('ve| have)? (passed|failed|cleared)\\b"),
            Pattern.compile("\\b(you('re| are)|you('ve| have) been) (hired|rejected|selected|shortlisted|approved|not selected)\\b"),
            Pattern.compile("\\byou (scored|got) (a |an )?\\d"),
            Pattern.compile("\\byour (score|rating|result|results) (is|was|were|are)\\b"),
            Pattern.compile("\\b(you('re| are)|you('ve| have) been) (moving|moved|going|advanced) (on )?to the next round\\b"));

    static String aboutTheirResult(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        for (Pattern pattern : RESULT) {
            Matcher m = pattern.matcher(lower);
            if (m.find()) {
                return m.group();
            }
        }
        return null;
    }

    /** A list of ids, or one id as a string; lower case, no duplicates. */
    private static List<String> sources(JsonNode node) {
        List<String> ids = new ArrayList<>();
        if (node == null || node.isNull()) {
            return ids;
        }
        if (node.isArray()) {
            node.forEach(item -> add(ids, item.asText()));
        } else {
            for (String part : node.asText().split(",")) {
                add(ids, part);
            }
        }
        return ids;
    }

    private static void add(List<String> ids, String id) {
        String clean = id == null ? "" : id.strip().toLowerCase(Locale.ROOT);
        if (!clean.isEmpty() && !ids.contains(clean)) {
            ids.add(clean);
        }
    }
}
