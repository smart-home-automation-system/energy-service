package cloud.cholewa.energy.shedding.plug;

import cloud.cholewa.shelly.http.ShellyGen1Client;
import cloud.cholewa.shelly.http.ShellyRpcClient;
import cloud.cholewa.shelly.model.Gen1Meter;
import cloud.cholewa.shelly.model.Relay;
import cloud.cholewa.shelly.model.SwitchStatus;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

//the driver of the plugs (HAS-524): output 0 of a Gen1 by /relay/0 and its draw by /meter/0 only for a when-idle plug and
//only while valid; a Gen2+ by switch 0 of the RPC
class PlugDriverTest {

    private static final SheddingPlug GEN1_AT_ONCE = new SheddingPlug("SANCTUM HEATER", "heater", 1,
        SheddingPlug.Rule.AT_ONCE, null, null);
    private static final SheddingPlug GEN1_WHEN_IDLE = new SheddingPlug("DISHWASHER", "dishwasher", 1,
        SheddingPlug.Rule.WHEN_IDLE, 5.0, Duration.ofMinutes(10));
    private static final SheddingPlug GEN3 = new SheddingPlug("COFFEE", "coffee", 3, SheddingPlug.Rule.WHEN_IDLE, 5.0,
        Duration.ofMinutes(5));

    private final ShellyGen1Client gen1 = mock(ShellyGen1Client.class);
    private final ShellyRpcClient rpc = mock(ShellyRpcClient.class);
    private final PlugDriver driver = new PlugDriver(gen1, rpc);

    @Test
    void should_read_a_gen1_at_once_plug_by_its_relay_alone() {
        when(gen1.relayStatus("heater", 0)).thenReturn(Mono.just(new Relay().ison(true)));

        driver.read(GEN1_AT_ONCE).as(StepVerifier::create)
            .expectNext(new PlugReading(true, null))
            .verifyComplete();

        verify(gen1, never()).meter(anyString(), anyInt());
    }

    @Test
    void should_read_the_draw_of_a_gen1_when_idle_plug_only_while_valid() {
        when(gen1.relayStatus("dishwasher", 0)).thenReturn(Mono.just(new Relay().ison(true)));
        when(gen1.meter("dishwasher", 0)).thenReturn(Mono.just(new Gen1Meter().power(3.5).isValid(true)));

        driver.read(GEN1_WHEN_IDLE).as(StepVerifier::create)
            .expectNext(new PlugReading(true, 3.5))
            .verifyComplete();

        when(gen1.meter("dishwasher", 0)).thenReturn(Mono.just(new Gen1Meter().power(0.0).isValid(false)));

        driver.read(GEN1_WHEN_IDLE).as(StepVerifier::create)
            .expectNext(new PlugReading(true, null))
            .verifyComplete();
    }

    @Test
    void should_read_a_gen2_plug_by_its_switch() {
        when(rpc.switchStatus("coffee", 0)).thenReturn(Mono.just(new SwitchStatus().output(false).apower(0.0)));

        driver.read(GEN3).as(StepVerifier::create)
            .expectNext(new PlugReading(false, 0.0))
            .verifyComplete();
    }

    @Test
    void should_switch_output_zero_of_either_generation() {
        when(gen1.relay("heater", 0, false)).thenReturn(Mono.just(new Relay().ison(false)));
        when(rpc.switchSet("coffee", 0, true)).thenReturn(Mono.empty());

        driver.set(GEN1_AT_ONCE, false).as(StepVerifier::create).verifyComplete();
        driver.set(GEN3, true).as(StepVerifier::create).verifyComplete();

        verify(gen1).relay("heater", 0, false);
        verify(rpc).switchSet("coffee", 0, true);
    }
}
