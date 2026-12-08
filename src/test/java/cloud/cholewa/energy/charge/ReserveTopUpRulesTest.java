package cloud.cholewa.energy.charge;

import cloud.cholewa.energy.charge.ReserveTopUpRules.Conditions;
import cloud.cholewa.energy.charge.ReserveTopUpRules.Outcome;
import cloud.cholewa.energy.charge.ReserveTopUpRules.Seen;
import cloud.cholewa.energy.charge.ReserveTopUpRules.View;
import cloud.cholewa.energy.database.BatteryChargeRunEntity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Optional;

import static cloud.cholewa.energy.charge.ChargeSamples.NOW;
import static cloud.cholewa.energy.charge.ChargeSamples.TOP_UP;
import static org.assertj.core.api.Assertions.assertThat;

//when the battery is topped up to its reserve from the grid (HAS-586), without I/O
class ReserveTopUpRulesTest {

    private static final Conditions JUDGED = new Conditions(true, true, true, false, false);

    private static Seen see(final Conditions conditions, final Optional<BatteryChargeRunEntity> last,
                            final Double soc) {
        return ReserveTopUpRules.see(80, conditions, last, Optional.ofNullable(soc), 5, TOP_UP, NOW);
    }

    //a reserve of 80 %: below 75 % is low, 75 % and above is held
    @Test
    void should_see_the_battery_below_the_level_less_the_tolerance_as_low() {
        assertThat(see(JUDGED, Optional.empty(), 74.9)).isEqualTo(new Seen(View.LOW, 80, 74.9));
        assertThat(see(JUDGED, Optional.empty(), 75.0).view()).isEqualTo(View.FINE);
        assertThat(see(JUDGED, Optional.empty(), 100.0).view()).isEqualTo(View.FINE);
    }

    //no reserve, its write not sent or taken, no grid or one not known, a generator, the floor of the inverter told
    @ParameterizedTest
    @CsvSource({"false, true, true, false, false", "true, false, true, false, false", "true, true, false, false, false",
        "true, true, true, true, false", "true, true, true, false, true"})
    void should_not_judge_without_the_conditions_of_a_top_up(final boolean inForce, final boolean settled,
                                                             final boolean grid, final boolean frequencyOff,
                                                             final boolean floorTold) {
        assertThat(see(new Conditions(inForce, settled, grid, frequencyOff, floorTold), Optional.empty(), 40.0).view())
            .isEqualTo(View.NOT_JUDGED);
    }

    @Test
    void should_not_judge_a_battery_not_known_or_a_charge_open_or_being_ended() {
        assertThat(see(JUDGED, Optional.empty(), null).view()).isEqualTo(View.NOT_JUDGED);
        assertThat(see(JUDGED, Optional.of(ChargeSamples.toppingUp()), 60.0).view()).isEqualTo(View.NOT_JUDGED);
        final BatteryChargeRunEntity ending = ChargeSamples.charging().withEndedAt(NOW).withEndedBy("target");
        assertThat(see(JUDGED, Optional.of(ending), 60.0).view()).isEqualTo(View.NOT_JUDGED);
    }

    //a top-up that failed, was cancelled or ran out its window waits retry-after from its end; one ended by its target, or
    //a run of another source, does not
    @Test
    void should_pause_after_a_top_up_that_did_not_end_by_its_target() {
        final BatteryChargeRunEntity failed = over(ChargeSamples.toppingUp(), "failed", 29);
        final BatteryChargeRunEntity cancelled = over(ChargeSamples.toppingUp(), "cancel", 29);

        assertThat(see(JUDGED, Optional.of(failed), 60.0).view()).isEqualTo(View.PAUSED);
        assertThat(see(JUDGED, Optional.of(cancelled), 60.0).view()).isEqualTo(View.PAUSED);
        assertThat(see(JUDGED, Optional.of(over(ChargeSamples.toppingUp(), "window", 29)), 60.0).view())
            .isEqualTo(View.PAUSED);
        assertThat(see(JUDGED, Optional.of(over(ChargeSamples.toppingUp(), "failed", 30)), 60.0).view())
            .isEqualTo(View.LOW);
        assertThat(see(JUDGED, Optional.of(over(ChargeSamples.toppingUp(), "target", 1)), 60.0).view())
            .isEqualTo(View.LOW);
        assertThat(see(JUDGED, Optional.of(over(ChargeSamples.charging(), "failed", 1)), 60.0).view())
            .isEqualTo(View.LOW);
    }

    private static BatteryChargeRunEntity over(final BatteryChargeRunEntity run, final String by,
                                               final int minutesAgo) {
        return run.withEndedAt(NOW.minusMinutes(minutesAgo)).withEndedBy(by).withRestoredAt(NOW.minusMinutes(minutesAgo));
    }

    //ten minutes below from the first low pass, then the top-up is due
    @Test
    void should_be_due_once_the_battery_was_below_for_after() {
        final Seen low = new Seen(View.LOW, 80, 70.0);

        assertThat(ReserveTopUpRules.decide(low, null, TOP_UP, NOW)).isEqualTo(new Outcome(NOW, false));
        assertThat(ReserveTopUpRules.decide(low, NOW, TOP_UP, NOW.plusMinutes(9))).isEqualTo(new Outcome(NOW, false));
        assertThat(ReserveTopUpRules.decide(low, NOW, TOP_UP, NOW.plusMinutes(10))).isEqualTo(new Outcome(NOW, true));
    }

    //a pause counts on and starts nothing; a battery held or not judged counts anew
    @Test
    void should_count_on_through_a_pause_and_anew_once_held_or_not_judged() {
        assertThat(ReserveTopUpRules.decide(new Seen(View.PAUSED, 80, 70.0), NOW, TOP_UP, NOW.plusMinutes(20)))
            .isEqualTo(new Outcome(NOW, false));
        assertThat(ReserveTopUpRules.decide(new Seen(View.FINE, 80, 76.0), NOW, TOP_UP, NOW.plusMinutes(20)))
            .isEqualTo(Outcome.NONE);
        assertThat(ReserveTopUpRules.decide(Seen.of(View.NOT_JUDGED), NOW, TOP_UP, NOW.plusMinutes(20)))
            .isEqualTo(Outcome.NONE);
    }
}
