package com.skycontrol.model;

/** Every stage a flight can be in. Arrivals and departures use different parts of this list. */
public enum FlightStatus {
    // arrivals
    APPROACHING,   // on radar, flying towards the airport
    HOLDING,       // reached the airport but the runway is busy: circling and burning fuel
    LANDING,       // on the runway
    TAXIING_IN,    // driving from the runway to the gate
    AT_GATE,       // parked: passengers off, cleaning, refuelling, boarding (turnaround)
    DIVERTED,      // fuel ran too low: sent to another airport
    // departures
    READY_FOR_DEPARTURE, // boarded, pushed back, waiting for the runway
    TAKING_OFF,          // on the runway
    DEPARTED;            // gone

    public boolean isAirborneArrival() {
        return this == APPROACHING || this == HOLDING;
    }

    public boolean isFinished() {
        return this == DIVERTED || this == DEPARTED;
    }
}
