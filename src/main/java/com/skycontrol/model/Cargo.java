package com.skycontrol.model;

/** INHERITANCE: freighter (B747F, B777F). Heavy, and loading cargo takes the longest. */
public class Cargo extends Aircraft {

    public Cargo(String model) {
        super(model);
    }

    @Override public WakeCategory getWakeCategory() { return WakeCategory.HEAVY; }
    @Override public int getRunwayMinutes() { return 3; }
    @Override public GateSize getGateSize() { return GateSize.LARGE; }
    @Override public int getTurnaroundMinutes() { return 120; }
    @Override public String getCategoryName() { return "Cargo"; }
}
