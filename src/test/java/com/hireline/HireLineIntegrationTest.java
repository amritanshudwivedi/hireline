package com.hireline;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * The whole app on a real Postgres. Every test using this shares one Spring context.
 * Never calls a real AI provider or mail server and never writes into the project's uploads folder,
 * whatever a local .env says.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "hireline.llm.provider=fake",
        "hireline.uploads-dir=target/test-uploads",
        // Tests run the sender themselves, never redirect to a real inbox, and never reach a mail server.
        "hireline.mail.send-every=1h",
        "hireline.interview.check-every=1h",
        "hireline.mail.redirect-to=",
        "spring.mail.host=localhost"})
@Import(PostgresTestConfig.class)
public @interface HireLineIntegrationTest {
}
