package cloud.cholewa.energy.api.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.LocalDateTime;

//A plug of GET /home/energy/shedding (HAS-524): its name and rule ("at once" / "when idle"), the state the load shedding
//holds it in (none, off before, waiting, cutting, cut, by hand) and since when; reachable - the last call answered, null
//before the first one, always written; power (W) and readAt - the last reading, left out without one; idleSince - since
//when a waiting plug draws below its threshold, left out otherwise
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SheddingPlugReply(
    String name,
    String rule,
    String state,
    LocalDateTime since,
    @JsonInclude(JsonInclude.Include.ALWAYS) Boolean reachable,
    Double power,
    LocalDateTime readAt,
    LocalDateTime idleSince
) {
}
