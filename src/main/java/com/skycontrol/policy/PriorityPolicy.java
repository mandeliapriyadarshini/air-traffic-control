package com.skycontrol.policy;

import com.skycontrol.model.Flight;

/**
 * Safety first, the way real controllers work:
 *   1. EMERGENCY (MAYDAY) before everyone
 *   2. then LOW_FUEL before NORMAL
 *   3. then, for arrivals, whoever has the least fuel
 *   4. then queue order (first come, first served)
 */
public class PriorityPolicy implements SchedulingPolicy {

    @Override
    public int compare(Flight a, Flight b) {
        // higher priority first: EMERGENCY (2) > LOW_FUEL (1) > NORMAL (0)
        int byPriority = Integer.compare(b.getPriority().ordinal(), a.getPriority().ordinal());
        if (byPriority != 0) return byPriority;

        if (a.isArrival() && b.isArrival() && a.getPriority() != com.skycontrol.model.Priority.NORMAL) {
            int byFuel = Integer.compare(a.getFuelMinutes(), b.getFuelMinutes());
            if (byFuel != 0) return byFuel;
        }

        int byTime = Long.compare(a.getQueuedAt(), b.getQueuedAt());
        if (byTime != 0) return byTime;
        return Long.compare(a.getSeq(), b.getSeq());
    }

    @Override public String getName() { return "PRIORITY"; }

    @Override
    public String getDescription() {
        return "Emergencies first, then low fuel (least fuel first), then queue order.";
    }
}
