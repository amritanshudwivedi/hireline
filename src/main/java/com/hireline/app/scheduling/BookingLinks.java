package com.hireline.app.scheduling;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;

import com.hireline.app.interview.InterviewSettings;
import com.hireline.core.candidate.Stage;
import com.hireline.core.interviewer.Interviewer;
import com.hireline.core.port.BookingRepository;
import com.hireline.core.port.InterviewerRepository;
import com.hireline.core.scheduling.Booking;
import com.hireline.core.scheduling.BookingChange;
import com.hireline.core.scheduling.Slot;

/**
 * Booking links for human rounds (step 8). A move into a human round with an interviewer makes one, with the
 * interview invite's rules: 128 random bits, valid for hireline.interview.link-valid-for. Every move first
 * closes the candidate's open link and frees a booked slot still ahead ({@link Booking#closesOnMove}).
 * Also what the candidate page shows about bookings.
 */
@Service
@EnableConfigurationProperties(SchedulingSettings.class)
public class BookingLinks {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final BookingRepository bookings;
    private final InterviewerRepository interviewers;
    private final InterviewSettings interviewSettings;
    private final SchedulingSettings settings;
    private final String publicBaseUrl;

    public BookingLinks(BookingRepository bookings, InterviewerRepository interviewers,
                        InterviewSettings interviewSettings, SchedulingSettings settings,
                        @Value("${hireline.public-base-url}") String publicBaseUrl) {
        this.bookings = bookings;
        this.interviewers = interviewers;
        this.interviewSettings = interviewSettings;
        this.settings = settings;
        this.publicBaseUrl = publicBaseUrl.replaceAll("/+$", "");
    }

    /**
     * Call inside the move's transaction, after the move.
     *
     * @param interviewer who runs the human round moved into; null for any other move
     * @return the new link, or null when the move was not into a human round
     */
    public Booking afterMove(long candidateId, Stage to, Interviewer interviewer) {
        bookings.closeForMove(candidateId);
        if (interviewer == null) {
            return null;
        }
        return bookings.createLink(candidateId, to, interviewer.id(), newToken(), interviewSettings.linkValidFor());
    }

    public String link(Booking booking) {
        return publicBaseUrl + "/book/" + booking.token();
    }

    /** One booking link as the candidate page shows it, newest first. */
    /** @param when the booked time, @param expires until when the link can be used; both in IST */
    public record Line(Booking booking, Booking.State state, String round, String interviewer, String when,
                       String expires, String link) {
    }

    public List<Line> forCandidate(long candidateId) {
        Instant now = Instant.now();
        return bookings.findByCandidate(candidateId).stream().map(b -> new Line(b, b.state(now),
                "Round " + b.forStage().roundNumber(), interviewerName(b),
                b.slot() == null ? null : b.slot().label(settings.zone()),
                Slot.label(b.expiresAt(), settings.zone()), link(b))).toList();
    }

    /** A line for the candidate's history: bookings are not stage moves, so they are not in stage_event. */
    public record HistoryEntry(Instant at, String text) {
    }

    /**
     * "Booked …" for each booking, "Candidate moved …" for each change of time, and "… released" for a slot a
     * move freed. Oldest first.
     */
    public List<HistoryEntry> history(long candidateId) {
        List<HistoryEntry> entries = new ArrayList<>();
        List<BookingChange> changes = bookings.changesForCandidate(candidateId);
        for (Line line : forCandidate(candidateId)) {
            Booking b = line.booking();
            if (b.bookedAt() == null) {
                continue;
            }
            List<BookingChange> mine = changes.stream().filter(c -> c.bookingId() == b.id()).toList();
            String first = mine.isEmpty() ? line.when() : Slot.label(mine.getFirst().fromStart(), settings.zone());
            entries.add(new HistoryEntry(b.bookedAt(), "Candidate booked " + line.round() + " with " + line.interviewer()
                    + " on " + first));
            for (BookingChange c : mine) {
                entries.add(new HistoryEntry(c.changedAt(), "Candidate moved " + line.round() + " with "
                        + line.interviewer() + " from " + Slot.label(c.fromStart(), settings.zone()) + " to "
                        + Slot.label(c.toStart(), settings.zone())));
            }
            String what = line.round() + " with " + line.interviewer() + " on " + line.when();
            if (line.state() == Booking.State.RELEASED) {
                entries.add(new HistoryEntry(b.closedAt(), "Booking released (the candidate moved on): " + what));
            }
        }
        entries.sort(Comparator.comparing(HistoryEntry::at));
        return entries;
    }

    private String interviewerName(Booking booking) {
        return interviewers.find(booking.interviewerId()).map(Interviewer::name).orElse("an interviewer");
    }

    private static String newToken() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
