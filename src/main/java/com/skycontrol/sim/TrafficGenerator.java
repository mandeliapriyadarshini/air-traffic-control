package com.skycontrol.sim;

import com.skycontrol.exceptions.InvalidFlightPlanException;
import com.skycontrol.model.Aircraft;
import com.skycontrol.model.AircraftFactory;
import com.skycontrol.model.Flight;

import java.util.Random;
import java.util.function.Predicate;

/**
 * Invents realistic incoming flights: airline, callsign, aircraft type, origin and fuel.
 * Uses a seeded Random, so the same seed always produces the same traffic. The policy
 * experiment relies on this to test both policies on IDENTICAL traffic.
 */
public class TrafficGenerator {

    private static final String[][] AIRLINES = {
            {"EK", "Emirates"}, {"QR", "Qatar Airways"}, {"BA", "British Airways"}, {"LH", "Lufthansa"},
            {"AI", "Air India"}, {"6E", "IndiGo"}, {"SQ", "Singapore Airlines"}, {"FZ", "flydubai"},
            {"EY", "Etihad"}, {"TK", "Turkish Airlines"}};

    private static final String[] ORIGINS = {
            "London", "Mumbai", "Delhi", "Frankfurt", "Singapore", "New York", "Paris", "Cairo",
            "Karachi", "Istanbul", "Kochi", "Bangkok", "Sydney", "Riyadh", "Nairobi", "Toronto"};

    // weighted: more narrowbodies and widebodies than cargo or business jets
    private static final String[] MODELS = {
            "A320", "A320", "B737", "B737", "A321", "B737",
            "B777", "B777", "B787", "A350", "A380", "A380",
            "B777F", "B747F", "G650", "CL350"};

    private final Random random;

    public TrafficGenerator(long seed) {
        this.random = new Random(seed);
    }

    /**
     * A new arrival that appears on radar now.
     * @param callsignTaken tells the generator which callsigns are already in use
     */
    public Flight nextArrival(long now, Predicate<String> callsignTaken) {
        try {
            String model = MODELS[random.nextInt(MODELS.length)];
            Aircraft aircraft = AircraftFactory.create(model);
            String[] airline = AIRLINES[random.nextInt(AIRLINES.length)];
            String callsign;
            do {
                // even numbers for arrivals, so the return departure (number + 1) is odd
                callsign = airline[0] + (100 + random.nextInt(450) * 2);
            } while (callsignTaken.test(callsign));

            int minutesOut = 15 + random.nextInt(16);          // 15-30 minutes from the airport
            int fuel = minutesOut + 20 + random.nextInt(30);   // 20-50 minutes spare for holding
            String origin = ORIGINS[random.nextInt(ORIGINS.length)];
            return Flight.arrival(callsign, airline[1], aircraft, origin, fuel, now, minutesOut);
        } catch (InvalidFlightPlanException e) {
            throw new IllegalStateException(e);   // cannot happen: every model above is known
        }
    }

    /** true with the given probability; used to decide whether a flight appears this minute. */
    public boolean chance(double probability) {
        return random.nextDouble() < probability;
    }
}
