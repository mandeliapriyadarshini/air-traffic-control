package com.skycontrol.engine;

import com.skycontrol.model.Flight;
import com.skycontrol.model.FlightStatus;

/**
 * INTERFACE (observer pattern): "tell me when something happens in the simulation".
 *
 * The engine keeps a list of listeners and notifies all of them. It does not know who they
 * are: the database saver and the live screen feed both implement this interface.
 * Both methods have default (empty) bodies, so a listener only overrides what it needs.
 */
public interface FlightListener {

    default void onStatusChange(Flight flight, FlightStatus oldStatus, long now) { }

    default void onLog(LogEntry entry) { }
}
