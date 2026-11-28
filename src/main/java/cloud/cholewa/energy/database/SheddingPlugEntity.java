package cloud.cholewa.energy.database;

import java.time.LocalDateTime;

//A row of shedding_plug (V23, HAS-524): the state a plug of the manifest is held in by the load shedding, by its name, and
//since when - the wire names of PlugState
public record SheddingPlugEntity(String name, String state, LocalDateTime changedAt) {
}
