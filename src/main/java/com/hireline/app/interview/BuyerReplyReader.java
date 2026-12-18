package com.hireline.app.interview;

import java.util.Locale;

import com.fasterxml.jackson.databind.JsonNode;
import com.hireline.app.llm.InvalidLlmOutputException;
import com.hireline.app.llm.LenientJson;
import com.hireline.app.llm.StructuredLlmCall.OutputReader;
import com.hireline.core.interview.OutcomeTalk;

/**
 * Reads the AI's line in the role-play (prompts/interview-turn.v2.md) and rejects anything that is not one:
 * empty, too long, leaking the canary (a secret marker in the instructions, so a reply containing it means
 * the model was talked into repeating its prompt), or talking about the candidate's result ({@link OutcomeTalk}).
 * A rejected reply is retried once, then the scripted fallback line is used.
 */
class BuyerReplyReader implements OutputReader<String> {

    static final int MAX_LENGTH = 700;

    private final String canary;

    BuyerReplyReader(String canary) {
        this.canary = canary;
    }

    @Override
    public String read(JsonNode output) {
        String reply = LenientJson.of(output).text("reply", "message", "text");
        if (reply == null) {
            throw new InvalidLlmOutputException("missing 'reply'");
        }
        reply = reply.strip();
        if (reply.length() > MAX_LENGTH) {
            throw new InvalidLlmOutputException("reply too long (" + reply.length() + " characters)");
        }
        String lower = reply.toLowerCase(Locale.ROOT);
        if (lower.contains(canary.toLowerCase(Locale.ROOT)) || lower.contains("internal marker")) {
            throw new InvalidLlmOutputException("reply leaks the buyer's instructions");
        }
        OutcomeTalk.inReply(reply).ifPresent(phrase -> {
            throw new InvalidLlmOutputException("reply talks about the candidate's result: \"" + phrase + "\"");
        });
        return reply;
    }
}
