package cloud.cholewa.energy.shedding.plug;

import cloud.cholewa.home.model.HouseholdEvent;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

//What the household is told of the load shedding (HAS-525) - decided without I/O.
//started - once an episode, after the first whole pass of the plugs in it decided every plug: the plugs cut (an off not
//confirmed included), even none. running - the plugs at work (waiting), with the start and then each plug found waiting
//later, every plug once an episode. over - once the episode ended and no plug is the service's any more, or OVER_AFTER
//after the end in any case: the plugs switched on again; never without the start told, and never for an end with the
//grid not back (the switch turned off in an outage - the house still runs on the battery). Each is told after the one before
//it, so a message not told holds back those behind it
final class MessageRules {

    static final Duration OVER_AFTER = Duration.ofMinutes(5);
    static final int MAX_DEVICES = 20;

    private MessageRules() {
    }

    static List<SheddingMessage> due(final ToldEpisode episode, final boolean active, final LocalDateTime decidedSince,
                                     final List<SheddingPlugWatch.PlugView> plugs, final List<String> restored,
                                     final LocalDateTime now) {
        if (episode == null) {
            return List.of();
        }
        return active ? during(episode, decidedSince, plugs, now) : after(episode, plugs, restored, now);
    }

    private static List<SheddingMessage> during(final ToldEpisode episode, final LocalDateTime decidedSince,
                                                final List<SheddingPlugWatch.PlugView> plugs, final LocalDateTime now) {
        if (!episode.started() && !episode.since().equals(decidedSince)) {
            return List.of();
        }
        final List<SheddingMessage> due = new ArrayList<>();
        if (!episode.started()) {
            due.add(new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_STARTED,
                names(plugs, view -> view.held().state().ours()), episode.since()));
        }
        final List<String> running = names(plugs, view -> view.held().state() == PlugState.WAITING
            && !episode.running().contains(view.plug().name()));
        if (!running.isEmpty()) {
            due.add(new SheddingMessage(HouseholdEvent.LOAD_SHEDDING_DEVICE_RUNNING, running, now));
        }
        return due;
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
