package com.hireline.app.interviewer;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.hireline.core.interviewer.InterviewerSuggestion;
import com.hireline.core.port.BookingRepository;
import com.hireline.core.port.InterviewerRepository;
import com.hireline.core.profile.Round;

/** The active interviewers for a round, best first, by role fit, skills and how busy their coming week is (code). */
@Service
public class SuggestInterviewer {

    static final Duration WINDOW = Duration.ofDays(7);

    private final InterviewerRepository interviewers;
    private final BookingRepository bookings;

    public SuggestInterviewer(InterviewerRepository interviewers, BookingRepository bookings) {
        this.interviewers = interviewers;
        this.bookings = bookings;
    }

    public List<InterviewerSuggestion.Ranked> rank(Round round) {
        return InterviewerSuggestion.rank(round, interviewers.findActive(), upcoming());
    }

    /** Per interviewer: booked interviews in the next 7 days. */
    public Map<Long, Integer> upcoming() {
        Instant now = Instant.now();
        return bookings.bookedCounts(now, now.plus(WINDOW));
    }
}
