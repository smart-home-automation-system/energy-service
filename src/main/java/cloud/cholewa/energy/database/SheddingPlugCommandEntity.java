package cloud.cholewa.energy.database;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.LocalDateTime;

//A row of shedding_plug_command (V23, HAS-524): one command sent to a plug during the load shedding - off to cut it, on
//to give it back - and whether the plug took it; a failure names its class and cause, never more than 200 characters
@Table("shedding_plug_command")
public record SheddingPlugCommandEntity(
    @Id Long id,
    @Column("sent_at") LocalDateTime sentAt,
    @Column("plug") String plug,
    @Column("command") String command,
    @Column("outcome") String outcome,
    @Column("failure") String failure
) {

    public static final String OFF = "off";
    public static final String ON = "on";
    public static final String TAKEN = "taken";
    public static final String FAILED = "failed";
    static final int FAILURE_LENGTH = 200;

    public static SheddingPlugCommandEntity confirmed(final LocalDateTime at, final String plug, final String command) {
        return new SheddingPlugCommandEntity(null, at, plug, command, TAKEN, null);
    }

    public static SheddingPlugCommandEntity notConfirmed(final LocalDateTime at, final String plug,
                                                         final String command, final String failure) {
        final String cut = failure.length() > FAILURE_LENGTH ? failure.substring(0, FAILURE_LENGTH) : failure;
        return new SheddingPlugCommandEntity(null, at, plug, command, FAILED, cut);
    }
}
