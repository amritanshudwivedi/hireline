package com.hireline.adapter.web;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import com.hireline.app.InvalidInputException;
import com.hireline.app.scheduling.BookInterview;
import com.hireline.app.scheduling.SchedulingSettings;
import com.hireline.core.scheduling.Booking;
import com.hireline.core.scheduling.Slot;
import com.hireline.core.scheduling.SlotTakenException;

/** The candidate's booking page (step 8). No login: the private link is the key. */
@Controller
class BookingController {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH);

    private final BookInterview bookInterview;
    private final SchedulingSettings settings;

    BookingController(BookInterview bookInterview, SchedulingSettings settings) {
        this.bookInterview = bookInterview;
        this.settings = settings;
    }

    @GetMapping("/book/{token}")
    String page(@PathVariable String token, Model model) {
        return render(token, false, List.of(), model);
    }

    @PostMapping("/book/{token}")
    String book(@PathVariable String token, @RequestParam(defaultValue = "") String slot, Model model) {
        try {
            bookInterview.book(token, Instant.parse(slot));
            return "redirect:/book/" + token;
        } catch (SlotTakenException e) {
            return render(token, true, List.of(), model);
        } catch (DateTimeParseException e) {
            return render(token, false, List.of("Pick a time first."), model);
        } catch (InvalidInputException e) {
            // Booked already (a double click, or back and submit again): show the booking, not an error.
            boolean booked = bookInterview.open(token)
                    .map(view -> view.booking().status() == Booking.Status.BOOKED).orElse(false);
            return booked ? "redirect:/book/" + token : render(token, false, e.problems(), model);
        }
    }

    /** The candidate moves their booked time (self-service). */
    @PostMapping("/book/{token}/change")
    String change(@PathVariable String token, @RequestParam(defaultValue = "") String slot, Model model) {
        try {
            bookInterview.reschedule(token, Instant.parse(slot));
            return "redirect:/book/" + token;
        } catch (SlotTakenException e) {
            return render(token, true, List.of(), model);
        } catch (DateTimeParseException e) {
            return render(token, false, List.of("Pick a new time first."), model);
        } catch (InvalidInputException e) {
            return render(token, false, e.problems(), model);
        }
    }

    /** One time a candidate can pick: the slot's start as sent back, and its time of day in IST. */
    record Option(String value, String time) {
    }

    private String render(String token, boolean taken, List<String> problems, Model model) {
        BookInterview.View view = bookInterview.open(token).orElse(null);
        model.addAttribute("view", view);
        model.addAttribute("taken", taken);
        model.addAttribute("problems", problems);
        model.addAttribute("days", view == null ? Map.of() : byDay(view.free()));
        model.addAttribute("booked", view == null || view.booking().slot() == null ? null
                : view.booking().slot().label(settings.zone()));
        return "booking/view";
    }

    private Map<String, List<Option>> byDay(List<Slot> free) {
        Map<String, List<Option>> days = new LinkedHashMap<>();
        for (Slot slot : free) {
            ZonedDateTime start = slot.start().atZone(settings.zone());
            days.computeIfAbsent(DAY.format(start), d -> new ArrayList<>())
                    .add(new Option(slot.start().toString(), TIME.format(start)));
        }
        return days;
    }
}
