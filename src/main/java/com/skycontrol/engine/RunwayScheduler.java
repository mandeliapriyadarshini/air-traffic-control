package com.skycontrol.engine;

import com.skycontrol.exceptions.RunwayClosedException;
import com.skycontrol.model.Flight;
import com.skycontrol.model.Runway;
import com.skycontrol.policy.SchedulingPolicy;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.PriorityQueue;

/**
 * Decides who uses each runway next.
 *
 * Two PriorityQueues hold the waiting flights: one for arrivals (circling) and one for
 * departures (on the ground). The current SchedulingPolicy is the queues' Comparator,
 * so peek() always returns the flight that should go next under that policy.
 *
 * Runway roles, like a real two-runway airport:
 *   - the first runway prefers ARRIVALS, the second prefers DEPARTURES
 *   - if a runway's preferred queue is empty, it serves the other one
 *   - if only one runway is open, it serves arrivals first (airborne planes burn fuel)
 *   - an EMERGENCY arrival may use whichever runway frees up first
 */
public class RunwayScheduler {

    private SchedulingPolicy policy;
    private PriorityQueue<Flight> arrivals;
    private PriorityQueue<Flight> departures;

    public RunwayScheduler(SchedulingPolicy policy) {
        this.policy = policy;
        this.arrivals = new PriorityQueue<>(policy);
        this.departures = new PriorityQueue<>(policy);
    }

    /** Swap the policy live: rebuild both queues so they are re-sorted with the new rule. */
    public void setPolicy(SchedulingPolicy newPolicy) {
        this.policy = newPolicy;
        arrivals = rebuild(arrivals, newPolicy);
        departures = rebuild(departures, newPolicy);
    }

    private static PriorityQueue<Flight> rebuild(Collection<Flight> old, SchedulingPolicy p) {
        PriorityQueue<Flight> q = new PriorityQueue<>(p);
        q.addAll(old);
        return q;
    }

    public void addArrival(Flight f, long now) {
        f.setQueuedAt(now);
        f.takeQueueTicket();
        arrivals.add(f);
    }

    public void addDeparture(Flight f, long now) {
        f.setQueuedAt(now);
        f.takeQueueTicket();
        departures.add(f);
    }

    /** Manual control: the controller sends a flight behind everyone else of the same priority. */
    public boolean sendToBack(Flight f) {
        PriorityQueue<Flight> q = arrivals.contains(f) ? arrivals : departures.contains(f) ? departures : null;
        if (q == null) return false;
        q.remove(f);
        f.takeQueueTicket();
        q.add(f);
        return true;
    }

    public boolean isQueued(Flight f) {
        return arrivals.contains(f) || departures.contains(f);
    }

    /**
     * Call this after a flight's priority or fuel changes. A PriorityQueue only sorts an element
     * when it is added, so we remove it and add it back to move it to its new place.
     */
    public void reposition(Flight f) {
        if (arrivals.remove(f)) arrivals.add(f);
        else if (departures.remove(f)) departures.add(f);
    }

    public boolean remove(Flight f) {
        return arrivals.remove(f) || departures.remove(f);
    }

    /**
     * Give every free runway its next flight.
     * @return the flights that started landing or taking off this minute
     */
    public List<Flight> assign(List<Runway> runways, long now) {
        List<Flight> started = new ArrayList<>();
        List<Runway> open = new ArrayList<>();
        for (Runway r : runways) if (r.isOpen()) open.add(r);

        for (int i = 0; i < open.size(); i++) {
            Runway runway = open.get(i);
            if (runway.getCurrent() != null) continue;

            boolean prefersArrivals = open.size() == 1 || i == 0;
            Flight next = pick(runway, now, prefersArrivals);
            if (next == null) continue;

            try {
                runway.beginUse(next, now);
                (next.isArrival() ? arrivals : departures).remove(next);
                started.add(next);
            } catch (RunwayClosedException e) {
                // the runway closed between our check and now: the flight simply stays queued
            }
        }
        return started;
    }

    /** Choose the flight for one runway, respecting the wake separation gap. */
    private Flight pick(Runway runway, long now, boolean prefersArrivals) {
        Flight arrival = arrivals.peek();
        Flight departure = departures.peek();

        // an emergency always comes first, on any runway
        if (arrival != null && arrival.getPriority() == com.skycontrol.model.Priority.EMERGENCY
                && runway.isFreeFor(arrival.getAircraft().getWakeCategory(), now)) {
            return arrival;
        }

        Flight first = prefersArrivals ? arrival : departure;
        Flight second = prefersArrivals ? departure : arrival;
        if (first != null) {
            // the preferred flight waits for separation rather than letting the other queue jump in
            return runway.isFreeFor(first.getAircraft().getWakeCategory(), now) ? first : null;
        }
        if (second != null && runway.isFreeFor(second.getAircraft().getWakeCategory(), now)) {
            return second;
        }
        return null;
    }

    /** Waiting arrivals in the order they will land (a sorted copy; the queue itself is untouched). */
    public List<Flight> arrivalOrder() {
        return sorted(arrivals);
    }

    public List<Flight> departureOrder() {
        return sorted(departures);
    }

    private List<Flight> sorted(PriorityQueue<Flight> q) {
        List<Flight> list = new ArrayList<>(q);   // iterating a PriorityQueue is NOT in order...
        list.sort(policy);                         // ...so sort a copy with the same rule
        return list;
    }

    public SchedulingPolicy getPolicy() { return policy; }
    public int arrivalCount() { return arrivals.size(); }
    public int departureCount() { return departures.size(); }
}
