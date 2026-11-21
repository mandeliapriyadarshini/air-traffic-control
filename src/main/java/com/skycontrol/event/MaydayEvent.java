package com.skycontrol.event;

import com.skycontrol.engine.SimulationEngine;
import com.skycontrol.exceptions.SkyControlException;

/** A flight declares an emergency (engine trouble, medical): it jumps to the front of the queue. */
public class MaydayEvent implements SimEvent {

    private final String callsign;

    public MaydayEvent(String callsign) {
        this.callsign = callsign;
    }

    @Override
    public String getName() {
        return "MAYDAY " + callsign;
    }

    @Override
    public void apply(SimulationEngine engine) throws SkyControlException {
        engine.declareMayday(callsign);
    }
}
