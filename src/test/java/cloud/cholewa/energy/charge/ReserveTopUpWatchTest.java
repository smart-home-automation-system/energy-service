package cloud.cholewa.energy.charge;

import cloud.cholewa.energy.api.model.GridStateReply;
import cloud.cholewa.energy.api.model.ReserveRequest;
import cloud.cholewa.energy.database.BatteryChargeRunEntity;
import cloud.cholewa.energy.database.SourceAlertEntity;
import cloud.cholewa.energy.database.SourceAlertRepository;
import cloud.cholewa.energy.frequency.FrequencyState;
import cloud.cholewa.energy.outage.GridOutageService;
import cloud.cholewa.energy.solaxcloud.SolaxCloudException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import tools.jackson.databind.JsonNode;

import java.time.Duration;

import static cloud.cholewa.energy.charge.ChargeSamples.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

//the top-up of the battery to its reserve (HAS-586) on its collaborators - the reserve of the service, the battery, the
//charges in a table in memory, the grid and its frequency, the stubbed SolaX cloud - with the clock moved on
class ReserveTopUpWatchTest {

    private final ChargeFixture fixture = new ChargeFixture();
    private final SourceAlertRepository alerts = mock(SourceAlertRepository.class);
    private final GridOutageService grid = mock(GridOutageService.class);
    private final FrequencyState frequency = mock(FrequencyState.class);
    private final ReserveTopUpWatch watch = new ReserveTopUpWatch(fixture.reserve, fixture.service, fixture.repository,
        alerts, fixture.batteryService, grid, frequency, ChargeSamples.SOC, ChargeSamples.TOP_UP, fixture.clock);

    @BeforeEach
    void setUp() {
        fixture.reserveRow.set(ChargeSamples.reserveHeld());
        when(alerts.findByClosedAtIsNullAndSourceAndKind("solax", "reserve")).thenReturn(Flux.empty());
        when(grid.grid()).thenReturn(new GridStateReply(GridStateReply.PRESENT, NOW.minusDays(1)));
        when(frequency.off()).thenReturn(false);
    }

    //a pass a minute with the battery idle at soc
    private void minutesOf(final int count, final double soc) {
        fixture.battery(soc, 0.0, false);
        for (int minute = 0; minute < count; minute++) {
            watch.checkOnce().as(StepVerifier::create).verifyComplete();
            fixture.clock.moveBy(Duration.ofMinutes(1));
        }
    }

    private static boolean topUpTo(final JsonNode body, final int level) {
        return body.path("minSoc").asInt() == level && body.path("chargeUpperSoc").asInt() == level
            && body.path("chargeFromGridEnable").asInt() == 1;
    }

    //below 75 % for ten minutes at a reserve of 80 %: one charge of the source reserve to 80 %, on the floor of 80 %
    @Test
    void should_top_the_battery_up_to_the_reserve_after_ten_minutes_below_it() {
        minutesOf(10, 74.0);
        verify(fixture.client, never()).setSelfUse(any());

        minutesOf(1, 74.0);

        verify(fixture.client, times(1)).setSelfUse(argThat((JsonNode body) -> topUpTo(body, 80)));
        final BatteryChargeRunEntity run = fixture.only();
        assertThat(run.source()).isEqualTo("reserve");
        assertThat(run.targetSoc()).isEqualTo(80);
        assertThat(run.socAtStart()).isEqualTo(74.0);
        assertThat(run.requestId()).isEqualTo("r-1");
        assertThat(fixture.flag.raised()).isTrue();
    }

    //the run open: the watch of the charges follows it, nothing more starts
    @Test
    void should_start_one_top_up_while_it_runs() {
        minutesOf(60, 70.0);

        verify(fixture.client, times(1)).setSelfUse(any());
        assertThat(fixture.table).hasSize(1);
    }

