package cloud.cholewa.energy.charge;

import cloud.cholewa.energy.database.BatteryChargeRunEntity;
import cloud.cholewa.energy.time.HouseTimes;

import java.time.LocalDateTime;
import java.util.Optional;

//When the battery is topped up to its reserve from the grid (HAS-586), without I/O - pinned by ReserveTopUpRulesTest.
//The reserve is written without a charge window, so the inverter holds the floor but never charges up to it from the
//grid: a battery that drifted below the level less the tolerance stays there. What a pass sees:
//- NOT_JUDGED - no reserve in force, its last write not sent or taken, the grid not present as the SOLAX sees it (an
//  outage, or not known), the frequency off its band (the inverter does not connect to a generator - HAS-503), a charge
//  open or being ended (a top-up included), the floor episode of HAS-518 open (a Min SoC below the level would let the
//  battery fall back after every top-up), or the state of charge not known: the count starts anew.
//- FINE - the battery at the level less the tolerance or above: the count starts anew.
//- PAUSED - below it, but the newest run is a top-up that did not end by its target (failed, cancelled or its window
//  over) less than retryAfter ago: the count
//  goes on, nothing starts.
//- LOW - below it: from the first LOW or PAUSED pass on, once it lasted for after, the top-up is due
final class ReserveTopUpRules {

    private ReserveTopUpRules() {
    }

    enum View { NOT_JUDGED, FINE, PAUSED, LOW }

    //What the pass knows besides the battery. The reserve holds (inForce) and its last write was sent or taken (settled).
    //The SOLAX sees the grid (gridPresent), and a known frequency is outside its band (frequencyOff). The episode of the
    //floor of the inverter is open (floorTold)
    record Conditions(boolean inForce, boolean settled, boolean gridPresent, boolean frequencyOff, boolean floorTold) {

        boolean judged() {
            return inForce && settled && gridPresent && !frequencyOff && !floorTold;
        }
    }

    //level - of the reserve, %; soc - of the battery, %, both null while NOT_JUDGED
    record Seen(View view, Integer level, Double soc) {

        static Seen of(final View view) {
            return new Seen(view, null, null);
        }
    }

    //since - the first pass below of a count, held for the next pass; due - the top-up starts now
    record Outcome(LocalDateTime since, boolean due) {

        static final Outcome NONE = new Outcome(null, false);
    }

    //last - the newest charge run; soc - of the battery while fresh
    static Seen see(final Integer level, final Conditions conditions, final Optional<BatteryChargeRunEntity> last,
                    final Optional<Double> soc, final int tolerance, final ReserveTopUpProperties properties,
                    final LocalDateTime now) {
        if (!conditions.judged() || soc.isEmpty() || last.filter(ReserveService::busy).isPresent()) {
            return Seen.of(View.NOT_JUDGED);
        }
        if (soc.get() >= level - tolerance) {
            return new Seen(View.FINE, level, soc.get());
        }
        return new Seen(paused(last, properties, now) ? View.PAUSED : View.LOW, level, soc.get());
    }

    //a top-up that did not end by its target less than retryAfter ago - the next waits (a window over at a battery still
    //low is no reason to start at once); a run of another source does not
    static boolean paused(final Optional<BatteryChargeRunEntity> last, final ReserveTopUpProperties properties,
                          final LocalDateTime now) {
        return last.filter(run -> ChargeRules.RESERVE.equals(run.source()))
            .filter(run -> run.endedAt() != null && !ChargeRules.BY_TARGET.equals(run.endedBy()))
            .filter(run -> now.isBefore(run.endedAt().plus(properties.retryAfter())))
            .isPresent();
    }

    static Outcome decide(final Seen seen, final LocalDateTime since, final ReserveTopUpProperties properties,
                          final LocalDateTime now) {
        if (seen.view() == View.NOT_JUDGED || seen.view() == View.FINE) {
            return Outcome.NONE;
        }
        final LocalDateTime first = since == null ? now : since;
        final boolean lasted = HouseTimes.between(first, now).compareTo(properties.after()) >= 0;
        return new Outcome(first, lasted && seen.view() == View.LOW);
    }
}
