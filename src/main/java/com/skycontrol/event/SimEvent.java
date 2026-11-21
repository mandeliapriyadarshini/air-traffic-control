package com.skycontrol.event;

import com.skycontrol.engine.SimulationEngine;
import com.skycontrol.exceptions.SkyControlException;

/**
 * INTERFACE: something that happens to the airport and changes the situation.
 * The dashboard's buttons each create one of these and call apply(). Adding a new kind of
 * event (bird strike, VIP flight...) only needs a new class, not changes to the engine.
 */
public interface SimEvent {

    String getName();

    void apply(SimulationEngine engine) throws SkyControlException;
}
