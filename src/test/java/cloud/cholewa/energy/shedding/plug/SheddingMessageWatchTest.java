package cloud.cholewa.energy.shedding.plug;

import cloud.cholewa.commons.notification.NotificationPublisher;
import cloud.cholewa.energy.api.model.GridStateReply;
import cloud.cholewa.energy.database.LoadSheddingEntity;
import cloud.cholewa.energy.database.LoadSheddingMessageEntity;
import cloud.cholewa.energy.database.LoadSheddingMessageRepository;
import cloud.cholewa.energy.database.LoadSheddingRepository;
import cloud.cholewa.energy.outage.GridOutageService;
import cloud.cholewa.energy.registry.Inverter;
import cloud.cholewa.energy.registry.InverterRegistry;
import cloud.cholewa.energy.shedding.LoadSheddingWatch;
import cloud.cholewa.energy.shedding.Shedding;
import cloud.cholewa.energy.shedding.oven.OvenReading;
import cloud.cholewa.energy.shedding.oven.OvenWatch;
import cloud.cholewa.energy.solax.SolaxSamples;
import cloud.cholewa.home.model.InverterBrand;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

//the messages of the load shedding (HAS-525): nothing before the told messages were read, the start with the plugs cut
//and those at work, the end once the plugs are given back - each told once, a restart repeating none, a message the
//broker did not confirm tried again, the SOLAX of the registry their subject; a load cut after its work (HAS-567)
class SheddingMessageWatchTest {

    private static final Inverter SOLAX = new Inverter(134, "SOLAX", null, InverterBrand.SOLAX, "H34B10H0000000", null,
        null, null, null);
    private static final SheddingPlug KETTLE = new SheddingPlug("KETTLE", "kettle", 2, SheddingPlug.Rule.AT_ONCE,
        null, null);
    private static final SheddingPlug WASHER = new SheddingPlug("WASHING MACHINE", "washer", 1,
        SheddingPlug.Rule.WHEN_IDLE, 5.0, Duration.ofMinutes(15));

    private final SolaxSamples.MovableClock clock = new SolaxSamples.MovableClock();
    private final LoadSheddingWatch loadSheddingWatch = mock(LoadSheddingWatch.class);
    private final SheddingPlugWatch plugWatch = mock(SheddingPlugWatch.class);
    private final InverterRegistry registry = mock(InverterRegistry.class);
    private final LoadSheddingMessageRepository repository = mock(LoadSheddingMessageRepository.class);
    private final LoadSheddingRepository episodes = mock(LoadSheddingRepository.class);
    private final GridOutageService gridOutageService = mock(GridOutageService.class);
    private final NotificationPublisher publisher = mock(NotificationPublisher.class);
    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final OvenWatch ovenWatch = mock(OvenWatch.class);
    private final SheddingMessageWatch watch = new SheddingMessageWatch(loadSheddingWatch, plugWatch, ovenWatch,
        registry, repository, episodes, gridOutageService, publisher, jsonMapper, clock);
    private final LocalDateTime since = now().minusMinutes(1);

    @BeforeEach
    void setUp() {
        when(repository.findOfLatestEpisode()).thenReturn(Flux.empty());
        when(repository.save(any())).thenAnswer(call -> Mono.just(call.getArgument(0)));
        when(publisher.publishHousehold(anyString())).thenReturn(Mono.empty());
        when(registry.of(InverterBrand.SOLAX)).thenReturn(Optional.of(SOLAX));
        when(plugWatch.decidedSince()).thenReturn(Optional.of(since));
        when(plugWatch.restoredSince(any())).thenReturn(List.of());
        when(ovenWatch.current()).thenReturn(Optional.of(new OvenReading(OvenReading.State.IDLE, since)));
        plugs(PlugState.CUT, PlugState.WAITING);
        shedding(true);
        grid(GridStateReply.LOST);
    }

    private void grid(final String state) {
        when(gridOutageService.grid()).thenReturn(new GridStateReply(state, since, null, null));
    }

    private void plugs(final PlugState kettle, final PlugState washer) {
        when(plugWatch.plugs()).thenReturn(Optional.of(List.of(
            new SheddingPlugWatch.PlugView(KETTLE, PlugHeld.stored(kettle, since)),
            new SheddingPlugWatch.PlugView(WASHER, PlugHeld.stored(washer, since)))));
    }

