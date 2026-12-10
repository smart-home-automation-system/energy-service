package cloud.cholewa.energy.days;

import cloud.cholewa.energy.database.GridHoursRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;

//The grid of a span of the house balanced hour by hour (HAS-612): one query of the counters at the hour boundaries
//(GridHoursRepository), the balance without I/O (HourlyBalance). Read by DayCloser for a closed day and by the daily
//summary for today so far
@Component
@RequiredArgsConstructor
public class GridHours {

    private final GridHoursRepository repository;

    //the grid of [from, to); empty when not known - no reading before "from" or none in the span
    public Mono<GridEnergy> between(final LocalDateTime from, final LocalDateTime to) {
        return repository.findPoints(from, to)
            .collectList()
            .flatMap(points -> Mono.justOrEmpty(HourlyBalance.of(points)));
    }
}
