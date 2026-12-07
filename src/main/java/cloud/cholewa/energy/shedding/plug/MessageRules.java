package cloud.cholewa.energy.shedding.plug;

import cloud.cholewa.energy.shedding.oven.OvenReading;
import cloud.cholewa.home.model.HouseholdEvent;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Stream;

//What the household is told of the load shedding (HAS-525) - decided without I/O.
//started - once an episode, after the first whole pass of the plugs in it decided every plug and the oven was read in it
//(at most OVEN_WAIT after the start): the plugs cut (an off not confirmed included), even none. running - the plugs at work (waiting), with the start and then each plug found waiting
//later, every plug once an episode; the oven (HAS-564) is one more of them, named OVEN, once an episode the first time it
//is read working in it - with the start when it works then, never in the start itself, never before it nor after the end;
//idle, unknown or not read tells nothing. cut (HAS-567) - a plug told as running in the episode and now cut by the
//service (the off confirmed), the plugs cut in one pass in one message, every plug once an episode; never a plug cut at
//once (the start names it), one that went by hand, the oven (never cut) nor anything after the end. over - once the
//episode ended and no plug is the service's any more, or
//OVER_AFTER after the end in any case: the plugs switched on again; never without the start told, and never for an end
//with the grid not back (the switch turned off in an outage - the house still runs on the battery). Each is told after
//the one before it, so a message not told holds back those behind it
final class MessageRules {

    static final Duration OVER_AFTER = Duration.ofMinutes(5);
    static final int MAX_DEVICES = 20;
    static final String OVEN = "OVEN";
    static final Duration OVEN_WAIT = Duration.ofMinutes(2);

    private MessageRules() {
    }

    //oven - the state of the oven read in this episode, null while it was not read in it
    static List<SheddingMessage> due(final ToldEpisode episode, final boolean active, final LocalDateTime decidedSince,
                                     final List<SheddingPlugWatch.PlugView> plugs, final OvenReading.State oven,
                                     final List<String> restored, final LocalDateTime now) {
        if (episode == null) {
            return List.of();
        }
        return active ? during(episode, decidedSince, plugs, oven, now) : after(episode, plugs, restored, now);
    }

    private static List<SheddingMessage> during(final ToldEpisode episode, final LocalDateTime decidedSince,
                                                final List<SheddingPlugWatch.PlugView> plugs,
                                                final OvenReading.State oven, final LocalDateTime now) {
        if (!episode.started() && (!episode.since().equals(decidedSince) || ovenAwaited(episode, oven, now))) {
            return List.of();
        }
        final List<SheddingMessage> due = new ArrayList<>();
        if (!episode.started()) {
            due.add(new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_STARTED,
                names(plugs, view -> view.held().state().ours()), episode.since()));
        }
        final List<String> running = Stream.concat(
                plugs.stream()
                    .filter(view -> view.held().state() == PlugState.WAITING
                        && !episode.running().contains(view.plug().name()))
                    .map(view -> view.plug().name()),
                ovenRunning(episode, oven))
            .limit(MAX_DEVICES)
            .toList();
        if (!running.isEmpty()) {
            due.add(new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_DEVICE_RUNNING, running, now));
        }
        final List<String> cut = names(plugs, view -> cutAfterWork(episode, view));
        if (!cut.isEmpty()) {
            due.add(new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_DEVICE_CUT, cut, now));
        }
        return due;
    }

    //told as at work in this episode, now cut with the off confirmed, and not told as cut yet
    private static boolean cutAfterWork(final ToldEpisode episode, final SheddingPlugWatch.PlugView view) {
        final String name = view.plug().name();
        return view.held().state() == PlugState.CUT && episode.running().contains(name)
            && !episode.cut().contains(name);
    }

    //the start waits for the first reading of the oven in the episode, so an oven working then is in the running message
    //right after it - at most OVEN_WAIT from the start of the episode (the cloud not answering, a skipped read)
    private static boolean ovenAwaited(final ToldEpisode episode, final OvenReading.State oven,
                                       final LocalDateTime now) {
        return oven == null && now.isBefore(episode.since().plus(OVEN_WAIT));
    }

    private static Stream<String> ovenRunning(final ToldEpisode episode, final OvenReading.State oven) {
        return oven == OvenReading.State.WORKING && !episode.running().contains(OVEN) ? Stream.of(OVEN) : Stream.empty();
    }

    private static List<SheddingMessage> after(final ToldEpisode episode, final List<SheddingPlugWatch.PlugView> plugs,
                                               final List<String> restored, final LocalDateTime now) {
        if (!episode.started() || episode.over() || episode.endedAt() == null || !episode.gridBack()) {
            return List.of();
        }
        final boolean given = plugs.stream().noneMatch(view -> view.held().state().ours());
        if (!given && now.isBefore(episode.endedAt().plus(OVER_AFTER))) {
            return List.of();
        }
        return List.of(new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_OVER,
            restored.stream().limit(MAX_DEVICES).toList(), episode.endedAt()));
    }

    private static List<String> names(final List<SheddingPlugWatch.PlugView> plugs,
                                      final Predicate<SheddingPlugWatch.PlugView> which) {
        return plugs.stream().filter(which).map(view -> view.plug().name()).limit(MAX_DEVICES).toList();
    }
}
