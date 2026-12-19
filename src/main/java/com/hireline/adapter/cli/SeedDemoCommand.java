package com.hireline.adapter.cli;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import com.hireline.app.demo.SeedDemo;

/**
 * {@code --seed-demo}: empties the database and loads the demo, then the app runs as usual and the log shows a
 * short demo guide. Only with the demo profile: anywhere else it refuses before touching anything, and the
 * failed startup stops the app with a non-zero exit code. (The use case and its database adapter do not even
 * exist outside the demo profile.)
 */
@Component
class SeedDemoCommand implements ApplicationRunner {

    static final String OPTION = "seed-demo";

    private static final Logger log = LoggerFactory.getLogger(SeedDemoCommand.class);

    private final Environment environment;
    private final ObjectProvider<SeedDemo> seedDemo;

    SeedDemoCommand(Environment environment, ObjectProvider<SeedDemo> seedDemo) {
        this.environment = environment;
        this.seedDemo = seedDemo;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!args.containsOption(OPTION)) {
            return;
        }
        if (!environment.acceptsProfiles(Profiles.of("demo"))) {
            throw new IllegalStateException("Refused: --" + OPTION + " empties the database, so it runs only with the"
                    + " demo profile (SPRING_PROFILES_ACTIVE=demo). Nothing was changed.");
        }
        SeedDemo.Guide guide = seedDemo.getObject().reset();
        log.info("Demo reset done. Demo guide:\n  - {}", String.join("\n  - ", guide.lines()));
    }
}
