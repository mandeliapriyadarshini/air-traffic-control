package com.skycontrol.exceptions;

/** Thrown when no gate or remote stand big enough is free. The aircraft waits on the taxiway. */
public class GateUnavailableException extends SkyControlException {
    public GateUnavailableException(String callsign, String size) {
        super("No free " + size + " gate or remote stand for " + callsign + ".");
    }
}
