package com.skycontrol.engine;

import com.skycontrol.exceptions.GateUnavailableException;
import com.skycontrol.exceptions.InsufficientFuelException;
import com.skycontrol.exceptions.InvalidFlightPlanException;
import com.skycontrol.exceptions.SkyControlException;
import com.skycontrol.model.Flight;
import com.skycontrol.model.FlightStatus;
import com.skycontrol.model.Gate;
import com.skycontrol.model.Priority;
import com.skycontrol.model.Runway;
import com.skycontrol.policy.SchedulingPolicy;
import com.skycontrol.sim.TrafficGenerator;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * THE CONTROL TOWER. Every simulated minute, tick() moves the whole airport forward:
 *
 *   1. reopen runways whose storm closure has ended
 *   2. aircraft that finished on a runway: arrivals start taxiing, departures are gone
 *   3. taxiing arrivals that reached the apron get a gate (or keep waiting if none is free)
 *   4. gates whose turnaround has finished: the aircraft becomes a departure and queues
 *   5. airborne arrivals burn fuel: low fuel raises priority, empty tanks force a diversion
 *   6. arrivals that reached the airport join the landing queue
 *   7. the scheduler gives every free runway its next flight
 *
 * Several threads use the engine at once (the clock, the traffic generator, web requests),
 * so every public method is synchronized: only one thread can change the airport at a time.
 */
public class SimulationEngine {

    /** Minutes to taxi from the runway to the gate. */
    public static final int TAXI_MINUTES = 3;
    private static final int MAX_LOG = 150;
    private static final int MAX_FINISHED_KEPT = 120;

    private long now = 0;
    private final Map<String, Flight> active = new LinkedHashMap<>();      // callsign -> flight still in play
    private final Deque<Flight> finished = new ArrayDeque<>();             // departed / diverted / arrived, newest first
    private final Map<String, Long> taxiUntil = new HashMap<>();           // callsign -> minute it reaches the apron
    private final List<Runway> runways = new ArrayList<>();
    private final GateManager gates;
    private final RunwayScheduler scheduler;
    private final Statistics stats = new Statistics();
    private final Deque<LogEntry> log = new ArrayDeque<>();
    private final List<FlightListener> listeners = new CopyOnWriteArrayList<>();
    private final TrafficGenerator traffic;

    public SimulationEngine(SchedulingPolicy policy, long seed) {
        this.scheduler = new RunwayScheduler(policy);
        this.gates = GateManager.defaultLayout();
        this.traffic = new TrafficGenerator(seed);
        runways.add(new Runway("30L"));   // prefers arrivals
        runways.add(new Runway("30R"));   // prefers departures
    }

    public void addListener(FlightListener listener) {
        listeners.add(listener);
    }

    // =====================================================================================
    //  The clock: one simulated minute
    // =====================================================================================

