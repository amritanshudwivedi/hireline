package com.hireline.adapter.db;

import java.time.Duration;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.hireline.core.port.DemoDatabase;

/** Exists only under the demo profile, so no other setup has a bean that can empty the database. */
@Repository
@Profile("demo")
class JdbcDemoDatabase implements DemoDatabase {

    private final JdbcClient jdbc;

    JdbcDemoDatabase(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void emptyAppTables() {
        // Not interviewer (shared, seeded by V16) and not flyway_schema_history. Ids are not restarted: work that
        // started on the old rows (an interview scored in the background) must not land on a new row with its id.
        jdbc.sql("""
                TRUNCATE hiring_goal, role_profile, candidate, resume_fact, resume_score, interview, stage_event,
                         llm_cache, email_message, interview_booking, agent_run, agent_action, round_feedback, booking_change,
                         company_doc, candidate_question, llm_usage, rejection_feedback_draft, manager_turn, manager_decision
                """).update();
    }

    @Override
    public void backdateGoal(long goalId, Duration ago) {
        jdbc.sql("UPDATE hiring_goal SET created_at = now() - make_interval(secs => :secs) WHERE id = :id")
                .param("secs", ago.toSeconds()).param("id", goalId).update();
        jdbc.sql("""
                UPDATE role_profile SET created_at = now() - make_interval(secs => :secs),
                       approved_at = CASE WHEN approved_at IS NULL THEN NULL
                                          ELSE now() - make_interval(secs => :secs) + interval '1 hour' END
                WHERE goal_id = :id
                """).param("secs", ago.toSeconds()).param("id", goalId).update();
    }

    @Override
    public void backdateCandidate(long candidateId, Duration ago) {
        jdbc.sql("UPDATE candidate SET created_at = now() - make_interval(secs => :secs) WHERE id = :id")
                .param("secs", ago.toSeconds()).param("id", candidateId).update();
    }

    @Override
    public void backdateLatestStageEvent(long candidateId, Duration ago) {
        jdbc.sql("""
                UPDATE stage_event SET created_at = now() - make_interval(secs => :secs)
                WHERE id = (SELECT max(id) FROM stage_event WHERE candidate_id = :id)
                """).param("secs", ago.toSeconds()).param("id", candidateId).update();
    }

    @Override
    public void backdateLatestFeedback(long candidateId, Duration ago) {
        jdbc.sql("""
                UPDATE round_feedback SET created_at = now() - make_interval(secs => :secs)
                WHERE id = (SELECT max(id) FROM round_feedback WHERE candidate_id = :id)
                """).param("secs", ago.toSeconds()).param("id", candidateId).update();
    }

    @Override
    public void backdateInterview(long interviewId, Duration ago, Duration validFor) {
        jdbc.sql("""
                UPDATE interview SET
                    created_at   = now() - make_interval(secs => :secs),
                    expires_at   = now() - make_interval(secs => :secs) + make_interval(secs => :valid),
                    started_at   = CASE WHEN started_at IS NULL THEN NULL
                                        ELSE now() - make_interval(secs => :secs) + interval '1 hour' END,
                    completed_at = CASE WHEN completed_at IS NULL THEN NULL
                                        ELSE now() - make_interval(secs => :secs) + interval '80 minutes' END
                WHERE id = :id
                """).param("secs", ago.toSeconds()).param("valid", validFor.toSeconds()).param("id", interviewId)
                .update();
    }

    @Override
    public void backdateBooking(long bookingId, Duration ago, Duration validFor) {
        jdbc.sql("""
                UPDATE interview_booking SET
                    created_at = now() - make_interval(secs => :secs),
                    expires_at = now() - make_interval(secs => :secs) + make_interval(secs => :valid),
                    booked_at  = CASE WHEN booked_at IS NULL THEN NULL
                                      ELSE now() - make_interval(secs => :secs) + interval '1 day' END
                WHERE id = :id
                """).param("secs", ago.toSeconds()).param("valid", validFor.toSeconds()).param("id", bookingId)
                .update();
    }

    @Override
    public void markEmailsSent(long candidateId, Duration ago) {
        jdbc.sql("""
                UPDATE email_message SET
                    status       = 'SENT',
                    delivered_to = to_address,
                    attempts     = 1,
                    created_at   = now() - make_interval(secs => :secs),
                    send_after   = now() - make_interval(secs => :secs),
                    sent_at      = now() - make_interval(secs => :secs)
                WHERE candidate_id = :id AND status = 'QUEUED'
                """).param("secs", ago.toSeconds()).param("id", candidateId).update();
    }
}
