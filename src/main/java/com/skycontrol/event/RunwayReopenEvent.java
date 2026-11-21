package com.skycontrol.event;

import com.skycontrol.engine.SimulationEngine;
import com.skycontrol.exceptions.SkyControlException;

/** Reopen a closed runway early. */
public class RunwayReopenEvent implements SimEvent {

    private final String runwayId;

    public RunwayReopenEvent(String runwayId) {
        this.runwayId = runwayId;
    }

    @Override
    public String getName() {
        return "Reopen " + runwayId;
    }

    @Override
    public void apply(SimulationEngine engine) throws SkyControlException {
        engine.reopenRunway(runwayId);
    }
}
