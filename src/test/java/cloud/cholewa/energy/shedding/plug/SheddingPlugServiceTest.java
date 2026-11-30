package cloud.cholewa.energy.shedding.plug;

import cloud.cholewa.energy.api.model.OvenReply;
import cloud.cholewa.energy.api.model.SheddingPlugReply;
import cloud.cholewa.energy.api.model.SheddingPlugsReply;
import cloud.cholewa.energy.api.model.SheddingReply;
import cloud.cholewa.energy.shedding.LoadSheddingWatch;
import cloud.cholewa.energy.shedding.Shedding;
import cloud.cholewa.energy.shedding.oven.OvenReading;
import cloud.cholewa.energy.shedding.oven.OvenWatch;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

//the answer of GET /shedding (HAS-524): the load shedding, every plug and the oven (HAS-563) as the watches hold them
class SheddingPlugServiceTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 11, 28, 12, 0);
    private static final SheddingPlug WASHER = new SheddingPlug("WASHING MACHINE", "washer", 1,
        SheddingPlug.Rule.WHEN_IDLE, 5.0, Duration.ofMinutes(15));

    private final LoadSheddingWatch loadSheddingWatch = mock(LoadSheddingWatch.class);
    private final SheddingPlugWatch plugWatch = mock(SheddingPlugWatch.class);
    private final OvenWatch ovenWatch = mock(OvenWatch.class);
    private final SheddingPlugService service = new SheddingPlugService(loadSheddingWatch, plugWatch, ovenWatch);

    @Test
    void should_answer_what_the_watches_hold() {
        when(loadSheddingWatch.current()).thenReturn(Optional.of(new Shedding(true, AT, AT.plusMinutes(10))));
        when(plugWatch.plugs()).thenReturn(Optional.of(List.of(new SheddingPlugWatch.PlugView(WASHER,
            new PlugHeld(PlugState.WAITING, AT, AT.plusMinutes(1), true, 1.5, AT.plusMinutes(2), null)))));
        when(ovenWatch.current()).thenReturn(Optional.of(new OvenReading(OvenReading.State.UNKNOWN, AT.plusMinutes(3))));

        service.shedding().as(StepVerifier::create)
            .expectNext(new SheddingPlugsReply(new SheddingReply(true, AT, AT.plusMinutes(10)), List.of(
                new SheddingPlugReply("WASHING MACHINE", "when idle", "waiting", AT, true, 1.5, AT.plusMinutes(2),
                    AT.plusMinutes(1))), new OvenReply("unknown", AT.plusMinutes(3))))
            .verifyComplete();
    }

    @Test
    void should_leave_out_what_was_not_read_yet() {
        when(loadSheddingWatch.current()).thenReturn(Optional.empty());
        when(plugWatch.plugs()).thenReturn(Optional.empty());
        when(ovenWatch.current()).thenReturn(Optional.empty());

        service.shedding().as(StepVerifier::create)
            .expectNext(new SheddingPlugsReply(null, null, null))
            .verifyComplete();
    }
}
