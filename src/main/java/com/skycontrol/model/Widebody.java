package com.skycontrol.model;

/**
 * INHERITANCE: twin-aisle long-haul jet (B777, B787, A350, A380).
 * The A380 is so large it gets its own SUPER wake category.
 */
public class Widebody extends Aircraft {

    public Widebody(String model) {
        super(model);
    }

    @Override
    public WakeCategory getWakeCategory() {
        return getModel().equals("A380") ? WakeCategory.SUPER : WakeCategory.HEAVY;
    }

    @Override public int getRunwayMinutes() { return 3; }
    @Override public GateSize getGateSize() { return GateSize.LARGE; }
    @Override public int getTurnaroundMinutes() { return 90; }
    @Override public String getCategoryName() { return "Widebody"; }
}
