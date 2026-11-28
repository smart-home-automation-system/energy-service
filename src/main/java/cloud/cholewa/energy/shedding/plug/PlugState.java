package cloud.cholewa.energy.shedding.plug;

import java.util.Arrays;
import java.util.Optional;

//The state a plug is held in by the load shedding (HAS-524) - the wire names of shedding_plug (V23) and GET /shedding.
//NONE - nothing of the load shedding: no episode, or one that has not read the plug yet.
//OFF_BEFORE - off when the load shedding first read it: never switched, stays off after the end.
//WAITING - at work at the start (when-idle): left on until its draw stays low.
//CUTTING - an off was sent and not confirmed: the next read says whether the plug took it.
//CUT - switched off by the service: switched back on after the end.
//BY_HAND - switched by somebody while cut or waiting: left alone until the end
public enum PlugState {
    NONE("none"),
    OFF_BEFORE("off before"),
    WAITING("waiting"),
    CUTTING("cutting"),
    CUT("cut"),
    BY_HAND("by hand");

    private final String wire;

    PlugState(final String wire) {
        this.wire = wire;
    }

    public String wire() {
        return wire;
    }

    static Optional<PlugState> of(final String wire) {
        return Arrays.stream(values()).filter(state -> state.wire.equals(wire)).findFirst();
    }

    //switched off by the service, so switched back on after the end - an off not confirmed included
    boolean ours() {
        return this == CUTTING || this == CUT;
    }
}
