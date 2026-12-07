package cloud.cholewa.energy.shedding.plug;

import cloud.cholewa.energy.shedding.oven.OvenReading.State;
import cloud.cholewa.home.model.HouseholdEvent;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

//what the household is told of the load shedding (HAS-525), the oven among the loads at work (HAS-564), the loads cut
//after their work (HAS-567)
class MessageRulesTest {

    private static final LocalDateTime SINCE = LocalDateTime.of(2026, 11, 29, 12, 0);
    private static final LocalDateTime NOW = SINCE.plusMinutes(1);

    private static SheddingPlugWatch.PlugView plug(final String name, final PlugState state) {
        return new SheddingPlugWatch.PlugView(new SheddingPlug(name, name.toLowerCase(), 2, SheddingPlug.Rule.AT_ONCE,
            null, null), PlugHeld.stored(state, SINCE));
    }

    private static final List<SheddingPlugWatch.PlugView> PLUGS = List.of(
        plug("KETTLE", PlugState.CUT),
        plug("IRON", PlugState.CUTTING),
        plug("COFFEE", PlugState.OFF_BEFORE),
        plug("WASHING MACHINE", PlugState.WAITING),
        plug("DRYER MACHINE", PlugState.WAITING),
        plug("SAUNA PREHEAT", PlugState.NONE),
        plug("DISHWASHER", PlugState.BY_HAND));

    //the oven read idle in the episode
    private static List<SheddingMessage> due(final ToldEpisode episode, final boolean active,
                                             final LocalDateTime decidedSince,
                                             final List<SheddingPlugWatch.PlugView> plugs,
                                             final List<String> restored, final LocalDateTime now) {
        return MessageRules.due(episode, active, decidedSince, plugs, State.IDLE, restored, now);
    }

    @Test
    void should_tell_nothing_without_an_episode() {
        assertThat(due(null, true, SINCE, PLUGS, List.of(), NOW)).isEmpty();
    }

    //the plugs not decided in this episode yet - another episode decided, or none
    @Test
    void should_wait_with_the_start_for_a_whole_pass_of_the_plugs_in_the_episode() {
        assertThat(due(ToldEpisode.of(SINCE), true, null, PLUGS, List.of(), NOW)).isEmpty();
        assertThat(due(ToldEpisode.of(SINCE), true, SINCE.minusHours(5), PLUGS, List.of(), NOW)).isEmpty();
    }

