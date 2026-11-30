package cloud.cholewa.energy.api.model;

import java.time.LocalDateTime;

//The oven in GET /home/energy/shedding (HAS-563): working, idle or unknown as last read from the Electrolux cloud during
//the load shedding, and when
public record OvenReply(String state, LocalDateTime checkedAt) {
}
