package cloud.cholewa.energy.api;

import cloud.cholewa.energy.api.model.OvenReply;
import cloud.cholewa.energy.api.model.SheddingPlugReply;
import cloud.cholewa.energy.api.model.SheddingPlugsReply;
import cloud.cholewa.energy.api.model.SheddingReply;
import cloud.cholewa.energy.config.ExceptionHandlerConfig;
import cloud.cholewa.energy.shedding.plug.SheddingPlugService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webflux.test.autoconfigure.WebFluxTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.Mockito.when;

//GET /shedding (HAS-524, the oven HAS-563) - the contract of the dashboard and of the messages of HAS-525, so the body is
//written out whole
@WebFluxTest(SheddingController.class)
@Import(ExceptionHandlerConfig.class)
class SheddingControllerTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 11, 28, 12, 0);

    @Autowired
    private WebTestClient webTestClient;

    @MockitoBean
    private SheddingPlugService sheddingPlugService;

    @Test
    void should_answer_the_load_shedding_and_its_plugs() {
        when(sheddingPlugService.shedding()).thenReturn(Mono.just(new SheddingPlugsReply(
            new SheddingReply(true, AT, null),
            List.of(
                new SheddingPlugReply("KETTLE", "at once", "cut", AT, true, null, AT.plusSeconds(30), null),
                new SheddingPlugReply("WASHING MACHINE", "when idle", "waiting", AT, true, 2.5, AT.plusSeconds(30),
                    AT.plusSeconds(30)),
                new SheddingPlugReply("DISHWASHER", "when idle", "none", null, null, null, null, null)),
            new OvenReply("working", AT.plusSeconds(40)))));

        webTestClient.get().uri("/shedding")
            .exchange()
            .expectStatus().isOk()
            .expectBody().json("""
                {"shedding": {"active": true, "since": "2026-11-28T12:00:00"},
                 "plugs": [
                   {"name": "KETTLE", "rule": "at once", "state": "cut", "since": "2026-11-28T12:00:00",
                    "reachable": true, "readAt": "2026-11-28T12:00:30"},
                   {"name": "WASHING MACHINE", "rule": "when idle", "state": "waiting", "since": "2026-11-28T12:00:00",
                    "reachable": true, "power": 2.5, "readAt": "2026-11-28T12:00:30", "idleSince": "2026-11-28T12:00:30"},
                   {"name": "DISHWASHER", "rule": "when idle", "state": "none", "reachable": null}],
                 "oven": {"state": "working", "checkedAt": "2026-11-28T12:00:40"}}""",
                JsonCompareMode.STRICT);
    }

    //after a start, before the watches read: nothing answered as off
    @Test
    void should_leave_out_what_is_not_known_yet() {
        when(sheddingPlugService.shedding()).thenReturn(Mono.just(new SheddingPlugsReply(null, null, null)));

        webTestClient.get().uri("/shedding")
            .exchange()
            .expectStatus().isOk()
            .expectBody().json("{}", JsonCompareMode.STRICT);
    }
}