    @Test
    void should_tell_the_start_with_the_plugs_cut_and_those_at_work() {
        assertThat(due(ToldEpisode.of(SINCE), true, SINCE, PLUGS, List.of(), NOW)).containsExactly(
            new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_STARTED, List.of("KETTLE", "IRON"), SINCE),
            new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_DEVICE_RUNNING, List.of("WASHING MACHINE",
                "DRYER MACHINE"), NOW));
    }

    @Test
    void should_tell_the_start_with_no_plug_cut_and_nothing_at_work() {
        assertThat(due(ToldEpisode.of(SINCE), true, SINCE, List.of(plug("COFFEE", PlugState.OFF_BEFORE)),
            List.of(), NOW)).containsExactly(new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_STARTED, List.of(), SINCE));
    }

    //a plug unreachable at the start and found at work later is told alone; one told is never told again
    @Test
    void should_tell_each_plug_at_work_once_an_episode() {
        final ToldEpisode told = new ToldEpisode(SINCE, null, false, true, Set.of("WASHING MACHINE"), Set.of(),
            false);

        assertThat(due(told, true, SINCE, PLUGS, List.of(), NOW)).containsExactly(
            new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_DEVICE_RUNNING, List.of("DRYER MACHINE"), NOW));
        assertThat(due(new ToldEpisode(SINCE, null, false, true, Set.of("WASHING MACHINE", "DRYER MACHINE"),
            Set.of(), false), true, null, PLUGS, List.of(), NOW)).isEmpty();
    }

    @Test
    void should_tell_the_end_once_no_plug_is_the_services() {
        final ToldEpisode ended = new ToldEpisode(SINCE, NOW, true, true, Set.of(), Set.of(), false);
        final List<SheddingPlugWatch.PlugView> given = List.of(plug("KETTLE", PlugState.NONE),
            plug("WASHING MACHINE", PlugState.NONE));

        assertThat(due(ended, false, SINCE, PLUGS, List.of("KETTLE"), NOW.plusMinutes(1))).isEmpty();
        assertThat(due(ended, false, SINCE, given, List.of("KETTLE", "WASHING MACHINE"),
            NOW.plusMinutes(1))).containsExactly(new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_OVER,
            List.of("KETTLE", "WASHING MACHINE"), NOW));
    }

    //a plug that does not answer after the end holds the end back for OVER_AFTER, not longer
    @Test
    void should_tell_the_end_after_its_time_with_a_plug_still_cut() {
        final ToldEpisode ended = new ToldEpisode(SINCE, NOW, true, true, Set.of(), Set.of(), false);
        final LocalDateTime later = NOW.plus(MessageRules.OVER_AFTER);

        assertThat(due(ended, false, SINCE, PLUGS, List.of("WASHING MACHINE"), later.minusSeconds(1)))
            .isEmpty();
        assertThat(due(ended, false, SINCE, PLUGS, List.of("WASHING MACHINE"), later)).containsExactly(
            new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_OVER, List.of("WASHING MACHINE"), NOW));
        assertThat(MessageRules.OVER_AFTER.toMinutes()).isEqualTo(5);
    }

    @Test
    void should_never_tell_an_end_without_its_start_nor_twice() {
        final List<SheddingPlugWatch.PlugView> given = List.of(plug("KETTLE", PlugState.NONE));

        assertThat(due(new ToldEpisode(SINCE, NOW, true, false, Set.of(), Set.of(), false), false, SINCE, given,
            List.of(), NOW.plusHours(1))).isEmpty();
        assertThat(due(new ToldEpisode(SINCE, NOW, true, true, Set.of(), Set.of(), true), false, SINCE, given,
            List.of(), NOW.plusHours(1))).isEmpty();
        assertThat(due(new ToldEpisode(SINCE, null, false, true, Set.of(), Set.of(), false), false, SINCE, given,
            List.of(), NOW.plusHours(1))).isEmpty();
    }

    //the switch turned off in an outage: the house still on the battery, nobody told the grid is back
    @Test
    void should_not_tell_an_end_with_the_grid_not_back() {
        assertThat(due(new ToldEpisode(SINCE, NOW, false, true, Set.of(), Set.of(), false), false, SINCE,
            List.of(plug("KETTLE", PlugState.NONE)), List.of("KETTLE"), NOW.plusHours(1))).isEmpty();
    }

    //the SDK takes at most 20 names
    @Test
    void should_name_at_most_twenty_plugs() {
        final List<SheddingPlugWatch.PlugView> many = IntStream.rangeClosed(1, 25)
            .mapToObj(i -> plug("PLUG " + i, PlugState.CUT))
            .toList();

        assertThat(due(ToldEpisode.of(SINCE), true, SINCE, many, List.of(), NOW).getFirst().devices())
            .hasSize(MessageRules.MAX_DEVICES);
    }

    //working at the start: in the first running message after the start, never in the start itself
    @Test
    void should_tell_the_oven_working_at_the_start_after_the_start() {
        assertThat(MessageRules.due(ToldEpisode.of(SINCE), true, SINCE, PLUGS, State.WORKING, List.of(), NOW))
            .containsExactly(
                new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_STARTED, List.of("KETTLE", "IRON"), SINCE),
                new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_DEVICE_RUNNING, List.of("WASHING MACHINE",
                    "DRYER MACHINE", "OVEN"), NOW));
        assertThat(MessageRules.due(ToldEpisode.of(SINCE), true, SINCE, List.of(plug("KETTLE", PlugState.CUT)),
            State.WORKING, List.of(), NOW)).containsExactly(
            new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_STARTED, List.of("KETTLE"), SINCE),
            new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_DEVICE_RUNNING, List.of("OVEN"), NOW));
    }

    //the oven not read in the episode yet: the start waits for it, at most OVEN_WAIT after the start of the episode
    @Test
    void should_wait_with_the_start_for_the_first_reading_of_the_oven() {
        final LocalDateTime late = SINCE.plus(MessageRules.OVEN_WAIT);

        assertThat(MessageRules.due(ToldEpisode.of(SINCE), true, SINCE, PLUGS, null, List.of(), late.minusSeconds(1)))
            .isEmpty();
        assertThat(MessageRules.due(ToldEpisode.of(SINCE), true, SINCE, PLUGS, null, List.of(), late)).containsExactly(
            new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_STARTED, List.of("KETTLE", "IRON"), SINCE),
            new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_DEVICE_RUNNING, List.of("WASHING MACHINE",
                "DRYER MACHINE"), late));
        assertThat(MessageRules.due(ToldEpisode.of(SINCE), true, SINCE, PLUGS, State.UNKNOWN, List.of(), NOW))
            .extracting(SheddingMessage::event)
            .containsExactly(HouseholdEvent.LOAD_SHEDDING_STARTED, HouseholdEvent.LOAD_SHEDDING_DEVICE_RUNNING);
        assertThat(MessageRules.OVEN_WAIT.toMinutes()).isEqualTo(2);
    }

    //the plugs not decided yet - nothing before the start, the oven neither
    @Test
    void should_never_tell_the_oven_before_the_start() {
        assertThat(MessageRules.due(ToldEpisode.of(SINCE), true, null, PLUGS, State.WORKING, List.of(), NOW))
            .isEmpty();
    }

    //found working later: alone, the plugs told before not told again
    @Test
    void should_tell_the_oven_working_later() {
        final ToldEpisode told = new ToldEpisode(SINCE, null, false, true,
            Set.of("WASHING MACHINE", "DRYER MACHINE"), Set.of(), false);

        assertThat(MessageRules.due(told, true, SINCE, PLUGS, State.WORKING, List.of(), NOW)).containsExactly(
            new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_DEVICE_RUNNING, List.of("OVEN"), NOW));
    }

    @Test
    void should_never_tell_the_oven_twice_an_episode() {
        final ToldEpisode told = new ToldEpisode(SINCE, null, false, true,
            Set.of("WASHING MACHINE", "DRYER MACHINE", "OVEN"), Set.of(), false);

        assertThat(MessageRules.due(told, true, SINCE, PLUGS, State.WORKING, List.of(), NOW)).isEmpty();
    }

    //idle, unknown - never read as working nor as off - and not read in the episode tell nothing
    @Test
    void should_tell_nothing_of_the_oven_idle_unknown_or_not_read() {
        final ToldEpisode told = new ToldEpisode(SINCE, null, false, true,
            Set.of("WASHING MACHINE", "DRYER MACHINE"), Set.of(), false);

        assertThat(MessageRules.due(told, true, SINCE, PLUGS, State.IDLE, List.of(), NOW)).isEmpty();
        assertThat(MessageRules.due(told, true, SINCE, PLUGS, State.UNKNOWN, List.of(), NOW)).isEmpty();
        assertThat(MessageRules.due(told, true, SINCE, PLUGS, null, List.of(), NOW)).isEmpty();
    }

    //after the end only the end is told - a reading of the episode that stays is not a load at work
    @Test
    void should_never_tell_the_oven_after_the_end() {
        final ToldEpisode ended = new ToldEpisode(SINCE, NOW, true, true, Set.of(), Set.of(), false);
        final List<SheddingPlugWatch.PlugView> given = List.of(plug("KETTLE", PlugState.NONE));

        assertThat(MessageRules.due(ended, false, SINCE, given, State.WORKING, List.of("KETTLE"), NOW.plusMinutes(1)))
            .containsExactly(new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_OVER, List.of("KETTLE"), NOW));
        assertThat(MessageRules.due(new ToldEpisode(SINCE, NOW, true, true, Set.of(), Set.of(), true), false, SINCE,
            given, State.WORKING, List.of(), NOW.plusMinutes(2))).isEmpty();
    }

    //the oven is one of the at most 20 names - beyond them it waits for the next pass
    @Test
    void should_count_the_oven_among_the_twenty_names() {
        final List<SheddingPlugWatch.PlugView> many = IntStream.rangeClosed(1, 20)
            .mapToObj(i -> plug("PLUG " + i, PlugState.WAITING))
            .toList();
        final ToldEpisode told = new ToldEpisode(SINCE, null, false, true, Set.of(), Set.of(), false);

        assertThat(MessageRules.due(told, true, SINCE, many, State.WORKING, List.of(), NOW).getFirst().devices())
            .hasSize(MessageRules.MAX_DEVICES)
            .doesNotContain(MessageRules.OVEN);
    }

    //the plugs told at work and cut after it in the same pass share one message (COFFEE and DRYER MACHINE at 15:33 on
    //2026-11-30); one told cut is never told again
    @Test
    void should_tell_the_plugs_at_work_cut_after_it_once_an_episode() {
        final List<SheddingPlugWatch.PlugView> cut = List.of(
            plug("COFFEE", PlugState.CUT),
            plug("DRYER MACHINE", PlugState.CUT),
            plug("WASHING MACHINE", PlugState.WAITING));
        final ToldEpisode told = new ToldEpisode(SINCE, null, false, true,
            Set.of("COFFEE", "DRYER MACHINE", "WASHING MACHINE"), Set.of(), false);

        assertThat(due(told, true, SINCE, cut, List.of(), NOW)).containsExactly(
            new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_DEVICE_CUT, List.of("COFFEE", "DRYER MACHINE"), NOW));
        assertThat(due(new ToldEpisode(SINCE, null, false, true, Set.of("COFFEE", "DRYER MACHINE", "WASHING MACHINE"),
            Set.of("COFFEE", "DRYER MACHINE"), false), true, SINCE, cut, List.of(), NOW)).isEmpty();
    }

    //a plug cut later is told alone, the ones told before not again
    @Test
    void should_tell_a_plug_cut_later_alone() {
        final ToldEpisode told = new ToldEpisode(SINCE, null, false, true, Set.of("COFFEE", "DRYER MACHINE"),
            Set.of("COFFEE"), false);

        assertThat(due(told, true, SINCE, List.of(plug("COFFEE", PlugState.CUT), plug("DRYER MACHINE", PlugState.CUT)),
            List.of(), NOW)).containsExactly(
            new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_DEVICE_CUT, List.of("DRYER MACHINE"), NOW));
    }

    //a plug found at work and one told at work cut in the same pass: the running message first
    @Test
    void should_tell_the_cut_after_the_plugs_at_work() {
        final ToldEpisode told = new ToldEpisode(SINCE, null, false, true, Set.of("WASHING MACHINE"), Set.of(), false);

        assertThat(due(told, true, SINCE, List.of(plug("WASHING MACHINE", PlugState.CUT),
            plug("DRYER MACHINE", PlugState.WAITING)), List.of(), NOW)).containsExactly(
            new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_DEVICE_RUNNING, List.of("DRYER MACHINE"), NOW),
            new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_DEVICE_CUT, List.of("WASHING MACHINE"), NOW));
    }

    //cut at once (the start names it), the off not confirmed yet, switched by hand: no cut message
    @Test
    void should_not_tell_a_plug_cut_at_once_not_confirmed_or_by_hand() {
        final ToldEpisode told = new ToldEpisode(SINCE, null, false, true, Set.of("WASHING MACHINE", "DRYER MACHINE"),
            Set.of(), false);

        assertThat(due(told, true, SINCE, List.of(plug("KETTLE", PlugState.CUT),
            plug("WASHING MACHINE", PlugState.CUTTING), plug("DRYER MACHINE", PlugState.BY_HAND)), List.of(), NOW))
            .isEmpty();
    }

    //after the end only the end is told, never a plug cut
    @Test
    void should_never_tell_a_cut_after_the_end() {
        final ToldEpisode ended = new ToldEpisode(SINCE, NOW, true, true, Set.of("WASHING MACHINE"), Set.of(), false);
        final List<SheddingPlugWatch.PlugView> cut = List.of(plug("WASHING MACHINE", PlugState.CUT));

        assertThat(due(ended, false, SINCE, cut, List.of(), NOW.plusMinutes(1))).isEmpty();
        assertThat(due(ended, false, SINCE, cut, List.of(), NOW.plus(MessageRules.OVER_AFTER))).containsExactly(
            new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_OVER, List.of(), NOW));
    }
}
