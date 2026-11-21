package com.skycontrol.engine;

import com.skycontrol.util.JsonSerializable;

import java.util.LinkedHashMap;
import java.util.Map;

/** Running performance numbers for the dashboard and the policy experiment. */
public class Statistics implements JsonSerializable {

    /** A movement up to this many minutes late still counts as "on time" (like real airlines). */
    public static final int ON_TIME_MINUTES = 15;

    private int landings, departures, diversions, emergencies;
    private long totalArrivalDelay, totalDepartureDelay, maxDelay;
    private int onTime;

    public void recordLanding(long delay) {
        landings++;
        totalArrivalDelay += delay;
        record(delay);
    }

    public void recordDeparture(long delay) {
        departures++;
        totalDepartureDelay += delay;
        record(delay);
    }

    private void record(long delay) {
        maxDelay = Math.max(maxDelay, delay);
        if (delay <= ON_TIME_MINUTES) onTime++;
    }

    public void recordDiversion() { diversions++; }
    public void recordEmergency() { emergencies++; }

    public double getAverageArrivalDelay() { return landings == 0 ? 0 : round1((double) totalArrivalDelay / landings); }
    public double getAverageDepartureDelay() { return departures == 0 ? 0 : round1((double) totalDepartureDelay / departures); }

    public double getOnTimePercent() {
        int moves = landings + departures;
        return moves == 0 ? 100 : round1(100.0 * onTime / moves);
    }

    public int getLandings() { return landings; }
    public int getDepartures() { return departures; }
    public int getDiversions() { return diversions; }
    public int getEmergencies() { return emergencies; }
    public long getMaxDelay() { return maxDelay; }

    private static double round1(double v) { return Math.round(v * 10) / 10.0; }

    @Override
    public Map<String, Object> toJson() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("landings", landings);
        m.put("departures", departures);
        m.put("diversions", diversions);
        m.put("emergencies", emergencies);
        m.put("avgArrivalDelay", getAverageArrivalDelay());
        m.put("avgDepartureDelay", getAverageDepartureDelay());
        m.put("maxDelay", maxDelay);
        m.put("onTimePct", getOnTimePercent());
        return m;
    }
}
