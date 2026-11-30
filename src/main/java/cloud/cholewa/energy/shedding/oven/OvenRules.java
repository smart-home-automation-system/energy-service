package cloud.cholewa.energy.shedding.oven;

import cloud.cholewa.energy.shedding.oven.OvenReading.State;
import tools.jackson.databind.JsonNode;

import java.util.Set;

//The state of the oven from the answer of GET /appliances/{id}/state (HAS-563): connectionState "connected" and
//properties.reported.applianceState - RUNNING, PAUSED and DELAYED_START are working (the states for which the oven
//offers STOPRESET, HAS-528; RUNNING stays through the cycles of the thermostat), any other state is idle. Not connected,
//or no applianceState, is unknown - what is missing is never read as off
public final class OvenRules {

    static final Set<String> WORKING = Set.of("RUNNING", "PAUSED", "DELAYED_START");
    private static final String CONNECTED = "connected";

    private OvenRules() {
    }

    public static State state(final JsonNode answer) {
        final String connection = answer.path("connectionState").asString("");
        final String appliance = answer.path("properties").path("reported").path("applianceState").asString("");
        if (!CONNECTED.equalsIgnoreCase(connection) || appliance.isBlank()) {
            return State.UNKNOWN;
        }
        return WORKING.contains(appliance) ? State.WORKING : State.IDLE;
    }
}
