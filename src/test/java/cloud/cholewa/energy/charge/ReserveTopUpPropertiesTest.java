package cloud.cholewa.energy.charge;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.StandardEnvironment;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

//application.yaml as the home profile reads it (HAS-586): a battery below its reserve for ten minutes is topped up, a
//top-up that failed waits half an hour; a bare duration in minutes and the bounds that refuse the start
class ReserveTopUpPropertiesTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
        .withInitializer(context -> context.getEnvironment().getPropertySources()
            .remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME))
        .withInitializer(new ConfigDataApplicationContextInitializer())
        .withUserConfiguration(Properties.class);

    @Test
    void should_top_up_after_ten_minutes_and_wait_half_an_hour_after_a_failure() {
        contextRunner
            .withPropertyValues("spring.profiles.active=home")
            .run(context -> assertThat(context.getBean(ReserveTopUpProperties.class))
                .isEqualTo(new ReserveTopUpProperties(Duration.ofMinutes(10), Duration.ofMinutes(30))));
    }

    @Test
    void should_read_a_bare_duration_as_minutes() {
        contextRunner
            .withPropertyValues("spring.profiles.active=home", "energy.charge.top-up.after=15",
                "energy.charge.top-up.retry-after=60")
            .run(context -> assertThat(context.getBean(ReserveTopUpProperties.class))
                .isEqualTo(new ReserveTopUpProperties(Duration.ofMinutes(15), Duration.ofHours(1))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"energy.charge.top-up.after=PT30S", "energy.charge.top-up.after=PT3H",
        "energy.charge.top-up.after=", "energy.charge.top-up.retry-after=4", "energy.charge.top-up.retry-after=PT7H",
        "energy.charge.top-up.retry-after="})
    void should_not_start_with_a_value_out_of_its_range(final String value) {
        contextRunner
            .withPropertyValues("spring.profiles.active=home", value)
            .run(context -> assertThat(context).hasFailed());
    }

    @Configuration
    @EnableConfigurationProperties(ReserveTopUpProperties.class)
    static class Properties {
    }
}
