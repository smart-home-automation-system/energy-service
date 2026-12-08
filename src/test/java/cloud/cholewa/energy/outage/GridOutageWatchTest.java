package cloud.cholewa.energy.outage;

import cloud.cholewa.commons.notification.NotificationPublisher;
import cloud.cholewa.energy.database.GridOutageEntity;
import cloud.cholewa.energy.database.GridOutageRepository;
import cloud.cholewa.energy.solax.SolaxProperties;
import cloud.cholewa.energy.solax.SolaxReading;
import cloud.cholewa.energy.solax.SolaxSamples;
import cloud.cholewa.energy.solax.SolaxState;
import cloud.cholewa.energy.solax.SolaxTracker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.atomic.AtomicLong;

import static cloud.cholewa.energy.outage.OutageSamples.eps;
import static cloud.cholewa.energy.outage.OutageSamples.present;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

//the watch of the grid (HAS-334): the open outage read after a start, the row stored before the notifications go out,
//a failed notification swallowed and tried again with the next pass (HAS-569), the pass bounded
class GridOutageWatchTest {

    private final SolaxSamples.MovableClock clock = new SolaxSamples.MovableClock();
    private final SolaxTracker solaxTracker = mock(SolaxTracker.class);
    private final GridOutageRepository repository = mock(GridOutageRepository.class);
    private final NotificationPublisher publisher = mock(NotificationPublisher.class);
    private final GridOutageWatch watch = new GridOutageWatch(solaxTracker, repository, publisher,
        OutageSamples.PROPERTIES, new SolaxProperties(Duration.ofSeconds(15), Duration.ofMinutes(1), 26.5), clock);
    private final AtomicLong ids = new AtomicLong(1);

    @BeforeEach
    void setUp() {
        when(repository.findFirstByEndedAtIsNull()).thenReturn(Mono.empty());
        when(repository.findFirstByInferredIsFalseOrderByStartedAtDesc()).thenReturn(Mono.empty());
        when(repository.save(any())).thenAnswer(call -> {
            final GridOutageEntity row = call.getArgument(0);
            return Mono.just(row.id() != null ? row : row.withId(ids.getAndIncrement()));
        });
        when(publisher.publishAlertSms(anyString())).thenReturn(Mono.empty());
        when(publisher.publishInfoSms(anyString())).thenReturn(Mono.empty());
        when(publisher.publishReminder(anyString())).thenReturn(Mono.empty());
    }

