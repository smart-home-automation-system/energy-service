package cloud.cholewa.energy.outage;

import cloud.cholewa.energy.database.GridOutageEntity;
import cloud.cholewa.energy.solax.SolaxReading;
import cloud.cholewa.energy.solax.SolaxState;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.UnaryOperator;

//The rules of an outage of the grid (HAS-334), without I/O: from what the service holds and the state of the SOLAX
//now, what it holds next, the row to store and the notifications to send.
//- A new reading of the SOLAX counts once (its house time); two in a row with the same signal decide.
//- Two LOST with no open outage: the outage opens at the first of them - an alert marked for an SMS.
//- Two PRESENT with an open outage: it closes at the first of them - an info marked for an SMS; with none, the grid
//  is present since the first of them.
//- While it lasts: the lowest SOC is kept; below energy.outage.low-soc one alert more, marked for an SMS, once an
//  outage (none when it was low when the loss was told - the alert of the loss tells it); a reminder every
//  energy.outage.reminder-every from the last notification, with the SOC and the time left, not by SMS.
//- Told only once the broker confirmed it (HAS-569): the decision opens and closes outages at once, but what a notice
//  marks - the loss, the low battery, the reminder, the return - is marked by told, after the publisher confirmed it.
//  A notice not confirmed is decided again with the next pass, worded with the reading then. The low battery and the
//  reminders wait for the loss to be told; a return not told is dropped by a new loss.
//A reading that came before the open outage was read after a start counts like any other
final class OutageRules {

    static final int CONFIRMING_READS = 2;

    private OutageRules() {
    }

    enum Kind { ALERT_SMS, REMINDER, INFO_SMS }

    //what a notice tells, and so what it marks once confirmed
    enum Subject {
        LOSS(Kind.ALERT_SMS),
        //the loss told with the battery low already - no second SMS for the low battery
        LOSS_LOW_SOC(Kind.ALERT_SMS),
        LOW_SOC(Kind.ALERT_SMS),
        REMINDER(Kind.REMINDER),
        RETURN(Kind.INFO_SMS);

        private final Kind kind;

        Subject(final Kind kind) {
            this.kind = kind;
        }

        Kind kind() {
            return kind;
        }
    }

    //startedAt - the outage it tells
    record Notice(Subject subject, LocalDateTime startedAt, String text) {

        Kind kind() {
            return subject.kind();
        }
    }

    //next - what to hold once the row is stored; row - null when nothing changed in the database
    record Decision(GridWatch next, GridOutageEntity row, List<Notice> notices) {
    }

    static Decision decide(
        final GridWatch watch,
        final SolaxState solax,
        final LocalDateTime now,
        final OutageProperties properties,
        final double capacity
    ) {
        GridWatch next = watch;
        final SolaxReading reading = solax.reading();
        final boolean newReading = reading != null && solax.readingAt() != null
            && (watch.lastReadingAt() == null || solax.readingAt().isAfter(watch.lastReadingAt()));

        if (newReading) {
            next = next.withReading(solax.readingAt(), GridSignal.of(reading));
            next = reading(next, reading, now);
        }

        //the row as it is to be stored - null when it did not change. An outage just closed is held as the one whose
        //return is to be told
        final GridOutageEntity row = Objects.equals(watch.open(), next.open()) ? null : next.open();
        next = next.settled();
        return new Decision(next, row, notices(next, reading, now, properties, capacity));
    }

    //what a notice the broker confirmed marks as told, at the time of its pass - on the outage it tells while that one
    //is still held; the row marked becomes the unsaved one, the newest of its outage
    static GridWatch told(final GridWatch watch, final Notice notice, final LocalDateTime now) {
        return switch (notice.subject()) {
            case LOSS -> toldOpen(watch, notice, open -> open.withLossTold(now));
            case LOSS_LOW_SOC -> toldOpen(watch, notice, open -> open.withLossTold(now).lowSocAlerted(now));
            case LOW_SOC -> toldOpen(watch, notice, open -> open.lowSocAlerted(now));
            case REMINDER -> toldOpen(watch, notice, open -> open.reminded(now));
            case RETURN -> toldEnd(watch, notice);
        };
    }

    private static GridWatch toldOpen(final GridWatch watch, final Notice notice,
                                      final UnaryOperator<GridOutageEntity> mark) {
        final GridOutageEntity open = watch.open();
        if (open == null || !open.startedAt().equals(notice.startedAt())) {
            return watch;
        }
        final GridOutageEntity marked = mark.apply(open);
        return watch.withOpen(marked).withUnsaved(marked);
    }

    private static GridWatch toldEnd(final GridWatch watch, final Notice notice) {
        final GridOutageEntity end = watch.untoldEnd();
        if (end == null || !end.startedAt().equals(notice.startedAt())) {
            return watch;
        }
        return watch.withUntoldEnd(null).withUnsaved(end.withEndTold());
    }

    private static GridWatch reading(final GridWatch watch, final SolaxReading reading, final LocalDateTime now) {
        final Double soc = soc(reading);
        final GridOutageEntity open = watch.open();
        if (open == null) {
            if (watch.confirmed(GridSignal.LOST)) {
                //a return not told yet is dropped: the alert of the new loss tells more
                return watch.withOpen(GridOutageEntity.opened(watch.streakSince(), soc, now)).withUntoldEnd(null);
            }
            if (watch.confirmed(GridSignal.PRESENT) && watch.presentSince() == null) {
                return watch.presentSince(watch.streakSince());
            }
            return watch;
        }
        if (watch.confirmed(GridSignal.PRESENT)) {
            return watch.withOpen(open.closed(watch.streakSince(), soc));
        }
        return watch.withOpen(open.withSoc(soc));
    }

    //what is due in this pass - at most two: the return, the loss, or the low battery and the reminder
    private static List<Notice> notices(
        final GridWatch watch,
        final SolaxReading reading,
        final LocalDateTime now,
        final OutageProperties properties,
        final double capacity
    ) {
        final List<Notice> notices = new ArrayList<>();
        final GridOutageEntity end = watch.untoldEnd();
        if (end != null) {
            notices.add(new Notice(Subject.RETURN, end.startedAt(),
                OutageMessages.back(end.startedAt(), end.endedAt(), reading)));
        }
        final GridOutageEntity open = watch.open();
        if (open == null) {
            return List.copyOf(notices);
        }
        final boolean low = low(soc(reading), properties);
        if (!open.lossTold()) {
            notices.add(new Notice(low ? Subject.LOSS_LOW_SOC : Subject.LOSS, open.startedAt(),
                OutageMessages.lost(open.startedAt(), reading, capacity)));
            return List.copyOf(notices);
        }
        if (low && open.lowSocAlertedAt() == null) {
            notices.add(new Notice(Subject.LOW_SOC, open.startedAt(),
                OutageMessages.lowBattery(open.startedAt(), reading, capacity)));
        }
        if (!now.isBefore(open.lastRemindedAt().plus(properties.reminderEvery()))) {
            notices.add(new Notice(Subject.REMINDER, open.startedAt(),
                OutageMessages.stillLost(open.startedAt(), now, reading, capacity)));
        }
        return List.copyOf(notices);
    }

    private static Double soc(final SolaxReading reading) {
        return reading == null || reading.battery() == null ? null : reading.battery().soc();
    }

    private static boolean low(final Double soc, final OutageProperties properties) {
        return soc != null && soc < properties.lowSoc();
    }
}
