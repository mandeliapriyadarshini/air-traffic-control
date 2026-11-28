package com.skycontrol.engine;

import com.skycontrol.exceptions.GateUnavailableException;
import com.skycontrol.exceptions.InsufficientFuelException;
import com.skycontrol.exceptions.InvalidFlightPlanException;
import com.skycontrol.exceptions.RunwayClosedException;
import com.skycontrol.exceptions.SkyControlException;
import com.skycontrol.exceptions.WakeSeparationException;
import com.skycontrol.model.ControlMode;
import com.skycontrol.model.Flight;
import com.skycontrol.model.FlightStatus;
import com.skycontrol.model.Gate;
import com.skycontrol.model.Priority;
import com.skycontrol.model.Runway;
import com.skycontrol.policy.SchedulingPolicy;
import com.skycontrol.sim.SimTime;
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
 *   7. AUTO mode: the scheduler gives every free runway its next flight
 *      MANUAL mode: nothing moves until the controller clears a flight (clearFlight)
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
    private final List<FlightPlan> planned = new ArrayList<>();             // filed by the user, not on radar yet
    private GateManager gates;
    private RunwayScheduler scheduler;
    private Statistics stats = new Statistics();
    private Scoreboard score = new Scoreboard();
    private ControlMode mode = ControlMode.AUTO;
    private int runNumber = 1;
    private final Deque<LogEntry> log = new ArrayDeque<>();
    private final List<FlightListener> listeners = new CopyOnWriteArrayList<>();
    private final TrafficGenerator traffic;

    public SimulationEngine(SchedulingPolicy policy, long seed) {
        this.scheduler = new RunwayScheduler(policy);
        this.gates = GateManager.defaultLayout();
        this.traffic = new TrafficGenerator(seed);
        buildRunways();
    }

    private void buildRunways() {
        runways.clear();
        runways.add(new Runway("30L"));   // prefers arrivals
        runways.add(new Runway("30R"));   // prefers departures
    }

    /**
     * Starts a fresh run (used when a new schedule file is opened): empty sky, empty gates,
     * clock back to 18:00, statistics and score back to zero. Policy and mode are kept.
     */
    public synchronized void reset() {
        now = 0;
        active.clear();
        finished.clear();
        taxiUntil.clear();
        planned.clear();
        log.clear();
        buildRunways();
        gates = GateManager.defaultLayout();
        scheduler = new RunwayScheduler(scheduler.getPolicy());
        stats = new Statistics();
        score = new Scoreboard();
        runNumber++;
        log(LogEntry.Level.INFO, null, "New run started (run " + runNumber + ").");
    }

    public void addListener(FlightListener listener) {
        listeners.add(listener);
    }

    // =====================================================================================
    //  The clock: one simulated minute
    // =====================================================================================

    public synchronized void tick() {
        now++;

        // 0. filed flight plans whose aircraft now comes into radar range
        releasePlannedFlights();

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
                if (mode == ControlMode.MANUAL) score.landing(now, f.getCallsign(), f.getDelay(now));
                taxiUntil.put(f.getCallsign(), now + TAXI_MINUTES);
                changeStatus(f, FlightStatus.TAXIING_IN);
            } else {
                stats.recordDeparture(f.getDelay(now));
                if (mode == ControlMode.MANUAL) score.departure(now, f.getCallsign(), f.getDelay(now));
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
                if (f.getPlannedDepartureAt() >= 0) g.holdUntil(f.getPlannedDepartureAt());   // wait for the filed departure time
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

        // 7. runway assignments (only the scheduler's job in AUTO mode)
        if (mode == ControlMode.AUTO) {
            for (Flight f : scheduler.assign(runways, now)) logClearance(f, "");
        }
    }

    private void logClearance(Flight f, String by) {
        boolean arrival = f.isArrival();
        changeStatus(f, arrival ? FlightStatus.LANDING : FlightStatus.TAKING_OFF);
        long delay = f.getDelay(now);
        log(f.getPriority() == Priority.EMERGENCY ? LogEntry.Level.EMERGENCY : LogEntry.Level.INFO,
                f.getCallsign(), f.getCallsign() + (arrival ? " cleared to land" : " cleared for take-off")
                        + " on runway " + f.getRunwayId() + by + (delay > 0 ? " (" + delay + " min late)." : "."));
    }

    private void releasePlannedFlights() {
        for (FlightPlan p : new ArrayList<>(planned)) {
            if (now < p.appearAt()) continue;
            planned.remove(p);
            try {
                Flight f = Flight.arrival(p.callsign(), p.airline(), com.skycontrol.model.AircraftFactory.create(p.model()),
                        p.origin(), p.fuel(), now, (int) Math.max(1, p.arrivalAt() - now));
                f.planReturn(p.returnCallsign(), p.destination(), p.departureAt());
                addArrival(f);
            } catch (InvalidFlightPlanException e) {
                log(LogEntry.Level.WARNING, p.callsign(), "Filed flight " + p.callsign() + " could not start: " + e.getMessage());
            }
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

    // ------------------------------------------------------------------ manual control

    public synchronized void setMode(ControlMode newMode) {
        if (newMode == mode) return;
        mode = newMode;
        log(LogEntry.Level.INFO, null, newMode == ControlMode.MANUAL
                ? "MANUAL control: nothing lands or takes off until the controller clears it."
                : "AUTO control: the scheduler is clearing flights again.");
    }

    /**
     * MANUAL mode: the controller clears one flight onto one runway.
     * Refuses (with a reason) if the flight is not waiting, the runway is closed or busy,
     * or the wake gap behind the previous aircraft has not passed yet. Unsafe attempts cost points.
     */
    public synchronized void clearFlight(String callsign, String runwayId) throws SkyControlException {
        if (mode != ControlMode.MANUAL) throw new SkyControlException("Switch to Manual mode to give clearances yourself.");
        Flight f = requireActive(callsign);
        Runway r = requireRunway(runwayId);
        if (!scheduler.isQueued(f)) {
            throw new SkyControlException(f.getCallsign() + " is not waiting for a runway (" + statusText(f) + ").");
        }
        if (!r.isOpen()) throw new RunwayClosedException(r.getId());
        if (r.getCurrent() != null) {
            unsafe(f, "runway " + r.getId() + " is busy");
            throw new SkyControlException("Refused: " + r.getCurrent().getCallsign() + " is still on runway " + r.getId()
                    + ". It is clear at " + SimTime.format(r.getBusyUntil()) + ".");
        }
        long safeAt = r.earliestStartFor(f.getAircraft().getWakeCategory());
        if (now < safeAt) {
            unsafe(f, "too close behind a " + r.getLastWake() + " jet");
            throw new WakeSeparationException("Refused: too close behind the " + r.getLastWake() + " aircraft that just used "
                    + r.getId() + ". " + f.getCallsign() + " (" + f.getAircraft().getWakeCategory() + ") is safe at "
                    + SimTime.format(safeAt) + ", in " + (safeAt - now) + " min.", safeAt);
        }
        scheduler.remove(f);
        r.beginUse(f, now);
        logClearance(f, " by the controller");
    }

    private void unsafe(Flight f, String why) {
        score.add(now, Scoreboard.UNSAFE_CLEARANCE, "Unsafe clearance for " + f.getCallsign() + ": " + why);
        log(LogEntry.Level.WARNING, f.getCallsign(), "Unsafe clearance refused for " + f.getCallsign() + ": " + why + ".");
    }

    /** Sends a waiting flight behind everyone else of the same priority. */
    public synchronized void sendToBack(String callsign) throws SkyControlException {
        Flight f = requireActive(callsign);
        if (!scheduler.sendToBack(f)) {
            throw new SkyControlException(f.getCallsign() + " is not in a runway queue (" + statusText(f) + ").");
        }
        log(LogEntry.Level.INFO, f.getCallsign(), f.getCallsign() + " sent to the back of the "
                + (f.isArrival() ? "landing" : "take-off") + " queue.");
    }

    /** The controller sends an airborne arrival to another airport. */
    public synchronized void divertByController(String callsign) throws SkyControlException {
        Flight f = requireActive(callsign);
        if (!f.getStatus().isAirborneArrival()) {
            throw new SkyControlException("Only arrivals still in the air can be diverted (" + f.getCallsign() + " is " + statusText(f) + ").");
        }
        divert(f, "Controller diverted " + f.getCallsign() + ".");
    }

    /** Moves a parked aircraft to another free gate that fits it; the turnaround timer carries on. */
    public synchronized void moveGate(String callsign, String gateId) throws SkyControlException {
        Flight f = requireActive(callsign);
        if (f.getStatus() != FlightStatus.AT_GATE) {
            throw new SkyControlException(f.getCallsign() + " is not parked at a gate (" + statusText(f) + ").");
        }
        Gate to = gates.find(gateId == null ? "" : gateId.trim().toUpperCase());
        if (to == null) throw new SkyControlException("There is no gate called " + gateId + ".");
        Gate from = gates.find(f.getGateId());
        if (to == from) throw new SkyControlException(f.getCallsign() + " is already at " + to.getId() + ".");
        if (!to.isFree()) throw new SkyControlException("Gate " + to.getId() + " is taken by " + to.getOccupant().getCallsign() + ".");
        if (!to.getSize().fits(f.getAircraft().getGateSize())) {
            throw new SkyControlException("Gate " + to.getId() + " (" + to.getSize() + ") is too small for a "
                    + f.getAircraft().getModel() + " (needs " + f.getAircraft().getGateSize() + ").");
        }
        from.moveOccupantTo(to);
        log(LogEntry.Level.INFO, f.getCallsign(), f.getCallsign() + " towed from " + from.getId() + " to " + to.getId() + ".");
    }

    /** Files a flight plan from the form. @throws com.skycontrol.exceptions.FlightPlanException listing every mistake */
    public synchronized FlightPlan fileFlightPlan(Map<String, String> form) throws InvalidFlightPlanException {
        FlightPlan p = FlightPlanValidator.validate(form, now, this::isCallsignTaken);
        planned.add(p);
        planned.sort((a, b) -> Long.compare(a.arrivalAt(), b.arrivalAt()));
        log(LogEntry.Level.INFO, p.callsign(), "Flight plan filed: " + p.callsign() + " " + p.model() + " from " + p.origin()
                + " arriving " + SimTime.format(p.arrivalAt()) + ", returning as " + p.returnCallsign() + " to "
                + p.destination() + " at " + SimTime.format(p.departureAt()) + ".");
        if (now >= p.appearAt()) releasePlannedFlights();
        return p;
    }

    /** Is this flight number already in use (flying, at a gate, filed, or the planned return of one)? */
    public synchronized boolean isCallsignTaken(String callsign) {
        String cs = callsign.toUpperCase();
        if (active.containsKey(cs)) return true;
        for (Flight f : active.values()) if (cs.equals(f.getReturnCallsign())) return true;
        for (FlightPlan p : planned) if (cs.equals(p.callsign()) || cs.equals(p.returnCallsign())) return true;
        return false;
    }

    private Flight requireActive(String callsign) throws InvalidFlightPlanException {
        Flight f = active.get(callsign == null ? "" : callsign.trim().toUpperCase());
        if (f == null) throw new InvalidFlightPlanException("No active flight called " + callsign + ".");
        return f;
    }

    private static String statusText(Flight f) {
        return f.getStatus().name().toLowerCase().replace('_', ' ');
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
        if (mode == ControlMode.MANUAL) score.add(now, Scoreboard.DIVERSION, f.getCallsign() + " diverted");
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
        m.put("mode", mode);
        m.put("run", runNumber);
        m.put("score", score);
        m.put("planned", new ArrayList<>(planned));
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
    public synchronized ControlMode getMode() { return mode; }
    public synchronized Scoreboard getScore() { return score; }
    public synchronized List<FlightPlan> getPlanned() { return new ArrayList<>(planned); }
    public synchronized List<Gate> getGates() { return gates.getGates(); }
    public synchronized int getRunNumber() { return runNumber; }
    /** Callsigns in the landing queue, in the order they will land. */
    public synchronized List<String> getArrivalQueue() { return callsigns(scheduler.arrivalOrder()); }
    public TrafficGenerator getTraffic() { return traffic; }
}
