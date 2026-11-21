package com.skycontrol.data;

import com.skycontrol.engine.LogEntry;
import com.skycontrol.model.Flight;

/**
 * INTERFACE: permanent storage, without saying HOW things are stored.
 * SqliteStorage (JDBC) and InMemoryStorage both implement it; Main picks one in a single line.
 */
public interface Storage {

    void init();

    /** A completed movement: landed, departed or diverted. */
    void saveFlight(Flight flight, long simMinute, String policy);

    /** One runway movement (landing or take-off start). */
    void saveRunwayMovement(Flight flight, long simMinute);

    /** A warning or emergency from the tower log. */
    void saveEvent(LogEntry entry);

    /** How many flight records are stored (shown at startup and on the dashboard). */
    int countFlights();

    String describe();
}
