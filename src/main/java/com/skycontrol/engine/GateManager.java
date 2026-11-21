package com.skycontrol.engine;

import com.skycontrol.exceptions.GateUnavailableException;
import com.skycontrol.model.Flight;
import com.skycontrol.model.Gate;
import com.skycontrol.model.GateSize;

import java.util.ArrayList;
import java.util.List;

/**
 * Finds a parking spot for each landed aircraft.
 *   1. the SMALLEST free terminal gate that fits (so big gates stay free for big jets)
 *   2. otherwise a free remote stand
 *   3. otherwise GateUnavailableException: the aircraft waits on the taxiway and we retry
 */
public class GateManager {

    private final List<Gate> gates = new ArrayList<>();

    /** The default airport layout: 8 large, 8 medium and 4 small gates, plus 6 remote stands. */
    public static GateManager defaultLayout() {
        GateManager gm = new GateManager();
        for (int i = 1; i <= 8; i++) gm.add(new Gate("A" + i, GateSize.LARGE, false));
        for (int i = 1; i <= 8; i++) gm.add(new Gate("B" + i, GateSize.MEDIUM, false));
        for (int i = 1; i <= 4; i++) gm.add(new Gate("C" + i, GateSize.SMALL, false));
        for (int i = 1; i <= 6; i++) gm.add(new Gate("R" + i, GateSize.LARGE, true));
        return gm;
    }

    public void add(Gate gate) {
        gates.add(gate);
    }

    public Gate assign(Flight flight, long now) throws GateUnavailableException {
        Gate best = null;
        for (Gate g : gates) {
            if (g.isRemote() || !g.canTake(flight.getAircraft())) continue;
            if (best == null || g.getSize().ordinal() < best.getSize().ordinal()) best = g;
        }
        if (best == null) {
            for (Gate g : gates) {
                if (g.isRemote() && g.canTake(flight.getAircraft())) {
                    best = g;
                    break;
                }
            }
        }
        if (best == null) {
            throw new GateUnavailableException(flight.getCallsign(), flight.getAircraft().getGateSize().name());
        }
        best.park(flight, now);
        return best;
    }

    public Gate find(String id) {
        for (Gate g : gates) if (g.getId().equals(id)) return g;
        return null;
    }

    /** Gates whose turnaround has finished this minute. */
    public List<Gate> turnaroundsDone(long now) {
        List<Gate> done = new ArrayList<>();
        for (Gate g : gates) {
            if (!g.isFree() && g.getReadyAt() >= 0 && now >= g.getReadyAt()) done.add(g);
        }
        return done;
    }

    public int occupiedCount() {
        int n = 0;
        for (Gate g : gates) if (!g.isFree()) n++;
        return n;
    }

    public List<Gate> getGates() {
        return new ArrayList<>(gates);
    }
}
