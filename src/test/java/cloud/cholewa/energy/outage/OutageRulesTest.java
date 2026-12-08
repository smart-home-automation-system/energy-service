package cloud.cholewa.energy.outage;

import cloud.cholewa.energy.database.GridOutageEntity;
import cloud.cholewa.energy.outage.OutageRules.Decision;
import cloud.cholewa.energy.outage.OutageRules.Notice;
import cloud.cholewa.energy.outage.OutageRules.Subject;
import cloud.cholewa.energy.solax.SolaxReading;
import cloud.cholewa.energy.solax.SolaxState;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static cloud.cholewa.energy.outage.OutageSamples.CAPACITY;
import static cloud.cholewa.energy.outage.OutageSamples.PROPERTIES;
import static cloud.cholewa.energy.outage.OutageSamples.eps;
import static cloud.cholewa.energy.outage.OutageSamples.present;
import static org.assertj.core.api.Assertions.assertThat;

//the rules of an outage of the grid without I/O (HAS-334); told only once confirmed (HAS-569)
class OutageRulesTest {

    private static final LocalDateTime T0 = LocalDateTime.of(2026, 10, 31, 19, 42);

    private GridWatch watch = GridWatch.loaded(null);

    //one reading of the SOLAX 15 s after the previous one, decided at the time it came; the held state moves on as if
    //the row was stored and every notice confirmed
    private Decision read(final int step, final SolaxReading reading) {
        final LocalDateTime at = T0.plusSeconds(15L * step);
        return at(at, new SolaxState(134L, reading, at, true));
    }

    //a pass whose notices the broker did not confirm (HAS-569): the decision held, nothing told
    private Decision unconfirmed(final int step, final SolaxReading reading) {
        final LocalDateTime at = T0.plusSeconds(15L * step);
        final Decision decision = OutageRules.decide(watch, new SolaxState(134L, reading, at, true), at, PROPERTIES,
            CAPACITY);
        watch = decision.next();
        return decision;
    }

    private Decision at(final LocalDateTime now, final SolaxState solax) {
        final Decision decision = OutageRules.decide(watch, solax, now, PROPERTIES, CAPACITY);
        watch = decision.next();
        decision.notices().forEach(notice -> watch = OutageRules.told(watch, notice, now));
        return decision;
    }

    @Test
    void should_not_open_an_outage_on_one_reading_of_eps() {
        final Decision decision = read(0, eps(64, -2100));

        assertThat(decision.row()).isNull();
        assertThat(decision.notices()).isEmpty();
        assertThat(decision.next().open()).isNull();
    }

    //two in a row: the outage starts at the first of them, an alert by SMS with the battery and the time left
    @Test
    void should_open_an_outage_on_the_second_reading_of_eps() {
        read(0, eps(64, -2100));
        final Decision decision = read(1, eps(64, -2100));

        assertThat(decision.row()).isEqualTo(new GridOutageEntity(null, T0, null, 64.0, null, 64.0,
            T0.plusSeconds(15), null, false, false, false));
        assertThat(decision.notices()).containsExactly(new Notice(Subject.LOSS, T0,
            "Grid lost at 19:42 - the house runs on the battery: 64 %, about 6 h 49 min left at 2.1 kW."));
    }

    //lost with the battery low already: the alert of the loss tells it, no second SMS for the low battery
    @Test
    void should_not_alert_a_low_battery_again_when_it_was_low_at_the_loss() {
        read(0, eps(15, -2000));
        final Decision opened = read(1, eps(15, -2000));
        final Decision later = read(2, eps(14, -2000));

        assertThat(opened.notices()).extracting(Notice::subject).containsExactly(Subject.LOSS_LOW_SOC);
        assertThat(watch.open().lowSocAlertedAt()).isEqualTo(T0.plusSeconds(15));
        assertThat(later.notices()).isEmpty();
    }

