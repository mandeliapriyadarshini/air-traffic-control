package com.skycontrol.policy;

import com.skycontrol.model.Flight;

import java.util.Comparator;

/**
 * INTERFACE (strategy pattern): decides the ORDER in which waiting flights get the runway.
 *
 * It extends Comparator<Flight>, so a policy can be handed straight to a PriorityQueue:
 *     new PriorityQueue<>(policy)
 * The queue then always keeps the flight that should go next at the front.
 * Swapping the policy changes the airport's behaviour without changing the scheduler's code.
 */
public interface SchedulingPolicy extends Comparator<Flight> {

    /** Short name, e.g. "FCFS". */
    String getName();

    /** One sentence for the screens and the report. */
    String getDescription();
}
