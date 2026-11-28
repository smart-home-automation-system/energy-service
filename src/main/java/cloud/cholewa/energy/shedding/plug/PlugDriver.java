package cloud.cholewa.energy.shedding.plug;

import cloud.cholewa.shelly.http.ShellyGen1Client;
import cloud.cholewa.shelly.http.ShellyRpcClient;
import cloud.cholewa.shelly.model.Gen1Meter;
import cloud.cholewa.shelly.model.SwitchStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

//Reads and switches a plug of the load shedding (HAS-524) through shelly-client - output 0 of every plug: a Gen1 by its
//relay 0, its draw by meter 0 (only for a when-idle plug, and only while the meter says its reading is valid); a
//Gen2+ by Switch.GetStatus and Switch.Set of switch 0. Nothing is retried here: a call that fails is the caller's
//failure. Switching off only the output keeps a plug that is a BTHome / BLE gateway (THERMOMIX) working as one
@Component
@RequiredArgsConstructor
public class PlugDriver {

    private static final int OUTPUT = 0;

    private final ShellyGen1Client gen1Client;
    private final ShellyRpcClient rpcClient;

    public Mono<PlugReading> read(final SheddingPlug plug) {
        return plug.gen1() ? readGen1(plug) : readGen2(plug);
    }

    public Mono<Void> set(final SheddingPlug plug, final boolean on) {
        return plug.gen1()
            ? gen1Client.relay(plug.address(), OUTPUT, on).then()
            : rpcClient.switchSet(plug.address(), OUTPUT, on);
    }

    private Mono<PlugReading> readGen1(final SheddingPlug plug) {
        return gen1Client.relayStatus(plug.address(), OUTPUT)
            .flatMap(relay -> plug.rule() == SheddingPlug.Rule.WHEN_IDLE
                ? gen1Client.meter(plug.address(), OUTPUT)
                    .map(meter -> new PlugReading(relay.getIson(), validPower(meter)))
                : Mono.just(new PlugReading(relay.getIson(), null)));
    }

    private Mono<PlugReading> readGen2(final SheddingPlug plug) {
        return rpcClient.switchStatus(plug.address(), OUTPUT)
            .map(PlugDriver::reading);
    }

    private static PlugReading reading(final SwitchStatus status) {
        return new PlugReading(status.getOutput(), status.getApower());
    }

    private static Double validPower(final Gen1Meter meter) {
        return Boolean.TRUE.equals(meter.getIsValid()) ? meter.getPower() : null;
    }
}