    //a reading that does not change counts once, whatever the passes
    @Test
    void should_count_one_reading_once() {
        read(0, eps(64, -2100));

        final Decision decision = at(T0.plusSeconds(15), new SolaxState(134L, eps(64, -2100), T0, true));

        assertThat(decision.row()).isNull();
        assertThat(decision.next().streak()).isEqualTo(1);
    }

    //a phase back, or a voltage not known, breaks the streak: the loss needs two readings that say so in a row
    @Test
    void should_start_again_when_a_reading_says_neither() {
        read(0, eps(64, -2100));
        read(1, OutageSamples.reading(2, 230.0, 0.0, 230.0, 64.0, -2100.0));
        final Decision decision = read(2, eps(64, -2100));

        assertThat(decision.row()).isNull();
        assertThat(decision.next().streakSince()).isEqualTo(T0.plusSeconds(30));
    }

    @Test
    void should_keep_the_lowest_state_of_charge_while_it_lasts() {
        read(0, eps(64, -2100));
        read(1, eps(64, -2100));
        read(2, eps(61, -2100));
        final Decision decision = read(3, eps(62, -2100));

        assertThat(decision.row()).isNull();
        assertThat(decision.next().open().lowestSoc()).isEqualTo(61.0);
    }

    //below energy.outage.low-soc one alert more by SMS, once an outage
    @Test
    void should_alert_a_low_battery_once() {
        read(0, eps(22, -2000));
        read(1, eps(22, -2000));
        final Decision low = read(2, eps(19, -2000));
        final Decision lower = read(3, eps(18, -2000));

        assertThat(low.notices()).containsExactly(new Notice(Subject.LOW_SOC, T0,
            "Battery low, the grid lost since 19:42: 19 %, about 1 h 12 min left at 2.0 kW - the house goes dark at 10 %."));
        assertThat(watch.unsaved().lowSocAlertedAt()).isEqualTo(T0.plusSeconds(30));
        assertThat(lower.notices()).isEmpty();
    }

    //every energy.outage.reminder-every from the last notification, not by SMS, with the newest reading
    @Test
    void should_remind_every_hour_while_it_lasts() {
        read(0, eps(64, -2100));
        read(1, eps(64, -2100));
        final SolaxState later = new SolaxState(134L, eps(52, -2000), T0.plusMinutes(59), true);
        at(T0.plusMinutes(59), later);

        final Decision early = at(T0.plusSeconds(15).plusMinutes(59).plusSeconds(59), later);
        final Decision reminder = at(T0.plusSeconds(15).plusHours(1), later);

        assertThat(early.notices()).isEmpty();
        assertThat(reminder.notices()).containsExactly(new Notice(Subject.REMINDER, T0,
            "Grid still lost since 19:42 (1 h 0 min) - battery 52 %, about 5 h 34 min left at 2.0 kW."));
        assertThat(watch.open().lastRemindedAt()).isEqualTo(T0.plusSeconds(15).plusHours(1));
    }

    //two readings with the grid there close it at the first of them - an info by SMS
    @Test
    void should_close_the_outage_on_the_second_reading_of_the_grid() {
        read(0, eps(64, -2100));
        read(1, eps(64, -2100));
        read(2, present(41, 3000));
        final Decision decision = read(3, present(41, 3000));

        assertThat(decision.row()).isEqualTo(new GridOutageEntity(null, T0, T0.plusSeconds(30), 64.0, 41.0, 41.0,
            T0.plusSeconds(15), null, false, true, false));
        assertThat(decision.notices()).containsExactly(new Notice(Subject.RETURN, T0,
            "Grid back at 19:42 after 0 min - battery 41 %."));
        assertThat(GridOutageService.stateOf(watch, false).state()).isEqualTo("present");
        assertThat(GridOutageService.stateOf(watch, false).since()).isEqualTo(T0.plusSeconds(30));
    }

