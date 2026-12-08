package cloud.cholewa.energy.shedding.plug;

import java.time.Duration;
import java.time.LocalDateTime;

//The rules of the plugs during the load shedding (HAS-524), without I/O - SheddingPlugWatch reads and switches.
//While it is active: a plug read off for the first time stays off (off before); one on is cut at once (at-once) or left
//waiting until its draw stays below its threshold for its idle time (when-idle), counted anew whenever it draws more; a
//plug the service cut, or one waiting, that somebody switched is left alone (by hand). After the end: every plug the
//service cut is switched back on - one somebody switched on meanwhile is left - and every other plug forgotten.
//A command is sent once a pass; one the plug did not confirm is sent again only once a read shows it was not taken, and
//not before commandAgainAfter - an off not confirmed is CUTTING, so a plug that took it is never taken for off before.
//HAS-568: a plug that came back on by its own power-on (a power loss of the house restarted it) is not switched by hand:
//cut or cutting it is cut again, off before it is switched off again and stays off before; on by any other source - or a
//source not known - it is by hand as before
public final class PlugRules {

    //what a Gen2+ switch reads as its source after a power-on
    static final String POWER_ON_SOURCE = "init";

    public enum Command {
        OFF, ON
    }

    //afterPowerOn - the command is an off of a plug that came back on by its own power-on (logged by the watch)
    public record Decision(PlugHeld next, Command command, boolean afterPowerOn) {

        static Decision hold(final PlugHeld next) {
            return new Decision(next, null, false);
        }
    }

    private PlugRules() {
    }

    //whether the pass reads the plug: everything the load shedding may still switch or must give back - and, while it is
    //active, a plug off before (HAS-568: its own power loss may switch it on)
    static boolean needsRead(final PlugHeld held, final boolean active) {
        return switch (held.state()) {
            case NONE, WAITING, OFF_BEFORE -> active;
            case CUTTING, CUT -> true;
            case BY_HAND -> false;
        };
    }

    //whether a plug read on came back on by its own power-on since it was put in its state: a Gen2+ by its source init,
    //a Gen1 (whose source reads input after a power-on as after its button) by having started after that moment
    static boolean poweredOn(final PlugHeld held, final PlugReading reading, final LocalDateTime now) {
        if (POWER_ON_SOURCE.equals(reading.source())) {
            return true;
        }
        return reading.uptime() != null && held.since() != null
            && reading.uptime().compareTo(Duration.between(held.since(), now)) < 0;
    }

    //what is held while a command is on its way: an off of a plug the service cuts is cutting, so a pass cut off in the
    //middle of it never takes the plug for off before; an off of a plug off before keeps it off before (HAS-568)
    static PlugHeld beforeCommand(final Decision decision, final LocalDateTime now) {
        final PlugHeld next = decision.next();
        return decision.command() == Command.OFF && next.state() != PlugState.OFF_BEFORE
            ? next.in(PlugState.CUTTING, now)
            : next;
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
                ? command(held, Command.OFF, now, againAfter, poweredOn(held, reading, now))
                : Decision.hold(held.commandTaken().in(PlugState.CUT, now));
            case CUT -> reading.on() ? onAgain(held, reading, now, againAfter) : Decision.hold(held);
            case OFF_BEFORE -> reading.on()
                ? onAgain(held, reading, now, againAfter)
                : Decision.hold(offAgain(held, now));
            case BY_HAND -> Decision.hold(held);
        };
    }

    //a plug off before read off: an off it did not confirm was taken after all - counted from now, as one it confirmed
    private static PlugHeld offAgain(final PlugHeld held, final LocalDateTime now) {
        return held.commandFailedAt() == null ? held : held.commandTaken().since(now);
    }

    //a plug cut, or off before, read on: off again after its own power-on, by hand otherwise
    private static Decision onAgain(final PlugHeld held, final PlugReading reading, final LocalDateTime now,
                                    final Duration againAfter) {
        return poweredOn(held, reading, now)
            ? command(held, Command.OFF, now, againAfter, true)
            : Decision.hold(held.in(PlugState.BY_HAND, now));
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
        return command(held, command, now, againAfter, false);
    }

    private static Decision command(final PlugHeld held, final Command command, final LocalDateTime now,
                                    final Duration againAfter, final boolean afterPowerOn) {
        final boolean allowed = held.commandFailedAt() == null || !now.isBefore(held.commandFailedAt().plus(againAfter));
        return allowed ? new Decision(held, command, afterPowerOn) : Decision.hold(held);
    }

    //the outcome of a command sent: an off taken - cut; an on taken - given back; an off not confirmed - cutting (the next
    //read says), an on not confirmed - still the service's to give back. A plug off before stays off before
    //(HAS-568): an off it took counts its time anew, so its next power-on is judged from this off - and a later hand
    //switch of a Gen1 is not taken for the same power-on
    static PlugHeld afterCommand(final PlugHeld held, final Command command, final boolean taken,
                                 final LocalDateTime now) {
        if (held.state() == PlugState.OFF_BEFORE) {
            return taken ? held.commandTaken().since(now) : held.commandFailed(now);
        }
        if (taken) {
            return held.commandTaken().in(command == Command.OFF ? PlugState.CUT : PlugState.NONE, now);
        }
        final PlugHeld failed = held.commandFailed(now);
        return command == Command.OFF ? failed.in(PlugState.CUTTING, now) : failed;
    }
}
