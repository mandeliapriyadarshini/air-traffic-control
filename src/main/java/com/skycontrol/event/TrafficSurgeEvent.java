package com.skycontrol.event;

import com.skycontrol.engine.SimulationEngine;

/** A wave of flights arrives at once (like the late-night rush at a hub airport). */
public class TrafficSurgeEvent implements SimEvent {

    private final int count;

    public TrafficSurgeEvent(int count) {
        this.count = Math.max(1, Math.min(count, 20));
    }

    @Override
    public String getName() {
        return "Traffic surge (" + count + " arrivals)";
    }

    @Override
    public void apply(SimulationEngine engine) {
        for (int i = 0; i < count; i++) engine.spawnRandomArrival();
    }
}
