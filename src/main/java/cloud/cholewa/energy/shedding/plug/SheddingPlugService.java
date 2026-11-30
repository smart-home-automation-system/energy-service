package cloud.cholewa.energy.shedding.plug;

import cloud.cholewa.energy.api.model.OvenReply;
import cloud.cholewa.energy.api.model.SheddingPlugReply;
import cloud.cholewa.energy.api.model.SheddingPlugsReply;
import cloud.cholewa.energy.api.model.SheddingReply;
import cloud.cholewa.energy.shedding.LoadSheddingWatch;
import cloud.cholewa.energy.shedding.oven.OvenWatch;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

//The answer of GET /shedding (HAS-524) - what the watches hold in memory, no call to a plug or to the cloud of the oven
//(HAS-563)
@Service
@RequiredArgsConstructor
public class SheddingPlugService {

    private final LoadSheddingWatch loadSheddingWatch;
    private final SheddingPlugWatch plugWatch;
    private final OvenWatch ovenWatch;

    public Mono<SheddingPlugsReply> shedding() {
        return Mono.fromSupplier(() -> new SheddingPlugsReply(
            loadSheddingWatch.current()
                .map(shedding -> new SheddingReply(shedding.active(), shedding.since(), shedding.endsAt()))
                .orElse(null),
            plugWatch.plugs()
                .map(plugs -> plugs.stream().map(SheddingPlugService::reply).toList())
                .orElse(null),
            ovenWatch.current()
                .map(reading -> new OvenReply(reading.state().wire(), reading.checkedAt()))
                .orElse(null)));
    }

    private static SheddingPlugReply reply(final SheddingPlugWatch.PlugView view) {
        final PlugHeld held = view.held();
        return new SheddingPlugReply(view.plug().name(), view.plug().rule().wire(), held.state().wire(), held.since(),
            held.reachable(), held.power(), held.readAt(), held.idleSince());
    }
}
