package cloud.cholewa.energy.shedding.plug;

import java.time.Duration;
import java.time.LocalDateTime;

//The rules of the plugs during the load shedding (HAS-524), without I/O - SheddingPlugWatch reads and switches.
//While it is active: a plug read off for the first time stays off (off before); one on is cut at once (at-once) or left
//waiting until its draw stays below its threshold for its idle time (when-idle), counted anew whenever it draws more; a
//plug the service cut, or one waiting, that somebody switched is left alone (by hand). After the end: every plug the
//service cut is switched back on - one somebody switched on meanwhile is left - and every other plug forgotten.
//A command is sent once a pass; one the plug did not confirm is sent again only once a read shows it was not taken, and
//not before commandAgainAfter - an off not confirmed is CUTTING, so a plug that took it is never taken for off before
public final class PlugRules {

    public enum Command {
        OFF, ON
    }

    public record Decision(PlugHeld next, Command command) {

        static Decision hold(final PlugHeld next) {
            return new Decision(next, null);
        }
    }

    private PlugRules() {
    }

    //whether the pass reads the plug: everything the load shedding may still switch or must give back
    static boolean needsRead(final PlugHeld held, final boolean active) {
        return switch (held.state()) {
            case NONE, WAITING -> active;
            case CUTTING, CUT -> true;
            case OFF_BEFORE, BY_HAND -> false;
        };
    }

    //a plug not read: after the end what the service did not cut is forgotten
    static PlugHeld unread(final PlugHeld held, final boolean active, final LocalDateTime now) {
        return active || held.state().ours() ? held : held.in(PlugState.NONE, now);
    }

    //held is the plug with the reading taken in
    static Decision decide(final SheddingPlug plug, final PlugHeld held, final PlugReading reading, final boolean active,
                           final LocalDateTime now, final Duration againAfter) {
        return active ? during(plug, held, reading, now, againAfter) : after(held, reading, now, againAfter);
    }

    private static Decision during(final SheddingPlug plug, final PlugHeld held, final PlugReading reading,
                                   final LocalDateTime now, final Duration againAfter) {
        return switch (held.state()) {
            case NONE -> {
                if (!reading.on()) {
                    yield Decision.hold(held.in(PlugState.OFF_BEFORE, now));
                }
                yield plug.rule() == SheddingPlug.Rule.AT_ONCE
                    ? command(held, Command.OFF, now, againAfter)
                    : idle(plug, held.in(PlugState.WAITING, now), reading, now, againAfter);
            }
            case WAITING -> reading.on()
                ? idle(plug, held, reading, now, againAfter)
                : Decision.hold(held.in(PlugState.BY_HAND, now));
            case CUTTING -> reading.on()
                ? command(held, Command.OFF, now, againAfter)
                : Decision.hold(held.commandTaken().in(PlugState.CUT, now));
            case CUT -> reading.on() ? Decision.hold(held.in(PlugState.BY_HAND, now)) : Decision.hold(held);
            case OFF_BEFORE, BY_HAND -> Decision.hold(held);
        };
    }

    private static Decision after(final PlugHeld held, final PlugReading reading, final LocalDateTime now,
                                  final Duration againAfter) {
        if (!held.state().ours()) {
            return Decision.hold(held.in(PlugState.NONE, now));
        }
        return reading.on()
            ? Decision.hold(held.commandTaken().in(PlugState.NONE, now))
            : command(held, Command.ON, now, againAfter);
    }

    //below the threshold since the first such reading; a reading above it, or without a draw, counts anew
    private static Decision idle(final SheddingPlug plug, final PlugHeld held, final PlugReading reading,
                                 final LocalDateTime now, final Duration againAfter) {
        if (reading.power() == null || reading.power() >= plug.idleBelowWatts()) {
            return Decision.hold(held.idleSince(null));
        }
        final LocalDateTime since = held.idleSince() == null ? now : held.idleSince();
        final PlugHeld counting = held.idleSince(since);
        return now.isBefore(since.plus(plug.idleFor()))
            ? Decision.hold(counting)
            : command(counting, Command.OFF, now, againAfter);
    }

    private static Decision command(final PlugHeld held, final Command command, final LocalDateTime now,
                                    final Duration againAfter) {
        final boolean allowed = held.commandFailedAt() == null || !now.isBefore(held.commandFailedAt().plus(againAfter));
        return new Decision(held, allowed ? command : null);
    }

    //the outcome of a command sent: an off taken - cut; an on taken - given back; an off not confirmed - cutting (the next
    //read says), an on not confirmed - still the service's to give back
    static PlugHeld afterCommand(final PlugHeld held, final Command command, final boolean taken,
                                 final LocalDateTime now) {
        if (taken) {
            return held.commandTaken().in(command == Command.OFF ? PlugState.CUT : PlugState.NONE, now);
        }
        final PlugHeld failed = held.commandFailed(now);
        return command == Command.OFF ? failed.in(PlugState.CUTTING, now) : failed;
    }
}
