package cloud.cholewa.energy.database;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

//A row of load_shedding_message (V24, HAS-525; cut - V26, HAS-567): one message of the load shedding the broker
//confirmed, by the start of its episode - the event as its wire name and the plugs it named, one a line
@Table("load_shedding_message")
public record LoadSheddingMessageEntity(
    @Id Long id,
    @Column("episode_started_at") LocalDateTime episodeStartedAt,
    @Column("event") String event,
    @Column("devices") String devices,
    @Column("told_at") LocalDateTime toldAt
) {

    public static final String STARTED = "started";
    public static final String RUNNING = "running";
    public static final String CUT = "cut";
    public static final String OVER = "over";
    private static final String SEPARATOR = "\n";

    public static LoadSheddingMessageEntity told(final LocalDateTime episode, final String event,
                                                 final List<String> devices, final LocalDateTime at) {
        return new LoadSheddingMessageEntity(null, episode, event, String.join(SEPARATOR, devices), at);
    }

    public List<String> deviceList() {
        return devices.isEmpty() ? List.of() : Arrays.asList(devices.split(SEPARATOR));
    }
}
