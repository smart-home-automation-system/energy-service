package cloud.cholewa.energy.shedding.oven;

import java.time.LocalDateTime;

//The oven as last read during the load shedding (HAS-563): working, idle or unknown, and when it was read
public record OvenReading(State state, LocalDateTime checkedAt) {

    //working - a programme runs, is paused or waits for its delayed start; idle - any other state the cloud reports;
    //unknown - not connected to the cloud, a failed call or an answer that is not the model: never read as idle
    public enum State {
        WORKING("working"),
        IDLE("idle"),
        UNKNOWN("unknown");

        private final String wire;

        State(final String wire) {
            this.wire = wire;
        }

        public String wire() {
            return wire;
        }
    }
}
