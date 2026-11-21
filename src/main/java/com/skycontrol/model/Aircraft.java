package com.skycontrol.model;

/**
 * ABSTRACT CLASS: the type of plane flying a flight.
 *
 * Every aircraft type answers the same five questions, but each subclass answers them
 * differently. The scheduler and gate manager only ever call these methods on an
 * "Aircraft", so they never need to check which type it is. That is POLYMORPHISM.
 */
public abstract class Aircraft {

    private final String model;   // e.g. "A380", "B737"

    protected Aircraft(String model) {
        this.model = model;
    }

    /** How much turbulence it leaves behind (decides the gap for the next aircraft). */
    public abstract WakeCategory getWakeCategory();

    /** Minutes it occupies the runway when landing or taking off. */
    public abstract int getRunwayMinutes();

    /** Size of gate it needs. */
    public abstract GateSize getGateSize();

    /** Minutes on the ground between landing and being ready to depart again. */
    public abstract int getTurnaroundMinutes();

    /** Short label for the screens, e.g. "Widebody". */
    public abstract String getCategoryName();

    public String getModel() {
        return model;
    }

    @Override
    public String toString() {
        return model;
    }
}
