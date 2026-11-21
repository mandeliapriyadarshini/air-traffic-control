package com.skycontrol.exceptions;

/** Thrown when something tries to use a runway that is closed (storm, maintenance). */
public class RunwayClosedException extends SkyControlException {
    public RunwayClosedException(String runwayId) {
        super("Runway " + runwayId + " is closed.");
    }
}
