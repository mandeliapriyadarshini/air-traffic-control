package com.skycontrol.exceptions;

/** Thrown for bad flight data: unknown aircraft, missing callsign, impossible fuel, duplicate flight. */
public class InvalidFlightPlanException extends SkyControlException {
    public InvalidFlightPlanException(String message) {
        super(message);
    }
}