    public synchronized void tick() {
        now++;

        // 1. timed runway closures ending
        for (Runway r : runways) {
            if (r.checkReopen(now)) log(LogEntry.Level.INFO, null, "Runway " + r.getId() + " has reopened.");
        }

        // 2. aircraft leaving the runway
        for (Runway r : runways) {
            Flight f = r.releaseIfDone(now);
            if (f == null) continue;
            if (f.isArrival()) {
                stats.recordLanding(f.getDelay(now));
                taxiUntil.put(f.getCallsign(), now + TAXI_MINUTES);
                changeStatus(f, FlightStatus.TAXIING_IN);
            } else {
                stats.recordDeparture(f.getDelay(now));
                f.setFinishedAt(now);
                changeStatus(f, FlightStatus.DEPARTED);
                active.remove(f.getCallsign());
                finish(f);
                log(LogEntry.Level.INFO, f.getCallsign(), f.getCallsign() + " departed to " + f.getOtherAirport()
                        + " from runway " + r.getId() + ".");
            }
        }

        // 3. taxiing aircraft reaching the apron
        for (Flight f : new ArrayList<>(active.values())) {
            if (f.getStatus() != FlightStatus.TAXIING_IN || now < taxiUntil.get(f.getCallsign())) continue;
            try {
                Gate g = gates.assign(f, now);
                taxiUntil.remove(f.getCallsign());
                changeStatus(f, FlightStatus.AT_GATE);
                log(LogEntry.Level.INFO, f.getCallsign(), f.getCallsign() + " parked at "
                        + (g.isRemote() ? "remote stand " : "gate ") + g.getId() + ".");
            } catch (GateUnavailableException e) {
                if (now == taxiUntil.get(f.getCallsign())) {   // log once, then keep retrying quietly
                    log(LogEntry.Level.WARNING, f.getCallsign(), e.getMessage() + " Waiting on the taxiway.");
                }
            }
        }

        // 4. turnarounds finished: arrival becomes a departure
        for (Gate g : gates.turnaroundsDone(now)) {
            Flight arrival = g.getOccupant();
            Flight departure = Flight.departureFrom(arrival, arrival.getOtherAirport(), now);
            g.release();                       // pushback: the gate is free for the next aircraft
            arrival.setFinishedAt(now);
            active.remove(arrival.getCallsign());
            finish(arrival);
            active.put(departure.getCallsign(), departure);
            scheduler.addDeparture(departure, now);
            notifyStatus(departure, null);
            log(LogEntry.Level.INFO, departure.getCallsign(), arrival.getCallsign() + " turned around as "
                    + departure.getCallsign() + " to " + departure.getOtherAirport() + ", waiting for take-off.");
        }

        // 5 + 6. airborne arrivals: burn fuel, join the landing queue on reaching the airport
        for (Flight f : new ArrayList<>(active.values())) {
            if (!f.getStatus().isAirborneArrival()) continue;
            try {
                boolean raised = f.burnFuel();
                if (raised) {
                    log(LogEntry.Level.WARNING, f.getCallsign(), f.getCallsign() + " is LOW ON FUEL ("
                            + f.getFuelMinutes() + " min left): priority raised.");
                }
                if (f.getStatus() == FlightStatus.HOLDING && f.getPriority() != Priority.NORMAL) {
                    scheduler.reposition(f);   // its fuel changed, so its place in the queue may change
                }
            } catch (InsufficientFuelException e) {
                divert(f, e.getMessage());
                continue;
            }
            if (f.getStatus() == FlightStatus.APPROACHING && now >= f.getExpectedAt()) {
                scheduler.addArrival(f, now);
                changeStatus(f, FlightStatus.HOLDING);
            }
        }

        // 7. runway assignments
        for (Flight f : scheduler.assign(runways, now)) {
            boolean arrival = f.isArrival();
            changeStatus(f, arrival ? FlightStatus.LANDING : FlightStatus.TAKING_OFF);
            long delay = f.getDelay(now);
            log(f.getPriority() == Priority.EMERGENCY ? LogEntry.Level.EMERGENCY : LogEntry.Level.INFO,
                    f.getCallsign(), f.getCallsign() + (arrival ? " cleared to land" : " cleared for take-off")
                            + " on runway " + f.getRunwayId() + (delay > 0 ? " (" + delay + " min late)." : "."));
        }
    }

    // =====================================================================================
    //  Actions (from the screens, events and traffic generator)
    // =====================================================================================

    /** Add an arrival. @throws InvalidFlightPlanException for duplicates or impossible fuel */
    public synchronized void addArrival(Flight f) throws InvalidFlightPlanException {
        if (f.getCallsign().isBlank()) throw new InvalidFlightPlanException("Callsign is required.");
        if (active.containsKey(f.getCallsign())) {
            throw new InvalidFlightPlanException("Flight " + f.getCallsign() + " is already in the air.");
        }
        long minutesOut = f.getExpectedAt() - now;
        if (f.getFuelMinutes() <= minutesOut + Flight.RESERVE_FUEL_MINUTES) {
            throw new InvalidFlightPlanException(f.getCallsign() + " does not have enough fuel to reach the airport ("
                    + f.getFuelMinutes() + " min fuel, " + minutesOut + " min away).");
        }
        active.put(f.getCallsign(), f);
        notifyStatus(f, null);
        log(LogEntry.Level.INFO, f.getCallsign(), f.getCallsign() + " (" + f.getAircraft().getModel() + ") from "
                + f.getOtherAirport() + " on radar, " + minutesOut + " min out.");
    }

    /** A random new arrival from the traffic generator. */
    public synchronized Flight spawnRandomArrival() {
        Flight f = traffic.nextArrival(now, active::containsKey);
        try {
            addArrival(f);
        } catch (InvalidFlightPlanException e) {
            return null;   // generator never makes invalid flights, but stay safe
        }
        return f;
    }

    public synchronized void declareMayday(String callsign) throws SkyControlException {
        Flight f = active.get(callsign == null ? "" : callsign.trim().toUpperCase());
        if (f == null) throw new InvalidFlightPlanException("No active flight called " + callsign + ".");
        boolean waiting = f.getStatus().isAirborneArrival() || f.getStatus() == FlightStatus.READY_FOR_DEPARTURE;
        if (!waiting) throw new SkyControlException(f.getCallsign() + " is " + f.getStatus() + ": MAYDAY only applies to flights waiting for a runway.");
        if (f.getPriority() == Priority.EMERGENCY) throw new SkyControlException(f.getCallsign() + " has already declared an emergency.");
        f.declareEmergency();
        scheduler.reposition(f);
        stats.recordEmergency();
        log(LogEntry.Level.EMERGENCY, f.getCallsign(), "MAYDAY MAYDAY: " + f.getCallsign() + " declared an emergency and moves to the front of the queue.");
    }

