package com.skycontrol.policy;

import com.skycontrol.exceptions.SkyControlException;

/** Turns a name from the screen ("FCFS" / "PRIORITY") into a policy object. */
public final class PolicyFactory {

    private PolicyFactory() { }

    public static SchedulingPolicy byName(String name) throws SkyControlException {
        if (name == null) throw new SkyControlException("Choose a policy: FCFS or PRIORITY.");
        return switch (name.trim().toUpperCase()) {
            case "FCFS" -> new FcfsPolicy();
            case "PRIORITY" -> new PriorityPolicy();
            default -> throw new SkyControlException("Unknown policy '" + name + "'. Use FCFS or PRIORITY.");
        };
    }
}
