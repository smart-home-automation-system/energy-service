package cloud.cholewa.energy.shedding.plug;

import java.time.LocalDateTime;

//What the service holds of one plug, in memory (HAS-524).
//state and since - stored in shedding_plug; the rest is in memory only, so a restart counts the idle time anew.
//idleSince - since when a waiting plug draws below its threshold without a break, null while it draws more or was not
//read. reachable - the last call to the plug answered, null before the first one. power and readAt - the last reading.
//commandFailedAt - when the last command it did not confirm was sent, null once one is confirmed
public record PlugHeld(
    PlugState state,
    LocalDateTime since,
    LocalDateTime idleSince,
    Boolean reachable,
    Double power,
    LocalDateTime readAt,
    LocalDateTime commandFailedAt
) {

    static final PlugHeld NONE = new PlugHeld(PlugState.NONE, null, null, null, null, null, null);

    static PlugHeld stored(final PlugState state, final LocalDateTime since) {
        return new PlugHeld(state, since, null, null, null, null, null);
    }

    PlugHeld in(final PlugState next, final LocalDateTime at) {
        return next == state ? this : new PlugHeld(next, at, null, reachable, power, readAt, commandFailedAt);
    }

    //the same state counted from at (HAS-568: a plug off before switched off again after its own power-on)
    PlugHeld since(final LocalDateTime at) {
        return new PlugHeld(state, at, idleSince, reachable, power, readAt, commandFailedAt);
    }

    PlugHeld read(final PlugReading reading, final LocalDateTime at) {
        return new PlugHeld(state, since, idleSince, true, reading.power(), at, commandFailedAt);
    }

    PlugHeld unreachable() {
        return new PlugHeld(state, since, idleSince, false, power, readAt, commandFailedAt);
    }

    PlugHeld idleSince(final LocalDateTime at) {
        return new PlugHeld(state, since, at, reachable, power, readAt, commandFailedAt);
    }

    PlugHeld commandTaken() {
        return new PlugHeld(state, since, idleSince, true, power, readAt, null);
    }

    PlugHeld commandFailed(final LocalDateTime at) {
        return new PlugHeld(state, since, idleSince, false, power, readAt, at);
    }
}
