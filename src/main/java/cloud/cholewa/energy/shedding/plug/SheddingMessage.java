package cloud.cholewa.energy.shedding.plug;

import cloud.cholewa.energy.database.LoadSheddingMessageEntity;
import cloud.cholewa.home.model.HouseholdEvent;

import java.time.LocalDateTime;
import java.util.List;

//A message of the load shedding to the household (HAS-525): the event, the plugs it names and when it happened -
//worded in Polish by notification-service >= 0.16.0
public record SheddingMessage(HouseholdEvent event, List<String> devices, LocalDateTime occurredAt) {

    public SheddingMessage {
        devices = List.copyOf(devices);
    }

    //the wire name of load_shedding_message (V24, cut - V26)
    String wire() {
        return switch (event) {
            case LOAD_SHEDDING_STARTED -> LoadSheddingMessageEntity.STARTED;
            case LOAD_SHEDDING_DEVICE_RUNNING -> LoadSheddingMessageEntity.RUNNING;
            case LOAD_SHEDDING_DEVICE_CUT -> LoadSheddingMessageEntity.CUT;
            case LOAD_SHEDDING_OVER -> LoadSheddingMessageEntity.OVER;
            default -> throw new IllegalArgumentException("Not an event of the load shedding: " + event);
        };
    }
}