    //the SOLAX read now, then the pass
    private void pass(final SolaxReading reading) {
        when(solaxTracker.current()).thenReturn(new SolaxState(134L, reading, now(), true));
        watch.watch().as(StepVerifier::create).verifyComplete();
        clock.moveBy(Duration.ofSeconds(15));
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    @Test
    void should_open_and_close_an_outage_with_both_marked_for_an_sms() {
        pass(eps(64, -2100));
        pass(eps(64, -2100));
        pass(present(60, 0));
        pass(present(60, 0));

        verify(publisher).publishAlertSms(startsWith("Grid lost at "));
        verify(publisher).publishInfoSms(startsWith("Grid back at "));
        assertThat(watch.current().open()).isNull();
        assertThat(watch.current().presentSince()).isNotNull();
    }

    //the row of the outage that lasts is held after a restart: the grid is lost from the start of the service
    @Test
    void should_hold_the_open_outage_read_after_a_start() {
        final GridOutageEntity stored = new GridOutageEntity(7L, LocalDateTime.of(2026, 10, 31, 19, 0), null, 80.0,
            null, 60.0, now(), null);
        when(repository.findFirstByEndedAtIsNull()).thenReturn(Mono.just(stored));

        pass(eps(58, -2000));

        assertThat(watch.current().open().id()).isEqualTo(7L);
        assertThat(watch.current().open().lowestSoc()).isEqualTo(58.0);
        assertThat(GridOutageService.stateOf(watch.current(), false).state()).isEqualTo("lost");
    }

    //nothing is decided before the open outage is known - a failed read is tried again with the next pass
    @Test
    void should_decide_nothing_until_the_open_outage_is_read() {
        when(repository.findFirstByEndedAtIsNull())
            .thenReturn(Mono.error(new IllegalStateException("database down")))
            .thenReturn(Mono.empty());

        pass(eps(64, -2100));
        assertThat(watch.current().loaded()).isFalse();
        pass(eps(64, -2100));
        pass(eps(64, -2100));

        verify(publisher, times(1)).publishAlertSms(anyString());
    }

    //the alert does not wait for the database (managed, outside the house): sent once at the loss, the row it could
    //not store tried again with the next pass and its id taken when stored
    @Test
    void should_alert_without_the_database_and_store_the_row_later() {
        doReturn(Mono.error(new IllegalStateException("database down")))
            .doAnswer(call -> Mono.just(((GridOutageEntity) call.getArgument(0)).withId(9L)))
            .when(repository).save(any());

        pass(eps(64, -2100));
        pass(eps(64, -2100));
        verify(publisher, times(1)).publishAlertSms(anyString());
        assertThat(watch.current().open().id()).isNull();
        assertThat(watch.current().unsaved()).isNotNull();

        pass(eps(64, -2100));
        verify(publisher, times(1)).publishAlertSms(anyString());
        verify(repository, times(2)).save(any());
        assertThat(watch.current().open().id()).isEqualTo(9L);
        assertThat(watch.current().unsaved()).isNull();
    }

    //the outage is stored; the notification is the broker's, and its failure ends the pass like a success
    @Test
    void should_complete_the_pass_when_a_notification_fails() {
        when(publisher.publishAlertSms(anyString())).thenReturn(Mono.error(new IllegalStateException("broker down")));

        pass(eps(64, -2100));
        pass(eps(64, -2100));

        assertThat(watch.current().open()).isNotNull();
    }

    @Test
    void should_end_a_pass_that_never_completes_at_its_bound() {
        when(solaxTracker.current()).thenReturn(new SolaxState(134L, eps(64, -2100), now(), true));
        doReturn(Mono.never()).when(repository).findFirstByEndedAtIsNull();

        StepVerifier.withVirtualTime(watch::watch)
            .expectSubscription()
            .expectNoEvent(GridOutageWatch.LIMIT.minusSeconds(1))
            .thenAwait(Duration.ofSeconds(1))
            .verifyComplete();
    }

    //HAS-569: an alert of the loss the broker did not confirm is tried again with every pass - one attempt a pass,
    //never a burst - and sent once more after it came back; the row stored as told then
    @Test
    void should_alert_the_loss_again_with_every_pass_until_the_broker_confirms_it() {
        when(publisher.publishAlertSms(anyString()))
            .thenReturn(Mono.error(new IllegalStateException("broker down")))
            .thenReturn(Mono.error(new IllegalStateException("broker down")))
            .thenReturn(Mono.empty());

        pass(eps(64, -2100));
        pass(eps(64, -2100));
        pass(eps(64, -2100));
        assertThat(watch.current().open().lossTold()).isFalse();
        pass(eps(64, -2100));
        pass(eps(64, -2100));

        verify(publisher, times(3)).publishAlertSms(startsWith("Grid lost at "));
        assertThat(watch.current().open().lossTold()).isTrue();
        verify(repository, atLeastOnce()).save(argThat(GridOutageEntity::lossTold));
    }

    //the reminder of 2026-11-30: the broker not up yet, the reminder stays due and the next pass sends it once
    @Test
    void should_send_a_reminder_the_broker_did_not_confirm_with_the_next_pass_once() {
        final LocalDateTime startedAt = now().minusHours(2);
        when(repository.findFirstByEndedAtIsNull()).thenReturn(Mono.just(new GridOutageEntity(7L, startedAt, null,
            80.0, null, 60.0, now().minusHours(1), null)));
        when(publisher.publishReminder(anyString()))
            .thenReturn(Mono.error(new IllegalStateException("broker down")))
            .thenReturn(Mono.empty());

        pass(eps(58, -2000));
        final LocalDateTime toldAt = now().truncatedTo(ChronoUnit.MICROS);
        pass(eps(58, -2000));
        pass(eps(58, -2000));

        verify(publisher, times(2)).publishReminder(startsWith("Grid still lost since "));
        assertThat(watch.current().open().lastRemindedAt()).isEqualTo(toldAt);
        verify(repository).save(argThat(row -> toldAt.equals(row.lastRemindedAt())));
    }

    //a low battery the broker did not confirm is tried again with the next pass, then told once
    @Test
    void should_alert_a_low_battery_again_until_the_broker_confirms_it() {
        when(repository.findFirstByEndedAtIsNull()).thenReturn(Mono.just(new GridOutageEntity(7L, now().minusHours(2),
            null, 80.0, null, 25.0, now(), null)));
        when(publisher.publishAlertSms(anyString()))
            .thenReturn(Mono.error(new IllegalStateException("broker down")))
            .thenReturn(Mono.empty());

        pass(eps(19, -2000));
        assertThat(watch.current().open().lowSocAlertedAt()).isNull();
        pass(eps(19, -2000));
        pass(eps(18, -2000));

        verify(publisher, times(2)).publishAlertSms(startsWith("Battery low"));
        assertThat(watch.current().open().lowSocAlertedAt()).isNotNull();
    }

    //a return the broker did not confirm is told with the next pass, once, and its row stored as told
    @Test
    void should_tell_the_return_again_until_the_broker_confirms_it() {
        when(publisher.publishInfoSms(anyString()))
            .thenReturn(Mono.error(new IllegalStateException("broker down")))
            .thenReturn(Mono.empty());

        pass(eps(64, -2100));
        pass(eps(64, -2100));
        pass(present(60, 0));
        pass(present(60, 0));
        assertThat(watch.current().untoldEnd()).isNotNull();
        pass(present(60, 0));
        pass(present(60, 0));

        verify(publisher, times(2)).publishInfoSms(startsWith("Grid back at "));
        assertThat(watch.current().untoldEnd()).isNull();
        verify(repository).save(argThat(row -> row.endedAt() != null && row.endTold() && row.id() == 1L));
    }

    //a restart before the return was told: the latest live row, closed with its return not told, is told once
    @Test
    void should_tell_a_return_not_told_before_a_start() {
        final GridOutageEntity end = GridOutageEntity.opened(now().minusHours(1), 70.0, now().minusHours(1))
            .withLossTold(now().minusHours(1)).closed(now().minusMinutes(1), 50.0).withId(7L);
        when(repository.findFirstByInferredIsFalseOrderByStartedAtDesc()).thenReturn(Mono.just(end));

        pass(present(50, 0));
        pass(present(50, 0));

        verify(publisher, times(1)).publishInfoSms(startsWith("Grid back at "));
        verify(repository).save(end.withEndTold());
    }

    //the latest live row told whole: nothing to tell after a start
    @Test
    void should_tell_nothing_after_a_start_when_the_latest_return_was_told() {
        final GridOutageEntity end = new GridOutageEntity(7L, now().minusHours(1), now().minusMinutes(1), 70.0, 50.0,
            50.0, now().minusHours(1), null);
        when(repository.findFirstByInferredIsFalseOrderByStartedAtDesc()).thenReturn(Mono.just(end));

        pass(present(50, 0));

        verify(publisher, never()).publishInfoSms(anyString());
        assertThat(watch.current().untoldEnd()).isNull();
    }

    //a broker that takes the connection and never confirms: the low battery and the reminder, both due, time out within
    //the bound and the row of the pass is still stored before it ends (HAS-569)
    @Test
    void should_store_the_row_within_the_bound_while_the_broker_never_confirms() {
        when(repository.findFirstByEndedAtIsNull()).thenReturn(Mono.just(new GridOutageEntity(7L, now().minusHours(2),
            null, 80.0, null, 25.0, now().minusHours(1), null)));
        when(publisher.publishAlertSms(anyString())).thenReturn(Mono.never());
        when(publisher.publishReminder(anyString())).thenReturn(Mono.never());
        when(solaxTracker.current()).thenReturn(new SolaxState(134L, eps(19, -2000), now(), true));

        StepVerifier.withVirtualTime(watch::watch)
            .expectSubscription()
            .thenAwait(GridOutageWatch.NOTICE_TIMEOUT.multipliedBy(2))
            .verifyComplete();

        verify(repository).save(argThat(row -> row.lowestSoc() == 19.0 && row.lowSocAlertedAt() == null));
    }
}
