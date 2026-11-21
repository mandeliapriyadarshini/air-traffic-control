package com.skycontrol.model;

/** INHERITANCE: single-aisle passenger jet (A320, B737). The most common aircraft. */
public class Narrowbody extends Aircraft {

    public Narrowbody(String model) {
        super(model);
    }

    @Override public WakeCategory getWakeCategory() { return WakeCategory.MEDIUM; }
    @Override public int getRunwayMinutes() { return 2; }
    @Override public GateSize getGateSize() { return GateSize.MEDIUM; }
    @Override public int getTurnaroundMinutes() { return 45; }
    @Override public String getCategoryName() { return "Narrowbody"; }
}
