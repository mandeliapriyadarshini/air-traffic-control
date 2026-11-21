package com.skycontrol.model;

/** INHERITANCE: small private jet (G650, CL350). Light, quick on the runway, quick turnaround. */
public class BusinessJet extends Aircraft {

    public BusinessJet(String model) {
        super(model);
    }

    @Override public WakeCategory getWakeCategory() { return WakeCategory.LIGHT; }
    @Override public int getRunwayMinutes() { return 1; }
    @Override public GateSize getGateSize() { return GateSize.SMALL; }
    @Override public int getTurnaroundMinutes() { return 30; }
    @Override public String getCategoryName() { return "Business jet"; }
}
