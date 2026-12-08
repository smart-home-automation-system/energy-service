package cloud.cholewa.energy.charge;

import java.time.LocalTime;
import java.util.Optional;

//The standing work mode of the inverter (HAS-494): the baseline of the owner in Self Use, or the battery reserve held by
//its floor in Back Up.
//With a reserve the floor and the grid charge limit are the level, without a charge window (HAS-586 - the all-day window
//kept the battery full): the panels charge it above the floor and the house uses it back down to it; a battery below
//the floor is topped up by a charge of the service (ReserveTopUpWatch). The discharge window stays the one of the
//baseline. A charge of a run keeps the floor of this base
record SelfUseBase(ChargeProperties.Baseline baseline, Integer reserve) {

    static SelfUseBase of(final ChargeProperties.Baseline baseline) {
        return new SelfUseBase(baseline, null);
    }

    Optional<Integer> reserveLevel() {
        return Optional.ofNullable(reserve);
    }

    int minSoc() {
        return reserveLevel().orElse(baseline.minSoc());
    }

    boolean chargeFromGrid() {
        return reserve != null || Boolean.TRUE.equals(baseline.chargeFromGrid());
    }

    int chargeUpperSoc() {
        return reserveLevel().orElse(baseline.chargeUpperSoc());
    }

    LocalTime dischargeStart() {
        return baseline.dischargeStart();
    }

    LocalTime dischargeEnd() {
        return baseline.dischargeEnd();
    }
}
