package com.skycontrol.policy;

import com.skycontrol.model.Flight;

/**
 * First-come, first-served: whoever joined the queue first goes first.
 * Fair and simple, but it ignores emergencies and fuel, so a nearly-empty aircraft
 * can be stuck behind others until it has to divert.
 */
public class FcfsPolicy implements SchedulingPolicy {

    @Override
    public int compare(Flight a, Flight b) {
        int byTime = Long.compare(a.getQueuedAt(), b.getQueuedAt());
        if (byTime != 0) return byTime;
        return Long.compare(a.getSeq(), b.getSeq());   // same minute: earlier-created flight first
    }

    @Override public String getName() { return "FCFS"; }

    @Override public String getDescription() { return "First come, first served: queue order only."; }
}
