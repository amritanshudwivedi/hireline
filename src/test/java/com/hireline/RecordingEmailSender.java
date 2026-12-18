package com.hireline;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import com.hireline.core.email.OutgoingEmail;
import com.hireline.core.port.EmailSender;

/** Tests never send email: this records it instead, and can be told to fail. */
public class RecordingEmailSender implements EmailSender {

    private final List<OutgoingEmail> sent = new CopyOnWriteArrayList<>();
    private final AtomicInteger failuresLeft = new AtomicInteger();

    @Override
    public void send(OutgoingEmail email) {
        if (failuresLeft.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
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

    public void failNext(int times) {
        failuresLeft.set(times);
    }
}