    private void shedding(final boolean active) {
        when(loadSheddingWatch.current()).thenReturn(Optional.of(active
            ? new Shedding(true, since, null) : new Shedding(false, null, null)));
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    //the one Mono the scheduler subscribes to again for every run
    private Mono<Void> scheduled;

    private void pass() {
        if (scheduled == null) {
            scheduled = watch.watch();
        }
        scheduled.as(StepVerifier::create).verifyComplete();
        clock.moveBy(Duration.ofSeconds(15));
    }

    private List<JsonNode> published(final int times) {
        final ArgumentCaptor<String> sent = ArgumentCaptor.forClass(String.class);
        verify(publisher, times(times)).publishHousehold(sent.capture());
        return sent.getAllValues().stream().map(jsonMapper::readTree).toList();
    }

    private List<LoadSheddingMessageEntity> stored(final int times) {
        final ArgumentCaptor<LoadSheddingMessageEntity> rows = ArgumentCaptor.forClass(LoadSheddingMessageEntity.class);
        verify(repository, times(times)).save(rows.capture());
        return rows.getAllValues();
    }

    private static LoadSheddingMessageEntity row(final LocalDateTime episode, final String event,
                                                 final List<String> devices) {
        return LoadSheddingMessageEntity.told(episode, event, devices, episode.plusMinutes(1));
    }

    @Test
    void should_tell_nothing_before_the_load_shedding_is_known() {
        when(loadSheddingWatch.current()).thenReturn(Optional.empty());

        pass();

        verify(repository, never()).findOfLatestEpisode();
        verify(publisher, never()).publishHousehold(anyString());
    }

    @Test
    void should_tell_nothing_before_the_told_messages_were_read() {
        when(repository.findOfLatestEpisode()).thenReturn(Flux.error(new IllegalStateException("database down")));

        pass();
        verify(publisher, never()).publishHousehold(anyString());

        when(repository.findOfLatestEpisode()).thenReturn(Flux.empty());
        pass();
        verify(publisher, times(2)).publishHousehold(anyString());
    }

    @Test
    void should_tell_the_start_and_the_plugs_at_work_once() {
        pass();
        pass();

        final List<JsonNode> sent = published(2);
        assertThat(sent.getFirst().get("event").asString()).isEqualTo("load shedding started");
        assertThat(sent.getFirst().get("subject").asString()).isEqualTo("SOLAX");
        assertThat(sent.getFirst().get("deviceId").asLong()).isEqualTo(134);
        assertThat(sent.getFirst().get("reminder").asInt()).isZero();
        assertThat(sent.getFirst().get("devices").values()).extracting(JsonNode::asString).containsExactly("KETTLE");
        assertThat(sent.get(1).get("event").asString()).isEqualTo("load shedding device running");
        assertThat(sent.get(1).get("devices").values()).extracting(JsonNode::asString)
            .containsExactly("WASHING MACHINE");
        assertThat(stored(2)).extracting(LoadSheddingMessageEntity::episodeStartedAt, LoadSheddingMessageEntity::event,
                LoadSheddingMessageEntity::devices)
            .containsExactly(tuple(since, "started", "KETTLE"), tuple(since, "running", "WASHING MACHINE"));
    }

    @Test
    void should_wait_for_the_plugs_to_be_decided_in_the_episode() {
        when(plugWatch.decidedSince()).thenReturn(Optional.empty());

        pass();

        verify(publisher, never()).publishHousehold(anyString());
    }

    //a start the broker did not confirm is told again, and nothing behind it is told before it
    @Test
    void should_tell_again_what_the_broker_did_not_confirm() {
        when(publisher.publishHousehold(anyString())).thenReturn(Mono.error(new IllegalStateException("no broker")));
        pass();
        verify(publisher, times(1)).publishHousehold(anyString());
        verify(repository, never()).save(any());

        when(publisher.publishHousehold(anyString())).thenReturn(Mono.empty());
        pass();

        assertThat(published(3)).extracting(node -> node.get("event").asString())
            .containsExactly("load shedding started", "load shedding started", "load shedding device running");
    }

    //a message that hangs is cut off and the pass ends
    @Test
    void should_cut_off_a_message_that_hangs() {
        when(publisher.publishHousehold(anyString())).thenReturn(Mono.never());

        StepVerifier.withVirtualTime(watch::watch)
            .thenAwait(SheddingMessageWatch.NOTICE_TIMEOUT)
            .verifyComplete();

        assertThat(watch.told().started()).isFalse();
        assertThat(SheddingMessageWatch.NOTICE_TIMEOUT.multipliedBy(2)).isLessThan(SheddingMessageWatch.LIMIT);
    }

    @Test
    void should_wait_for_the_registry_to_know_the_solax() {
        when(registry.of(InverterBrand.SOLAX)).thenReturn(Optional.empty());
        pass();
        verify(publisher, never()).publishHousehold(anyString());

        when(registry.of(InverterBrand.SOLAX)).thenReturn(Optional.of(SOLAX));
        pass();
        verify(publisher, times(2)).publishHousehold(anyString());
    }

    @Test
    void should_tell_the_end_once_the_plugs_were_given_back() {
        pass();
        shedding(false);
        grid(GridStateReply.PRESENT);
        pass();
        published(2);

        plugs(PlugState.NONE, PlugState.NONE);
        when(plugWatch.restoredSince(since)).thenReturn(List.of("KETTLE"));
        pass();
        pass();

        final JsonNode over = published(3).get(2);
        assertThat(over.get("event").asString()).isEqualTo("load shedding over");
        assertThat(over.get("devices").values()).extracting(JsonNode::asString).containsExactly("KETTLE");
        assertThat(stored(3).get(2).event()).isEqualTo("over");
    }

    //the switch turned off in an outage: the plugs come back, the grid does not - no end told
    @Test
    void should_not_tell_the_grid_back_after_a_switch_off_in_an_outage() {
        pass();
        shedding(false);
        plugs(PlugState.NONE, PlugState.NONE);
        when(plugWatch.restoredSince(since)).thenReturn(List.of("KETTLE"));
        pass();
        grid(GridStateReply.PRESENT);
        pass();

        published(2);
        assertThat(watch.told().gridBack()).isFalse();
    }

    @Test
    void should_not_tell_after_a_restart_an_end_by_the_switch() {
        shedding(false);
        plugs(PlugState.NONE, PlugState.NONE);
        when(repository.findOfLatestEpisode()).thenReturn(Flux.just(row(since, "started", List.of("KETTLE"))));
        when(episodes.findFirstByStartedAt(since)).thenReturn(Mono.just(
            LoadSheddingEntity.started(since).withId(7L).ended(now().minusMinutes(10), LoadSheddingEntity.BY_SWITCH)));

        pass();

        verify(publisher, never()).publishHousehold(anyString());
    }

    //a restart during the episode: what was told stays told, a plug found at work later is told alone
    @Test
    void should_repeat_nothing_after_a_restart_during_the_episode() {
        when(repository.findOfLatestEpisode()).thenReturn(Flux.just(row(since, "started", List.of("KETTLE")),
            row(since, "running", List.of("WASHING MACHINE"))));

        pass();
        verify(publisher, never()).publishHousehold(anyString());

        when(plugWatch.plugs()).thenReturn(Optional.of(List.of(
            new SheddingPlugWatch.PlugView(KETTLE, PlugHeld.stored(PlugState.WAITING, since)),
            new SheddingPlugWatch.PlugView(WASHER, PlugHeld.stored(PlugState.WAITING, since)))));
        pass();

        final JsonNode running = published(1).getFirst();
        assertThat(running.get("event").asString()).isEqualTo("load shedding device running");
        assertThat(running.get("devices").values()).extracting(JsonNode::asString).containsExactly("KETTLE");
    }

    //the oven read working (HAS-564): named OVEN with the loads at work, stored like a plug, told once
    @Test
    void should_tell_the_oven_working_once() {
        when(ovenWatch.current()).thenReturn(Optional.of(new OvenReading(OvenReading.State.WORKING, since)));

        pass();
        pass();

        final List<JsonNode> sent = published(2);
        assertThat(sent.getFirst().get("devices").values()).extracting(JsonNode::asString).containsExactly("KETTLE");
        assertThat(sent.get(1).get("event").asString()).isEqualTo("load shedding device running");
        assertThat(sent.get(1).get("devices").values()).extracting(JsonNode::asString)
            .containsExactly("WASHING MACHINE", "OVEN");
        assertThat(stored(2)).extracting(LoadSheddingMessageEntity::event, LoadSheddingMessageEntity::devices)
            .containsExactly(tuple("started", "KETTLE"), tuple("running", "WASHING MACHINE\nOVEN"));
    }

    //the oven not read in the episode yet: the start waits for its first reading
    @Test
    void should_wait_with_the_start_for_the_oven() {
        when(ovenWatch.current()).thenReturn(Optional.empty());
        pass();
        verify(publisher, never()).publishHousehold(anyString());

        when(ovenWatch.current()).thenReturn(Optional.of(new OvenReading(OvenReading.State.WORKING, since)));
        pass();

        assertThat(published(2)).extracting(node -> node.get("event").asString())
            .containsExactly("load shedding started", "load shedding device running");
    }

    //a restart during the episode: the oven told before the restart is not told again
    @Test
    void should_not_tell_the_oven_again_after_a_restart() {
        when(repository.findOfLatestEpisode()).thenReturn(Flux.just(row(since, "started", List.of("KETTLE")),
            row(since, "running", List.of("WASHING MACHINE", "OVEN"))));
        when(ovenWatch.current()).thenReturn(Optional.of(new OvenReading(OvenReading.State.WORKING, since)));

        pass();
        pass();

        verify(publisher, never()).publishHousehold(anyString());
    }

    //a plug told at work and cut after its work (HAS-567): one cut message with the SOLAX as subject, stored, told once
    @Test
    void should_tell_a_plug_cut_after_its_work_once() {
        pass();
        plugs(PlugState.CUT, PlugState.CUT);
        pass();
        pass();

        final JsonNode cut = published(3).get(2);
        assertThat(cut.get("event").asString()).isEqualTo("load shedding device cut");
        assertThat(cut.get("subject").asString()).isEqualTo("SOLAX");
        assertThat(cut.get("reminder").asInt()).isZero();
        assertThat(cut.get("devices").values()).extracting(JsonNode::asString).containsExactly("WASHING MACHINE");
        assertThat(stored(3).get(2)).extracting(LoadSheddingMessageEntity::event, LoadSheddingMessageEntity::devices)
            .containsExactly("cut", "WASHING MACHINE");
    }

    //a restart during the episode with the cut told: read from its row, not told again
    @Test
    void should_not_tell_a_cut_again_after_a_restart() {
        when(repository.findOfLatestEpisode()).thenReturn(Flux.just(row(since, "started", List.of("KETTLE")),
            row(since, "running", List.of("WASHING MACHINE")), row(since, "cut", List.of("WASHING MACHINE"))));
        plugs(PlugState.CUT, PlugState.CUT);

        pass();
        pass();

        verify(publisher, never()).publishHousehold(anyString());
    }

    //a restart after the end: the end told if the episode ended within LATE_AFTER, never the start again
    @Test
    void should_tell_after_a_restart_an_end_not_told_before() {
        shedding(false);
        plugs(PlugState.NONE, PlugState.NONE);
        when(repository.findOfLatestEpisode()).thenReturn(Flux.just(row(since, "started", List.of("KETTLE"))));
        when(episodes.findFirstByStartedAt(since)).thenReturn(Mono.just(
            LoadSheddingEntity.started(since).withId(7L).ended(now().minusMinutes(10), LoadSheddingEntity.BY_GRID)));

        pass();
        pass();

        final JsonNode over = published(1).getFirst();
        assertThat(over.get("event").asString()).isEqualTo("load shedding over");
        assertThat(watch.told().over()).isTrue();
    }

    @Test
    void should_not_tell_an_end_long_past_after_a_restart() {
        shedding(false);
        plugs(PlugState.NONE, PlugState.NONE);
        when(repository.findOfLatestEpisode()).thenReturn(Flux.just(row(since, "started", List.of("KETTLE"))));
        when(episodes.findFirstByStartedAt(since)).thenReturn(Mono.just(LoadSheddingEntity.started(since).withId(7L)
            .ended(now().minus(SheddingMessageWatch.LATE_AFTER).minusMinutes(1), LoadSheddingEntity.BY_GRID)));

        pass();

        verify(publisher, never()).publishHousehold(anyString());
        assertThat(watch.told()).isNull();
    }

    //a message told whose row the database did not take: stored with the next pass, never told twice
    @Test
    void should_store_again_a_message_the_database_did_not_take() {
        doReturn(Mono.error(new IllegalStateException("database down"))).when(repository).save(any());
        pass();

        doAnswer(call -> Mono.just(call.getArgument(0))).when(repository).save(any());
        pass();

        published(2);
        assertThat(stored(3)).extracting(LoadSheddingMessageEntity::event)
            .containsExactly("started", "started", "running");
    }
}
