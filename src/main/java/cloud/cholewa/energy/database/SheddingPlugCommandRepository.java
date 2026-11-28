package cloud.cholewa.energy.database;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;

//shedding_plug_command (V23, HAS-524): the commands are only inserted
public interface SheddingPlugCommandRepository extends ReactiveCrudRepository<SheddingPlugCommandEntity, Long> {
}
