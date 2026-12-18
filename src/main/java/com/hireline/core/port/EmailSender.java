package com.hireline.core.port;

import com.hireline.core.email.OutgoingEmail;

public interface EmailSender {

    /** Throws if the mail server does not accept the email. */
    void send(OutgoingEmail email);
}
