package cloud.cholewa.energy.database;

import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

//load_shedding_message (V24, HAS-525): the messages are only inserted
public interface LoadSheddingMessageRepository extends ReactiveCrudRepository<LoadSheddingMessageEntity, Long> {

    //the messages of the latest episode told anything, in the order they were told - none before the first message
    @Query("""
        SELECT * FROM load_shedding_message
        WHERE episode_started_at = (SELECT max(episode_started_at) FROM load_shedding_message)
        ORDER BY id""")
    Flux<LoadSheddingMessageEntity> findOfLatestEpisode();
}
