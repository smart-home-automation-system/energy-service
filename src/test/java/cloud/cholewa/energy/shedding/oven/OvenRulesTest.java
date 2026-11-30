package cloud.cholewa.energy.shedding.oven;

import cloud.cholewa.energy.shedding.oven.OvenReading.State;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

//the state of the oven from its answer (HAS-563): the states of the real oven read in HAS-528 - RUNNING, PAUSED and
//DELAYED_START working, the rest idle; not connected or no state unknown, never idle
class OvenRulesTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static JsonNode answer(final String body) {
        return JSON.readTree(body);
    }

    @ParameterizedTest
    @CsvSource({
        "RUNNING, WORKING", "PAUSED, WORKING", "DELAYED_START, WORKING",
        "OFF, IDLE", "IDLE, IDLE", "READY_TO_START, IDLE", "END_OF_CYCLE, IDLE", "ALARM, IDLE"})
    void should_read_the_state_of_a_connected_oven(final String applianceState, final State expected) {
        assertThat(OvenRules.state(answer(ElectroluxClientTest.STATE.formatted(applianceState)))).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        """
            {"connectionState":"disconnected","properties":{"reported":{"applianceState":"OFF"}}}""",
        """
            {"connectionState":"connected","properties":{"reported":{"doorState":"CLOSED"}}}""",
        """
            {"connectionState":"connected","properties":{"reported":{"applianceState":null}}}""",
        """
            {"properties":{"reported":{"applianceState":"RUNNING"}}}""",
        "{}"})
    void should_take_what_is_missing_as_unknown(final String body) {
        assertThat(OvenRules.state(answer(body))).isEqualTo(State.UNKNOWN);
    }
}
