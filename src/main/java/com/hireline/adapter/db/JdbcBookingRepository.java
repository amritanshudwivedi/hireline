package com.hireline.adapter.db;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.hireline.core.candidate.Stage;
import com.hireline.core.port.BookingRepository;
import com.hireline.core.scheduling.Booking;
import com.hireline.core.scheduling.BookingChange;
import com.hireline.core.scheduling.Slot;
import com.hireline.core.scheduling.SlotTakenException;

/** Double booking is stopped by the unique index interview_booking_slot_taken, not by a check before writing. */
@Repository
class JdbcBookingRepository implements BookingRepository {

    private final JdbcClient jdbc;

    JdbcBookingRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Booking createLink(long candidateId, Stage forStage, long interviewerId, String token, Duration validFor) {
        return jdbc.sql("""
                INSERT INTO interview_booking (candidate_id, for_stage, interviewer_id, token, expires_at)
                VALUES (:candidateId, :forStage, :interviewerId, :token, now() + make_interval(secs => :seconds))
                RETURNING *
                """)
                .param("candidateId", candidateId)
                .param("forStage", forStage.name())
                .param("interviewerId", interviewerId)
                .param("token", token)
                .param("seconds", validFor.toSeconds())
                .query(this::map)
                .single();
    }

    @Override
    public Optional<Booking> findByToken(String token) {
        return jdbc.sql("SELECT * FROM interview_booking WHERE token = :token").param("token", token)
                .query(this::map).optional();
    }

    @Override
    public List<Booking> findByCandidate(long candidateId) {
        return jdbc.sql("SELECT * FROM interview_booking WHERE candidate_id = :id ORDER BY created_at DESC, id DESC")
                .param("id", candidateId).query(this::map).list();
    }

    @Override
    public List<Booking> bookedFor(long interviewerId) {
        return jdbc.sql("""
                SELECT * FROM interview_booking
                WHERE interviewer_id = :id AND status = 'BOOKED' AND slot_start IS NOT NULL
                ORDER BY slot_start
                """).param("id", interviewerId).query(this::map).list();
    }

    @Override
    public java.util.Map<Long, Booking> latestByGoal(long goalId) {
        java.util.Map<Long, Booking> latest = new java.util.HashMap<>();
        jdbc.sql("""
                SELECT DISTINCT ON (b.candidate_id) b.* FROM interview_booking b
                JOIN candidate c ON c.id = b.candidate_id WHERE c.goal_id = :goalId
                ORDER BY b.candidate_id, b.created_at DESC, b.id DESC
                """).param("goalId", goalId).query(this::map).list()
                .forEach(b -> latest.put(b.candidateId(), b));
        return latest;
    }

    @Override
    public Map<Long, Integer> bookedCounts(Instant from, Instant to) {
        Map<Long, Integer> counts = new java.util.HashMap<>();
        jdbc.sql("""
                SELECT interviewer_id, count(*) AS n FROM interview_booking
                WHERE status = 'BOOKED' AND slot_start >= :from AND slot_start < :to
                GROUP BY interviewer_id
                """)
                .param("from", java.sql.Timestamp.from(from)).param("to", java.sql.Timestamp.from(to))
                .query((rs, row) -> counts.put(rs.getLong("interviewer_id"), rs.getInt("n"))).list();
        return counts;
    }

    @Override
    public Set<Instant> bookedStarts(long interviewerId) {
        return new HashSet<>(jdbc.sql("""
                SELECT slot_start FROM interview_booking WHERE interviewer_id = :id AND status = 'BOOKED'
                """).param("id", interviewerId).query((rs, row) -> instant(rs, "slot_start")).list());
    }

    @Override
    public boolean book(long bookingId, Slot slot) {
        try {
            return jdbc.sql("""
                    UPDATE interview_booking
                    SET status = 'BOOKED', slot_start = :start, slot_end = :end, booked_at = now()
                    WHERE id = :id AND status = 'OPEN' AND expires_at > now()
                    """)
                    .param("id", bookingId)
                    .param("start", OffsetDateTime.ofInstant(slot.start(), ZoneOffset.UTC))
                    .param("end", OffsetDateTime.ofInstant(slot.end(), ZoneOffset.UTC))
                    .update() == 1;
        } catch (DuplicateKeyException e) {
            throw new SlotTakenException();
        }
    }

    @Override
    public boolean reschedule(long bookingId, Slot from, Slot to) {
        try {
            boolean moved = jdbc.sql("""
                    UPDATE interview_booking SET slot_start = :start, slot_end = :end
                    WHERE id = :id AND status = 'BOOKED' AND slot_start = :from
                    """)
                    .param("id", bookingId)
                    .param("from", utc(from.start()))
                    .param("start", utc(to.start()))
                    .param("end", utc(to.end()))
                    .update() == 1;
            if (moved) {
                jdbc.sql("INSERT INTO booking_change (booking_id, from_start, to_start) VALUES (:id, :from, :to)")
                        .param("id", bookingId).param("from", utc(from.start())).param("to", utc(to.start())).update();
            }
            return moved;
        } catch (DuplicateKeyException e) {
            throw new SlotTakenException();
        }
    }

    @Override
    public List<BookingChange> changes(long bookingId) {
        return jdbc.sql("SELECT * FROM booking_change WHERE booking_id = :id ORDER BY changed_at, id")
                .param("id", bookingId).query(JdbcBookingRepository::change).list();
    }

    @Override
    public List<BookingChange> changesForCandidate(long candidateId) {
        return jdbc.sql("""
                SELECT ch.* FROM booking_change ch JOIN interview_booking b ON b.id = ch.booking_id
                WHERE b.candidate_id = :id ORDER BY ch.changed_at, ch.id
                """).param("id", candidateId).query(JdbcBookingRepository::change).list();
    }

    private static BookingChange change(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new BookingChange(rs.getLong("booking_id"), rs.getObject("from_start", OffsetDateTime.class).toInstant(),
                rs.getObject("to_start", OffsetDateTime.class).toInstant(),
                rs.getObject("changed_at", OffsetDateTime.class).toInstant());
    }

    private static OffsetDateTime utc(Instant at) {
        return OffsetDateTime.ofInstant(at, ZoneOffset.UTC);
    }

    @Override
    public int closeForMove(long candidateId) {
        // Same rule as Booking.closesOnMove, on the database clock.
        return jdbc.sql("""
                UPDATE interview_booking SET status = 'CLOSED', closed_at = now()
                WHERE candidate_id = :id AND (status = 'OPEN' OR (status = 'BOOKED' AND slot_start > now()))
                """).param("id", candidateId).update();
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private Booking map(ResultSet rs, int row) throws SQLException {
        Instant start = instant(rs, "slot_start");
        return new Booking(
                rs.getLong("id"),
                rs.getLong("candidate_id"),
                Stage.valueOf(rs.getString("for_stage")),
                rs.getLong("interviewer_id"),
                rs.getString("token"),
                Booking.Status.valueOf(rs.getString("status")),
                instant(rs, "expires_at"),
                start == null ? null : new Slot(start, instant(rs, "slot_end")),
                instant(rs, "booked_at"),
                instant(rs, "closed_at"),
                instant(rs, "created_at"));
    }
}