    //a restart during an outage: the row read from the database is held, and the SOLAX closes it
    @Test
    void should_close_an_outage_read_after_a_start() {
        final GridOutageEntity stored = new GridOutageEntity(7L, T0.minusHours(2), null, 80.0, null, 55.0,
            T0.minusHours(1), null);
        watch = GridWatch.loaded(stored);

        assertThat(GridOutageService.stateOf(watch, false).state()).isEqualTo("lost");
        read(0, present(50, 0));
        final Decision decision = read(1, present(50, 0));

        //the reminder of the first pass was due (an hour after the stored one)
        assertThat(decision.row()).isEqualTo(new GridOutageEntity(7L, T0.minusHours(2), T0, 80.0, 50.0, 50.0,
            T0, null, false, true, false));
        assertThat(decision.notices()).containsExactly(new Notice(Subject.RETURN, T0.minusHours(2),
            "Grid back at 19:42 after 2 h 0 min - battery 50 %."));
    }

    //an outage read after a start that still lasts: its reminder is due from the stored last notification
    @Test
    void should_remind_of_an_outage_read_after_a_start() {
        watch = GridWatch.loaded(new GridOutageEntity(7L, T0.minusHours(2), null, 80.0, null, 55.0,
            T0.minusHours(1), null));

        final Decision decision = read(0, eps(55, -1500));

        assertThat(decision.notices()).extracting(Notice::subject).containsExactly(Subject.REMINDER);
    }

    //after a start the grid is not known until two readings agree - never read as present
    @Test
    void should_know_the_grid_only_after_two_readings() {
        assertThat(GridOutageService.stateOf(watch, false).state()).isNull();
        read(0, present(80, 0));
        assertThat(GridOutageService.stateOf(watch, false).state()).isNull();
        read(1, present(80, 0));

        assertThat(GridOutageService.stateOf(watch, false).state()).isEqualTo("present");
        assertThat(GridOutageService.stateOf(watch, false).since()).isEqualTo(T0);
    }

    @Test
    void should_decide_nothing_without_a_reading() {
        final Decision decision = at(T0, new SolaxState(null, null, null, null));

        assertThat(decision.row()).isNull();
        assertThat(decision.notices()).isEmpty();
    }

    //HAS-569: the alert of the loss the broker did not confirm is not marked - due again with the next pass, worded
    //with the reading then; once told, once only, and the reminders count from the time it was told
    @Test
    void should_alert_the_loss_again_until_it_was_confirmed() {
        read(0, eps(64, -2100));
        final Decision lost = unconfirmed(1, eps(64, -2100));
        final Decision again = read(2, eps(63, -2100));
        final Decision after = read(3, eps(63, -2100));

        assertThat(lost.notices()).extracting(Notice::subject).containsExactly(Subject.LOSS);
        assertThat(watch.open().lossTold()).isTrue();
        assertThat(again.notices()).containsExactly(new Notice(Subject.LOSS, T0,
            "Grid lost at 19:42 - the house runs on the battery: 63 %, about 6 h 41 min left at 2.1 kW."));
        assertThat(after.notices()).isEmpty();
        assertThat(watch.open().lastRemindedAt()).isEqualTo(T0.plusSeconds(30));
    }

    //an outage not told yet tells neither a low battery nor a reminder: the alert of the loss carries the battery, and
    //its low battery is marked with it
    @Test
    void should_tell_a_low_battery_with_the_loss_not_confirmed_before() {
        read(0, eps(22, -2000));
        unconfirmed(1, eps(22, -2000));
        final Decision low = unconfirmed(2, eps(19, -2000));
        final Decision told = read(3, eps(19, -2000));
        final Decision after = read(4, eps(18, -2000));

        assertThat(low.notices()).extracting(Notice::subject).containsExactly(Subject.LOSS_LOW_SOC);
        assertThat(told.notices()).extracting(Notice::subject).containsExactly(Subject.LOSS_LOW_SOC);
        assertThat(watch.open().lowSocAlertedAt()).isEqualTo(T0.plusSeconds(45));
        assertThat(after.notices()).isEmpty();
    }