    public synchronized void closeRunway(String id, int minutes) throws SkyControlException {
        Runway r = requireRunway(id);
        if (!r.isOpen()) throw new SkyControlException("Runway " + r.getId() + " is already closed.");
        r.close(now, minutes);
        log(LogEntry.Level.WARNING, null, "Runway " + r.getId() + " CLOSED"
                + (minutes > 0 ? " for " + minutes + " min (storm)." : " until further notice."));
    }

    public synchronized void reopenRunway(String id) throws SkyControlException {
        Runway r = requireRunway(id);
        if (r.isOpen()) throw new SkyControlException("Runway " + r.getId() + " is already open.");
        r.reopen();
        log(LogEntry.Level.INFO, null, "Runway " + r.getId() + " reopened.");
    }

    public synchronized void setPolicy(SchedulingPolicy policy) {
        scheduler.setPolicy(policy);
        log(LogEntry.Level.INFO, null, "Scheduling policy changed to " + policy.getName() + ".");
    }

    private Runway requireRunway(String id) throws SkyControlException {
        for (Runway r : runways) if (r.getId().equalsIgnoreCase(id == null ? "" : id.trim())) return r;
        throw new SkyControlException("Unknown runway '" + id + "'. Runways: 30L, 30R.");
    }

    // =====================================================================================
    //  Helpers
    // =====================================================================================

    private void divert(Flight f, String reason) {
        scheduler.remove(f);
        f.setFinishedAt(now);
        changeStatus(f, FlightStatus.DIVERTED);
        active.remove(f.getCallsign());
        finish(f);
        stats.recordDiversion();
        log(LogEntry.Level.EMERGENCY, f.getCallsign(), reason + " Diverted to Abu Dhabi.");
    }

    private void finish(Flight f) {
        finished.addFirst(f);
        if (finished.size() > MAX_FINISHED_KEPT) finished.removeLast();
    }

    private void changeStatus(Flight f, FlightStatus status) {
        FlightStatus old = f.getStatus();
        f.setStatus(status);
        notifyStatus(f, old);
    }

    private void notifyStatus(Flight f, FlightStatus old) {
        for (FlightListener l : listeners) l.onStatusChange(f, old, now);
    }

    private void log(LogEntry.Level level, String callsign, String message) {
        LogEntry e = new LogEntry(now, level, callsign, message);
        log.addFirst(e);
        if (log.size() > MAX_LOG) log.removeLast();
        for (FlightListener l : listeners) l.onLog(e);
    }

    // =====================================================================================
    //  Read-only views (copies, so callers cannot change engine data)
    // =====================================================================================

    /** Everything the screens need, in one consistent picture. */
    public synchronized Map<String, Object> snapshot() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("time", now);
        m.put("policy", scheduler.getPolicy().getName());
        m.put("policyDescription", scheduler.getPolicy().getDescription());
        m.put("runways", new ArrayList<>(runways));
        m.put("gates", gates.getGates());
        m.put("flights", new ArrayList<>(active.values()));
        m.put("finished", new ArrayList<>(finished));
        m.put("arrivalQueue", callsigns(scheduler.arrivalOrder()));
        m.put("departureQueue", callsigns(scheduler.departureOrder()));
        Map<String, Object> s = new LinkedHashMap<>(stats.toJson());
        Map<String, Object> usage = new LinkedHashMap<>();
        for (Runway r : runways) usage.put(r.getId(), now == 0 ? 0 : Math.round(100.0 * r.getMinutesUsed() / now));
        s.put("runwayUsagePct", usage);
        s.put("holding", scheduler.arrivalCount());
        s.put("waitingDeparture", scheduler.departureCount());
        s.put("gatesOccupied", gates.occupiedCount());
        s.put("gatesTotal", gates.getGates().size());
        m.put("stats", s);
        m.put("log", new ArrayList<>(log));
        return m;
    }

    private static List<String> callsigns(List<Flight> flights) {
        List<String> list = new ArrayList<>();
        for (Flight f : flights) list.add(f.getCallsign());
        return list;
    }

    public synchronized long getNow() { return now; }
    public synchronized Statistics getStats() { return stats; }
    public synchronized Flight getFlight(String callsign) { return active.get(callsign.toUpperCase()); }
    public synchronized List<Flight> getActiveFlights() { return new ArrayList<>(active.values()); }
    public synchronized List<Flight> getFinishedFlights() { return new ArrayList<>(finished); }
    public synchronized SchedulingPolicy getPolicy() { return scheduler.getPolicy(); }
    public synchronized List<Runway> getRunways() { return new ArrayList<>(runways); }
    public TrafficGenerator getTraffic() { return traffic; }
}
