package cloud.cholewa.energy.shedding.plug;

import cloud.cholewa.home.model.HouseholdEvent;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

//what the household is told of the load shedding (HAS-525)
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

    @Test
    void should_tell_nothing_without_an_episode() {
        assertThat(MessageRules.due(null, true, SINCE, PLUGS, List.of(), NOW)).isEmpty();
    }

    //the plugs not decided in this episode yet - another episode decided, or none
    @Test
    void should_wait_with_the_start_for_a_whole_pass_of_the_plugs_in_the_episode() {
        assertThat(MessageRules.due(ToldEpisode.of(SINCE), true, null, PLUGS, List.of(), NOW)).isEmpty();
        assertThat(MessageRules.due(ToldEpisode.of(SINCE), true, SINCE.minusHours(5), PLUGS, List.of(), NOW)).isEmpty();
    }

    @Test
    void should_tell_the_start_with_the_plugs_cut_and_those_at_work() {
        assertThat(MessageRules.due(ToldEpisode.of(SINCE), true, SINCE, PLUGS, List.of(), NOW)).containsExactly(
            new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_STARTED, List.of("KETTLE", "IRON"), SINCE),
            new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_DEVICE_RUNNING, List.of("WASHING MACHINE",
                "DRYER MACHINE"), NOW));
    }

    @Test
    void should_tell_the_start_with_no_plug_cut_and_nothing_at_work() {
        assertThat(MessageRules.due(ToldEpisode.of(SINCE), true, SINCE, List.of(plug("COFFEE", PlugState.OFF_BEFORE)),
            List.of(), NOW)).containsExactly(new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_STARTED, List.of(), SINCE));
    }

    //a plug unreachable at the start and found at work later is told alone; one told is never told again
    @Test
    void should_tell_each_plug_at_work_once_an_episode() {
        final ToldEpisode told = new ToldEpisode(SINCE, null, false, true, Set.of("WASHING MACHINE"), false);

        assertThat(MessageRules.due(told, true, SINCE, PLUGS, List.of(), NOW)).containsExactly(
            new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_DEVICE_RUNNING, List.of("DRYER MACHINE"), NOW));
        assertThat(MessageRules.due(new ToldEpisode(SINCE, null, false, true, Set.of("WASHING MACHINE", "DRYER MACHINE"),
            false), true, null, PLUGS, List.of(), NOW)).isEmpty();
    }

    @Test
    void should_tell_the_end_once_no_plug_is_the_services() {
        final ToldEpisode ended = new ToldEpisode(SINCE, NOW, true, true, Set.of(), false);
        final List<SheddingPlugWatch.PlugView> given = List.of(plug("KETTLE", PlugState.NONE),
            plug("WASHING MACHINE", PlugState.NONE));

        assertThat(MessageRules.due(ended, false, SINCE, PLUGS, List.of("KETTLE"), NOW.plusMinutes(1))).isEmpty();
        assertThat(MessageRules.due(ended, false, SINCE, given, List.of("KETTLE", "WASHING MACHINE"),
            NOW.plusMinutes(1))).containsExactly(new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_OVER,
            List.of("KETTLE", "WASHING MACHINE"), NOW));
    }

    //a plug that does not answer after the end holds the end back for OVER_AFTER, not longer
    @Test
    void should_tell_the_end_after_its_time_with_a_plug_still_cut() {
        final ToldEpisode ended = new ToldEpisode(SINCE, NOW, true, true, Set.of(), false);
        final LocalDateTime later = NOW.plus(MessageRules.OVER_AFTER);

        assertThat(MessageRules.due(ended, false, SINCE, PLUGS, List.of("WASHING MACHINE"), later.minusSeconds(1)))
            .isEmpty();
        assertThat(MessageRules.due(ended, false, SINCE, PLUGS, List.of("WASHING MACHINE"), later)).containsExactly(
            new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_OVER, List.of("WASHING MACHINE"), NOW));
        assertThat(MessageRules.OVER_AFTER).isEqualTo(Duration.ofMinutes(5));
    }

    @Test
    void should_never_tell_an_end_without_its_start_nor_twice() {
        final List<SheddingPlugWatch.PlugView> given = List.of(plug("KETTLE", PlugState.NONE));

        assertThat(MessageRules.due(new ToldEpisode(SINCE, NOW, true, false, Set.of(), false), false, SINCE, given,
            List.of(), NOW.plusHours(1))).isEmpty();
        assertThat(MessageRules.due(new ToldEpisode(SINCE, NOW, true, true, Set.of(), true), false, SINCE, given,
            List.of(), NOW.plusHours(1))).isEmpty();
        assertThat(MessageRules.due(new ToldEpisode(SINCE, null, false, true, Set.of(), false), false, SINCE, given,
            List.of(), NOW.plusHours(1))).isEmpty();
    }

    //the switch turned off in an outage: the house still on the battery, nobody told the grid is back
    @Test
    void should_not_tell_an_end_with_the_grid_not_back() {
        assertThat(MessageRules.due(new ToldEpisode(SINCE, NOW, false, true, Set.of(), false), false, SINCE,
            List.of(plug("KETTLE", PlugState.NONE)), List.of("KETTLE"), NOW.plusHours(1))).isEmpty();
    }

    //the SDK takes at most 20 names
    @Test
    void should_name_at_most_twenty_plugs() {
        final List<SheddingPlugWatch.PlugView> many = IntStream.rangeClosed(1, 25)
            .mapToObj(i -> plug("PLUG " + i, PlugState.CUT))
            .toList();

        assertThat(MessageRules.due(ToldEpisode.of(SINCE), true, SINCE, many, List.of(), NOW).getFirst().devices())
            .hasSize(MessageRules.MAX_DEVICES);
    }
}
