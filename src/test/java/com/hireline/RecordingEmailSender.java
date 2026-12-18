package com.hireline;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import com.hireline.core.email.OutgoingEmail;
import com.hireline.core.port.EmailSender;

/** Tests never send email: this records it instead, and can be told to fail for one address. */
public class RecordingEmailSender implements EmailSender {

    private final List<OutgoingEmail> sent = new CopyOnWriteArrayList<>();
    private final Map<String, Integer> failuresLeft = new ConcurrentHashMap<>();

    @Override
    public void send(OutgoingEmail email) {
        // Tests share one outbox, so a failure is aimed at one address, not at whatever is sent next.
        if (failuresLeft.getOrDefault(email.to(), 0) > 0) {
            failuresLeft.merge(email.to(), -1, Integer::sum);
            throw new IllegalStateException("Mail server said no");
        }
        sent.add(email);
    }

    public List<OutgoingEmail> sentTo(String address) {
        return sent.stream().filter(email -> email.to().equals(address)).toList();
    }

    public List<OutgoingEmail> sentAbout(String intendedAddress) {
        return sent.stream().filter(email -> email.subject().contains(intendedAddress)
                || email.to().equals(intendedAddress)).toList();
    }

    public void failNext(String address, int times) {
        failuresLeft.put(address, times);
    }
}
