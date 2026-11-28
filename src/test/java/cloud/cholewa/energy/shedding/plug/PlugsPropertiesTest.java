package cloud.cholewa.energy.shedding.plug;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.StandardEnvironment;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

//application.yaml as the home profile reads it (HAS-524): the nine plugs of the owner of 2026-11-28 with their rules, the
//addresses from the manifest; a when-idle plug without its idle settings, an at-once one with them, a name twice and a
//time out of bounds refuse the start
@ExtendWith(OutputCaptureExtension.class)
class PlugsPropertiesTest {

    private static final String[] ADDRESSES = {
        "plug-kettle-address=k", "plug-iron-address=i", "plug-sauna-preheat-address=s", "plug-sanctum-heater-address=h",
        "plug-coffee-address=c", "plug-thermomix-address=t", "plug-washing-machine-address=w",
        "plug-dryer-machine-address=d", "plug-dishwasher-address=x"};

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
        .withInitializer(context -> context.getEnvironment().getPropertySources()
            .remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME))
        .withInitializer(new ConfigDataApplicationContextInitializer())
        .withUserConfiguration(Properties.class)
        .withPropertyValues("spring.profiles.active=home")
        .withPropertyValues(ADDRESSES);

    @Test
    void should_hold_the_plugs_of_the_owner() {
        contextRunner.run(context -> {
            final PlugsProperties properties = context.getBean(PlugsProperties.class);
            assertThat(properties.commandAgainAfter()).isEqualTo(Duration.ofMinutes(1));
            assertThat(properties.plugs())
                .extracting(SheddingPlug::name, SheddingPlug::address, SheddingPlug::generation, SheddingPlug::rule,
                    SheddingPlug::idleBelowWatts, SheddingPlug::idleFor)
                .containsExactly(
                    tuple("KETTLE", "k", 2, SheddingPlug.Rule.AT_ONCE, null, null),
                    tuple("IRON", "i", 3, SheddingPlug.Rule.AT_ONCE, null, null),
                    tuple("SAUNA PREHEAT", "s", 2, SheddingPlug.Rule.AT_ONCE, null, null),
                    tuple("SANCTUM HEATER", "h", 1, SheddingPlug.Rule.AT_ONCE, null, null),
                    tuple("COFFEE", "c", 3, SheddingPlug.Rule.WHEN_IDLE, 5.0, Duration.ofMinutes(5)),
                    tuple("THERMOMIX", "t", 3, SheddingPlug.Rule.WHEN_IDLE, 5.0, Duration.ofMinutes(10)),
                    tuple("WASHING MACHINE", "w", 1, SheddingPlug.Rule.WHEN_IDLE, 5.0, Duration.ofMinutes(15)),
                    tuple("DRYER MACHINE", "d", 1, SheddingPlug.Rule.WHEN_IDLE, 5.0, Duration.ofMinutes(5)),
                    tuple("DISHWASHER", "x", 1, SheddingPlug.Rule.WHEN_IDLE, 5.0, Duration.ofMinutes(10)));
        });
    }

    //Spring Boot 4.1 and above (Hibernate Validator 9): @Valid on a list itself is deprecated and warned about at every
    //start (HV000271, seen on the pod of 0.26.0) - it stands on the type of the elements
    @Test
    void should_validate_the_plugs_without_a_warning_of_the_validator(final CapturedOutput output) {
        contextRunner.run(context -> assertThat(context).hasNotFailed());

        assertThat(output).doesNotContain("HV000271");
    }

    //a bare time of the command is seconds
    @Test
    void should_read_a_bare_time_of_the_command_as_seconds() {
        contextRunner
            .withPropertyValues("energy.shedding.command-again-after=90")
            .run(context -> assertThat(context.getBean(PlugsProperties.class).commandAgainAfter())
                .isEqualTo(Duration.ofSeconds(90)));
    }

    //the rules of a plug on a list of its own - a list given by another source replaces the one of the yaml whole
    private final ApplicationContextRunner listRunner = new ApplicationContextRunner()
        .withUserConfiguration(Properties.class)
        .withPropertyValues(
            "energy.shedding.command-again-after=PT1M",
            "energy.shedding.plugs[0].name=KETTLE", "energy.shedding.plugs[0].address=k",
            "energy.shedding.plugs[0].generation=2", "energy.shedding.plugs[0].rule=at-once",
            "energy.shedding.plugs[1].name=WASHING MACHINE", "energy.shedding.plugs[1].address=w",
            "energy.shedding.plugs[1].generation=1", "energy.shedding.plugs[1].rule=when-idle",
            "energy.shedding.plugs[1].idle-below-watts=5", "energy.shedding.plugs[1].idle-for=7");

    //a bare idle time is minutes
    @Test
    void should_read_a_bare_idle_time_as_minutes() {
        listRunner.run(context -> assertThat(context.getBean(PlugsProperties.class).plugs().get(1).idleFor())
            .isEqualTo(Duration.ofMinutes(7)));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "energy.shedding.plugs[1].idle-below-watts=",
        "energy.shedding.plugs[1].idle-for=",
        "energy.shedding.plugs[0].idle-below-watts=5",
        "energy.shedding.plugs[1].name=KETTLE",
        "energy.shedding.plugs[0].generation=0",
        "energy.shedding.plugs[0].address=",
        "energy.shedding.plugs[1].idle-for=PT61M",
        "energy.shedding.plugs[1].idle-below-watts=0.1",
        "energy.shedding.command-again-after=PT10S",
        "energy.shedding.plugs[3].name=GAP"})
    void should_not_start_with_a_plug_out_of_its_rules(final String value) {
        listRunner
            .withPropertyValues(value)
            .run(context -> assertThat(context).hasFailed());
    }

    @Configuration
    @EnableConfigurationProperties(PlugsProperties.class)
    static class Properties {
    }
}
