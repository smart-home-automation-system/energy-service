package cloud.cholewa.energy.outage;

import cloud.cholewa.energy.database.GridOutageEntity;

import java.time.LocalDateTime;
import java.util.Objects;

//What the service holds of the grid, in memory (HAS-334) - the decisions are made here first, the database follows.
//loaded - the open outage was read from the database after the start; nothing is decided before.
//lastReadingAt - the house time of the last reading of the SOLAX taken into account, so that one reading counts once.
//streakSignal / streak / streakSince - the signal of the last readings, how many in a row and since when (the house
//time of the first): two in a row decide.
//open - the outage that lasts (its id null until its row was stored); presentSince - since when the grid is there,
//once two readings said so. unsaved - the newest row of an outage the database did not take yet, tried again with
//every pass. untoldEnd - an outage over whose return the broker did not confirm yet (HAS-569), told again with every
//pass. The grid is lost while there is an open outage, present since presentSince, not known before either
public record GridWatch(
    boolean loaded,
    LocalDateTime lastReadingAt,
    GridSignal streakSignal,
    int streak,
    LocalDateTime streakSince,
    GridOutageEntity open,
    LocalDateTime presentSince,
    GridOutageEntity unsaved,
    GridOutageEntity untoldEnd
) {

    static final GridWatch NOT_LOADED = new GridWatch(false, null, null, 0, null, null, null, null, null);

    static GridWatch loaded(final GridOutageEntity open) {
        return new GridWatch(true, null, null, 0, null, open, null, null, null);
    }

    GridWatch withReading(final LocalDateTime at, final GridSignal signal) {
        return signal == streakSignal
            ? new GridWatch(loaded, at, signal, streak + 1, streakSince, open, presentSince, unsaved, untoldEnd)
            : new GridWatch(loaded, at, signal, 1, at, open, presentSince, unsaved, untoldEnd);
    }

    GridWatch withOpen(final GridOutageEntity outage) {
        return new GridWatch(loaded, lastReadingAt, streakSignal, streak, streakSince, outage, presentSince, unsaved,
            untoldEnd);
    }

    GridWatch presentSince(final LocalDateTime since) {
        return new GridWatch(loaded, lastReadingAt, streakSignal, streak, streakSince, open, since, unsaved,
            untoldEnd);
    }

    GridWatch withUnsaved(final GridOutageEntity row) {
        return new GridWatch(loaded, lastReadingAt, streakSignal, streak, streakSince, open, presentSince, row,
            untoldEnd);
    }

    GridWatch withUntoldEnd(final GridOutageEntity end) {
        return new GridWatch(loaded, lastReadingAt, streakSignal, streak, streakSince, open, presentSince, unsaved,
            end);
    }

    //an outage just closed by the rules is no longer held: the grid is present since its end, its return to be told
    GridWatch settled() {
        return open != null && open.endedAt() != null
            ? new GridWatch(loaded, lastReadingAt, streakSignal, streak, streakSince, null, open.endedAt(), unsaved,
                open)
            : this;
    }

    //the row the database took: no longer unsaved, and the open outage, or the one whose return is not told yet,
    //gets its id - a row told later is then an update, never a second row
    GridWatch stored(final GridOutageEntity row, final GridOutageEntity saved) {
        final GridOutageEntity stillUnsaved = Objects.equals(unsaved, row) ? null : unsaved;
        final GridOutageEntity withId = open != null && open.id() == null && saved.endedAt() == null
            && open.startedAt().equals(saved.startedAt()) ? open.withId(saved.id()) : open;
        final GridOutageEntity endWithId = untoldEnd != null && untoldEnd.id() == null
            && untoldEnd.startedAt().equals(saved.startedAt()) ? untoldEnd.withId(saved.id()) : untoldEnd;
        return new GridWatch(loaded, lastReadingAt, streakSignal, streak, streakSince, withId, presentSince,
            stillUnsaved, endWithId);
    }

    boolean confirmed(final GridSignal signal) {
        return streakSignal == signal && streak >= OutageRules.CONFIRMING_READS;
    }
}
