package cloud.cholewa.energy.charge;

import cloud.cholewa.energy.database.BatteryChargeRunEntity;
import cloud.cholewa.energy.time.HouseTimes;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Optional;

//The words of the infos of a charge (HAS-336), English as every alert of the services; Discord only - the manual charge is
//not told by SMS (the task)
final class ChargeMessages {

    private ChargeMessages() {
    }

    static String started(final BatteryChargeRunEntity run) {
        return "Battery charging from the grid started (" + run.source() + "): " + soc(run.socAtStart()) + " to "
            + run.targetSoc() + " %, window " + HouseTimes.hour(run.windowStart()) + "-"
            + HouseTimes.hour(run.windowEnd()) + ".";
    }

    static String notStarted(final BatteryChargeRunEntity run) {
        return "Battery charging from the grid not started (" + run.source() + "): " + reason(run) + ".";
    }

    //the end of a run and the standing work mode it set back - the reserve in Back Up, the baseline in Self Use (HAS-494)
    static String ended(final BatteryChargeRunEntity run, final SelfUseBase base) {
        final String why = switch (run.endedBy()) {
            case ChargeRules.BY_TARGET -> "target reached";
            case ChargeRules.BY_WINDOW -> "window over";
            case ChargeRules.BY_CANCEL -> "cancelled";
            default -> reason(run);
        };
        return "Battery charging from the grid ended - " + why + " at " + soc(run.socAtEnd()) + " (started "
            + HouseTimes.hour(run.windowStart()) + " at " + soc(run.socAtStart())
            + "); the inverter set back to " + base.reserveLevel()
                .map(level -> "the battery reserve of " + level + " % (Back Up).")
                .orElse("Self Use.");
    }

    //a top-up to the reserve the service did not start (HAS-586): why, and when it is tried again
    static String topUpNotStarted(final int level, final Double soc, final String why, final LocalDateTime retryAt) {
        return "Battery top-up to the reserve of " + level + " % not started at " + soc(soc) + ": " + why
            + " - tried again at " + HouseTimes.hour(retryAt) + ".";
    }

    private static String reason(final BatteryChargeRunEntity run) {
        return Optional.ofNullable(run.deliveryStatus())
            .map(status -> "the SolaX cloud answered status " + status)
            .orElse("the command was not confirmed in time");
    }

    private static String soc(final Double soc) {
        return Optional.ofNullable(soc).map(value -> String.format(Locale.ROOT, "%.0f %%", value)).orElse("not known");
    }
}
