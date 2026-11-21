package com.skycontrol.data;

import com.skycontrol.engine.FlightListener;
import com.skycontrol.engine.LogEntry;
import com.skycontrol.engine.SimulationEngine;
import com.skycontrol.exceptions.DataAccessException;
import com.skycontrol.model.Flight;
import com.skycontrol.model.FlightStatus;

/**
 * Implements FlightListener: saves important moments to the database as they happen.
 * The engine does not know this class exists; it just notifies every listener.
 */
public class StorageListener implements FlightListener {

    private final Storage storage;
    private SimulationEngine engine;

    public StorageListener(Storage storage) {
        this.storage = storage;
    }

    /** Needed only to record which policy was active when a flight finished. */
    public void setEngine(SimulationEngine engine) {
        this.engine = engine;
    }

    @Override
    public void onStatusChange(Flight flight, FlightStatus oldStatus, long now) {
        try {
            switch (flight.getStatus()) {
                case LANDING, TAKING_OFF -> storage.saveRunwayMovement(flight, now);
                case TAXIING_IN, DEPARTED, DIVERTED -> storage.saveFlight(flight, now, policyName());
                default -> { }
            }
        } catch (DataAccessException e) {
            System.err.println("Warning: could not save " + flight.getCallsign() + ": " + e.getMessage());
        }
    }

    @Override
    public void onLog(LogEntry entry) {
        if (entry.level() == LogEntry.Level.INFO) return;   // only warnings and emergencies
        try {
            storage.saveEvent(entry);
        } catch (DataAccessException e) {
            System.err.println("Warning: could not save event: " + e.getMessage());
        }
    }

    private String policyName() {
        // called from inside the engine's tick, which already holds the engine lock
        return engine == null ? "" : engine.getPolicy().getName();
    }
}
