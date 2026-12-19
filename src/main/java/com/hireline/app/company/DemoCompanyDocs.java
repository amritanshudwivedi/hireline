package com.hireline.app.company;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * In the demo profile only: the made-up company documents when there are none. Outside the demo a company starts
 * with none, so made-up facts never reach its candidates; the AI then drafts and answers without company context.
 */
@Component
@Profile("demo")
class DemoCompanyDocs {

    private final CompanyContext company;

    DemoCompanyDocs(CompanyContext company) {
        this.company = company;
    }

    @EventListener(ApplicationReadyEvent.class)
    void onStartup() {
        company.loadSamplesIfEmpty();
    }
}
