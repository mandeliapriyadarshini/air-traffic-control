package com.skycontrol.model;

import com.skycontrol.exceptions.InsufficientFuelException;
import com.skycontrol.util.JsonSerializable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * One flight: an arrival coming in to land, or a departure waiting to take off.
 *
 * All times are SIMULATION MINUTES (minute 0 = when the simulation started, 1 real second
 * = 1 simulated minute at normal speed).
 */
public class Flight implements JsonSerializable {

    /** Below this many minutes of fuel, the flight is raised to LOW_FUEL priority. */
    public static final int LOW_FUEL_MINUTES = 20;
    /** At or below this, the flight cannot keep waiting and must divert (final reserve). */
    public static final int RESERVE_FUEL_MINUTES = 5;
    /** Shared counter: a smaller sequence number means the flight was created earlier. */
    private static final AtomicLong NEXT_SEQ = new AtomicLong(1);
    /** Hands out queue tickets: a smaller ticket means the flight is further forward in its queue. */
    private static final AtomicLong NEXT_TICKET = new AtomicLong(1);

    private final long seq;
    private final String callsign;
    private final String airline;
    private final Aircraft aircraft;
    private final FlightKind kind;
    private final String otherAirport;     // origin for arrivals, destination for departures

    private FlightStatus status;
    private Priority priority = Priority.NORMAL;
    private int fuelMinutes;               // arrivals only

    private final long createdAt;          // when it appeared on radar / was created
    private final long expectedAt;         // arrival: when it reaches the airport; departure: when it is ready
    private long queuedAt = -1;            // when it joined the runway queue
    private long runwayStartAt = -1;       // landing or take-off began
    private long runwayEndAt = -1;
    private String runwayId;
    private String gateId;
    private long gateArrivalAt = -1;
    private long finishedAt = -1;          // departed or diverted
    private String linkedCallsign;         // EK512 (arrival) <-> EK513 (its departure)
    private long queueTicket = -1;         // place in the runway queue (see takeQueueTicket)

    // a filed flight plan can fix the return flight in advance
    private String returnCallsign;
    private String returnDestination;
    private long plannedDepartureAt = -1;

    private Flight(String callsign, String airline, Aircraft aircraft, FlightKind kind, String otherAirport,
                   FlightStatus status, int fuelMinutes, long createdAt, long expectedAt) {
        this.seq = NEXT_SEQ.getAndIncrement();
        this.callsign = callsign.toUpperCase();
        this.airline = airline;
        this.aircraft = aircraft;
        this.kind = kind;
        this.otherAirport = otherAirport;
        this.status = status;
        this.fuelMinutes = fuelMinutes;
        this.createdAt = createdAt;
        this.expectedAt = expectedAt;
    }

    /** A new arrival appearing on radar 'minutesOut' minutes away from the airport. */
    public static Flight arrival(String callsign, String airline, Aircraft aircraft, String origin,
                                 int fuelMinutes, long now, int minutesOut) {
        return new Flight(callsign, airline, aircraft, FlightKind.ARRIVAL, origin,
                FlightStatus.APPROACHING, fuelMinutes, now, now + minutesOut);
    }

    /** The departure created when an arrived aircraft finishes its turnaround (EK512 -> EK513). */
    public static Flight departureFrom(Flight arrival, String destination, long now) {
        String callsign = arrival.returnCallsign != null ? arrival.returnCallsign : nextCallsign(arrival.callsign);
        String to = arrival.returnDestination != null ? arrival.returnDestination : destination;
        long expected = arrival.plannedDepartureAt >= 0 ? arrival.plannedDepartureAt : now;
        Flight d = new Flight(callsign, arrival.airline, arrival.aircraft,
                FlightKind.DEPARTURE, to, FlightStatus.READY_FOR_DEPARTURE, -1, now, expected);
        d.gateId = arrival.gateId;
        d.linkedCallsign = arrival.callsign;
        arrival.linkedCallsign = d.callsign;
        return d;
    }

    /** EK512 -> EK513. The return flight usually has the next number. */
    static String nextCallsign(String callsign) {
        int i = callsign.length();
        while (i > 0 && Character.isDigit(callsign.charAt(i - 1))) i--;
        if (i == callsign.length()) return callsign + "D";
        String digits = callsign.substring(i);
        int next = Integer.parseInt(digits) + 1;
        return callsign.substring(0, i) + String.format("%0" + digits.length() + "d", next);
    }

    // ------------------------------------------------------------------ behaviour

