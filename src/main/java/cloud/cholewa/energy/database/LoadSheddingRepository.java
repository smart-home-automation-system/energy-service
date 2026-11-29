package cloud.cholewa.energy.database;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;

public interface LoadSheddingRepository extends ReactiveCrudRepository<LoadSheddingEntity, Long> {

    //the episode that lasts - at most one (the partial unique index of V22)
    Mono<LoadSheddingEntity> findFirstByEndedAtIsNull();

    //the episode that started then (HAS-525: the end of an episode told before a restart)
    Mono<LoadSheddingEntity> findFirstByStartedAt(LocalDateTime startedAt);
}
