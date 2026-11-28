package cloud.cholewa.energy.api;

import cloud.cholewa.energy.api.model.SheddingPlugsReply;
import cloud.cholewa.energy.shedding.plug.SheddingPlugService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

//The load shedding and its plugs under /home/energy/shedding (HAS-524) - a read only; the switch is
//PUT /automation/shedding
@RestController
@RequiredArgsConstructor
public class SheddingController {

    private final SheddingPlugService sheddingPlugService;

    @GetMapping("shedding")
    Mono<SheddingPlugsReply> shedding() {
        return sheddingPlugService.shedding();
    }
}
