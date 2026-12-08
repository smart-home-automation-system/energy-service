package cloud.cholewa.energy.shedding.plug;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

//the rules of the plugs (HAS-524): off before stays off, at-once cut at the start, when-idle cut after its idle time below
//its threshold, a plug switched by hand left alone, every plug the service cut given back after the end - an off not
//confirmed included - and a command not confirmed sent again only after a read and its time
class PlugRulesTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 28, 12, 0);
    private static final Duration AGAIN_AFTER = Duration.ofMinutes(1);
    private static final SheddingPlug KETTLE = new SheddingPlug("KETTLE", "localhost:1", 2, SheddingPlug.Rule.AT_ONCE,
        null, null);
    private static final SheddingPlug WASHER = new SheddingPlug("WASHING MACHINE", "localhost:1", 1,
        SheddingPlug.Rule.WHEN_IDLE, 5.0, Duration.ofMinutes(15));
    private static final PlugReading OFF = new PlugReading(false, 0.0);

    private static PlugReading on(final Double power) {
        return new PlugReading(true, power);
    }

    private static PlugHeld in(final PlugState state) {
        return PlugHeld.stored(state, NOW.minusHours(1));
    }

    private static PlugRules.Decision during(final SheddingPlug plug, final PlugHeld held, final PlugReading reading,
                                             final LocalDateTime at) {
        return PlugRules.decide(plug, held.read(reading, at), reading, true, at, AGAIN_AFTER);
    }

    private static PlugRules.Decision after(final PlugHeld held, final PlugReading reading) {
        return PlugRules.decide(KETTLE, held.read(reading, NOW), reading, false, NOW, AGAIN_AFTER);
    }

    @Test
    void should_leave_a_plug_off_at_the_start_off_before() {
        final PlugRules.Decision decision = during(WASHER, PlugHeld.NONE, OFF, NOW);

        assertThat(decision.command()).isNull();
        assertThat(decision.next().state()).isEqualTo(PlugState.OFF_BEFORE);
        assertThat(decision.next().since()).isEqualTo(NOW);
    }

    @Test
    void should_cut_an_at_once_plug_on_at_the_start() {
        final PlugRules.Decision decision = during(KETTLE, PlugHeld.NONE, on(1800.0), NOW);

        assertThat(decision.command()).isEqualTo(PlugRules.Command.OFF);
    }

    //a pause of the cycle below the threshold for less than the idle time is no end; more draw counts anew
    @Test
    void should_cut_a_when_idle_plug_only_after_its_idle_time_below_the_threshold() {
        final PlugRules.Decision working = during(WASHER, PlugHeld.NONE, on(2000.0), NOW);
        assertThat(working.command()).isNull();
        assertThat(working.next().state()).isEqualTo(PlugState.WAITING);
        assertThat(working.next().idleSince()).isNull();

        final PlugRules.Decision pause = during(WASHER, working.next(), on(2.0), NOW.plusMinutes(1));
        assertThat(pause.command()).isNull();
        assertThat(pause.next().idleSince()).isEqualTo(NOW.plusMinutes(1));

        final PlugRules.Decision again = during(WASHER, pause.next(), on(300.0), NOW.plusMinutes(10));
        assertThat(again.next().idleSince()).isNull();

        final PlugRules.Decision end = during(WASHER, again.next(), on(0.5), NOW.plusMinutes(20));
        final PlugRules.Decision almost = during(WASHER, end.next(), on(0.5), NOW.plusMinutes(34));
        assertThat(almost.command()).isNull();

        final PlugRules.Decision idle = during(WASHER, almost.next(), on(0.5), NOW.plusMinutes(35));
        assertThat(idle.command()).isEqualTo(PlugRules.Command.OFF);
        assertThat(idle.next().idleSince()).isEqualTo(NOW.plusMinutes(20));
    }

    //a reading at the threshold, or without a valid draw, is not idle
    @Test
    void should_not_count_a_draw_at_the_threshold_or_not_known_as_idle() {
        final PlugHeld counting = in(PlugState.WAITING).idleSince(NOW.minusMinutes(30));

        assertThat(during(WASHER, counting, on(5.0), NOW).next().idleSince()).isNull();
        assertThat(during(WASHER, counting, on(null), NOW).next().idleSince()).isNull();
    }

    @Test
    void should_leave_a_plug_switched_by_hand_while_waiting_or_cut() {
        assertThat(during(WASHER, in(PlugState.WAITING), OFF, NOW).next().state()).isEqualTo(PlugState.BY_HAND);
        assertThat(during(KETTLE, in(PlugState.CUT), on(0.0), NOW).next().state()).isEqualTo(PlugState.BY_HAND);

        final PlugRules.Decision cut = during(KETTLE, in(PlugState.CUT), OFF, NOW);
        assertThat(cut.command()).isNull();
        assertThat(cut.next().state()).isEqualTo(PlugState.CUT);
    }

    @Test
    void should_read_only_what_it_may_still_switch_or_give_back() {
        assertThat(PlugRules.needsRead(PlugHeld.NONE, true)).isTrue();
        assertThat(PlugRules.needsRead(in(PlugState.WAITING), true)).isTrue();
        assertThat(PlugRules.needsRead(in(PlugState.CUT), true)).isTrue();
        assertThat(PlugRules.needsRead(in(PlugState.OFF_BEFORE), true)).isTrue();
        assertThat(PlugRules.needsRead(in(PlugState.BY_HAND), true)).isFalse();

        assertThat(PlugRules.needsRead(PlugHeld.NONE, false)).isFalse();
        assertThat(PlugRules.needsRead(in(PlugState.OFF_BEFORE), false)).isFalse();
        assertThat(PlugRules.needsRead(in(PlugState.WAITING), false)).isFalse();
        assertThat(PlugRules.needsRead(in(PlugState.CUT), false)).isTrue();
        assertThat(PlugRules.needsRead(in(PlugState.CUTTING), false)).isTrue();
    }

    //after the end: forgotten without a call, unless the service cut it
    @Test
    void should_forget_after_the_end_what_the_service_did_not_cut() {
        assertThat(PlugRules.unread(in(PlugState.OFF_BEFORE), false, NOW).state()).isEqualTo(PlugState.NONE);
        assertThat(PlugRules.unread(in(PlugState.BY_HAND), false, NOW).state()).isEqualTo(PlugState.NONE);
        assertThat(PlugRules.unread(in(PlugState.WAITING), false, NOW).state()).isEqualTo(PlugState.NONE);
        assertThat(PlugRules.unread(in(PlugState.OFF_BEFORE), true, NOW).state()).isEqualTo(PlugState.OFF_BEFORE);
    }

    @Test
    void should_give_back_after_the_end_what_the_service_cut() {
        assertThat(after(in(PlugState.CUT), OFF).command()).isEqualTo(PlugRules.Command.ON);
        assertThat(after(in(PlugState.CUTTING), OFF).command()).isEqualTo(PlugRules.Command.ON);

        final PlugRules.Decision onByHand = after(in(PlugState.CUT), on(0.0));
        assertThat(onByHand.command()).isNull();
        assertThat(onByHand.next().state()).isEqualTo(PlugState.NONE);
    }

    //an off not confirmed: off at the next read - it was taken, cut; still on - sent again, not before its time
    @Test
    void should_settle_an_off_not_confirmed_by_the_next_read() {
        final PlugHeld cutting = PlugRules.afterCommand(PlugHeld.NONE, PlugRules.Command.OFF, false, NOW);
        assertThat(cutting.state()).isEqualTo(PlugState.CUTTING);
        assertThat(cutting.commandFailedAt()).isEqualTo(NOW);
        assertThat(cutting.reachable()).isFalse();

        assertThat(during(KETTLE, cutting, on(1800.0), NOW.plusSeconds(30)).command()).isNull();
        assertThat(during(KETTLE, cutting, on(1800.0), NOW.plusMinutes(1)).command()).isEqualTo(PlugRules.Command.OFF);

        final PlugHeld taken = during(KETTLE, cutting, OFF, NOW.plusSeconds(30)).next();
        assertThat(taken.state()).isEqualTo(PlugState.CUT);
        assertThat(taken.commandFailedAt()).isNull();
    }

    @Test
    void should_hold_the_outcome_of_a_command() {
        assertThat(PlugRules.afterCommand(PlugHeld.NONE.in(PlugState.CUTTING, NOW), PlugRules.Command.OFF, true, NOW)
            .state()).isEqualTo(PlugState.CUT);
        assertThat(PlugRules.afterCommand(in(PlugState.CUT), PlugRules.Command.ON, true, NOW).state())
            .isEqualTo(PlugState.NONE);

        final PlugHeld notGivenBack = PlugRules.afterCommand(in(PlugState.CUT), PlugRules.Command.ON, false, NOW);
        assertThat(notGivenBack.state()).isEqualTo(PlugState.CUT);
        assertThat(after(notGivenBack, OFF).command()).isNull();
        assertThat(PlugRules.decide(KETTLE, notGivenBack, OFF, false, NOW.plusMinutes(1), AGAIN_AFTER).command())
            .isEqualTo(PlugRules.Command.ON);
    }

    //HAS-568: what a plug says switched it - init after a power-on of a Gen2+, a hand source, none at all; a Gen1 reads
    //input after a power-on as after its button, so its uptime against the time of its state tells (in() is an hour ago)
    private static final PlugReading INIT = new PlugReading(true, 0.0, "init", null);
    private static final PlugReading BUTTON = new PlugReading(true, 0.0, "button", null);
    private static final PlugReading NO_SOURCE = new PlugReading(true, 0.0, null, null);
    private static final PlugReading GEN1_RESTARTED = new PlugReading(true, null, "input", Duration.ofMinutes(10));
    private static final PlugReading GEN1_BY_HAND = new PlugReading(true, null, "input", Duration.ofHours(2));
    private static final PlugReading GEN1_NO_UPTIME = new PlugReading(true, null, "input", null);

    @Test
    void should_tell_a_power_on_by_init_or_by_a_gen1_started_after_its_state() {
        assertThat(PlugRules.poweredOn(in(PlugState.CUT), INIT, NOW)).isTrue();
        assertThat(PlugRules.poweredOn(in(PlugState.CUT), BUTTON, NOW)).isFalse();
        assertThat(PlugRules.poweredOn(in(PlugState.CUT), NO_SOURCE, NOW)).isFalse();
        assertThat(PlugRules.poweredOn(in(PlugState.CUT), GEN1_RESTARTED, NOW)).isTrue();
        assertThat(PlugRules.poweredOn(in(PlugState.CUT), GEN1_BY_HAND, NOW)).isFalse();
        assertThat(PlugRules.poweredOn(in(PlugState.CUT), GEN1_NO_UPTIME, NOW)).isFalse();
        // started exactly when the state was taken is not after it
        assertThat(PlugRules.poweredOn(in(PlugState.CUT), new PlugReading(true, null, "input", Duration.ofHours(1)),
            NOW)).isFalse();
        assertThat(PlugRules.poweredOn(PlugHeld.NONE, GEN1_RESTARTED, NOW)).isFalse();
    }

    @Test
    void should_cut_again_a_cut_plug_that_came_back_on_by_its_own_power_on() {
        for (final PlugReading reading : new PlugReading[] {INIT, GEN1_RESTARTED}) {
            final PlugRules.Decision decision = during(KETTLE, in(PlugState.CUT), reading, NOW);

            assertThat(decision.command()).isEqualTo(PlugRules.Command.OFF);
            assertThat(decision.afterPowerOn()).isTrue();
            assertThat(decision.next().state()).isEqualTo(PlugState.CUT);
            assertThat(PlugRules.beforeCommand(decision, NOW).state()).isEqualTo(PlugState.CUTTING);
        }
    }

    @Test
    void should_leave_a_cut_plug_switched_on_by_hand_or_without_a_source() {
        for (final PlugReading reading : new PlugReading[] {BUTTON, NO_SOURCE, GEN1_BY_HAND, GEN1_NO_UPTIME}) {
            final PlugRules.Decision decision = during(KETTLE, in(PlugState.CUT), reading, NOW);

            assertThat(decision.command()).isNull();
            assertThat(decision.next().state()).isEqualTo(PlugState.BY_HAND);
        }
    }

    //an off not confirmed is sent again whatever switched the plug on; only a power-on is logged as one
    @Test
    void should_cut_a_cutting_plug_read_on_whatever_its_source() {
        assertThat(during(KETTLE, in(PlugState.CUTTING), INIT, NOW).afterPowerOn()).isTrue();
        for (final PlugReading reading : new PlugReading[] {BUTTON, NO_SOURCE, GEN1_BY_HAND}) {
            final PlugRules.Decision decision = during(KETTLE, in(PlugState.CUTTING), reading, NOW);

            assertThat(decision.command()).isEqualTo(PlugRules.Command.OFF);
            assertThat(decision.afterPowerOn()).isFalse();
            assertThat(decision.next().state()).isEqualTo(PlugState.CUTTING);
        }
    }

    //an off after a power-on that the plug did not confirm waits its time as every command
    @Test
    void should_send_an_off_after_a_power_on_again_only_after_its_time() {
        final PlugHeld failed = PlugRules.afterCommand(in(PlugState.CUT).in(PlugState.CUTTING, NOW),
            PlugRules.Command.OFF, false, NOW);

        assertThat(during(KETTLE, failed, INIT, NOW.plusSeconds(30)).command()).isNull();
        assertThat(during(KETTLE, failed, INIT, NOW.plusMinutes(1)).command()).isEqualTo(PlugRules.Command.OFF);
    }

    @Test
    void should_keep_waiting_a_waiting_plug_whatever_its_source() {
        for (final PlugReading reading : new PlugReading[] {INIT, BUTTON, NO_SOURCE, GEN1_RESTARTED}) {
            final PlugRules.Decision decision = during(WASHER, in(PlugState.WAITING), reading, NOW);

            assertThat(decision.command()).isNull();
            assertThat(decision.next().state()).isEqualTo(PlugState.WAITING);
        }
    }

    @Test
    void should_switch_off_again_a_plug_off_before_that_came_back_on_by_its_own_power_on() {
        for (final PlugReading reading : new PlugReading[] {INIT, GEN1_RESTARTED}) {
            final PlugRules.Decision decision = during(WASHER, in(PlugState.OFF_BEFORE), reading, NOW);

            assertThat(decision.command()).isEqualTo(PlugRules.Command.OFF);
            assertThat(decision.afterPowerOn()).isTrue();
            assertThat(PlugRules.beforeCommand(decision, NOW).state()).isEqualTo(PlugState.OFF_BEFORE);
        }
        assertThat(during(WASHER, in(PlugState.OFF_BEFORE), OFF, NOW).command()).isNull();
        assertThat(during(WASHER, in(PlugState.OFF_BEFORE), OFF, NOW).next().state()).isEqualTo(PlugState.OFF_BEFORE);
    }

    @Test
    void should_leave_a_plug_off_before_switched_on_by_hand_or_without_a_source() {
        for (final PlugReading reading : new PlugReading[] {BUTTON, NO_SOURCE, GEN1_BY_HAND, GEN1_NO_UPTIME}) {
            final PlugRules.Decision decision = during(WASHER, in(PlugState.OFF_BEFORE), reading, NOW);

            assertThat(decision.command()).isNull();
            assertThat(decision.next().state()).isEqualTo(PlugState.BY_HAND);
        }
    }

    //an off before switched off again stays off before - never given back after the end - and counts its time from that
    //off, so a Gen1 switched on by hand afterwards is by hand, not the same power-on
    @Test
    void should_hold_a_plug_off_before_off_before_after_its_off() {
        final PlugHeld taken = PlugRules.afterCommand(in(PlugState.OFF_BEFORE), PlugRules.Command.OFF, true, NOW);
        assertThat(taken.state()).isEqualTo(PlugState.OFF_BEFORE);
        assertThat(taken.since()).isEqualTo(NOW);
        assertThat(taken.commandFailedAt()).isNull();
        assertThat(PlugRules.unread(taken, false, NOW).state()).isEqualTo(PlugState.NONE);

        final PlugReading pressed = new PlugReading(true, null, "input", Duration.ofMinutes(20));
        assertThat(during(WASHER, taken, pressed, NOW.plusMinutes(5)).next().state()).isEqualTo(PlugState.BY_HAND);

        final PlugHeld failed = PlugRules.afterCommand(in(PlugState.OFF_BEFORE), PlugRules.Command.OFF, false, NOW);
        assertThat(failed.state()).isEqualTo(PlugState.OFF_BEFORE);
        assertThat(failed.commandFailedAt()).isEqualTo(NOW);

        // an off not confirmed but taken: read off, it counts from that read as one confirmed
        final PlugHeld settled = during(WASHER, failed, OFF, NOW.plusSeconds(30)).next();
        assertThat(settled.state()).isEqualTo(PlugState.OFF_BEFORE);
        assertThat(settled.since()).isEqualTo(NOW.plusSeconds(30));
        assertThat(settled.commandFailedAt()).isNull();
        assertThat(during(WASHER, in(PlugState.OFF_BEFORE), OFF, NOW).next().since()).isEqualTo(NOW.minusHours(1));
    }

    @Test
    void should_leave_a_plug_by_hand_whatever_its_source() {
        for (final PlugReading reading : new PlugReading[] {INIT, BUTTON, NO_SOURCE, GEN1_RESTARTED, OFF}) {
            final PlugRules.Decision decision = during(KETTLE, in(PlugState.BY_HAND), reading, NOW);

            assertThat(decision.command()).isNull();
            assertThat(decision.next().state()).isEqualTo(PlugState.BY_HAND);
        }
    }

    //a plug read for the first time is decided by its output alone: an at-once one on is cut whatever switched it
    @Test
    void should_decide_a_plug_read_first_by_its_output_whatever_its_source() {
        for (final PlugReading reading : new PlugReading[] {INIT, BUTTON, NO_SOURCE}) {
            final PlugRules.Decision decision = during(KETTLE, PlugHeld.NONE, reading, NOW);

            assertThat(decision.command()).isEqualTo(PlugRules.Command.OFF);
            assertThat(decision.afterPowerOn()).isFalse();
        }
    }
}
