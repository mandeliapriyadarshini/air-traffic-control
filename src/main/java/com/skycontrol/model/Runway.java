package com.skycontrol.model;

import com.skycontrol.exceptions.RunwayClosedException;
import com.skycontrol.util.JsonSerializable;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One runway. It remembers who used it last, so the next aircraft can be kept a safe
 * distance behind (wake turbulence separation).
 */
public class Runway implements JsonSerializable {

    private final String id;
    private boolean open = true;
    private long closedUntil = -1;          // -1 = closed until reopened by hand
    private Flight current;                 // aircraft on the runway right now
    private long busyUntil = 0;             // when the current aircraft leaves the runway
    private long lastStartAt = -1000;       // when the last aircraft started using it
    private WakeCategory lastWake;          // wake category of the last aircraft
    private long minutesUsed = 0;           // for the runway-usage statistic
    private int movements = 0;              // landings + take-offs

    public Runway(String id) {
        this.id = id;
    }

    /**
     * Earliest minute an aircraft of the given wake category may start using this runway:
     * after the previous aircraft has left AND the wake separation gap has passed.
     */
    public long earliestStartFor(WakeCategory follower) {
        long separationEnd = lastWake == null ? 0 : lastStartAt + lastWake.separationBefore(follower);
        return Math.max(busyUntil, separationEnd);
    }

    public boolean isFreeFor(WakeCategory follower, long now) {
        return open && current == null && now >= earliestStartFor(follower);
    }

    /** Put an aircraft on the runway. */
    public void beginUse(Flight flight, long now) throws RunwayClosedException {
        if (!open) throw new RunwayClosedException(id);
        int minutes = flight.getAircraft().getRunwayMinutes();
        current = flight;
        busyUntil = now + minutes;
        lastStartAt = now;
        lastWake = flight.getAircraft().getWakeCategory();
        minutesUsed += minutes;
        movements++;
        flight.setRunway(id, now, busyUntil);
    }

    /** Called every minute: returns the aircraft that just finished with the runway, or null. */
    public Flight releaseIfDone(long now) {
        if (current != null && now >= busyUntil) {
            Flight done = current;
            current = null;
            return done;
        }
        return null;
    }

    /** Close for a number of minutes (storm), or -1 for "until reopened". */
    public void close(long now, int minutes) {
        open = false;
        closedUntil = minutes < 0 ? -1 : now + minutes;
    }

    public void reopen() {
        open = true;
        closedUntil = -1;
    }

    /** Reopens automatically when a timed closure ends. Returns true if it just reopened. */
    public boolean checkReopen(long now) {
        if (!open && closedUntil >= 0 && now >= closedUntil) {
            reopen();
            return true;
        }
        return false;
    }

    public String getId() { return id; }
    public boolean isOpen() { return open; }
    public Flight getCurrent() { return current; }
    public long getBusyUntil() { return busyUntil; }
    public long getMinutesUsed() { return minutesUsed; }
    public int getMovements() { return movements; }
    public long getClosedUntil() { return closedUntil; }
    public WakeCategory getLastWake() { return lastWake; }
    public long getLastStartAt() { return lastStartAt; }

    @Override
    public Map<String, Object> toJson() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("open", open);
        m.put("closedUntil", closedUntil);
        m.put("current", current == null ? null : current.getCallsign());
        m.put("currentKind", current == null ? null : current.getKind());
        m.put("busyUntil", busyUntil);
        m.put("lastWake", lastWake);
        m.put("lastStart", lastStartAt);
        m.put("movements", movements);
        m.put("minutesUsed", minutesUsed);
        return m;
    }
}
