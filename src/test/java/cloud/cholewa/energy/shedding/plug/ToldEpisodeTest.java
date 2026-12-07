package cloud.cholewa.energy.shedding.plug;

import cloud.cholewa.energy.database.LoadSheddingMessageEntity;
import cloud.cholewa.home.model.HouseholdEvent;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

//what was told of an episode (HAS-525), the loads cut after their work among it (HAS-567) - in memory and from its rows
class ToldEpisodeTest {

    private static final LocalDateTime SINCE = LocalDateTime.of(2026, 12, 7, 12, 0);

    private static LoadSheddingMessageEntity row(final String event, final List<String> devices) {
        return LoadSheddingMessageEntity.told(SINCE, event, devices, SINCE.plusMinutes(1));
    }

    @Test
    void should_read_every_message_of_its_rows() {
        final ToldEpisode told = ToldEpisode.of(List.of(
            row(LoadSheddingMessageEntity.STARTED, List.of("KETTLE")),
            row(LoadSheddingMessageEntity.RUNNING, List.of("COFFEE", "DRYER MACHINE")),
            row(LoadSheddingMessageEntity.CUT, List.of("COFFEE")),
            row(LoadSheddingMessageEntity.CUT, List.of("DRYER MACHINE"))));

        assertThat(told.since()).isEqualTo(SINCE);
        assertThat(told.started()).isTrue();
        assertThat(told.running()).containsExactlyInAnyOrder("COFFEE", "DRYER MACHINE");
        assertThat(told.cut()).containsExactlyInAnyOrder("COFFEE", "DRYER MACHINE");
        assertThat(told.over()).isFalse();
        assertThat(ToldEpisode.of(List.of(row(LoadSheddingMessageEntity.OVER, List.of()))).over()).isTrue();
    }

    @Test
    void should_refuse_a_row_not_of_the_load_shedding() {
        final List<LoadSheddingMessageEntity> rows = List.of(row("reminder", List.of()));

        assertThatThrownBy(() -> ToldEpisode.of(rows)).isInstanceOf(IllegalStateException.class);
    }

    //a cut is never read as the end
    @Test
    void should_hold_a_cut_told_apart_from_the_end() {
        final ToldEpisode told = ToldEpisode.of(SINCE)
            .told(new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_DEVICE_CUT, List.of("COFFEE"), SINCE));

        assertThat(told.cut()).containsExactly("COFFEE");
        assertThat(told.over()).isFalse();
        assertThat(told.told(new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_OVER, List.of(), SINCE)).over()).isTrue();
    }

    @Test
    void should_refuse_a_message_not_of_the_load_shedding() {
        final ToldEpisode told = ToldEpisode.of(SINCE);
        final SheddingMessage message = new SheddingMessage(HouseholdEvent.APPLIANCE_FINISHED, List.of(), SINCE);

        assertThatThrownBy(() -> told.told(message)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_store_a_cut_by_its_wire_name() {
        assertThat(new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_DEVICE_CUT, List.of(), SINCE).wire())
            .isEqualTo("cut");
    }
}