    /**
     * One minute of flying while waiting. Raises the priority to LOW_FUEL when fuel gets low.
     * @return true if the priority was just raised (so the engine can log it)
     * @throws InsufficientFuelException when fuel reaches the final reserve: the flight must divert
     */
    public boolean burnFuel() throws InsufficientFuelException {
        fuelMinutes--;
        if (fuelMinutes <= RESERVE_FUEL_MINUTES) {
            throw new InsufficientFuelException(callsign, fuelMinutes);
        }
        if (fuelMinutes < LOW_FUEL_MINUTES && priority == Priority.NORMAL) {
            priority = Priority.LOW_FUEL;
            return true;
        }
        return false;
    }

    /** Fixes the return flight from a filed flight plan (EK512 comes back as EK513 to London at 21:10). */
    public void planReturn(String callsign, String destination, long departureAt) {
        this.returnCallsign = callsign.toUpperCase();
        this.returnDestination = destination;
        this.plannedDepartureAt = departureAt;
    }

    /** Called when the flight joins a runway queue, or is sent to the back of it. */
    public void takeQueueTicket() {
        queueTicket = NEXT_TICKET.getAndIncrement();
    }

    public void declareEmergency() {
        priority = Priority.EMERGENCY;
    }

    /** Minutes the flight has waited beyond when it wanted the runway (0 if not late). */
    public long getDelay(long now) {
        long start = runwayStartAt >= 0 ? runwayStartAt : now;
        return Math.max(0, start - expectedAt);
    }

    // ------------------------------------------------------------------ setters used by the engine

    public void setStatus(FlightStatus status) { this.status = status; }
    public void setQueuedAt(long t) { this.queuedAt = t; }
    public void setRunway(String runwayId, long start, long end) {
        this.runwayId = runwayId;
        this.runwayStartAt = start;
        this.runwayEndAt = end;
    }
    public void setGate(String gateId, long at) { this.gateId = gateId; this.gateArrivalAt = at; }
    public void setFinishedAt(long t) { this.finishedAt = t; }

    // ------------------------------------------------------------------ getters

    public long getSeq() { return seq; }
    public String getCallsign() { return callsign; }
    public String getAirline() { return airline; }
    public Aircraft getAircraft() { return aircraft; }
    public FlightKind getKind() { return kind; }
    public String getOtherAirport() { return otherAirport; }
    public FlightStatus getStatus() { return status; }
    public Priority getPriority() { return priority; }
    public int getFuelMinutes() { return fuelMinutes; }
    public long getCreatedAt() { return createdAt; }
    public long getExpectedAt() { return expectedAt; }
    public long getQueuedAt() { return queuedAt; }
    public long getRunwayStartAt() { return runwayStartAt; }
    public long getRunwayEndAt() { return runwayEndAt; }
    public String getRunwayId() { return runwayId; }
    public String getGateId() { return gateId; }
    public long getGateArrivalAt() { return gateArrivalAt; }
    public long getFinishedAt() { return finishedAt; }
    public String getLinkedCallsign() { return linkedCallsign; }
    public boolean isArrival() { return kind == FlightKind.ARRIVAL; }
    public long getQueueTicket() { return queueTicket; }
    public String getReturnCallsign() { return returnCallsign; }
    public String getReturnDestination() { return returnDestination; }
    public long getPlannedDepartureAt() { return plannedDepartureAt; }

    @Override
    public Map<String, Object> toJson() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("callsign", callsign);
        m.put("airline", airline);
        m.put("model", aircraft.getModel());
        m.put("category", aircraft.getCategoryName());
        m.put("wake", aircraft.getWakeCategory());
        m.put("kind", kind);
        m.put("airport", otherAirport);
        m.put("status", status);
        m.put("priority", priority);
        m.put("fuel", isArrival() ? fuelMinutes : null);
        m.put("createdAt", createdAt);
        m.put("expectedAt", expectedAt);
        m.put("runway", runwayId);
        m.put("runwayStart", runwayStartAt);
        m.put("runwayEnd", runwayEndAt);
        m.put("gate", gateId);
        m.put("gateArrival", gateArrivalAt);
        m.put("finishedAt", finishedAt);
        m.put("linked", linkedCallsign);
        m.put("returnCallsign", returnCallsign);
        m.put("returnTo", returnDestination);
        m.put("plannedDeparture", plannedDepartureAt);
        m.put("turnaround", aircraft.getTurnaroundMinutes());
        m.put("gateSize", aircraft.getGateSize());
        return m;
    }

    @Override
    public String toString() {
        return callsign + " (" + aircraft.getModel() + ")";
    }
}
