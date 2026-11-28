package com.skycontrol.model;

import com.skycontrol.util.JsonSerializable;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A parking position. Terminal gates have air bridges; remote stands are out on the apron
 * (passengers take a bus), used only when every suitable terminal gate is full.
 */
public class Gate implements JsonSerializable {

    private final String id;
    private final GateSize size;
    private final boolean remote;
    private Flight occupant;
    private long readyAt = -1;       // when the turnaround finishes
    private int uses = 0;

    public Gate(String id, GateSize size, boolean remote) {
        this.id = id;
        this.size = size;
        this.remote = remote;
    }

    public boolean isFree() {
        return occupant == null;
    }

    public boolean canTake(Aircraft aircraft) {
        return isFree() && size.fits(aircraft.getGateSize());
    }

    public void park(Flight flight, long now) {
        occupant = flight;
        readyAt = now + flight.getAircraft().getTurnaroundMinutes();
        uses++;
        flight.setGate(id, now);
    }

    /** A filed flight plan can keep the aircraft parked until its planned departure time. */
    public void holdUntil(long minute) {
        if (occupant != null && minute > readyAt) readyAt = minute;
    }

    /** Moves the parked aircraft (and its turnaround timer) to another gate. */
    public void moveOccupantTo(Gate other) {
        other.occupant = occupant;
        other.readyAt = readyAt;
        other.uses++;
        occupant.setGate(other.id, occupant.getGateArrivalAt());
        release();
    }

    public void release() {
        occupant = null;
        readyAt = -1;
    }

    public String getId() { return id; }
    public GateSize getSize() { return size; }
    public boolean isRemote() { return remote; }
    public Flight getOccupant() { return occupant; }
    public long getReadyAt() { return readyAt; }
    public int getUses() { return uses; }

    @Override
    public Map<String, Object> toJson() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("size", size);
        m.put("remote", remote);
        m.put("occupant", occupant == null ? null : occupant.getCallsign());
        m.put("model", occupant == null ? null : occupant.getAircraft().getModel());
        m.put("readyAt", readyAt);
        return m;
    }
}
