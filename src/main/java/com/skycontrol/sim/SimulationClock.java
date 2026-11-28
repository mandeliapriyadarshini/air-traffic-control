package com.skycontrol.sim;

import com.skycontrol.data.ScheduleLoader.ScheduledArrival;
import com.skycontrol.engine.SimulationEngine;
import com.skycontrol.exceptions.InvalidFlightPlanException;
import com.skycontrol.model.AircraftFactory;
import com.skycontrol.model.Flight;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * MULTITHREADING: the heartbeat of the simulation, running on its own Thread.
 *
 * Every 1000 ms (divided by the speed) it advances the airport by one simulated minute.
 * It also releases the planned arrivals from schedule.csv at their minute.
 * 'volatile' makes sure a change made by another thread (the Pause button) is seen at once.
 */
public class SimulationClock implements Runnable {

    private final SimulationEngine engine;
    private final Deque<ScheduledArrival> schedule;
    private volatile boolean paused = false;
    private volatile int speed = 1;          // 1x, 2x, 5x, 10x
    private volatile boolean running = true;

    public SimulationClock(SimulationEngine engine, List<ScheduledArrival> schedule) {
        this.engine = engine;
        this.schedule = new ArrayDeque<>(schedule);
    }

    @Override
    public void run() {
        while (running) {
            try {
                Thread.sleep(1000L / speed);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            if (paused) continue;
            releaseScheduled(engine.getNow() + 1);
            engine.tick();
        }
    }

    /** A new schedule file was opened: forget the old planned flights and use these. */
    public synchronized void replaceSchedule(List<ScheduledArrival> newSchedule) {
        schedule.clear();
        schedule.addAll(newSchedule);
    }

    public synchronized int remainingScheduled() {
        return schedule.size();
    }

    /** Adds every scheduled arrival whose minute has come. */
    private synchronized void releaseScheduled(long minute) {
        while (!schedule.isEmpty() && schedule.peekFirst().appearMinute() <= minute) {
            ScheduledArrival s = schedule.pollFirst();
            try {
                Flight f = Flight.arrival(s.callsign(), s.airline(), AircraftFactory.create(s.model()),
                        s.origin(), s.fuel(), engine.getNow(), s.minutesOut());
                engine.addArrival(f);
            } catch (InvalidFlightPlanException e) {
                System.err.println("Scheduled flight skipped: " + e.getMessage());
            }
        }
    }

    public void setPaused(boolean paused) { this.paused = paused; }
    public boolean isPaused() { return paused; }

    public void setSpeed(int speed) {
        if (speed != 1 && speed != 2 && speed != 5 && speed != 10) {
            throw new IllegalArgumentException("Speed must be 1, 2, 5 or 10.");
        }
        this.speed = speed;
    }

    public int getSpeed() { return speed; }

    public void stop() { running = false; }
}
