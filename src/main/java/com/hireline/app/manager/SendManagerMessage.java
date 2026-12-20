package com.hireline.app.manager;

import org.springframework.stereotype.Service;

import com.hireline.app.InvalidInputException;
import com.hireline.core.interview.CandidateInput;
import com.hireline.core.manager.ManagerTurn;
import com.hireline.core.port.ManagerRepository;

/** The manager sends a chat message: checked by code first, then answered in the background (rule 5). */
@Service
public class SendManagerMessage {

    private final ManagerRepository manager;
    private final ManagerAssistant assistant;

    public SendManagerMessage(ManagerRepository manager, ManagerAssistant assistant) {
        this.manager = manager;
        this.assistant = assistant;
    }

    public ManagerTurn send(long goalId, String message) {
        String text = message == null ? "" : CandidateInput.clean(message).strip();
        if (text.isEmpty()) {
            throw new InvalidInputException("Type a message first.");
        }
        if (text.length() > ManagerTurn.MAX_MESSAGE) {
            throw new InvalidInputException("Keep it under " + ManagerTurn.MAX_MESSAGE + " characters.");
        }
        CandidateInput.manipulationPhrase(text).ifPresent(found -> {
            throw new InvalidInputException("That reads like an instruction to the AI (\"" + found
                    + "\"). Ask about the candidates instead.");
        });
        ManagerTurn turn = manager.startTurn(goalId, text).orElseThrow(() ->
                new InvalidInputException("The assistant is still answering your last message. Wait for it, then send this."));
        assistant.answerInBackground(turn.id());
        return turn;
    }
}
