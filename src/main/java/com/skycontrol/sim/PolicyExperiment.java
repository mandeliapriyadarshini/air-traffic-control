package com.skycontrol.sim;

import com.skycontrol.engine.SimulationEngine;
import com.skycontrol.engine.Statistics;
import com.skycontrol.exceptions.SkyControlException;
import com.skycontrol.model.Flight;
import com.skycontrol.model.FlightStatus;
import com.skycontrol.policy.FcfsPolicy;
import com.skycontrol.policy.PriorityPolicy;
import com.skycontrol.policy.SchedulingPolicy;
import com.skycontrol.util.JsonSerializable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * THE EXPERIMENT: which scheduling policy handles a busy evening better?
 *
 * Both policies get IDENTICAL conditions: the same seed (so the same flights appear at the
 * same minutes), the same storm closing runway 30L, and the same MAYDAY. The simulation runs
 * as fast as possible (no clock thread), then we compare delays and diversions.
 */
public class PolicyExperiment {

    public record Result(String policy, int landings, int departures, int diversions,
                         double avgArrivalDelay, double avgDepartureDelay, long maxDelay,
                         double onTimePct, long emergencyWait) implements JsonSerializable {
        @Override
        public Map<String, Object> toJson() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("policy", policy);
            m.put("landings", landings);
            m.put("departures", departures);
            m.put("diversions", diversions);
            m.put("avgArrivalDelay", avgArrivalDelay);
            m.put("avgDepartureDelay", avgDepartureDelay);
            m.put("maxDelay", maxDelay);
            m.put("onTimePct", onTimePct);
            m.put("emergencyWait", emergencyWait);
            return m;
        }
    }

    private final long seed;
    private final int minutes;
    private final double arrivalsPerHour;

    public PolicyExperiment(long seed, int minutes, double arrivalsPerHour) {
        this.seed = seed;
        this.minutes = minutes;
        this.arrivalsPerHour = arrivalsPerHour;
    }

    public List<Result> runBoth() {
        List<Result> results = new ArrayList<>();
        results.add(run(new FcfsPolicy()));
        results.add(run(new PriorityPolicy()));
        return results;
    }

    public Result run(SchedulingPolicy policy) {
        SimulationEngine engine = new SimulationEngine(policy, seed);
        TrafficGenerator traffic = engine.getTraffic();
        String maydayCallsign = null;
        long maydayAt = -1, maydayLanded = -1;

        for (int t = 1; t <= minutes; t++) {
            if (traffic.chance(arrivalsPerHour / 60.0)) engine.spawnRandomArrival();

            try {
                if (t == 60) engine.closeRunway("30L", 60);   // a one-hour storm on the arrivals runway
                if (t == 75 && maydayCallsign == null) {      // an emergency in the middle of the storm
                    for (Flight f : engine.getActiveFlights()) {
                        if (f.getStatus() == FlightStatus.HOLDING) {
                            maydayCallsign = f.getCallsign();
                            maydayAt = t;
                            engine.declareMayday(maydayCallsign);
                            break;
                        }
                    }
                }
            } catch (SkyControlException e) {
                // cannot happen with these fixed events
            }

            engine.tick();

            if (maydayCallsign != null && maydayLanded < 0) {
                Flight f = engine.getFlight(maydayCallsign);
                if (f == null || f.getStatus() == FlightStatus.LANDING || f.getRunwayStartAt() >= 0) {
                    maydayLanded = t;
                }
            }
        }

        Statistics s = engine.getStats();
        return new Result(policy.getName(), s.getLandings(), s.getDepartures(), s.getDiversions(),
                s.getAverageArrivalDelay(), s.getAverageDepartureDelay(), s.getMaxDelay(),
                s.getOnTimePercent(), maydayLanded < 0 ? -1 : maydayLanded - maydayAt);
    }

    /** Run from the command line: prints a small comparison table. */
    public static void main(String[] args) {
        PolicyExperiment exp = new PolicyExperiment(7, 240, 30);
        System.out.printf("%-9s %8s %10s %10s %13s %13s %9s %8s %13s%n", "Policy", "Landed", "Departed",
                "Diverted", "AvgArrDelay", "AvgDepDelay", "MaxDelay", "OnTime%", "MaydayWait");
        for (Result r : exp.runBoth()) {
            System.out.printf("%-9s %8d %10d %10d %13.1f %13.1f %9d %8.1f %13d%n", r.policy(), r.landings(),
                    r.departures(), r.diversions(), r.avgArrivalDelay(), r.avgDepartureDelay(), r.maxDelay(),
                    r.onTimePct(), r.emergencyWait());
        }
    }
}
