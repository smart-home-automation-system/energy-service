package cloud.cholewa.energy.shedding.plug;

import cloud.cholewa.energy.database.LoadSheddingMessageEntity;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

//What the household was told of one episode of the load shedding (HAS-525), in memory and in load_shedding_message.
//since - the start of the episode, its key; endedAt - when the end was seen, null while it lasts; gridBack - the grid was
//back at the end (false for an end by the switch in an outage - nobody is told the grid is back then); started - the
//start was told; running - the plugs told as still at work, each once an episode; cut - the plugs told as cut after
//their work (HAS-567), each once an episode; over - the end was told
public record ToldEpisode(LocalDateTime since, LocalDateTime endedAt, boolean gridBack, boolean started,
                          Set<String> running, Set<String> cut, boolean over) {

    public ToldEpisode {
        running = Set.copyOf(running);
        cut = Set.copyOf(cut);
    }

    static ToldEpisode of(final LocalDateTime since) {
        return new ToldEpisode(since, null, false, false, Set.of(), Set.of(), false);
    }

    //the episode as its stored messages tell it - the rows of one episode, never none
    static ToldEpisode of(final List<LoadSheddingMessageEntity> rows) {
        ToldEpisode told = of(rows.getFirst().episodeStartedAt());
        for (final LoadSheddingMessageEntity row : rows) {
            told = switch (row.event()) {
                case LoadSheddingMessageEntity.STARTED -> told.withStarted();
                case LoadSheddingMessageEntity.RUNNING -> told.withRunning(row.deviceList());
                case LoadSheddingMessageEntity.CUT -> told.withCut(row.deviceList());
                case LoadSheddingMessageEntity.OVER -> told.withOver();
                default -> throw new IllegalStateException("Not a message of the load shedding: " + row.event());
            };
        }
        return told;
    }

    ToldEpisode ended(final LocalDateTime at, final boolean back) {
        return new ToldEpisode(since, at, back, started, running, cut, over);
    }

    ToldEpisode told(final SheddingMessage message) {
        return switch (message.event()) {
            case LOAD_SHEDDING_STARTED -> withStarted();
            case LOAD_SHEDDING_DEVICE_RUNNING -> withRunning(message.devices());
            case LOAD_SHEDDING_DEVICE_CUT -> withCut(message.devices());
            case LOAD_SHEDDING_OVER -> withOver();
            default -> throw new IllegalArgumentException("Not an event of the load shedding: " + message.event());
        };
    }

    private ToldEpisode withStarted() {
        return new ToldEpisode(since, endedAt, gridBack, true, running, cut, over);
    }

    private ToldEpisode withRunning(final List<String> devices) {
        final Set<String> all = new HashSet<>(running);
        all.addAll(devices);
        return new ToldEpisode(since, endedAt, gridBack, started, all, cut, over);
    }

    private ToldEpisode withCut(final List<String> devices) {
        final Set<String> all = new HashSet<>(cut);
        all.addAll(devices);
        return new ToldEpisode(since, endedAt, gridBack, started, running, all, over);
    }

    private ToldEpisode withOver() {
        return new ToldEpisode(since, endedAt, gridBack, started, running, cut, true);
    }
}
