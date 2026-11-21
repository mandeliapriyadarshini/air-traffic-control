package com.skycontrol.engine;

import com.skycontrol.util.JsonSerializable;

import java.util.LinkedHashMap;
import java.util.Map;

/** One line in the control-tower log, e.g. "12:05  EK512 raised to LOW FUEL". */
public record LogEntry(long time, Level level, String callsign, String message) implements JsonSerializable {

    public enum Level { INFO, WARNING, EMERGENCY }

    @Override
    public Map<String, Object> toJson() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("time", time);
        m.put("level", level);
        m.put("callsign", callsign);
        m.put("message", message);
        return m;
    }
}
