package com.skycontrol.engine;

import com.skycontrol.util.JsonSerializable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The controller's score in MANUAL mode. Good decisions earn points, unsafe ones lose them:
 *
 *   on-time landing  +10      late landing      +2
 *   on-time take-off  +5      late take-off     +1
 *   unsafe clearance -15      diversion        -40
 */
public class Scoreboard implements JsonSerializable {

    public static final int ON_TIME_LANDING = 10;
    public static final int LATE_LANDING = 2;
    public static final int ON_TIME_DEPARTURE = 5;
    public static final int LATE_DEPARTURE = 1;
    public static final int UNSAFE_CLEARANCE = -15;
    public static final int DIVERSION = -40;
    private static final int KEEP = 12;

    /** One change in the score, for the "recent points" list. */
    public record Change(long time, int points, String reason) { }

    private int score = 0;
    private int unsafe = 0;
    private final Deque<Change> recent = new ArrayDeque<>();

    public void add(long time, int points, String reason) {
        score += points;
        if (points == UNSAFE_CLEARANCE) unsafe++;
        recent.addFirst(new Change(time, points, reason));
        if (recent.size() > KEEP) recent.removeLast();
    }

    public void landing(long time, String callsign, long delay) {
        boolean onTime = delay <= Statistics.ON_TIME_MINUTES;
        add(time, onTime ? ON_TIME_LANDING : LATE_LANDING, callsign + (onTime ? " landed on time" : " landed late"));
    }

    public void departure(long time, String callsign, long delay) {
        boolean onTime = delay <= Statistics.ON_TIME_MINUTES;
        add(time, onTime ? ON_TIME_DEPARTURE : LATE_DEPARTURE, callsign + (onTime ? " took off on time" : " took off late"));
    }

    public int getScore() { return score; }
    public int getUnsafeClearances() { return unsafe; }

    @Override
    public Map<String, Object> toJson() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("score", score);
        m.put("unsafe", unsafe);
        java.util.List<Map<String, Object>> list = new ArrayList<>();
        for (Change c : recent) {
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("time", c.time());
            e.put("points", c.points());
            e.put("reason", c.reason());
            list.add(e);
        }
        m.put("recent", list);
        return m;
    }
}
