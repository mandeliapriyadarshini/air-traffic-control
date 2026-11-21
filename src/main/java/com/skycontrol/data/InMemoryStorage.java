package com.skycontrol.data;

import com.skycontrol.engine.LogEntry;
import com.skycontrol.model.Flight;

import java.util.ArrayList;
import java.util.List;

/** Second Storage implementation: keeps records in lists (used if the SQLite driver is missing). */
public class InMemoryStorage implements Storage {

    private final List<String> flights = new ArrayList<>();
    private final List<String> movements = new ArrayList<>();
    private final List<LogEntry> events = new ArrayList<>();

    @Override public void init() { }

    @Override
    public synchronized void saveFlight(Flight flight, long simMinute, String policy) {
        flights.add(flight.getCallsign() + "," + flight.getStatus() + "," + simMinute);
    }

    @Override
    public synchronized void saveRunwayMovement(Flight flight, long simMinute) {
        movements.add(flight.getRunwayId() + "," + flight.getCallsign() + "," + simMinute);
    }

    @Override
    public synchronized void saveEvent(LogEntry entry) {
        events.add(entry);
    }

    @Override
    public synchronized int countFlights() {
        return flights.size();
    }

    @Override
    public String describe() {
        return "in-memory storage (records are NOT kept after the program stops)";
    }
}
