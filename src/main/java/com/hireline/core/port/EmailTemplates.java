package com.hireline.core.port;

import com.hireline.core.email.EmailKind;
import com.hireline.core.email.EmailTemplate;

public interface EmailTemplates {

    EmailTemplate load(EmailKind kind);
}
