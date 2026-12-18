package com.hireline.core.port;

import com.hireline.core.email.OutgoingEmail;

public interface EmailSender {

    /**
     * Throws EmailServerUnavailableException when the server cannot take any email now,
     * EmailRejectedException when it refused this one for good, or another exception otherwise.
     */
    void send(OutgoingEmail email);
}
