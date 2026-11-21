package com.skycontrol.exceptions;

/**
 * Thrown when a circling aircraft's fuel falls to its final reserve. It can no longer wait
 * for the runway, so the engine catches this and diverts the flight to another airport.
 */
public class InsufficientFuelException extends SkyControlException {

    private final String callsign;

    public InsufficientFuelException(String callsign, int fuelLeft) {
        super(callsign + " has only " + fuelLeft + " minutes of fuel left and must divert.");
        this.callsign = callsign;
    }

    public String getCallsign() {
        return callsign;
    }
}
