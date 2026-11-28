package cloud.cholewa.energy.api.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

//GET /home/energy/shedding (HAS-524): the load shedding as GET /status answers it, and its plugs in the order of the
//manifest - each left out until it was read after a start, never answered as off
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SheddingPlugsReply(SheddingReply shedding, List<SheddingPlugReply> plugs) {
}
