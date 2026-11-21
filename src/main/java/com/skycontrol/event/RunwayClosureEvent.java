package com.skycontrol.event;

import com.skycontrol.engine.SimulationEngine;
import com.skycontrol.exceptions.SkyControlException;

/** A storm (or maintenance) closes a runway for some minutes. The other runway must do everything. */
public class RunwayClosureEvent implements SimEvent {

    private final String runwayId;
    private final int minutes;

    public RunwayClosureEvent(String runwayId, int minutes) {
        this.runwayId = runwayId;
        this.minutes = minutes;
    }

    @Override
    public String getName() {
        return "Storm closes " + runwayId + " for " + minutes + " min";
    }

    @Override
    public void apply(SimulationEngine engine) throws SkyControlException {
        engine.closeRunway(runwayId, minutes);
    }
}
