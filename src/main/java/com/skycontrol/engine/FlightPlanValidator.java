package com.skycontrol.engine;

import com.skycontrol.exceptions.FlightPlanException;
import com.skycontrol.exceptions.InvalidFlightPlanException;
import com.skycontrol.model.Aircraft;
import com.skycontrol.model.AircraftFactory;
import com.skycontrol.model.Flight;
import com.skycontrol.sim.SimTime;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Checks every box of the "File a flight plan" form and collects ALL the mistakes at once
 * (not just the first), so the user can fix them in one go. Each mistake is stored under
 * the name of the form field it belongs to.
 */
public final class FlightPlanValidator {

    /** Airline code (EK, BA, 6E, QTR...) followed by 1-4 digits and an optional letter: EK512, 6E1402. */
    public static final String FLIGHT_NUMBER = "([A-Z]{2,3}|[A-Z][0-9]|[0-9][A-Z])[0-9]{1,4}[A-Z]?";
    /** A filed flight may be planned up to this far ahead; anything "further" is really in the past. */
    public static final int MAX_AHEAD_MINUTES = 12 * 60;
    /** The arrival must be at least this far in the future. */
    public static final int MIN_AHEAD_MINUTES = 3;

    private FlightPlanValidator() { }

    /**
     * @param form          the form boxes by name
     * @param now           current simulation minute
     * @param callsignTaken tells us whether a flight number is already flying or filed
     * @throws FlightPlanException with one message per wrong box
     */
    public static FlightPlan validate(Map<String, String> form, long now, Predicate<String> callsignTaken)
            throws FlightPlanException {
        Map<String, String> errors = new LinkedHashMap<>();

        String callsign = upper(form.get("callsign"));
        if (callsign.isEmpty()) errors.put("callsign", "Flight number is required.");
        else if (!callsign.matches(FLIGHT_NUMBER)) errors.put("callsign", "Use an airline code and 1-4 digits, like EK512.");
        else if (callsignTaken.test(callsign)) errors.put("callsign", callsign + " is already flying or filed.");

        String airline = text(form.get("airline"));
        if (airline.isEmpty()) errors.put("airline", "Airline is required.");

        Aircraft aircraft = null;
        try {
            aircraft = AircraftFactory.create(text(form.get("model")));
        } catch (InvalidFlightPlanException e) {
            errors.put("model", "Choose an aircraft from the list.");
        }

        String origin = text(form.get("origin"));
        if (origin.isEmpty()) errors.put("origin", "Where is it flying from?");

        // ---- arrival time
        long arrivalAt = -1;
        int arrClock = SimTime.parseClock(form.get("arrivalTime"));
        int nowClock = SimTime.minuteOfDay(now);
        if (arrClock < 0) {
            errors.put("arrivalTime", "Use 24-hour HH:MM, like 19:45.");
        } else {
            int ahead = SimTime.minutesUntil(nowClock, arrClock);
            if (ahead > MAX_AHEAD_MINUTES || ahead == 0) {
                errors.put("arrivalTime", text(form.get("arrivalTime")) + " is in the past (it is " + SimTime.format(now) + " now).");
            } else if (ahead < MIN_AHEAD_MINUTES) {
                errors.put("arrivalTime", "Too soon: give the aircraft at least " + MIN_AHEAD_MINUTES + " minutes to arrive.");
            } else {
                arrivalAt = now + ahead;
            }
        }

        // ---- fuel: must reach the airport from where it appears on radar, plus the reserve
        int fuel = -1;
        try {
            fuel = Integer.parseInt(text(form.get("fuel")));
            if (fuel <= 0) {
                errors.put("fuel", "Fuel must be a positive number of minutes.");
                fuel = -1;
            }
        } catch (NumberFormatException e) {
            errors.put("fuel", "Fuel must be a whole number of minutes.");
        }
        if (fuel > 0 && arrivalAt >= 0) {
            long flying = arrivalAt - Math.max(now, arrivalAt - FlightPlan.APPEAR_LEAD);
            long needed = flying + Flight.RESERVE_FUEL_MINUTES + 1;
            if (fuel < needed) errors.put("fuel", "Not enough fuel: needs at least " + needed + " minutes to arrive with a reserve.");
        }

        // ---- return flight
        String back = upper(form.get("returnCallsign"));
        if (back.isEmpty()) errors.put("returnCallsign", "Return flight number is required.");
        else if (!back.matches(FLIGHT_NUMBER)) errors.put("returnCallsign", "Use an airline code and 1-4 digits, like EK513.");
        else if (back.equals(callsign)) errors.put("returnCallsign", "The return flight needs a different number.");
        else if (callsignTaken.test(back)) errors.put("returnCallsign", back + " is already flying or filed.");

        String destination = text(form.get("destination"));
        if (destination.isEmpty()) errors.put("destination", "Where does the return flight go?");

        long departureAt = -1;
        int depClock = SimTime.parseClock(form.get("departureTime"));
        if (depClock < 0) {
            errors.put("departureTime", "Use 24-hour HH:MM, like 21:30.");
        } else if (arrivalAt >= 0 && aircraft != null) {
            int after = SimTime.minutesUntil(arrClock, depClock);
            long earliest = arrivalAt + aircraft.getRunwayMinutes() + SimulationEngine.TAXI_MINUTES + aircraft.getTurnaroundMinutes();
            if (after > MAX_AHEAD_MINUTES || arrivalAt + after < earliest) {
                errors.put("departureTime", "Departs before the turnaround is done: an " + aircraft.getModel()
                        + " needs " + aircraft.getTurnaroundMinutes() + " min at the gate, so the earliest is "
                        + SimTime.format(earliest) + ".");
            } else {
                departureAt = arrivalAt + after;
            }
        }

        if (!errors.isEmpty()) throw new FlightPlanException(errors);
        return new FlightPlan(callsign, airline, aircraft.getModel(), origin, fuel, arrivalAt, back, destination, departureAt);
    }

    private static String text(String s) {
        return s == null ? "" : s.trim();
    }

    private static String upper(String s) {
        return text(s).toUpperCase().replace(" ", "");
    }
}