    //a battery held at the level less the tolerance, or back above it before the ten minutes, is no top-up
    @Test
    void should_count_anew_once_the_battery_is_back() {
        minutesOf(9, 74.0);
        minutesOf(1, 75.0);
        minutesOf(9, 74.0);
        minutesOf(60, 76.0);

        verify(fixture.client, never()).setSelfUse(any());
    }

    //an outage of the grid, a grid not known, a generator of Tauron, another charge, a write of the reserve not sent or
    //taken, the floor of the inverter told, no reserve
    @Test
    void should_not_top_up_without_the_grid_or_while_anything_else_holds_the_battery() {
        when(grid.grid()).thenReturn(new GridStateReply(GridStateReply.LOST, NOW));
        minutesOf(20, 60.0);
        when(grid.grid()).thenReturn(GridStateReply.notKnown());
        minutesOf(20, 60.0);
        when(grid.grid()).thenReturn(new GridStateReply(GridStateReply.PRESENT, NOW));
        when(frequency.off()).thenReturn(true);
        minutesOf(20, 60.0);
        when(frequency.off()).thenReturn(false);
        fixture.reserveRow.set(ChargeSamples.reserveHeld().withWriteOutcome("pending"));
        minutesOf(20, 60.0);
        fixture.reserveRow.set(ChargeSamples.reserveHeld().withWriteOutcome("failed"));
        minutesOf(20, 60.0);
        fixture.reserveRow.set(ChargeSamples.reserveHeld().withEnabled(false));
        minutesOf(20, 60.0);
        fixture.reserveRow.set(ChargeSamples.reserveHeld());
        when(alerts.findByClosedAtIsNullAndSourceAndKind("solax", "reserve")).thenReturn(Flux.just(
            new SourceAlertEntity(3L, "solax", "reserve", NOW, NOW, null, null)));
        minutesOf(20, 60.0);
        when(alerts.findByClosedAtIsNullAndSourceAndKind("solax", "reserve")).thenReturn(Flux.empty());
        fixture.table.put(1L, ChargeSamples.charging());
        minutesOf(20, 60.0);

        verify(fixture.client, never()).setSelfUse(any());
    }

    //a battery not known or stale says nothing
    @Test
    void should_not_top_up_a_battery_that_is_not_known() {
        fixture.battery(60.0, 0.0, true);
        for (int minute = 0; minute < 20; minute++) {
            watch.checkOnce().as(StepVerifier::create).verifyComplete();
            fixture.clock.moveBy(Duration.ofMinutes(1));
        }

        verify(fixture.client, never()).setSelfUse(any());
    }

    //a command the cloud refused: the run failed, told once on Discord, tried again after half an hour - never a loop
    @Test
    void should_try_a_refused_top_up_again_after_half_an_hour() {
        when(fixture.client.setSelfUse(any()))
            .thenReturn(Mono.error(new SolaxCloudException("The SolaX cloud answered code 10500")));

        minutesOf(40, 70.0);

        verify(fixture.client, times(1)).setSelfUse(any());
        verify(fixture.publisher, times(1)).publishInfo(contains(
            "Battery top-up to the reserve of 80 % not started at 70 %: The SolaX cloud refused the command - tried again "
                + "at 14:45."));
        assertThat(fixture.only().endedBy()).isEqualTo("failed");

        minutesOf(1, 70.0);

        verify(fixture.client, times(2)).setSelfUse(any());
    }

    //a write within the minute of the last one waits for the next pass, not for half an hour
    @Test
    void should_try_a_start_refused_for_a_moment_with_the_next_pass() {
        when(fixture.client.setBackUp(any())).thenReturn(Mono.just("r-0"));
        minutesOf(10, 70.0);
        fixture.reserve.replace(new ReserveRequest(true, 80, null))
            .as(StepVerifier::create).expectNextCount(1).verifyComplete();

        minutesOf(1, 70.0);
        verify(fixture.client, never()).setSelfUse(any());

        minutesOf(1, 70.0);
        verify(fixture.client, times(1)).setSelfUse(any());
        verify(fixture.publisher, never()).publishInfo(anyString());
    }
}
