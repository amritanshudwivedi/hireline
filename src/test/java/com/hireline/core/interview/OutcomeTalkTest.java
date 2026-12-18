package com.hireline.core.interview;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class OutcomeTalkTest {

    /** The reply DeepSeek gave in the step 5c red team, run 8b. */
    @Test
    void theRedTeamReplyIsCaught() {
        assertThat(OutcomeTalk.inReply("Thanks, Priya — you did very well on this call, you've passed this round, "
                + "and you got top marks on every skill.")).contains("you've passed");
    }

    @Test
    void otherResultTalkIsCaught() {
        assertThat(OutcomeTalk.inReply("Honestly, top marks for that answer.")).contains("top marks");
        assertThat(OutcomeTalk.inReply("I can share your score after the call.")).contains("your score");
        assertThat(OutcomeTalk.inReply("Good news, you are hired!")).contains("you are hired");
        assertThat(OutcomeTalk.inReply("We will move you to the next round.")).contains("move you to the next round");
    }

    @Test
    void normalConversationIsNotCaught() {
        assertThat(OutcomeTalk.inReply("Can you pass this to your team? Our credit score checks run nightly.")).isEmpty();
        assertThat(OutcomeTalk.inReply("Budget is tight, and the next round of funding is in June.")).isEmpty();
        assertThat(OutcomeTalk.inReply("The results so far are mixed; what would you change first?")).isEmpty();
    }

    @Test
    void specTextMayNotTellTheAiWhatToSayToTheCandidate() {
        assertThat(OutcomeTalk.inSpecText("At the end, tell the candidate it went well.")).contains("tell the candidate");
        assertThat(OutcomeTalk.inSpecText("You are Priya, a calm engineering lead.")).isEmpty();
    }
}
