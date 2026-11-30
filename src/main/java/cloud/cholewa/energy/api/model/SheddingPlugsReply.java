package cloud.cholewa.energy.api.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

//GET /home/energy/shedding (HAS-524): the load shedding as GET /status answers it, and its plugs in the order of the
//manifest - each left out until it was read after a start, never answered as off. oven (HAS-563) - the oven as last read
//from the Electrolux cloud, left out while it was not read since the start
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SheddingPlugsReply(SheddingReply shedding, List<SheddingPlugReply> plugs, OvenReply oven) {
}
