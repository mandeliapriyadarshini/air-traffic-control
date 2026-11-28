package com.skycontrol.engine;

import com.skycontrol.sim.SimTime;
import com.skycontrol.util.JsonSerializable;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A flight filed by the user: an arrival plus its return flight, both at fixed clock times.
 * All times are simulation minutes. The arrival appears on radar APPEAR_LEAD minutes before it lands.
 */
public record FlightPlan(String callsign, String airline, String model, String origin, int fuel,
                         long arrivalAt, String returnCallsign, String destination, long departureAt)
        implements JsonSerializable {

    /** Minutes before its arrival time that a filed flight shows up on radar. */
    public static final int APPEAR_LEAD = 25;

    public long appearAt() {
        return Math.max(0, arrivalAt - APPEAR_LEAD);
    }

    @Override
    public Map<String, Object> toJson() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("callsign", callsign);
        m.put("airline", airline);
        m.put("model", model);
        m.put("origin", origin);
        m.put("arrivalAt", arrivalAt);
        m.put("arrivalTime", SimTime.format(arrivalAt));
        m.put("returnCallsign", returnCallsign);
        m.put("destination", destination);
        m.put("departureAt", departureAt);
        m.put("departureTime", SimTime.format(departureAt));
        return m;
    }
}