    //the low battery the broker did not confirm is due again with the next pass, then told once
    @Test
    void should_alert_a_low_battery_again_until_it_was_confirmed() {
        read(0, eps(22, -2000));
        read(1, eps(22, -2000));
        final Decision low = unconfirmed(2, eps(19, -2000));
        final Decision again = read(3, eps(19, -2000));
        final Decision after = read(4, eps(18, -2000));

        assertThat(low.notices()).extracting(Notice::subject).containsExactly(Subject.LOW_SOC);
        assertThat(again.notices()).extracting(Notice::subject).containsExactly(Subject.LOW_SOC);
        assertThat(after.notices()).isEmpty();
        assertThat(watch.open().lowSocAlertedAt()).isEqualTo(T0.plusSeconds(45));
    }

    //the reminder of 2026-11-30: one the broker did not confirm leaves it due, the next pass sends it once
    @Test
    void should_remind_again_with_the_next_pass_when_the_reminder_was_not_confirmed() {
        watch = GridWatch.loaded(new GridOutageEntity(7L, T0.minusHours(2), null, 80.0, null, 55.0,
            T0.minusHours(1), null));

        final Decision lost = unconfirmed(0, eps(55, -1500));
        final Decision again = read(1, eps(55, -1500));
        final Decision after = read(2, eps(55, -1500));

        assertThat(lost.notices()).extracting(Notice::subject).containsExactly(Subject.REMINDER);
        assertThat(watch.open().lastRemindedAt()).isEqualTo(T0.plusSeconds(15));
        assertThat(again.notices()).extracting(Notice::subject).containsExactly(Subject.REMINDER);
        assertThat(after.notices()).isEmpty();
    }

    //the return the broker did not confirm is told with the next pass, once, and its row marked told then
    @Test
    void should_tell_the_return_again_until_it_was_confirmed() {
        read(0, eps(64, -2100));
        read(1, eps(64, -2100));
        read(2, present(41, 3000));
        final Decision back = unconfirmed(3, present(41, 3000));
        final Decision again = read(4, present(42, 3000));
        final Decision after = read(5, present(42, 3000));

        assertThat(back.notices()).extracting(Notice::subject).containsExactly(Subject.RETURN);
        assertThat(watch.untoldEnd()).isNull();
        assertThat(watch.unsaved().endTold()).isTrue();
        assertThat(again.notices()).containsExactly(new Notice(Subject.RETURN, T0,
            "Grid back at 19:42 after 0 min - battery 42 %."));
        assertThat(after.notices()).isEmpty();
    }

    //a return not told yet is dropped by a new loss: its alert tells more
    @Test
    void should_drop_a_return_not_told_when_the_grid_is_lost_again() {
        read(0, eps(64, -2100));
        read(1, eps(64, -2100));
        read(2, present(41, 3000));
        unconfirmed(3, present(41, 3000));
        unconfirmed(4, eps(41, -2100));
        final Decision lost = read(5, eps(41, -2100));

        assertThat(lost.notices()).extracting(Notice::subject).containsExactly(Subject.LOSS);
        assertThat(watch.untoldEnd()).isNull();
    }

    //a restart before the loss was told: the open row read with loss_told false - the alert of the loss is due
    @Test
    void should_alert_the_loss_of_an_outage_read_after_a_start_not_told() {
        watch = GridWatch.loaded(GridOutageEntity.opened(T0.minusMinutes(5), 70.0, T0.minusMinutes(5)).withId(7L));

        final Decision decision = read(0, eps(69, -1500));

        assertThat(decision.notices()).extracting(Notice::subject).containsExactly(Subject.LOSS);
        assertThat(watch.open().lossTold()).isTrue();
        assertThat(watch.unsaved().id()).isEqualTo(7L);
    }
}
