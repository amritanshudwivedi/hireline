package com.hireline.adapter.cli;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.mock.env.MockEnvironment;

import com.hireline.app.demo.SeedDemo;

/** The reset empties the database, so it must refuse outside the demo profile, before touching anything. */
class SeedDemoCommandTest {

    /** No SeedDemo bean, as outside the demo profile: asking for it would fail with another error. */
    private final ObjectProvider<SeedDemo> none = new StaticListableBeanFactory().getBeanProvider(SeedDemo.class);

    @Test
    void refusesWithoutTheDemoProfile() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("dev");

        assertThatThrownBy(() -> new SeedDemoCommand(environment, none)
                .run(new DefaultApplicationArguments("--seed-demo")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Refused").hasMessageContaining("demo profile").hasMessageContaining("Nothing was changed");
    }

    @Test
    void doesNothingWithoutTheOption() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("demo");

        assertThatCode(() -> new SeedDemoCommand(environment, none).run(new DefaultApplicationArguments()))
                .doesNotThrowAnyException();
    }
}
